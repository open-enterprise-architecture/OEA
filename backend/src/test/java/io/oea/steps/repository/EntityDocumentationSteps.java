package io.oea.steps.repository;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/repository/entity-documentation.feature (change us-071-entity-documentation). The feature has
 * an instance of its own; every scenario starts with a reset of the documentation and the entities. Sabine, the
 * metamodel administrator, owns the collection; the architect holds {@code entity:write}, the viewer
 * {@code entity:read}.
 */
public class EntityDocumentationSteps {

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final String COLLECTIONS = "/api/v1/metamodel/document-collections";

	private static RepositoryInstance shared;

	private static String collection;

	private final Map<String, Integer> entities = new HashMap<>();

	private HttpResponse<String> response;

	private JsonNode document;

	private int entity;

	@Given("an instance of its own for the entity documentation with the Arc42 collection assigned to {string}")
	public void instance(String type) throws Exception {
		synchronized (EntityDocumentationSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start();
			}
		}
		shared.oidc().update("DELETE FROM entity_documents");
		shared.oidc().update("DELETE FROM i18n_entries WHERE entity_type IN ('document_collection', 'document_chapter')");
		shared.oidc().update("DELETE FROM document_collections");
		HttpResponse<String> imported = shared.post("/api/v1/metamodel/document-collection-templates/arc42/import",
				JsonMapper.shared().createObjectNode().put("locale", "en").toString(), shared.metamodelAdmin(), Map.of());
		assertThat(imported.statusCode()).as(imported.body()).isEqualTo(201);
		collection = body(imported).path("id").asString();
		shared.oidc().update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) SELECT '" + collection
				+ "', id FROM metatypes WHERE name = '" + type + "' AND config_id = '" + INSTANCE + "'");
		this.response = null;
		this.document = null;
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	@Given("the documented entity {string} of the type {string}")
	public void entity(String name, String type) throws Exception {
		this.entity = Integer.parseInt(shared.oidc().single("INSERT INTO entities (metatype_id, name, created_by) SELECT id, '"
				+ name.replace("'", "''") + "', (SELECT min(id) FROM persons) FROM metatypes WHERE name = '" + type
				+ "' AND config_id = '" + INSTANCE + "' RETURNING id::text"));
		this.entities.put(name, this.entity);
	}

	@Given("the documentation of {string} is started")
	public void started(String name) throws Exception {
		start(name, null);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@Given("the chapter {string} has the alias {string}")
	public void alias(String title, String alias) throws Exception {
		setAlias(title, alias);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Given("a chain of subchapters down to level 5 under {string}")
	public void chain(String title) throws Exception {
		String parent = chapter(title).path("id").asString();
		for (int level = 2; level <= 5; level++) {
			createChapter("Level " + level, parent);
			assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
			parent = chapter("Level " + level).path("id").asString();
		}
	}

	@Given("the chapter {string} under {string}")
	public void subchapterGiven(String title, String parent) throws Exception {
		createChapter(title, chapter(parent).path("id").asString());
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@When("the architect opens the documentation of {string}")
	public void open(String name) throws Exception {
		this.response = shared.send("GET", "/api/v1/entities/" + this.entities.get(name) + "/documentation", null,
				shared.architect());
	}

	@When("the architect reads the documentation of {string}")
	public void read(String name) throws Exception {
		this.entity = this.entities.get(name);
		this.document = fetch();
	}

	@Then("{string} is offered with {int} templates and the entity has no document")
	public void offered(String name, int templates) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode list = body(this.response);
		assertThat(list.path("documents")).isEmpty();
		assertThat(list.path("offered")).hasSize(1);
		assertThat(list.path("offered").get(0).path("name").asString()).isEqualTo(name);
		assertThat(list.path("offered").get(0).path("templateCount").asInt()).isEqualTo(templates);
	}

	@When("the architect starts the documentation of {string} in German")
	public void startGerman(String name) throws Exception {
		start(name, "de");
	}

	@Then("the document has {int} root chapters from {string} to {string} with empty content and the audit records {string}")
	public void seeded(int count, String first, String last, String event) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
		JsonNode chapters = body(this.response).path("chapters");
		assertThat(chapters).hasSize(count);
		assertThat(chapters.get(0).path("title").asString()).isEqualTo(first);
		assertThat(chapters.get(count - 1).path("title").asString()).isEqualTo(last);
		chapters.forEach((chapter) -> {
			assertThat(chapter.path("parentId").isNull()).isTrue();
			assertThat(chapter.path("written").asBoolean()).isFalse();
		});
		assertThat(shared.oidc().audit(event, "\"entityId\": " + this.entity)).isOne();
	}

	@When("the viewer starts the documentation of {string}")
	public void viewerStarts(String name) throws Exception {
		this.entity = this.entities.get(name);
		this.response = shared.send("POST", "/api/v1/entities/" + this.entity + "/documentation",
				JsonMapper.shared().createObjectNode().put("collectionId", collection).toString(), shared.viewer());
	}

	@Then("the request is rejected with {int} and the entity has no document")
	public void rejectedNoDocument(int status) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(shared.oidc().single("SELECT count(*)::text FROM entity_documents WHERE entity_id = " + this.entity))
			.isEqualTo("0");
	}

	@Then("the viewer can read the documentation list of {string}")
	public void viewerReads(String name) throws Exception {
		HttpResponse<String> list = shared.send("GET", "/api/v1/entities/" + this.entities.get(name) + "/documentation", null,
				shared.viewer());
		assertThat(list.statusCode()).as(list.body()).isEqualTo(200);
	}

	@When("the architect writes {string} into the chapter {string}")
	public void write(String text, String title) throws Exception {
		JsonNode current = chapter(title);
		this.response = shared.send("PUT", chapterPath(current.path("id").asString()),
				JsonMapper.shared().createObjectNode().put("title", title).putNull("alias").put("content", text).toString(),
				shared.architect(), Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Then("the chapter {string} counts as written and has version {int}")
	public void written(String title, int version) throws Exception {
		JsonNode chapter = chapter(title);
		assertThat(chapter.path("written").asBoolean()).isTrue();
		assertThat(chapter.path("version").asInt()).isEqualTo(version);
	}

	@Then("the chapter {string} holds {string} and has {int} versions")
	public void holds(String title, String text, int versions) throws Exception {
		String id = chapter(title).path("id").asString();
		JsonNode single = body(shared.send("GET", chapterPath(id), null, shared.viewer()));
		assertThat(single.path("content").asString()).isEqualTo(text);
		JsonNode list = body(shared.send("GET", chapterPath(id) + "/versions", null, shared.viewer()));
		assertThat(list.path("items")).hasSize(versions);
	}

	@When("the architect writes content into {int} chapters")
	public void writeInto(int count) throws Exception {
		List<String> titles = fetch().path("chapters").valueStream().map((chapter) -> chapter.path("title").asString()).toList();
		for (int i = 0; i < count; i++) {
			write("Text " + i, titles.get(i));
		}
	}

	@Then("the progress reads {int} of {int} written and the other {int} chapters are open")
	public void progress(int written, int total, int open) throws Exception {
		JsonNode current = fetch();
		assertThat(current.path("progress").path("written").asInt()).isEqualTo(written);
		assertThat(current.path("progress").path("total").asInt()).isEqualTo(total);
		assertThat(current.path("chapters").valueStream().filter((chapter) -> !chapter.path("written").asBoolean()).count())
			.isEqualTo(open);
	}

	@When("the architect adds the chapter {string}")
	public void add(String title) throws Exception {
		createChapter(title, null);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@Then("{string} is the last root chapter at position {int} with empty content")
	public void lastRoot(String title, int position) throws Exception {
		JsonNode current = fetch();
		JsonNode chapter = chapter(title);
		assertThat(chapter.path("position").asInt()).isEqualTo(position);
		assertThat(chapter.path("parentId").isNull()).isTrue();
		assertThat(current.path("chapters").get(current.path("chapters").size() - 1).path("title").asString()).isEqualTo(title);
		JsonNode single = body(shared.send("GET", chapterPath(chapter.path("id").asString()), null, shared.viewer()));
		assertThat(single.path("content").asString()).isEmpty();
	}

	@When("the architect gives the chapter {string} the alias {string}")
	public void setAlias(String title, String alias) throws Exception {
		JsonNode current = chapter(title);
		this.response = shared.send("PUT", chapterPath(current.path("id").asString()),
				JsonMapper.shared().createObjectNode().put("title", title).put("alias", alias).put("content", "").toString(),
				shared.architect(), Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
	}

	@Then("the request is rejected with {int} naming {string} and the chapter {string} has no alias")
	public void rejectedAlias(int status, String field, String title) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(body(this.response).path("invalidFields").get(0).asString()).isEqualTo(field);
		assertThat(chapter(title).path("alias").isNull()).isTrue();
	}

	@Then("the chapters are listed by position from {string} to {string}")
	public void listed(String first, String last) {
		JsonNode chapters = this.document.path("chapters");
		assertThat(chapters.get(0).path("title").asString()).isEqualTo(first);
		assertThat(chapters.get(chapters.size() - 1).path("title").asString()).isEqualTo(last);
		for (int i = 0; i < chapters.size(); i++) {
			assertThat(chapters.get(i).path("position").asInt()).isEqualTo(i);
		}
	}

	@When("the architect adds the chapter {string} under {string}")
	public void subchapter(String title, String parent) throws Exception {
		createChapter(title, chapter(parent).path("id").asString());
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@Then("{string} is a child of {string} and follows it in the tree")
	public void childOf(String title, String parent) throws Exception {
		JsonNode current = fetch();
		assertThat(chapter(title).path("parentId").asString()).isEqualTo(chapter(parent).path("id").asString());
		List<String> titles = current.path("chapters").valueStream().map((chapter) -> chapter.path("title").asString()).toList();
		assertThat(titles.indexOf(title)).isEqualTo(titles.indexOf(parent) + 1);
	}

	@When("the architect moves the chapter {string} under {string}")
	public void move(String title, String parent) throws Exception {
		JsonNode current = fetch();
		int position = (int) current.path("chapters")
			.valueStream()
			.filter((chapter) -> chapter(parent).path("id").asString().equals(chapter.path("parentId").asString()))
			.count();
		this.response = shared.send("POST", chapterPath(chapter(title).path("id").asString()) + "/move",
				JsonMapper.shared().createObjectNode().put("parentId", chapter(parent).path("id").asString())
					.put("position", position).toString(),
				shared.architect(), Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
	}

	@Then("{string} is the last child of {string} and the tree shows it at once")
	public void lastChild(String title, String parent) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode returned = body(this.response);
		JsonNode parentChapter = chapterOf(returned, parent);
		JsonNode moved = chapterOf(returned, title);
		assertThat(moved.path("parentId").asString()).isEqualTo(parentChapter.path("id").asString());
		long children = returned.path("chapters").valueStream()
			.filter((chapter) -> parentChapter.path("id").asString().equals(chapter.path("parentId").asString())).count();
		assertThat(moved.path("position").asInt()).isEqualTo((int) children - 1);
		assertThat(chapter(title).path("parentId").asString()).isEqualTo(parentChapter.path("id").asString());
	}

	@When("the architect adds a subchapter under the chapter at level 5")
	public void tooDeep() throws Exception {
		createChapter("Level 6", chapter("Level 5").path("id").asString());
	}

	@Then("the request is rejected with {int} naming {string} and no chapter is added")
	public void rejectedNoChapter(int status, String field) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(body(this.response).path("invalidFields").get(0).asString()).isEqualTo(field);
		assertThat(fetch().path("chapters").valueStream().anyMatch((chapter) -> "Level 6".equals(chapter.path("title").asString())))
			.isFalse();
	}

	@Then("the request is rejected with {int} naming {string} and the tree is unchanged")
	public void rejectedUnchanged(int status, String field) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(body(this.response).path("invalidFields").get(0).asString()).isEqualTo(field);
		assertThat(chapter("Building Block View").path("parentId").isNull()).isTrue();
	}

	@When("the architect deletes the chapter {string}")
	public void delete(String title) throws Exception {
		JsonNode current = fetch();
		this.response = shared.send("DELETE", chapterPath(chapter(title).path("id").asString()), null, shared.architect(),
				Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Then("the chapter and its {int} subchapters are gone and the audit records {string} naming {int} subchapters")
	public void deleted(int count, String event, int named) throws Exception {
		List<String> titles = body(this.response).path("chapters").valueStream().map((chapter) -> chapter.path("title").asString()).toList();
		assertThat(titles).doesNotContain("Building Block View", "Whitebox Overall System", "Level 3");
		assertThat(titles).hasSize(11);
		assertThat(count).isEqualTo(named);
		assertThat(shared.oidc().audit(event, "\"deletedSubchapters\": " + named)).isOne();
	}

	@When("the metamodel administrator deletes the collection {string}")
	public void deleteCollection(String name) throws Exception {
		JsonNode current = body(shared.send("GET", COLLECTIONS + "/" + collection, null, shared.metamodelAdmin()));
		this.response = shared.send("DELETE", COLLECTIONS + "/" + collection, null, shared.metamodelAdmin(),
				Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
		assertThat(current.path("name").asString()).isEqualTo(name);
	}

	@Then("the request is rejected with {int} naming {string} and the collection stays")
	public void collectionStays(int status, String field) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(body(this.response).path("invalidFields").get(0).asString()).isEqualTo(field);
		assertThat(shared.oidc().single("SELECT count(*)::text FROM document_collections WHERE id = '" + collection + "'"))
			.isEqualTo("1");
	}

	private void start(String name, String locale) throws Exception {
		this.entity = this.entities.get(name);
		ObjectNode body = JsonMapper.shared().createObjectNode().put("collectionId", collection);
		if (locale != null) {
			body.put("locale", locale);
		}
		this.response = shared.send("POST", "/api/v1/entities/" + this.entity + "/documentation", body.toString(), shared.architect());
		if (this.response.statusCode() == 201) {
			this.document = body(this.response);
		}
	}

	private void createChapter(String title, String parentId) throws Exception {
		JsonNode current = fetch();
		ObjectNode body = JsonMapper.shared().createObjectNode().put("title", title);
		if (parentId != null) {
			body.put("parentId", parentId);
		}
		this.response = shared.send("POST", documentPath() + "/chapters", body.toString(), shared.architect(),
				Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
	}

	private JsonNode fetch() {
		try {
			HttpResponse<String> read = shared.send("GET", documentPath(), null, shared.viewer());
			assertThat(read.statusCode()).as(read.body()).isEqualTo(200);
			this.document = body(read);
			return this.document;
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private JsonNode chapter(String title) {
		return chapterOf(fetch(), title);
	}

	private static JsonNode chapterOf(JsonNode document, String title) {
		return document.path("chapters")
			.valueStream()
			.filter((chapter) -> title.equals(chapter.path("title").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no chapter " + title));
	}

	private String documentPath() {
		return "/api/v1/entities/" + this.entity + "/documentation/" + collection;
	}

	private String chapterPath(String id) {
		return documentPath() + "/chapters/" + id;
	}

	private static JsonNode body(HttpResponse<String> response) {
		return JsonMapper.shared().readTree(response.body());
	}

}
