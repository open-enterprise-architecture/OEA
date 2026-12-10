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
import org.junit.jupiter.params.provider.CsvSource;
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
 * Spec portal/portal-entity-lineage-history (us-071-portal-entity-lineage-history D1, D2; requirement "Lineage in the
 * portal"): the lineage from an entity for readers of the web portal, at API level with the TOGAF and the BPMN package.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PortalEntityLineageTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String PORTAL = "/api/v1/portal/entities/";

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

	private TestSession petra;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.petra = this.principals.personWithIdpRole("portal-reader");
	}

	@Test
	@Order(1)
	void thePackagesAreImported() {
		TestSession admin = this.principals.personWithIdpRole("metamodel-admin");
		for (String id : List.of("oea-starter-togaf-classic", "oea-starter-bpmn")) {
			this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + id + "/import", null, admin));
		}
	}

	/** SAP ERP sends "Customer Master" to DWH, and DWH to BI Tool. */
	private record Chain(int object, int sap, int dwh, int bi, int first, int second) {
	}

	private Chain chain() {
		int object = entity("Data Object", "Customer Master");
		int sap = entity("Application Component", "SAP ERP");
		int dwh = entity("Application Component", "DWH");
		int bi = entity("System Software", "BI Tool");
		int first = connection("Data Flow", sap, dwh);
		connection("Carries Data", first, object);
		int second = connection("Data Flow", dwh, bi);
		connection("Carries Data", second, object);
		return new Chain(object, sap, dwh, bi, first, second);
	}

	@Test
	@Order(2)
	void theLineageIsWalkedDownstreamAndEachEdgeNamesTheDataObject() {
		Chain chain = chain();
		JsonNode result = this.api.ok(this.api.get(PORTAL + chain.sap + "/lineage?direction=downstream", this.petra));
		assertThat(result.path("start").path("name").asString()).isEqualTo("SAP ERP");
		assertThat(describe(result)).containsExactlyInAnyOrder("DWH:1", "BI Tool:2");
		for (JsonNode edge : result.path("edges")) {
			assertThat(edge.path("carriedBy").get(0).path("dataObjectName").asString()).isEqualTo("Customer Master");
		}
		// the same answer as the work area
		TestSession architect = this.principals.personWithIdpRole("enterprise-architect");
		JsonNode work = this.api.ok(this.api.post("/api/v1/views/lineage/query",
				Api.object().put("startEntityId", chain.sap).put("direction", "downstream"), architect));
		assertThat(result).isEqualTo(work);
	}

	@Test
	@Order(3)
	void theDefaultsAreBothAndDepthFifty() {
		Chain chain = chain();
		JsonNode result = this.api.ok(this.api.get(PORTAL + chain.dwh + "/lineage", this.petra));
		assertThat(result.path("direction").asString()).isEqualTo("both");
		assertThat(describe(result)).containsExactlyInAnyOrder("SAP ERP:1", "BI Tool:1");
	}

	@ParameterizedTest
	@ValueSource(strings = { "upstream", "downstream", "both", "impact" })
	@Order(4)
	void everyDirectionIsAccepted(String direction) {
		Chain chain = chain();
		JsonNode result = this.api.ok(this.api.get(PORTAL + chain.dwh + "/lineage?direction=" + direction, this.petra));
		assertThat(result.path("direction").asString()).isEqualTo(direction);
	}

	@Test
	@Order(5)
	void anUnknownDirectionIsRejected() {
		Chain chain = chain();
		assertThat(Api.status(this.api.get(PORTAL + chain.dwh + "/lineage?direction=sideways", this.petra))).isEqualTo(400);
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "100, 200", "0, 400", "101, 400" })
	@Order(6)
	void theDepthBoundariesAreEnforced(int depth, int status) {
		Chain chain = chain();
		assertThat(Api.status(this.api.get(PORTAL + chain.sap + "/lineage?maxDepth=" + depth, this.petra))).isEqualTo(status);
	}

	@Test
	@Order(7)
	void theDepthLimitsTheWalk() {
		Chain chain = chain();
		JsonNode one = this.api.ok(this.api.get(PORTAL + chain.sap + "/lineage?direction=downstream&maxDepth=1", this.petra));
		assertThat(describe(one)).containsExactly("DWH:1");
	}

	@Test
	@Order(8)
	void aConnectionAnUnknownAndADeletedEntityAndAnIncompleteModelAreAnswered() {
		Chain chain = chain();
		MvcTestResult connection = this.api.get(PORTAL + chain.first + "/lineage", this.petra);
		assertThat(Api.status(connection)).isEqualTo(422);
		assertThat(Api.body(connection).path("invalidFields").valueStream().map(JsonNode::asString)).contains("id")
			.doesNotContain("startEntityId");
		assertThat(Api.status(this.api.get(PORTAL + 2_000_000_000 + "/lineage", this.petra))).isEqualTo(404);
		TestSession restorer = this.principals.personWithIdpRoles("portal-reader", "enterprise-architect");
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				chain.dwh);
		for (TestSession session : List.of(this.petra, restorer)) {
			assertThat(Api.status(this.api.get(PORTAL + chain.dwh + "/lineage", session))).isEqualTo(404);
		}
		String saved = this.jdbc.queryForObject("SELECT data_flow_metatype_id::text FROM lineage_model", String.class);
		this.jdbc.update("UPDATE lineage_model SET data_flow_metatype_id = NULL");
		try {
			MvcTestResult incomplete = this.api.get(PORTAL + chain.sap + "/lineage", this.petra);
			assertThat(Api.status(incomplete)).isEqualTo(422);
			assertThat(Api.body(incomplete).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("lineageModel");
			assertThat(Api.content(incomplete)).contains("LINEAGE_MODEL_INCOMPLETE");
		}
		finally {
			this.jdbc.update("UPDATE lineage_model SET data_flow_metatype_id = ?::uuid", saved);
		}
	}

	@Test
	@Order(9)
	void withoutPortalReadTheAnswerIs403AlsoForAPersonWithEntityRead() {
		Chain chain = chain();
		assertThat(Api.status(this.api.get(PORTAL + chain.sap + "/lineage", this.principals.personWithoutRole())))
			.isEqualTo(403);
		String role = "lineage-work-only-" + Api.id();
		this.jdbc.update("INSERT INTO authorization_roles (id, name) VALUES (?, ?)", role, role);
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, 'entity:read')", role);
		TestSession readOnly = this.principals.personWithIdpRole(role);
		assertThat(Api.status(this.api.post("/api/v1/views/lineage/query", Api.object().put("startEntityId", chain.sap),
				readOnly))).isEqualTo(200);
		assertThat(Api.status(this.api.get(PORTAL + chain.sap + "/lineage", readOnly))).isEqualTo(403);
	}

	@Test
	@Order(10)
	void theEntityIdZeroIsRejectedAndTheIdOneIsAnswered() {
		assertThat(Api.status(this.api.get(PORTAL + "0/lineage", this.petra))).isEqualTo(400);
		assertThat(Api.status(this.api.get(PORTAL + "1/lineage", this.petra))).isIn(200, 404, 422);
	}

	@Test
	@Order(11)
	void theTransformationTypeIsRestrictedAndAnOverrideReadIsAuditedWithThePortalChannel() {
		int object = entity("Data Object", "Order");
		int task = entity("User Task", "Review order");
		int output = connection("Data Output Association", task, object);
		connection("Data Input Association", object, task);
		this.jdbc.update("""
				INSERT INTO entity_property_values (entity_id, property_def_id, value_enum)
				SELECT ?, id, 'enrich' FROM property_definitions WHERE name = 'Transformation type'""", output);
		String property = this.jdbc.queryForObject("SELECT id::text FROM property_definitions WHERE name = 'Transformation type'",
				String.class);
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", property);
		this.jdbc.update("""
				INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, 'enterprise-architect', 'read')""",
				property);
		try {
			JsonNode petra = this.api.ok(this.api.get(PORTAL + object + "/lineage?direction=upstream", this.petra));
			assertThat(edgeOf(petra, output).path("transformationType").isNull()).isTrue();
			assertThat(edgeOf(petra, output).path("transformationRestricted").asBoolean()).isTrue();
			TestSession reader = this.principals.personWithIdpRoles("portal-reader", "enterprise-architect");
			int before = overrideEvents();
			JsonNode read = this.api.ok(this.api.get(PORTAL + object + "/lineage?direction=upstream", reader));
			assertThat(edgeOf(read, output).path("transformationType").asString()).isEqualTo("enrich");
			assertThat(overrideEvents()).isEqualTo(before);
			String role = "portal-lineage-override-" + Api.id();
			this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)",
					role, role);
			TestSession overrider = this.principals.personWithIdpRoles("portal-reader", role);
			JsonNode overridden = this.api.ok(this.api.get(PORTAL + object + "/lineage?direction=upstream", overrider));
			assertThat(edgeOf(overridden, output).path("transformationType").asString()).isEqualTo("enrich");
			assertThat(overrideEvents()).isEqualTo(before + 1);
			JsonNode details = lastEvent();
			assertThat(details.path("channel").asString()).isEqualTo("portal-lineage");
			assertThat(details.path("properties").get(0).path("entityIds").valueStream().map(JsonNode::asInt))
				.containsExactly(output);
			String target = this.jdbc.queryForObject(
					"SELECT target_id FROM audit.events WHERE event_type = 'property-override-access' ORDER BY id DESC LIMIT 1",
					String.class);
			assertThat(target).isEqualTo(Integer.toString(object));
			// the work area keeps its channel
			TestSession workOverrider = this.principals.personWithIdpRoles("viewer", role);
			this.api.ok(this.api.post("/api/v1/views/lineage/query",
					Api.object().put("startEntityId", object).put("direction", "upstream"), workOverrider));
			assertThat(overrideEvents()).isEqualTo(before + 2);
			assertThat(lastEvent().path("channel").asString()).isEqualTo("lineage");
		}
		finally {
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", property);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", property);
		}
	}

	// ── helpers ──────────────────────────────────────────────────────────────

	private JsonNode lastEvent() {
		return JsonMapper.shared().readTree(this.jdbc.queryForObject(
				"SELECT details::text FROM audit.events WHERE event_type = 'property-override-access' ORDER BY id DESC LIMIT 1",
				String.class));
	}

	private int overrideEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'",
				Integer.class);
	}

	private static List<String> describe(JsonNode result) {
		return result.path("nodes")
			.valueStream()
			.map((node) -> node.path("name").asString() + ":" + node.path("depth").asInt())
			.toList();
	}

	private static JsonNode edgeOf(JsonNode result, int id) {
		return result.path("edges")
			.valueStream()
			.filter((edge) -> edge.path("id").asInt() == id)
			.findFirst()
			.orElseThrow(() -> new AssertionError("no edge " + id + " in " + result.path("edges")));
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

	private String type(String name) {
		return types.computeIfAbsent(name,
				(key) -> this.jdbc.queryForObject("SELECT id::text FROM metatypes WHERE name = ?", String.class, key));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-portal-lineage").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
