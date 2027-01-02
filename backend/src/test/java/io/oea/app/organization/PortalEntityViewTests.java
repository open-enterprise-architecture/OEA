package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec portal/portal-entity-view (us-071-portal-entity-view D1, D2): the entity and its connections for readers of
 * the web portal, at API level with the TOGAF and the BPMN package. Each test builds its entities with SQL; the tests
 * that change the visibility of a property restore it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PortalEntityViewTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String PORTAL = "/api/v1/portal/entities/";

	private static final String WORK = "/api/v1/entities/";

	private static final Map<String, String> types = new HashMap<>();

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

	private Api api;

	private TestPrincipals principals;

	private TestSession admin;

	private TestSession petra;

	private TestSession kurt;

	private TestSession restorer;

	private TestSession nobody;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = this.principals.personWithIdpRole("metamodel-admin");
		this.petra = this.principals.personWithIdpRole("portal-reader");
		this.kurt = this.principals.personWithIdpRole("enterprise-architect");
		this.restorer = this.principals.personWithIdpRoles("portal-reader", "enterprise-architect");
		this.nobody = this.principals.personWithoutRole();
	}

	@Test
	@Order(1)
	void thePackagesAreImported() {
		for (String id : List.of("oea-starter-togaf-classic", "oea-starter-bpmn")) {
			this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + id + "/import", null, this.admin));
		}
	}

	// ── getPortalEntityDetail ────────────────────────────────────────────────

	@Test
	@Order(2)
	void aPortalReaderReadsTheEntityWithItsCountsAndTheTimeOfItsCurrentVersion() {
		int crm = entity("Application Component", "CRM System");
		int portal = entity("Application Component", "Sales Portal");
		int db = entity("Application Component", "PostgreSQL");
		connection("Data Flow", crm, portal);
		connection("Data Flow", crm, db);
		connection("Composition", db, crm);
		JsonNode details = this.api.ok(this.api.get(PORTAL + crm, this.petra));
		assertThat(details.path("id").asInt()).isEqualTo(crm);
		assertThat(details.path("name").asString()).isEqualTo("CRM System");
		assertThat(details.path("metatype").path("name").asString()).isEqualTo("Application Component");
		assertThat(details.path("version").asInt()).isEqualTo(1);
		assertThat(details.path("deleted").asBoolean()).isFalse();
		assertThat(details.path("deletedAt").isNull()).isTrue();
		assertThat(counts(details)).containsExactly("Composition:incoming:1", "Data Flow:outgoing:2");
		assertThat(Instant.parse(details.path("changedAt").asString())).isNotNull();
	}

	@Test
	@Order(3)
	void changedAtIsTheTimeOfTheCurrentVersionInThePortalAndInTheWorkArea() {
		int crm = entity("Application Component", "CRM System");
		this.jdbc.update("UPDATE entities SET version = 2 WHERE id = ?", crm);
		this.jdbc.update("""
				INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at)
				VALUES (?, 1, (SELECT min(id) FROM persons), TIMESTAMPTZ '2026-01-01 10:00:00+00'),
				       (?, 2, (SELECT min(id) FROM persons), TIMESTAMPTZ '2026-02-03 11:30:00+00')""", crm, crm);
		assertThat(Instant.parse(this.api.ok(this.api.get(PORTAL + crm, this.petra)).path("changedAt").asString()))
			.isEqualTo(Instant.parse("2026-02-03T11:30:00Z"));
		assertThat(Instant.parse(this.api.ok(this.api.get(WORK + crm + "/details", this.kurt)).path("changedAt").asString()))
			.isEqualTo(Instant.parse("2026-02-03T11:30:00Z"));
	}

	// US-187 AC4: the connections that start at a connection, for the panel of SCR-052
	@Test
	void theConnectionsOfAConnectionAreListed() {
		int flow = connection("Data Flow", entity("Application Component", "CRM System"),
				entity("Application Component", "Sales Portal"));
		int carries = connection("Data Flow", flow, entity("Application Component", "Customer Master"));
		JsonNode items = this.api
			.ok(this.api.get(PORTAL + flow + "/connections?metatypeId=" + type("Data Flow") + "&direction=outgoing",
					this.petra))
			.path("items");
		assertThat(items).hasSize(1);
		assertThat(items.path(0).path("id").asInt()).isEqualTo(carries);
		assertThat(items.path(0).path("otherEnd").path("name").asString()).isEqualTo("Customer Master");
	}

	@Test
	@Order(4)
	void aConnectionEntityHasItsEnds() {
		int crm = entity("Application Component", "CRM System");
		int portal = entity("Application Component", "Sales Portal");
		int flow = connection("Data Flow", crm, portal);
		JsonNode details = this.api.ok(this.api.get(PORTAL + flow, this.petra));
		assertThat(details.path("connection").asBoolean()).isTrue();
		assertThat(details.path("source").path("id").asInt()).isEqualTo(crm);
		assertThat(details.path("target").path("name").asString()).isEqualTo("Sales Portal");
	}

	@Test
	@Order(5)
	void aDeletedOrUnknownEntityIsNotFoundForEveryoneAlsoForRestoreAndAuditsNothing() {
		int crm = entity("Application Component", "CRM System");
		deleteEntity(crm);
		int before = overrideEvents();
		for (TestSession session : List.of(this.petra, this.kurt, this.restorer)) {
			assertThat(Api.status(this.api.get(PORTAL + crm, session))).isEqualTo(404);
			assertThat(Api.status(this.api.get(PORTAL + crm + "/connections?metatypeId=" + type("Data Flow")
					+ "&direction=outgoing", session))).isEqualTo(404);
			assertThat(Api.status(this.api.get(PORTAL + 2_000_000_000, session))).isEqualTo(404);
		}
		// the work area still shows it to the holder of entity:restore
		assertThat(Api.status(this.api.get(WORK + crm + "/details", this.kurt))).isEqualTo(200);
		assertThat(overrideEvents()).isEqualTo(before);
	}

	@Test
	@Order(6)
	void withoutPortalReadTheAnswerIs403() {
		int crm = entity("Application Component", "CRM System");
		assertThat(Api.status(this.api.get(PORTAL + crm, this.nobody))).isEqualTo(403);
		assertThat(Api.status(this.api.get(PORTAL + crm + "/connections?metatypeId=" + type("Data Flow")
				+ "&direction=outgoing", this.nobody))).isEqualTo(403);
	}

	@Test
	@Order(7)
	void theEntityIdZeroIsRejectedAndTheIdOneIsAnswered() {
		String connections = "/connections?metatypeId=" + type("Data Flow") + "&direction=outgoing";
		assertThat(Api.status(this.api.get(PORTAL + "0", this.petra))).isEqualTo(400);
		assertThat(Api.status(this.api.get(PORTAL + "1", this.petra))).isIn(200, 404);
		assertThat(Api.status(this.api.get(PORTAL + "0" + connections, this.petra))).isEqualTo(400);
		assertThat(Api.status(this.api.get(PORTAL + "1" + connections, this.petra))).isIn(200, 404);
	}

	// ── listPortalEntityConnections ──────────────────────────────────────────

	@Test
	@Order(8)
	void connectionsAreListedPerTypeAndDirectionByTheNameOfTheOtherEnd() {
		int crm = entity("Application Component", "CRM System");
		int portal = entity("Application Component", "Sales Portal");
		int db = entity("Application Component", "PostgreSQL");
		int serves = connection("Data Flow", crm, portal);
		int depends = connection("Data Flow", crm, db);
		int composition = connection("Composition", db, crm);
		JsonNode out = list(crm, "Data Flow", "outgoing", "");
		assertThat(ids(out)).containsExactly(depends, serves);
		assertThat(out.path("items").get(0).path("otherEnd").path("name").asString()).isEqualTo("PostgreSQL");
		assertThat(out.path("items").get(0).path("otherEnd").path("metatype").path("name").asString())
			.isEqualTo("Application Component");
		assertThat(ids(list(crm, "Composition", "incoming", ""))).containsExactly(composition);
		assertThat(ids(list(crm, "Composition", "outgoing", ""))).isEmpty();
		// a deleted connection is left out
		deleteEntity(serves);
		assertThat(ids(list(crm, "Data Flow", "outgoing", ""))).containsExactly(depends);
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 200 })
	@Order(9)
	void theLastValidPageSizesAreAccepted(int pageSize) {
		int crm = entity("Application Component", "CRM System");
		connection("Data Flow", crm, entity("Application Component", "A"));
		assertThat(Api.status(this.api.get(path(crm, "Data Flow", "outgoing", "&pageSize=" + pageSize), this.petra)))
			.isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 201 })
	@Order(10)
	void theFirstInvalidPageSizesAreRejected(int pageSize) {
		int crm = entity("Application Component", "CRM System");
		assertThat(Api.status(this.api.get(path(crm, "Data Flow", "outgoing", "&pageSize=" + pageSize), this.petra)))
			.isEqualTo(400);
	}

	@Test
	@Order(11)
	void pageZeroIsAcceptedAndPageMinusOneRejected() {
		int crm = entity("Application Component", "CRM System");
		assertThat(Api.status(this.api.get(path(crm, "Data Flow", "outgoing", "&page=0"), this.petra))).isEqualTo(200);
		assertThat(Api.status(this.api.get(path(crm, "Data Flow", "outgoing", "&page=-1"), this.petra))).isEqualTo(400);
	}

	@Test
	@Order(12)
	void aCursorLeadsToTheNextPageAndAForeignCursorIsRejected() {
		int crm = entity("Application Component", "CRM System");
		List<Integer> flows = new ArrayList<>();
		for (String name : List.of("A", "B", "C")) {
			flows.add(connection("Data Flow", crm, entity("Application Component", name)));
		}
		JsonNode first = this.api.ok(this.api.get(path(crm, "Data Flow", "outgoing", "&pageSize=2"), this.petra));
		assertThat(ids(first)).containsExactly(flows.get(0), flows.get(1));
		String cursor = first.path("nextCursor").asString();
		JsonNode second = this.api.ok(
				this.api.get(path(crm, "Data Flow", "outgoing", "&pageSize=2&page=1&cursor=" + cursor), this.petra));
		assertThat(ids(second)).containsExactly(flows.get(2));
		MvcTestResult foreign = this.api.get(path(crm, "Data Flow", "incoming", "&pageSize=2&page=1&cursor=" + cursor),
				this.petra);
		assertThat(Api.status(foreign)).isEqualTo(400);
		assertThat(Api.body(foreign).path("invalidFields").valueStream().map(JsonNode::asString)).contains("cursor");
	}

	@Test
	@Order(13)
	void aMissingOrWrongMetatypeOrDirectionIsRejected() {
		int crm = entity("Application Component", "CRM System");
		assertThat(Api.status(this.api.get(PORTAL + crm + "/connections?direction=outgoing", this.petra))).isEqualTo(400);
		assertThat(Api.status(this.api.get(PORTAL + crm + "/connections?metatypeId=" + type("Data Flow"), this.petra)))
			.isEqualTo(400);
		assertThat(Api.status(this.api.get(path(crm, "Data Flow", "sideways", ""), this.petra))).isEqualTo(400);
		for (String metatype : List.of(type("Application Component"), Api.id())) {
			MvcTestResult result = this.api
				.get(PORTAL + crm + "/connections?direction=outgoing&metatypeId=" + metatype, this.petra);
			assertThat(Api.status(result)).as(metatype).isEqualTo(422);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("metatypeId");
		}
	}

	// ── visibility and override audit ────────────────────────────────────────

	@Test
	@Order(30)
	void aRestrictedValueIsRedactedForThePortalReaderAndPresentForItsReadRole() {
		Restricted restricted = restricted();
		try {
			JsonNode petra = this.api.ok(this.api.get(PORTAL + restricted.output, this.petra));
			assertThat(transformation(petra).path("redacted").asBoolean()).isTrue();
			assertThat(transformation(petra).path("valueEnum").isNull()).isTrue();
			JsonNode kurt = this.api.ok(this.api.get(PORTAL + restricted.output, this.restorer));
			assertThat(transformation(kurt).path("redacted").asBoolean()).isFalse();
			assertThat(transformation(kurt).path("valueEnum").asString()).isEqualTo("enrich");
		}
		finally {
			restricted.restore();
		}
	}

	@Test
	@Order(31)
	void anOverrideReadIsAuditedOnceWithTheChannelPortalEntityDetailsAndNoOtherReadIs() {
		Restricted restricted = restricted();
		try {
			int before = overrideEvents();
			String role = "portal-override-" + Api.id();
			this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)",
					role, role);
			TestSession overrider = this.principals.personWithIdpRoles("portal-reader", role);
			JsonNode overridden = this.api.ok(this.api.get(PORTAL + restricted.output, overrider));
			assertThat(transformation(overridden).path("valueEnum").asString()).isEqualTo("enrich");
			assertThat(overrideEvents()).isEqualTo(before + 1);
			JsonNode event = JsonMapper.shared().readTree(this.jdbc.queryForObject("""
					SELECT details::text FROM audit.events WHERE event_type = 'property-override-access'
					ORDER BY id DESC LIMIT 1""", String.class));
			assertThat(event.path("channel").asString()).isEqualTo("portal-entity-details");
			assertThat(event.path("properties").get(0).path("property").asString()).isEqualTo("Transformation type");
			assertThat(event.path("properties").get(0).path("entityIds").valueStream().map(JsonNode::asInt))
				.containsExactly(restricted.output);
			this.api.ok(this.api.get(PORTAL + restricted.output, this.petra));
			this.api.ok(this.api.get(PORTAL + restricted.output, this.restorer));
			assertThat(overrideEvents()).isEqualTo(before + 1);
		}
		finally {
			restricted.restore();
		}
	}

	@Test
	@Order(32)
	void aConnectionScopedValueIsOnlyShownInTheScopeOfTheReader() {
		String key = Api.id().substring(0, 8);
		String assignment = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES ('00000000-0000-0000-0000-000000000001', ?, true)
				RETURNING id::text""", String.class, "Portal Assignment " + key);
		String actor = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id::text""", String.class, "Portal Actor " + key);
		String previousActor = this.jdbc.queryForObject("SELECT person_metatype_id::text FROM visibility_settings",
				String.class);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ?::uuid", actor);
		String property = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode, scoping_connection_type_id)
				VALUES (?, ?, 'string', 'connection-scoped', ?::uuid) RETURNING id::text""", String.class,
				"Portal Classification " + key, "portal_class_" + key, assignment);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?::uuid, ?::uuid, 'optional', DATE '2026-01-01', 'organization')""", type("Application Component"),
				property);
		try {
			int own = entity("Application Component", "Own App");
			int other = entity("Application Component", "Other App");
			for (int id : List.of(own, other)) {
				this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?::uuid, 'internal')",
						id, property);
			}
			// the element of the reader and the connection that puts "Own App" in its scope
			int element = this.jdbc.queryForObject("""
					INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, (SELECT min(id) FROM persons))
					RETURNING id""", Integer.class, actor, "Scope Person " + key);
			this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = (SELECT person_id FROM sessions WHERE id = ?)",
					element, this.restorer.sessionId());
			int link = this.jdbc.queryForObject("""
					INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, (SELECT min(id) FROM persons))
					RETURNING id""", Integer.class, assignment, "Scope link " + key);
			this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
					link, element, own);
			assertThat(classification(this.api.ok(this.api.get(PORTAL + own, this.restorer)), property).path("redacted")
				.asBoolean()).isFalse();
			assertThat(classification(this.api.ok(this.api.get(PORTAL + own, this.restorer)), property).path("valueText")
				.asString()).isEqualTo("internal");
			assertThat(classification(this.api.ok(this.api.get(PORTAL + other, this.restorer)), property).path("redacted")
				.asBoolean()).isTrue();
			// a reader without an element is outside every scope
			assertThat(classification(this.api.ok(this.api.get(PORTAL + own, this.petra)), property).path("redacted")
				.asBoolean()).isTrue();
		}
		finally {
			this.jdbc.update("UPDATE persons SET entity_id = NULL WHERE id = (SELECT person_id FROM sessions WHERE id = ?)",
					this.restorer.sessionId());
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ?::uuid", previousActor);
			this.jdbc.update("DELETE FROM entity_property_values WHERE property_def_id = ?::uuid", property);
			this.jdbc.update("DELETE FROM metatype_property_mappings WHERE property_def_id = ?::uuid", property);
			this.jdbc.update("""
					UPDATE property_definitions SET visibility_mode = 'public', scoping_connection_type_id = NULL
					WHERE id = ?::uuid""", property);
		}
	}

	// ── fixtures ─────────────────────────────────────────────────────────────

	/** A connection entity with a role-restricted value readable by enterprise-architect. */
	private final class Restricted {

		final int output;

		final String property;

		Restricted(int output, String property) {
			this.output = output;
			this.property = property;
		}

		void restore() {
			PortalEntityViewTests.this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid",
					this.property);
			PortalEntityViewTests.this.jdbc
				.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", this.property);
		}

	}

	private Restricted restricted() {
		int object = entity("Data Object", "Order");
		int task = entity("User Task", "Review order");
		int output = connection("Data Output Association", task, object);
		this.jdbc.update("""
				INSERT INTO entity_property_values (entity_id, property_def_id, value_enum)
				SELECT ?, id, 'enrich' FROM property_definitions WHERE name = 'Transformation type'""", output);
		String property = this.jdbc.queryForObject(
				"SELECT id::text FROM property_definitions WHERE name = 'Transformation type'", String.class);
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", property);
		this.jdbc.update("""
				INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES
				    (?::uuid, 'enterprise-architect', 'read')""", property);
		return new Restricted(output, property);
	}

	private String path(int entity, String metatype, String direction, String more) {
		return PORTAL + entity + "/connections?metatypeId=" + type(metatype) + "&direction=" + direction + more;
	}

	private JsonNode list(int entity, String metatype, String direction, String more) {
		return this.api.ok(this.api.get(path(entity, metatype, direction, more), this.petra));
	}

	private static List<Integer> ids(JsonNode page) {
		return page.path("items").valueStream().map((item) -> item.path("id").asInt()).toList();
	}

	/** metatype:direction:count */
	private static List<String> counts(JsonNode details) {
		return details.path("connectionCounts")
			.valueStream()
			.map((count) -> count.path("metatype").path("name").asString() + ":" + count.path("direction").asString() + ":"
					+ count.path("count").asInt())
			.toList();
	}

	private static JsonNode transformation(JsonNode details) {
		return value(details, "propertyName", "Transformation type");
	}

	private static JsonNode classification(JsonNode details, String property) {
		return value(details, "propertyDefId", property);
	}

	private static JsonNode value(JsonNode details, String field, String expected) {
		return details.path("properties")
			.valueStream()
			.filter((value) -> expected.equals(value.path(field).asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no " + expected + " in " + details.path("properties")));
	}

	private int overrideEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'",
				Integer.class);
	}

	private int entity(String type, String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, type(type), name);
	}

	private int connection(String type, int source, int target) {
		int id = entity(type, "Link " + source + "-" + target);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
		return id;
	}

	private void deleteEntity(int id) {
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				id);
	}

	private String type(String name) {
		return types.computeIfAbsent(name,
				(key) -> this.jdbc.queryForObject("SELECT id::text FROM metatypes WHERE name = ?", String.class, key));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-portal-entity").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
