package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import tools.jackson.databind.JsonNode;

/**
 * Spec diagram/diagram-co-editing (US-162; design D2, D3 of us-162-diagram-co-editing): operations of a session with real
 * clients: the answer to the sender, the delivery to the others, the rights, the limits with both sides of each boundary
 * and the order of the numbers.
 */
class CollaborationEditingTests extends CollaborationSessionTestBase {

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

	private long personSeed;

	@BeforeEach
	void viewpointAndMetatype() {
		this.metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES (?::uuid, ?, 'AC') RETURNING id""", UUID.class,
				INSTANCE, "Component " + UUID.randomUUID());
		this.jdbc.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id)
				SELECT viewpoint_id, ? FROM diagrams WHERE id = ?""", this.metatype, this.diagram);
		this.jdbc.update("UPDATE system_settings SET collaboration_version_idle_minutes = 2 WHERE id = 1");
	}

	private TestSession editor() {
		return current(this.principals.personWithIdpRole("enterprise-architect"));
	}

	private int entity(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, this.metatype, name);
	}

	private static String shapeAdd(UUID shape, int entityId, String x, String width) {
		return "{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"entityId\":" + entityId + ",\"x\":" + x
				+ ",\"y\":0,\"width\":" + width + ",\"height\":40}";
	}

	private static String op(long clientSeq, String op) {
		return "{\"type\":\"op\",\"clientSeq\":" + clientSeq + ",\"op\":" + op + "}";
	}

	private CollaborationClient editorJoined(TestSession session) {
		CollaborationClient client = joinAndWelcome(session);
		return client;
	}

	// Positive case

	@Test
	void anAcceptedOperationIsAnsweredToTheSenderAndDeliveredToTheOthersInOrder() {
		CollaborationClient sender = editorJoined(editor());
		CollaborationClient other = editorJoined(editor());
		sender.next("joined");
		UUID shape = UUID.randomUUID();
		sender.send(op(1, shapeAdd(shape, entity("Billing"), "10", "100")));
		JsonNode ack = sender.next("ack");
		assertThat(ack.path("clientSeq").asInt()).isEqualTo(1);
		JsonNode applied = other.next("applied");
		assertThat(applied.path("serverSeq").asLong()).isEqualTo(ack.path("serverSeq").asLong());
		assertThat(applied.path("op").path("target").asString()).isEqualTo(shape.toString());
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, shape))
			.isEqualTo(1);
		UUID second = UUID.randomUUID();
		sender.send(op(2, shapeAdd(second, entity("Shipping"), "10", "100")));
		assertThat(sender.next("ack").path("serverSeq").asLong()).isEqualTo(ack.path("serverSeq").asLong() + 1);
	}

	// Negative cases

	@Test
	void aViewerCannotEditAndItsOperationChangesNothing() {
		CollaborationClient viewer = joinAndWelcome(viewer());
		UUID shape = UUID.randomUUID();
		viewer.send(op(1, shapeAdd(shape, entity("Billing"), "10", "100")));
		JsonNode reject = viewer.next("reject");
		assertThat(reject.path("code").asString()).isEqualTo("forbidden");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class, shape))
			.isZero();
	}

	@Test
	void aClientSeqThatIsNotGreaterThanTheLastIsRejectedAsDuplicate() {
		CollaborationClient sender = editorJoined(editor());
		sender.send(op(5, shapeAdd(UUID.randomUUID(), entity("A"), "1", "100")));
		sender.next("ack");
		sender.send(op(5, shapeAdd(UUID.randomUUID(), entity("B"), "1", "100")));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("duplicate");
	}

	// Boundaries of the geometry: the last valid and the first invalid value

	@ParameterizedTest(name = "x {0} width {1} -> {2}")
	@CsvSource({ "100000,100,ack", "-100000,100,ack", "100000.01,100,reject", "-100000.01,100,reject",
			"10,1,ack", "10,0,reject", "10,10000,ack", "10,10001,reject", "10.123,100,reject" })
	void theGeometryLimitsAcceptTheLastValidValueAndRejectTheFirstInvalidOne(String x, String width, String answer) {
		CollaborationClient sender = editorJoined(editor());
		sender.send(op(1, shapeAdd(UUID.randomUUID(), entity("Limit " + UUID.randomUUID()), x, width)));
		JsonNode message = sender.next(answer);
		assertThat(message).as("answer " + answer).isNotNull();
		if (answer.equals("reject")) {
			assertThat(message.path("code").asString()).isEqualTo("invalid");
		}
	}

	@Test
	void aBatchOf500OperationsIsAcceptedAndOneOf501IsRejectedAsInvalid() {
		CollaborationClient sender = editorJoined(editor());
		int entityId = entity("Batch");
		UUID shape = UUID.randomUUID();
		sender.send(op(1, shapeAdd(shape, entityId, "0", "100")));
		sender.next("ack");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		sender.send(batch(2, shape, 500));
		JsonNode answer = sender.next("ack");
		assertThat(answer).as("ack").isNotNull();
		assertThat(answer.path("lastServerSeq").asLong() - answer.path("serverSeq").asLong()).isEqualTo(499);
		this.clock.advance(java.time.Duration.ofSeconds(2));
		sender.send(batch(3, shape, 501));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("invalid");
	}

	// Tombstones and undo

	private static String shapeSet(UUID shape, String x, Long undoOf) {
		return "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":" + x
				+ ((undoOf == null) ? "" : ",\"undoOf\":" + undoOf) + "}";
	}

	@Test
	void anOperationOnARemovedShapeIsRejectedAsDeleted() {
		CollaborationClient anna = editorJoined(editor());
		CollaborationClient kurt = editorJoined(editor());
		UUID shape = UUID.randomUUID();
		anna.send(op(1, shapeAdd(shape, entity("Billing"), "10", "100")));
		anna.next("ack");
		anna.send(op(2, "{\"kind\":\"shape.remove\",\"target\":\"" + shape + "\"}"));
		anna.next("ack");
		kurt.send(op(1, shapeSet(shape, "20", null)));
		assertThat(kurt.next("reject").path("code").asString()).isEqualTo("deleted");
	}

	@Test
	void anOwnChangeIsUndoneAndAnUndoAfterAnotherPersonChangedTheSameAttributeIsRejected() {
		CollaborationClient anna = editorJoined(editor());
		CollaborationClient kurt = editorJoined(editor());
		UUID shape = UUID.randomUUID();
		anna.send(op(1, shapeAdd(shape, entity("Billing"), "10", "100")));
		anna.next("ack");
		anna.send(op(2, shapeSet(shape, "50", null)));
		long moved = anna.next("ack").path("serverSeq").asLong();
		anna.send(op(3, shapeSet(shape, "10", moved)));
		anna.next("ack");
		assertThat(this.jdbc.queryForObject("SELECT x_pt FROM diagram_shapes WHERE id = ?", java.math.BigDecimal.class, shape)
			.intValue()).isEqualTo(10);
		anna.send(op(4, shapeSet(shape, "60", null)));
		long second = anna.next("ack").path("serverSeq").asLong();
		kurt.send(op(1, shapeSet(shape, "70", null)));
		kurt.next("ack");
		anna.send(op(5, shapeSet(shape, "10", second)));
		assertThat(anna.next("reject").path("code").asString()).isEqualTo("undo-superseded");
		assertThat(this.jdbc.queryForObject("SELECT x_pt FROM diagram_shapes WHERE id = ?", java.math.BigDecimal.class, shape)
			.intValue()).isEqualTo(70);
	}

	private static String batch(long clientSeq, UUID shape, int count) {
		StringBuilder ops = new StringBuilder();
		for (int i = 0; i < count; i++) {
			if (i > 0) {
				ops.append(',');
			}
			ops.append("{\"kind\":\"shape.set\",\"target\":\"").append(shape).append("\",\"x\":").append(i % 50).append('}');
		}
		return "{\"type\":\"ops\",\"clientSeq\":" + clientSeq + ",\"ops\":[" + ops + "]}";
	}


	// Rate limits (design D1): 20 messages and 500 operations per second and connection

	private String shapeMove(long clientSeq, UUID shape, int x) {
		return op(clientSeq, shapeSet(shape, Integer.toString(x), null));
	}

	@Test
	void twentyMessagesWithinOneSecondAreAppliedAndTheTwentyFirstIsRejectedAsRateLimited() {
		CollaborationClient sender = editorJoined(editor());
		UUID shape = UUID.randomUUID();
		sender.send(op(1, shapeAdd(shape, entity("Rate"), "0", "100")));
		sender.next("ack");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		for (int i = 0; i < 20; i++) {
			sender.send(shapeMove(2 + i, shape, i));
			assertThat(sender.next("ack")).as("message " + (i + 1)).isNotNull();
		}
		sender.send(shapeMove(22, shape, 21));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("rate-limited");
		// the next second
		this.clock.advance(java.time.Duration.ofSeconds(1));
		sender.send(shapeMove(23, shape, 22));
		assertThat(sender.next("ack")).isNotNull();
	}

	@Test
	void twoBatchesOf250AreAppliedAndTheNextOperationOfTheSameSecondIsRejectedAsRateLimited() {
		CollaborationClient sender = editorJoined(editor());
		UUID shape = UUID.randomUUID();
		sender.send(op(1, shapeAdd(shape, entity("Rate"), "0", "100")));
		sender.next("ack");
		this.clock.advance(java.time.Duration.ofSeconds(2));
		sender.send(batch(2, shape, 250));
		assertThat(sender.next("ack")).isNotNull();
		sender.send(batch(3, shape, 250));
		assertThat(sender.next("ack")).isNotNull();
		sender.send(shapeMove(4, shape, 5));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("rate-limited");
		this.clock.advance(java.time.Duration.ofSeconds(1));
		sender.send(shapeMove(5, shape, 6));
		assertThat(sender.next("ack")).isNotNull();
	}

	// Keys of new entities (design D2): valid for 59 seconds, expired at 60

	private static String createOp(UUID key, UUID metatype, String name) {
		return "{\"kind\":\"entity.create\",\"target\":\"" + key + "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\"" + metatype
				+ "\",\"name\":\"" + name + "\"}";
	}

	@ParameterizedTest(name = "a key {0} seconds after its creation -> {1}")
	@CsvSource({ "59,ack", "60,reject" })
	void aKeyOfAnEntityCreatedEarlierIsKnownFor59SecondsAndNotAt60(int seconds, String answer) {
		CollaborationClient sender = editorJoined(editor());
		UUID key = UUID.randomUUID();
		sender.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[" + createOp(key, this.metatype, "Keyed") + ",{\"kind\":\"shape.add\",\"target\":\""
				+ UUID.randomUUID() + "\",\"newEntityKey\":\"" + key + "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}]}");
		sender.next("ack");
		this.clock.advance(java.time.Duration.ofSeconds(seconds));
		sender.send(op(2, "{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"newEntityKey\":\"" + key
				+ "\",\"x\":10,\"y\":0,\"width\":100,\"height\":40}"));
		JsonNode message = sender.next(answer);
		assertThat(message).isNotNull();
		if (answer.equals("reject")) {
			assertThat(message.path("code").asString()).isEqualTo("invalid");
		}
	}

	// The limit of shapes per diagram (design D3, step 7)

	@Test
	void the2000thShapeIsAppliedAndThe2001stIsRejectedAsLimit() {
		CollaborationClient sender = editorJoined(editor());
		int entityId = entity("Many");
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				SELECT gen_random_uuid(), ?, ?, 0, 0, 100, 40, n FROM generate_series(1, 1999) n""", this.diagram, entityId);
		sender.send(op(1, shapeAdd(UUID.randomUUID(), entityId, "1", "100")));
		assertThat(sender.next("ack")).isNotNull();
		this.clock.advance(java.time.Duration.ofSeconds(2));
		sender.send(op(2, shapeAdd(UUID.randomUUID(), entityId, "2", "100")));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("limit");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE diagram_id = ?", Integer.class, this.diagram))
			.isEqualTo(2000);
	}

	// Mandatory values (design D3): the server keeps the rule, an incomplete entity is changed by a complete batch

	private UUID mandatory(String name) {
		UUID property = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), 'string') RETURNING id""", UUID.class, name + " " + this.metatype,
				name + this.metatype);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'mandatory', DATE '2026-01-01', 'organization')""", this.metatype, property);
		return property;
	}

	private String setValue(int entityId, UUID property, String value) {
		return "{\"kind\":\"entity.set\",\"target\":\"" + entityId + "\",\"attribute\":\"value:" + property + "\",\"value\":"
				+ ((value == null) ? "null" : "\"" + value + "\"") + "}";
	}

	@Test
	void anIncompleteEntityIsChangedOnlyByABatchThatLeavesItComplete() {
		UUID owner = mandatory("Owner");
		UUID steward = mandatory("Steward");
		CollaborationClient sender = editorJoined(editor());
		int incomplete = entity("Incomplete");
		sender.send(op(1, shapeAdd(UUID.randomUUID(), incomplete, "0", "100")));
		sender.next("ack");
		// one of two mandatory values: rejected, nothing stored
		sender.send(op(2, setValue(incomplete, owner, "Anna")));
		JsonNode reject = sender.next("reject");
		assertThat(reject.path("code").asString()).isEqualTo("MANDATORY_MISSING");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_property_values WHERE entity_id = ?", Integer.class, incomplete)).isZero();
		// both values in one batch: applied as one entity version
		int version = this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, incomplete);
		sender.send("{\"type\":\"ops\",\"clientSeq\":3,\"ops\":[" + setValue(incomplete, owner, "Anna") + "," + setValue(incomplete, steward, "Berta") + "]}");
		assertThat(sender.next("ack")).isNotNull();
		assertThat(this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, incomplete)).isEqualTo(version + 1);
		// clearing a present mandatory value is rejected
		sender.send(op(4, setValue(incomplete, owner, null)));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("MANDATORY_MISSING");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_property_values WHERE entity_id = ?", Integer.class, incomplete)).isEqualTo(2);
	}

}
