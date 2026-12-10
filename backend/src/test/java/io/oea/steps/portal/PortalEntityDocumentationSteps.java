package io.oea.steps.portal;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.ParameterType;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.steps.catalog.CatalogSteps;
import io.oea.testsupport.repository.RepositoryInstance;
import io.oea.testsupport.repository.RepositoryInstance.Session;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.IntStream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/portal/portal-entity-documentation.feature (us-071-portal-entity-documentation), on the instance
 * of {@link CatalogSteps} and the sessions of {@link PortalSteps}. Entities, collections and diagrams are addressed by
 * their names, which are unique per scenario.
 */
public class PortalEntityDocumentationSteps {

	private static final String API = "/api/v1";

	private final Map<String, Integer> entities = new HashMap<>();

	private final Map<String, String> collections = new HashMap<>();

	private final Map<String, String> diagrams = new HashMap<>();

	private final Map<String, String> chapterIds = new HashMap<>();

	private HttpResponse<String> response;

	@ParameterType("portal reader|person without role")
	public Session docReader(String role) throws Exception {
		return "portal reader".equals(role) ? PortalSteps.portalReader() : PortalSteps.personWithoutRole();
	}

	@Given("the portal documentation entity {string} exists")
	public void exists(String name) throws Exception {
		create(name);
	}

	@Given("the portal documentation entity {string} with the document {string} and the chapter {string} reading {string}")
	public void documented(String entity, String collection, String chapter, String content) throws Exception {
		int id = create(entity);
		ObjectNode write = JsonMapper.shared().createObjectNode().put("name", collection).put("description", "");
		write.putArray("metatypeIds")
			.add(instance().oidc().single("SELECT id::text FROM metatypes WHERE name = 'Application Component'"));
		write.putArray("chapters")
			.addObject()
			.put("chapterId", "chapter-one")
			.put("title", chapter)
			.put("prompt", "Prompt of " + chapter);
		HttpResponse<String> created = instance().send("POST", API + "/metamodel/document-collections",
				write.toString(), instance().metamodelAdmin());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		String collectionId = JsonMapper.shared().readTree(created.body()).path("id").asString();
		this.collections.put(collection, collectionId);
		HttpResponse<String> started = instance().send("POST", API + "/entities/" + id + "/documentation",
				JsonMapper.shared().createObjectNode().put("collectionId", collectionId).toString(),
				instance().architect());
		assertThat(started.statusCode()).as(started.body()).isEqualTo(201);
		JsonNode document = JsonMapper.shared().readTree(started.body());
		JsonNode node = document.path("chapters").get(0);
		this.chapterIds.put(collection + "/" + chapter, node.path("id").asString());
		HttpResponse<String> saved = instance().send("PUT",
				API + "/entities/" + id + "/documentation/" + collectionId + "/chapters/" + node.path("id").asString(),
				JsonMapper.shared()
					.createObjectNode()
					.put("title", chapter)
					.putNull("alias")
					.put("content", content)
					.toString(),
				instance().architect(), java.util.Map.of("If-Match", "\"" + node.path("version").asInt() + "\""));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
	}

	@Given("the portal diagram {string} exists")
	public void diagram(String name) throws Exception {
		String viewpoint = instance().oidc()
			.single("""
					INSERT INTO viewpoints (id, name, notation, created_by)
					VALUES (gen_random_uuid(), 'Docs viewpoint %1$s', 'generic', (SELECT min(id) FROM persons))
					RETURNING id::text""".formatted(name.replace("'", "''")));
		HttpResponse<String> created = instance().send("POST", API + "/diagrams",
				JsonMapper.shared().createObjectNode().put("name", name).put("viewpointId", viewpoint).toString(),
				instance().architect());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		this.diagrams.put(name, JsonMapper.shared().readTree(created.body()).path("id").asString());
	}

	@When("the {docReader} lists the documents of {string}")
	public void list(Session session, String entity) throws Exception {
		this.response = instance().oidc().get(documentation(entity), session.token());
	}

	@When("the {docReader} reads the document {string} of {string}")
	public void document(Session session, String collection, String entity) throws Exception {
		this.response = instance().oidc()
			.get(documentation(entity) + "/" + this.collections.get(collection), session.token());
	}

	@When("the portal reader reads the chapter {string} of {string} of {string}")
	public void chapter(String title, String collection, String entity) throws Exception {
		String chapterId = this.chapterIds.get(collection + "/" + title);
		this.response = instance().oidc()
			.get(documentation(entity) + "/" + this.collections.get(collection) + "/chapters/" + chapterId,
					PortalSteps.portalReader().token());
	}

	@When("the portal reader resolves {int} entity IDs")
	public void resolve(int count) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		ArrayNode ids = body.putArray("ids");
		IntStream.rangeClosed(1, count).forEach(ids::add);
		this.response = instance().send("POST", API + "/portal/entity-names", body.toString(), PortalSteps.portalReader());
	}

	@When("the portal reader resolves the name of {string}")
	public void resolveName(String name) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		body.putArray("ids").add(this.entities.get(name));
		this.response = instance().send("POST", API + "/portal/entity-names", body.toString(), PortalSteps.portalReader());
	}

	@When("the {docReader} reads the portal diagram {string}")
	public void readDiagram(Session session, String name) throws Exception {
		this.response = instance().oidc().get(API + "/portal/diagrams/" + this.diagrams.get(name), session.token());
	}

	@When("the portal reader reads the portal diagram with the ID {string}")
	public void readDiagramId(String id) throws Exception {
		this.response = instance().oidc().get(API + "/portal/diagrams/" + id, PortalSteps.portalReader().token());
	}

	@Then("the portal documentation request is answered with {int}")
	public void answered(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the portal document list names {string} and offers no collection")
	public void listNames(String collection) {
		JsonNode body = body();
		assertThat(body.path("documents")).hasSize(1);
		assertThat(body.path("documents").get(0).path("collectionName").asString()).isEqualTo(collection);
		assertThat(body.path("offered")).isEmpty();
	}

	@Then("the portal chapter has the content {string} and no version header")
	public void chapterContent(String content) {
		assertThat(body().path("content").asString()).isEqualTo(content);
		assertThat(this.response.headers().firstValue("ETag")).isEmpty();
	}

	@Then("the portal names answer holds {string}")
	public void names(String name) {
		JsonNode entities = body().path("entities");
		assertThat(entities).hasSize(1);
		assertThat(entities.get(0).path("name").asString()).isEqualTo(name);
	}

	@Then("the portal diagram answer has the name {string} and no version header")
	public void diagramName(String name) {
		assertThat(body().path("diagram").path("name").asString()).isEqualTo(name);
		assertThat(this.response.headers().firstValue("ETag")).isEmpty();
	}

	private JsonNode body() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(this.response.body());
	}

	private String documentation(String entity) {
		return API + "/portal/entities/" + this.entities.get(entity) + "/documentation";
	}

	private int create(String name) throws Exception {
		int id = Integer.parseInt(instance().oidc().single("""
				INSERT INTO entities (metatype_id, name, created_by)
				VALUES ((SELECT id FROM metatypes WHERE name = 'Application Component'), '%s', (SELECT min(id) FROM persons))
				RETURNING id::text""".formatted(name.replace("'", "''"))));
		this.entities.put(name, id);
		return id;
	}

	private static RepositoryInstance instance() {
		return CatalogSteps.shared();
	}

}
