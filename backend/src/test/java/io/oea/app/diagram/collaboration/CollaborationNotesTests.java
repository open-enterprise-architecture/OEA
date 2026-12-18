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
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec diagram/diagram-notes (US-165; design D1, D2 of us-165-diagram-notes-and-threads): sticky notes changed by operations
 * of the session: answer and delivery, rights, limits with both sides of each boundary, links, undo and the log.
 */
class CollaborationNotesTests extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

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

	private static String op(long clientSeq, String op) {
		return "{\"type\":\"op\",\"clientSeq\":" + clientSeq + ",\"op\":" + op + "}";
	}

	private static String noteAdd(UUID note, String text) {
		return "{\"kind\":\"note.add\",\"target\":\"" + note + "\",\"text\":" + json(text)
				+ ",\"x\":10,\"y\":20,\"width\":160,\"height\":80}";
	}

	private static String json(String text) {
		return "\"" + text + "\"";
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

	private int notes() {
		return this.jdbc.queryForObject("SELECT count(*) FROM diagram_notes WHERE diagram_id = ?", Integer.class, this.diagram);
	}

	private int logged() {
		return this.jdbc.queryForObject("SELECT count(*) FROM diagram_operations WHERE diagram_id = ?", Integer.class,
				this.diagram);
	}


	private static final HttpClient HTTP = HttpClient.newHttpClient();

	private HttpResponse<String> http(TestSession session, String method, String path, String body, String ifMatch) {
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + path))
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

	private int auditCount(String event) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ? AND target_id = ?", Integer.class,
				event, this.diagram.toString());
	}

	// Positive cases

	@Test
	void anAddedNoteIsStoredAnsweredDeliveredAndLoggedWithoutEntitiesOrConnections() {
		CollaborationClient sender = joinAndWelcome(editor());
		CollaborationClient other = joinAndWelcome(editor());
		sender.next("joined");
		int entities = this.jdbc.queryForObject("SELECT count(*) FROM entities", Integer.class);
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "Check the interface")));
		JsonNode ack = sender.next("ack");
		JsonNode applied = other.next("applied");
		assertThat(applied.path("serverSeq").asLong()).isEqualTo(ack.path("serverSeq").asLong());
		assertThat(applied.path("op").path("kind").asString()).isEqualTo("note.add");
		assertThat(this.jdbc.queryForObject("SELECT text FROM diagram_notes WHERE id = ?", String.class, note))
			.isEqualTo("Check the interface");
		assertThat(this.jdbc.queryForObject("SELECT target_type FROM diagram_operations WHERE kind = 'note.add' AND diagram_id = ?",
				String.class, this.diagram))
			.isEqualTo("note");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities", Integer.class)).isEqualTo(entities);
	}

	@Test
	void aNoteIsChangedLinkedUnlinkedAndRemoved() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID shape = shape("Billing");
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		sender.send(op(2, "{\"kind\":\"note.set\",\"target\":\"" + note + "\",\"text\":\"B\",\"color\":\"pink\",\"x\":55}"));
		sender.next("ack");
		assertThat(this.jdbc.queryForObject("SELECT text || color FROM diagram_notes WHERE id = ?", String.class, note))
			.isEqualTo("Bpink");
		sender.send(op(3, "{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + shape + "\"}"));
		sender.next("ack");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_note_links WHERE note_id = ?", Integer.class, note))
			.isOne();
		sender.send(op(4, "{\"kind\":\"note.unlink\",\"target\":\"" + note + "\",\"shapeId\":\"" + shape + "\"}"));
		sender.next("ack");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_note_links WHERE note_id = ?", Integer.class, note))
			.isZero();
		sender.send(op(5, "{\"kind\":\"note.remove\",\"target\":\"" + note + "\"}"));
		sender.next("ack");
		assertThat(notes()).isZero();
	}

	@Test
	void undoingANoteSetRestoresTheOldValue() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		sender.send(op(2, "{\"kind\":\"note.set\",\"target\":\"" + note + "\",\"text\":\"B\"}"));
		long changed = sender.next("ack").path("serverSeq").asLong();
		sender.send(op(3, "{\"kind\":\"note.set\",\"target\":\"" + note + "\",\"text\":\"A\",\"undoOf\":" + changed + "}"));
		sender.next("ack");
		assertThat(this.jdbc.queryForObject("SELECT text FROM diagram_notes WHERE id = ?", String.class, note)).isEqualTo("A");
	}

	@Test
	void removingALinkedShapeDropsTheLinkAndKeepsTheNote() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID shape = shape("Billing");
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		sender.send(op(2, "{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + shape + "\"}"));
		sender.next("ack");
		sender.send(op(3, "{\"kind\":\"shape.remove\",\"target\":\"" + shape + "\"}"));
		sender.next("ack");
		assertThat(notes()).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_note_links WHERE note_id = ?", Integer.class, note))
			.isZero();
	}


	@Test
	void undoingTheRemovalOfALinkedShapeBringsTheShapeAndTheLinkBack() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID shape = shape("Billing");
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		this.clock.advance(java.time.Duration.ofSeconds(1));
		sender.send(op(2, "{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + shape + "\"}"));
		sender.next("ack");
		this.clock.advance(java.time.Duration.ofSeconds(1));
		int entity = this.jdbc.queryForObject("SELECT entity_id FROM diagram_shapes WHERE id = ?", Integer.class, shape);
		sender.send(op(3, "{\"kind\":\"shape.remove\",\"target\":\"" + shape + "\"}"));
		long removed = sender.next("ack").path("serverSeq").asLong();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_note_links WHERE note_id = ?", Integer.class, note)).isZero();
		this.clock.advance(java.time.Duration.ofSeconds(1));
		sender.send("{\"type\":\"ops\",\"clientSeq\":4,\"ops\":[{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"entityId\":" + entity + ",\"x\":0,\"y\":0,\"width\":100,\"height\":40,\"undoOf\":" + removed
				+ "},{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + shape + "\",\"undoOf\":" + removed + "}]}");
		JsonNode answer = sender.next("ack");
		assertThat(answer).isNotNull();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, shape)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_note_links WHERE note_id = ? AND shape_id = ?", Integer.class, note,
				shape))
			.isOne();
	}

	@Test
	void aSaveWithTheVersionReadBeforeANoteOperationIsRefusedWith412AndTheCurrentVersionIsAccepted() throws Exception {
		TestSession saver = editor();
		CollaborationClient sender = joinAndWelcome(editor());
		JsonNode view = JsonMapper.shared().readTree(http(saver, "GET", "/views/diagrams/" + this.diagram, null, null).body());
		int version = view.path("diagram").path("version").asInt();
		sender.send(op(1, noteAdd(UUID.randomUUID(), "A")));
		sender.next("ack");
		assertThat(http(saver, "PUT", "/views/diagrams/" + this.diagram, "{\"shapes\":[]}", "\"" + version + "\"").statusCode()).isEqualTo(412);
		JsonNode current = JsonMapper.shared().readTree(http(saver, "GET", "/views/diagrams/" + this.diagram, null, null).body());
		assertThat(current.path("diagram").path("version").asInt()).isGreaterThan(version);
		assertThat(http(saver, "PUT", "/views/diagrams/" + this.diagram, "{\"shapes\":[]}", "\"" + current.path("diagram").path("version").asInt() + "\"")
			.statusCode())
			.isEqualTo(200);
		assertThat(notes()).as("the save keeps the note").isOne();
	}

	@Test
	void aRejectedNoteOperationChangesNeitherTheLogNorTheAuditTrailNorTheVersion() {
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send(op(1, noteAdd(UUID.randomUUID(), "A")));
		sender.next("ack");
		int log = logged();
		int audits = auditCount("diagram.operation-applied");
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?", Integer.class, this.diagram);
		this.clock.advance(java.time.Duration.ofSeconds(1));
		sender.send(op(2, "{\"kind\":\"note.set\",\"target\":\"" + UUID.randomUUID() + "\",\"text\":\"B\"}"));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("invalid");
		assertThat(logged()).isEqualTo(log);
		assertThat(auditCount("diagram.operation-applied")).isEqualTo(audits);
		assertThat(this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?", Integer.class, this.diagram)).isEqualTo(version);
	}

	@Test
	void theAuditTrailHoldsTheOperationsOfANoteWithoutItsText() {
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send(op(1, noteAdd(UUID.randomUUID(), "TopSecretNoteText")));
		sender.next("ack");
		assertThat(auditCount("diagram.operation-applied")).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE target_id = ? AND details::text LIKE '%TopSecretNoteText%'",
				Integer.class, this.diagram.toString()))
			.isZero();
	}

	@Test
	void theHistoryListsTheNoteOperationsOfTheAuthor() throws Exception {
		TestSession author = editor();
		CollaborationClient sender = joinAndWelcome(author);
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		this.clock.advance(java.time.Duration.ofSeconds(1));
		sender.send(op(2, "{\"kind\":\"note.set\",\"target\":\"" + note + "\",\"color\":\"blue\"}"));
		sender.next("ack");
		JsonNode versions = JsonMapper.shared().readTree(http(author, "GET", "/diagrams/" + this.diagram + "/history", null, null).body());
		assertThat(versions.path("versions")).isNotEmpty();
		JsonNode first = versions.path("versions").get(0).path("id");
		JsonNode operations = JsonMapper.shared()
			.readTree(http(author, "GET", "/diagrams/" + this.diagram + "/history/" + first.asString(), null, null).body());
		assertThat(operations.toString()).contains("note.add").contains("note.set");
	}

	@Test
	void aSaveKeepsTheNotesAndTheirLinksOfKeptShapesAndDropsTheLinksOfRemovedShapes() throws Exception {
		TestSession saver = editor();
		UUID kept = shape("Kept");
		UUID removed = shape("Removed");
		UUID note = UUID.randomUUID();
		CollaborationClient sender = joinAndWelcome(saver);
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		int seq = 1;
		for (UUID shape : new UUID[] { kept, removed }) {
			this.clock.advance(java.time.Duration.ofSeconds(1));
			sender.send(op(++seq, "{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + shape + "\"}"));
			sender.next("ack");
		}
		JsonNode view = JsonMapper.shared().readTree(http(saver, "GET", "/views/diagrams/" + this.diagram, null, null).body());
		int entity = this.jdbc.queryForObject("SELECT entity_id FROM diagram_shapes WHERE id = ?", Integer.class, kept);
		HttpResponse<String> saved = http(saver, "PUT", "/views/diagrams/" + this.diagram,
				"{\"shapes\":[{\"id\":\"" + kept + "\",\"entityId\":" + entity + ",\"x\":1,\"y\":2,\"width\":100,\"height\":40}]}",
				"\"" + view.path("diagram").path("version").asInt() + "\"");
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		assertThat(notes()).isOne();
		assertThat(this.jdbc.queryForList("SELECT shape_id FROM diagram_note_links WHERE note_id = ?", UUID.class, note)).containsExactly(kept);
		JsonNode read = JsonMapper.shared().readTree(http(saver, "GET", "/views/diagrams/" + this.diagram, null, null).body());
		assertThat(read.path("notes")).hasSize(1);
		assertThat(read.path("notes").get(0).path("linkedShapeIds")).hasSize(1);
	}

	@Test
	void aSaveOf2000ShapesOnADiagramWithNotesKeepsTheNotes() throws Exception {
		TestSession saver = editor();
		CollaborationClient sender = joinAndWelcome(saver);
		sender.send(op(1, noteAdd(UUID.randomUUID(), "A")));
		sender.next("ack");
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?, 'Bulk ' || g, (SELECT min(id) FROM persons) FROM generate_series(1, 2000) g""", this.metatype);
		java.util.List<Integer> ids = this.jdbc.queryForList("SELECT id FROM entities WHERE name LIKE 'Bulk %' ORDER BY id", Integer.class);
		StringBuilder shapes = new StringBuilder();
		for (int index = 0; index < ids.size(); index++) {
			shapes.append(index == 0 ? "" : ",")
				.append("{\"id\":\"").append(UUID.randomUUID()).append("\",\"entityId\":").append(ids.get(index))
				.append(",\"x\":").append(index).append(",\"y\":0,\"width\":100,\"height\":40}");
		}
		JsonNode view = JsonMapper.shared().readTree(http(saver, "GET", "/views/diagrams/" + this.diagram, null, null).body());
		HttpResponse<String> saved = http(saver, "PUT", "/views/diagrams/" + this.diagram, "{\"shapes\":[" + shapes + "]}",
				"\"" + view.path("diagram").path("version").asInt() + "\"");
		assertThat(saved.statusCode()).as(saved.body().substring(0, Math.min(300, saved.body().length()))).isEqualTo(200);
		assertThat(notes()).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE diagram_id = ?", Integer.class, this.diagram)).isEqualTo(2000);
	}

	// Negative cases

	@Test
	void aViewerCannotChangeANote() {
		CollaborationClient viewer = joinAndWelcome(viewer());
		viewer.send(op(1, noteAdd(UUID.randomUUID(), "A")));
		assertThat(viewer.next("reject").path("code").asString()).isEqualTo("forbidden");
		assertThat(notes()).isZero();
		assertThat(logged()).isZero();
	}

	@Test
	void anOperationOnARemovedOrUnknownNoteIsRejectedAsDeleted() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		sender.send(op(2, "{\"kind\":\"note.remove\",\"target\":\"" + note + "\"}"));
		sender.next("ack");
		int before = logged();
		sender.send(op(3, "{\"kind\":\"note.set\",\"target\":\"" + note + "\",\"text\":\"B\"}"));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("deleted");
		assertThat(logged()).isEqualTo(before);
	}

	@Test
	void linkingToAHiddenOrRemovedShapeIsRejectedAndNothingIsLogged() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		int before = logged();
		sender.send(op(2, "{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + UUID.randomUUID() + "\"}"));
		assertThat(sender.next("reject").path("code").asString()).isIn("deleted", "invalid");
		assertThat(logged()).isEqualTo(before);
	}

	// Boundaries

	@ParameterizedTest(name = "text of {0} characters -> {1}")
	@CsvSource({ "1,ack", "4000,ack", "4001,reject" })
	void aNoteTextOf4000CharactersIsAcceptedAndOneOf4001IsRejected(int length, String answer) {
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send(op(1, noteAdd(UUID.randomUUID(), "t".repeat(length))));
		JsonNode message = sender.next(answer);
		assertThat(message).isNotNull();
		if (answer.equals("reject")) {
			assertThat(message.path("code").asString()).isEqualTo("invalid");
			assertThat(notes()).isZero();
		}
	}

	@Test
	void anEmptyOrBlankTextIsRejected() {
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send(op(1, noteAdd(UUID.randomUUID(), "")));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("invalid");
		sender.send(op(2, noteAdd(UUID.randomUUID(), "   ")));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("invalid");
	}

	@ParameterizedTest(name = "z {0} -> {1}")
	@CsvSource({ "0,ack", "100000,ack", "100001,reject", "-1,reject" })
	void theDrawingOrderOfANoteIsZeroTo100000(int z, String answer) {
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send(op(1, noteAdd(UUID.randomUUID(), "A").replace("}", ",\"z\":" + z + "}")));
		assertThat(sender.next(answer)).isNotNull();
	}

	@ParameterizedTest(name = "width {0} -> {1}")
	@CsvSource({ "1,ack", "10000,ack", "0,reject", "10001,reject" })
	void theSizeOfANoteHasTheLimitsOfAShape(String width, String answer) {
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send(op(1, noteAdd(UUID.randomUUID(), "A").replace("\"width\":160", "\"width\":" + width)));
		assertThat(sender.next(answer)).isNotNull();
	}

	@Test
	void aColourOutsideTheFiveIsRejected() {
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send(op(1, noteAdd(UUID.randomUUID(), "A").replace("}", ",\"color\":\"red\"}")));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("invalid");
		sender.send(op(2, noteAdd(UUID.randomUUID(), "A").replace("}", ",\"color\":\"grey\"}")));
		assertThat(sender.next("ack")).isNotNull();
	}

	@Test
	void aNoteHasAtMost20LinksAndAtMost500NotesPerDiagram() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID note = UUID.randomUUID();
		sender.send(op(1, noteAdd(note, "A")));
		sender.next("ack");
		long seq = 1;
		StringBuilder links = new StringBuilder();
		for (int i = 0; i < 20; i++) {
			links.append(i > 0 ? "," : "").append("{\"kind\":\"note.link\",\"target\":\"").append(note)
				.append("\",\"shapeId\":\"").append(shape("S" + i)).append("\"}");
		}
		sender.send("{\"type\":\"ops\",\"clientSeq\":" + (++seq) + ",\"ops\":[" + links + "]}");
		assertThat(sender.next("ack")).as("20 links").isNotNull();
		this.clock.advance(java.time.Duration.ofSeconds(2));
		sender.send(op(++seq, "{\"kind\":\"note.link\",\"target\":\"" + note + "\",\"shapeId\":\"" + shape("S21") + "\"}"));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("limit");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		this.jdbc.update("""
				INSERT INTO diagram_notes (id, diagram_id, text, color, x_pt, y_pt, width_pt, height_pt, z_order, created_by,
				created_at, updated_by, updated_at)
				SELECT gen_random_uuid(), ?, 'n', 'yellow', 0, 0, 100, 40, 0, p.id, now(), p.id, now()
				FROM generate_series(1, 498), (SELECT min(id) id FROM persons) p""", this.diagram);
		assertThat(notes()).isEqualTo(499);
		sender.send(op(++seq, noteAdd(UUID.randomUUID(), "500th")));
		assertThat(sender.next("ack")).isNotNull();
		this.clock.advance(java.time.Duration.ofSeconds(2));
		sender.send(op(++seq, noteAdd(UUID.randomUUID(), "501st")));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("limit");
		assertThat(notes()).isEqualTo(500);
	}

}
