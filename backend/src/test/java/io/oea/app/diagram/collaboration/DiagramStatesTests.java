package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Design D2 and D7 of us-166-diagram-checkpoints: the reconstruction of a state from the operation log equals the view read at
 * that position, the position from which the log is complete, the query plan and the cost.
 */
class DiagramStatesTests extends CollaborationSessionTestBase {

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
	private DiagramStates states;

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

	private int entity(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, this.metatype, name);
	}

	private static String render(DiagramState state) {
		Map<String, Object> all = new TreeMap<>();
		for (var group : Map.of("s", state.shapes, "e", state.edges, "l", state.lines, "n", state.notes).entrySet()) {
			for (var element : group.getValue().entrySet()) {
				Map<String, String> attrs = new TreeMap<>();
				element.getValue().attrs.forEach((name, value) -> attrs.put(name, value.toString()));
				all.put(group.getKey() + element.getKey(), attrs);
			}
		}
		return all.toString();
	}

	private long send(CollaborationClient client, long clientSeq, String op) {
		client.send("{\"type\":\"op\",\"clientSeq\":" + clientSeq + ",\"op\":" + op + "}");
		for (int i = 0; i < 100; i++) {
			JsonNode message = client.next(java.time.Duration.ofMillis(200));
			if (message != null && ("ack".equals(message.path("type").asString()) || "reject".equals(message.path("type").asString()))) {
				assertThat(message.path("type").asString()).as(message.toString()).isEqualTo("ack");
				return message.path("serverSeq").asLong();
			}
		}
		throw new AssertionError("no answer to " + op);
	}

	@Test
	void theReconstructionEqualsTheViewAtEveryPositionOfThirtyOperations() {
		TestSession editor = current(this.principals.personWithIdpRole("enterprise-architect"));
		CollaborationClient client = joinAndWelcome(editor);
		List<UUID> shapes = new ArrayList<>();
		List<UUID> notes = new ArrayList<>();
		Map<Long, String> views = new TreeMap<>();
		long clientSeq = 1;
		for (int i = 0; i < 30; i++) {
			String op;
			switch (i % 6) {
				case 0 -> {
					UUID shape = UUID.randomUUID();
					shapes.add(shape);
					op = "{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"entityId\":" + entity("E" + i)
							+ ",\"x\":" + i + ",\"y\":0,\"width\":100,\"height\":40}";
				}
				case 1 -> op = "{\"kind\":\"shape.set\",\"target\":\"" + shapes.get(0) + "\",\"x\":" + (100 + i) + ",\"width\":"
						+ (50 + i) + "}";
				case 2 -> {
					UUID note = UUID.randomUUID();
					notes.add(note);
					op = "{\"kind\":\"note.add\",\"target\":\"" + note + "\",\"text\":\"T" + i
							+ "\",\"x\":1,\"y\":2,\"width\":160,\"height\":80}";
				}
				case 3 -> op = "{\"kind\":\"note.set\",\"target\":\"" + notes.get(0) + "\",\"text\":\"S" + i + "\",\"x\":" + i + "}";
				case 4 -> op = "{\"kind\":\"note.link\",\"target\":\"" + notes.get(0) + "\",\"shapeId\":\"" + shapes.get(shapes.size() - 1)
						+ "\"}";
				default -> {
					UUID shape = shapes.remove(shapes.size() - 1);
					op = "{\"kind\":\"shape.remove\",\"target\":\"" + shape + "\"}";
				}
			}
			this.clock.advance(java.time.Duration.ofSeconds(2));
			long seq = send(client, clientSeq++, op);
			views.put(seq, render(this.states.current(this.diagram)));
		}
		assertThat(views).hasSize(30);
		views.forEach((seq, view) -> assertThat(render(this.states.at(this.diagram, seq))).as("position " + seq).isEqualTo(view));
		long head = this.states.head(this.diagram);
		assertThat(render(this.states.at(this.diagram, head))).isEqualTo(render(this.states.current(this.diagram)));
	}

	@Test
	void thePositionFromWhichTheLogIsCompleteIsAcceptedAndTheOneBelowRefused() {
		this.jdbc.update("UPDATE diagrams SET operation_seq = 10, reconstructable_from_seq = 5 WHERE id = ?", this.diagram);
		assertThat(this.states.at(this.diagram, 5)).isNotNull();
		assertThatThrownBy(() -> this.states.at(this.diagram, 4)).isInstanceOfSatisfying(DiagramStateException.class,
				(ex) -> assertThat(ex.reason()).isEqualTo(DiagramStateException.Reason.STATE_NOT_RECONSTRUCTABLE));
	}

	@Test
	void aPositionAfterTheHeadIsRefused() {
		long head = this.states.head(this.diagram);
		assertThatThrownBy(() -> this.states.at(this.diagram, head + 1)).isInstanceOf(DiagramStateException.class);
	}

	@Test
	void theRangeIsReadByTheIndexOfTheLogAndOneHundredThousandRowsWithinFiveSeconds() {
		int entity = entity("Bulk");
		UUID shape = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (?, ?, ?, 0, 0, 100, 40, 0)""", shape, this.diagram, entity);
		long person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		long version = this.jdbc.queryForObject("""
				INSERT INTO diagram_versions (diagram_id, person_id, object_type, opened_at, last_operation_at, first_seq, last_seq,
				                              operation_count, idle_minutes, max_minutes)
				VALUES (?, ?, 'layout', now(), now(), 1, 100000, 100000, 5, 30) RETURNING id""", Long.class, this.diagram, person);
		this.jdbc.update("""
				INSERT INTO diagram_operations (diagram_id, server_seq, kind, target_type, target_id, attribute, old_value, new_value,
				                                person_id, applied_at, version_id)
				SELECT ?, g, 'shape.set', 'shape', ?, 'x', to_jsonb(g - 1), to_jsonb(g), ?, now(), ? FROM generate_series(1, 100000) g""",
				this.diagram, shape.toString(), person, version);
		this.jdbc.update("UPDATE diagrams SET operation_seq = 100000, reconstructable_from_seq = 0 WHERE id = ?", this.diagram);
		this.jdbc.execute("ANALYZE diagram_operations");
		String plan = String.join("\n", this.jdbc.queryForList("""
				EXPLAIN SELECT server_seq FROM diagram_operations WHERE diagram_id = '%s' AND server_seq > 5
				ORDER BY server_seq, COALESCE(attribute, ''), target_id""".formatted(this.diagram), String.class));
		assertThat(plan).contains("diagram_operations_seq");
		long start = System.nanoTime();
		DiagramState state = this.states.at(this.diagram, 0);
		assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(5000);
		assertThat(state.shapes.get(shape.toString()).get("x").asInt()).isZero();
	}

}
