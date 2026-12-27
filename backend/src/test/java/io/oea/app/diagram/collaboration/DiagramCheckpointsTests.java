package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.config.security.CsrfOriginFilter;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec diagram/diagram-checkpoints (US-166): the checkpoints, the comparison and the restore of a state through the API on
 * top of the operation log of the session.
 */
class DiagramCheckpointsTests extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final JsonMapper JSON = JsonMapper.builder().build();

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

	private UUID shape(String name) {
		int entity = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, this.metatype, name);
		UUID shape = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (?, ?, ?, 0, 0, 100, 40, 0)""", shape, this.diagram, entity);
		return shape;
	}

	private static String op(long clientSeq, String op) {
		return "{\"type\":\"op\",\"clientSeq\":" + clientSeq + ",\"op\":" + op + "}";
	}

	private long send(CollaborationClient client, long clientSeq, String op) {
		client.send(op(clientSeq, op));
		for (int i = 0; i < 100; i++) {
			JsonNode message = client.next(java.time.Duration.ofMillis(200));
			if (message != null && ("ack".equals(message.path("type").asString()) || "reject".equals(message.path("type").asString()))) {
				assertThat(message.path("type").asString()).as(message.toString()).isEqualTo("ack");
				return message.path("serverSeq").asLong();
			}
		}
		throw new AssertionError("no answer to " + op);
	}

	private HttpResponse<String> http(TestSession session, String method, String path, String body, String ifMatch) {
		try {
			HttpRequest.Builder builder = HttpRequest
				.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + path))
				.header("Cookie", "__Host-OEA_SESSION=" + session.token() + "; __Host-OEA_CSRF=" + session.csrfToken())
				.header(CsrfOriginFilter.HEADER, session.csrfToken())
				.header("Origin", "http://localhost:" + this.port)
				.header("Content-Type", "application/json")
				.method(method, (body == null) ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
			if (ifMatch != null) {
				builder.header("If-Match", ifMatch);
			}
			return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private HttpResponse<String> create(TestSession session, String name) {
		return http(session, "POST", "/diagrams/" + this.diagram + "/checkpoints",
				"{\"name\":" + JSON.writeValueAsString(name) + "}", null);
	}

	private JsonNode body(HttpResponse<String> response) {
		return JSON.readTree(response.body());
	}

	private int auditCount(String event) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ? AND target_id = ?", Integer.class,
				event, this.diagram.toString());
	}

	private UUID checkpointOf(TestSession session, String name) {
		return UUID.fromString(body(create(session, name)).path("id").asString());
	}

	private int x(UUID shape) {
		return this.jdbc.queryForObject("SELECT x_pt FROM diagram_shapes WHERE id = ?", Integer.class, shape);
	}

	// ---- checkpoints

	@ParameterizedTest
	@ValueSource(ints = { 1, 200 })
	void aNameOfTheLastValidLengthIsAccepted(int length) {
		HttpResponse<String> response = create(editor(), "n".repeat(length));
		assertThat(response.statusCode()).isEqualTo(201);
		assertThat(response.headers().firstValue("ETag")).hasValue("\"1\"");
		assertThat(body(response).path("name").asString()).hasSize(length);
		assertThat(auditCount("diagram.checkpoint-created")).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", " \t " })
	void aNameWithoutCharactersIsRefused(String name) {
		assertThat(create(editor(), name).statusCode()).isEqualTo(400);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_checkpoints WHERE diagram_id = ?", Integer.class, this.diagram))
			.isZero();
	}

	@Test
	void aNameOfTooManyCharactersIsRefused() {
		assertThat(create(editor(), "n".repeat(201)).statusCode()).isEqualTo(400);
	}

	@Test
	void aNameTakenInAnotherCaseIsAConflict() {
		TestSession editor = editor();
		assertThat(create(editor, "Release").statusCode()).isEqualTo(201);
		HttpResponse<String> taken = create(editor, "RELEASE");
		assertThat(taken.statusCode()).isEqualTo(409);
		assertThat(body(taken).path("type").asString()).isEqualTo("urn:oea:problem:name-taken");
	}

	@Test
	void theThousandthCheckpointIsAcceptedAndTheNextOneRefused() {
		this.jdbc.update("""
				INSERT INTO diagram_checkpoints (id, diagram_id, name, operation_seq, created_by, created_at)
				SELECT gen_random_uuid(), ?, 'c' || g, 0, (SELECT min(id) FROM persons), now() FROM generate_series(1, 999) g""",
				this.diagram);
		TestSession editor = editor();
		assertThat(create(editor, "last").statusCode()).isEqualTo(201);
		HttpResponse<String> over = create(editor, "one more");
		assertThat(over.statusCode()).isEqualTo(422);
		assertThat(body(over).path("type").asString()).isEqualTo("urn:oea:problem:limit-reached");
	}

	@Test
	void aReaderCannotNameAndReadsTheList() {
		TestSession reader = viewer();
		assertThat(create(reader, "x").statusCode()).isEqualTo(403);
		assertThat(http(reader, "GET", "/diagrams/" + this.diagram + "/checkpoints", null, null).statusCode()).isEqualTo(200);
	}

	@Test
	void theLocalSystemAdminCannotName() {
		assertThat(create(this.principals.systemAdmin(), "x").statusCode()).isEqualTo(403);
	}

	@Test
	void aDeletedDiagramHasNoCheckpoints() {
		this.jdbc.update("UPDATE diagrams SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?", this.diagram);
		assertThat(create(editor(), "x").statusCode()).isEqualTo(404);
	}

	@Test
	void renameNeedsTheVersionAndKeepsItWithTheSameName() {
		TestSession editor = editor();
		UUID id = checkpointOf(editor, "Before");
		String path = "/diagrams/" + this.diagram + "/checkpoints/" + id;
		assertThat(http(editor, "PATCH", path, "{\"name\":\"After\"}", null).statusCode()).isEqualTo(428);
		assertThat(http(editor, "PATCH", path, "{\"name\":\"After\"}", "\"7\"").statusCode()).isEqualTo(412);
		HttpResponse<String> same = http(editor, "PATCH", path, "{\"name\":\"Before\"}", "\"1\"");
		assertThat(same.statusCode()).isEqualTo(200);
		assertThat(body(same).path("version").asInt()).isEqualTo(1);
		assertThat(auditCount("diagram.checkpoint-renamed")).isZero();
		HttpResponse<String> renamed = http(editor, "PATCH", path, "{\"name\":\"After\"}", "\"1\"");
		assertThat(renamed.statusCode()).isEqualTo(200);
		assertThat(body(renamed).path("version").asInt()).isEqualTo(2);
		assertThat(auditCount("diagram.checkpoint-renamed")).isEqualTo(1);
		assertThat(http(editor, "PATCH", path, "{\"name\":\"" + "n".repeat(201) + "\"}", "\"2\"").statusCode()).isEqualTo(400);
	}

	@Test
	void aCheckpointOfAnotherDiagramIsUnknown() {
		TestSession editor = editor();
		UUID id = checkpointOf(editor, "Before");
		UUID other = CollaborationFixtures.diagram(this.jdbc);
		assertThat(http(editor, "PATCH", "/diagrams/" + other + "/checkpoints/" + id, "{\"name\":\"x\"}", "\"1\"")
			.statusCode()).isEqualTo(404);
	}

	// ---- comparison and restore

	@Test
	void aRestoreResetsWhatWasDoneThroughTheDiagram() {
		TestSession editor = editor();
		UUID shape = shape("Billing");
		UUID removed = shape("Ledger");
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":300}");
		send(client, 2, "{\"kind\":\"shape.remove\",\"target\":\"" + removed + "\"}");
		UUID note = UUID.randomUUID();
		send(client, 3, "{\"kind\":\"note.add\",\"target\":\"" + note
				+ "\",\"text\":\"Check\",\"x\":1,\"y\":2,\"width\":160,\"height\":80}");

		HttpResponse<String> comparison = http(editor, "GET",
				"/diagrams/" + this.diagram + "/comparison?checkpointId=" + checkpoint, null, null);
		assertThat(comparison.statusCode()).isEqualTo(200);
		assertThat(body(comparison).path("differenceCount").asInt()).isEqualTo(3);

		String request = "{\"checkpointId\":\"" + checkpoint + "\"}";
		HttpResponse<String> preview = http(editor, "POST", "/diagrams/" + this.diagram + "/restore-state/preview", request, null);
		assertThat(preview.statusCode()).isEqualTo(200);
		JsonNode previewBody = body(preview);
		assertThat(previewBody.path("operationCount").asInt()).isEqualTo(3);
		String restoreBody = "{\"checkpointId\":\"" + checkpoint + "\",\"previewDigest\":\""
				+ previewBody.path("previewDigest").asString() + "\"}";
		String version = "\"" + previewBody.path("diagramVersion").asLong() + "\"";
		HttpResponse<String> restored = http(editor, "POST", "/diagrams/" + this.diagram + "/restore-state", restoreBody, version);
		assertThat(restored.statusCode()).as(restored.body()).isEqualTo(200);
		assertThat(x(shape)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, removed)).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_notes WHERE id = ?", Integer.class, note)).isZero();
		assertThat(auditCount("diagram.state-restored")).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_restores WHERE diagram_id = ?", Integer.class, this.diagram))
			.isEqualTo(1);
		assertThat(body(http(editor, "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId=" + checkpoint, null, null))
			.path("differenceCount")
			.asInt()).isZero();
	}


	// ---- entities

	private String name(int entity) {
		return this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, entity);
	}

	private boolean deleted(int entity) {
		return this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class, entity);
	}

	private int entityOf(UUID shape) {
		return this.jdbc.queryForObject("SELECT entity_id FROM diagram_shapes WHERE id = ?", Integer.class, shape);
	}

	private JsonNode preview(TestSession session, UUID checkpoint) {
		HttpResponse<String> response = http(session, "POST", "/diagrams/" + this.diagram + "/restore-state/preview",
				"{\"checkpointId\":\"" + checkpoint + "\"}", null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return body(response);
	}

	private HttpResponse<String> restore(TestSession session, UUID checkpoint, JsonNode preview, String ifMatch) {
		return http(session, "POST", "/diagrams/" + this.diagram + "/restore-state",
				"{\"checkpointId\":\"" + checkpoint + "\",\"previewDigest\":\"" + preview.path("previewDigest").asString() + "\"}",
				(ifMatch != null) ? ifMatch : "\"" + preview.path("diagramVersion").asLong() + "\"");
	}

	private long operations() {
		return this.jdbc.queryForObject("SELECT count(*) FROM diagram_operations WHERE diagram_id = ?", Long.class, this.diagram);
	}

	@Test
	void aRenameThroughTheDiagramIsResetAndOneElsewhereAfterwardsIsSkipped() {
		TestSession editor = editor();
		UUID shape = shape("Billing");
		int entity = entityOf(shape);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"entity.set\",\"target\":\"" + entity + "\",\"attribute\":\"name\",\"value\":\"Invoicing\"}");
		JsonNode plan = preview(editor, checkpoint);
		assertThat(plan.path("attributes")).hasSize(1);
		assertThat(restore(editor, checkpoint, plan, null).statusCode()).isEqualTo(200);
		assertThat(name(entity)).isEqualTo("Billing");

		// changed elsewhere afterwards: skipped and kept
		this.clock.advance(java.time.Duration.ofSeconds(2));
		send(client, 2, "{\"kind\":\"entity.set\",\"target\":\"" + entity + "\",\"attribute\":\"name\",\"value\":\"Accounting\"}");
		UUID second = checkpointOf(editor, "Between");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		send(client, 3, "{\"kind\":\"entity.set\",\"target\":\"" + entity + "\",\"attribute\":\"name\",\"value\":\"Ledger\"}");
		this.jdbc.update("UPDATE entities SET name = 'Elsewhere', version = version + 1 WHERE id = ?", entity);
		JsonNode skippedPlan = preview(editor, second);
		assertThat(skippedPlan.path("skipped").get(0).path("reason").asString()).isEqualTo("changed-elsewhere");
		assertThat(skippedPlan.path("operationCount").asInt()).isZero();
	}

	@Test
	void anEntityCreatedThroughTheDiagramIsDeletedAndOneDeletedThroughItRestored() {
		TestSession editor = editor();
		UUID kept = shape("Kept");
		int keptEntity = entityOf(kept);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		UUID key = UUID.randomUUID();
		client.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[{\"kind\":\"entity.create\",\"target\":\"" + key
				+ "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\"" + this.metatype
				+ "\",\"name\":\"Fresh\"},{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"newEntityKey\":\""
				+ key + "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}]}");
		assertThat(client.next("ack")).isNotNull();
		this.clock.advance(java.time.Duration.ofSeconds(2));
		send(client, 2, "{\"kind\":\"entity.delete\",\"target\":\"" + keptEntity + "\"}");
		int fresh = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = 'Fresh' ORDER BY id DESC LIMIT 1", Integer.class);
		assertThat(deleted(keptEntity)).isTrue();

		JsonNode plan = preview(editor, checkpoint);
		assertThat(plan.path("deletions")).hasSize(1);
		assertThat(plan.path("restorations")).hasSize(1);
		HttpResponse<String> done = restore(editor, checkpoint, plan, null);
		assertThat(done.statusCode()).as(done.body()).isEqualTo(200);
		assertThat(deleted(keptEntity)).isFalse();
		assertThat(deleted(fresh)).isTrue();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, kept)).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type IN ('entity.deleted', 'entity.undeleted')
				AND details ->> 'reason' = 'diagram-restore'""", Integer.class)).isGreaterThanOrEqualTo(2);
		HttpResponse<String> after = http(editor, "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId=" + checkpoint, null, null);
		assertThat(body(after).path("differenceCount").asInt()).as(after.body()).isZero();
	}

	@Test
	void anEntityDeletedElsewhereStaysDeleted() {
		TestSession editor = editor();
		UUID shape = shape("Kept");
		int entity = entityOf(shape);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"entity.delete\",\"target\":\"" + entity + "\"}");
		// undeleted and deleted again outside the diagram: the deletion of the log is no longer the current one
		this.jdbc.update("UPDATE entities SET deleted_at = deleted_at + interval '1 minute' WHERE id = ?", entity);
		JsonNode plan = preview(editor, checkpoint);
		assertThat(plan.path("restorations")).isEmpty();
		assertThat(plan.path("skipped").get(0).path("reason").asString()).isEqualTo("deleted-elsewhere");
	}

	@Test
	void aCreationUsedElsewhereIsSkipped() {
		TestSession editor = editor();
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		UUID key = UUID.randomUUID();
		client.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[{\"kind\":\"entity.create\",\"target\":\"" + key
				+ "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\"" + this.metatype
				+ "\",\"name\":\"Shared\"},{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"newEntityKey\":\""
				+ key + "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}]}");
		client.next("ack");
		int shared = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = 'Shared' ORDER BY id DESC LIMIT 1", Integer.class);
		UUID other = CollaborationFixtures.diagram(this.jdbc);
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (?, ?, ?, 0, 0, 100, 40, 0)""", UUID.randomUUID(), other, shared);
		JsonNode plan = preview(editor, checkpoint);
		assertThat(plan.path("deletions")).isEmpty();
		assertThat(plan.path("skipped").get(0).path("reason").asString()).isEqualTo("used-elsewhere");
	}

	@Test
	void aWriterWithoutDeleteAndRestorePermissionGetsThemAsSkippedItems() {
		TestSession editor = editor();
		TestSession writer = current(this.principals.personWithIdpRole("integration-writer"));
		UUID kept = shape("Kept");
		int keptEntity = entityOf(kept);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		UUID key = UUID.randomUUID();
		client.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[{\"kind\":\"entity.create\",\"target\":\"" + key
				+ "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\"" + this.metatype
				+ "\",\"name\":\"Fresh\"},{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"newEntityKey\":\""
				+ key + "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}]}");
		assertThat(client.next("ack")).isNotNull();
		this.clock.advance(java.time.Duration.ofSeconds(2));
		send(client, 2, "{\"kind\":\"entity.delete\",\"target\":\"" + keptEntity + "\"}");

		JsonNode plan = preview(writer, checkpoint);
		assertThat(plan.path("deletions")).isEmpty();
		assertThat(plan.path("restorations")).isEmpty();
		java.util.Set<String> reasons = new java.util.HashSet<>();
		plan.path("skipped").forEach((item) -> reasons.add(item.path("reason").asString()));
		assertThat(reasons).contains("forbidden-delete", "forbidden-restore");
		// the holder of both permissions gets the two changes planned instead
		JsonNode full = preview(editor, checkpoint);
		assertThat(full.path("deletions")).hasSize(1);
		assertThat(full.path("restorations")).hasSize(1);
	}

	@Test
	void aShapeRemovedAndAnotherMovedThroughASaveAreReconstructedAndRestoredAndTheVersionsAreClosed() {
		TestSession editor = editor();
		UUID gone = shape("Gone");
		UUID moved = shape("Moved");
		int movedEntity = entityOf(moved);
		UUID checkpoint = checkpointOf(editor, "Before");
		JsonNode view = body(http(editor, "GET", "/views/diagrams/" + this.diagram, null, null));
		HttpResponse<String> saved = http(editor, "PUT", "/views/diagrams/" + this.diagram,
				"{\"shapes\":[{\"id\":\"" + moved + "\",\"entityId\":" + movedEntity + ",\"x\":70,\"y\":30,\"width\":100,\"height\":40}]}",
				"\"" + view.path("diagram").path("version").asInt() + "\"");
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		HttpResponse<String> comparison = http(editor, "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId=" + checkpoint, null, null);
		assertThat(body(comparison).path("shapes")).as(comparison.body()).hasSize(2);

		JsonNode plan = preview(editor, checkpoint);
		HttpResponse<String> done = restore(editor, checkpoint, plan, null);
		assertThat(done.statusCode()).as(done.body()).isEqualTo(200);
		assertThat(x(moved)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, gone)).isEqualTo(1);
		HttpResponse<String> after = http(editor, "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId=" + checkpoint, null, null);
		assertThat(body(after).path("differenceCount").asInt()).as(after.body()).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_versions WHERE diagram_id = ? AND close_reason = 'restore'",
				Integer.class, this.diagram)).isPositive();
		// the version of the save stays, closed by the restore, and the restore forms a version of its own after it
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_versions WHERE diagram_id = ?", Integer.class, this.diagram))
			.isGreaterThanOrEqualTo(2);
	}

	// ---- the skip reasons of the planner: each item is named, the rest of the restore is applied

	private static java.util.List<String> reasons(JsonNode plan) {
		java.util.List<String> reasons = new java.util.ArrayList<>();
		plan.path("skipped").forEach((item) -> reasons.add(item.path("reason").asString()));
		return reasons;
	}

	/** A state with a rename through the diagram and a moved shape; returns the shape of the move. */
	private record Renamed(UUID checkpoint, int entity, UUID moved) {
	}

	private Renamed renamedAndMoved(TestSession editor, String attributeJson) {
		UUID target = shape("Target");
		UUID moved = shape("Mover");
		int entity = entityOf(target);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"entity.set\",\"target\":\"" + entity + "\"," + attributeJson + "}");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		send(client, 2, "{\"kind\":\"shape.set\",\"target\":\"" + moved + "\",\"x\":300}");
		return new Renamed(checkpoint, entity, moved);
	}

	@Test
	void aPropertyThePersonMayNotWriteIsSkippedAsForbiddenPropertyAndTheMoveIsRestored() {
		TestSession editor = editor();
		TestSession writer = current(this.principals.personWithIdpRole("integration-writer"));
		UUID property = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), 'string', 'role-restricted') RETURNING id""", UUID.class,
				"Secret " + UUID.randomUUID(), UUID.randomUUID().toString());
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization')""", this.metatype, property);
		this.jdbc.update("INSERT INTO property_visibility_roles VALUES (?, 'enterprise-architect', 'read'), (?, 'enterprise-architect', 'write')",
				property, property);
		Renamed state = renamedAndMoved(editor, "\"attribute\":\"value:" + property + "\",\"value\":\"secret\"");
		JsonNode plan = preview(writer, state.checkpoint());
		assertThat(reasons(plan)).containsExactly("forbidden-property");
		assertThat(plan.path("operationCount").asInt()).isOne();
		assertThat(restore(writer, state.checkpoint(), plan, null).statusCode()).isEqualTo(200);
		assertThat(x(state.moved())).isZero();
		assertThat(this.jdbc.queryForObject("SELECT value_text FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?",
				String.class, state.entity(), property)).isEqualTo("secret");
	}

	@Test
	void anImportedEntityIsSkippedAsReadOnlyAndTheMoveIsRestored() {
		TestSession editor = editor();
		Renamed state = renamedAndMoved(editor, "\"attribute\":\"name\",\"value\":\"Renamed\"");
		this.jdbc.update("UPDATE entities SET source_package_id = 'pkg', source_package_version = '1', source_package_name = 'Package' WHERE id = ?",
				state.entity());
		JsonNode plan = preview(editor, state.checkpoint());
		assertThat(reasons(plan)).containsExactly("read-only");
		assertThat(plan.path("operationCount").asInt()).isOne();
		assertThat(restore(editor, state.checkpoint(), plan, null).statusCode()).isEqualTo(200);
		assertThat(x(state.moved())).isZero();
		assertThat(name(state.entity())).isEqualTo("Renamed");
	}

	@Test
	void anEntityWithAnOpenIssueIsSkippedAsBlockedAndTheMoveIsRestored() {
		TestSession editor = editor();
		Renamed state = renamedAndMoved(editor, "\"attribute\":\"name\",\"value\":\"Renamed\"");
		UUID solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by)
				VALUES (gen_random_uuid(), 'Solution ' || gen_random_uuid(), (SELECT min(id) FROM persons), (SELECT min(id) FROM persons))
				RETURNING id""", UUID.class);
		UUID mandatory = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), 'string') RETURNING id""", UUID.class, "Owner " + solution, "owner" + solution);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'mandatory', DATE '2026-01-01', 'organization')""", this.metatype, mandatory);
		this.jdbc.update("""
				INSERT INTO solution_open_issues (id, solution_id, entity_id, field, property_def_id, kind)
				VALUES (gen_random_uuid(), ?, ?, 'owner', ?, 'mandatory-missing')""", solution, state.entity(), mandatory);
		JsonNode plan = preview(editor, state.checkpoint());
		assertThat(reasons(plan)).containsExactly("blocked");
		assertThat(plan.path("operationCount").asInt()).isOne();
		assertThat(restore(editor, state.checkpoint(), plan, null).statusCode()).isEqualTo(200);
		assertThat(x(state.moved())).isZero();
		assertThat(name(state.entity())).isEqualTo("Renamed");
	}

	@Test
	void aShapeOfATypeTheViewpointNoLongerAllowsIsSkippedTogetherWithItsEdge() {
		TestSession editor = editor();
		UUID mover = shape("Mover");
		UUID kept = shape("Kept");
		UUID goneType = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES (?::uuid, ?, 'GN') RETURNING id""", UUID.class, INSTANCE,
				"Gone " + UUID.randomUUID());
		this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) SELECT viewpoint_id, ? FROM diagrams WHERE id = ?",
				goneType, this.diagram);
		int goneEntity = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Gone', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, goneType);
		UUID gone = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (?, ?, ?, 0, 0, 100, 40, 5)""", gone, this.diagram, goneEntity);
		UUID connectionType = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES (?::uuid, ?, true) RETURNING id""", UUID.class, INSTANCE,
				"Flow " + UUID.randomUUID());
		this.jdbc.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) SELECT viewpoint_id, ? FROM diagrams WHERE id = ?",
				connectionType, this.diagram);
		int connection = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Flow', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, connectionType);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", connection,
				goneEntity, entityOf(kept));
		this.jdbc.update("""
				INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
				VALUES (?, ?, ?, ?, ?, 'straight')""", UUID.randomUUID(), this.diagram, connection, gone, kept);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"shape.remove\",\"target\":\"" + gone + "\"}");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		send(client, 2, "{\"kind\":\"shape.set\",\"target\":\"" + mover + "\",\"x\":300}");
		this.jdbc.update("DELETE FROM viewpoint_metatypes WHERE metatype_id = ?", goneType);

		JsonNode plan = preview(editor, checkpoint);
		assertThat(reasons(plan)).containsExactly("not-in-viewpoint");
		// the move only: neither the shape nor the edge that depends on it is planned
		assertThat(plan.path("operationCount").asInt()).isOne();
		assertThat(restore(editor, checkpoint, plan, null).statusCode()).isEqualTo(200);
		assertThat(x(mover)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, gone)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_edges WHERE diagram_id = ?", Integer.class, this.diagram)).isZero();
	}

	// ---- a removed container comes back with what it held, in the order of D4

	@Test
	void aRemovedContainerComesBackWithItsNestedShapesEdgesLinesAndNoteLinksInTheOrderOfTheDesign() {
		TestSession editor = editor();
		int parent = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Container', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, this.metatype);
		int nested = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, parent_entity_id, created_by)
				VALUES (?, 'Nested', ?, (SELECT min(id) FROM persons)) RETURNING id""", Integer.class, this.metatype, parent);
		int elsewhere = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, parent_entity_id, created_by)
				VALUES (?, 'Elsewhere', ?, (SELECT min(id) FROM persons)) RETURNING id""", Integer.class, this.metatype, parent);
		UUID containerShape = UUID.randomUUID();
		UUID nestedShape = UUID.randomUUID();
		UUID elsewhereShape = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (?, ?, ?, 0, 0, 400, 200, 0)""", containerShape, this.diagram, parent);
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order, parent_shape_id)
				VALUES (?, ?, ?, 10, 10, 100, 40, 1, ?)""", nestedShape, this.diagram, nested, containerShape);
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (?, ?, ?, 600, 0, 100, 40, 2)""", elsewhereShape, this.diagram, elsewhere);
		UUID connectionType = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES (?::uuid, ?, true) RETURNING id""", UUID.class, INSTANCE,
				"Flow " + UUID.randomUUID());
		this.jdbc.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) SELECT viewpoint_id, ? FROM diagrams WHERE id = ?",
				connectionType, this.diagram);
		int connection = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Flow', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, connectionType);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", connection,
				nested, elsewhere);
		UUID edge = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
				VALUES (?, ?, ?, ?, ?, 'straight')""", edge, this.diagram, connection, nestedShape, elsewhereShape);
		UUID line = UUID.randomUUID();
		this.jdbc.update("INSERT INTO diagram_hierarchy_lines (id, diagram_id, parent_shape_id, child_shape_id) VALUES (?, ?, ?, ?)", line,
				this.diagram, containerShape, elsewhereShape);
		CollaborationClient client = joinAndWelcome(editor);
		UUID note = UUID.randomUUID();
		send(client, 1, "{\"kind\":\"note.add\",\"target\":\"" + note + "\",\"text\":\"Check\",\"x\":1,\"y\":2,\"width\":160,\"height\":80}");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		send(client, 2, "{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + nestedShape + "\"}");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		UUID checkpoint = checkpointOf(editor, "Before");
		send(client, 3, "{\"kind\":\"shape.remove\",\"target\":\"" + containerShape + "\"}");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id IN (?, ?)", Integer.class, containerShape, nestedShape))
			.isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_edges WHERE id = ?", Integer.class, edge)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_hierarchy_lines WHERE id = ?", Integer.class, line)).isZero();

		JsonNode plan = preview(editor, checkpoint);
		assertThat(plan.path("skipped")).isEmpty();
		long head = this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
		HttpResponse<String> done = restore(editor, checkpoint, plan, null);
		assertThat(done.statusCode()).as(done.body()).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("SELECT parent_shape_id FROM diagram_shapes WHERE id = ?", UUID.class, nestedShape))
			.isEqualTo(containerShape);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_edges WHERE id = ?", Integer.class, edge)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_hierarchy_lines WHERE id = ?", Integer.class, line)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_note_links WHERE note_id = ? AND shape_id = ?", Integer.class, note,
				nestedShape)).isOne();
		// the order of the restore: the container before its child, and both before the edge, the line and the link
		java.util.List<String> order = this.jdbc.queryForList("""
				SELECT kind || ':' || target_id FROM diagram_operations
				WHERE diagram_id = ? AND server_seq > ? AND kind IN ('shape.add', 'edge.add', 'line.add', 'note.link')
				ORDER BY server_seq""", String.class, this.diagram, head);
		assertThat(order).contains("shape.add:" + containerShape, "shape.add:" + nestedShape, "edge.add:" + edge, "line.add:" + line);
		assertThat(order.indexOf("shape.add:" + containerShape)).isLessThan(order.indexOf("shape.add:" + nestedShape));
		assertThat(order.indexOf("shape.add:" + nestedShape)).isLessThan(order.indexOf("edge.add:" + edge));
		assertThat(order.indexOf("shape.add:" + containerShape)).isLessThan(order.indexOf("line.add:" + line));
		assertThat(order.stream().filter((entry) -> entry.startsWith("note.link")).count()).isOne();
		assertThat(order.indexOf("shape.add:" + nestedShape)).isLessThan(order.indexOf(order.stream().filter((entry) -> entry.startsWith("note.link")).findFirst().get()));
	}

	// ---- a creation used elsewhere is skipped for each reference of the design

	@ParameterizedTest
	@ValueSource(strings = { "connection", "child", "edge", "reference", "solution", "version" })
	void aCreationUsedElsewhereIsSkippedForEachReferenceOfTheDesign(String reference) {
		TestSession editor = editor();
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		UUID key = UUID.randomUUID();
		client.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[{\"kind\":\"entity.create\",\"target\":\"" + key
				+ "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\"" + this.metatype
				+ "\",\"name\":\"Shared\"},{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"newEntityKey\":\""
				+ key + "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}]}");
		assertThat(client.next("ack")).isNotNull();
		int shared = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = 'Shared' ORDER BY id DESC LIMIT 1", Integer.class);
		int other = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Other', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, this.metatype);
		switch (reference) {
			case "connection" -> {
				int connection = this.jdbc.queryForObject("""
						INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Link', (SELECT min(id) FROM persons)) RETURNING id""",
						Integer.class, this.metatype);
				this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", connection,
						shared, other);
			}
			case "child" -> this.jdbc.update("UPDATE entities SET parent_entity_id = ? WHERE id = ?", shared, other);
			case "edge" -> {
				UUID elsewhere = CollaborationFixtures.diagram(this.jdbc);
				UUID first = UUID.randomUUID();
				UUID second = UUID.randomUUID();
				for (UUID shape : new UUID[] { first, second }) {
					this.jdbc.update("""
							INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
							VALUES (?, ?, ?, 0, 0, 100, 40, 0)""", shape, elsewhere, other);
				}
				this.jdbc.update("""
						INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
						VALUES (?, ?, ?, ?, ?, 'straight')""", UUID.randomUUID(), elsewhere, shared, first, second);
			}
			case "reference" -> {
				UUID property = this.jdbc.queryForObject("""
						INSERT INTO property_definitions (name, sql_column_name, data_type, ref_metatype_id)
						VALUES (?, 'p_' || substr(md5(?), 1, 12), 'reference', ?) RETURNING id""", UUID.class,
						"Ref " + UUID.randomUUID(), UUID.randomUUID().toString(), this.metatype);
				this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_ref) VALUES (?, ?, ?)", other, property,
						shared);
			}
			case "solution" -> {
				UUID solution = this.jdbc.queryForObject("""
						INSERT INTO solutions (id, name, owner_id, created_by)
						VALUES (gen_random_uuid(), 'Solution ' || gen_random_uuid(), (SELECT min(id) FROM persons), (SELECT min(id) FROM persons))
						RETURNING id""", UUID.class);
				this.jdbc.update("""
						INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by)
						VALUES (gen_random_uuid(), ?, 'modified', ?, (SELECT min(id) FROM persons))""", solution, shared);
			}
			default -> this.jdbc.update("UPDATE entities SET version = version + 1 WHERE id = ?", shared);
		}
		JsonNode plan = preview(editor, checkpoint);
		assertThat(plan.path("deletions")).as(reference).isEmpty();
		assertThat(reasons(plan)).as(reference).contains("used-elsewhere");
	}

	// ---- the threads of a removed and of a re-added shape

	@Test
	void aRestoreDetachesTheThreadOfAShapeItRemovesAndAttachesItAgainWhenItAddsTheShapeAgain() {
		TestSession editor = editor();
		TestSession reader = viewer();
		int entity = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Anchored', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, this.metatype);
		CollaborationClient client = joinAndWelcome(editor);
		UUID without = checkpointOf(editor, "Without");
		UUID shape = UUID.randomUUID();
		send(client, 1, "{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"entityId\":" + entity
				+ ",\"x\":100,\"y\":50,\"width\":80,\"height\":40}");
		UUID with = checkpointOf(editor, "With");
		HttpResponse<String> opened = http(reader, "POST", "/diagrams/" + this.diagram + "/threads",
				"{\"anchor\":{\"kind\":\"shape\",\"targetId\":\"" + shape + "\",\"x\":0,\"y\":0},\"text\":\"On shape\",\"mentions\":[]}", null);
		assertThat(opened.statusCode()).as(opened.body()).isEqualTo(201);
		String thread = body(opened).path("id").asString();
		CollaborationClient watcher = join(reader);
		watcher.next("welcome");

		// the restore removes the shape: the thread is detached at the last position of the shape and the watcher is told
		JsonNode toWithout = preview(editor, without);
		assertThat(restore(editor, without, toWithout, null).statusCode()).isEqualTo(200);
		JsonNode detached = body(http(reader, "GET", "/diagrams/" + this.diagram + "/threads/" + thread, null, null));
		assertThat(detached.path("detached").asBoolean()).isTrue();
		assertThat(detached.path("anchor").path("x").asDouble()).isEqualTo(180.0);
		assertThat(detached.path("anchor").path("y").asDouble()).isEqualTo(50.0);
		JsonNode told = watcher.next("thread");
		assertThat(told.path("thread").path("id").asString()).isEqualTo(thread);
		assertThat(told.path("thread").path("detached").asBoolean()).isTrue();

		// the restore adds the shape again: the thread is attached again and the watcher is told
		this.clock.advance(java.time.Duration.ofSeconds(2));
		JsonNode toWith = preview(editor, with);
		assertThat(restore(editor, with, toWith, null).statusCode()).isEqualTo(200);
		assertThat(body(http(reader, "GET", "/diagrams/" + this.diagram + "/threads/" + thread, null, null)).path("detached").asBoolean())
			.isFalse();
	}

	// ---- a service account is another kind of principal than the system admin account

	@Test
	void aServiceAccountWithEditPermissionGets403ForEveryWriteOfCheckpointsAndRestores() throws Exception {
		TestSession editor = editor();
		UUID checkpoint = checkpointOf(editor, "Existing");
		TestSession admin = this.principals.personWithIdpRole("system-admin");
		this.jdbc.update("UPDATE sessions SET authenticated_at = now() WHERE id = ?", admin.sessionId());
		HttpResponse<String> created = http(admin, "POST", "/admin/service-accounts",
				"{\"name\":\"checkpoints-" + UUID.randomUUID().toString().substring(0, 8) + "\",\"roles\":[\"integration-writer\"]}", null);
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		JsonNode account = body(created);
		String basic = "Basic " + java.util.Base64.getEncoder()
			.encodeToString((account.path("id").asString() + ":" + account.path("clientSecret").asString())
				.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		HttpResponse<String> token = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1/oauth2/token"))
			.header("Authorization", basic)
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials"))
			.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(token.statusCode()).as(token.body()).isEqualTo(200);
		String bearer = body(token).path("access_token").asString();
		JsonNode plan = preview(editor, checkpoint);
		String[][] calls = { { "POST", "/diagrams/" + this.diagram + "/checkpoints", "{\"name\":\"By a service\"}", null },
				{ "PATCH", "/diagrams/" + this.diagram + "/checkpoints/" + checkpoint, "{\"name\":\"Renamed by a service\"}", "\"1\"" },
				{ "POST", "/diagrams/" + this.diagram + "/restore-state/preview", "{\"checkpointId\":\"" + checkpoint + "\"}", null },
				{ "POST", "/diagrams/" + this.diagram + "/restore-state", "{\"checkpointId\":\"" + checkpoint + "\",\"previewDigest\":\""
						+ plan.path("previewDigest").asString() + "\"}", "\"" + plan.path("diagramVersion").asLong() + "\"" } };
		for (String[] call : calls) {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + call[1]))
				.header("Authorization", "Bearer " + bearer)
				.header("Content-Type", "application/json")
				.method(call[0], HttpRequest.BodyPublishers.ofString(call[2]));
			if (call[3] != null) {
				builder.header("If-Match", call[3]);
			}
			assertThat(HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString()).statusCode()).as(call[0] + " " + call[1]).isEqualTo(403);
		}
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_checkpoints WHERE diagram_id = ?", Integer.class, this.diagram)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT name FROM diagram_checkpoints WHERE id = ?", String.class, checkpoint)).isEqualTo("Existing");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_restores WHERE diagram_id = ?", Integer.class, this.diagram)).isZero();
	}

	// ---- the operation log of saveDiagramView is complete (design D7)

	private HttpResponse<String> save(TestSession session, String body) {
		JsonNode view = body(http(session, "GET", "/views/diagrams/" + this.diagram, null, null));
		return http(session, "PUT", "/views/diagrams/" + this.diagram, body, "\"" + view.path("diagram").path("version").asInt() + "\"");
	}

	private static String shapeJson(UUID id, int entity, int x, int y, UUID parent) {
		return "{\"id\":\"" + id + "\",\"entityId\":" + entity + ",\"x\":" + x + ",\"y\":" + y + ",\"width\":100,\"height\":40"
				+ ((parent == null) ? "" : ",\"parentShapeId\":\"" + parent + "\"") + "}";
	}

	/** The version header an entity written through the API has from its creation. */
	private void versionOne(int entity) {
		this.jdbc.update("""
				INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at)
				VALUES (?, 1, (SELECT min(id) FROM persons), now())""", entity);
	}

	private JsonNode oldValue(String kind, String target) {
		return JSON.readTree(this.jdbc.queryForObject("""
				SELECT old_value::text FROM diagram_operations WHERE diagram_id = ? AND kind = ? AND target_id = ?
				ORDER BY server_seq DESC LIMIT 1""", String.class, this.diagram, kind, target));
	}

	@Test
	void aSaveThatRemovesAContainerLogsTheOldStateOfItAndOfItsNestedShapeAndTheNoteLinks() {
		TestSession editor = editor();
		UUID container = shape("Container");
		UUID nested = shape("Nested");
		this.jdbc.update("UPDATE diagram_shapes SET parent_shape_id = ?, x_pt = 10, y_pt = 20 WHERE id = ?", container, nested);
		this.jdbc.update("UPDATE diagram_shapes SET width_pt = 400, height_pt = 200 WHERE id = ?", container);
		CollaborationClient client = joinAndWelcome(editor);
		UUID note = UUID.randomUUID();
		send(client, 1, "{\"kind\":\"note.add\",\"target\":\"" + note + "\",\"text\":\"Check\",\"x\":1,\"y\":2,\"width\":160,\"height\":80}");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		send(client, 2, "{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + nested + "\"}");
		int containerEntity = entityOf(container);
		int nestedEntity = entityOf(nested);
		HttpResponse<String> saved = save(editor, "{\"shapes\":[]}");
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		JsonNode removedContainer = oldValue("shape.remove", container.toString());
		assertThat(removedContainer.path("entityId").asInt()).isEqualTo(containerEntity);
		assertThat(removedContainer.path("width").asInt()).isEqualTo(400);
		assertThat(removedContainer.path("height").asInt()).isEqualTo(200);
		assertThat(removedContainer.has("cascade")).isTrue();
		JsonNode removedNested = oldValue("shape.remove", nested.toString());
		assertThat(removedNested.path("entityId").asInt()).isEqualTo(nestedEntity);
		assertThat(removedNested.path("x").asInt()).isEqualTo(10);
		assertThat(removedNested.path("y").asInt()).isEqualTo(20);
		assertThat(removedNested.path("parentShapeId").asString()).isEqualTo(container.toString());
		assertThat(removedNested.path("cascade").path("noteLinks")).hasSize(1);
		assertThat(removedNested.path("cascade").path("noteLinks").get(0).path("noteId").asString()).isEqualTo(note.toString());
	}

	@Test
	void aSaveThatRemovesAnEdgeLogsItsOldState() {
		TestSession editor = editor();
		UUID source = shape("Source");
		UUID target = shape("Target");
		int connection = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Link', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, this.metatype);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", connection,
				entityOf(source), entityOf(target));
		UUID edge = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
				VALUES (?, ?, ?, ?, ?, 'straight')""", edge, this.diagram, connection, source, target);
		HttpResponse<String> saved = save(editor, "{\"shapes\":[" + shapeJson(source, entityOf(source), 0, 0, null) + ","
				+ shapeJson(target, entityOf(target), 300, 0, null) + "],\"edges\":[]}");
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		JsonNode removed = oldValue("edge.remove", edge.toString());
		assertThat(removed.path("connectionId").asInt()).isEqualTo(connection);
		assertThat(removed.path("sourceShapeId").asString()).isEqualTo(source.toString());
		assertThat(removed.path("targetShapeId").asString()).isEqualTo(target.toString());
		assertThat(removed.has("points")).isTrue();
	}

	@Test
	void aSaveThatChangesAnEntityLogsTheOldNameAndTheOldDescription() {
		TestSession editor = editor();
		UUID shape = shape("Billing");
		int entity = entityOf(shape);
		this.jdbc.update("UPDATE entities SET description = 'Old text' WHERE id = ?", entity);
		versionOne(entity);
		HttpResponse<String> saved = save(editor, "{\"shapes\":[" + shapeJson(shape, entity, 0, 0, null) + "],\"entityUpdates\":[{\"entityId\":"
				+ entity + ",\"expectedVersion\":1,\"name\":\"Invoicing\",\"description\":\"New text\"}]}");
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("""
				SELECT old_value::text FROM diagram_operations WHERE diagram_id = ? AND kind = 'entity.set' AND target_id = ? AND attribute = 'name'""",
				String.class, this.diagram, Integer.toString(entity))).isEqualTo("\"Billing\"");
		assertThat(this.jdbc.queryForObject("""
				SELECT old_value::text FROM diagram_operations WHERE diagram_id = ? AND kind = 'entity.set' AND target_id = ? AND attribute = 'description'""",
				String.class, this.diagram, Integer.toString(entity))).isEqualTo("\"Old text\"");
	}

	@Test
	void aSaveThatChangesTheParentOfAnEntityLogsTheOldParent() {
		TestSession editor = editor();
		UUID first = shape("First parent");
		UUID second = shape("Second parent");
		UUID child = shape("Child");
		int childEntity = entityOf(child);
		this.jdbc.update("UPDATE entities SET parent_entity_id = ? WHERE id = ?", entityOf(first), childEntity);
		versionOne(childEntity);
		HttpResponse<String> saved = save(editor, "{\"shapes\":[" + shapeJson(first, entityOf(first), 0, 0, null) + ","
				+ shapeJson(second, entityOf(second), 300, 0, null) + "," + shapeJson(child, childEntity, 600, 0, null)
				+ "],\"parentChanges\":[{\"entityId\":" + childEntity + ",\"expectedVersion\":1,\"parentEntityId\":" + entityOf(second) + "}]}");
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("""
				SELECT old_value::text FROM diagram_operations WHERE diagram_id = ? AND kind = 'entity.parent' AND target_id = ?""",
				String.class, this.diagram, Integer.toString(childEntity))).isEqualTo(Integer.toString(entityOf(first)));
	}

	@Test
	void aSaveThatAddsAndRemovesAHierarchyLineLogsBoth() {
		TestSession editor = editor();
		UUID parent = shape("Parent");
		UUID child = shape("Child");
		this.jdbc.update("UPDATE entities SET parent_entity_id = ? WHERE id = ?", entityOf(parent), entityOf(child));
		UUID line = UUID.randomUUID();
		String shapes = shapeJson(parent, entityOf(parent), 0, 0, null) + "," + shapeJson(child, entityOf(child), 300, 0, null);
		HttpResponse<String> added = save(editor, "{\"shapes\":[" + shapes + "],\"hierarchyLines\":[{\"id\":\"" + line
				+ "\",\"parentShapeId\":\"" + parent + "\",\"childShapeId\":\"" + child + "\"}]}");
		assertThat(added.statusCode()).as(added.body()).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("SELECT new_value::text FROM diagram_operations WHERE diagram_id = ? AND kind = 'line.add' AND target_id = ?",
				String.class, this.diagram, line.toString())).contains(parent.toString()).contains(child.toString());
		HttpResponse<String> removed = save(editor, "{\"shapes\":[" + shapes + "],\"hierarchyLines\":[]}");
		assertThat(removed.statusCode()).as(removed.body()).isEqualTo(200);
		JsonNode old = oldValue("line.remove", line.toString());
		assertThat(old.path("parentShapeId").asString()).isEqualTo(parent.toString());
		assertThat(old.path("childShapeId").asString()).isEqualTo(child.toString());
	}

	@Test
	void aSaveThatDeletesAnNConnectionLogsTheTimeOfTheSoftDeletion() {
		TestSession editor = editor();
		UUID source = shape("Source");
		UUID target = shape("Target");
		int first = entityOf(source);
		int second = entityOf(target);
		UUID flow = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES (?::uuid, ?, true) RETURNING id""", UUID.class, INSTANCE,
				"Flow " + UUID.randomUUID());
		this.jdbc.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) SELECT viewpoint_id, ? FROM diagrams WHERE id = ?",
				flow, this.diagram);
		int connection = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Link', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, flow);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", connection, first,
				second);
		int further = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Further', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, flow);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", further, connection,
				second);
		versionOne(further);
		UUID edge = UUID.randomUUID();
		HttpResponse<String> saved = save(editor, "{\"shapes\":[" + shapeJson(source, first, 0, 0, null) + "," + shapeJson(target, second, 300, 0, null)
				+ "],\"edges\":[{\"id\":\"" + edge + "\",\"connectionId\":" + connection + ",\"sourceShapeId\":\"" + source
				+ "\",\"targetShapeId\":\"" + target + "\",\"points\":[],\"routing\":\"straight\"}],\"removedConnections\":[{\"connectionId\":" + further
				+ ",\"expectedVersion\":1}]}");
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		JsonNode old = oldValue("entity.delete", Integer.toString(further));
		assertThat(java.time.Instant.parse(old.path("deletedAt").asString()))
			.isEqualTo(this.jdbc.queryForObject("SELECT deleted_at FROM entities WHERE id = ?", java.sql.Timestamp.class, further).toInstant());
	}

	@Test
	void aDeletionThroughTheSessionLogsTheTimeOfTheSoftDeletion() {
		TestSession editor = editor();
		UUID shape = shape("Doomed");
		int entity = entityOf(shape);
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"entity.delete\",\"target\":\"" + entity + "\"}");
		JsonNode old = oldValue("entity.delete", Integer.toString(entity));
		assertThat(java.time.Instant.parse(old.path("deletedAt").asString()))
			.isEqualTo(this.jdbc.queryForObject("SELECT deleted_at FROM entities WHERE id = ?", java.sql.Timestamp.class, entity).toInstant());
	}

	// ---- the rules of the restore endpoints

	@Test
	void theRestoreNeedsTheVersionAndRefusesAStaleOneAndAChangedPlanWithoutChange() {
		TestSession editor = editor();
		UUID shape = shape("Billing");
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":300}");
		JsonNode plan = preview(editor, checkpoint);
		long before = operations();
		String path = "/diagrams/" + this.diagram + "/restore-state";
		String body = "{\"checkpointId\":\"" + checkpoint + "\",\"previewDigest\":\"" + plan.path("previewDigest").asString() + "\"}";
		assertThat(http(editor, "POST", path, body, null).statusCode()).isEqualTo(428);
		assertThat(http(editor, "POST", path, body, "\"" + (plan.path("diagramVersion").asLong() + 5) + "\"").statusCode())
			.isEqualTo(412);
		HttpResponse<String> outdated = http(editor, "POST", path,
				"{\"checkpointId\":\"" + checkpoint + "\",\"previewDigest\":\"stale\"}", "\"" + plan.path("diagramVersion").asLong() + "\"");
		assertThat(outdated.statusCode()).isEqualTo(409);
		assertThat(body(outdated).path("type").asString()).isEqualTo("urn:oea:problem:restore-preview-outdated");
		assertThat(x(shape)).isEqualTo(300);
		assertThat(operations()).isEqualTo(before);
	}

	@Test
	void aReaderTheSystemAdminAndNoStateGetRefusals() {
		TestSession editor = editor();
		UUID checkpoint = checkpointOf(editor, "Before");
		String path = "/diagrams/" + this.diagram + "/restore-state/preview";
		String body = "{\"checkpointId\":\"" + checkpoint + "\"}";
		assertThat(http(viewer(), "POST", path, body, null).statusCode()).isEqualTo(403);
		assertThat(http(this.principals.systemAdmin(), "POST", path, body, null).statusCode()).isEqualTo(403);
		assertThat(http(editor, "POST", path, "{}", null).statusCode()).isEqualTo(400);
		assertThat(http(editor, "POST", path, "{\"checkpointId\":\"" + checkpoint + "\",\"versionId\":1}", null).statusCode())
			.isEqualTo(400);
		assertThat(http(editor, "POST", path, "{\"checkpointId\":\"" + UUID.randomUUID() + "\"}", null).statusCode())
			.isEqualTo(404);
		assertThat(http(viewer(), "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId=" + checkpoint, null, null)
			.statusCode()).isEqualTo(200);
	}

	@Test
	void theRestoredMessageReachesOthersAfterTheCommitAndTheUndoBarrierHolds() {
		TestSession editor = editor();
		UUID shape = shape("Billing");
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		CollaborationClient other = joinAndWelcome(editor());
		client.next("joined");
		long moved = send(client, 1, "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":300}");
		JsonNode plan = preview(editor, checkpoint);
		assertThat(restore(editor, checkpoint, plan, null).statusCode()).isEqualTo(200);
		JsonNode restored = other.next("restored");
		assertThat(restored).isNotNull();
		assertThat(restored.path("checkpointName").asString()).isEqualTo("Before");
		assertThat(restored.path("serverSeq").asLong()).isGreaterThan(moved);
		// an undo of an own operation before the restore is not undoable
		this.clock.advance(java.time.Duration.ofSeconds(2));
		client.send(op(2, "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":0,\"undoOf\":" + moved + "}"));
		JsonNode reject = null;
		for (int i = 0; i < 50 && reject == null; i++) {
			JsonNode message = client.next(java.time.Duration.ofMillis(200));
			if (message != null && "reject".equals(message.path("type").asString())) {
				reject = message;
			}
		}
		assertThat(reject).isNotNull();
		assertThat(reject.path("code").asString()).isEqualTo("not-undoable");
	}

	@Test
	void aRestoreThatTheOperationPathRefusesRollsBackAndSendsNothing() {
		TestSession editor = editor();
		shape("Billing");
		CollaborationClient other = joinAndWelcome(editor());
		UUID checkpoint = checkpointOf(editor, "Before");
		// a removal of a note whose logged text the operation path refuses (4001 characters), written to the log directly
		long head = this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
		long person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		long version = this.jdbc.queryForObject("""
				INSERT INTO diagram_versions (diagram_id, person_id, object_type, opened_at, last_operation_at, first_seq, last_seq,
				                              operation_count, idle_minutes, max_minutes)
				VALUES (?, ?, 'layout', now(), now(), ?, ?, 1, 5, 30) RETURNING id""", Long.class, this.diagram, person, head + 1,
				head + 1);
		this.jdbc.update("""
				INSERT INTO diagram_operations (diagram_id, server_seq, kind, target_type, target_id, old_value, person_id, applied_at,
				                                version_id)
				VALUES (?, ?, 'note.remove', 'note', ?, jsonb_build_object('text', repeat('x', 4001), 'color', 'yellow',
				        'hiddenInExport', false, 'x', 1, 'y', 2, 'width', 160, 'height', 80, 'z', 0, 'links', '[]'::jsonb), ?, now(), ?)""",
				this.diagram, head + 1, UUID.randomUUID().toString(), person, version);
		this.jdbc.update("UPDATE diagrams SET operation_seq = ? WHERE id = ?", head + 1, this.diagram);
		other.next("joined");
		JsonNode plan = preview(editor, checkpoint);
		long before = operations();
		HttpResponse<String> failed = restore(editor, checkpoint, plan, null);
		assertThat(failed.statusCode()).as(failed.body()).isEqualTo(422);
		assertThat(body(failed).path("type").asString()).isEqualTo("urn:oea:problem:restore-failed");
		assertThat(operations()).isEqualTo(before);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_notes WHERE diagram_id = ?", Integer.class, this.diagram))
			.isZero();
		assertThat(other.next("restored")).isNull();
	}


	// ---- the replay rule

	private JsonNode replayed(CollaborationClient client, long baseSeq, String shape, int x) {
		client.send("{\"type\":\"replay\",\"clientSeq\":9,\"baseSeq\":" + baseSeq + ",\"groups\":[{\"ops\":[{\"kind\":\"shape.set\","
				+ "\"target\":\"" + shape + "\",\"x\":" + x + "}]}]}");
		JsonNode answer = client.next(java.time.Duration.ofSeconds(10));
		while (answer != null && !answer.path("type").asString().matches("replayed|reject")) {
			answer = client.next(java.time.Duration.ofSeconds(10));
		}
		assertThat(answer).isNotNull();
		return answer;
	}

	@Test
	void anOfflineMoveOfARestoredElementIsAConflictForOthersAndForTheRestoringPerson() {
		TestSession restorer = editor();
		TestSession offline = editor();
		UUID shape = shape("Billing");
		UUID checkpoint = checkpointOf(restorer, "Before");
		CollaborationClient client = joinAndWelcome(restorer);
		CollaborationClient other = joinAndWelcome(offline);
		send(client, 1, "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":300}");
		long base = this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
		JsonNode plan = preview(restorer, checkpoint);
		assertThat(restore(restorer, checkpoint, plan, null).statusCode()).isEqualTo(200);
		this.clock.advance(java.time.Duration.ofSeconds(2));
		assertThat(replayed(other, base, shape.toString(), 77).path("results").get(0).path("outcome").asString()).isEqualTo("conflict");
		assertThat(x(shape)).isZero();
		// the restoring person's own group offline over the restore is a conflict as well
		this.clock.advance(java.time.Duration.ofSeconds(2));
		assertThat(replayed(client, base, shape.toString(), 55).path("results").get(0).path("outcome").asString()).isEqualTo("conflict");
		assertThat(x(shape)).isZero();
	}

	@Test
	void aReplayWithoutARestoreIsApplied() {
		TestSession me = editor();
		UUID shape = shape("Billing");
		CollaborationClient client = joinAndWelcome(me);
		long base = this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
		this.clock.advance(java.time.Duration.ofSeconds(2));
		assertThat(replayed(client, base, shape.toString(), 42).path("results").get(0).path("outcome").asString()).isEqualTo("applied");
		assertThat(x(shape)).isEqualTo(42);
	}


	// ---- the filter per reader of the comparison

	private UUID restrictedProperty() {
		UUID property = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), 'string', 'role-restricted') RETURNING id""", UUID.class,
				"Secret " + this.metatype, "secret" + this.metatype);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization')""", this.metatype, property);
		this.jdbc.update("INSERT INTO property_visibility_roles VALUES (?, 'enterprise-architect', 'read'), (?, 'enterprise-architect', 'write')",
				property, property);
		this.permissions.evictAll();
		return property;
	}

	private JsonNode compared(TestSession session, UUID checkpoint) {
		HttpResponse<String> response = http(session, "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId=" + checkpoint,
				null, null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return body(response);
	}

	@Test
	void aRestrictedValueIsRestrictedForAReaderWithoutTheRoleAndReadForTheRoleHolder() {
		UUID property = restrictedProperty();
		TestSession editor = editor();
		UUID shape = shape("Billing");
		int entity = entityOf(shape);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"entity.set\",\"target\":\"" + entity + "\",\"attribute\":\"value:" + property
				+ "\",\"value\":\"secret text\"}");
		JsonNode asReader = compared(viewer(), checkpoint);
		assertThat(asReader.toString()).doesNotContain("secret text");
		assertThat(asReader.path("entities").get(0).path("attributes").get(0).path("newValue").path("restricted").asBoolean()).isTrue();
		JsonNode asHolder = compared(editor(), checkpoint);
		assertThat(asHolder.path("entities").get(0).path("attributes").get(0).path("newValue").asString()).isEqualTo("secret text");
	}

	@Test
	void aRestrictedValueIsLeftOutWhenEveryRoleOfTheReaderHidesTheHistory() {
		UUID property = restrictedProperty();
		TestSession editor = editor();
		UUID shape = shape("Billing");
		int entity = entityOf(shape);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"entity.set\",\"target\":\"" + entity + "\",\"attribute\":\"value:" + property
				+ "\",\"value\":\"secret text\"}");
		this.jdbc.update("INSERT INTO history_visibility_settings (role_id, metatype_id, mode) VALUES ('viewer', ?, 'hide')",
				this.metatype);
		try {
			JsonNode asReader = compared(viewer(), checkpoint);
			assertThat(asReader.path("differenceCount").asInt()).isZero();
			assertThat(asReader.toString()).doesNotContain("restricted");
		}
		finally {
			this.jdbc.update("DELETE FROM history_visibility_settings WHERE metatype_id = ?", this.metatype);
		}
	}

	@Test
	void aValueReadThroughTheOverrideIsAudited() {
		UUID property = restrictedProperty();
		TestSession editor = editor();
		UUID shape = shape("Billing");
		int entity = entityOf(shape);
		UUID checkpoint = checkpointOf(editor, "Before");
		CollaborationClient client = joinAndWelcome(editor);
		send(client, 1, "{\"kind\":\"entity.set\",\"target\":\"" + entity + "\",\"attribute\":\"value:" + property
				+ "\",\"value\":\"secret text\"}");
		String role = "override-" + UUID.randomUUID().toString().substring(0, 8);
		this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)", role, role);
		try {
			this.permissions.evictAll();
			TestSession holder = this.principals.personWithIdpRoles("viewer", role);
			int before = this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'",
					Integer.class);
			JsonNode result = compared(current(holder), checkpoint);
			assertThat(result.path("entities").get(0).path("attributes").get(0).path("newValue").asString()).isEqualTo("secret text");
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'",
					Integer.class)).isEqualTo(before + 1);
			// a reader of the unrestricted attributes only writes no such event
			compared(editor(), checkpoint);
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'",
					Integer.class)).isEqualTo(before + 1);
		}
		finally {
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = false WHERE id = ?", role);
			this.permissions.evictAll();
		}
	}


	// ---- the limits of 5,000 (restore) and 20,000 (comparison)

	/**
	 * A diagram whose log holds {@code count} renames of entities that differ from the checkpoint at position 0: a restore of it
	 * plans {@code count} operations. The entities and the log are written directly.
	 */
	private UUID withRenames(TestSession editor, int count) {
		UUID checkpoint = checkpointOf(editor, "Origin " + UUID.randomUUID());
		long head = this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
		long person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		long version = this.jdbc.queryForObject("""
				INSERT INTO diagram_versions (diagram_id, person_id, object_type, opened_at, last_operation_at, first_seq, last_seq,
				                              operation_count, idle_minutes, max_minutes)
				VALUES (?, ?, 'layout', now(), now(), ?, ?, ?, 5, 30) RETURNING id""", Long.class, this.diagram, person, head + 1,
				head + count, count);
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, created_by) SELECT ?, 'New ' || g, ? FROM generate_series(1, ?) g""",
				this.metatype, person, count);
		this.jdbc.update("""
				INSERT INTO diagram_operations (diagram_id, server_seq, kind, target_type, target_id, attribute, old_value, new_value,
				                                person_id, applied_at, version_id)
				SELECT ?, ? + substr(e.name, 5)::int, 'entity.set', 'entity', e.id::text, 'name',
				       to_jsonb('Old ' || substr(e.name, 5)), to_jsonb(e.name), ?, now(), ?
				FROM entities e WHERE e.metatype_id = ? AND e.name LIKE 'New %'""", this.diagram, head, person, version, this.metatype);
		this.jdbc.update("UPDATE diagrams SET operation_seq = ? WHERE id = ?", head + count, this.diagram);
		return checkpoint;
	}

	private int plannedOperations(TestSession editor, UUID checkpoint) {
		HttpResponse<String> response = http(editor, "POST", "/diagrams/" + this.diagram + "/restore-state/preview",
				"{\"checkpointId\":\"" + checkpoint + "\"}", null);
		return (response.statusCode() == 200) ? body(response).path("operationCount").asInt() : -response.statusCode();
	}

	@Test
	void aRestoreOfFiveThousandAndOneOperationsIsRefusedAndChangesNothing() {
		TestSession editor = editor();
		UUID checkpoint = withRenames(editor, 5001);
		long operationsBefore = operations();
		int renamedBefore = this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name LIKE 'Old %'", Integer.class);
		HttpResponse<String> refused = http(editor, "POST", "/diagrams/" + this.diagram + "/restore-state/preview",
				"{\"checkpointId\":\"" + checkpoint + "\"}", null);
		assertThat(refused.statusCode()).isEqualTo(422);
		assertThat(body(refused).path("type").asString()).isEqualTo("urn:oea:problem:restore-too-large");
		HttpResponse<String> restore = http(editor, "POST", "/diagrams/" + this.diagram + "/restore-state",
				"{\"checkpointId\":\"" + checkpoint + "\",\"previewDigest\":\"x\"}", "\"0\"");
		assertThat(restore.statusCode()).isIn(412, 422);
		assertThat(operations()).isEqualTo(operationsBefore);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name LIKE 'Old %'", Integer.class)).isEqualTo(renamedBefore);
	}

	@Test
	void aRestoreOfExactlyFiveThousandOperationsIsApplied() {
		TestSession editor = editor();
		int count = 5000;
		UUID checkpoint = withRenames(editor, count);
		int renamedBefore = this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name LIKE 'Old %'", Integer.class);
		JsonNode plan = preview(editor, checkpoint);
		assertThat(plan.path("operationCount").asInt()).isEqualTo(count);
		HttpResponse<String> done = restore(editor, checkpoint, plan, null);
		assertThat(done.statusCode()).as(done.body()).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name LIKE 'Old %'", Integer.class)).isEqualTo(renamedBefore + count);
	}

	@Test
	void aComparisonOfTwentyThousandDifferencesIsAnsweredAndOneMoreRefused() {
		TestSession editor = editor();
		UUID small = withRenames(editor, 20000);
		assertThat(compared(editor, small).path("differenceCount").asInt()).isEqualTo(20000);
		this.jdbc.update("INSERT INTO entities (metatype_id, name, created_by) SELECT ?, 'x', min(id) FROM persons", this.metatype);
		UUID cp = checkpointOf(editor, "After the bulk");
		long head = this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
		long person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		long version = this.jdbc.queryForObject("SELECT max(id) FROM diagram_versions WHERE diagram_id = ?", Long.class, this.diagram);
		int extra = this.jdbc.queryForObject("SELECT max(id) FROM entities", Integer.class);
		this.jdbc.update("""
				INSERT INTO diagram_operations (diagram_id, server_seq, kind, target_type, target_id, attribute, old_value, new_value,
				                                person_id, applied_at, version_id)
				VALUES (?, ?, 'entity.set', 'entity', ?, 'name', to_jsonb('before'::text), to_jsonb('x'::text), ?, now(), ?)""",
				this.diagram, head + 1, Integer.toString(extra), person, version);
		this.jdbc.update("UPDATE diagrams SET operation_seq = ? WHERE id = ?", head + 1, this.diagram);
		HttpResponse<String> over = http(editor, "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId=" + small, null, null);
		assertThat(over.statusCode()).isEqualTo(422);
		assertThat(body(over).path("type").asString()).isEqualTo("urn:oea:problem:comparison-too-large");
		assertThat(cp).isNotNull();
	}

}
