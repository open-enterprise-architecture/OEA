package io.oea.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.deletion.EntityDeletions;
import io.oea.app.entity.EntityBatch;
import io.oea.app.entity.EntityInput;
import io.oea.app.security.OeaPrincipal;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Design D7 of us-182-read-audit-log, spec platform/audit-value-encryption "No names of modeled persons in the audit
 * trail": no audit record holds the name of an entity of the person metatype (a metatype named "person" or the
 * configured person metatype), the change of the name is recorded without values, and an entity of another metatype
 * keeps its names.
 */
@SpringBootTest
class ModeledPersonsAuditTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Autowired
	private EntityBatch batch;

	@Autowired
	private EntityDeletions deletions;

	@Autowired
	private AuditWriter writer;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PlatformTransactionManager transactions;

	private OeaPrincipal principal;

	private String tag;

	private UUID named;

	private UUID configured;

	private UUID other;

	@BeforeEach
	void instance() {
		this.tag = UUID.randomUUID().toString().substring(0, 8);
		long account = this.jdbc.queryForObject("""
				INSERT INTO persons (person_type, name, status) VALUES ('service-account', ?, 'active') RETURNING id""",
				Long.class, "Writer " + this.tag);
		this.principal = OeaPrincipal.serviceAccount(account, UUID.randomUUID(), "Writer " + this.tag, Instant.now());
		// the metatype named "person" exists once; later tests find it
		this.named = this.jdbc.query("SELECT id FROM metatypes WHERE lower(name) = 'person'", (rs, n) -> rs.getObject(1, UUID.class))
			.stream()
			.findFirst()
			.orElseGet(() -> metatype("Person"));
		this.configured = metatype("Employee " + this.tag);
		this.other = metatype("Application " + this.tag);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", this.configured);
	}

	@ParameterizedTest
	@ValueSource(strings = { "named", "configured" })
	void aPersonIsCreatedRenamedChangedAndDeletedWithoutItsName(String kind) {
		UUID metatype = kind.equals("named") ? this.named : this.configured;
		String first = "Petra Muster " + this.tag + kind;
		String second = "Petra Beispiel " + this.tag + kind;
		int id = create(first, metatype);
		update(id, 1, second, "A description");
		update(id, 2, null, "Another description");
		this.deletions.delete(this.principal, id, version(id));
		this.deletions.undelete(this.principal, id, version(id));
		assertThat(events(id)).extracting((row) -> row.get("event_type"))
			.contains("entity.created", "entity.updated", "entity.deleted", "entity.undeleted");
		assertNoName(id, first, second);
		// the change of the name is recorded, without values
		assertThat(this.jdbc.queryForList("""
				SELECT c.old_value, c.new_value FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND e.event_type = 'entity.updated' AND c.property_name = 'name'""", id))
			.singleElement()
			.satisfies((row) -> assertThat(row.values()).containsOnlyNulls());
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND e.event_type = 'entity.created' AND c.property_name = 'name'
				AND c.new_value IS NULL""", Integer.class, id)).isOne();
		// the description is no name
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND c.property_name = 'description' AND c.new_value = 'Another description'""",
				Integer.class, id)).isOne();
		// the entity history keeps the names
		assertThat(this.jdbc.queryForList("SELECT name FROM entities WHERE id = ?", String.class, id)).containsExactly(second);
	}

	@Test
	void anEntityOfAnotherMetatypeKeepsBothNames() {
		String first = "SAP ERP " + this.tag;
		String second = "SAP S4 " + this.tag;
		int id = create(first, this.other);
		update(id, 1, second, null);
		assertThat(this.jdbc.queryForList("SELECT entity_name FROM audit.events WHERE entity_id = ? ORDER BY id", String.class,
				id)).containsExactly(first, second);
		assertThat(this.jdbc.queryForList("""
				SELECT c.old_value || '>' || c.new_value FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND e.event_type = 'entity.updated' AND c.property_name = 'name'""", String.class, id))
			.containsExactly(first + ">" + second);
	}

	@Test
	void theWriterAppliesTheRuleToEveryPathOfEntityEvents() {
		int person = create("Direct Person " + this.tag, this.named);
		int thing = create("Direct Thing " + this.tag, this.other);
		AuditEvent.Change change = new AuditEvent.Change(null, "name", true, "Old Name", "New Name");
		AuditEvent entityEvent = event("entity.updated", Map.of("version", 3));
		this.writer.append(entityEvent, new AuditEvent.EntityTarget(person, "Old Name"), AuditEvent.Agent.NONE, List.of(change));
		this.writer.appendAll(List.of(
				new AuditWriter.EntityEvent(entityEvent, new AuditEvent.EntityTarget(person, "Old Name"), AuditEvent.Agent.NONE,
						List.of(change)),
				new AuditWriter.EntityEvent(entityEvent, new AuditEvent.EntityTarget(thing, "Old Name"), AuditEvent.Agent.NONE,
						List.of(change))));
		assertThat(this.jdbc.queryForList("SELECT entity_name FROM audit.events WHERE entity_id = ? AND details ->> 'version' = '3'",
				String.class, person)).hasSize(2).containsOnlyNulls();
		assertThat(this.jdbc.queryForList("SELECT entity_name FROM audit.events WHERE entity_id = ? AND details ->> 'version' = '3'",
				String.class, thing)).containsExactly("Old Name");
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND c.old_value IS NOT NULL""", Integer.class, person)).isZero();
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND c.old_value = 'Old Name' AND c.new_value = 'New Name'""", Integer.class, thing))
			.isOne();
	}

	@Test
	void solutionAndDocumentationEventsNameNoPerson() {
		int person = create("Delta Person " + this.tag, this.named);
		AuditEvent.Change change = new AuditEvent.Change(null, "name", true, "Delta Old", "Delta New");
		// a delta that is new (names its metatype), a modified one (names its entity), a document of a subject
		this.writer.append(event("solution.delta-added",
				Map.of("deltaType", "new", "metatypeId", this.named.toString(), "name", "Delta New")), List.of(change));
		this.writer.append(event("solution.delta-updated", Map.of("deltaType", "modified", "entityId", person)),
				List.of(change));
		this.writer.append(event("documentation.document-reassigned",
				Map.of("subjectName", "Delta Old", "metatypeId", this.configured.toString())));
		this.writer.append(event("solution.delta-added",
				Map.of("deltaType", "new", "metatypeId", this.other.toString(), "name", "Thing Name")),
				List.of(new AuditEvent.Change(null, "name", true, null, "Thing Name")));
		List<Map<String, Object>> rows = this.jdbc.queryForList("""
				SELECT e.event_type, e.details::text AS details, c.old_value, c.new_value FROM audit.events e
				LEFT JOIN audit.event_changes c ON c.event_id = e.id
				WHERE e.event_type IN ('solution.delta-added', 'solution.delta-updated', 'documentation.document-reassigned')
				AND (e.details::text LIKE '%Delta%' OR e.details::text LIKE '%Thing%' OR c.old_value LIKE 'Delta%'
				     OR c.new_value LIKE 'Delta%' OR c.new_value = 'Thing Name' OR e.details::text LIKE '%' || ? || '%')
				""", this.tag);
		String persons = rows.stream().filter((row) -> !row.get("details").toString().contains("Thing")
				&& !String.valueOf(row.get("new_value")).contains("Thing")).toList().toString();
		assertThat(persons).doesNotContain("Delta Old", "Delta New");
		assertThat(rows.toString()).contains("Thing Name");
	}

	// helpers

	private static AuditEvent event(String type, Map<String, Object> details) {
		return new AuditEvent(type, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS,
				AuditEvent.Source.API, new AuditEvent.Actor("system", null, null), "solution", "x", details);
	}

	private int create(String name, UUID metatype) {
		return inTransaction(() -> this.batch.createInTransaction(this.principal,
				List.of(new EntityInput(name, metatype, null, null, null, null, null, List.of())), AuditEvent.Agent.NONE))
			.items()
			.get(0)
			.entityId();
	}

	private void update(int id, int version, String name, String description) {
		inTransaction(() -> this.batch.updateInTransaction(this.principal,
				List.of(new EntityBatch.EntityUpdate(id, version, name, description, null)), AuditEvent.Agent.NONE));
	}

	private long version(int id) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Long.class, id);
	}

	private List<Map<String, Object>> events(int id) {
		return this.jdbc.queryForList("SELECT id, event_type, entity_name FROM audit.events WHERE entity_id = ? ORDER BY id", id);
	}

	/** No column of an event of the entity, no change and no detail holds one of the names. */
	private void assertNoName(int id, String... names) {
		for (String name : names) {
			assertThat(this.jdbc.queryForObject("""
					SELECT count(*) FROM audit.events e WHERE e.entity_id = ? AND (e.entity_name = ?
					OR e.details::text LIKE '%' || ? || '%' OR e.target_id LIKE '%' || ? || '%')""", Integer.class, id, name,
					name, name)).as("event holding " + name).isZero();
			assertThat(this.jdbc.queryForObject("""
					SELECT count(*) FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
					WHERE e.entity_id = ? AND (c.old_value = ? OR c.new_value = ?)""", Integer.class, id, name, name))
				.as("change holding " + name)
				.isZero();
		}
	}

	private <T> T inTransaction(java.util.function.Supplier<T> action) {
		return new TransactionTemplate(this.transactions).execute((status) -> action.get());
	}

	private UUID metatype(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, name);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-modeled-persons").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
