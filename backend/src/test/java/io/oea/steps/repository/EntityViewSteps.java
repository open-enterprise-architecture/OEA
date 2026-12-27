package io.oea.steps.repository;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/repository/entity-details.feature, entity-search.feature and
 * features/diagram/n-connections.feature (us-066-lineage-view). The imports change the metamodel of the instance,
 * so the features share an instance of their own; every scenario starts from an empty repository. Entities are
 * addressed by their names within a scenario; their fixtures are written with SQL.
 */
public class EntityViewSteps {

	private static final List<String> PACKAGES = List.of("oea-starter-togaf-classic", "oea-starter-bpmn");

	private static final String VIEWS = "/api/v1/views/diagrams";

	private static RepositoryInstance shared;

	private static String viewpoint;

	private final Map<String, Integer> entities = new HashMap<>();

	private String diagram;

	private String edgeConnection;

	private JsonNode view;

	private HttpResponse<String> response;

	@Given("an instance of its own for the entity views")
	public void instance() throws Exception {
		synchronized (EntityViewSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start();
				for (String id : PACKAGES) {
					HttpResponse<String> imported = shared.post("/api/v1/metamodel/starter-packages/" + id + "/import", "",
							shared.metamodelAdmin(), Map.of());
					assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
				}
				shared.oidc().update("""
						INSERT INTO viewpoints (id, name, created_by) SELECT gen_random_uuid(), 'View flows', min(id) FROM persons""");
				viewpoint = shared.oidc().single("SELECT id::text FROM viewpoints WHERE name = 'View flows'");
				for (String type : List.of("Application Component", "Data Object")) {
					shared.oidc().update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES ('" + viewpoint
							+ "', '" + metatype(type) + "')");
				}
				shared.oidc().update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES ('"
						+ viewpoint + "', '" + metatype("Data Flow") + "')");
			}
		}
		this.entities.clear();
		this.diagram = null;
		this.response = null;
		shared.oidc().update("DELETE FROM diagrams");
		shared.oidc().update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE deleted_at IS NULL");
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	// Given

	@Given("the view entity {string} of the type {string}")
	public void entity(String name, String type) throws Exception {
		this.entities.put(name, Integer.parseInt(shared.oidc().single("INSERT INTO entities (metatype_id, name, created_by) VALUES ('"
				+ metatype(type) + "', '" + quoted(name) + "', (SELECT min(id) FROM persons)) RETURNING id::text")));
	}

	@Given("a view connection {string} of the type {string} from {string} to {string}")
	public void connection(String name, String type, String source, String target) throws Exception {
		entity(name, type);
		shared.oidc().update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES ("
				+ this.entities.get(name) + ", " + this.entities.get(source) + ", " + this.entities.get(target) + ")");
	}

	@Given("the view entity {string} is deleted")
	public void deleted(String name) throws Exception {
		shared.oidc().update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = "
				+ this.entities.get(name));
	}

	@Given("a view diagram showing the data flow {string}")
	public void diagramOf(String flow) throws Exception {
		ObjectNode create = JsonMapper.shared().createObjectNode().put("name", "Flows " + UUID.randomUUID()).put("viewpointId", viewpoint);
		HttpResponse<String> created = shared.send("POST", "/api/v1/diagrams", create.toString(), shared.architect());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		this.diagram = JsonMapper.shared().readTree(created.body()).path("id").asString();
		ObjectNode body = JsonMapper.shared().createObjectNode();
		ArrayNode shapes = body.putArray("shapes");
		String[] ends = ends(flow);
		String source = UUID.randomUUID().toString();
		String target = UUID.randomUUID().toString();
		shape(shapes, source, ends[0], 0);
		shape(shapes, target, ends[1], 300);
		body.putArray("edges")
			.add(JsonMapper.shared().createObjectNode()
				.put("id", UUID.randomUUID().toString())
				.put("connectionId", this.entities.get(flow))
				.put("sourceShapeId", source)
				.put("targetShapeId", target).put("routing", "straight")
				.<ObjectNode>set("points", JsonMapper.shared().createArrayNode()));
		this.view = JsonMapper.shared().readTree(save(body).body());
		assertThat(this.view.path("edges")).hasSize(1);
	}

	// When

	@When("the viewer reads the details of {string}")
	public void viewerReads(String name) throws Exception {
		this.response = shared.send("GET", "/api/v1/entities/" + this.entities.get(name) + "/details", null, shared.viewer());
	}

	@When("the architect reads the details of {string}")
	public void architectReads(String name) throws Exception {
		this.response = shared.send("GET", "/api/v1/entities/" + this.entities.get(name) + "/details", null, shared.architect());
	}

	@When("the viewer reads the details of the ID {int}")
	public void viewerReadsId(int id) throws Exception {
		this.response = shared.send("GET", "/api/v1/entities/" + id + "/details", null, shared.viewer());
	}

	@When("the viewer lists the {string} connections of {string} in the direction {string}")
	public void list(String type, String name, String direction) throws Exception {
		list(type, name, direction, "");
	}

	@When("the viewer lists the {string} connections of {string} in the direction {string} with the page size {int}")
	public void listPaged(String type, String name, String direction, int size) throws Exception {
		list(type, name, direction, "&pageSize=" + size);
	}

	@When("the viewer searches the entities for {string}")
	public void search(String q) throws Exception {
		get("/api/v1/views/entities?q=" + URLEncoder.encode(q, StandardCharsets.UTF_8));
	}

	@When("the viewer searches the entities for {int} characters with the page size {int}")
	public void searchLong(int length, int size) throws Exception {
		get("/api/v1/views/entities?pageSize=" + size + "&q=" + "a".repeat(length));
	}

	@When("the viewer searches the entities of the metatype {string}")
	public void searchType(String type) throws Exception {
		get("/api/v1/views/entities?metatypeId=" + metatype(type));
	}

	@When("the viewer searches the targets of {string} with {string}")
	public void targets(String type, String q) throws Exception {
		get(VIEWS + "/" + this.diagram + "/reference-targets?part=n-connection&connectionMetatypeId=" + metatype(type) + "&q="
				+ URLEncoder.encode(q, StandardCharsets.UTF_8));
	}

	@When("the architect adds {string} from the edge of {string} to {string} and saves")
	public void addFromEdge(String type, String flow, String target) throws Exception {
		add(type, flow, target);
	}

	@When("the architect adds {string} from the connection {string} to {string} and saves")
	public void addFromConnection(String type, String source, String target) throws Exception {
		add(type, source, target);
	}

	@When("the architect removes the n-connection {string} and saves")
	public void remove(String name) throws Exception {
		ObjectNode body = layoutOf(this.view);
		body.putArray("removedConnections")
			.add(JsonMapper.shared().createObjectNode().put("connectionId", this.entities.get(name)).put("expectedVersion", 1));
		this.response = save(body);
		afterSave();
	}

	// Then

	@Then("the view answer is {int}")
	public void status(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the view answer is {int} naming {string}")
	public void statusNaming(int status, String field) throws Exception {
		status(status);
		assertThat(json().path("invalidFields").valueStream().map(JsonNode::asString)).contains(field);
	}

	@Then("the view issue is {string}")
	public void issue(String code) throws Exception {
		assertThat(json().path("errors").valueStream().map((error) -> error.path("code").asString())).contains(code);
	}

	@Then("the details count {string} {string} {int}")
	public void count(String type, String direction, int count) throws Exception {
		assertThat(json().path("connectionCounts")
			.valueStream()
			.filter((entry) -> type.equals(entry.path("metatype").path("name").asString())
					&& direction.equals(entry.path("direction").asString()))
			.map((entry) -> entry.path("count").asInt())).containsExactly(count);
	}

	@Then("the details are marked as deleted")
	public void markedDeleted() throws Exception {
		assertThat(json().path("deleted").asBoolean()).isTrue();
		assertThat(json().path("deletedAt").asString()).isNotBlank();
	}

	@Then("the other ends are {string} in this order")
	public void otherEnds(String names) throws Exception {
		assertThat(json().path("items").valueStream().map((item) -> item.path("otherEnd").path("name").asString()))
			.containsExactlyElementsOf(List.of(names.split(", ")));
	}

	@Then("the first other end is a connection")
	public void otherIsConnection() throws Exception {
		assertThat(json().path("items").get(0).path("otherEnd").path("connection").asBoolean()).isTrue();
	}

	@Then("the found names are {string}")
	public void found(String names) throws Exception {
		assertThat(json().path("items").valueStream().map((item) -> item.path("name").asString()))
			.containsExactlyElementsOf(List.of(names.split(", ")));
	}

	@Then("the edge of {string} has {int} n-connections")
	public void nConnections(String flow, int count) {
		assertThat(edgeOf(flow).path("nConnectionCount").asInt()).isEqualTo(count);
	}

	@Then("the edge of {string} carries {string} {int}")
	public void carries(String flow, String type, int count) {
		assertThat(edgeOf(flow).path("nConnections")
			.valueStream()
			.filter((entry) -> type.equals(entry.path("metatypeName").asString()))
			.map((entry) -> entry.path("count").asInt())).containsExactly(count);
	}

	@Then("the view has no edge for the n-connection")
	public void noEdge() {
		assertThat(this.view.path("edges")).hasSize(1);
	}

	@Then("the view entity {string} is soft-deleted")
	public void softDeleted(String name) throws Exception {
		assertThat(shared.oidc().single("SELECT (deleted_at IS NOT NULL)::text FROM entities WHERE id = " + this.entities.get(name)))
			.isEqualTo("true");
	}

	// helpers

	private void add(String type, String source, String target) throws Exception {
		ObjectNode body = layoutOf(this.view);
		body.putArray("newConnections")
			.add(JsonMapper.shared().createObjectNode()
				.put("key", UUID.randomUUID().toString())
				.put("metatypeId", metatype(type))
				.put("sourceEdgeConnectionId", this.entities.get(source))
				.put("targetEntityId", this.entities.get(target)));
		this.response = save(body);
		afterSave();
	}

	private void afterSave() throws Exception {
		if (this.response.statusCode() == 200) {
			this.view = JsonMapper.shared().readTree(this.response.body());
		}
	}

	private JsonNode edgeOf(String flow) {
		return this.view.path("edges")
			.valueStream()
			.filter((edge) -> edge.path("connection").path("id").asInt() == this.entities.get(flow))
			.findFirst()
			.orElseThrow();
	}

	private void list(String type, String name, String direction, String more) throws Exception {
		get("/api/v1/entities/" + this.entities.get(name) + "/connections?metatypeId=" + metatype(type) + "&direction="
				+ direction + more);
	}

	private void get(String path) throws Exception {
		this.response = shared.send("GET", path, null, shared.viewer());
	}

	private JsonNode json() throws Exception {
		return JsonMapper.shared().readTree(this.response.body());
	}

	private String[] ends(String connection) throws Exception {
		String row = shared.oidc().single("SELECT source_entity_id || ':' || target_entity_id FROM entity_connections WHERE entity_id = "
				+ this.entities.get(connection));
		return row.split(":");
	}

	private static void shape(ArrayNode shapes, String id, String entityId, int x) {
		shapes.add(JsonMapper.shared().createObjectNode()
			.put("id", id)
			.put("entityId", Integer.parseInt(entityId))
			.put("x", x)
			.put("y", 0)
			.put("width", 120)
			.put("height", 60));
	}

	private HttpResponse<String> save(ObjectNode body) throws Exception {
		String version = shared.oidc().single("SELECT version::text FROM diagrams WHERE id = '" + this.diagram + "'");
		return shared.send("PUT", VIEWS + "/" + this.diagram, body.toString(), shared.architect(),
				Map.of("If-Match", "\"" + version + "\""));
	}

	/** The layout of a view as a save request: its shapes and edges. */
	private static ObjectNode layoutOf(JsonNode view) {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		ArrayNode shapes = body.putArray("shapes");
		for (JsonNode shape : view.path("shapes")) {
			shapes.add(JsonMapper.shared().createObjectNode()
				.put("id", shape.path("id").asString())
				.put("entityId", shape.path("entity").path("id").asInt())
				.put("x", shape.path("x").decimalValue())
				.put("y", shape.path("y").decimalValue())
				.put("width", shape.path("width").decimalValue())
				.put("height", shape.path("height").decimalValue()));
		}
		ArrayNode edges = body.putArray("edges");
		for (JsonNode edge : view.path("edges")) {
			edges.add(JsonMapper.shared().createObjectNode()
				.put("id", edge.path("id").asString())
				.put("connectionId", edge.path("connection").path("id").asInt())
				.put("sourceShapeId", edge.path("sourceShapeId").asString())
				.put("targetShapeId", edge.path("targetShapeId").asString()).put("routing", "straight")
				.<ObjectNode>set("points", JsonMapper.shared().createArrayNode()));
		}
		return body;
	}

	private static String metatype(String name) throws Exception {
		return shared.oidc().single("SELECT id::text FROM metatypes WHERE name = '" + quoted(name) + "' AND source_package_id IN ('"
				+ String.join("', '", PACKAGES) + "')");
	}

	private static String quoted(String text) {
		return text.replace("'", "''");
	}

}
