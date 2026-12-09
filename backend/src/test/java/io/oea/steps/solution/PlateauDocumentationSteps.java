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
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/solution/plateau-documentation.feature (change us-071-plateau-documentation). The feature has an
 * instance of its own; every scenario starts with a reset of the documentation, the solutions and the plateaus and a
 * baseline of its own. The architect holds {@code solution:write} and {@code plateau:go-live}.
 */
public class PlateauDocumentationSteps {

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static RepositoryInstance shared;

	private static String collection;

	private final String suffix = " " + UUID.randomUUID().toString().substring(0, 8);

	private final Map<String, Integer> entities = new HashMap<>();

	private final Map<String, String> plateaus = new HashMap<>();

	private final Map<String, String> solutions = new HashMap<>();

	private final Map<String, String> deltas = new HashMap<>();

	private HttpResponse<String> response;

	@Given("an instance of its own for the plateau documentation with the Arc42 collection assigned to {string}")
	public void instance(String type) throws Exception {
		synchronized (PlateauDocumentationSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start();
			}
		}
		shared.oidc().update("DELETE FROM solution_documents");
		shared.oidc().update("DELETE FROM entity_documents");
		shared.oidc().update("DELETE FROM entity_deltas");
		shared.oidc().update("DELETE FROM solutions");
		shared.oidc().update("DELETE FROM plateaus");
		shared.oidc().update("DELETE FROM i18n_entries WHERE entity_type IN ('document_collection', 'document_chapter')");
		shared.oidc().update("DELETE FROM document_collections");
		HttpResponse<String> imported = shared.post("/api/v1/metamodel/document-collection-templates/arc42/import",
				JsonMapper.shared().createObjectNode().put("locale", "en").toString(), shared.metamodelAdmin(), Map.of());
		assertThat(imported.statusCode()).as(imported.body()).isEqualTo(201);
		collection = body(imported).path("id").asString();
		shared.oidc().update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) SELECT '" + collection
				+ "', id FROM metatypes WHERE name = '" + type + "' AND config_id = '" + INSTANCE + "'");
		this.plateaus.put("baseline", shared.oidc().single("""
				INSERT INTO plateaus (id, name, status, created_by) SELECT gen_random_uuid(), 'Baseline', 'baseline', min(id)
				FROM persons RETURNING id::text"""));
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	@Given("the repository entity {string} of the type {string} holds {string} in its chapter {string}")
	public void entity(String name, String type, String text, String title) throws Exception {
		int id = Integer.parseInt(shared.oidc().single("INSERT INTO entities (metatype_id, name, created_by) SELECT id, '"
				+ name + this.suffix + "', (SELECT min(id) FROM persons) FROM metatypes WHERE name = '" + type
				+ "' AND config_id = '" + INSTANCE + "' RETURNING id::text"));
		this.entities.put(name, id);
		HttpResponse<String> started = shared.post("/api/v1/entities/" + id + "/documentation",
				JsonMapper.shared().createObjectNode().put("collectionId", collection).toString(), shared.architect(), Map.of());
		assertThat(started.statusCode()).as(started.body()).isEqualTo(201);
		JsonNode chapter = repositoryChapter(name, title);
		HttpResponse<String> saved = shared.send("PUT",
				"/api/v1/entities/" + id + "/documentation/" + collection + "/chapters/" + chapter.path("id").asString(),
				JsonMapper.shared().createObjectNode().put("title", title).putNull("alias").put("content", text).toString(),
				shared.architect(), Map.of("If-Match", "\"" + chapter.path("version").asInt() + "\""));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
	}

	@Given("the plateau {string} succeeds {string} with the basis {string}")
	public void plateau(String name, String predecessor, String basis) throws Exception {
		this.plateaus.put(name, shared.oidc().single("""
				INSERT INTO plateaus (id, name, status, succeeds, basis, created_by)
				SELECT gen_random_uuid(), '%s', 'target', '%s', '%s', min(id) FROM persons RETURNING id::text"""
			.formatted(name, this.plateaus.get(predecessor), basis)));
	}

	@Given("the solution {string} targets the plateau {string}")
	public void solution(String name, String plateau) throws Exception {
		this.solutions.put(name, shared.oidc().single("""
				INSERT INTO solutions (id, name, owner_id, created_by, from_plateau_id, to_plateau_id)
				SELECT gen_random_uuid(), '%s', min(p.id), min(p.id), pl.succeeds, pl.id
				FROM persons p, plateaus pl WHERE pl.id = '%s' GROUP BY pl.id, pl.succeeds RETURNING id::text"""
			.formatted(name, this.plateaus.get(plateau))));
	}

	@Given("the solution {string} documents {string} with {string} in its chapter {string}")
	public void documents(String solution, String entity, String text, String title) throws Exception {
		start(solution, entity, null);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
		write(solution, entity, title, text);
	}

	@Given("the solution {string} proposes the new entity {string} documented with {string} in its chapter {string}")
	public void proposes(String solution, String name, String text, String title) throws Exception {
		HttpResponse<String> created = shared.send("POST", "/api/v1/solutions/" + this.solutions.get(solution) + "/deltas",
				JsonMapper.shared().createObjectNode()
					.put("deltaType", "new")
					.put("metatypeId", shared.oidc().single("SELECT id::text FROM metatypes WHERE name = 'Application Component' "
							+ "AND config_id = '" + INSTANCE + "'"))
					.put("name", name + this.suffix)
					.set("properties", JsonMapper.shared().createArrayNode())
					.toString(),
				shared.architect());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		this.deltas.put(name, body(created).path("id").asString());
		HttpResponse<String> started = shared.post("/api/v1/solutions/" + this.solutions.get(solution) + "/documents",
				JsonMapper.shared().createObjectNode().put("deltaId", this.deltas.get(name)).put("collectionId", collection)
					.toString(),
				shared.architect(), Map.of());
		assertThat(started.statusCode()).as(started.body()).isEqualTo(201);
		this.response = started;
		writeChapter(solution, document(solution, "delta", this.deltas.get(name)), title, text);
	}

	// chapter references (change us-131-chapter-cross-references; features/solution/chapter-references.feature)

	@Given("the repository chapter {string} of {string} refers to its chapter {string}")
	public void repositoryRefers(String title, String entity, String target) throws Exception {
		JsonNode chapter = repositoryChapter(entity, title);
		String text = "See {{" + target + "#chapter:" + repositoryChapter(entity, target).path("id").asString() + "}}";
		HttpResponse<String> saved = shared.send("PUT",
				"/api/v1/entities/" + this.entities.get(entity) + "/documentation/" + collection + "/chapters/"
						+ chapter.path("id").asString(),
				JsonMapper.shared().createObjectNode().put("title", title).putNull("alias").put("content", text).toString(),
				shared.architect(), Map.of("If-Match", "\"" + chapter.path("version").asInt() + "\""));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
	}

	@Given("the solution {string} adds the chapter {string} to its document of {string}")
	public void addsChapter(String solution, String title, String entity) throws Exception {
		String document = document(solution, "entity", Integer.toString(this.entities.get(entity)));
		String path = "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/" + document;
		JsonNode current = body(shared.send("GET", path, null, shared.viewer()));
		HttpResponse<String> created = shared.send("POST", path + "/chapters",
				JsonMapper.shared().createObjectNode().put("title", title).toString(), shared.architect(),
				Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
	}

	@Given("the solution {string} refers from its chapter {string} of {string} to its chapter {string}")
	public void solutionRefers(String solution, String title, String entity, String target) throws Exception {
		String document = document(solution, "entity", Integer.toString(this.entities.get(entity)));
		JsonNode current = body(shared.send("GET", "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/" + document,
				null, shared.viewer()));
		String reference = node(current, target).path("referenceId").asString();
		writeChapter(solution, document, title, "See {{" + target + "#chapter:" + reference + "}}");
	}

	@Then("the chapter {string} of {string} in {string} refers to the reference ID of its chapter {string}")
	public void refersToReferenceId(String title, String entity, String solution, String target) throws Exception {
		String document = document(solution, "entity", Integer.toString(this.entities.get(entity)));
		JsonNode current = body(shared.send("GET", "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/" + document,
				null, shared.viewer()));
		JsonNode node = node(current, target);
		assertThat(solutionChapter(this.solutions.get(solution), document, title).path("content").asString())
			.isEqualTo("See {{" + target + "#chapter:" + node.path("referenceId").asString() + "}}");
	}

	@Then("the repository chapter {string} of {string} refers to the repository chapter {string}")
	public void refersToRepositoryChapter(String title, String entity, String target) throws Exception {
		assertThat(repositoryChapter(entity, title).path("content").asString())
			.isEqualTo("See {{" + target + "#chapter:" + repositoryChapter(entity, target).path("id").asString() + "}}");
	}

	// entity mentions (change us-073-entity-mentions; features/solution/entity-mentions.feature)

	@Given("the solution {string} mentions its proposed entity {string} in its chapter {string} of {string}")
	public void mentionsProposed(String solution, String name, String title, String entity) throws Exception {
		write(solution, entity, title, "See [[" + name + this.suffix + "#delta:" + this.deltas.get(name) + "]]");
	}

	@Then("the document of {string} in {string} mentions the proposed entity {string} by its delta in its chapter {string}")
	public void documentMentionsDelta(String entity, String solution, String name, String title) throws Exception {
		documentHolds(entity, solution, "See [[" + name + this.suffix + "#delta:" + this.deltas.get(name) + "]]", title);
	}

	@Then("the repository text of the chapter {string} of {string} mentions the created entity {string} by its ID")
	public void repositoryMentionsEntity(String title, String entity, String name) throws Exception {
		String id = shared.oidc().single("SELECT id::text FROM entities WHERE name = '" + name + this.suffix + "'");
		repositoryHolds(title, entity, "See [[" + name + this.suffix + "#entity:" + id + "]]");
	}

	@When("the architect starts the documentation of {string} in {string} without choosing a source")
	public void start(String entity, String solution) throws Exception {
		start(solution, entity, null);
	}

	@When("the architect starts the documentation of {string} in {string} copying the document of {string}")
	public void startFrom(String entity, String solution, String source) throws Exception {
		start(solution, entity, document(source, "entity", Integer.toString(this.entities.get(entity))));
	}

	@When("the architect starts the documentation of the proposed entity {string} in {string}")
	public void startProposed(String name, String solution) throws Exception {
		this.response = shared.post("/api/v1/solutions/" + this.solutions.get(solution) + "/documents",
				JsonMapper.shared().createObjectNode().put("deltaId", this.deltas.get(name)).put("collectionId", collection)
					.toString(),
				shared.architect(), Map.of());
	}

	@When("the solution {string} writes {string} into its chapter {string} of {string}")
	public void writeInto(String solution, String text, String title, String entity) throws Exception {
		write(solution, entity, title, text);
	}

	@When("the architect archives the solution {string}")
	public void archive(String solution) throws Exception {
		shared.oidc().update("UPDATE solutions SET status = 'archived' WHERE id = '" + this.solutions.get(solution) + "'");
	}

	@When("the architect removes the proposed entity {string} from {string}")
	public void removeProposed(String name, String solution) throws Exception {
		this.response = shared.send("DELETE", "/api/v1/solutions/" + this.solutions.get(solution) + "/deltas/" + this.deltas.get(name),
				null, shared.architect());
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(204);
	}

	@When("the architect takes the plateau {string} live")
	public void goLive(String plateau) throws Exception {
		this.response = shared.send("POST", "/api/v1/plateaus/" + this.plateaus.get(plateau) + "/go-live",
				JsonMapper.shared().createObjectNode().put("name", plateau).toString(), shared.architect());
	}

	@When("the architect resolves the conflict of {string} in {string} with the merged text {string}")
	public void resolve(String title, String solution, String merged) throws Exception {
		JsonNode conflict = null;
		JsonNode conflicts = body(shared.send("GET", "/api/v1/solutions/" + this.solutions.get(solution) + "/documentation-conflicts",
				null, shared.architect()));
		for (JsonNode candidate : conflicts) {
			if (title.equals(candidate.path("chapterTitle").asString())) {
				conflict = candidate;
			}
		}
		assertThat(conflict).as("conflict of " + title).isNotNull();
		String document = conflict.path("documentId").asString();
		JsonNode chapter = solutionChapter(this.solutions.get(solution), document, title);
		ObjectNode request = JsonMapper.shared().createObjectNode()
			.put("resolution", "merged")
			.put("stateToken", conflict.path("stateToken").asString())
			.put("title", title)
			.putNull("alias")
			.put("content", merged);
		HttpResponse<String> resolved = shared.send("POST", "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/"
				+ document + "/conflicts/" + conflict.path("chapterId").asString(), request.toString(), shared.architect(),
				Map.of("If-Match", "\"" + chapter.path("version").asInt() + "\""));
		assertThat(resolved.statusCode()).as(resolved.body()).isEqualTo(200);
	}

	@When("the architect assigns the orphaned document of {string} in {string} to the entity {string}")
	public void reassign(String name, String solution, String entity) throws Exception {
		String id = orphanId(solution);
		JsonNode current = body(shared.send("GET", "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/" + id, null,
				shared.viewer()));
		this.response = shared.send("POST", "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/" + id + "/subject",
				JsonMapper.shared().createObjectNode().put("entityId", this.entities.get(entity)).toString(), shared.architect(),
				Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
	}

	@Then("the start answers {int}")
	public void startAnswer(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the start answers 422 naming {string}")
	public void startInvalid(String field) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(body(this.response).path("invalidFields").toString()).isEqualTo("[\"" + field + "\"]");
	}

	@Then("the document of {string} in {string} holds {string} in its chapter {string}")
	public void documentHolds(String entity, String solution, String text, String title) throws Exception {
		String id = document(solution, "entity", Integer.toString(this.entities.get(entity)));
		assertThat(solutionChapter(this.solutions.get(solution), id, title).path("content").asString()).isEqualTo(text);
	}

	@Then("the repository text of the chapter {string} of {string} is {string}")
	public void repositoryHolds(String title, String entity, String text) throws Exception {
		assertThat(repositoryChapter(entity, title).path("content").asString()).isEqualTo(text);
	}

	@Then("the repository text of the chapter {string} of the proposed entity {string} is {string}")
	public void createdHolds(String title, String name, String text) throws Exception {
		int id = Integer.parseInt(shared.oidc().single("SELECT id::text FROM entities WHERE name = '" + name + this.suffix + "'"));
		this.entities.put(name, id);
		repositoryHolds(title, name, text);
	}

	@Then("the plateau go-live answers {int}")
	public void goLiveAnswer(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the plateau go-live is stopped with a documentation conflict for {string} in {string} originating from {string}")
	public void stopped(String title, String solution, String origin) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(409);
		JsonNode conflicts = body(this.response).path("documentationConflicts");
		assertThat(conflicts).hasSize(1);
		assertThat(conflicts.get(0).path("chapterTitle").asString()).isEqualTo(title);
		assertThat(conflicts.get(0).path("solutionId").asString()).isEqualTo(this.solutions.get(solution));
		assertThat(conflicts.get(0).path("origin").path("name").asString()).isEqualTo(origin);
	}

	@Then("the document of {string} in {string} shows the notice that {string} changed {string}")
	public void notice(String entity, String solution, String source, String title) throws Exception {
		String id = document(solution, "entity", Integer.toString(this.entities.get(entity)));
		JsonNode notice = body(shared.send("GET", "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/" + id, null,
				shared.viewer())).path("sourceChanges");
		assertThat(notice.path("solution").path("name").asString()).isEqualTo(source);
		assertThat(notice.path("chapters").toString()).contains(title);
	}

	@Then("the document of {string} in {string} is marked as no longer in the baseline")
	public void orphaned(String name, String solution) throws Exception {
		JsonNode document = body(shared.send("GET", "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/"
				+ orphanId(solution), null, shared.viewer()));
		assertThat(document.path("orphaned").asBoolean()).isTrue();
		assertThat(document.path("readOnlyReason").asString()).isEqualTo("not-in-baseline");
		assertThat(document.path("subject").path("name").asString()).isEqualTo(name + this.suffix);
	}

	@Then("the assignment answers {int} and the document of {string} in {string} is no longer orphaned")
	public void assigned(int status, String entity, String solution) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(body(this.response).path("orphaned").asBoolean()).isFalse();
		assertThat(body(this.response).path("subject").path("entityId").asInt()).isEqualTo(this.entities.get(entity));
	}

	private void start(String solution, String entity, String source) throws Exception {
		ObjectNode request = JsonMapper.shared().createObjectNode()
			.put("entityId", this.entities.get(entity))
			.put("collectionId", collection);
		if (source != null) {
			request.put("sourceDocumentId", source);
		}
		this.response = shared.post("/api/v1/solutions/" + this.solutions.get(solution) + "/documents", request.toString(),
				shared.architect(), Map.of());
	}

	private void write(String solution, String entity, String title, String text) throws Exception {
		writeChapter(solution, document(solution, "entity", Integer.toString(this.entities.get(entity))), title, text);
	}

	private void writeChapter(String solution, String document, String title, String text) throws Exception {
		JsonNode chapter = solutionChapter(this.solutions.get(solution), document, title);
		HttpResponse<String> saved = shared.send("PUT", "/api/v1/solutions/" + this.solutions.get(solution) + "/documents/" + document
				+ "/chapters/" + chapter.path("id").asString(),
				JsonMapper.shared().createObjectNode().put("title", title).putNull("alias").put("content", text).toString(),
				shared.architect(), Map.of("If-Match", "\"" + chapter.path("version").asInt() + "\""));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
	}

	/** The ID of the solution document of the subject; {@code kind} is {@code entity} or {@code delta}. */
	private String document(String solution, String kind, String subject) throws Exception {
		return shared.oidc().single("SELECT id::text FROM solution_documents WHERE solution_id = '" + this.solutions.get(solution)
				+ "' AND " + (("entity".equals(kind)) ? "entity_id = " + subject : "delta_id = '" + subject + "'"));
	}

	private String orphanId(String solution) throws Exception {
		return shared.oidc().single("SELECT id::text FROM solution_documents WHERE solution_id = '" + this.solutions.get(solution)
				+ "' AND entity_id IS NULL AND delta_id IS NULL");
	}

	private JsonNode solutionChapter(String solutionId, String document, String title) throws Exception {
		JsonNode current = body(shared.send("GET", "/api/v1/solutions/" + solutionId + "/documents/" + document, null,
				shared.viewer()));
		String id = node(current, title).path("id").asString();
		return body(shared.send("GET", "/api/v1/solutions/" + solutionId + "/documents/" + document + "/chapters/" + id, null,
				shared.viewer()));
	}

	private JsonNode repositoryChapter(String entity, String title) throws Exception {
		JsonNode document = body(shared.send("GET", "/api/v1/entities/" + this.entities.get(entity) + "/documentation/" + collection,
				null, shared.viewer()));
		String id = node(document, title).path("id").asString();
		return body(shared.send("GET", "/api/v1/entities/" + this.entities.get(entity) + "/documentation/" + collection
				+ "/chapters/" + id, null, shared.viewer()));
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
