package io.oea.app.documentation;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The fixture and the calls the tests of the documentation in solutions share (change
 * us-071-solution-documentation): sessions, a metatype with entities, a collection, solutions, and the calls of the
 * repository and the solution documentation.
 */
final class SolutionDocumentationSupport {

	static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	static final String COLLECTIONS = "/metamodel/document-collections";

	final MockMvcTester mvc;

	final JdbcTemplate jdbc;

	TestSession admin;

	TestSession michael;

	TestSession anna;

	TestSession viewer;

	TestSession nobody;

	long michaelId;

	long baseline;

	UUID type;

	int entity;

	UUID collection;

	String solution;

	SolutionDocumentationSupport(MockMvcTester mvc, JdbcTemplate jdbc, Sessions sessions, SystemAdminAccountRepository accounts) {
		this.mvc = mvc;
		this.jdbc = jdbc;
		TestPrincipals principals = new TestPrincipals(sessions, accounts, jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.michael = principals.personWithIdpRole("solution-architect");
		this.anna = principals.personWithIdpRole("enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.nobody = principals.personWithoutRole();
		this.michaelId = jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, this.michael.sessionId());
	}

	/** Cleans the tables and creates the metatype, the entity "CRM", the collection with three templates and a solution. */
	void fixture() {
		clean();
		this.baseline = this.jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM audit.events", Long.class);
		this.type = metatype("App " + UUID.randomUUID());
		this.entity = entity(this.type, "CRM " + UUID.randomUUID());
		this.collection = collection("Arc42 Architecture", this.type, "Introduction", "Constraints", "Context");
		this.solution = solution("CRM Renewal");
	}

	void clean() {
		this.jdbc.update("DELETE FROM solution_documents");
		this.jdbc.update("DELETE FROM entity_documents");
		this.jdbc.update("DELETE FROM i18n_entries WHERE entity_type IN ('document_collection', 'document_chapter')");
		this.jdbc.update("DELETE FROM document_collections");
	}

	// the fixture

	UUID metatype(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope) VALUES (gen_random_uuid(), ?::uuid, ?, 'organization')
				RETURNING id""", UUID.class, INSTANCE, "sdtest " + name);
	}

	int entity(UUID metatype, String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, metatype, name);
	}

	String solution(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?)
				RETURNING id::text""", String.class, name + " " + UUID.randomUUID().toString().substring(0, 8), this.michaelId,
				this.michaelId);
	}

	/** A solution that targets a plateau (plateau mode). */
	String plateauSolution(String name) {
		this.jdbc.update("""
				INSERT INTO plateaus (id, name, status, created_by) VALUES (gen_random_uuid(), 'Baseline sdtest', 'baseline', ?)
				ON CONFLICT DO NOTHING""", this.michaelId);
		String baselineId = this.jdbc.queryForObject("SELECT id::text FROM plateaus WHERE status = 'baseline'", String.class);
		String target = this.jdbc.queryForObject("""
				INSERT INTO plateaus (id, name, status, succeeds, basis, created_by)
				VALUES (gen_random_uuid(), ?, 'target', ?::uuid, 'catalog', ?) RETURNING id::text""", String.class,
				"Target " + UUID.randomUUID().toString().substring(0, 8), baselineId, this.michaelId);
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by, from_plateau_id, to_plateau_id)
				VALUES (gen_random_uuid(), ?, ?, ?, ?::uuid, ?::uuid) RETURNING id::text""", String.class,
				name + " " + UUID.randomUUID().toString().substring(0, 8), this.michaelId, this.michaelId, baselineId, target);
	}

	// plateaus (change us-071-plateau-documentation)

	/** The current baseline, created when the instance has none. */
	String baselineId() {
		this.jdbc.update("""
				INSERT INTO plateaus (id, name, status, created_by) VALUES (gen_random_uuid(), 'Baseline sdtest', 'baseline', ?)
				ON CONFLICT DO NOTHING""", this.michaelId);
		return this.jdbc.queryForObject("SELECT id::text FROM plateaus WHERE status = 'baseline'", String.class);
	}

	/** A target plateau after the given one with the basis {@code catalog} or {@code predecessor}. */
	String plateau(String name, String succeeds, String basis) {
		return this.jdbc.queryForObject("""
				INSERT INTO plateaus (id, name, status, succeeds, basis, created_by)
				VALUES (gen_random_uuid(), ?, 'target', ?::uuid, ?, ?) RETURNING id::text""", String.class,
				name + " " + UUID.randomUUID().toString().substring(0, 8), succeeds, basis, this.michaelId);
	}

	String plateauName(String plateauId) {
		return this.jdbc.queryForObject("SELECT name FROM plateaus WHERE id = ?::uuid", String.class, plateauId);
	}

	/** An active solution that targets the plateau. */
	String solutionIn(String plateauId, String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by, from_plateau_id, to_plateau_id)
				VALUES (gen_random_uuid(), ?, ?, ?, (SELECT succeeds FROM plateaus WHERE id = ?::uuid), ?::uuid)
				RETURNING id::text""", String.class, name + " " + UUID.randomUUID().toString().substring(0, 8), this.michaelId,
				this.michaelId, plateauId, plateauId);
	}

	String solutionName(String solutionId) {
		return this.jdbc.queryForObject("SELECT name FROM solutions WHERE id = ?::uuid", String.class, solutionId);
	}

	void setStatus(String solutionId, String status) {
		this.jdbc.update("UPDATE solutions SET status = ? WHERE id = ?::uuid", status, solutionId);
	}

	MvcTestResult plateauGoLive(String plateauId) {
		return call(HttpMethod.POST, "/plateaus/" + plateauId + "/go-live", json().put("name", plateauName(plateauId)),
				this.anna, null);
	}

	MvcTestResult plateauPreview(String plateauId) {
		return call(HttpMethod.GET, "/plateaus/" + plateauId + "/go-live", null, this.anna, null);
	}

	/** The list of an entity's documents in the solution, with sources. */
	JsonNode entityDocuments(String solutionId, int entityId) {
		MvcTestResult result = call(HttpMethod.GET, "/solutions/" + solutionId + "/entity-documentation?entityId=" + entityId, null,
				this.viewer, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	MvcTestResult startFrom(String solutionId, int entityId, UUID collectionId, String sourceDocumentId) {
		ObjectNode body = startBody(entityId, null, collectionId);
		if (sourceDocumentId != null) {
			body.put("sourceDocumentId", sourceDocumentId);
		}
		return startCall(solutionId, body, this.michael);
	}

	JsonNode startFromOk(String solutionId, int entityId, UUID collectionId, String sourceDocumentId) {
		MvcTestResult result = startFrom(solutionId, entityId, collectionId, sourceDocumentId);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	MvcTestResult resolvePlateau(JsonNode document, String chapterId, ObjectNode body) {
		return resolve(document, chapterId, body, null);
	}

	/** The documentation conflicts of the plateau solution. */
	JsonNode conflict(String solutionId, String title) {
		for (JsonNode conflict : conflicts(solutionId)) {
			if (title.equals(conflict.path("chapterTitle").asString())) {
				return conflict;
			}
		}
		throw new AssertionError("no conflict for " + title + " in " + conflicts(solutionId));
	}

	/** Deletes the solution document without the API, as the discard of the source would. */
	void jdbcDiscard(String documentId) {
		this.jdbc.update("DELETE FROM solution_documents WHERE id = ?::uuid", documentId);
	}

	MvcTestResult collectionDeletion(UUID collectionId) {
		MvcTestResult current = call(HttpMethod.GET, COLLECTIONS + "/" + collectionId, null, this.admin, null);
		String version = current.getResponse().getHeader(HttpHeaders.ETAG);
		return call(HttpMethod.DELETE, COLLECTIONS + "/" + collectionId, null, this.admin, version);
	}

	/** The audit events of the type of this test, oldest first. */
	List<Event> jdbcEvents(String type) {
		return this.jdbc.query("SELECT event_type, target_type, details::text FROM audit.events WHERE id > ? AND event_type = ? ORDER BY id",
				(rs, n) -> new Event(rs.getString(1), rs.getString(2), JsonMapper.shared().readTree(rs.getString(3))),
				this.baseline, type);
	}

	/** A collection assigned to the metatype with templates of the given titles, whose prompts are "Prompt of {title}". */
	UUID collection(String name, UUID metatype, String... titles) {
		ObjectNode write = json().put("name", name).put("description", "");
		write.putArray("metatypeIds").add(metatype.toString());
		var chapters = write.putArray("chapters");
		for (String title : titles) {
			chapters.addObject().put("chapterId", title.toLowerCase().replace(' ', '-')).put("title", title)
				.put("prompt", "Prompt of " + title);
		}
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return UUID.fromString(body(result).path("id").asString());
	}

	/** A delta of the solution; the JSON gets the {@code deltaType}; answers the ID. */
	String delta(String solutionId, ObjectNode body) {
		MvcTestResult result = call(HttpMethod.POST, "/solutions/" + solutionId + "/deltas", body, this.michael, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result).path("id").asString();
	}

	String newDelta(String solutionId, String name) {
		return delta(solutionId, json().put("deltaType", "new").put("metatypeId", this.type.toString()).put("name", name)
			.set("properties", JsonMapper.shared().createArrayNode()));
	}

	String retiringDelta(String solutionId, int entityId) {
		return delta(solutionId, json().put("deltaType", "retiring").put("entityId", entityId));
	}

	// the repository documentation

	JsonNode repositoryStart(int entityId, UUID collectionId) {
		MvcTestResult result = call(HttpMethod.POST, "/entities/" + entityId + "/documentation",
				json().put("collectionId", collectionId.toString()), this.anna, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	JsonNode repositoryDocument(int entityId, UUID collectionId) {
		MvcTestResult result = call(HttpMethod.GET, "/entities/" + entityId + "/documentation/" + collectionId, null, this.viewer,
				null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	MvcTestResult repositorySave(int entityId, UUID collectionId, JsonNode chapter, String title, String alias, String content) {
		ObjectNode body = json().put("title", title).put("content", content);
		if (alias == null) {
			body.putNull("alias");
		}
		else {
			body.put("alias", alias);
		}
		return call(HttpMethod.PUT, "/entities/" + entityId + "/documentation/" + collectionId + "/chapters/"
				+ chapter.path("id").asString(), body, this.anna, etag(chapter.path("version").asLong()));
	}

	/** The repository chapter with the title, with its content. */
	JsonNode repositoryChapter(int entityId, UUID collectionId, String title) {
		JsonNode chapter = named(repositoryDocument(entityId, collectionId), title);
		MvcTestResult result = call(HttpMethod.GET, "/entities/" + entityId + "/documentation/" + collectionId + "/chapters/"
				+ chapter.path("id").asString(), null, this.viewer, null);
		return body(result);
	}

	JsonNode repositorySaveOk(int entityId, UUID collectionId, String title, String alias, String content) {
		JsonNode chapter = named(repositoryDocument(entityId, collectionId), title);
		MvcTestResult result = repositorySave(entityId, collectionId, chapter, title, alias, content);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	/** The repository document with a chapter "Introduction" of the given content, written in the repository. */
	void repositoryWithContent(String introduction) {
		repositoryStart(this.entity, this.collection);
		repositorySaveOk(this.entity, this.collection, "Introduction", null, introduction);
	}

	// the solution documentation

	String documents(String solutionId) {
		return "/solutions/" + solutionId + "/documents";
	}

	MvcTestResult startCall(String solutionId, ObjectNode body, TestSession session) {
		return call(HttpMethod.POST, documents(solutionId), body, session, null);
	}

	ObjectNode startBody(Integer entityId, String deltaId, UUID collectionId) {
		ObjectNode body = json().put("collectionId", collectionId.toString());
		if (entityId != null) {
			body.put("entityId", entityId);
		}
		if (deltaId != null) {
			body.put("deltaId", deltaId);
		}
		return body;
	}

	/** Starts the solution document of the entity in the collection and answers it. */
	JsonNode start(String solutionId, int entityId, UUID collectionId) {
		MvcTestResult result = startCall(solutionId, startBody(entityId, null, collectionId), this.michael);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	JsonNode startDelta(String solutionId, String deltaId, UUID collectionId) {
		MvcTestResult result = startCall(solutionId, startBody(null, deltaId, collectionId), this.michael);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	String path(JsonNode document) {
		return documents(document.path("solutionId").asString()) + "/" + document.path("id").asString();
	}

	JsonNode get(JsonNode document) {
		MvcTestResult result = call(HttpMethod.GET, path(document), null, this.viewer, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	/** The chapter of the document with its content. */
	JsonNode chapter(JsonNode document, String title) {
		JsonNode node = named(get(document), title);
		MvcTestResult result = call(HttpMethod.GET, path(document) + "/chapters/" + node.path("id").asString(), null, this.viewer,
				null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	MvcTestResult save(JsonNode document, JsonNode chapter, String title, String alias, String content) {
		ObjectNode body = json().put("title", title).put("content", content);
		if (alias == null) {
			body.putNull("alias");
		}
		else {
			body.put("alias", alias);
		}
		return call(HttpMethod.PUT, path(document) + "/chapters/" + chapter.path("id").asString(), body, this.michael,
				etag(chapter.path("version").asLong()));
	}

	JsonNode saveOk(JsonNode document, String title, String alias, String content) {
		JsonNode chapter = named(get(document), title);
		MvcTestResult result = save(document, chapter, title, alias, content);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	MvcTestResult create(JsonNode document, ObjectNode body) {
		return call(HttpMethod.POST, path(document) + "/chapters", body, this.michael, etag(get(document).path("version").asLong()));
	}

	JsonNode createOk(JsonNode document, String parentId, String title) {
		ObjectNode body = json().put("title", title);
		if (parentId != null) {
			body.put("parentId", parentId);
		}
		MvcTestResult result = create(document, body);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	MvcTestResult move(JsonNode document, String title, String parentId, int position) {
		ObjectNode body = json().put("position", position);
		if (parentId == null) {
			body.putNull("parentId");
		}
		else {
			body.put("parentId", parentId);
		}
		JsonNode current = get(document);
		return call(HttpMethod.POST, path(document) + "/chapters/" + named(current, title).path("id").asString() + "/move", body,
				this.michael, etag(current.path("version").asLong()));
	}

	MvcTestResult delete(JsonNode document, String title) {
		JsonNode current = get(document);
		return call(HttpMethod.DELETE, path(document) + "/chapters/" + named(current, title).path("id").asString(), null,
				this.michael, etag(current.path("version").asLong()));
	}

	// go-live

	MvcTestResult preview(String solutionId, TestSession session) {
		return call(HttpMethod.GET, "/solutions/" + solutionId + "/go-live", null, session, null);
	}

	MvcTestResult goLive(String solutionId, TestSession session) {
		return call(HttpMethod.POST, "/solutions/" + solutionId + "/go-live", null, session, null);
	}

	List<JsonNode> conflicts(String solutionId) {
		MvcTestResult result = call(HttpMethod.GET, "/solutions/" + solutionId + "/documentation-conflicts", null, this.michael, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		List<JsonNode> conflicts = new ArrayList<>();
		body(result).forEach(conflicts::add);
		return conflicts;
	}

	MvcTestResult resolve(JsonNode document, String chapterId, ObjectNode body, Long ifMatch) {
		return call(HttpMethod.POST, path(document) + "/conflicts/" + chapterId, body, this.michael, (ifMatch != null) ? etag(ifMatch) : null);
	}

	// helpers

	static JsonNode named(JsonNode document, String title) {
		for (JsonNode chapter : document.path("chapters")) {
			if (title.equals(chapter.path("title").asString())) {
				return chapter;
			}
		}
		throw new AssertionError("no chapter " + title + " in " + titles(document));
	}

	static List<String> titles(JsonNode document) {
		List<String> titles = new ArrayList<>();
		document.path("chapters").forEach((chapter) -> titles.add(chapter.path("title").asString()));
		return titles;
	}

	static String etag(long version) {
		return "\"" + version + "\"";
	}

	static ObjectNode json() {
		return JsonMapper.shared().createObjectNode();
	}

	record Event(String type, String targetType, JsonNode details) {
	}

	/** The documentation audit events of this test, oldest first. */
	List<Event> events() {
		return this.jdbc.query("""
				SELECT event_type, target_type, details::text FROM audit.events
				WHERE id > ? AND (event_type LIKE 'documentation.%' OR event_type = 'solution.went-live' OR event_type = 'solution.delta-removed') ORDER BY id""",
				(rs, n) -> new Event(rs.getString(1), rs.getString(2), JsonMapper.shared().readTree(rs.getString(3))),
				this.baseline);
	}

	int count(String sql, Object... arguments) {
		return this.jdbc.queryForObject(sql, Integer.class, arguments);
	}

	MvcTestResult call(HttpMethod method, String path, ObjectNode body, TestSession session, String ifMatch) {
		var request = this.mvc.method(method)
			.uri("/api/v1" + path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken());
		if (ifMatch != null) {
			request = request.header(HttpHeaders.IF_MATCH, ifMatch);
		}
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	static String type(MvcTestResult result) {
		return body(result).path("type").asString();
	}

	static List<String> invalidFields(MvcTestResult result) {
		List<String> fields = new ArrayList<>();
		body(result).path("invalidFields").forEach((field) -> fields.add(field.asString()));
		return fields;
	}

	static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	static JsonNode body(MvcTestResult result) {
		try {
			return JsonMapper.shared().readTree(content(result));
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

}
