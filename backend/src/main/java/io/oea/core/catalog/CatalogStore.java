package io.oea.core.catalog;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Catalogs (ADR-030). The name is unique on {@code lower(btrim(name))}; an insert with a
 * taken name fails with a {@link org.springframework.dao.DuplicateKeyException} on the index
 * {@link #NAME_INDEX}.
 */
@Repository
public class CatalogStore {

	/** Unique index of the catalog names. */
	public static final String NAME_INDEX = "catalogs_name";

	private static final String SELECT = """
			SELECT c.id, c.name, c.description, c.primary_metatype_id, m.name, c.default_join_mode, c.scope,
			       c.created_by, p.name, c.created_at, c.last_modified_at, c.config -> 'columns',
			       c.config -> 'joinDefinitions', c.config -> 'savedViews', c.config -> 'savedFilters', c.version
			FROM catalogs c
			JOIN metatypes m ON m.id = c.primary_metatype_id
			JOIN persons p ON p.id = c.created_by""";

	private static final String VISIBLE = "(c.scope = 'instance' OR c.created_by = ?)";

	private final JdbcTemplate jdbc;

	public CatalogStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * A stored catalog with the current name of its primary metatype and its creator; the
	 * configuration lists as JSON arrays.
	 */
	public record StoredCatalog(UUID id, String name, String description, UUID primaryMetatypeId,
			String primaryMetatypeName, String defaultJoinMode, String scope, long createdById, String createdByName,
			Instant createdAt, Instant lastModifiedAt, String columnsJson, String joinsJson, String savedViewsJson,
			String savedFiltersJson, int version) {
	}

	/** Fields of a new catalog. */
	public record NewCatalog(String name, String description, UUID primaryMetatypeId, String defaultJoinMode,
			String scope) {
	}

	/** Stores the catalog with empty configuration lists and returns its ID. */
	public UUID create(NewCatalog catalog, long personId, Instant now) {
		Timestamp at = Timestamp.from(now);
		return this.jdbc.queryForObject("""
				INSERT INTO catalogs (name, description, primary_metatype_id, default_join_mode, scope, created_by,
				                      created_at, last_modified_by, last_modified_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""", UUID.class, catalog.name(), catalog.description(),
				catalog.primaryMetatypeId(), catalog.defaultJoinMode(), catalog.scope(), personId, at, personId, at);
	}

	/** Instance catalogs and the person's own personal catalogs, ordered by name. */
	public List<StoredCatalog> visibleTo(long personId) {
		return this.jdbc.query(SELECT + " WHERE " + VISIBLE + " ORDER BY lower(c.name), c.id", CatalogStore::catalog,
				personId);
	}

	/** A catalog of the solution browser. */
	public record BrowseRow(UUID id, String name) {
	}

	/** The number of catalogs the person sees (design D2 of us-132-solution-browser). */
	public int countVisible(long personId) {
		return this.jdbc.queryForObject("SELECT count(*) FROM catalogs c WHERE " + VISIBLE, Integer.class, personId);
	}

	/** One page of the catalogs the person sees, by name regardless of case, then by ID. */
	public List<BrowseRow> pageVisible(long personId, int limit, long offset) {
		return this.jdbc.query("SELECT c.id, c.name FROM catalogs c WHERE " + VISIBLE
				+ " ORDER BY lower(c.name), c.id LIMIT ? OFFSET ?",
				(rs, row) -> new BrowseRow(rs.getObject(1, UUID.class), rs.getString(2)), personId, limit, offset);
	}

	/** The catalogs with scope {@code instance}, ordered by name (portal, s9-portal-catalogs D1). */
	public List<StoredCatalog> shared() {
		return this.jdbc.query(SELECT + " WHERE c.scope = 'instance' ORDER BY lower(c.name), c.id",
				CatalogStore::catalog);
	}

	/** An active entity of a catalog's primary metatype, by ID and name only. */
	public record EntityName(int id, String name) {
	}

	/** The number of active entities of exactly the metatype (design D2 of us-175-portal-frame). */
	public int countActiveEntities(UUID metatypeId) {
		return this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE metatype_id = ? AND deleted_at IS NULL",
				Integer.class, metatypeId);
	}

	/** One page of the active entities of exactly the metatype, by name regardless of case, then by ID. */
	public List<EntityName> pageActiveEntities(UUID metatypeId, int limit, long offset) {
		return this.jdbc.query("""
				SELECT id, name FROM entities WHERE metatype_id = ? AND deleted_at IS NULL
				ORDER BY lower(name), id LIMIT ? OFFSET ?""",
				(rs, row) -> new EntityName(rs.getInt(1), rs.getString(2)), metatypeId, limit, offset);
	}

	/** The catalogs with these IDs, whatever their visibility; unknown IDs are absent (one query). */
	public List<StoredCatalog> findAll(java.util.Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query(SELECT + " WHERE c.id = ANY (?)", CatalogStore::catalog, (Object) ids.toArray(UUID[]::new));
	}

	/** The catalog if it exists and is visible to the person. */
	public Optional<StoredCatalog> findVisible(UUID id, long personId) {
		return this.jdbc.query(SELECT + " WHERE c.id = ? AND " + VISIBLE, CatalogStore::catalog, id, personId)
			.stream()
			.findFirst();
	}

	/** The catalog whatever its visibility; the caller decides what the person may see. */
	public Optional<StoredCatalog> find(UUID id) {
		return this.jdbc.query(SELECT + " WHERE c.id = ?", CatalogStore::catalog, id).stream().findFirst();
	}

	/** The catalog as {@link #find}, locked until the transaction ends (row lock of the catalog). */
	public Optional<StoredCatalog> findForUpdate(UUID id) {
		return this.jdbc.query(SELECT + " WHERE c.id = ? FOR UPDATE OF c", CatalogStore::catalog, id)
			.stream()
			.findFirst();
	}

	/** Keeps the catalog from being deleted until the transaction ends; other changes of it go on. */
	public void keep(UUID id) {
		this.jdbc.queryForList("SELECT id FROM catalogs WHERE id = ? FOR KEY SHARE", UUID.class, id);
	}

	/** Deletes the catalog with its columns, joins, filters and views (US-184). */
	public void delete(UUID id) {
		this.jdbc.update("DELETE FROM catalogs WHERE id = ?", id);
	}

	/**
	 * Replaces name, description and scope and records the change (US-174, US-184). A name another catalog has, in any case, is
	 * rejected by the unique index {@link #NAME_INDEX} ({@code DuplicateKeyException}); the catalog itself does not
	 * count.
	 */
	public void update(UUID id, String name, String description, String scope, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE catalogs SET name = ?, description = ?, scope = ?, last_modified_at = ?, last_modified_by = ?,
				    version = version + 1 WHERE id = ?""", name, description, scope, Timestamp.from(now), personId, id);
	}

	/** Replaces the configured columns (a JSON array) and records the change (US-047). */
	public void updateColumns(UUID id, String columnsJson, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE catalogs SET config = jsonb_set(config, '{columns}', ?::jsonb), last_modified_at = ?,
				    last_modified_by = ?, version = version + 1 WHERE id = ?""", columnsJson, Timestamp.from(now), personId, id);
	}

	/**
	 * Replaces the join definitions, the saved views and the saved filters (JSON arrays) and
	 * records the change (US-048); the saved views and filters change when a removed join leaves
	 * overrides or expressions behind.
	 */
	public void updateJoins(UUID id, String joinsJson, String savedViewsJson, String savedFiltersJson, long personId,
			Instant now) {
		this.jdbc.update("""
				UPDATE catalogs SET config = jsonb_set(jsonb_set(jsonb_set(config, '{joinDefinitions}', ?::jsonb),
				    '{savedViews}', ?::jsonb), '{savedFilters}', ?::jsonb), last_modified_at = ?, last_modified_by = ?,
				    version = version + 1
				WHERE id = ?""", joinsJson, savedViewsJson, savedFiltersJson, Timestamp.from(now), personId, id);
	}

	/** Replaces the saved views (a JSON array) and records the change (US-053). */
	public void updateSavedViews(UUID id, String savedViewsJson, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE catalogs SET config = jsonb_set(config, '{savedViews}', ?::jsonb), last_modified_at = ?,
				    last_modified_by = ?, version = version + 1 WHERE id = ?""", savedViewsJson, Timestamp.from(now), personId, id);
	}

	/** Replaces the saved filters (a JSON array) and records the change (US-052). */
	public void updateSavedFilters(UUID id, String savedFiltersJson, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE catalogs SET config = jsonb_set(config, '{savedFilters}', ?::jsonb), last_modified_at = ?,
				    last_modified_by = ?, version = version + 1 WHERE id = ?""", savedFiltersJson, Timestamp.from(now), personId, id);
	}

	/**
	 * Whether the metatype is a connection, if it exists in the metamodel configuration;
	 * empty if it does not.
	 */
	public Optional<Boolean> isConnection(UUID metatypeId, UUID configId) {
		return this.jdbc
			.queryForList("SELECT is_connection FROM metatypes WHERE id = ? AND config_id = ?", Boolean.class,
					metatypeId, configId)
			.stream()
			.findFirst();
	}

	/** Whether a metatype with this ID exists in the metamodel configuration. */
	public boolean metatypeExists(UUID metatypeId, UUID configId) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM metatypes WHERE id = ? AND config_id = ?)", Boolean.class, metatypeId,
				configId));
	}

	private static StoredCatalog catalog(ResultSet rs, int rowNum) throws SQLException {
		return new StoredCatalog(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
				rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6), rs.getString(7), rs.getLong(8),
				rs.getString(9), rs.getTimestamp(10).toInstant(), rs.getTimestamp(11).toInstant(), rs.getString(12),
				rs.getString(13), rs.getString(14), rs.getString(15), rs.getInt(16));
	}

}
