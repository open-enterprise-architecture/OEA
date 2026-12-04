package io.oea.steps.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Scenario;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.metamodel.MetamodelInstance;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/metamodel/document-collections.feature (change us-070-document-collections). The
 * feature has its own instance without the starter package; every scenario starts with a reset of the
 * collections. Sabine is the metamodel administrator, Franz the viewer.
 */
public class DocumentCollectionSteps {

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final String COLLECTIONS = "/api/v1/metamodel/document-collections";

	private static final String LAST_SCENARIO = "Archive a collection";

	private static final List<String> ARC42 = List.of("Introduction and Goals", "Constraints", "Context and Scope",
			"Solution Strategy", "Building Block View", "Runtime View", "Deployment View", "Cross-cutting Concepts",
			"Architecture Decisions", "Quality Requirements", "Risks and Technical Debt", "Glossary");

	private static MetamodelInstance shared;

	private HttpResponse<String> response;

	private final Map<String, String> metatypes = new java.util.HashMap<>();

	@Given("a repository instance for document collections with the metamodel administrator Sabine and the viewer Franz")
	public void instance() throws Exception {
		synchronized (DocumentCollectionSteps.class) {
			if (shared == null) {
				shared = MetamodelInstance.start();
			}
		}
		shared.oidc().update("UPDATE metamodel_configurations SET edit_mode = 'gui-and-import' WHERE id = '" + INSTANCE + "'");
		shared.oidc().update("DELETE FROM i18n_entries WHERE entity_type IN ('document_collection', 'document_chapter')");
		shared.oidc().update("DELETE FROM document_collections");
		shared.oidc().update("DELETE FROM metatypes WHERE scope = 'organization'");
	}

	/** The instance is closed after the last scenario, so that the features that follow still get their connections. */
	@After
	public void closeAfterTheLastScenario(Scenario scenario) {
		if (LAST_SCENARIO.equals(scenario.getName())) {
			stop();
		}
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	@Given("the element metatype {string} exists")
	public void metatypeExists(String name) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name).put("configId", INSTANCE);
		HttpResponse<String> created = shared.post("/api/v1/metamodel/metatypes", body.toString(), shared.metamodelAdmin());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		this.metatypes.put(name, body(created).path("id").asString());
	}

	@Given("the collection {string} with the chapters {string}, {string} and {string}")
	public void collectionWith(String name, String first, String second, String third) throws Exception {
		HttpResponse<String> created = create(name, List.of(first, second, third), List.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
	}

	@Given("Sabine imported the standard Arc42 template in English")
	public void imported() throws Exception {
		importArc42();
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@Given("the instance metamodel is locked")
	public void locked() throws Exception {
		shared.oidc().update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE id = '" + INSTANCE + "'");
	}

	@When("Sabine creates the collection {string} with 12 chapters and assigns it to {string}")
	public void createWithTwelve(String name, String metatype) throws Exception {
		this.response = create(name, ARC42, List.of(this.metatypes.get(metatype)));
	}

	@Then("the collection {string} is stored with version {int} and {int} chapters, is offered for {string} and the audit records {string}")
	public void stored(String name, int version, int chapters, String metatype, String eventType) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
		JsonNode created = body(this.response);
		assertThat(created.path("version").asInt()).isEqualTo(version);
		assertThat(created.path("chapters")).hasSize(chapters);
		JsonNode offered = body(shared.get(COLLECTIONS + "?metatypeId=" + this.metatypes.get(metatype), shared.viewer()));
		assertThat(names(offered)).containsExactly(name);
		String id = created.path("id").asString();
		JsonNode changes = body(shared.get("/api/v1/metamodel/changes?kind=document-collection", shared.metamodelAdmin())).path("items");
		assertThat(changes.valueStream()
			.filter((change) -> id.equals(change.path("targetId").asString()))
			.map((change) -> change.path("eventType").asString())).containsExactly(eventType);
	}

	@When("Sabine imports the standard Arc42 template in English")
	public void importArc42() throws Exception {
		this.response = shared.post("/api/v1/metamodel/document-collection-templates/arc42/import",
				JsonMapper.shared().createObjectNode().put("locale", "en").toString(), shared.metamodelAdmin());
	}

	@Then("{string} exists with 12 chapters from {string} to {string}, is assigned to no type and Sabine can edit it")
	public void importedCollection(String name, String first, String last) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
		JsonNode created = body(this.response);
		assertThat(created.path("name").asString()).isEqualTo(name);
		assertThat(created.path("chapters")).hasSize(12);
		assertThat(created.path("chapters").get(0).path("title").asString()).isEqualTo(first);
		assertThat(created.path("chapters").get(11).path("title").asString()).isEqualTo(last);
		assertThat(created.path("metatypes")).isEmpty();
		ObjectNode write = write(name, created.path("chapters").valueStream().map((c) -> c.path("title").asString()).toList(),
				List.of());
		write.put("description", "Our own description");
		JsonNode chapters = write.path("chapters");
		for (int i = 0; i < chapters.size(); i++) {
			((ObjectNode) chapters.get(i)).put("chapterId", created.path("chapters").get(i).path("chapterId").asString());
		}
		HttpResponse<String> edited = shared.send("PUT", COLLECTIONS + "/" + created.path("id").asString(), write.toString(),
				shared.metamodelAdmin(), Map.of("If-Match", "\"" + created.path("version").asInt() + "\""));
		assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
		assertThat(body(edited).path("description").asString()).isEqualTo("Our own description");
	}

	@When("Franz reads the collection {string} in German")
	public void readInGerman(String name) throws Exception {
		JsonNode collection = find(body(shared.get(COLLECTIONS, shared.viewer())), name);
		this.response = shared.get(COLLECTIONS + "/" + collection.path("id").asString() + "?locale=de", shared.viewer());
	}

	@Then("he sees {string} as the first chapter")
	public void firstChapter(String title) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(body(this.response).path("chapters").get(0).path("title").asString()).isEqualTo(title);
	}

	@When("Sabine moves the chapter {string} before {string}")
	public void move(String moved, String before) throws Exception {
		JsonNode collection = body(shared.get(COLLECTIONS, shared.metamodelAdmin())).get(0);
		List<String> order = new ArrayList<>(titles(collection));
		order.remove(moved);
		order.add(order.indexOf(before), moved);
		List<JsonNode> chapters = collection.path("chapters").valueStream().toList();
		ObjectNode write = write(collection.path("name").asString(), List.of(), List.of());
		ArrayNode array = (ArrayNode) write.get("chapters");
		for (String title : order) {
			JsonNode chapter = chapters.stream().filter((c) -> title.equals(c.path("title").asString())).findFirst().orElseThrow();
			array.addObject()
				.put("chapterId", chapter.path("chapterId").asString())
				.put("title", title)
				.put("prompt", chapter.path("prompt").asString());
		}
		this.response = shared.send("PUT", COLLECTIONS + "/" + collection.path("id").asString(), write.toString(),
				shared.metamodelAdmin(), Map.of("If-Match", "\"" + collection.path("version").asInt() + "\""));
	}

	@Then("Franz sees the chapters {string}, {string} and {string} in this order")
	public void order(String first, String second, String third) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(titles(body(shared.get(COLLECTIONS, shared.viewer())).get(0))).containsExactly(first, second, third);
	}

	@When("Franz creates the collection {string}")
	public void franzCreates(String name) throws Exception {
		this.response = shared.send("POST", COLLECTIONS, write(name, List.of(), List.of()).toString(), shared.viewer(), Map.of());
	}

	@Then("the request is rejected with {int}, no collection exists and Franz can still list the collections")
	public void rejectedNone(int status) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		HttpResponse<String> list = shared.get(COLLECTIONS, shared.viewer());
		assertThat(list.statusCode()).isEqualTo(200);
		assertThat(body(list)).isEmpty();
	}

	@Then("the request is rejected with {int} {string} and the chapters stay in their order")
	public void lockedRejected(int status, String problem) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(body(this.response).path("type").asString()).isEqualTo("urn:oea:problem:" + problem);
		assertThat(titles(body(shared.get(COLLECTIONS, shared.viewer())).get(0)))
			.containsExactly("Introduction and Goals", "Constraints", "Context and Scope");
	}

	@When("Sabine archives the collection {string}")
	public void archive(String name) throws Exception {
		JsonNode collection = find(body(shared.get(COLLECTIONS, shared.metamodelAdmin())), name);
		this.response = shared.send("POST", COLLECTIONS + "/" + collection.path("id").asString() + "/archive", "",
				shared.metamodelAdmin(), Map.of("If-Match", "\"" + collection.path("version").asInt() + "\""));
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Then("the list without archived collections is empty, the list with them shows {string} and a change of it is rejected with {int}")
	public void archived(String name, int status) throws Exception {
		assertThat(body(shared.get(COLLECTIONS, shared.viewer()))).isEmpty();
		JsonNode all = body(shared.get(COLLECTIONS + "?includeArchived=true", shared.viewer()));
		assertThat(names(all)).containsExactly(name);
		JsonNode collection = all.get(0);
		HttpResponse<String> change = shared.send("PUT", COLLECTIONS + "/" + collection.path("id").asString(),
				write(name, List.of("Only chapter"), List.of()).toString(), shared.metamodelAdmin(),
				Map.of("If-Match", "\"" + collection.path("version").asInt() + "\""));
		assertThat(change.statusCode()).as(change.body()).isEqualTo(status);
	}

	private HttpResponse<String> create(String name, List<String> titles, List<String> metatypeIds) throws Exception {
		return shared.send("POST", COLLECTIONS, write(name, titles, metatypeIds).toString(), shared.metamodelAdmin(), Map.of());
	}

	private static ObjectNode write(String name, List<String> titles, List<String> metatypeIds) {
		ObjectNode write = JsonMapper.shared().createObjectNode().put("name", name).put("description", "");
		ArrayNode types = write.putArray("metatypeIds");
		metatypeIds.forEach(types::add);
		ArrayNode chapters = write.putArray("chapters");
		for (String title : titles) {
			chapters.addObject()
				.put("chapterId", title.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", ""))
				.put("title", title)
				.put("prompt", "");
		}
		return write;
	}

	private static List<String> titles(JsonNode collection) {
		return collection.path("chapters").valueStream().map((chapter) -> chapter.path("title").asString()).toList();
	}

	private static List<String> names(JsonNode collections) {
		return collections.valueStream().map((collection) -> collection.path("name").asString()).toList();
	}

	private static JsonNode find(JsonNode collections, String name) {
		return collections.valueStream()
			.filter((collection) -> name.equals(collection.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no collection " + name));
	}

	private static JsonNode body(HttpResponse<String> response) {
		return JsonMapper.shared().readTree(response.body());
	}

}
