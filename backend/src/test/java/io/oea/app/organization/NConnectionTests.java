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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Specs diagram/n-connections and diagram/diagram-connections (us-066-lineage-view D4): the counts per edge, the
 * save of n-connections with {@code sourceEdgeConnectionId}, their removal, the search of their targets and the
 * allowed types without a target, at API level with the TOGAF and the BPMN package. The viewpoint of the tests
 * allows the data flow but not "Carries Data".
 */
@SpringBootTest
@AutoConfigureMockMvc
class NConnectionTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String VIEWS = "/api/v1/views/diagrams";

	private static final List<String> PACKAGES = List.of("oea-starter-togaf-classic", "oea-starter-bpmn");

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

	private TestPrincipals principals;

	private TestSession anna;

	private TestSession writer;

	private TestSession franz;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession admin = this.principals.personWithIdpRole("metamodel-admin");
		this.anna = this.principals.personWithIdpRole("enterprise-architect");
		this.writer = this.principals.personWithIdpRole("integration-writer");
		this.franz = this.principals.personWithIdpRole("viewer");
		if (!prepared) {
			for (String name : PACKAGES) {
				this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + name + "/import", null, admin));
			}
			viewpoint = this.jdbc.queryForObject("""
					INSERT INTO viewpoints (id, name, created_by) VALUES (gen_random_uuid(), 'Flows',
					(SELECT min(id) FROM persons)) RETURNING id""", UUID.class);
			for (String type : List.of("Application Component", "Data Object")) {
				this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?::uuid)", viewpoint,
						metatype(type));
			}
			this.jdbc.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES (?, ?::uuid)",
					viewpoint, metatype("Data Flow"));
			prepared = true;
		}
	}

	// ── the counts of an edge (2.5) ──────────────────────────────────────────

	@Test
	void anEdgeCarriesTheCountsPerMetatypeAndADeletedNConnectionDoesNotCount() {
		Flow flow = flow();
		int plain = entity("Application Component", "Plain");
		int plainFlow = connection("Data Flow", flow.sap, plain);
		for (int i = 0; i < 2; i++) {
			connection("Carries Data", flow.flow, entity("Data Object", "Object " + i + Api.id()));
		}
		int realized = connection("Realized By", flow.flow, entity("Data Object", "Realizer " + Api.id()));
		String diagram = diagram();
		ObjectNode body = layout();
		String sap = shape(body, flow.sap);
		String dwh = shape(body, flow.dwh);
		String other = shape(body, plain);
		edge(body, flow.flow, sap, dwh);
		edge(body, plainFlow, sap, other);
		JsonNode view = this.api.ok(save(diagram, body));
		JsonNode withCounts = edgeOf(view, flow.flow);
		assertThat(withCounts.path("nConnectionCount").asInt()).isEqualTo(3);
		assertThat(withCounts.path("nConnections").valueStream().map(NConnectionTests::describe))
			.containsExactly("Carries Data:2", "Realized By:1");
		JsonNode without = edgeOf(view, plainFlow);
		assertThat(without.path("nConnectionCount").asInt()).isZero();
		assertThat(without.path("nConnections")).isEmpty();
		// a deleted n-connection does not count after a reload
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				realized);
		JsonNode reloaded = edgeOf(view(diagram), flow.flow);
		assertThat(reloaded.path("nConnectionCount").asInt()).isEqualTo(2);
		assertThat(reloaded.path("nConnections")).hasSize(1);
	}

	// ── saving an n-connection (2.6) ─────────────────────────────────────────

	@Test
	void aCarriesDataFromTheEdgeOfADataFlowIsCreatedWithoutAnEdgeAndAudited() {
		Flow flow = flow();
		int object = entity("Data Object", "Order Item " + Api.id());
		String diagram = diagram();
		JsonNode view = this.api.ok(save(diagram, layoutOf(flow)));
		assertThat(edgeOf(view, flow.flow).path("nConnectionCount").asInt()).isZero();
		ObjectNode body = rewrite(view);
		newNConnection(body, "Carries Data", flow.flow, object);
		JsonNode saved = this.api.ok(save(diagram, body));
		assertThat(saved.path("edges")).hasSize(1);
		assertThat(edgeOf(saved, flow.flow).path("nConnectionCount").asInt()).isEqualTo(1);
		assertThat(edgeOf(saved, flow.flow).path("nConnections").get(0).path("metatypeName").asString())
			.isEqualTo("Carries Data");
		int created = this.jdbc.queryForObject("""
				SELECT c.entity_id FROM entity_connections c WHERE c.source_entity_id = ? AND c.target_entity_id = ?""",
				Integer.class, flow.flow, object);
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'entity.created' AND target_id = ?", Integer.class,
				Integer.toString(created))).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_edges WHERE connection_id = ?", Integer.class,
				created)).isZero();
	}

	@Test
	void anEdgeOfTheStoredLayoutThatTheRequestDoesNotRepeatIsAcceptedAsTheSource() {
		Flow flow = flow();
		int object = entity("Data Object", "Order Item " + Api.id());
		String diagram = diagram();
		this.api.ok(save(diagram, layoutOf(flow)));
		ObjectNode body = layout();
		newNConnection(body, "Carries Data", flow.flow, object);
		assertThat(Api.status(save(diagram, body))).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_connections WHERE source_entity_id = ?",
				Integer.class, flow.flow)).isEqualTo(1);
	}

	/** metatype of the new connection, target metatype, expected code (none: accepted) */
	@ParameterizedTest
	@CsvSource(nullValues = "-", value = { "Carries Data, Data Object, -", "Carries Data, Application Component, TARGET_NOT_ALLOWED",
			"Data Flow, Application Component, SOURCE_NOT_ALLOWED" })
	void theEndpointRulesOfTheEntityWriteApplyAndTheViewpointIsNotChecked(String type, String target, String code) {
		Flow flow = flow();
		int end = entity(target, "End " + Api.id());
		String diagram = diagram();
		ObjectNode body = layoutOf(flow);
		newNConnection(body, type, flow.flow, end);
		MvcTestResult result = save(diagram, body);
		if (code == null) {
			assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
		}
		else {
			assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
			assertThat(codes(result)).contains(code);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("newConnections[0]");
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE diagram_id = ?::uuid",
					Integer.class, diagram)).isZero();
		}
	}

	@Test
	void anEdgeConnectionAtAConnectionExceedsTheDepth() {
		Flow flow = flow();
		int object = entity("Data Object", "Order Item " + Api.id());
		// "Realized By" from the system to the data flow itself: a connection that ends at a connection, shown by an edge
		int atConnection = connection("Realized By", flow.sap, flow.flow);
		String diagram = diagram();
		UUID viewpointOfDiagram = UUID.fromString(this.jdbc.queryForObject(
				"SELECT viewpoint_id::text FROM diagrams WHERE id = ?::uuid", String.class, diagram));
		this.jdbc.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES (?, ?::uuid) ON CONFLICT DO NOTHING",
				viewpointOfDiagram, metatype("Realized By"));
		UUID sapShape = UUID.randomUUID();
		UUID flowShape = UUID.randomUUID();
		for (UUID[] row : List.of(new UUID[] { sapShape }, new UUID[] { flowShape })) {
			this.jdbc.update("""
					INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
					VALUES (?, ?::uuid, ?, 0, 0, 90, 60, ?)""", row[0], diagram, row[0].equals(sapShape) ? flow.sap : flow.flow,
					row[0].equals(sapShape) ? 0 : 1);
		}
		this.jdbc.update("""
				INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
				VALUES (gen_random_uuid(), ?::uuid, ?, ?, ?, 'straight')""", diagram, atConnection, sapShape, flowShape);
		ObjectNode body = layout();
		newNConnection(body, "Carries Data", atConnection, object);
		MvcTestResult result = save(diagram, body);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(codes(result)).contains("CONNECTION_DEPTH_EXCEEDED");
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
			.contains("newConnections[0]");
	}

	@Test
	void aConnectionThatNoEdgeShowsIsNotASourceAndTheSourceKeysAreChecked() {
		Flow flow = flow();
		Flow unshown = flow();
		int object = entity("Data Object", "Order Item " + Api.id());
		String diagram = diagram();
		JsonNode view = this.api.ok(save(diagram, layoutOf(flow)));
		ObjectNode body = rewrite(view);
		newNConnection(body, "Carries Data", unshown.flow, object);
		MvcTestResult notShown = save(diagram, body);
		assertThat(Api.status(notShown)).isEqualTo(422);
		assertThat(codes(notShown)).contains("EDGE_NOT_IN_LAYOUT");
		assertThat(Api.body(notShown).path("invalidFields").valueStream().map(JsonNode::asString))
			.contains("newConnections[0].sourceEdgeConnectionId");
		// both sources, none, and a new entity as target
		for (String variant : List.of("both", "none", "newTarget")) {
			ObjectNode request = rewrite(view);
			ObjectNode connection = newNConnection(request, "Carries Data", flow.flow, object);
			switch (variant) {
				case "both" -> connection.put("sourceShapeId", request.path("shapes").get(0).path("id").asString());
				case "none" -> connection.remove("sourceEdgeConnectionId");
				default -> {
					connection.remove("targetEntityId");
					connection.put("targetNewEntityKey", Api.id());
				}
			}
			MvcTestResult result = save(diagram, request);
			assertThat(Api.status(result)).as(variant).isEqualTo(422);
			assertThat(codes(result)).as(variant)
				.contains("newTarget".equals(variant) ? "ASSIGNMENT_TARGET_INVALID" : "CONNECTION_SOURCE_INVALID");
		}
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_connections WHERE source_entity_id = ?",
				Integer.class, flow.flow)).isZero();
	}

	// ── removing an n-connection (2.6) ───────────────────────────────────────

	@Test
	void anNConnectionIsRemovedSoftlyAndAudited() {
		Flow flow = flow();
		int carries = connection("Carries Data", flow.flow, entity("Data Object", "Order Item " + Api.id()));
		int other = connection("Carries Data", flow.flow, entity("Data Object", "Order " + Api.id()));
		String diagram = diagram();
		JsonNode view = this.api.ok(save(diagram, layoutOf(flow)));
		assertThat(edgeOf(view, flow.flow).path("nConnectionCount").asInt()).isEqualTo(2);
		ObjectNode body = rewrite(view);
		remove(body, carries, 1);
		JsonNode saved = this.api.ok(save(diagram, body));
		assertThat(edgeOf(saved, flow.flow).path("nConnectionCount").asInt()).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class,
				carries)).isTrue();
		assertThat(this.jdbc.queryForObject("SELECT deleted_at IS NULL FROM entities WHERE id = ?", Boolean.class, other))
			.isTrue();
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'entity.deleted' AND target_id = ?", Integer.class,
				Integer.toString(carries))).isEqualTo(1);
	}

	@Test
	void aConnectionOfNoEdgeIsNotRemovedAsAnNConnection() {
		Flow flow = flow();
		Flow unshown = flow();
		int carries = connection("Carries Data", unshown.flow, entity("Data Object", "Order Item " + Api.id()));
		int realized = connection("Realized By", unshown.sap, entity("Data Object", "Realizer " + Api.id()));
		String diagram = diagram();
		JsonNode view = this.api.ok(save(diagram, layoutOf(flow)));
		for (int[] row : new int[][] { { carries, 0 }, { realized, 1 } }) {
			ObjectNode body = rewrite(view);
			remove(body, row[0], 1);
			MvcTestResult result = save(diagram, body);
			assertThat(Api.status(result)).isEqualTo(422);
			assertThat(codes(result)).containsExactly(row[1] == 0 ? "NOT_AN_ASSIGNMENT" : "SOURCE_NOT_ON_DIAGRAM");
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("removedConnections[0].connectionId");
		}
	}

	@Test
	void theRemovalNeedsEntityDeleteAndThe403ComesBeforeA422AndAStaleVersionIs409() {
		Flow flow = flow();
		int carries = connection("Carries Data", flow.flow, entity("Data Object", "Order Item " + Api.id()));
		String diagram = diagram();
		JsonNode view = this.api.ok(save(diagram, layoutOf(flow)));
		ObjectNode body = rewrite(view);
		remove(body, carries, 1);
		// an invalid new connection besides: the writer without entity:delete gets 403, not 422
		ObjectNode bad = newNConnection(body, "Carries Data", flow.flow, entity("Application Component", "Wrong " + Api.id()));
		MvcTestResult forbidden = this.api.put(VIEWS + "/" + diagram, body, this.writer, "\"" + version(diagram) + "\"");
		assertThat(Api.status(forbidden)).isEqualTo(403);
		assertThat(this.jdbc.queryForObject("SELECT deleted_at IS NULL FROM entities WHERE id = ?", Boolean.class, carries))
			.isTrue();
		// the owner of entity:delete: the stale version is 409 and nothing changes
		((ArrayNode) body.path("newConnections")).remove(0);
		((ObjectNode) body.path("removedConnections").get(0)).put("expectedVersion", 7);
		bad.removeAll();
		MvcTestResult stale = save(diagram, body);
		assertThat(Api.status(stale)).as(() -> Api.content(stale)).isEqualTo(409);
		assertThat(Api.body(stale).path("type").asString()).endsWith("entity-version-conflict");
		assertThat(this.jdbc.queryForObject("SELECT deleted_at IS NULL FROM entities WHERE id = ?", Boolean.class, carries))
			.isTrue();
	}

	@Test
	void fiveHundredNewAndFiveHundredRemovedConnectionsAreAcceptedAndFiveHundredAndOneAreRejected() {
		Flow flow = flow();
		int object = entity("Data Object", "Order Item " + Api.id());
		String diagram = diagram();
		JsonNode view = this.api.ok(save(diagram, layoutOf(flow)));
		// 501 new and 501 removed: 400 and nothing changes
		ObjectNode tooManyNew = rewrite(view);
		for (int i = 0; i < 501; i++) {
			newNConnection(tooManyNew, "Carries Data", flow.flow, object);
		}
		assertThat(Api.status(save(diagram, tooManyNew))).isEqualTo(400);
		ObjectNode tooManyRemoved = rewrite(view);
		for (int i = 1; i <= 501; i++) {
			remove(tooManyRemoved, i, 1);
		}
		assertThat(Api.status(save(diagram, tooManyRemoved))).isEqualTo(400);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_connections WHERE source_entity_id = ?",
				Integer.class, flow.flow)).isZero();
		// 500 new
		ObjectNode newOnes = rewrite(view);
		for (int i = 0; i < 500; i++) {
			newNConnection(newOnes, "Carries Data", flow.flow, object);
		}
		JsonNode saved = this.api.ok(save(diagram, newOnes));
		assertThat(edgeOf(saved, flow.flow).path("nConnectionCount").asInt()).isEqualTo(500);
		// 500 removed
		ObjectNode removeOnes = rewrite(saved);
		this.jdbc.queryForList("SELECT entity_id FROM entity_connections WHERE source_entity_id = ?", Integer.class,
				flow.flow).forEach((id) -> remove(removeOnes, id, 1));
		assertThat(removeOnes.path("removedConnections")).hasSize(500);
		JsonNode after = this.api.ok(save(diagram, removeOnes));
		assertThat(edgeOf(after, flow.flow).path("nConnectionCount").asInt()).isZero();
	}

	// ── the targets (2.7) ────────────────────────────────────────────────────

	@Test
	void theTargetsOfAConnectionTypeAreItsAllowedTargetsAndTheirSubtypes() {
		Flow flow = flow();
		String diagram = diagram();
		String sub = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, FALSE, ?::uuid) RETURNING id::text""", String.class,
				"Order Item Type " + Api.id().substring(0, 8), metatype("Data Object"));
		String p = "Ord" + Api.id().substring(0, 5);
		int order = entity("Data Object", p + " Order");
		int item = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, sub, p + " Order Item");
		int system = entity("Application Component", p + " Order System");
		JsonNode found = this.api.ok(this.api.get(targets(diagram, "Carries Data", p), this.franz));
		List<Integer> ids = found.path("items").valueStream().map((entry) -> entry.path("id").asInt()).toList();
		assertThat(ids).containsExactly(order, item);
		assertThat(ids).doesNotContain(system);
		assertThat(found.path("items").get(0).path("metatype").path("name").asString()).isEqualTo("Data Object");
	}

	@Test
	void theTypesThatMayNotStartAtAConnectionAreRejectedNamingTheConnectionMetatype() {
		Flow flow = flow();
		String diagram = diagram();
		// an element type, a type naming no connection as source ("Data Flow"), one with an empty source list, an unknown type
		for (String type : List.of(metatype("Application Component"), metatype("Data Flow"), metatype("Realized By"), Api.id())) {
			MvcTestResult result = this.api.get(VIEWS + "/" + diagram + "/reference-targets?part=n-connection&connectionMetatypeId=" + type,
					this.franz);
			assertThat(Api.status(result)).as(type).isEqualTo(422);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("connectionMetatypeId");
		}
		// the id with another part, and the part without the id
		for (String query : List.of("part=role&connectionMetatypeId=" + metatype("Carries Data"), "part=n-connection")) {
			MvcTestResult result = this.api.get(VIEWS + "/" + diagram + "/reference-targets?" + query, this.franz);
			assertThat(Api.status(result)).as(query).isEqualTo(422);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("connectionMetatypeId");
		}
		assertThat(Api.status(this.api.get(targets(diagram, "Carries Data", "x"), this.nobody()))).isEqualTo(403);
	}

	@Test
	void theQueryOfTheTargetSearchHasALimitOf255Characters() {
		Flow flow = flow();
		String diagram = diagram();
		assertThat(Api.status(this.api.get(targets(diagram, "Carries Data", "a".repeat(255)), this.franz))).isEqualTo(200);
		assertThat(Api.status(this.api.get(targets(diagram, "Carries Data", "a".repeat(256)), this.franz))).isEqualTo(400);
	}

	@Test
	void theAllowedTypesWithoutATargetListTheTypesWithASourceListThatAllowsTheSource() {
		JsonNode without = this.api.ok(this.api.get("/api/v1/metamodel/allowed-connections?sourceMetatypeId="
				+ metatype("Data Flow"), this.franz));
		List<String> names = without.path("options")
			.valueStream()
			.map((option) -> option.path("connectionMetatype").path("name").asString())
			.toList();
		assertThat(names).contains("Carries Data").doesNotContain("Realized By", "Data Flow");
		assertThat(without.path("options").get(0).path("direction").asString()).isEqualTo("source-to-target");
		// an element source has none
		assertThat(this.api.ok(this.api.get("/api/v1/metamodel/allowed-connections?sourceMetatypeId="
				+ metatype("Application Component"), this.franz)).path("options")).isEmpty();
		// with a target the answer is as before
		JsonNode with = this.api.ok(this.api.get("/api/v1/metamodel/allowed-connections?sourceMetatypeId="
				+ metatype("Data Flow") + "&targetMetatypeId=" + metatype("Data Object"), this.franz));
		assertThat(with.path("options").valueStream().map((option) -> option.path("connectionMetatype").path("name").asString()))
			.contains("Carries Data", "Realized By");
	}

	// ── fixtures ─────────────────────────────────────────────────────────────

	private record Flow(int sap, int dwh, int flow) {
	}

	private Flow flow() {
		int sap = entity("Application Component", "SAP ERP " + Api.id());
		int dwh = entity("Application Component", "DWH " + Api.id());
		return new Flow(sap, dwh, connection("Data Flow", sap, dwh));
	}

	/** The layout with the system, the warehouse and the edge of the flow. */
	private ObjectNode layoutOf(Flow flow) {
		ObjectNode body = layout();
		String sap = shape(body, flow.sap);
		String dwh = shape(body, flow.dwh);
		edge(body, flow.flow, sap, dwh);
		return body;
	}

	private String targets(String diagram, String type, String q) {
		return VIEWS + "/" + diagram + "/reference-targets?part=n-connection&connectionMetatypeId=" + metatype(type) + "&q=" + q;
	}

	private TestSession nobody() {
		return this.principals.personWithoutRole();
	}

	private String diagram() {
		return this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Flows " + Api.id()).put("viewpointId", viewpoint.toString()), this.anna))
			.path("id")
			.asString();
	}

	private JsonNode view(String diagram) {
		return this.api.ok(this.api.get(VIEWS + "/" + diagram, this.franz));
	}

	private int version(String diagram) {
		return this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
	}

	private MvcTestResult save(String diagram, ObjectNode body) {
		return this.api.put(VIEWS + "/" + diagram, body, this.anna, "\"" + version(diagram) + "\"");
	}

	private ObjectNode layout() {
		ObjectNode body = Api.object();
		body.putArray("shapes");
		return body;
	}

	private String shape(ObjectNode body, int entityId) {
		String id = Api.id();
		((ArrayNode) body.path("shapes")).add(Api.object()
			.put("id", id)
			.put("entityId", entityId)
			.put("x", BigDecimal.valueOf(((ArrayNode) body.path("shapes")).size() * 200))
			.put("y", BigDecimal.ZERO)
			.put("width", BigDecimal.valueOf(120))
			.put("height", BigDecimal.valueOf(60)));
		return id;
	}

	private void edge(ObjectNode body, int connection, String source, String target) {
		if (!body.has("edges")) {
			body.putArray("edges");
		}
		((ArrayNode) body.path("edges")).add(Api.object()
			.put("id", Api.id())
			.put("connectionId", connection)
			.put("sourceShapeId", source)
			.put("targetShapeId", target).put("routing", "straight")
			.<ObjectNode>set("points", JsonMapper.shared().createArrayNode()));
	}

	/** Adds a new connection without an edge from the connection of an edge to an existing entity. */
	private ObjectNode newNConnection(ObjectNode body, String type, int sourceConnection, int target) {
		if (!body.has("newConnections")) {
			body.putArray("newConnections");
		}
		ObjectNode connection = Api.object()
			.put("key", Api.id())
			.put("metatypeId", metatype(type))
			.put("sourceEdgeConnectionId", sourceConnection)
			.put("targetEntityId", target);
		((ArrayNode) body.path("newConnections")).add(connection);
		return connection;
	}

	private void remove(ObjectNode body, int connection, int version) {
		if (!body.has("removedConnections")) {
			body.putArray("removedConnections");
		}
		((ArrayNode) body.path("removedConnections"))
			.add(Api.object().put("connectionId", connection).put("expectedVersion", version));
	}

	/** The layout of a view as a save request: its shapes and edges, nothing else. */
	private ObjectNode rewrite(JsonNode view) {
		ObjectNode body = layout();
		for (JsonNode shape : view.path("shapes")) {
			((ArrayNode) body.path("shapes")).add(Api.object()
				.put("id", shape.path("id").asString())
				.put("entityId", shape.path("entity").path("id").asInt())
				.put("x", shape.path("x").decimalValue())
				.put("y", shape.path("y").decimalValue())
				.put("width", shape.path("width").decimalValue())
				.put("height", shape.path("height").decimalValue()));
		}
		ArrayNode edges = body.putArray("edges");
		for (JsonNode edge : view.path("edges")) {
			edges.add(Api.object()
				.put("id", edge.path("id").asString())
				.put("connectionId", edge.path("connection").path("id").asInt())
				.put("sourceShapeId", edge.path("sourceShapeId").asString())
				.put("targetShapeId", edge.path("targetShapeId").asString()).put("routing", "straight")
				.<ObjectNode>set("points", JsonMapper.shared().createArrayNode()));
		}
		return body;
	}

	private static JsonNode edgeOf(JsonNode view, int connection) {
		return view.path("edges")
			.valueStream()
			.filter((edge) -> edge.path("connection").path("id").asInt() == connection)
			.findFirst()
			.orElseThrow(() -> new AssertionError("no edge of " + connection + " in " + view.path("edges")));
	}

	private static String describe(JsonNode count) {
		return count.path("metatypeName").asString() + ":" + count.path("count").asInt();
	}

	private static List<String> codes(MvcTestResult result) {
		return Api.body(result).path("errors").valueStream().map((error) -> error.path("code").asString()).toList();
	}

	private int entity(String type, String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, metatype(type), name);
	}

	private int connection(String type, int source, int target) {
		int id = entity(type, "Link " + source + "-" + target);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
		return id;
	}

	private String metatype(String name) {
		return this.jdbc.queryForObject("SELECT id::text FROM metatypes WHERE name = ? AND source_package_id = ANY (?)",
				String.class, name, (Object) PACKAGES.toArray(String[]::new));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-n-connections").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
