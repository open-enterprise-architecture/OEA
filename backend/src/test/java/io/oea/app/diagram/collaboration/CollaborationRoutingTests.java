package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Spec diagram/diagram-connections, requirement "Course of a connection" (US-122; design D1 of us-122-connection-routing):
 * {@code edge.add} names the course, {@code edge.set} carries the points, the course or both, and the others receive
 * and the log keeps just the attributes the sender named.
 */
class CollaborationRoutingTests extends CollaborationSessionTestBase {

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

	private UUID flow;

	private int source;

	private int target;

	private int link;

	private UUID sourceShape = UUID.randomUUID();

	private UUID targetShape = UUID.randomUUID();

	@BeforeEach
	void model() {
		this.metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES (?::uuid, ?, 'AC') RETURNING id""", UUID.class,
				INSTANCE, "Component " + UUID.randomUUID());
		this.flow = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES (?::uuid, ?, true) RETURNING id""", UUID.class,
				INSTANCE, "Flow " + UUID.randomUUID());
		this.jdbc.update("""
				INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id)
				VALUES (?, 'source', ?), (?, 'target', ?)""", this.flow, this.metatype, this.flow, this.metatype);
		this.jdbc.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) SELECT viewpoint_id, ? FROM diagrams WHERE id = ?""",
				this.metatype, this.diagram);
		this.jdbc.update("""
				INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id)
				SELECT viewpoint_id, ? FROM diagrams WHERE id = ?""", this.flow, this.diagram);
		this.source = entity("ERP", this.metatype);
		this.target = entity("CRM", this.metatype);
		this.link = entity("feeds", this.flow);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				this.link, this.source, this.target);
	}

	private int entity(String name, UUID type) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, type, name);
	}

	private TestSession editor() {
		return current(this.principals.personWithIdpRole("enterprise-architect"));
	}

	private static String op(long clientSeq, String op) {
		return "{\"type\":\"op\",\"clientSeq\":" + clientSeq + ",\"op\":" + op + "}";
	}

	private String shapes() {
		return "{\"kind\":\"shape.add\",\"target\":\"" + this.sourceShape + "\",\"entityId\":" + this.source
				+ ",\"x\":0,\"y\":0,\"width\":100,\"height\":40},{\"kind\":\"shape.add\",\"target\":\"" + this.targetShape
				+ "\",\"entityId\":" + this.target + ",\"x\":300,\"y\":0,\"width\":100,\"height\":40}";
	}

	private String edgeAdd(UUID edge, String routing) {
		return "{\"kind\":\"edge.add\",\"target\":\"" + edge + "\",\"connectionId\":" + this.link + ",\"sourceShapeId\":\""
				+ this.sourceShape + "\",\"targetShapeId\":\"" + this.targetShape + "\",\"points\":[{\"x\":150,\"y\":50}]"
				+ ((routing == null) ? "" : ",\"routing\":" + routing) + "}";
	}

	private static String set(UUID edge, String fields) {
		return "{\"kind\":\"edge.set\",\"target\":\"" + edge + "\"" + fields + "}";
	}

	private CollaborationClient[] twoWithShapes() {
		CollaborationClient franz = joinAndWelcome(editor());
		CollaborationClient kurt = joinAndWelcome(editor());
		franz.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[" + shapes() + "]}");
		assertThat(franz.next("ack")).isNotNull();
		return new CollaborationClient[] { franz, kurt };
	}

	private String routingOf(UUID edge) {
		return this.jdbc.queryForObject("SELECT routing FROM diagram_edges WHERE id = ?", String.class, edge);
	}

	private String pointsOf(UUID edge) {
		return this.jdbc.queryForObject("SELECT points::text FROM diagram_edges WHERE id = ?", String.class, edge);
	}

	@ParameterizedTest
	@ValueSource(strings = { "straight", "curved", "orthogonal" })
	void anAddedEdgeStoresItsCourseAndTheOthersReceiveIt(String routing) {
		CollaborationClient[] clients = twoWithShapes();
		UUID edge = UUID.randomUUID();
		clients[0].send(op(2, edgeAdd(edge, "\"" + routing + "\"")));
		assertThat(clients[0].next("ack")).isNotNull();
		assertThat(routingOf(edge)).isEqualTo(routing);
		JsonNode applied = lastApplied(clients[1], "edge.add");
		assertThat(applied.path("op").path("routing").asString()).isEqualTo(routing);
	}

	private JsonNode lastApplied(CollaborationClient client, String kind) {
		JsonNode found = null;
		for (JsonNode message = client.next("applied"); message != null; message = client.next("applied")) {
			if (kind.equals(message.path("op").path("kind").asString())) {
				found = message;
			}
		}
		return found;
	}

	@ParameterizedTest
	@ValueSource(strings = { "null", "\"zigzag\"", "\"\"", "\"Curved\"", "5" })
	void anEdgeWithoutAValidCourseIsRejectedAndNothingIsStored(String routing) {
		CollaborationClient[] clients = twoWithShapes();
		UUID edge = UUID.randomUUID();
		clients[0].send(op(2, edgeAdd(edge, routing)));
		assertThat(clients[0].next("reject").path("code").asString()).isEqualTo("invalid");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_edges WHERE id = ?", Integer.class, edge)).isZero();
	}

	@Test
	void anEdgeWithoutACourseIsRejected() {
		CollaborationClient[] clients = twoWithShapes();
		clients[0].send(op(2, edgeAdd(UUID.randomUUID(), null)));
		assertThat(clients[0].next("reject").path("code").asString()).isEqualTo("invalid");
	}

	@Test
	void aCourseOnlySetKeepsThePointsAndNamesOnlyTheCourse() {
		CollaborationClient[] clients = twoWithShapes();
		UUID edge = UUID.randomUUID();
		clients[0].send(op(2, edgeAdd(edge, "\"straight\"")));
		clients[0].next("ack");
		String points = pointsOf(edge);
		clients[0].send(op(3, set(edge, ",\"routing\":\"curved\"")));
		JsonNode ack = clients[0].next("ack");
		assertThat(ack.path("old").get(0).path("routing").asString()).isEqualTo("straight");
		assertThat(ack.path("old").get(0).has("points")).isFalse();
		assertThat(routingOf(edge)).isEqualTo("curved");
		assertThat(pointsOf(edge)).isEqualTo(points);
		JsonNode applied = lastApplied(clients[1], "edge.set");
		assertThat(applied.path("op").path("routing").asString()).isEqualTo("curved");
		assertThat(applied.path("op").has("points")).isFalse();
		assertThat(this.jdbc.queryForList("SELECT attribute FROM diagram_operations WHERE target_id = ? AND kind = 'edge.set'",
				String.class, edge.toString())).containsExactly("routing");
	}

	@Test
	void aPointsOnlySetKeepsTheCourse() {
		CollaborationClient[] clients = twoWithShapes();
		UUID edge = UUID.randomUUID();
		clients[0].send(op(2, edgeAdd(edge, "\"orthogonal\"")));
		clients[0].next("ack");
		clients[0].send(op(3, set(edge, ",\"points\":[{\"x\":10,\"y\":20},{\"x\":30,\"y\":40}]")));
		JsonNode ack = clients[0].next("ack");
		assertThat(ack.path("old").get(0).has("routing")).isFalse();
		assertThat(routingOf(edge)).isEqualTo("orthogonal");
		assertThat(pointsOf(edge)).contains("10").contains("40");
		assertThat(this.jdbc.queryForList("SELECT attribute FROM diagram_operations WHERE target_id = ? AND kind = 'edge.set'",
				String.class, edge.toString())).containsExactly("points");
	}

	@Test
	void aSetWithBothChangesBothAndRestoresThemFromTheOldValues() {
		CollaborationClient[] clients = twoWithShapes();
		UUID edge = UUID.randomUUID();
		clients[0].send(op(2, edgeAdd(edge, "\"straight\"")));
		clients[0].next("ack");
		clients[0].send(op(3, set(edge, ",\"points\":[],\"routing\":\"curved\"")));
		JsonNode ack = clients[0].next("ack");
		assertThat(ack.path("old").get(0).path("routing").asString()).isEqualTo("straight");
		assertThat(ack.path("old").get(0).path("points")).hasSize(1);
		clients[0].send(op(4, set(edge, ",\"points\":[{\"x\":150,\"y\":50}],\"routing\":\"straight\"")));
		clients[0].next("ack");
		assertThat(routingOf(edge)).isEqualTo("straight");
		assertThat(pointsOf(edge)).contains("150");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", ",\"routing\":null", ",\"routing\":\"zigzag\"", ",\"points\":null" })
	void aSetWithNeitherOrAnInvalidValueIsRejectedAndChangesNothing(String fields) {
		CollaborationClient[] clients = twoWithShapes();
		UUID edge = UUID.randomUUID();
		clients[0].send(op(2, edgeAdd(edge, "\"orthogonal\"")));
		clients[0].next("ack");
		String points = pointsOf(edge);
		clients[0].send(op(3, set(edge, fields)));
		assertThat(clients[0].next("reject").path("code").asString()).isEqualTo("invalid");
		assertThat(routingOf(edge)).isEqualTo("orthogonal");
		assertThat(pointsOf(edge)).isEqualTo(points);
	}

	@Test
	void theOldValuesOfARemovalCarryTheCourse() {
		CollaborationClient[] clients = twoWithShapes();
		UUID edge = UUID.randomUUID();
		clients[0].send(op(2, edgeAdd(edge, "\"curved\"")));
		clients[0].next("ack");
		clients[0].send(op(3, "{\"kind\":\"edge.remove\",\"target\":\"" + edge + "\"}"));
		JsonNode ack = clients[0].next("ack");
		assertThat(ack.path("old").get(0).path("routing").asString()).isEqualTo("curved");
		assertThat(ack.path("old").get(0).path("points")).hasSize(1);

		// the undo as the client sends it: the old values, and the number of the removal
		String points = pointsText(ack.path("old").get(0));
		clients[0].send(op(4, "{\"kind\":\"edge.add\",\"target\":\"" + edge + "\",\"undoOf\":"
				+ ack.path("serverSeq").asLong() + "," + points));
		assertThat(clients[0].next("ack")).isNotNull();
		assertThat(routingOf(edge)).isEqualTo("curved");
		assertThat(pointsOf(edge)).contains("150");
	}

	/** The fields of an object without its opening brace, to follow others. */
	private static String pointsText(JsonNode old) {
		return old.toString().substring(1);
	}
}
