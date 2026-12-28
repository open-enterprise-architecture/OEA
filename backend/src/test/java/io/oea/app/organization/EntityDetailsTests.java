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
import java.util.UUID;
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
 * Specs repository/entity-details (us-066-lineage-view D1, D3): the details of an entity with its counts, the
 * connections of one metatype and direction, the diagram usages and the entity search, at API level with the
 * TOGAF and the BPMN package. Each test builds the entities of its own with SQL, so that the tests are
 * independent; only the one that changes the visibility of a property is ordered last.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EntityDetailsTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String ENTITIES = "/api/v1/entities/";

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

	private TestSession anna;

	private TestSession franz;

	private TestSession nobody;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = this.principals.personWithIdpRole("metamodel-admin");
		this.anna = this.principals.personWithIdpRole("enterprise-architect");
		this.franz = this.principals.personWithIdpRole("viewer");
		this.nobody = this.principals.personWithoutRole();
		this.jdbc.update("DELETE FROM diagrams");
	}

	@Test
	@Order(1)
	void thePackagesAreImported() {
		for (String id : List.of("oea-starter-togaf-classic", "oea-starter-bpmn")) {
			this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + id + "/import", null, this.admin));
		}
	}

	// ── getEntityDetails ─────────────────────────────────────────────────────

	@Test
	@Order(2)
	void theCountsPerMetatypeAndDirectionAndTheNumberOfDiagramsAreReturned() {
		int sap = entity("Application Component", "SAP ERP");
		int billing = entity("Application Component", "Billing");
		int crm = entity("Application Component", "CRM");
		int dwh = entity("Application Component", "DWH");
		int owner = entity("Application Component", "Suite");
		for (int target : List.of(billing, crm, dwh)) {
			connection("Data Flow", sap, target);
		}
		connection("Composition", owner, sap);
		UUID landscape = diagram("Landscape");
		UUID process = diagram("Order process");
		UUID other = diagram("Other");
		shape(landscape, sap);
		shape(landscape, sap);
		shape(process, sap);
		shape(other, billing);
		JsonNode details = this.api.ok(this.api.get(ENTITIES + sap + "/details", this.franz));
		assertThat(details.path("id").asInt()).isEqualTo(sap);
		assertThat(details.path("name").asString()).isEqualTo("SAP ERP");
		assertThat(details.path("metatype").path("name").asString()).isEqualTo("Application Component");
		assertThat(details.path("connection").asBoolean()).isFalse();
		assertThat(details.path("deleted").asBoolean()).isFalse();
		assertThat(details.path("version").asInt()).isEqualTo(1);
		assertThat(counts(details)).containsExactly("Composition:incoming:1", "Data Flow:outgoing:3");
		// the entity shown twice in one diagram counts that diagram once
		assertThat(details.path("diagramCount").asInt()).isEqualTo(2);
		// a deleted diagram does not count
		this.jdbc.update("UPDATE diagrams SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				process);
		assertThat(this.api.ok(this.api.get(ENTITIES + sap + "/details", this.franz)).path("diagramCount").asInt())
			.isEqualTo(1);
		// a deleted connection does not count
		deleteEntity(connectionBetween(sap, crm));
		assertThat(counts(this.api.ok(this.api.get(ENTITIES + sap + "/details", this.franz))))
			.containsExactly("Composition:incoming:1", "Data Flow:outgoing:2");
	}

	@Test
	@Order(3)
	void aConnectionHasItsEndsAndIsCountedByAnEdgeWhoseEndsAreNotDeleted() {
		int sap = entity("Application Component", "SAP ERP");
		int dwh = entity("Application Component", "DWH");
		int flow = connection("Data Flow", sap, dwh);
		UUID landscape = diagram("Landscape");
		UUID left = shape(landscape, sap);
		UUID right = shape(landscape, dwh);
		edge(landscape, flow, left, right);
		JsonNode details = this.api.ok(this.api.get(ENTITIES + flow + "/details", this.franz));
		assertThat(details.path("connection").asBoolean()).isTrue();
		assertThat(details.path("source").path("id").asInt()).isEqualTo(sap);
		assertThat(details.path("source").path("name").asString()).isEqualTo("SAP ERP");
		assertThat(details.path("target").path("metatype").path("name").asString()).isEqualTo("Application Component");
		assertThat(details.path("diagramCount").asInt()).isEqualTo(1);
		// an edge with a deleted endpoint does not count, and the element has no source or target
		deleteEntity(dwh);
		assertThat(this.api.ok(this.api.get(ENTITIES + flow + "/details", this.anna)).path("diagramCount").asInt())
			.isZero();
		assertThat(this.api.ok(this.api.get(ENTITIES + sap + "/details", this.anna)).path("source").isNull()).isTrue();
	}

	@Test
	@Order(4)
	void aDeletedEntityIsNotFoundWithoutRestoreAndMarkedWithIt() {
		int sap = entity("Application Component", "SAP ERP");
		deleteEntity(sap);
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/details", this.franz))).isEqualTo(404);
		JsonNode details = this.api.ok(this.api.get(ENTITIES + sap + "/details", this.anna));
		assertThat(details.path("deleted").asBoolean()).isTrue();
		assertThat(details.path("deletedAt").asString()).isNotBlank();
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/connections?metatypeId=" + type("Data Flow")
				+ "&direction=outgoing", this.franz))).isEqualTo(404);
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/diagram-usages", this.franz))).isEqualTo(404);
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/connections?metatypeId=" + type("Data Flow")
				+ "&direction=outgoing", this.anna))).isEqualTo(200);
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/diagram-usages", this.anna))).isEqualTo(200);
	}

	@Test
	@Order(5)
	void theAnswersWithoutPermissionForAnUnknownEntityAndForTheIdZero() {
		int sap = entity("Application Component", "SAP ERP");
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/details", this.nobody))).isEqualTo(403);
		assertThat(Api.status(this.api.get(ENTITIES + 2_000_000_000 + "/details", this.franz))).isEqualTo(404);
		assertThat(Api.status(this.api.get(ENTITIES + "0/details", this.franz))).isEqualTo(400);
		assertThat(Api.status(this.api.get(ENTITIES + "1/details", this.franz))).isIn(200, 404);
	}

	// ── listEntityConnections ────────────────────────────────────────────────

	@Test
	@Order(6)
	void outgoingAndIncomingConnectionsAreOrderedByTheNameOfTheOtherEndIgnoringCaseThenById() {
		int sap = entity("Application Component", "SAP ERP");
		int dwh = entity("Application Component", "dwh");
		int billing = entity("Application Component", "Billing");
		int twin = entity("Application Component", "Billing");
		int crm = entity("Application Component", "CRM");
		int toDwh = connection("Data Flow", sap, dwh);
		int toBilling = connection("Data Flow", sap, billing);
		int toTwin = connection("Data Flow", sap, twin);
		int toCrm = connection("Data Flow", sap, crm);
		int back = connection("Data Flow", dwh, sap);
		JsonNode out = list(sap, "Data Flow", "outgoing", "");
		assertThat(ids(out)).containsExactly(toBilling, toTwin, toCrm, toDwh);
		assertThat(out.path("items").get(3).path("otherEnd").path("name").asString()).isEqualTo("dwh");
		assertThat(out.path("items").get(0).path("otherEnd").path("connection").asBoolean()).isFalse();
		assertThat(out.path("items").get(0).path("metatype").path("name").asString()).isEqualTo("Data Flow");
		assertThat(out.path("page").path("totalElements").asInt()).isEqualTo(4);
		assertThat(ids(list(sap, "Data Flow", "incoming", ""))).containsExactly(back);
		assertThat(out.path("items").get(0).path("lifecycle").asString()).isEqualTo("active");
	}

	@Test
	@Order(7)
	void aConnectionOfAConnectionNamesItsOtherEndAndIsMarkedAsAConnection() {
		int sap = entity("Application Component", "SAP ERP");
		int dwh = entity("Application Component", "DWH");
		int object = entity("Data Object", "Customer Master");
		int flow = connection("Data Flow", sap, dwh);
		int carries = connection("Carries Data", flow, object);
		JsonNode out = list(flow, "Carries Data", "outgoing", "");
		assertThat(ids(out)).containsExactly(carries);
		assertThat(out.path("items").get(0).path("otherEnd").path("name").asString()).isEqualTo("Customer Master");
		assertThat(out.path("items").get(0).path("otherEnd").path("connection").asBoolean()).isFalse();
		JsonNode in = list(object, "Carries Data", "incoming", "");
		assertThat(in.path("items").get(0).path("otherEnd").path("id").asInt()).isEqualTo(flow);
		assertThat(in.path("items").get(0).path("otherEnd").path("connection").asBoolean()).isTrue();
		// the connection metatype is exact: no subtypes, no other types
		assertThat(ids(list(sap, "Carries Data", "outgoing", ""))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 200 })
	@Order(8)
	void theLastValidPageSizesAreAccepted(int pageSize) {
		int sap = entity("Application Component", "SAP ERP");
		int dwh = entity("Application Component", "DWH");
		connection("Data Flow", sap, dwh);
		assertThat(Api.status(this.api.get(listPath(sap, "Data Flow", "outgoing", "&pageSize=" + pageSize), this.franz)))
			.isEqualTo(200);
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/diagram-usages?pageSize=" + pageSize, this.franz)))
			.isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 201, -1 })
	@Order(9)
	void theFirstInvalidPageSizesAreRejected(int pageSize) {
		int sap = entity("Application Component", "SAP ERP");
		assertThat(Api.status(this.api.get(listPath(sap, "Data Flow", "outgoing", "&pageSize=" + pageSize), this.franz)))
			.isEqualTo(400);
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/diagram-usages?pageSize=" + pageSize, this.franz)))
			.isEqualTo(400);
	}

	@Test
	@Order(10)
	void aCursorLeadsToTheNextPageAndACursorOfAnotherQueryIsRejected() {
		int sap = entity("Application Component", "SAP ERP");
		List<Integer> flows = new java.util.ArrayList<>();
		for (String name : List.of("A", "B", "C")) {
			flows.add(connection("Data Flow", sap, entity("Application Component", name)));
		}
		JsonNode first = this.api.ok(this.api.get(listPath(sap, "Data Flow", "outgoing", "&pageSize=2"), this.franz));
		assertThat(ids(first)).containsExactly(flows.get(0), flows.get(1));
		String cursor = first.path("nextCursor").asString();
		assertThat(cursor).isNotBlank();
		JsonNode second = this.api.ok(this.api.get(
				listPath(sap, "Data Flow", "outgoing", "&pageSize=2&page=1&cursor=" + cursor), this.franz));
		assertThat(ids(second)).containsExactly(flows.get(2));
		assertThat(second.path("nextCursor").isNull()).isTrue();
		// another page size, another direction, another page number, a garbled cursor
		for (String path : List.of(listPath(sap, "Data Flow", "outgoing", "&pageSize=1&page=1&cursor=" + cursor),
				listPath(sap, "Data Flow", "incoming", "&pageSize=2&page=1&cursor=" + cursor),
				listPath(sap, "Data Flow", "outgoing", "&pageSize=2&page=2&cursor=" + cursor),
				listPath(sap, "Data Flow", "outgoing", "&pageSize=2&page=1&cursor=garbled"))) {
			MvcTestResult result = this.api.get(path, this.franz);
			assertThat(Api.status(result)).as(path).isEqualTo(400);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).contains("cursor");
		}
	}

	@Test
	@Order(11)
	void aMissingOrWrongMetatypeOrDirectionIsRejected() {
		int sap = entity("Application Component", "SAP ERP");
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/connections?direction=outgoing", this.franz))).isEqualTo(400);
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/connections?metatypeId=" + type("Data Flow"), this.franz)))
			.isEqualTo(400);
		MvcTestResult sideways = this.api.get(listPath(sap, "Data Flow", "sideways", ""), this.franz);
		assertThat(Api.status(sideways)).isEqualTo(400);
		for (String metatype : List.of(type("Application Component"), Api.id())) {
			MvcTestResult result = this.api.get(
					ENTITIES + sap + "/connections?direction=outgoing&metatypeId=" + metatype, this.franz);
			assertThat(Api.status(result)).as(metatype).isEqualTo(422);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("metatypeId");
		}
		assertThat(Api.status(this.api.get(listPath(sap, "Data Flow", "outgoing", ""), this.nobody))).isEqualTo(403);
	}

	@Test
	@Order(12)
	void aDeletedConnectionIsLeftOutOfTheList() {
		int sap = entity("Application Component", "SAP ERP");
		int keep = connection("Data Flow", sap, entity("Application Component", "A"));
		int gone = connection("Data Flow", sap, entity("Application Component", "B"));
		deleteEntity(gone);
		assertThat(ids(list(sap, "Data Flow", "outgoing", ""))).containsExactly(keep);
		assertThat(list(sap, "Data Flow", "outgoing", "").path("page").path("totalElements").asInt()).isEqualTo(1);
	}

	// ── listEntityDiagramUsages ──────────────────────────────────────────────

	@Test
	@Order(13)
	void aDiagramIsListedOnceWithItsNumberOfShapesAndADeletedDiagramIsLeftOut() {
		int sap = entity("Application Component", "SAP ERP");
		UUID landscape = diagram("Landscape");
		UUID process = diagram("order process");
		UUID unrelated = diagram("Unrelated");
		shape(landscape, sap);
		shape(landscape, sap);
		shape(process, sap);
		shape(unrelated, entity("Application Component", "Other"));
		JsonNode usages = this.api.ok(this.api.get(ENTITIES + sap + "/diagram-usages", this.franz));
		assertThat(usages.path("items").valueStream().map((item) -> item.path("name").asString()))
			.containsExactly("Landscape", "order process");
		assertThat(usages.path("items").get(0).path("count").asInt()).isEqualTo(2);
		assertThat(usages.path("items").get(1).path("count").asInt()).isEqualTo(1);
		assertThat(usages.path("items").get(0).path("viewpoint").path("name").asString()).isNotBlank();
		assertThat(usages.path("items").get(0).path("updatedAt").asString()).isNotBlank();
		// the second page by a cursor
		JsonNode first = this.api.ok(this.api.get(ENTITIES + sap + "/diagram-usages?pageSize=1", this.franz));
		assertThat(first.path("items")).hasSize(1);
		JsonNode second = this.api.ok(this.api.get(ENTITIES + sap + "/diagram-usages?pageSize=1&page=1&cursor="
				+ first.path("nextCursor").asString(), this.franz));
		assertThat(second.path("items").get(0).path("name").asString()).isEqualTo("order process");
		this.jdbc.update("UPDATE diagrams SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				process);
		assertThat(this.api.ok(this.api.get(ENTITIES + sap + "/diagram-usages", this.franz)).path("items")).hasSize(1);
		assertThat(Api.status(this.api.get(ENTITIES + sap + "/diagram-usages", this.nobody))).isEqualTo(403);
	}

	// ── searchEntities ───────────────────────────────────────────────────────

	@Test
	@Order(14)
	void theSearchFindsActiveElementsByNameIgnoringCaseAndNotConnections() {
		String p = "zq" + Api.id().substring(0, 6);
		int customer = entity("Data Object", p + " Master");
		int portal = entity("Application Component", p.toUpperCase() + " Portal");
		entity("Application Component", "DWH");
		int deleted = entity("Application Component", p + " Gone");
		deleteEntity(deleted);
		int dwh = entity("Application Component", p + " DWH");
		int flow = connection("Data Flow", portal, dwh);
		this.jdbc.update("UPDATE entities SET name = ? WHERE id = ?", p + " flow", flow);
		JsonNode result = this.api.ok(this.api.get("/api/v1/views/entities?q=" + p.substring(0, 5), this.franz));
		assertThat(result.path("items").valueStream().map((item) -> item.path("name").asString()))
			.containsExactly(p + " DWH", p + " Master", p.toUpperCase() + " Portal");
		assertThat(result.path("items").valueStream().map((item) -> item.path("id").asInt())).doesNotContain(flow,
				deleted);
		assertThat(result.path("page").path("totalElements").asInt()).isEqualTo(3);
		assertThat(result.path("items").get(1).path("id").asInt()).isEqualTo(customer);
		// narrowed to one metatype
		JsonNode objects = this.api.ok(this.api.get("/api/v1/views/entities?q=" + p + "&metatypeId=" + type("Data Object"),
				this.franz));
		assertThat(objects.path("items")).hasSize(1);
	}

	@Test
	@Order(15)
	void percentAndUnderscoreMatchLiterally() {
		String p = "zp" + Api.id().substring(0, 6);
		int percent = entity("Application Component", p + "50% off");
		int underscore = entity("Application Component", p + "a_b");
		entity("Application Component", p + "axb");
		entity("Application Component", p + "5000 off");
		assertThat(searchIds(p + "50%25")).containsExactly(percent);
		assertThat(searchIds(p + "a_b")).containsExactly(underscore);
		assertThat(searchIds(p + "a_")).containsExactly(underscore);
	}

	@Test
	@Order(16)
	void theSearchLimitsAreChecked() {
		entity("Application Component", "Anything");
		String max = "a".repeat(255);
		assertThat(Api.status(this.api.get("/api/v1/views/entities?q=" + max, this.franz))).isEqualTo(200);
		assertThat(Api.status(this.api.get("/api/v1/views/entities?q=" + max + "a", this.franz))).isEqualTo(400);
		for (int size : List.of(1, 200)) {
			assertThat(Api.status(this.api.get("/api/v1/views/entities?pageSize=" + size, this.franz))).isEqualTo(200);
		}
		for (int size : List.of(0, 201)) {
			assertThat(Api.status(this.api.get("/api/v1/views/entities?pageSize=" + size, this.franz))).isEqualTo(400);
		}
		assertThat(Api.status(this.api.get("/api/v1/views/entities?page=-1", this.franz))).isEqualTo(400);
		assertThat(Api.status(this.api.get("/api/v1/views/entities", this.nobody))).isEqualTo(403);
	}

	@Test
	@Order(17)
	void aConnectionOrUnknownMetatypeIsRejectedNamingTheMetatype() {
		for (String metatype : List.of(type("Data Flow"), Api.id())) {
			MvcTestResult result = this.api.get("/api/v1/views/entities?metatypeId=" + metatype, this.franz);
			assertThat(Api.status(result)).as(metatype).isEqualTo(422);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("metatypeId");
		}
	}

	// ── the value read: visibility and override audit ────────────────────────

	@Test
	@Order(30)
	void aRestrictedValueIsRedactedAndAnOverrideReadIsAuditedOnceWithTheChannelEntityDetails() {
		int object = entity("Data Object", "Order");
		int task = entity("User Task", "Review order");
		int output = connection("Data Output Association", task, object);
		this.jdbc.update("""
				INSERT INTO entity_property_values (entity_id, property_def_id, value_enum)
				SELECT ?, id, 'enrich' FROM property_definitions WHERE name = 'Transformation type'""", output);
		String property = this.jdbc.queryForObject("SELECT id::text FROM property_definitions WHERE name = 'Transformation type'",
				String.class);
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", property);
		this.jdbc.update("""
				INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES
				    (?::uuid, 'enterprise-architect', 'read')""", property);
		try {
			JsonNode architect = this.api.ok(this.api.get(ENTITIES + output + "/details", this.anna));
			JsonNode value = transformation(architect);
			assertThat(value.path("redacted").asBoolean()).isFalse();
			assertThat(value.path("valueEnum").asString()).isEqualTo("enrich");
			JsonNode viewer = this.api.ok(this.api.get(ENTITIES + output + "/details", this.franz));
			assertThat(transformation(viewer).path("redacted").asBoolean()).isTrue();
			assertThat(transformation(viewer).path("valueEnum").isNull()).isTrue();
			int before = overrideEvents();
			String role = "details-override-" + Api.id();
			this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)",
					role, role);
			TestSession overrider = this.principals.personWithIdpRoles("viewer", role);
			JsonNode overridden = this.api.ok(this.api.get(ENTITIES + output + "/details", overrider));
			assertThat(transformation(overridden).path("valueEnum").asString()).isEqualTo("enrich");
			assertThat(overrideEvents()).isEqualTo(before + 1);
			JsonNode event = JsonMapper.shared().readTree(this.jdbc.queryForObject("""
					SELECT details::text FROM audit.events WHERE event_type = 'property-override-access'
					ORDER BY id DESC LIMIT 1""", String.class));
			assertThat(event.path("channel").asString()).isEqualTo("entity-details");
			assertThat(event.path("properties").get(0).path("property").asString()).isEqualTo("Transformation type");
			assertThat(event.path("properties").get(0).path("entityIds").valueStream().map(JsonNode::asInt))
				.containsExactly(output);
			// reads without the override write none
			this.api.ok(this.api.get(ENTITIES + output + "/details", this.anna));
			this.api.ok(this.api.get(ENTITIES + output + "/details", this.franz));
			assertThat(overrideEvents()).isEqualTo(before + 1);
		}
		finally {
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", property);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", property);
		}
	}

	// ── fixtures ─────────────────────────────────────────────────────────────

	private String listPath(int entity, String metatype, String direction, String more) {
		return ENTITIES + entity + "/connections?metatypeId=" + type(metatype) + "&direction=" + direction + more;
	}

	private JsonNode list(int entity, String metatype, String direction, String more) {
		return this.api.ok(this.api.get(listPath(entity, metatype, direction, more), this.franz));
	}

	private List<Integer> searchIds(String q) {
		return this.api.ok(this.api.get("/api/v1/views/entities?q=" + q, this.franz))
			.path("items")
			.valueStream()
			.map((item) -> item.path("id").asInt())
			.toList();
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
		return details.path("properties")
			.valueStream()
			.filter((value) -> "Transformation type".equals(value.path("propertyName").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no transformation type in " + details.path("properties")));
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

	private int connectionBetween(int source, int target) {
		return this.jdbc.queryForObject(
				"SELECT entity_id FROM entity_connections WHERE source_entity_id = ? AND target_entity_id = ?",
				Integer.class, source, target);
	}

	private void deleteEntity(int id) {
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				id);
	}

	private UUID diagram(String name) {
		UUID viewpoint = this.jdbc.queryForObject("""
				INSERT INTO viewpoints (id, name, created_by) VALUES (gen_random_uuid(), ?, (SELECT min(id) FROM persons))
				RETURNING id""", UUID.class, "Viewpoint " + name + " " + Api.id());
		return this.jdbc.queryForObject("""
				INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by)
				VALUES (?, ?, (SELECT min(id) FROM persons), (SELECT min(id) FROM persons)) RETURNING id""", UUID.class,
				name, viewpoint);
	}

	private UUID shape(UUID diagram, int entity) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (?, ?, ?, 0, 0, 90, 60, (SELECT count(*) FROM diagram_shapes WHERE diagram_id = ?))""", id, diagram,
				entity, diagram);
		return id;
	}

	private void edge(UUID diagram, int connection, UUID source, UUID target) {
		this.jdbc.update("""
				INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
				VALUES (gen_random_uuid(), ?, ?, ?, ?, 'straight')""", diagram, connection, source, target);
	}

	private String type(String name) {
		return types.computeIfAbsent(name,
				(key) -> this.jdbc.queryForObject("SELECT id::text FROM metatypes WHERE name = ?", String.class, key));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-entity-details").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
