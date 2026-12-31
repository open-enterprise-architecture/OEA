package io.oea.app.audit;

import static io.oea.app.audit.AuditLogSupport.EVENTS;
import static io.oea.app.audit.AuditLogSupport.get;
import static io.oea.app.audit.AuditLogSupport.ok;
import static io.oea.app.audit.AuditLogSupport.personOf;
import static io.oea.app.audit.AuditLogSupport.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditValueCipher;
import io.oea.audit.AuditWriter;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;

/**
 * Specs "Details of an event" and "Restricted values in the audit log" of us-182-read-audit-log
 * (design D3), on an own database: the rule per change of the table of D3, the override audit, the
 * destroyed key and the IP address. Max holds only the role {@code auditor}; Petra also a role that
 * reads {@code investmentCost}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Timeout(120)
class AuditLogDetailsTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String COST_READER = "cost-reader";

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
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@Autowired
	private AuditWriter audit;

	@Autowired
	private AuditValueCipher cipher;

	private TestPrincipals principals;

	private TestSession max;

	private TestSession petra;

	private long annaId;

	private UUID application;

	private UUID assignment;

	private UUID actor;

	@BeforeEach
	void people() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.jdbc.update("""
				INSERT INTO authorization_roles (id, name) VALUES (?, ?) ON CONFLICT (id) DO NOTHING""", COST_READER,
				COST_READER);
		this.max = this.principals.personWithIdpRole("auditor");
		this.petra = this.principals.personWithIdpRoles("auditor", COST_READER);
		this.annaId = AuditLogSupport.person(this.jdbc, "Anna " + suffix());
		this.application = metatype("Application", false);
		this.actor = metatype("Business Actor", false);
		this.assignment = metatype("Domain Assignment", true);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ?", this.actor);
	}

	// Requirement: Details of an event

	@Test
	void aHolderOfTheRoleAuditorOnlyReadsPublicValuesAndSystemFields() {
		UUID vendor = property("Vendor", "public");
		int sap = entity(this.application, "SAP ERP");
		long event = write(sap, "entity.updated", new AuditEvent.Change(vendor, "Vendor", false, "SAP", "SAP SE"),
				new AuditEvent.Change(null, "name", true, "SAP", "SAP ERP"),
				new AuditEvent.Change(null, "Note", false, null, "plain without definition"));
		assertThat(permissionsOf(this.max)).containsExactly("audit:read");

		JsonNode body = ok(get(this.mvc, this.max, EVENTS + "/" + event + "/changes"));
		assertThat(body.path("id").asLong()).isEqualTo(event);
		assertThat(body.path("changes")).hasSize(3);
		JsonNode change = body.path("changes").get(0);
		assertThat(change.path("propertyName").asString()).isEqualTo("Vendor");
		assertThat(change.path("propertyDefinitionId").asString()).isEqualTo(vendor.toString());
		assertThat(change.path("oldValue").asString()).isEqualTo("SAP");
		assertThat(change.path("newValue").asString()).isEqualTo("SAP SE");
		assertThat(change.path("redacted").asBoolean()).isFalse();
		assertThat(change.path("unreadable").asBoolean()).isFalse();
		assertThat(body.path("changes").get(1).path("isSystemField").asBoolean()).isTrue();
		assertThat(body.path("changes").get(1).path("newValue").asString()).isEqualTo("SAP ERP");
		assertThat(body.path("changes").get(2).path("newValue").asString()).isEqualTo("plain without definition");
		assertThat(body.path("changes").get(2).path("oldValue").isNull()).isTrue();
		assertThat(overrideEvents(event)).isZero();
	}

	@Test
	void theEventShowsItsDetailsTheIpAddressAndTheChainFieldsAndNamesTheActor() {
		UUID agent = UUID.randomUUID();
		long event = this.jdbc.queryForObject("""
				INSERT INTO audit.events (event_type, event_category, severity, outcome, source, source_ip, request_id,
				    actor_type, actor_person_id, agent_id, agent_label, agent_run, target_type, target_id, details,
				    chain_seq, hash_version, prev_hash, record_hash)
				VALUES ('auth.login', 'security', 'info', 'success', 'API', '203.0.113.9'::inet, 'req-1', 'person', ?,
				    ?, 'ci-bot', 'run-7', 'person', ?, '{"method": "password", "count": 3}'::jsonb, 0, 0, ''::bytea,
				    ''::bytea) RETURNING id""", Long.class, this.annaId, agent.toString(),
				String.valueOf(this.annaId));
		JsonNode body = ok(get(this.mvc, this.max, EVENTS + "/" + event + "/changes"));
		assertThat(body.path("sourceIp").asString()).isEqualTo("203.0.113.9");
		assertThat(body.path("requestId").asString()).isEqualTo("req-1");
		assertThat(body.path("agentId").asString()).isEqualTo(agent.toString());
		assertThat(body.path("agentLabel").asString()).isEqualTo("ci-bot");
		assertThat(body.path("agentRun").asString()).isEqualTo("run-7");
		assertThat(body.path("source").asString()).isEqualTo("API");
		assertThat(body.path("details").path("method").asString()).isEqualTo("password");
		assertThat(body.path("details").path("count").asInt()).isEqualTo(3);
		assertThat(body.path("recordHash").asString()).matches("[0-9a-f]{64}");
		assertThat(body.path("chainSeq").asLong()).isPositive();
		assertThat(body.path("actorType").asString()).isEqualTo("person");
		assertThat(body.path("actorDisplayName").asString()).startsWith("Anna ");
		assertThat(body.path("changes")).isEmpty();
		// the IP address is not part of the list
		JsonNode item = ok(get(this.mvc, this.max, EVENTS + "?actorType=person&actorRef=" + this.annaId))
			.path("items").get(0);
		assertThat(item.toString()).doesNotContain("203.0.113.9");
	}

	@Test
	void anEventWithoutDetailsHasNullDetails() {
		long event = write(null, "entity.updated");
		assertThat(ok(get(this.mvc, this.max, EVENTS + "/" + event + "/changes")).path("details").isNull()).isTrue();
	}

	@ParameterizedTest
	@CsvSource({ "0,400", "-1,400", "99999999,404", "9223372036854775807,404" })
	void anIdBelowOneIsRejectedAndAnUnknownEventIsNotFound(long id, int status) {
		assertThat(get(this.mvc, this.max, EVENTS + "/" + id + "/changes").getResponse().getStatus())
			.isEqualTo(status);
	}

	@Test
	void theFirstEventIdIsAcceptedAsTheLowestValidId() {
		long first = this.jdbc.queryForObject("SELECT min(id) FROM audit.events", Long.class);
		assertThat(first).isGreaterThanOrEqualTo(1);
		assertThat(get(this.mvc, this.max, EVENTS + "/" + first + "/changes")).hasStatus(HttpStatus.OK);
	}

	// Requirement: Restricted values in the audit log

	@Test
	void restrictedPropertyIsRedactedWithoutItsRoleAndShownWithIt() {
		UUID cost = restricted("Investment Cost");
		int sap = entity(this.application, "SAP ERP");
		long event = write(sap, "entity.updated", new AuditEvent.Change(cost, "Investment Cost", false, "100", "120"));
		// stored encrypted
		assertThat(this.jdbc.queryForObject(
				"SELECT value_protection FROM audit.event_changes WHERE event_id = ?", String.class, event))
			.isEqualTo("encrypted");

		JsonNode hidden = change(this.max, event, 0);
		assertThat(hidden.path("propertyName").asString()).isEqualTo("Investment Cost");
		assertThat(hidden.path("redacted").asBoolean()).isTrue();
		assertThat(hidden.path("oldValue").isNull()).isTrue();
		assertThat(hidden.path("newValue").isNull()).isTrue();
		assertThat(hidden.toString()).doesNotContain("100").doesNotContain("120");

		JsonNode shown = change(this.petra, event, 0);
		assertThat(shown.path("redacted").asBoolean()).isFalse();
		assertThat(shown.path("oldValue").asString()).isEqualTo("100");
		assertThat(shown.path("newValue").asString()).isEqualTo("120");
		assertThat(overrideEvents(event)).as("a read role is no override").isZero();
	}

	@Test
	void aPropertyRestrictedAfterTheEventIsRedactedAlsoWhenStoredAsPlaintext() {
		UUID vendor = property("Vendor", "public");
		int sap = entity(this.application, "SAP ERP");
		long event = write(sap, "entity.updated", new AuditEvent.Change(vendor, "Vendor", false, "SAP", "Oracle"));
		assertThat(this.jdbc.queryForObject("SELECT value_protection FROM audit.event_changes WHERE event_id = ?",
				String.class, event)).isEqualTo("plain");
		assertThat(change(this.max, event, 0).path("newValue").asString()).isEqualTo("Oracle");
		restrict(vendor);
		JsonNode hidden = change(this.max, event, 0);
		assertThat(hidden.path("redacted").asBoolean()).isTrue();
		assertThat(hidden.path("oldValue").isNull()).isTrue();
		assertThat(hidden.toString()).doesNotContain("Oracle");
		assertThat(change(this.petra, event, 0).path("newValue").asString()).isEqualTo("Oracle");
	}

	@Test
	void aRetiredDefinitionKeepsItsRule() {
		UUID cost = restricted("Retired Cost");
		int sap = entity(this.application, "SAP ERP");
		long event = write(sap, "entity.updated", new AuditEvent.Change(cost, "Retired Cost", false, "1", "2"));
		this.jdbc.update("UPDATE property_definitions SET retired_at = now() WHERE id = ?", cost);
		assertThat(change(this.max, event, 0).path("redacted").asBoolean()).isTrue();
		assertThat(change(this.petra, event, 0).path("newValue").asString()).isEqualTo("2");
	}

	@Test
	void aDeletedDefinitionShowsAPlainValueAndRedactsAnEncryptedOne() {
		UUID cost = restricted("Deleted Cost");
		UUID vendor = property("Deleted Vendor", "public");
		int sap = entity(this.application, "SAP ERP");
		long encrypted = write(sap, "entity.updated", new AuditEvent.Change(cost, "Deleted Cost", false, "1", "2"));
		long plain = write(sap, "entity.updated", new AuditEvent.Change(vendor, "Deleted Vendor", false, "a", "b"));
		this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?", cost);
		this.jdbc.update("DELETE FROM property_definitions WHERE id IN (?, ?)", cost, vendor);

		for (TestSession reader : List.of(this.max, this.petra)) {
			JsonNode hidden = change(reader, encrypted, 0);
			assertThat(hidden.path("redacted").asBoolean()).isTrue();
			assertThat(hidden.path("oldValue").isNull()).isTrue();
			assertThat(hidden.path("unreadable").asBoolean()).isFalse();
			JsonNode shown = change(reader, plain, 0);
			assertThat(shown.path("redacted").asBoolean()).isFalse();
			assertThat(shown.path("newValue").asString()).isEqualTo("b");
		}
	}

	@Test
	void aConnectionScopedPropertyIsShownInTheScopeOfTheReaderOnly() {
		UUID owner = scoped("Owner contact");
		int sap = entity(this.application, "SAP ERP");
		int crm = entity(this.application, "CRM");
		int element = entity(this.actor, "Max element");
		connect(element, sap);
		TestSession linked = this.principals.personWithIdpRole("auditor");
		this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", element, personOf(this.jdbc, linked));
		long onSap = write(sap, "entity.updated", new AuditEvent.Change(owner, "Owner contact", false, "a", "b"));
		long onCrm = write(crm, "entity.updated", new AuditEvent.Change(owner, "Owner contact", false, "c", "d"));
		long withoutEntity = this.audit.append(new AuditEvent("solution.delta-updated", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, actorOf(),
				"solution", UUID.randomUUID().toString(), Map.of()),
				List.of(new AuditEvent.Change(owner, "Owner contact", false, "e", "f"))).id();

		assertThat(change(linked, onSap, 0).path("newValue").asString()).isEqualTo("b");
		assertThat(change(linked, onCrm, 0).path("redacted").asBoolean()).isTrue();
		assertThat(change(linked, onCrm, 0).path("newValue").isNull()).isTrue();
		// no entity: no scope applies
		assertThat(change(linked, withoutEntity, 0).path("redacted").asBoolean()).isTrue();
		// without a link nothing is in scope
		assertThat(change(this.max, onSap, 0).path("redacted").asBoolean()).isTrue();
	}

	@Test
	void anOverrideRoleReadsAndEveryReadIsAuditedOnceWithTheChannelAuditLog() {
		UUID cost = restricted("Override Cost");
		UUID second = restricted("Override Cost B");
		int sap = entity(this.application, "SAP ERP");
		long event = write(sap, "entity.updated", new AuditEvent.Change(cost, "Override Cost", false, "10", "20"),
				new AuditEvent.Change(second, "Override Cost B", false, "30", "40"));
		long withoutEntity = this.audit.append(new AuditEvent("solution.delta-updated", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, actorOf(), "solution",
				UUID.randomUUID().toString(), Map.of()),
				List.of(new AuditEvent.Change(cost, "Override Cost", false, "x", "y"))).id();
		String role = "override-" + suffix();
		this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)",
				role, role);
		TestSession reader = this.principals.personWithIdpRoles("auditor", role);
		long readerId = personOf(this.jdbc, reader);

		JsonNode body = ok(get(this.mvc, reader, EVENTS + "/" + event + "/changes"));
		assertThat(body.path("changes").get(0).path("newValue").asString()).isEqualTo("20");
		assertThat(body.path("changes").get(1).path("newValue").asString()).isEqualTo("40");
		assertThat(overrideEvents(event)).isOne();
		var row = this.jdbc.queryForMap("""
				SELECT event_category, severity, outcome, actor_person_id, target_type, target_id, details::text AS details
				FROM audit.events WHERE event_type = 'property-override-access' AND target_id = ?""",
				String.valueOf(event));
		assertThat(row).containsEntry("target_type", "audit-event")
			.containsEntry("actor_person_id", readerId)
			.containsEntry("event_category", "security");
		JsonNode details = json(row.get("details").toString());
		assertThat(details.path("channel").asString()).isEqualTo("audit-log");
		assertThat(details.path("page").asInt()).isZero();
		assertThat(details.path("properties")).hasSize(2);
		assertThat(details.path("properties").get(0).path("propertyDefId").asString()).isEqualTo(cost.toString());
		assertThat(details.path("properties").get(0).path("property").asString()).isEqualTo("Override Cost");
		assertThat(details.path("properties").get(0).path("entityIds").get(0).asInt()).isEqualTo(sap);
		// the audit.read of the session was written by the same request without waiting on the chain lock
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'audit.read' AND actor_person_id = ?",
				Integer.class, readerId)).isOne();
		// an event without an entity names no entity
		ok(get(this.mvc, reader, EVENTS + "/" + withoutEntity + "/changes"));
		assertThat(this.jdbc.queryForObject("""
				SELECT details -> 'properties' -> 0 -> 'entityIds' FROM audit.events
				WHERE event_type = 'property-override-access' AND target_id = ?""", String.class,
				String.valueOf(withoutEntity))).isEqualTo("[]");
		// the read of a public property writes none
		UUID vendor = property("Override Vendor", "public");
		long publicEvent = write(sap, "entity.updated", new AuditEvent.Change(vendor, "Override Vendor", false, "1", "2"));
		ok(get(this.mvc, reader, EVENTS + "/" + publicEvent + "/changes"));
		assertThat(overrideEvents(publicEvent)).isZero();
	}

	@Test
	void aDestroyedKeyAndADamagedCiphertextAreUnreadableAndTheRestOfTheEventIsShown() throws SQLException {
		UUID cost = restricted("Sealed Cost");
		UUID vendor = property("Sealed Vendor", "public");
		int sap = entity(this.application, "SAP ERP");
		long damaged = write(sap, "entity.updated", new AuditEvent.Change(cost, "Sealed Cost", false, "1", "2"),
				new AuditEvent.Change(vendor, "Sealed Vendor", false, "v1", "v2"));
		long destroyed = write(sap, "entity.updated", new AuditEvent.Change(cost, "Sealed Cost", false, "3", "4"),
				new AuditEvent.Change(vendor, "Sealed Vendor", false, "w1", "w2"));
		String keyId = this.jdbc.queryForObject("SELECT key_id FROM audit.event_changes WHERE event_id = ? AND key_id IS NOT NULL",
				String.class, destroyed);
		ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
			.getLogger(AuditLog.class);
		ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> logs = new ch.qos.logback.core.read.ListAppender<>();
		logs.start();
		logger.addAppender(logs);
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			// the ciphertext of the first event is altered: the key is there, the value does not decrypt
			statement.execute("UPDATE audit.event_changes SET new_value_enc = set_byte(new_value_enc, 14, "
					+ "get_byte(new_value_enc, 14) # 1) WHERE event_id = " + damaged + " AND key_id IS NOT NULL");
			ok(get(this.mvc, this.petra, EVENTS + "/" + damaged + "/changes"));
			assertThat(logs.list).hasSize(1);
			assertThat(logs.list.getFirst().getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
			assertThat(logs.list.getFirst().getFormattedMessage())
				.contains("of the audit event " + damaged + " cannot be decrypted")
				.doesNotContain("Sealed Cost");
			// the key row of the second event is destroyed: no warning, the key is simply gone
			statement.execute("DELETE FROM audit.value_keys WHERE key_id = '" + keyId + "'");
			this.cipher.forget();
			logs.list.clear();
			ok(get(this.mvc, this.petra, EVENTS + "/" + destroyed + "/changes"));
			assertThat(logs.list).as("a missing key row is no warning").isEmpty();
		}
		finally {
			logger.detachAppender(logs);
		}
		for (long event : List.of(damaged, destroyed)) {
			JsonNode body = ok(get(this.mvc, this.petra, EVENTS + "/" + event + "/changes"));
			// plain changes are stored before encrypted ones
			JsonNode lost = body.path("changes").get(1);
			JsonNode rest = body.path("changes").get(0);
			assertThat(lost.path("unreadable").asBoolean()).as("event " + event + " " + body).isTrue();
			assertThat(lost.path("redacted").asBoolean()).isFalse();
			assertThat(lost.path("oldValue").isNull()).isTrue();
			assertThat(lost.path("newValue").isNull()).isTrue();
			assertThat(lost.path("propertyName").asString()).isEqualTo("Sealed Cost");
			// the rest of the event is returned
			assertThat(body.path("eventType").asString()).isEqualTo("entity.updated");
			assertThat(rest.path("propertyName").asString()).isEqualTo("Sealed Vendor");
			assertThat(rest.path("newValue").asString()).isIn("v2", "w2");
		}
		// a reader who may not read the property still gets "Restricted", not "unreadable"
		assertThat(change(this.max, destroyed, 1).path("redacted").asBoolean()).isTrue();
		assertThat(change(this.max, destroyed, 1).path("unreadable").asBoolean()).isFalse();
	}

	// helpers

	private JsonNode change(TestSession session, long event, int index) {
		return ok(get(this.mvc, session, EVENTS + "/" + event + "/changes")).path("changes").get(index);
	}

	private long write(Integer entity, String type, AuditEvent.Change... changes) {
		AuditEvent event = new AuditEvent(type, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, actorOf(), (entity != null) ? "entity" : null,
				(entity != null) ? entity.toString() : null, Map.of());
		if (entity == null) {
			return this.audit.append(event).id();
		}
		return this.audit.append(event, new AuditEvent.EntityTarget(entity, "Entity " + entity),
				AuditEvent.Agent.NONE, List.of(changes)).id();
	}

	private AuditEvent.Actor actorOf() {
		return new AuditEvent.Actor("person", this.annaId, null);
	}

	private int overrideEvents(long event) {
		return this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access' AND target_id = ?""",
				Integer.class, String.valueOf(event));
	}

	private List<String> permissionsOf(TestSession session) {
		return this.jdbc.queryForList("""
				SELECT DISTINCT rp.permission_id FROM session_idp_roles r JOIN role_permissions rp ON rp.role_id = r.role_id
				WHERE r.session_id = ? ORDER BY 1""", String.class, session.sessionId());
	}

	private UUID property(String name, String mode) {
		String column = "c_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		return this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES (?, ?, 'string', ?) RETURNING id""", UUID.class, name + " " + suffix(), column, mode);
	}

	private UUID restricted(String name) {
		UUID id = property(name, "role-restricted");
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?, ?, 'read')",
				id, COST_READER);
		return id;
	}

	private void restrict(UUID property) {
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?", property);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?, ?, 'read')",
				property, COST_READER);
	}

	private UUID scoped(String name) {
		String column = "c_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		return this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode,
				    scoping_connection_type_id) VALUES (?, ?, 'string', 'connection-scoped', ?) RETURNING id""",
				UUID.class, name + " " + suffix(), column, this.assignment);
	}

	private UUID metatype(String name, boolean connection) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES ('00000000-0000-0000-0000-000000000001', ?, ?)
				RETURNING id""", UUID.class, name + " " + suffix(), connection);
	}

	private int entity(UUID type, String name) {
		return this.jdbc.queryForObject("INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id",
				Integer.class, type, name, this.annaId);
	}

	private void connect(int source, int target) {
		int id = entity(this.assignment, "Connection " + suffix());
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
	}

	private static JsonNode json(String text) {
		return tools.jackson.databind.json.JsonMapper.shared().readTree(text);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-audit-log-details").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
