package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.config.security.CsrfOriginFilter;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec diagram/diagram-comment-threads (US-165; design D3 to D6 of us-165-diagram-notes-and-threads): threads and comments
 * through the API with real clients in the session: rights, limits with both sides of each boundary, mentions, notifications,
 * audit, the thread message and the detachment of the threads of removed shapes.
 */
class CollaborationThreadsTests extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private UUID metatype;

	@BeforeEach
	void viewpointAndMetatype() {
		this.metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES (?::uuid, ?, 'AC') RETURNING id""", UUID.class,
				INSTANCE, "Component " + UUID.randomUUID());
		this.jdbc.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id)
				SELECT viewpoint_id, ? FROM diagrams WHERE id = ?""", this.metatype, this.diagram);
	}

	private TestSession editor() {
		return current(this.principals.personWithIdpRole("enterprise-architect"));
	}

	private HttpResponse<String> send(TestSession session, String method, String path, String body) {
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + path))
				.header("Cookie", "__Host-OEA_SESSION=" + session.token() + "; __Host-OEA_CSRF=" + session.csrfToken())
				.header(CsrfOriginFilter.HEADER, session.csrfToken())
				.header("Origin", "http://localhost:" + this.port)
				.header("Content-Type", "application/json")
				.method(method, (body == null) ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
			return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private HttpResponse<String> send(TestSession session, String method, String path, String body, String ifMatch) {
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + path))
				.header("Cookie", "__Host-OEA_SESSION=" + session.token() + "; __Host-OEA_CSRF=" + session.csrfToken())
				.header(CsrfOriginFilter.HEADER, session.csrfToken())
				.header("Origin", "http://localhost:" + this.port)
				.header("Content-Type", "application/json")
				.header("If-Match", ifMatch)
				.method(method, HttpRequest.BodyPublishers.ofString(body));
			return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static JsonNode json(HttpResponse<String> response) {
		return JsonMapper.shared().readTree(response.body());
	}

	private String base() {
		return "/diagrams/" + this.diagram + "/threads";
	}

	private static String text(int length) {
		return "t".repeat(length);
	}

	private static String create(String anchor, String text, String mentions) {
		return "{\"anchor\":" + anchor + ",\"text\":\"" + text + "\",\"mentions\":" + mentions + "}";
	}

	private static final String POSITION = "{\"kind\":\"position\",\"x\":10,\"y\":20}";

	private JsonNode open(TestSession session) {
		HttpResponse<String> created = send(session, "POST", base(), create(POSITION, "First", "[]"));
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		return json(created);
	}

	private UUID shape() {
		int entity = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, this.metatype, "E" + UUID.randomUUID());
		UUID shape = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (?, ?, ?, 100, 50, 80, 40, 0)""", shape, this.diagram, entity);
		return shape;
	}

	private int count(String kind, long person) {
		return this.jdbc.queryForObject("SELECT count(*) FROM notifications WHERE kind = ? AND person_id = ?", Integer.class, kind,
				person);
	}

	private int audits(String event) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ? AND target_id = ?",
				Integer.class, event, this.diagram.toString());
	}

	// Positive cases

	@Test
	void aViewerOpensAThreadAndRepliesAndTheThreadIsListedAndReadable() {
		TestSession viewer = viewer();
		JsonNode thread = open(viewer);
		assertThat(thread.path("status").asString()).isEqualTo("open");
		assertThat(thread.path("comments")).hasSize(1);
		String id = thread.path("id").asString();
		HttpResponse<String> reply = send(viewer, "POST", base() + "/" + id + "/comments", "{\"text\":\"Second\",\"mentions\":[]}");
		assertThat(reply.statusCode()).isEqualTo(201);
		JsonNode read = json(send(viewer, "GET", base() + "/" + id, null));
		assertThat(read.path("commentCount").asInt()).isEqualTo(2);
		JsonNode list = json(send(viewer, "GET", base(), null));
		assertThat(list.path("items")).hasSize(1);
		assertThat(audits("comment-thread.created")).isOne();
		assertThat(audits("comment.added")).isEqualTo(2);
	}

	@Test
	void aThreadOnAShapeOrEdgeIsAnchoredAndNotDetached() {
		UUID shape = shape();
		HttpResponse<String> created = send(viewer(), "POST", base(),
				create("{\"kind\":\"shape\",\"targetId\":\"" + shape + "\",\"x\":0,\"y\":0}", "On shape", "[]"));
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		assertThat(json(created).path("detached").asBoolean()).isFalse();
		assertThat(json(created).path("anchor").path("targetId").asString()).isEqualTo(shape.toString());
	}

	@Test
	void resolvingAndReopeningAreAuditedAndAReplyReopensAResolvedThread() {
		TestSession author = viewer();
		TestSession other = viewer();
		String id = open(author).path("id").asString();
		HttpResponse<String> resolved = send(other, "POST", base() + "/" + id + "/status", "{\"status\":\"resolved\"}");
		assertThat(resolved.statusCode()).as(resolved.body()).isEqualTo(200);
		assertThat(json(resolved).path("resolvedBy").path("id").asLong()).isEqualTo(personId(other));
		assertThat(audits("comment-thread.resolved")).isOne();
		assertThat(count("thread-resolved", personId(author))).isOne();
		assertThat(send(author, "POST", base() + "/" + id + "/comments", "{\"text\":\"Still open\",\"mentions\":[]}").statusCode())
			.isEqualTo(201);
		assertThat(json(send(author, "GET", base() + "/" + id, null)).path("status").asString()).isEqualTo("open");
		assertThat(audits("comment-thread.reopened")).isOne();
		assertThat(send(author, "POST", base() + "/" + id + "/status", "{\"status\":\"resolved\"}").statusCode()).isEqualTo(200);
		assertThat(send(other, "POST", base() + "/" + id + "/status", "{\"status\":\"open\"}").statusCode()).isEqualTo(200);
		assertThat(count("thread-reopened", personId(author))).isOne();
	}

	@Test
	void anAuthorEditsAndDeletesTheOwnCommentAndTheTextIsGone() {
		TestSession author = viewer();
		JsonNode thread = open(author);
		String id = thread.path("id").asString();
		String comment = thread.path("comments").get(0).path("id").asString();
		HttpResponse<String> edited = send(author, "POST", base() + "/" + id + "/comments/" + comment + "/edit",
				"{\"text\":\"Changed\",\"mentions\":[]}");
		assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
		assertThat(json(edited).path("text").asString()).isEqualTo("Changed");
		assertThat(json(edited).path("editedAt").isNull()).isFalse();
		assertThat(send(author, "POST", base() + "/" + id + "/comments/" + comment + "/delete", null).statusCode()).isEqualTo(204);
		JsonNode read = json(send(author, "GET", base() + "/" + id, null));
		assertThat(read.path("comments").get(0).path("deleted").asBoolean()).isTrue();
		assertThat(read.path("comments").get(0).path("text").isNull()).isTrue();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM thread_comments WHERE text IS NOT NULL AND id = ?::uuid",
				Integer.class, comment))
			.isZero();
		assertThat(audits("comment.edited")).isOne();
		assertThat(audits("comment.deleted")).isOne();
		String details = this.jdbc.queryForObject("SELECT string_agg(details::text, '') FROM audit.events WHERE event_type LIKE 'comment%'"
				+ " AND target_id = ?", String.class, this.diagram.toString());
		assertThat(details).doesNotContain("Changed").doesNotContain("First");
	}

	@Test
	void aMentionedPersonAndTheOtherAuthorsAreNotifiedOnceAndTheActorNever() {
		TestSession author = viewer();
		TestSession mentioned = viewer();
		TestSession replier = viewer();
		String id = open(author).path("id").asString();
		HttpResponse<String> reply = send(replier, "POST", base() + "/" + id + "/comments",
				"{\"text\":\"Hi\",\"mentions\":[" + personId(mentioned) + "," + personId(author) + "]}");
		assertThat(reply.statusCode()).as(reply.body()).isEqualTo(201);
		assertThat(count("comment-mentioned", personId(mentioned))).isOne();
		assertThat(count("comment-mentioned", personId(author))).isOne();
		assertThat(count("comment-replied", personId(author))).isZero();
		assertThat(count("comment-replied", personId(replier))).isZero();
		assertThat(count("comment-mentioned", personId(replier))).isZero();
		send(replier, "POST", base() + "/" + id + "/comments", "{\"text\":\"Again\",\"mentions\":[]}");
		assertThat(count("comment-replied", personId(author))).isOne();
	}

	@Test
	void aMentionablePersonIsFoundByANamePartIgnoringCaseWithWildcardsLiteral() {
		TestSession viewer = viewer();
		long id = personId(viewer);
		this.jdbc.update("UPDATE persons SET name = 'Zoe_Quill%x' WHERE id = ?", id);
		String path = "/diagrams/" + this.diagram + "/mentionable-persons?q=";
		HttpResponse<String> found = send(viewer, "GET", path + URLEncoder.encode("zoe_quill%", StandardCharsets.UTF_8), null);
		assertThat(found.statusCode()).as(found.body()).isEqualTo(200);
		assertThat(json(found).path("items").get(0).path("id").asLong()).isEqualTo(id);
		assertThat(json(send(viewer, "GET", path + URLEncoder.encode("zoe%quill", StandardCharsets.UTF_8), null)).path("items"))
			.isEmpty();
	}

	@ParameterizedTest(name = "q of {0} characters -> {1}")
	@CsvSource({ "1,200", "100,200", "101,400" })
	void theNamePartHasOneTo100Characters(int length, int status) {
		assertThat(send(viewer(), "GET", "/diagrams/" + this.diagram + "/mentionable-persons?q=" + "a".repeat(length), null)
			.statusCode()).isEqualTo(status);
	}

	@Test
	void aThreadMessageReachesTheSessionAfterCommit() {
		TestSession author = viewer();
		CollaborationClient watcher = joinAndWelcome(editor());
		JsonNode thread = open(author);
		JsonNode message = watcher.next("thread");
		assertThat(message.path("thread").path("id").asString()).isEqualTo(thread.path("id").asString());
		assertThat(message.path("comment").path("text").asString()).isEqualTo("First");
		send(author, "POST", base() + "/" + thread.path("id").asString() + "/status", "{\"status\":\"resolved\"}");
		JsonNode resolved = watcher.next("thread");
		assertThat(resolved.path("thread").path("status").asString()).isEqualTo("resolved");
		assertThat(resolved.path("comment").isNull()).isTrue();
	}

	@Test
	void aRejectedRequestSendsNoThreadMessage() {
		CollaborationClient watcher = joinAndWelcome(editor());
		send(viewer(), "POST", base(), create(POSITION, "", "[]"));
		assertThat(watcher.quiet(Duration.ofMillis(300))).isTrue();
	}

	@Test
	void removingAShapeDetachesItsThreadsAtTheLastPositionAndHidingDoesNot() {
		UUID shape = shape();
		TestSession author = viewer();
		String id = json(send(author, "POST", base(),
				create("{\"kind\":\"shape\",\"targetId\":\"" + shape + "\",\"x\":0,\"y\":0}", "On shape", "[]"))).path("id").asString();
		CollaborationClient sender = joinAndWelcome(editor());
		CollaborationClient watcher = joinAndWelcome(editor());
		sender.send("{\"type\":\"op\",\"clientSeq\":1,\"op\":{\"kind\":\"shape.remove\",\"target\":\"" + shape + "\"}}");
		sender.next("ack");
		JsonNode moved = watcher.next("thread");
		assertThat(moved.path("thread").path("detached").asBoolean()).isTrue();
		JsonNode read = json(send(author, "GET", base() + "/" + id, null));
		assertThat(read.path("detached").asBoolean()).isTrue();
		assertThat(read.path("anchor").path("x").asDouble()).isEqualTo(180.0);
		assertThat(read.path("anchor").path("y").asDouble()).isEqualTo(50.0);
	}

	@Test
	void undoingTheRemovalOfTheShapeAttachesTheThreadAgain() {
		UUID shape = shape();
		TestSession author = viewer();
		String id = json(send(author, "POST", base(),
				create("{\"kind\":\"shape\",\"targetId\":\"" + shape + "\",\"x\":0,\"y\":0}", "On shape", "[]"))).path("id").asString();
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send("{\"type\":\"op\",\"clientSeq\":1,\"op\":{\"kind\":\"shape.remove\",\"target\":\"" + shape + "\"}}");
		sender.next("ack");
		assertThat(json(send(author, "GET", base() + "/" + id, null)).path("detached").asBoolean()).isTrue();
		int entity = this.jdbc.queryForObject("SELECT max(id) FROM entities WHERE metatype_id = ?", Integer.class, this.metatype);
		sender.send("{\"type\":\"op\",\"clientSeq\":2,\"op\":{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"entityId\":"
				+ entity + ",\"x\":100,\"y\":50,\"width\":80,\"height\":40,\"undoOf\":1}}");
		JsonNode second = sender.next("ack");
		JsonNode again = json(send(author, "GET", base() + "/" + id, null));
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, shape)).as(second.toString()).isOne();
		assertThat(again.path("detached").asBoolean()).as(again.toString()).isFalse();
	}

	@Test
	void removingAnEndShapeDetachesTheThreadOfItsEdgeAtTheMidpointOfTheCenters() {
		UUID source = shape();
		UUID target = shape();
		this.jdbc.update("UPDATE diagram_shapes SET x_pt = 300, y_pt = 150 WHERE id = ?", target);
		int connection = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, this.metatype, "C" + UUID.randomUUID());
		UUID edge = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
				VALUES (?, ?, ?, ?, ?, 'straight')""", edge, this.diagram, connection, source, target);
		TestSession author = viewer();
		HttpResponse<String> created = send(author, "POST", base(),
				create("{\"kind\":\"edge\",\"targetId\":\"" + edge + "\",\"x\":0,\"y\":0}", "On edge", "[]"));
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		String id = json(created).path("id").asString();
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send("{\"type\":\"op\",\"clientSeq\":1,\"op\":{\"kind\":\"shape.remove\",\"target\":\"" + target + "\"}}");
		sender.next("ack");
		JsonNode read = json(send(author, "GET", base() + "/" + id, null));
		assertThat(read.path("detached").asBoolean()).isTrue();
		// centres (140, 70) and (340, 170): the midpoint is (240, 120)
		assertThat(read.path("anchor").path("x").asDouble()).isEqualTo(240.0);
		assertThat(read.path("anchor").path("y").asDouble()).isEqualTo(120.0);
	}


	// Rights and readers (design D4)

	private String bearerOfAServiceAccount() throws Exception {
		TestSession admin = this.principals.personWithIdpRole("system-admin");
		this.jdbc.update("UPDATE sessions SET authenticated_at = now() WHERE id = ?", admin.sessionId());
		HttpResponse<String> created = send(admin, "POST", "/admin/service-accounts",
				"{\"name\":\"threads-" + UUID.randomUUID().toString().substring(0, 8) + "\",\"roles\":[\"viewer\"]}");
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		JsonNode account = json(created);
		String basic = "Basic " + Base64.getEncoder()
			.encodeToString((account.path("id").asString() + ":" + account.path("clientSecret").asString()).getBytes(StandardCharsets.UTF_8));
		HttpResponse<String> token = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1/oauth2/token"))
			.header("Authorization", basic)
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials"))
			.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(token.statusCode()).as(token.body()).isEqualTo(200);
		return json(token).path("access_token").asString();
	}

	@Test
	void aServiceAccountWithReadPermissionGets403ForEveryThreadOperation() throws Exception {
		String bearer = bearerOfAServiceAccount();
		for (String[] call : new String[][] { { "GET", base() }, { "POST", base() }, { "GET", "/diagrams/" + this.diagram + "/mentionable-persons?q=a" } }) {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + call[1]))
				.header("Authorization", "Bearer " + bearer)
				.header("Content-Type", "application/json");
			builder.method(call[0], "POST".equals(call[0]) ? HttpRequest.BodyPublishers.ofString(create(POSITION, "x", "[]")) : HttpRequest.BodyPublishers.noBody());
			assertThat(HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString()).statusCode()).as(call[0] + " " + call[1]).isEqualTo(403);
		}
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM comment_threads WHERE diagram_id = ?", Integer.class, this.diagram)).isZero();
	}

	@Test
	void theLocalSystemAdminAccountGets403ForEveryThreadOperation() {
		TestSession admin = this.principals.systemAdmin();
		assertThat(send(admin, "GET", base(), null).statusCode()).isEqualTo(403);
		assertThat(send(admin, "POST", base(), create(POSITION, "x", "[]")).statusCode()).isEqualTo(403);
		assertThat(send(admin, "GET", "/diagrams/" + this.diagram + "/mentionable-persons?q=a", null).statusCode()).isEqualTo(403);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM comment_threads WHERE diagram_id = ?", Integer.class, this.diagram)).isZero();
	}

	private HttpResponse<String> mention(long person) {
		return send(viewer(), "POST", base(), create(POSITION, "Hello", "[" + person + "]"));
	}

	@Test
	void anInactivePersonCannotBeMentionedAndAnActiveOneCan() {
		long target = personId(current(this.principals.personWithIdpRole("viewer")));
		assertThat(mention(target).statusCode()).isEqualTo(201);
		this.jdbc.update("UPDATE persons SET status = 'inactive' WHERE id = ?", target);
		HttpResponse<String> refused = mention(target);
		assertThat(refused.statusCode()).isEqualTo(422);
		assertThat(json(refused).path("type").asString()).endsWith("mention-not-allowed");
		assertThat(json(refused).path("persons").get(0).path("id").asLong()).isEqualTo(target);
	}

	@Test
	void aPersonWhoMayReadOnlyThroughALocalAssignmentCanBeMentioned() {
		TestSession local = current(this.principals.personWithoutRole());
		long target = personId(local);
		assertThat(mention(target).statusCode()).as("without a role").isEqualTo(422);
		this.jdbc.update("""
				INSERT INTO role_assignments (person_id, role_id, granted_by_person_id, valid_from)
				VALUES (?, 'viewer', (SELECT min(id) FROM persons), now() - interval '1 hour')""", target);
		assertThat(mention(target).statusCode()).as("with the local assignment").isEqualTo(201);
	}

	@Test
	void aPersonWhoMayReadOnlyThroughTheIdpRolesOfAnExpiredSessionCanBeMentionedUntilTheMappingIsDeactivated() {
		TestSession idp = this.principals.personWithIdpRole("viewer");
		long target = personId(current(idp));
		this.jdbc.update("UPDATE sessions SET revoked_at = now() WHERE id = ?", idp.sessionId());
		assertThat(mention(target).statusCode()).as("the session ended, the roles of the last login count").isEqualTo(201);
		UUID mapping = this.jdbc.queryForObject("SELECT idp_group_mapping_id FROM session_idp_roles WHERE session_id = ?", UUID.class, idp.sessionId());
		this.jdbc.update("UPDATE idp_group_mappings SET active = false WHERE id = ?", mapping);
		HttpResponse<String> refused = mention(target);
		assertThat(refused.statusCode()).as("the mapping is deactivated").isEqualTo(422);
		assertThat(json(refused).path("type").asString()).endsWith("mention-not-allowed");
	}

	// Concurrency and the size of the thread message (design D3)

	@Test
	void twoRepliesToAThreadWith199CommentsAcceptExactlyOne() throws Exception {
		TestSession author = viewer();
		TestSession other = viewer();
		String id = open(author).path("id").asString();
		this.jdbc.update("""
				INSERT INTO thread_comments (id, thread_id, author_id, text, created_at)
				SELECT gen_random_uuid(), ?::uuid, ?, 'c', now() FROM generate_series(1, 198)""", id, personId(author));
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			List<Callable<Integer>> calls = List.of(
					() -> send(author, "POST", base() + "/" + id + "/comments", "{\"text\":\"A\",\"mentions\":[]}").statusCode(),
					() -> send(other, "POST", base() + "/" + id + "/comments", "{\"text\":\"B\",\"mentions\":[]}").statusCode());
			List<Integer> statuses = new java.util.ArrayList<>();
			for (Future<Integer> future : pool.invokeAll(calls)) {
				statuses.add(future.get());
			}
			assertThat(statuses).containsExactlyInAnyOrder(201, 422);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM thread_comments WHERE thread_id = ?::uuid", Integer.class, id)).isEqualTo(200);
	}

	@Test
	void theThreadMessageOfAFullThreadCarriesOnlyTheChangedCommentAndStaysBelowTheSendBuffer() {
		TestSession author = viewer();
		String id = open(author).path("id").asString();
		this.jdbc.update("""
				INSERT INTO thread_comments (id, thread_id, author_id, text, created_at)
				SELECT gen_random_uuid(), ?::uuid, ?, repeat('x', 4000), now() FROM generate_series(1, 198)""", id, personId(author));
		CollaborationClient watcher = joinAndWelcome(editor());
		String text = "y".repeat(4000);
		assertThat(send(author, "POST", base() + "/" + id + "/comments", "{\"text\":\"" + text + "\",\"mentions\":[]}").statusCode()).isEqualTo(201);
		JsonNode message = watcher.next("thread");
		assertThat(message.path("thread").path("commentCount").asInt()).isEqualTo(200);
		assertThat(message.path("comment").path("text").asString()).hasSize(4000);
		assertThat(message.toString().getBytes(StandardCharsets.UTF_8).length).isLessThan(65_536);
	}

	// Detachment (design D5)

	private String threadOn(TestSession author, UUID shape) {
		return json(send(author, "POST", base(), create("{\"kind\":\"shape\",\"targetId\":\"" + shape + "\",\"x\":0,\"y\":0}", "On shape", "[]")))
			.path("id")
			.asString();
	}

	private JsonNode read(TestSession session, String id) {
		return json(send(session, "GET", base() + "/" + id, null));
	}

	@Test
	void aSaveThatLeavesAShapeOutDetachesItsThread() {
		TestSession author = viewer();
		TestSession saver = editor();
		UUID gone = shape();
		UUID kept = shape();
		String onGone = threadOn(author, gone);
		String onKept = threadOn(author, kept);
		JsonNode view = json(send(saver, "GET", "/views/diagrams/" + this.diagram, null));
		int entity = this.jdbc.queryForObject("SELECT entity_id FROM diagram_shapes WHERE id = ?", Integer.class, kept);
		HttpResponse<String> saved = send(saver, "PUT", "/views/diagrams/" + this.diagram,
				"{\"shapes\":[{\"id\":\"" + kept + "\",\"entityId\":" + entity + ",\"x\":100,\"y\":50,\"width\":80,\"height\":40}]}",
				"\"" + view.path("diagram").path("version").asInt() + "\"");
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		JsonNode detached = read(author, onGone);
		assertThat(detached.path("detached").asBoolean()).isTrue();
		assertThat(detached.path("anchor").path("x").asDouble()).isEqualTo(180.0);
		assertThat(detached.path("anchor").path("y").asDouble()).isEqualTo(50.0);
		assertThat(read(author, onKept).path("detached").asBoolean()).isFalse();
	}

	@Test
	void removingAContainerDetachesTheThreadsOfItsNestedShapes() {
		TestSession author = viewer();
		UUID container = shape();
		UUID child = shape();
		this.jdbc.update("UPDATE diagram_shapes SET parent_shape_id = ?, z_order = 1 WHERE id = ?", container, child);
		String id = threadOn(author, child);
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send("{\"type\":\"op\",\"clientSeq\":1,\"op\":{\"kind\":\"shape.remove\",\"target\":\"" + container + "\"}}");
		sender.next("ack");
		JsonNode detached = read(author, id);
		assertThat(detached.path("detached").asBoolean()).isTrue();
		assertThat(detached.path("anchor").path("x").asDouble()).isEqualTo(180.0);
	}

	@Test
	void aReplayThatRemovesAShapeDetachesItsThread() {
		TestSession author = viewer();
		UUID shape = shape();
		String id = threadOn(author, shape);
		CollaborationClient sender = joinAndWelcome(editor());
		long base = this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
		sender.send("{\"type\":\"replay\",\"clientSeq\":1,\"baseSeq\":" + base + ",\"groups\":[{\"ops\":[{\"kind\":\"shape.remove\",\"target\":\""
				+ shape + "\"}]}]}");
		JsonNode answer = sender.next("replayed");
		assertThat(answer.path("results").get(0).path("outcome").asString()).isEqualTo("applied");
		assertThat(read(author, id).path("detached").asBoolean()).isTrue();
	}

	// Negative cases

	@Test
	void aPersonWithoutReadAccessCannotUseThreads() {
		TestSession nobody = current(this.principals.personWithoutRole());
		assertThat(send(nobody, "GET", base(), null).statusCode()).isEqualTo(403);
		assertThat(send(nobody, "POST", base(), create(POSITION, "x", "[]")).statusCode()).isEqualTo(403);
	}

	@Test
	void anUnknownDiagramOrThreadIsNotFound() {
		assertThat(send(viewer(), "GET", "/diagrams/" + UUID.randomUUID() + "/threads", null).statusCode()).isEqualTo(404);
		assertThat(send(viewer(), "GET", base() + "/" + UUID.randomUUID(), null).statusCode()).isEqualTo(404);
	}

	@Test
	void onlyTheAuthorEditsOrDeletesAComment() {
		JsonNode thread = open(viewer());
		String id = thread.path("id").asString();
		String comment = thread.path("comments").get(0).path("id").asString();
		TestSession other = viewer();
		assertThat(send(other, "POST", base() + "/" + id + "/comments/" + comment + "/edit", "{\"text\":\"X\",\"mentions\":[]}")
			.statusCode()).isEqualTo(403);
		assertThat(send(other, "POST", base() + "/" + id + "/comments/" + comment + "/delete", null).statusCode()).isEqualTo(403);
		assertThat(audits("comment.edited")).isZero();
	}

	@Test
	void aDeletedCommentCannotBeEditedAndAStatusRepeatIsAConflict() {
		TestSession author = viewer();
		JsonNode thread = open(author);
		String id = thread.path("id").asString();
		String comment = thread.path("comments").get(0).path("id").asString();
		send(author, "POST", base() + "/" + id + "/comments/" + comment + "/delete", null);
		assertThat(send(author, "POST", base() + "/" + id + "/comments/" + comment + "/edit", "{\"text\":\"X\",\"mentions\":[]}")
			.statusCode()).isEqualTo(404);
		HttpResponse<String> repeat = send(author, "POST", base() + "/" + id + "/status", "{\"status\":\"open\"}");
		assertThat(repeat.statusCode()).isEqualTo(409);
		assertThat(json(repeat).path("type").asString()).endsWith("invalid-status-transition");
	}

	@Test
	void anAnchorThatIsNotShownIsUnprocessableAndStoresNothing() {
		HttpResponse<String> response = send(viewer(), "POST", base(),
				create("{\"kind\":\"shape\",\"targetId\":\"" + UUID.randomUUID() + "\",\"x\":0,\"y\":0}", "x", "[]"));
		assertThat(response.statusCode()).isEqualTo(422);
		assertThat(json(response).path("type").asString()).endsWith("anchor-not-found");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM comment_threads WHERE diagram_id = ?", Integer.class, this.diagram))
			.isZero();
	}

	@Test
	void aMentionOfAPersonWhoCannotReadIsUnprocessableAndNamesThePerson() {
		long nobody = personId(current(this.principals.personWithoutRole()));
		HttpResponse<String> response = send(viewer(), "POST", base(), create(POSITION, "x", "[" + nobody + "]"));
		assertThat(response.statusCode()).isEqualTo(422);
		assertThat(json(response).path("type").asString()).endsWith("mention-not-allowed");
		assertThat(json(response).path("persons").get(0).path("id").asLong()).isEqualTo(nobody);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM comment_threads WHERE diagram_id = ?", Integer.class, this.diagram))
			.isZero();
	}

	// Boundaries

	@ParameterizedTest(name = "text of {0} characters -> {1}")
	@CsvSource({ "1,201", "4000,201", "4001,400" })
	void aCommentTextOf4000CharactersIsAcceptedAndOneOf4001IsRejected(int length, int status) {
		assertThat(send(viewer(), "POST", base(), create(POSITION, text(length), "[]")).statusCode())
			.isEqualTo(status == 201 ? 201 : status);
	}

	@Test
	void aBlankTextIsRejected() {
		assertThat(send(viewer(), "POST", base(), create(POSITION, "   ", "[]")).statusCode()).isEqualTo(400);
	}

	@ParameterizedTest(name = "{0} mentions -> {1}")
	@CsvSource({ "0,201", "20,201", "21,400" })
	void aCommentMentionsAtMost20Persons(int count, int status) {
		StringBuilder ids = new StringBuilder("[");
		for (int i = 0; i < count; i++) {
			ids.append(i > 0 ? "," : "").append(personId(viewer()));
		}
		ids.append(']');
		assertThat(send(viewer(), "POST", base(), create(POSITION, "x", ids.toString())).statusCode()).isEqualTo(status);
	}

	@Test
	void aRepeatedMentionIsRejected() {
		long id = personId(viewer());
		assertThat(send(viewer(), "POST", base(), create(POSITION, "x", "[" + id + "," + id + "]")).statusCode()).isEqualTo(400);
	}

	@ParameterizedTest(name = "x {0} -> {1}")
	@CsvSource({ "100000,201", "-100000,201", "100000.01,400", "-100000.01,400", "1.25,201", "1.255,400" })
	void thePositionOfAThreadIsWithin100000PointsWithTwoDecimals(String x, int status) {
		assertThat(send(viewer(), "POST", base(), create("{\"kind\":\"position\",\"x\":" + x + ",\"y\":0}", "x", "[]")).statusCode())
			.isEqualTo(status);
	}

	@Test
	void aThreadHasAtMost200CommentsAndADiagramAtMost500Threads() {
		TestSession author = viewer();
		JsonNode thread = open(author);
		String id = thread.path("id").asString();
		this.jdbc.update("""
				INSERT INTO thread_comments (id, thread_id, author_id, text, created_at)
				SELECT gen_random_uuid(), ?::uuid, ?, 'c', now() FROM generate_series(1, 198)""", id, personId(author));
		assertThat(send(author, "POST", base() + "/" + id + "/comments", "{\"text\":\"200th\",\"mentions\":[]}").statusCode())
			.isEqualTo(201);
		HttpResponse<String> over = send(author, "POST", base() + "/" + id + "/comments", "{\"text\":\"201st\",\"mentions\":[]}");
		assertThat(over.statusCode()).isEqualTo(422);
		assertThat(json(over).path("type").asString()).endsWith("limit-reached");
		this.jdbc.update("""
				INSERT INTO comment_threads (id, diagram_id, anchor_kind, x_pt, y_pt, created_by, created_at, updated_at)
				SELECT gen_random_uuid(), ?, 'position', 0, 0, ?, now(), now() FROM generate_series(1, 498)""", this.diagram,
				personId(author));
		assertThat(send(author, "POST", base(), create(POSITION, "500th", "[]")).statusCode()).isEqualTo(201);
		HttpResponse<String> overThreads = send(author, "POST", base(), create(POSITION, "501st", "[]"));
		assertThat(overThreads.statusCode()).isEqualTo(422);
		assertThat(json(overThreads).path("type").asString()).endsWith("limit-reached");
	}

}
