package io.oea.steps.solution;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/solution/solution-documentation.feature (change us-071-solution-documentation). The feature has
 * an instance of its own; every scenario starts with a reset of the documentation, the entities and the solutions.
 * Sabine, the metamodel administrator, owns the collection; the architect holds {@code entity:write} and
 * {@code solution:write}.
 */
public class SolutionDocumentationSteps {

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static RepositoryInstance shared;

	private static String collection;

	private final Map<String, Integer> entities = new HashMap<>();

	private String solution;

	private JsonNode document;

	private HttpResponse<String> goLive;

	@Given("an instance of its own for the solution documentation with the Arc42 collection assigned to {string}")
	public void instance(String type) throws Exception {
		synchronized (SolutionDocumentationSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start();
			}
		}
		shared.oidc().update("DELETE FROM solution_documents");
		shared.oidc().update("DELETE FROM entity_documents");
		shared.oidc().update("DELETE FROM i18n_entries WHERE entity_type IN ('document_collection', 'document_chapter')");
		shared.oidc().update("DELETE FROM document_collections");
		HttpResponse<String> imported = shared.post("/api/v1/metamodel/document-collection-templates/arc42/import",
				JsonMapper.shared().createObjectNode().put("locale", "en").toString(), shared.metamodelAdmin(), Map.of());
		assertThat(imported.statusCode()).as(imported.body()).isEqualTo(201);
		collection = body(imported).path("id").asString();
		shared.oidc().update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) SELECT '" + collection
				+ "', id FROM metatypes WHERE name = '" + type + "' AND config_id = '" + INSTANCE + "'");
		this.document = null;
		this.goLive = null;
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	@Given("the revised entity {string} of the type {string}")
	public void entity(String name, String type) throws Exception {
		int id = Integer.parseInt(shared.oidc().single("INSERT INTO entities (metatype_id, name, created_by) SELECT id, '"
				+ name.replace("'", "''") + "', (SELECT min(id) FROM persons) FROM metatypes WHERE name = '" + type
				+ "' AND config_id = '" + INSTANCE + "' RETURNING id::text"));
		this.entities.put(name, id);
	}

	@Given("the repository chapter {string} of {string} holds {string}")
	public void repositoryHolds(String title, String name, String text) throws Exception {
		HttpResponse<String> started = shared.post("/api/v1/entities/" + this.entities.get(name) + "/documentation",
				JsonMapper.shared().createObjectNode().put("collectionId", collection).toString(), shared.architect(), Map.of());
		assertThat(started.statusCode()).as(started.body()).isEqualTo(201);
		saveRepositoryChapter(title, name, text);
	}

	@Given("the architect created the solution {string} for the documentation")
	public void solution(String name) throws Exception {
		shared.oidc().update("DELETE FROM solutions WHERE name = '" + name + "'");
		HttpResponse<String> created = shared.post("/api/v1/solutions",
				JsonMapper.shared().createObjectNode().put("name", name).toString(), shared.architect(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		this.solution = body(created).path("id").asString();
	}

	@Given("the solution documentation of {string} is started")
	public void started(String name) throws Exception {
		start(name);
	}

	@When("the architect starts the solution documentation of {string}")
	public void start(String name) throws Exception {
		ObjectNode request = JsonMapper.shared().createObjectNode()
			.put("entityId", this.entities.get(name))
			.put("collectionId", collection);
		HttpResponse<String> response = shared.post("/api/v1/solutions/" + this.solution + "/documents", request.toString(),
				shared.architect(), Map.of());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		this.document = body(response);
	}

	@Then("the solution document has {int} chapters and its chapter {string} holds {string}")
	public void copied(int chapters, String title, String text) throws Exception {
		assertThat(this.document.path("chapters")).hasSize(chapters);
		assertThat(solutionChapter(title).path("content").asString()).isEqualTo(text);
	}

	@Then("the repository chapter {string} of {string} still holds {string}")
	public void stillHolds(String title, String name, String text) throws Exception {
		assertThat(repositoryChapter(title, name).path("content").asString()).isEqualTo(text);
	}

	@Then("the repository chapter {string} of {string} now holds {string}")
	public void nowHolds(String title, String name, String text) throws Exception {
		stillHolds(title, name, text);
	}

	@When("the architect writes {string} into the solution chapter {string}")
	public void write(String text, String title) throws Exception {
		JsonNode current = solutionChapter(title);
		HttpResponse<String> response = shared.send("PUT", documentPath() + "/chapters/" + current.path("id").asString(),
				JsonMapper.shared().createObjectNode().put("title", title).putNull("alias").put("content", text).toString(),
				shared.architect(), Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
	}

	@Then("the solution chapter {string} holds {string}")
	public void holds(String title, String text) throws Exception {
		assertThat(solutionChapter(title).path("content").asString()).isEqualTo(text);
	}

	@When("the architect writes {string} into the repository chapter {string} of {string}")
	public void writeRepository(String text, String title, String name) throws Exception {
		saveRepositoryChapter(title, name, text);
	}

	@When("the architect takes the documented solution live")
	public void takeLive() throws Exception {
		this.goLive = shared.send("POST", "/api/v1/solutions/" + this.solution + "/go-live", null, shared.architect());
	}

	@Then("the go-live answer is {int}")
	public void answer(int status) {
		assertThat(this.goLive.statusCode()).as(this.goLive.body()).isEqualTo(status);
	}

	@Then("the go-live answer is {int} with a documentation conflict {string} for {string}")
	public void conflict(int status, String kind, String title) {
		assertThat(this.goLive.statusCode()).as(this.goLive.body()).isEqualTo(status);
		JsonNode conflict = body(this.goLive).path("documentationConflicts").get(0);
		assertThat(conflict.path("kind").asString()).isEqualTo(kind);
		assertThat(conflict.path("chapterTitle").asString()).isEqualTo(title);
	}

	@When("the architect resolves the conflict of {string} with the merged text {string}")
	public void resolve(String title, String merged) throws Exception {
		JsonNode chapter = solutionChapter(title);
		HttpResponse<String> conflicts = shared.send("GET", "/api/v1/solutions/" + this.solution + "/documentation-conflicts",
				null, shared.architect());
		JsonNode conflict = body(conflicts).get(0);
		ObjectNode request = JsonMapper.shared().createObjectNode()
			.put("resolution", "merged")
			.put("repositoryVersion", conflict.path("repository").path("version").asInt())
			.put("title", title)
			.putNull("alias")
			.put("content", merged);
		HttpResponse<String> response = shared.send("POST", documentPath() + "/conflicts/" + conflict.path("chapterId").asString(),
				request.toString(), shared.architect(), Map.of("If-Match", "\"" + chapter.path("version").asInt() + "\""));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
	}

	@Then("the repository documentation of {string} is being revised in the solution {string}")
	public void revised(String name, String solutionName) throws Exception {
		JsonNode revised = repository(name).path("revisedIn");
		assertThat(revised).hasSize(1);
		assertThat(revised.get(0).path("name").asString()).isEqualTo(solutionName);
	}

	@Then("the repository documentation of {string} is being revised in no solution")
	public void notRevised(String name) throws Exception {
		assertThat(repository(name).path("revisedIn")).isEmpty();
	}

	private void saveRepositoryChapter(String title, String name, String text) throws Exception {
		JsonNode chapter = repositoryChapter(title, name);
		HttpResponse<String> response = shared.send("PUT",
				"/api/v1/entities/" + this.entities.get(name) + "/documentation/" + collection + "/chapters/"
						+ chapter.path("id").asString(),
				JsonMapper.shared().createObjectNode().put("title", title).putNull("alias").put("content", text).toString(),
				shared.architect(), Map.of("If-Match", "\"" + chapter.path("version").asInt() + "\""));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
	}

	private JsonNode repository(String name) throws Exception {
		HttpResponse<String> response = shared.send("GET",
				"/api/v1/entities/" + this.entities.get(name) + "/documentation/" + collection, null, shared.viewer());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return body(response);
	}

	private JsonNode repositoryChapter(String title, String name) throws Exception {
		String id = node(repository(name), title).path("id").asString();
		return body(shared.send("GET", "/api/v1/entities/" + this.entities.get(name) + "/documentation/" + collection
				+ "/chapters/" + id, null, shared.viewer()));
	}

	private String documentPath() {
		return "/api/v1/solutions/" + this.solution + "/documents/" + this.document.path("id").asString();
	}

	private JsonNode solutionChapter(String title) throws Exception {
		JsonNode current = body(shared.send("GET", documentPath(), null, shared.viewer()));
		this.document = current;
		String id = node(current, title).path("id").asString();
		return body(shared.send("GET", documentPath() + "/chapters/" + id, null, shared.viewer()));
	}

	private static JsonNode node(JsonNode document, String title) {
		for (JsonNode chapter : document.path("chapters")) {
			if (title.equals(chapter.path("title").asString())) {
				return chapter;
			}
		}
		throw new AssertionError("no chapter " + title);
	}

	private static JsonNode body(HttpResponse<String> response) {
		return JsonMapper.shared().readTree(response.body());
	}

}
