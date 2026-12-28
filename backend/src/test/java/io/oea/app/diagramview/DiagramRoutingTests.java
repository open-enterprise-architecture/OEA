package io.oea.app.diagramview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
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
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec diagram/diagram-connections, requirement "Course of a connection", and metamodel/viewpoints, requirement
 * "Default course of connections per viewpoint" (US-122; design D1 and D6 of us-122-connection-routing): the course of an
 * edge in the view and the save, and the default course of a viewpoint in the view, on an own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DiagramRoutingTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String DIAGRAMS = "/api/v1/diagrams";

	private static final String VIEWS = "/api/v1/views/diagrams";

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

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

	private TestPrincipals principals;

	private TestSession kurt;

	private TestSession anna;

	private TestSession franz;

	private long kurtId;

	private UUID component;

	private UUID process;

	/** A connection metatype the viewpoint allows (component to component or process), and one it does not. */
	private UUID flow;

	private UUID foreignFlow;

	private UUID viewpoint;

	private String diagram;

	private final List<UUID> connectionTypes = new ArrayList<>();

	private int erp;

	private int crm;

	private int approval;

	private String erpShape;

	private String crmShape;

	private String approvalShape;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = this.principals.personWithIdpRole("enterprise-architect");
		this.anna = this.principals.personWithIdpRole("solution-architect");
		this.franz = this.principals.personWithIdpRole("viewer");
		this.kurtId = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		this.component = metatype("Application Component " + suffix(), false);
		this.process = metatype("Business Process " + suffix(), false);
		this.flow = connectionType("Flow " + suffix());
		this.foreignFlow = connectionType("Foreign Flow " + suffix());
		this.viewpoint = this.jdbc.queryForObject("""
				INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), ?, 'bpmn2', ?)
				RETURNING id""", UUID.class, unique("Process Model"), this.kurtId);
		for (UUID type : List.of(this.component, this.process)) {
			this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", this.viewpoint,
					type);
		}
		this.jdbc.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES (?, ?)",
				this.viewpoint, this.flow);
		this.diagram = diagram(unique("Order to Cash"));
		this.erp = entity("SAP ERP", this.component);
		this.crm = entity("CRM Cloud", this.component);
		this.approval = entity("Invoice Approval", this.process);
		this.erpShape = id();
		this.crmShape = id();
		this.approvalShape = id();
	}

	@ParameterizedTest
	@ValueSource(strings = { "straight", "curved", "orthogonal" })
	void eachCourseIsStoredAndReadBack(String routing) {
		int link = connection(this.flow, "SAP ERP → CRM Cloud", this.erp, this.crm);
		String edge = id();
		ObjectNode body = layout();
		body.withArray("edges").add(edge(edge, link, this.erpShape, this.crmShape).put("routing", routing));
		saveOk(1, body);
		assertThat(view().path("edges").get(0).path("routing").asString()).isEqualTo(routing);
		assertThat(this.jdbc.queryForObject("SELECT routing FROM diagram_edges WHERE id = ?::uuid", String.class, edge))
			.isEqualTo(routing);
	}

	@ParameterizedTest
	@ValueSource(strings = { "zigzag", "", "Curved", "STRAIGHT", "null", "missing" })
	void anEdgeWithoutAValidCourseIsRejectedWith400AndNothingChanges(String routing) {
		int link = connection(this.flow, "SAP ERP → CRM Cloud", this.erp, this.crm);
		ObjectNode body = layout();
		ObjectNode edge = edge(id(), link, this.erpShape, this.crmShape);
		switch (routing) {
			case "missing" -> edge.remove("routing");
			case "null" -> edge.putNull("routing");
			default -> edge.put("routing", routing);
		}
		body.withArray("edges").add(edge);
		assertThat(status(save(1, body, this.anna))).isEqualTo(400);
		assertThat(edgeCount()).isZero();
		assertThat(version(this.diagram)).isEqualTo(1);
	}

	@Test
	void aSaveThatChangesOnlyTheCourseRaisesTheVersionAndLogsAnEdgeSetWithTheCourse() {
		int link = connection(this.flow, "SAP ERP → CRM Cloud", this.erp, this.crm);
		String edge = id();
		ObjectNode body = layout();
		body.withArray("edges").add(edge(edge, link, this.erpShape, this.crmShape, point(120, 30)));
		int first = saveOk(1, body).path("diagram").path("version").asInt();
		ObjectNode changed = layout();
		changed.withArray("edges").add(edge(edge, link, this.erpShape, this.crmShape, point(120, 30)).put("routing", "curved"));
		JsonNode saved = saveOk(first, changed);
		assertThat(saved.path("diagram").path("version").asInt()).isEqualTo(first + 1);
		assertThat(saved.path("edges").get(0).path("routing").asString()).isEqualTo("curved");
		assertThat(saved.path("edges").get(0).path("points")).hasSize(1);
		assertThat(this.jdbc.queryForList("""
				SELECT attribute || '=' || old_value || '>' || new_value FROM diagram_operations
				WHERE diagram_id = ?::uuid AND kind = 'edge.set' AND target_id = ?""", String.class, this.diagram, edge))
			.containsExactly("routing=\"straight\">\"curved\"");
	}

	@Test
	void aSavedNewEdgeIsLoggedWithItsCourse() {
		int link = connection(this.flow, "SAP ERP → CRM Cloud", this.erp, this.crm);
		String edge = id();
		ObjectNode body = layout();
		body.withArray("edges").add(edge(edge, link, this.erpShape, this.crmShape).put("routing", "orthogonal"));
		saveOk(1, body);
		assertThat(this.jdbc.queryForObject("""
				SELECT new_value FROM diagram_operations WHERE diagram_id = ?::uuid AND kind = 'edge.add' AND target_id = ?""",
				String.class, this.diagram, edge)).contains("\"routing\": \"orthogonal\"");
	}

	@Test
	void aReaderCannotSaveACourse() {
		int link = connection(this.flow, "SAP ERP → CRM Cloud", this.erp, this.crm);
		ObjectNode body = layout();
		body.withArray("edges").add(edge(id(), link, this.erpShape, this.crmShape));
		assertThat(status(save(1, body, this.franz))).isEqualTo(403);
		assertThat(edgeCount()).isZero();
	}

	@Test
	void theDatabaseRefusesAnUnknownCourse() {
		int link = connection(this.flow, "SAP ERP → CRM Cloud", this.erp, this.crm);
		ObjectNode body = layout();
		body.withArray("edges").add(edge(id(), link, this.erpShape, this.crmShape));
		saveOk(1, body);
		assertThatExceptionOfType(DataAccessException.class)
			.isThrownBy(() -> this.jdbc.update("UPDATE diagram_edges SET routing = 'zigzag' WHERE diagram_id = ?::uuid", this.diagram))
			.withMessageContaining("diagram_edges_routing_check");
		assertThatExceptionOfType(DataAccessException.class)
			.isThrownBy(() -> this.jdbc.update("UPDATE diagram_edges SET routing = NULL WHERE diagram_id = ?::uuid", this.diagram));
		assertThatExceptionOfType(DataAccessException.class)
			.isThrownBy(() -> this.jdbc.update("UPDATE viewpoints SET default_routing = 'zigzag' WHERE id = ?", this.viewpoint))
			.withMessageContaining("viewpoints_default_routing_check");
	}

	@Test
	void theTablesKeepNoDefaultForTheCourseOfAnEdgeAndOrthogonalForAViewpoint() {
		assertThat(this.jdbc.queryForObject("""
				SELECT column_default FROM information_schema.columns
				WHERE table_name = 'diagram_edges' AND column_name = 'routing'""", String.class)).isNull();
		assertThat(this.jdbc.queryForObject("""
				SELECT column_default FROM information_schema.columns
				WHERE table_name = 'viewpoints' AND column_name = 'default_routing'""", String.class)).contains("orthogonal");
	}

	@ParameterizedTest
	@ValueSource(strings = { "straight", "curved", "orthogonal" })
	void theViewReturnsTheDefaultCourseOfTheViewpoint(String routing) {
		this.jdbc.update("UPDATE viewpoints SET default_routing = ? WHERE id = ?", routing, this.viewpoint);
		assertThat(view().path("viewpoint").path("defaultRouting").asString()).isEqualTo(routing);
	}

	@Test
	void aViewpointWithoutAChoiceReturnsOrthogonal() {
		assertThat(view().path("viewpoint").path("defaultRouting").asString()).isEqualTo("orthogonal");
	}

	@Test
	void changingTheDefaultOfTheViewpointChangesNoStoredEdge() {
		int link = connection(this.flow, "SAP ERP → CRM Cloud", this.erp, this.crm);
		ObjectNode body = layout();
		body.withArray("edges").add(edge(id(), link, this.erpShape, this.crmShape));
		saveOk(1, body);
		this.jdbc.update("UPDATE viewpoints SET default_routing = 'curved' WHERE id = ?", this.viewpoint);
		assertThat(view().path("edges").get(0).path("routing").asString()).isEqualTo("straight");
	}

	// helpers

	private ObjectNode layout() {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		ArrayNode shapes = body.putArray("shapes");
		shapes.add(shape(this.erpShape, this.erp, 0, 0, 90, 30));
		shapes.add(shape(this.crmShape, this.crm, 200, 0, 90, 30));
		shapes.add(shape(this.approvalShape, this.approval, 400, 0, 90, 30));
		return body;
	}

	private static ObjectNode shape(String id, int entityId, double x, double y, double width, double height) {
		return geometry(JsonMapper.shared().createObjectNode().put("id", id).put("entityId", entityId), x, y, width,
				height);
	}

	private static ObjectNode newShape(String id, String key, double x, double y, double width, double height) {
		return geometry(JsonMapper.shared().createObjectNode().put("id", id).put("newEntityKey", key), x, y, width,
				height);
	}

	private static ObjectNode geometry(ObjectNode shape, double x, double y, double width, double height) {
		return shape.put("x", BigDecimal.valueOf(x))
			.put("y", BigDecimal.valueOf(y))
			.put("width", BigDecimal.valueOf(width))
			.put("height", BigDecimal.valueOf(height));
	}

	private static ObjectNode newEntity(String key, UUID metatype, String name) {
		return JsonMapper.shared()
			.createObjectNode()
			.put("key", key)
			.put("metatypeId", metatype.toString())
			.put("name", name);
	}

	private static ObjectNode point(double x, double y) {
		return JsonMapper.shared().createObjectNode().put("x", BigDecimal.valueOf(x)).put("y", BigDecimal.valueOf(y));
	}

	private static ObjectNode edge(String id, int connectionId, String source, String target, ObjectNode... points) {
		ObjectNode edge = JsonMapper.shared()
			.createObjectNode()
			.put("id", id)
			.put("connectionId", connectionId)
			.put("sourceShapeId", source)
			.put("targetShapeId", target).put("routing", "straight");
		ArrayNode array = edge.putArray("points");
		for (ObjectNode point : points) {
			array.add(point);
		}
		return edge;
	}

	private static ObjectNode newEdge(String id, String key, String source, String target, ObjectNode... points) {
		ObjectNode edge = edge(id, 1, source, target, points);
		edge.remove("connectionId");
		return edge.put("newConnectionKey", key);
	}

	private static ObjectNode newConnection(String key, UUID metatype) {
		return JsonMapper.shared().createObjectNode().put("key", key).put("metatypeId", metatype.toString());
	}

	private MvcTestResult save(int version, ObjectNode body, TestSession session) {
		return call(HttpMethod.PUT, VIEWS + "/" + this.diagram, body, session, "\"" + version + "\"");
	}

	private JsonNode saveOk(int version, ObjectNode body) {
		return ok(save(version, body, this.anna));
	}

	private MvcTestResult saveRaw(int version, String text) {
		return this.mvc.put()
			.uri(VIEWS + "/" + this.diagram)
			.cookie(new Cookie(SessionCookie.NAME, this.anna.token()))
			.header(CsrfOriginFilter.HEADER, this.anna.csrfToken())
			.header("If-Match", "\"" + version + "\"")
			.contentType("application/json")
			.content(text)
			.exchange();
	}

	private JsonNode view() {
		return ok(call(HttpMethod.GET, VIEWS + "/" + this.diagram, null, this.franz, null));
	}

	private static ObjectNode query(List<Integer> placed, List<Integer> shown) {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		ArrayNode entityIds = body.putArray("entityIds");
		placed.forEach(entityIds::add);
		ArrayNode shownEntityIds = body.putArray("shownEntityIds");
		shown.forEach(shownEntityIds::add);
		return body;
	}

	private MvcTestResult find(List<Integer> placed, List<Integer> shown, TestSession session) {
		return call(HttpMethod.POST, VIEWS + "/" + this.diagram + "/connections/query", query(placed, shown), session,
				null);
	}

	private static List<Integer> connectionIds(JsonNode offered) {
		List<Integer> ids = new ArrayList<>();
		offered.path("items").forEach((item) -> ids.add(item.path("connection").path("id").asInt()));
		return ids;
	}

	private static List<String> edgeIds(JsonNode view) {
		List<String> ids = new ArrayList<>();
		view.path("edges").forEach((edge) -> ids.add(edge.path("id").asString()));
		return ids;
	}

	private UUID metatype(String name, boolean connection) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES (?::uuid, ?, ?) RETURNING id""", UUID.class,
				INSTANCE, name, connection);
	}

	/** A connection metatype from a component to a component or a process. */
	private UUID connectionType(String name) {
		UUID type = metatype(name, true);
		this.connectionTypes.add(type);
		this.jdbc.update("""
				INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id)
				VALUES (?, 'source', ?), (?, 'source', ?), (?, 'target', ?), (?, 'target', ?)""", type, this.component,
				type, this.process, type, this.component, type, this.process);
		return type;
	}

	private int entity(String name, UUID metatype) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id""", Integer.class,
				metatype, name, this.kurtId);
	}

	private int connection(UUID metatype, String name, int source, int target) {
		int id = entity(name, metatype);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
		return id;
	}

	private void deleteEntity(int id) {
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.kurtId, id);
	}

	private void restoreEntity(int id) {
		this.jdbc.update("UPDATE entities SET deleted_at = NULL, deleted_by = NULL WHERE id = ?", id);
	}

	private String diagram(String name) {
		MvcTestResult result = call(HttpMethod.POST, DIAGRAMS,
				JsonMapper.shared()
					.createObjectNode()
					.put("name", name)
					.put("viewpointId", this.viewpoint.toString()),
				this.anna, null);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(201);
		return body(result).path("id").asString();
	}

	private int version(String id) {
		return this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, id);
	}

	private int edgeCount() {
		return edgeCountOf(this.diagram);
	}

	private int edgeCountOf(String diagram) {
		return this.jdbc.queryForObject("SELECT count(*) FROM diagram_edges WHERE diagram_id = ?::uuid", Integer.class,
				diagram);
	}

	/** The connections of the metatypes of this test that are not deleted. */
	private int connectionCount() {
		return this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE deleted_at IS NULL AND metatype_id = ANY (?::uuid[])",
				Integer.class, (Object) this.connectionTypes.stream().map(UUID::toString).toArray(String[]::new));
	}

	private int auditCount(String type, String target) {
		return this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = ? AND (target_id = ? OR entity_id::text = ?)""",
				Integer.class, type, target, target);
	}

	private JsonNode auditDetails(String type, Object target) {
		String column = (target instanceof Integer) ? "entity_id" : "target_id";
		String json = this.jdbc.queryForObject("SELECT details::text FROM audit.events WHERE event_type = ? AND "
				+ column + " = ? ORDER BY id DESC LIMIT 1", String.class, type,
				(target instanceof Integer) ? target : target.toString());
		return JsonMapper.shared().readTree(json);
	}

	private static String firstField(MvcTestResult result) {
		assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
		return body(result).path("errors").get(0).path("field").asString();
	}

	private static String firstCode(MvcTestResult result) {
		return body(result).path("errors").get(0).path("code").asString();
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		return body(result);
	}

	private static int status(MvcTestResult result) {
		return result.getResponse().getStatus();
	}

	private MvcTestResult call(HttpMethod method, String path, JsonNode body, TestSession session, String ifMatch) {
		var request = this.mvc.method(method)
			.uri(java.net.URI.create(path.replace(" ", "%20")))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken());
		if (ifMatch != null) {
			request = request.header("If-Match", ifMatch);
		}
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static JsonNode body(MvcTestResult result) {
		return JsonMapper.shared().readTree(content(result));
	}

	private static String id() {
		return UUID.randomUUID().toString();
	}

	private static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static String unique(String name) {
		return name + " " + suffix();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-diagram-connections").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
