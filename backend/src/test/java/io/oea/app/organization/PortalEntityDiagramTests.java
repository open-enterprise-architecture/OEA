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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec portal/portal-entity-documentation, requirement "Embedded OEA diagrams in the portal" (change
 * us-071-portal-entity-documentation D2): {@code getPortalDiagramView} at API level with the BPMN package.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PortalEntityDiagramTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String PORTAL = "/api/v1/portal/diagrams/";

	private static final String LIST = "/api/v1/portal/diagrams";

	private static final String COLLECTION = "6e7ce41f-90d4-5add-a06a-0df0161a4916";

	private static boolean prepared;

	private static UUID viewpoint;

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

	private TestSession petra;

	private TestSession kurt;

	private TestSession nobody;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.petra = principals.personWithIdpRole("portal-reader");
		this.kurt = principals.personWithIdpRole("enterprise-architect");
		this.nobody = principals.personWithoutRole();
		if (!prepared) {
			TestSession admin = principals.personWithIdpRole("metamodel-admin");
			this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/oea-starter-bpmn/import", null, admin));
			viewpoint = this.jdbc.queryForObject("""
					INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), 'Portal data', 'bpmn2',
					(SELECT min(id) FROM persons)) RETURNING id""", UUID.class);
			this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?::uuid)", viewpoint,
					metatype("BPMN Data Object"));
			this.jdbc.update("INSERT INTO viewpoint_mappings (viewpoint_id, metatype_id, notation_element) VALUES (?, ?::uuid, 'bpmn:DataObject')",
					viewpoint, metatype("BPMN Data Object"));
			prepared = true;
		}
	}

	@Test
	void aPortalReaderReadsTheDiagramWithItsNameVersionAndShapesAndWithoutAnETagAndAuditsNothing() {
		int order = entity("Order " + Api.id());
		int invoice = entity("Invoice " + Api.id());
		String diagram = diagram("Context View " + Api.id());
		save(diagram, shapes(order, invoice));
		int events = events();
		MvcTestResult result = this.api.get(PORTAL + diagram, this.petra);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
		assertThat(result.getResponse().getHeader("ETag")).isNull();
		JsonNode view = Api.body(result);
		assertThat(view.path("diagram").path("id").asString()).isEqualTo(diagram);
		assertThat(view.path("diagram").path("name").asString()).startsWith("Context View");
		assertThat(view.path("diagram").path("version").asInt()).isEqualTo(2);
		assertThat(view.path("shapes")).hasSize(2);
		assertThat(shapeOf(view, order).path("entity").path("name").asString()).startsWith("Order");
		assertThat(events()).isEqualTo(events);
	}

	@Test
	void aShapeOfADeletedEntityIsLeftOut() {
		int order = entity("Order " + Api.id());
		int invoice = entity("Invoice " + Api.id());
		String diagram = diagram("Context View " + Api.id());
		save(diagram, shapes(order, invoice));
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				invoice);
		JsonNode view = this.api.ok(this.api.get(PORTAL + diagram, this.petra));
		assertThat(view.path("shapes")).hasSize(1);
		assertThat(view.path("shapes").get(0).path("entity").path("id").asInt()).isEqualTo(order);
	}

	@Test
	void collectionFollowsTheVisibilityOfTheReader() {
		int orders = entity("Orders " + Api.id());
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_bool) VALUES (?, ?::uuid, TRUE)",
				orders, COLLECTION);
		String diagram = diagram("Collections " + Api.id());
		save(diagram, shapes(orders));
		assertThat(shapeOf(this.api.ok(this.api.get(PORTAL + diagram, this.petra)), orders).path("collection").asBoolean())
			.isTrue();
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", COLLECTION);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, "
				+ "'enterprise-architect', 'read')", COLLECTION);
		try {
			assertThat(shapeOf(this.api.ok(this.api.get(PORTAL + diagram, this.petra)), orders).path("collection")
				.asBoolean()).isFalse();
			assertThat(shapeOf(this.api.ok(this.api.get(PORTAL + diagram, this.kurt)), orders).path("collection")
				.asBoolean()).isTrue();
		}
		finally {
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", COLLECTION);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", COLLECTION);
		}
	}

	// spec portal/portal-diagrams, requirement "List the diagrams" (US-187)
	@Test
	void theListHoldsTheDiagramsByNameWithoutAPersonAndWithoutDeletedOnes() {
		String mark = Api.id();
		String second = diagram("zz b " + mark);
		String first = diagram("ZZ A " + mark);
		String gone = diagram("zz c " + mark);
		this.jdbc.update("UPDATE diagrams SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?::uuid",
				gone);
		MvcTestResult result = this.api.get(LIST + "?pageSize=200", this.petra);
		JsonNode items = this.api.ok(result).path("items");
		assertThat(items.valueStream()
			.filter((item) -> item.path("name").asString().endsWith(mark))
			.map((item) -> item.path("id").asString())).containsExactly(first, second);
		assertThat(items.path(0).path("viewpointName").asString()).isEqualTo("Portal data");
		assertThat(Api.content(result)).doesNotContain("createdBy");
		JsonNode page = this.api.ok(this.api.get(LIST + "?page=1&pageSize=1", this.petra));
		assertThat(page.path("items")).hasSize(1);
		assertThat(page.path("items").path(0).path("id").asString()).isEqualTo(items.path(1).path("id").asString());
		assertThat(page.path("page").path("totalElements").asInt()).isEqualTo(items.size());
	}

	@ParameterizedTest
	@CsvSource({ "page=0&pageSize=1, 200", "page=0&pageSize=200, 200", "page=0&pageSize=0, 400", "page=0&pageSize=201, 400",
			"page=-1&pageSize=50, 400" })
	void theLimitsOfAPageOfTheList(String query, int status) {
		assertThat(Api.status(this.api.get(LIST + "?" + query, this.petra))).isEqualTo(status);
	}

	@Test
	void theListNeedsPortalRead() {
		assertThat(Api.status(this.api.get(LIST, this.nobody))).isEqualTo(403);
	}

	@Test
	void anUnknownAndADeletedDiagramAreNotFound() {
		String diagram = diagram("Gone " + Api.id());
		assertThat(Api.status(this.api.get(PORTAL + diagram, this.petra))).isEqualTo(200);
		assertThat(Api.status(this.api.call(HttpMethod.DELETE, "/api/v1/diagrams/" + diagram, null, this.kurt, "\"1\"")))
			.isEqualTo(204);
		assertThat(Api.status(this.api.get(PORTAL + diagram, this.petra))).isEqualTo(404);
		assertThat(Api.status(this.api.get(PORTAL + UUID.randomUUID(), this.petra))).isEqualTo(404);
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1", "0000000g-0000-0000-0000-000000000000" })
	void anIdThatIsNoUuidIsRejected(String id) {
		assertThat(Api.status(this.api.get(PORTAL + id, this.petra))).isEqualTo(400);
	}

	@Test
	void withoutPortalReadTheAnswerIs403AndWithoutASessionIs401() {
		String diagram = diagram("Closed " + Api.id());
		assertThat(Api.status(this.api.get(PORTAL + diagram, this.nobody))).isEqualTo(403);
		assertThat(this.mvc.get().uri(PORTAL + diagram).exchange().getResponse().getStatus()).isEqualTo(401);
	}

	// helpers

	private ObjectNode shapes(int... entities) {
		ObjectNode body = Api.object();
		ArrayNode array = body.putArray("shapes");
		int x = 0;
		for (int entity : entities) {
			array.add(Api.object().put("id", Api.id()).put("entityId", entity).put("x", BigDecimal.valueOf(x))
				.put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(36)).put("height", BigDecimal.valueOf(50)));
			x += 100;
		}
		return body;
	}

	private void save(String diagram, ObjectNode body) {
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
		this.api.ok(this.api.put("/api/v1/views/diagrams/" + diagram, body, this.kurt, "\"" + version + "\""));
	}

	private String diagram(String name) {
		return this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", name).put("viewpointId", viewpoint.toString()), this.kurt))
			.path("id")
			.asString();
	}

	private int entity(String name) {
		return this.api.entity(this.kurt, metatype("BPMN Data Object"), name);
	}

	private String metatype(String name) {
		return this.jdbc.queryForObject("SELECT id::text FROM metatypes WHERE name = ?", String.class, name);
	}

	private int events() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Integer.class);
	}

	private static JsonNode shapeOf(JsonNode view, int entityId) {
		return view.path("shapes")
			.valueStream()
			.filter((shape) -> shape.path("entity").path("id").asInt() == entityId)
			.findFirst()
			.orElseThrow();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-portal-diagram").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
