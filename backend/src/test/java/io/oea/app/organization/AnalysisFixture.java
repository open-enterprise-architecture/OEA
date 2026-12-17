package io.oea.app.organization;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Seeds the entities, connections, plateaus, solutions and deltas the tests of the conformance analysis
 * (us-118-abb-coverage) read, with SQL: the analysis reads rows, so the checks and audit of the write APIs are not
 * needed, and large counts (201 conforming entities, 1,000 ABBs) stay fast. The shipped continuum and TOGAF
 * packages must be imported ({@link ContinuumFixture#importPackages()}).
 */
final class AnalysisFixture {

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final AtomicInteger SEQUENCE = new AtomicInteger();

	private final ContinuumFixture continuum;

	private final JdbcTemplate jdbc;

	AnalysisFixture(ContinuumFixture continuum, JdbcTemplate jdbc) {
		this.continuum = continuum;
		this.jdbc = jdbc;
	}

	/** A name that is unique in the database. */
	static String unique(String base) {
		return base + " " + SEQUENCE.incrementAndGet();
	}

	long person() {
		return this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
	}

	/** Soft-deletes every ABB and SBB, so that a test starts with none. */
	void reset() {
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE deleted_at IS NULL "
				+ "AND metatype_id IN (SELECT id FROM metatypes WHERE id IN (?::uuid, ?::uuid, ?::uuid, ?::uuid) "
				+ "OR base_metatype_id IN (?::uuid, ?::uuid, ?::uuid, ?::uuid))", person(),
				this.continuum.metatype("Architecture Building Block"), this.continuum.metatype("Solution Building Block"),
				this.continuum.metatype("Architecture Pattern"), this.continuum.metatype("Reference Architecture"),
				this.continuum.metatype("Architecture Building Block"), this.continuum.metatype("Solution Building Block"),
				this.continuum.metatype("Architecture Pattern"), this.continuum.metatype("Reference Architecture"));
	}

	/** Soft-deletes every TRM category (change us-120-technology-diversity). */
	void resetTrm() {
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE deleted_at IS NULL "
				+ "AND metatype_id = ?::uuid", person(), this.continuum.metatype("TRM Category"));
	}

	/** A TRM category under the parent (none when {@code null}); its ID. */
	int category(String name, Integer parent) {
		int id = entity("TRM Category", name);
		if (parent != null) {
			this.jdbc.update("UPDATE entities SET parent_entity_id = ? WHERE id = ?", parent, id);
		}
		return id;
	}

	/** Classifies the entity in the category; the ID of the connection. */
	int classify(int entity, int category) {
		return connect("Classified In", entity, category);
	}

	/** An entity of the metatype; its ID. */
	int entity(String metatype, String name) {
		return this.jdbc.queryForObject("INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, ?) "
				+ "RETURNING id", Integer.class, this.continuum.metatype(metatype), name, person());
	}

	/** Sets an enum property of an entity; a {@code null} value removes it. */
	void setEnum(int entity, String property, String value) {
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_enum) VALUES (?, ?::uuid, ?) "
				+ "ON CONFLICT (entity_id, property_def_id) DO UPDATE SET value_enum = EXCLUDED.value_enum", entity,
				this.continuum.property(property), value);
	}

	/** An ABB of the level "organization" with the architecture governance status (none when {@code null}). */
	int abb(String name, String status) {
		int id = entity("Architecture Building Block", name);
		setEnum(id, "Continuum Level", "organization");
		setEnum(id, "ABB Governance Status", status);
		return id;
	}

	/** An SBB with the SBB governance status (none when {@code null}). */
	int sbb(String name, String status) {
		int id = entity("Solution Building Block", name);
		setEnum(id, "SBB Governance Status", status);
		return id;
	}

	/** An application component. */
	int app(String name) {
		return entity("Application Component", name);
	}

	/** A connection of the type; the ID of its connection entity. */
	int connect(String type, int source, int target) {
		return connectAs(this.continuum.metatype(type), source, target);
	}

	int connectAs(String metatypeId, int source, int target) {
		int id = this.jdbc.queryForObject("INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, ?) "
				+ "RETURNING id", Integer.class, metatypeId, "Connection " + SEQUENCE.incrementAndGet(), person());
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
		return id;
	}

	/**
	 * {@code count} application components named "prefix 000001" and so on, each an instance of the product, by SQL
	 * (large counts, see the export limits); the instance-of connection entities are named "Link <id>".
	 */
	void bulkUses(String prefix, int count, int product) {
		this.jdbc.update("INSERT INTO entities (metatype_id, name, created_by) SELECT ?::uuid, ? || ' ' || lpad(g::text, 6, '0'), ? "
				+ "FROM generate_series(1, ?) g", this.continuum.metatype("Application Component"), prefix, person(),
				count);
		this.jdbc.update("INSERT INTO entities (metatype_id, name, created_by) SELECT ?::uuid, 'Link ' || e.id, ? "
				+ "FROM entities e WHERE e.name LIKE ? AND e.deleted_at IS NULL AND e.metatype_id = ?::uuid",
				this.continuum.metatype("Instance Of"), person(), prefix + " %",
				this.continuum.metatype("Application Component"));
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) "
				+ "SELECT l.id, e.id, ? FROM entities e JOIN entities l ON l.name = 'Link ' || e.id "
				+ "WHERE e.name LIKE ? AND e.metatype_id = ?::uuid AND e.deleted_at IS NULL "
				+ "AND NOT EXISTS (SELECT 1 FROM entity_connections c WHERE c.entity_id = l.id)", product, prefix + " %",
				this.continuum.metatype("Application Component"));
	}

	/** Soft-deletes an entity or a connection entity. */
	void delete(int entity) {
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", person(), entity);
	}

	/** A connection metatype that specializes the given one. */
	String subtype(String base, String name) {
		return this.jdbc.queryForObject("INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id) "
				+ "VALUES (?::uuid, ?, true, ?::uuid) RETURNING id::text", String.class, INSTANCE, unique(name),
				this.continuum.metatype(base));
	}

	/** An element metatype that specializes the given one. */
	String elementSubtype(String base, String name) {
		return this.jdbc.queryForObject("INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id) "
				+ "VALUES (?::uuid, ?, false, ?::uuid) RETURNING id::text", String.class, INSTANCE, unique(name),
				this.continuum.metatype(base));
	}

	/** An entity of the metatype given by ID. */
	int entityOfType(String metatypeId, String name) {
		return this.jdbc.queryForObject("INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, ?) "
				+ "RETURNING id", Integer.class, metatypeId, name, person());
	}

	/** A plateau; its ID. {@code succeeds} and {@code basis} are {@code null} for a baseline. */
	UUID plateau(String name, String status, UUID succeeds, String basis) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO plateaus (id, name, status, succeeds, basis, created_by, valid_to) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)", id, name, status, succeeds, basis, person(),
				"realized".equals(status) ? java.sql.Date.valueOf("2026-01-01") : null);
		return id;
	}

	/** The baseline plateau; created when the database has none. */
	UUID baseline() {
		List<UUID> ids = this.jdbc.queryForList("SELECT id FROM plateaus WHERE status = 'baseline'", UUID.class);
		return ids.isEmpty() ? plateau(unique("Baseline"), "baseline", null, null) : ids.get(0);
	}

	/** A solution in the status, in plateau mode when {@code from} and {@code to} are given. */
	UUID solution(String name, String status, UUID from, UUID to) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO solutions (id, name, status, from_plateau_id, to_plateau_id, owner_id, created_by) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)", id, name, status, from, to, person(), person());
		return id;
	}

	/** A delta {@code retiring} of the entity or connection entity in the solution. */
	void retire(UUID solution, int entity) {
		this.jdbc.update("INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by, created_at) "
				+ "VALUES (?, ?, 'retiring', ?, ?, ?)", UUID.randomUUID(), solution, entity, person(),
				Timestamp.from(Instant.now()));
	}

	/**
	 * A delta {@code modified} of the entity that sets the enum property to the value ({@code null} removes it); a
	 * delta of the same entity in the solution is reused. {@code changedAt} orders several deltas.
	 */
	void modifyEnum(UUID solution, int entity, String property, String value, Instant changedAt) {
		List<UUID> existing = this.jdbc.queryForList(
				"SELECT id FROM entity_deltas WHERE solution_id = ? AND entity_id = ?", UUID.class, solution, entity);
		UUID delta = existing.isEmpty() ? UUID.randomUUID() : existing.get(0);
		if (existing.isEmpty()) {
			this.jdbc.update("INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by, created_at) "
					+ "VALUES (?, ?, 'modified', ?, ?, ?)", delta, solution, entity, person(), Timestamp.from(changedAt));
		}
		this.jdbc.update("INSERT INTO entity_delta_property_values (id, delta_id, property_def_id, after_value_enum) "
				+ "VALUES (?, ?, ?::uuid, ?)", UUID.randomUUID(), delta, this.continuum.property(property), value);
	}

	void modifyEnum(UUID solution, int entity, String property, String value) {
		modifyEnum(solution, entity, property, value, Instant.now());
	}

	/** Restricts the property to the role {@code governance-reader}; nobody of the tests holds it. */
	void restrict(String property) {
		this.jdbc.update("INSERT INTO authorization_roles (id, name) VALUES ('governance-reader', 'Governance reader') "
				+ "ON CONFLICT DO NOTHING");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid",
				this.continuum.property(property));
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) "
				+ "VALUES (?::uuid, 'governance-reader', 'read') ON CONFLICT DO NOTHING",
				this.continuum.property(property));
	}

	/** Lets the role override the visibility of restricted properties. */
	void override(String role, boolean on) {
		this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = ? WHERE id = ?", on, role);
	}

	/** Makes the property public again. */
	void open(String property) {
		this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid",
				this.continuum.property(property));
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid",
				this.continuum.property(property));
	}

}
