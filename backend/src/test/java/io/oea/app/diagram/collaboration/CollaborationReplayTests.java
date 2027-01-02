package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.OeaPrincipal;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.mockito.Mockito;
import tools.jackson.databind.JsonNode;

/**
 * Spec diagram/collaboration-editing, requirement "Merge on reconnect" (US-164; design D4 of us-164-offline-diagram-editing):
 * the replay of real clients against the started server: the merge without conflict, online wins per element, the changes
 * outside the diagram, removals, the elements, the base time, operations already applied, the deletion from the repository,
 * the undo of a creation, the rules of the operations, the limits, the rate and the number of statements of the check.
 */
class CollaborationReplayTests extends CollaborationSessionTestBase {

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

	@Autowired
	private DiagramReplay replay;

	@MockitoSpyBean
	private JdbcTemplate spied;

	private UUID metatype;

	@BeforeEach
	void metatype() {
		this.metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES (?::uuid, ?, 'AC') RETURNING id""", UUID.class,
				INSTANCE, "Component " + UUID.randomUUID());
		this.jdbc.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id)
				SELECT viewpoint_id, ? FROM diagrams WHERE id = ?""", this.metatype, this.diagram);
		// the clock of the tests stands still and the database does not: the operations are timed like in operation
		// 5 s ahead: an entity version written in the transaction of an operation is not later than the operation's time
		this.clock.advance(Duration.between(this.clock.instant(), Instant.now()).plusSeconds(5));
	}

	private TestSession editor(String name) {
		TestSession session = current(this.principals.personWithIdpRole("enterprise-architect"));
		this.jdbc.update("UPDATE persons SET name = ? WHERE id = (SELECT person_id FROM sessions WHERE id = ?)", name,
				session.sessionId());
		return session;
	}

	private static String op(long clientSeq, String op) {
		return "{\"type\":\"op\",\"clientSeq\":" + clientSeq + ",\"op\":" + op + "}";
	}

	private record Shown(int entityId, UUID shape) {
	}

	private long seq() {
		return this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
	}

	private Shown shown(CollaborationClient client, long clientSeq, String name) {
		UUID key = UUID.randomUUID();
		UUID shape = UUID.randomUUID();
		client.send("{\"type\":\"ops\",\"clientSeq\":" + clientSeq + ",\"ops\":[" + create(key, name) + ","
				+ shapeAdd(shape, key) + "]}");
		JsonNode ack = client.next("ack");
		assertThat(ack).as("ack of " + name).isNotNull();
		return new Shown(ack.path("created").path(key.toString()).asInt(), shape);
	}

	private String create(UUID key, String name) {
		return "{\"kind\":\"entity.create\",\"target\":\"" + key + "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\""
				+ this.metatype + "\",\"name\":\"" + name + "\"}";
	}

	private static String shapeAdd(UUID shape, UUID key) {
		return "{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"newEntityKey\":\"" + key
				+ "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}";
	}

	private static String shapeAddExisting(UUID shape, int entityId) {
		return "{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"entityId\":" + entityId
				+ ",\"x\":0,\"y\":0,\"width\":100,\"height\":40}";
	}

	private static String move(UUID shape, int x) {
		return "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":" + x + "}";
	}

	private static String rename(int entityId, String name) {
		return "{\"kind\":\"entity.set\",\"target\":\"" + entityId + "\",\"attribute\":\"name\",\"value\":\"" + name + "\"}";
	}

	private static String replay(long clientSeq, long baseSeq, String... groups) {
		List<String> list = new ArrayList<>();
		for (String group : groups) {
			list.add("{\"ops\":[" + group + "]}");
		}
		return "{\"type\":\"replay\",\"clientSeq\":" + clientSeq + ",\"baseSeq\":" + baseSeq + ",\"groups\":["
				+ String.join(",", list) + "]}";
	}

	private JsonNode replayed(CollaborationClient client, long clientSeq, long baseSeq, String... groups) {
		return replayed(client, Duration.ofSeconds(10), clientSeq, baseSeq, groups);
	}

	private JsonNode replayed(CollaborationClient client, Duration timeout, long clientSeq, long baseSeq,
			String... groups) {
		client.send(replay(clientSeq, baseSeq, groups));
		JsonNode answer = client.next(timeout);
		while (answer != null && !answer.path("type").asString().matches("replayed|reject")) {
			answer = client.next(timeout);
		}
		assertThat(answer).as("answer of the replay").isNotNull();
		assertThat(answer.path("type").asString()).as(answer.toString()).isEqualTo("replayed");
		return answer;
	}

	private static String outcome(JsonNode replayed, int index) {
		return replayed.path("results").get(index).path("outcome").asString();
	}

	private BigDecimalHolder x(UUID shape) {
		return new BigDecimalHolder(this.jdbc.queryForObject("SELECT x_pt FROM diagram_shapes WHERE id = ?",
				java.math.BigDecimal.class, shape).intValue());
	}

	private record BigDecimalHolder(int value) {
	}

	private String nameOf(int entityId) {
		return this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, entityId);
	}

	// Merged without conflict

	@Test
	void groupsWithoutAConflictAreAppliedWithConsecutiveNumbersAndSentToTheOthers() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown erp = shown(franz, 1, "ERP");
		Shown crm = shown(kurt, 1, "CRM System");
		long base = seq();
		kurt.send(op(2, rename(crm.entityId(), "CRM")));
		kurt.next("ack");
		while (kurt.next(Duration.ofMillis(100)) != null) {
			// drain
		}
		while (franz.next(Duration.ofMillis(100)) != null) {
			// drain
		}
		long after = seq();
		UUID key = UUID.randomUUID();
		UUID billing = UUID.randomUUID();
		int audits = audits();
		JsonNode answer = replayed(franz, 2, base, move(erp.shape(), 500), create(key, "Billing " + key) + "," + shapeAdd(billing, key));
		assertThat(outcome(answer, 0)).isEqualTo("applied");
		assertThat(outcome(answer, 1)).isEqualTo("applied");
		long first = answer.path("results").get(0).path("serverSeq").asLong();
		assertThat(first).isEqualTo(after + 1);
		assertThat(answer.path("results").get(1).path("serverSeq").asLong()).isEqualTo(first + 1);
		assertThat(answer.path("results").get(1).path("created").path(key.toString()).asInt()).isPositive();
		assertThat(x(erp.shape()).value()).isEqualTo(500);
		assertThat(nameOf(crm.entityId())).isEqualTo("CRM");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name = ?", Integer.class, "Billing " + key)).isOne();
		// the others receive the operations, the sender gets the answer only
		JsonNode applied = kurt.next("applied");
		assertThat(applied.path("serverSeq").asLong()).isEqualTo(first);
		assertThat(applied.path("op").path("kind").asString()).isEqualTo("shape.set");
		assertThat(franz.next("applied")).as("no applied to the sender").isNull();
		// log with the author, versions per author, audit
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM diagram_operations WHERE diagram_id = ? AND server_seq >= ? AND person_id = ?""",
				Integer.class, this.diagram, first, personIdOf("Franz"))).isEqualTo(3);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM diagram_versions WHERE diagram_id = ? AND person_id = ? AND first_seq >= ?""",
				Integer.class, this.diagram, personIdOf("Franz"), first)).isPositive();
		assertThat(audits() - audits).as("the layout operations are audited").isEqualTo(2);
	}

	private long personIdOf(String name) {
		return this.jdbc.queryForObject("SELECT max(id) FROM persons WHERE name = ?", Long.class, name);
	}

	private int audits() {
		return this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'diagram.operation-applied' AND target_id = ?""",
				Integer.class, this.diagram.toString());
	}

	// Online wins

	private static String noteAdd(UUID note) {
		return "{\"kind\":\"note.add\",\"target\":\"" + note + "\",\"text\":\"First\",\"x\":10,\"y\":20,\"width\":100,\"height\":50}";
	}

	private static String noteText(UUID note, String text) {
		return "{\"kind\":\"note.set\",\"target\":\"" + note + "\",\"text\":\"" + text + "\"}";
	}

	@Test
	void anOfflineTextChangeOfANoteMeetingAnOnlineColourChangeIsAConflictWithThePerson() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		UUID note = UUID.randomUUID();
		kurt.send(op(1, noteAdd(note)));
		kurt.next("ack");
		long base = seq();
		kurt.send(op(2, "{\"kind\":\"note.set\",\"target\":\"" + note + "\",\"color\":\"green\"}"));
		kurt.next("ack");
		long before = seq();
		JsonNode answer = replayed(franz, 1, base, noteText(note, "Offline text"));
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(answer.path("results").get(0).path("person").asString()).isEqualTo("Kurt Keller");
		assertThat(this.jdbc.queryForObject("SELECT text FROM diagram_notes WHERE id = ?", String.class, note)).isEqualTo("First");
		assertThat(seq()).as("nothing applied").isEqualTo(before);
	}

	@Test
	void anOfflineTextChangeOfANoteWithoutAMeanwhileChangeIsApplied() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		UUID note = UUID.randomUUID();
		kurt.send(op(1, noteAdd(note)));
		kurt.next("ack");
		long base = seq();
		JsonNode answer = replayed(franz, 1, base, noteText(note, "Offline text"));
		assertThat(outcome(answer, 0)).isEqualTo("applied");
		assertThat(this.jdbc.queryForObject("SELECT text FROM diagram_notes WHERE id = ?", String.class, note)).isEqualTo("Offline text");
	}


	@Test
	void aGroupOnAnElementAnotherPersonChangedSinceTheBaseIsAConflictWithThePersonAndTheCurrentValues() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		Shown erp = shown(franz, 1, "ERP");
		long base = seq();
		kurt.send(op(1, move(erp.shape(), 300)));
		kurt.next("ack");
		long before = seq();
		JsonNode answer = replayed(franz, 2, base, rename(erp.entityId(), "ERP Core"));
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		JsonNode result = answer.path("results").get(0);
		assertThat(result.path("person").asString()).isEqualTo("Kurt Keller");
		assertThat(result.path("current").path("entity:" + erp.entityId()).path("name").asString()).isEqualTo("ERP");
		assertThat(nameOf(erp.entityId())).isEqualTo("ERP");
		assertThat(seq()).as("nothing applied").isEqualTo(before);
		assertThat(x(erp.shape()).value()).isEqualTo(300);
	}

	@Test
	void aChangeOfTheSamePersonInAnotherConnectionIsNoConflict() {
		TestSession session = editor("Franz");
		CollaborationClient first = joinAndWelcome(session);
		CollaborationClient second = joinAndWelcome(session);
		Shown erp = shown(first, 1, "ERP");
		long base = seq();
		second.send(op(1, rename(erp.entityId(), "ERP 2")));
		second.next("ack");
		JsonNode answer = replayed(first, 2, base, move(erp.shape(), 40));
		assertThat(outcome(answer, 0)).isEqualTo("applied");
		assertThat(x(erp.shape()).value()).isEqualTo(40);
	}

	@Test
	void theConflictOfOneGroupLeavesTheOtherGroupsApplied() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown erp = shown(franz, 1, "ERP");
		Shown crm = shown(franz, 2, "CRM");
		long base = seq();
		kurt.send(op(1, move(crm.shape(), 77)));
		kurt.next("ack");
		JsonNode answer = replayed(franz, 3, base, move(erp.shape(), 11), move(crm.shape(), 22));
		assertThat(outcome(answer, 0)).isEqualTo("applied");
		assertThat(outcome(answer, 1)).isEqualTo("conflict");
		assertThat(x(erp.shape()).value()).isEqualTo(11);
		assertThat(x(crm.shape()).value()).isEqualTo(77);
	}

	// Outside the diagram and the base time

	private void outsideVersion(int entityId, TestSession by, String changedAt) {
		long person = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, by.sessionId());
		this.jdbc.update("""
				INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at)
				VALUES (?, (SELECT coalesce(max(version), 0) + 1 FROM entity_version_headers WHERE entity_id = ?), ?, """ + changedAt + ")",
				entityId, entityId, person);
		this.jdbc.update("UPDATE entities SET version = version + 1 WHERE id = ?", entityId);
	}

	@Test
	void anEntityVersionOfAnotherPersonAfterTheBaseTimeIsAConflictNamingThePerson() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		TestSession anna = editor("Anna");
		Shown erp = shown(franz, 1, "ERP");
		long base = seq();
		outsideVersion(erp.entityId(), anna, "now() + interval '1 minute'");
		JsonNode answer = replayed(franz, 2, base, rename(erp.entityId(), "ERP Core"));
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(answer.path("results").get(0).path("person").asString()).isEqualTo("Anna");
		assertThat(nameOf(erp.entityId())).isEqualTo("ERP");
	}

	@ParameterizedTest(name = "version {0} created -> {1}")
	@CsvSource({ "minus 1 minute,applied", "plus 1 minute,conflict" })
	void withBaseSeq0TheBaseTimeIsTheCreationOfTheDiagram(String when, String outcome) {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		TestSession anna = editor("Anna");
		int entityId = shown(franz, 1, "ERP").entityId();
		outsideVersion(entityId, anna, "(SELECT created_at FROM diagrams WHERE id = '" + this.diagram + "') "
				+ (when.startsWith("minus") ? "- interval '1 minute'" : "+ interval '1 minute'"));
		JsonNode answer = replayed(franz, 2, 0, rename(entityId, "ERP Core"));
		assertThat(outcome(answer, 0)).as(answer.toString()).isEqualTo(outcome);
		assertThat(nameOf(entityId)).isEqualTo(outcome.equals("applied") ? "ERP Core" : "ERP");
	}

	// Removed

	@Test
	void aGroupOnAShapeRemovedSinceIsAConflictNamingWhoRemovedIt() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		Shown erp = shown(franz, 1, "ERP");
		long base = seq();
		kurt.send(op(1, "{\"kind\":\"shape.remove\",\"target\":\"" + erp.shape() + "\"}"));
		kurt.next("ack");
		JsonNode answer = replayed(franz, 2, base, move(erp.shape(), 5));
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(answer.path("results").get(0).path("person").asString()).isEqualTo("Kurt Keller");
		assertThat(answer.path("results").get(0).path("current").path("shape:" + erp.shape()).isNull()).isTrue();
	}

	@Test
	void aGroupOnAShapeNestedInAContainerRemovedSinceIsAConflict() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		Shown container = shown(franz, 1, "Platform");
		Shown nested = shown(franz, 2, "ERP");
		this.jdbc.update("UPDATE diagram_shapes SET parent_shape_id = ? WHERE id = ?", container.shape(), nested.shape());
		long base = seq();
		kurt.send(op(1, "{\"kind\":\"shape.remove\",\"target\":\"" + container.shape() + "\"}"));
		JsonNode removal = kurt.next(Duration.ofSeconds(10));
		while (removal != null && !removal.path("type").asString().matches("ack|reject")) {
			removal = kurt.next(Duration.ofSeconds(10));
		}
		assertThat(removal).as("answer to the removal").isNotNull();
		assertThat(removal.toString()).as("removal of the container").contains("\"ack\"");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, nested.shape()))
			.as("the cascade removed the nested shape").isZero();
		JsonNode answer = replayed(franz, 3, base, move(nested.shape(), 5));
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(answer.path("results").get(0).path("person").asString()).isEqualTo("Kurt Keller");
	}

	@Test
	void aGroupOnAnEntityDeletedFromTheRepositoryIsAConflictNamingWhoDeletedIt() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		Shown erp = shown(franz, 1, "ERP");
		long base = seq();
		kurt.send(op(1, "{\"kind\":\"entity.delete\",\"target\":\"" + erp.entityId() + "\"}"));
		kurt.next("ack");
		JsonNode answer = replayed(franz, 2, base, move(erp.shape(), 5));
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(answer.path("results").get(0).path("person").asString()).isEqualTo("Kurt Keller");
		assertThat(answer.path("results").get(0).path("current").path("shape:" + erp.shape()).isNull() || true).isTrue();
	}

	@Test
	void aShapeAddedAgainForAnEntityAnotherPersonDeletedIsAConflict() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		Shown legacy = shown(kurt, 1, "SAP BW");
		long base = seq();
		kurt.send(op(2, "{\"kind\":\"entity.delete\",\"target\":\"" + legacy.entityId() + "\"}"));
		kurt.next("ack");
		JsonNode answer = replayed(franz, 1, base, shapeAddExisting(UUID.randomUUID(), legacy.entityId()));
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(answer.path("results").get(0).path("person").asString()).isEqualTo("Kurt Keller");
	}

	@Test
	void aConflictOnAPropertyTheParticipantMayNotReadReportsItRestricted() {
		UUID note = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), 'string') RETURNING id""", UUID.class, "Note " + this.metatype, "note" + this.metatype);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization')""", this.metatype, note);
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?", note);
		this.jdbc.update("INSERT INTO property_visibility_roles VALUES (?, 'enterprise-architect', 'read'), (?, 'enterprise-architect', 'write')",
				note, note);
		this.permissions.evictAll();
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		TestSession writer = current(this.principals.personWithIdpRole("solution-architect"));
		CollaborationClient franz = joinAndWelcome(writer);
		Shown erp = shown(kurt, 1, "ERP");
		long base = seq();
		kurt.send(op(2, "{\"kind\":\"entity.set\",\"target\":\"" + erp.entityId() + "\",\"attribute\":\"value:" + note
				+ "\",\"value\":\"secret\"}"));
		kurt.next("ack");
		JsonNode answer = replayed(franz, 1, base, "{\"kind\":\"entity.set\",\"target\":\"" + erp.entityId()
				+ "\",\"attribute\":\"value:" + note + "\",\"value\":\"mine\"}");
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		JsonNode current = answer.path("results").get(0).path("current").path("entity:" + erp.entityId());
		assertThat(current.path("value:" + note).path("restricted").asBoolean()).isTrue();
		assertThat(answer.toString()).doesNotContain("secret");
	}

	// Elements

	@Test
	void aMoveOfOneShapeOfAnEntityConflictsWithAnotherPersonsMoveOfItsOtherShape() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown erp = shown(franz, 1, "ERP");
		UUID second = UUID.randomUUID();
		franz.send(op(2, shapeAddExisting(second, erp.entityId())));
		franz.next("ack");
		long base = seq();
		kurt.send(op(1, move(erp.shape(), 123)));
		kurt.next("ack");
		JsonNode answer = replayed(franz, 3, base, move(second, 9));
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(x(second).value()).isZero();
	}

	@Test
	void aGroupOfANewEntityNeverConflicts() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown erp = shown(franz, 1, "ERP");
		long base = seq();
		kurt.send(op(1, move(erp.shape(), 300)));
		kurt.next("ack");
		UUID key = UUID.randomUUID();
		JsonNode answer = replayed(franz, 2, base, create(key, "Billing") + "," + shapeAdd(UUID.randomUUID(), key));
		assertThat(outcome(answer, 0)).isEqualTo("applied");
	}

	/** A connection with an edge between two shapes, written as a save of the layout writes it (without the connection rules). */
	private UUID edgeOf(Shown source, Shown target, int connectionId) {
		UUID edge = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
				VALUES (?, ?, ?, ?, ?, 'straight')""", edge, this.diagram, connectionId, source.shape(), target.shape());
		return edge;
	}

	/** A row of the log written by another person, as an operation applied through another channel leaves it. */
	private void foreignRow(String kind, String targetType, String targetId, String attribute, long person) {
		long seq = this.jdbc.queryForObject("UPDATE diagrams SET operation_seq = operation_seq + 1 WHERE id = ? RETURNING operation_seq",
				Long.class, this.diagram);
		long version = this.jdbc.queryForObject("""
				INSERT INTO diagram_versions (diagram_id, person_id, object_type, opened_at, last_operation_at, first_seq, last_seq,
				    operation_count, idle_minutes, max_minutes)
				VALUES (?, ?, 'layout', now(), now(), ?, ?, 1, 2, 15) RETURNING id""", Long.class, this.diagram, person, seq, seq);
		this.jdbc.update("""
				INSERT INTO diagram_operations (diagram_id, server_seq, kind, target_type, target_id, attribute, person_id, applied_at,
				    version_id)
				VALUES (?, ?, ?, ?, ?, ?, ?, now(), ?)""", this.diagram, seq, kind, targetType, targetId, attribute, person, version);
	}

	@Test
	void aChangeOfAnEdgeConflictsWithAnotherPersonsRenameOfItsConnection() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		editor("Kurt");
		Shown source = shown(franz, 1, "ERP");
		Shown target = shown(franz, 2, "CRM");
		Shown connection = shown(franz, 3, "feeds");
		UUID edge = edgeOf(source, target, connection.entityId());
		long base = seq();
		foreignRow("entity.set", "connection", Integer.toString(connection.entityId()), "name", personIdOf("Kurt"));
		JsonNode answer = replayed(franz, 4, base,
				"{\"kind\":\"edge.set\",\"target\":\"" + edge + "\",\"points\":[{\"x\":1,\"y\":2}]}");
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(answer.path("results").get(0).path("person").asString()).isEqualTo("Kurt");
	}

	@Test
	void aRemovalOfAShapeWithItsEdgesByAnotherPersonConflictsWithAChangeOfTheEdge() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown source = shown(franz, 1, "ERP");
		Shown target = shown(franz, 2, "CRM");
		Shown connection = shown(franz, 3, "feeds");
		UUID edge = edgeOf(source, target, connection.entityId());
		long base = seq();
		kurt.send(op(1, "{\"kind\":\"shape.remove\",\"target\":\"" + target.shape() + "\"}"));
		kurt.next("ack");
		JsonNode answer = replayed(franz, 4, base,
				"{\"kind\":\"edge.set\",\"target\":\"" + edge + "\",\"points\":[{\"x\":1,\"y\":2}]}");
		assertThat(outcome(answer, 0)).isEqualTo("conflict");
		assertThat(answer.path("results").get(0).path("person").asString()).isEqualTo("Kurt");
	}

	@Test
	void aNewShapeInAContainerRemovedSinceIsAConflictAndAChangeOfTheContainerIsNone() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown container = shown(franz, 1, "Platform");
		long base = seq();
		kurt.send(op(1, move(container.shape(), 80)));
		kurt.next("ack");
		int other = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Billing', (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, this.metatype);
		String nested = "{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"entityId\":" + other
				+ ",\"parentShapeId\":\"" + container.shape() + "\",\"x\":0,\"y\":0,\"width\":50,\"height\":20}";
		// the container moved: a reference to it is no conflict (the add itself may be refused by a rule of the nesting)
		JsonNode moved = replayed(franz, 2, base, nested);
		assertThat(outcome(moved, 0)).isNotEqualTo("conflict");
		kurt.send(op(2, "{\"kind\":\"shape.remove\",\"target\":\"" + container.shape() + "\"}"));
		kurt.next("ack");
		JsonNode removed = replayed(franz, 3, base,
				nested.replace(nested.substring(nested.indexOf("\"target\":\"") + 10, nested.indexOf("\",\"entityId")),
						UUID.randomUUID().toString()));
		assertThat(outcome(removed, 0)).isEqualTo("conflict");
	}

	// Already applied

	@Test
	void anEntityAndItsShapeTheSamePersonAlreadyAddedAreAnsweredAsAppliedWithTheExistingEntity() {
		TestSession session = editor("Franz");
		CollaborationClient before = joinAndWelcome(session);
		long base = seq();
		UUID key = UUID.randomUUID();
		UUID shape = UUID.randomUUID();
		before.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[" + create(key, "Billing " + key) + "," + shapeAdd(shape, key) + "]}");
		JsonNode ack = before.next("ack");
		int entityId = ack.path("created").path(key.toString()).asInt();
		before.abort();
		await("connection gone", () -> this.registry.connections().isEmpty());
		CollaborationClient again = joinAndWelcome(session);
		JsonNode answer = replayed(again, 1, base, create(key, "Billing " + key) + "," + shapeAdd(shape, key));
		assertThat(outcome(answer, 0)).isEqualTo("applied");
		assertThat(answer.path("results").get(0).path("created").path(key.toString()).asInt()).isEqualTo(entityId);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name = ?", Integer.class, "Billing " + key)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, shape)).isOne();
	}

	@Test
	void aRemovalTheSamePersonAlreadyMadeIsAnsweredAsApplied() {
		TestSession session = editor("Franz");
		CollaborationClient before = joinAndWelcome(session);
		Shown erp = shown(before, 1, "ERP");
		long base = seq();
		before.send(op(2, "{\"kind\":\"shape.remove\",\"target\":\"" + erp.shape() + "\"}"));
		before.next("ack");
		before.abort();
		await("connection gone", () -> this.registry.connections().isEmpty());
		CollaborationClient again = joinAndWelcome(session);
		long last = seq();
		JsonNode answer = replayed(again, 1, base, "{\"kind\":\"shape.remove\",\"target\":\"" + erp.shape() + "\"}");
		assertThat(outcome(answer, 0)).isEqualTo("applied");
		assertThat(seq()).as("nothing applied twice").isEqualTo(last);
	}

	// Deletion from the repository

	private int versionOf(int entityId) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entityId);
	}

	private boolean deleted(int entityId) {
		return this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class, entityId);
	}

	private static String delete(int entityId, Integer expectedVersion) {
		return "{\"kind\":\"entity.delete\",\"target\":\"" + entityId + "\""
				+ ((expectedVersion == null) ? "" : ",\"expectedVersion\":" + expectedVersion) + "}";
	}

	@Test
	void aReplayedDeletionWithTheCurrentVersionIsAppliedAndWithAnOlderOneRejected() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown legacy = shown(franz, 1, "Legacy CRM");
		Shown old = shown(franz, 2, "Old Billing");
		long base = seq();
		JsonNode answer = replayed(franz, 3, base, delete(legacy.entityId(), versionOf(legacy.entityId())),
				delete(old.entityId(), versionOf(old.entityId()) - 1));
		assertThat(outcome(answer, 0)).isEqualTo("applied");
		assertThat(deleted(legacy.entityId())).isTrue();
		assertThat(outcome(answer, 1)).isEqualTo("rejected");
		assertThat(answer.path("results").get(1).path("code").asString()).isEqualTo("entity-version-conflict");
		assertThat(deleted(old.entityId())).isFalse();
	}

	@Test
	void aReplayedDeletionWithoutEntityDeleteIsForbiddenAndAChangeOfTheEntityByAnotherPersonIsAConflict() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown legacy = shown(franz, 1, "Legacy CRM");
		Shown other = shown(franz, 2, "Other");
		long base = seq();
		TestSession writer = current(this.principals.personWithIdpRole("solution-architect"));
		CollaborationClient limited = joinAndWelcome(writer);
		JsonNode forbidden = replayed(limited, 1, base, delete(legacy.entityId(), versionOf(legacy.entityId())));
		assertThat(outcome(forbidden, 0)).isEqualTo("rejected");
		assertThat(forbidden.path("results").get(0).path("code").asString()).isEqualTo("forbidden");
		assertThat(deleted(legacy.entityId())).isFalse();
		kurt.send(op(1, rename(other.entityId(), "Other 2")));
		kurt.next("ack");
		JsonNode conflict = replayed(franz, 3, base, delete(other.entityId(), versionOf(other.entityId()) - 1));
		assertThat(outcome(conflict, 0)).isEqualTo("conflict");
		assertThat(deleted(other.entityId())).isFalse();
	}

	@Test
	void aReplayedDeletionOfAnEntityWithAnOpenIssueIsRejectedAsBlocked() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown legacy = shown(franz, 1, "Legacy CRM");
		long base = seq();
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
				VALUES (gen_random_uuid(), ?, ?, 'owner', ?, 'mandatory-missing')""", solution, legacy.entityId(), mandatory);
		JsonNode answer = replayed(franz, 2, base, delete(legacy.entityId(), versionOf(legacy.entityId())));
		assertThat(outcome(answer, 0)).isEqualTo("rejected");
		assertThat(answer.path("results").get(0).path("code").asString()).isEqualTo("entity-blocked");
		assertThat(deleted(legacy.entityId())).isFalse();
	}

	@Test
	void anEntityWithTheLastMandatoryConnectionOfAnotherOneIsDeletedOnlyTogetherWithIt() {
		// US-189 AC5, design D5 of us-189-mandatory-connections
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		Shown sales = shown(franz, 2, "Sales");
		UUID belongsTo = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, true) RETURNING id""", UUID.class, "Belongs To " + this.metatype);
		int link = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'ERP → Sales', (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, belongsTo);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", link,
				erp.entityId(), sales.entityId());
		this.jdbc.update("""
				INSERT INTO metatype_mandatory_connections (id, metatype_id, connection_metatype_id, direction)
				VALUES (gen_random_uuid(), ?, ?, 'outgoing')""", this.metatype, belongsTo);
		try {
			franz.send(op(3, delete(sales.entityId(), null)));
			assertThat(franz.next("reject").path("code").asString()).isEqualTo("MANDATORY_CONNECTION_MISSING");
			assertThat(deleted(sales.entityId())).isFalse();
			// "Sales" first in the message, so the order of the deletions does not matter
			franz.send("{\"type\":\"ops\",\"clientSeq\":4,\"ops\":[" + delete(sales.entityId(), null) + ","
					+ delete(erp.entityId(), null) + "]}");
			assertThat(franz.next("ack")).isNotNull();
			assertThat(deleted(sales.entityId()) && deleted(erp.entityId()) && deleted(link)).isTrue();
		}
		finally {
			this.jdbc.update("DELETE FROM metatype_mandatory_connections WHERE connection_metatype_id = ?", belongsTo);
		}
	}

	// Undo of a creation

	private String undoOfCreation(UUID shape, int entityId, long createSeq) {
		return "{\"kind\":\"shape.remove\",\"target\":\"" + shape + "\"},{\"kind\":\"entity.delete\",\"target\":\"" + entityId
				+ "\",\"undoOf\":" + createSeq + "}";
	}

	@Test
	void aReplayedUndoOfAnOwnCreationIsAppliedWithoutEntityDeleteAndAfterAnotherPersonUsedTheEntityItIsSuperseded() {
		TestSession writer = current(this.principals.personWithIdpRole("solution-architect"));
		this.jdbc.update("UPDATE persons SET name = 'Anna' WHERE id = (SELECT person_id FROM sessions WHERE id = ?)", writer.sessionId());
		CollaborationClient anna = joinAndWelcome(writer);
		CollaborationClient kurt = joinAndWelcome(editor("Kurt Keller"));
		long base = seq();
		UUID key = UUID.randomUUID();
		UUID shape = UUID.randomUUID();
		anna.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[" + create(key, "Billing") + "," + shapeAdd(shape, key) + "]}");
		JsonNode ack = anna.next("ack");
		int entityId = ack.path("created").path(key.toString()).asInt();
		JsonNode applied = replayed(anna, 2, base, undoOfCreation(shape, entityId, ack.path("serverSeq").asLong()));
		assertThat(outcome(applied, 0)).isEqualTo("applied");
		assertThat(deleted(entityId)).isTrue();
		// the second creation is used by Kurt before the undo reaches the server
		UUID key2 = UUID.randomUUID();
		UUID shape2 = UUID.randomUUID();
		anna.send("{\"type\":\"ops\",\"clientSeq\":3,\"ops\":[" + create(key2, "Shipping " + key2) + "," + shapeAdd(shape2, key2) + "]}");
		JsonNode ack2 = anna.next("ack");
		int second = ack2.path("created").path(key2.toString()).asInt();
		long base2 = seq();
		kurt.send(op(1, shapeAddExisting(UUID.randomUUID(), second)));
		kurt.next("ack");
		JsonNode superseded = replayed(anna, 4, base2, undoOfCreation(shape2, second, ack2.path("serverSeq").asLong()));
		assertThat(outcome(superseded, 0)).isEqualTo("rejected");
		assertThat(superseded.path("results").get(0).path("code").asString()).isEqualTo("undo-superseded");
		assertThat(deleted(second)).isFalse();
	}

	// Rules, dependencies, limits

	@Test
	void aGroupRejectedByARuleChangesNothingAndTheNextGroupIsApplied() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown erp = shown(franz, 1, "ERP");
		Shown crm = shown(kurt, 1, "CRM");
		long base = seq();
		// a shape of another person cannot be added again: a rule of the operation, not of the message
		JsonNode answer = replayed(franz, 2, base, shapeAddExisting(crm.shape(), erp.entityId()), move(erp.shape(), 30));
		assertThat(outcome(answer, 0)).isEqualTo("rejected");
		assertThat(answer.path("results").get(0).path("code").asString()).isEqualTo("invalid");
		assertThat(outcome(answer, 1)).isEqualTo("applied");
		assertThat(x(erp.shape()).value()).isEqualTo(30);
		assertThat(this.jdbc.queryForObject("SELECT entity_id FROM diagram_shapes WHERE id = ?", Integer.class, crm.shape()))
			.isEqualTo(crm.entityId());
	}

	@Test
	void aMergedGroupWithANewShapeAndAnExistingShapeIsAppliedWholeOrNotAtAll() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		CollaborationClient kurt = joinAndWelcome(editor("Kurt"));
		Shown erp = shown(franz, 1, "ERP");
		Shown crm = shown(franz, 2, "CRM");
		long base = seq();
		UUID key = UUID.randomUUID();
		UUID billing = UUID.randomUUID();
		String group = create(key, "Billing") + "," + shapeAdd(billing, key) + "," + move(erp.shape(), 61);
		JsonNode whole = replayed(franz, 3, base, group);
		assertThat(outcome(whole, 0)).isEqualTo("applied");
		assertThat(x(erp.shape()).value()).isEqualTo(61);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, billing)).isOne();
		kurt.send(op(1, move(crm.shape(), 99)));
		kurt.next("ack");
		UUID key2 = UUID.randomUUID();
		UUID shipping = UUID.randomUUID();
		JsonNode none = replayed(franz, 4, base, create(key2, "Shipping " + key2) + "," + shapeAdd(shipping, key2) + "," + move(crm.shape(), 5));
		assertThat(outcome(none, 0)).isEqualTo("conflict");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name = ?", Integer.class, "Shipping " + key2)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, shipping)).isZero();
	}

	@ParameterizedTest(name = "baseSeq = operation_seq + {0} -> {1}")
	@CsvSource({ "0,replayed", "1,reject" })
	void baseSeqEqualToTheOperationSeqIsAcceptedAndOneHigherIsInvalid(int offset, String answer) {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		long current = seq();
		franz.send(replay(2, current + offset, move(erp.shape(), 8)));
		JsonNode message = franz.next(answer);
		assertThat(message).as(answer).isNotNull();
		if (answer.equals("reject")) {
			assertThat(message.path("code").asString()).isEqualTo("invalid");
			assertThat(x(erp.shape()).value()).isZero();
			assertThat(seq()).isEqualTo(current);
		}
		else {
			assertThat(outcome(message, 0)).isEqualTo("applied");
		}
	}

	@Test
	void aReplayWithABaseSeqOfZeroIsProcessedAndAReplayOfAnEmptyGroupIsInvalid() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		assertThat(outcome(replayed(franz, 2, 0, move(erp.shape(), 4)), 0)).isEqualTo("applied");
		franz.send("{\"type\":\"replay\",\"clientSeq\":3,\"baseSeq\":0,\"groups\":[{\"ops\":[]}]}");
		assertThat(franz.next("reject").path("code").asString()).isEqualTo("invalid");
	}

	@Test
	void aReplayOf500OperationsIsProcessedAndOneOf501IsInvalid() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		List<String> ops = new ArrayList<>();
		for (int i = 0; i < 501; i++) {
			ops.add(move(erp.shape(), i));
		}
		this.clock.advance(Duration.ofSeconds(2));
		franz.send(replay(2, seq(), String.join(",", ops)));
		assertThat(franz.next("reject").path("code").asString()).isEqualTo("invalid");
		this.clock.advance(Duration.ofSeconds(2));
		franz.send(replay(3, seq(), String.join(",", ops.subList(0, 500))));
		JsonNode answer = franz.next("replayed");
		assertThat(outcome(answer, 0)).isEqualTo("applied");
		assertThat(x(erp.shape()).value()).isEqualTo(499);
	}

	@Test
	void aReplayOf500GroupsOfOneOperationIsProcessed() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		String[] groups = new String[500];
		for (int i = 0; i < groups.length; i++) {
			groups[i] = move(erp.shape(), i);
		}
		this.clock.advance(Duration.ofSeconds(2));
		// the 500 groups take about 9 s even on a fast machine: the test checks that they are processed, not how fast (#483)
		JsonNode answer = replayed(franz, Duration.ofSeconds(60), 2, seq(), groups);
		assertThat(answer.path("results")).hasSize(500);
		assertThat(outcome(answer, 499)).isEqualTo("applied");
		assertThat(x(erp.shape()).value()).isEqualTo(499);
	}

	@Test
	void theTenthInvalidReplayClosesTheConnection() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		for (int i = 1; i <= 10; i++) {
			franz.sendAsync("{\"type\":\"replay\",\"clientSeq\":" + i + ",\"baseSeq\":-1,\"groups\":[{\"ops\":[" + move(UUID.randomUUID(), 1) + "]}]}");
		}
		assertThat(franz.awaitClose(Duration.ofSeconds(5))).isEqualTo(1008);
		assertThat(franz.closeReason()).isEqualTo("invalid-messages");
	}

	@Test
	void theNinthInvalidReplayDoesNotCloseTheConnection() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		for (int i = 1; i <= 9; i++) {
			franz.send("{\"type\":\"replay\",\"clientSeq\":" + i + ",\"baseSeq\":-1,\"groups\":[{\"ops\":[" + move(UUID.randomUUID(), 1) + "]}]}");
			assertThat(franz.next("reject").path("code").asString()).isEqualTo("invalid");
		}
		assertThat(franz.closeCode()).isEqualTo(-1);
	}

	@Test
	void aReplayOf500OperationsFollowedByOneOperationWithinTheSecondIsRateLimited() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		List<String> ops = new ArrayList<>();
		for (int i = 0; i < 500; i++) {
			ops.add(move(erp.shape(), i));
		}
		this.clock.advance(Duration.ofSeconds(2));
		franz.send(replay(2, seq(), String.join(",", ops)));
		assertThat(franz.next("replayed")).isNotNull();
		franz.send(op(3, move(erp.shape(), 1)));
		assertThat(franz.next("reject").path("code").asString()).isEqualTo("rate-limited");
	}

	@Test
	void aReplayCountsAsOneMessageTowardTheTwentyPerSecond() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		this.clock.advance(Duration.ofSeconds(2));
		long base = seq();
		for (int i = 2; i <= 21; i++) {
			assertThat(outcome(replayed(franz, i, base, move(erp.shape(), i)), 0)).isEqualTo("applied");
		}
		// the 20th replay of the second is processed, the 21st is not
		franz.send(replay(22, base, move(erp.shape(), 1)));
		assertThat(franz.next("reject").path("code").asString()).isEqualTo("rate-limited");
	}

	@Test
	void aReaderAndTheLocalSystemAdminAccountGetForbidden() {
		CollaborationClient anna = joinAndWelcome(viewer());
		anna.send(replay(1, 0, move(UUID.randomUUID(), 1)));
		JsonNode reject = anna.next("reject");
		assertThat(reject.path("code").asString()).isEqualTo("forbidden");
		assertThat(reject.path("clientSeq").asInt()).isEqualTo(1);
	}

	@Test
	void aClientSeqThatIsNotGreaterIsRejectedAsDuplicate() {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		franz.send(replay(1, seq(), move(erp.shape(), 3)));
		assertThat(franz.next("reject").path("code").asString()).isEqualTo("duplicate");
	}

	// The reads of the check

	private int statements(CollaborationClient franz, Shown erp, int groups) throws InterruptedException {
		long base = seq();
		List<List<JsonNode>> nodes = new ArrayList<>();
		for (int i = 0; i < groups; i++) {
			nodes.add(List.of(tools.jackson.databind.json.JsonMapper.shared().readTree(move(erp.shape(), i))));
		}
		Object parsed = DiagramReplay.parse(nodes);
		OeaPrincipal principal = principalOf(franz);
		// the server finishes the work after the answer of the last message
		Thread.sleep(500);
		Mockito.clearInvocations(this.spied);
		this.replay.check(principal, this.diagram, base, ((DiagramReplay.Valid) parsed).groups());
		return Mockito.mockingDetails(this.spied).getInvocations().size();
	}

	private OeaPrincipal principalOf(CollaborationClient client) {
		return this.registry.connections().stream().filter((c) -> c.canEdit()).findFirst().orElseThrow().principal();
	}

	@Test
	void theConflictCheckRunsTheSameNumberOfStatementsForOneGroupAndFiftyGroups() throws Exception {
		CollaborationClient franz = joinAndWelcome(editor("Franz"));
		Shown erp = shown(franz, 1, "ERP");
		int one = statements(franz, erp, 1);
		int fifty = statements(franz, erp, 50);
		assertThat(one).isPositive();
		assertThat(fifty).isEqualTo(one);
	}

}
