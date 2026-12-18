package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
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
 * Spec diagram/diagram-co-editing, requirement "Undo of own operations" (US-162 AC8; design D9): the undo of a creation with
 * the six rules that block it, the undo of other people's work, and the {@code access} messages after a change of rights
 * (design D10).
 */
class CollaborationUndoTests extends CollaborationSessionTestBase {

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
	void metatype() {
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

	private static String op(long clientSeq, String op) {
		return "{\"type\":\"op\",\"clientSeq\":" + clientSeq + ",\"op\":" + op + "}";
	}

	/** What a creation gesture produced: the entity, its shape and the numbers of both operations. */
	private record Gesture(int entityId, UUID shape, long createSeq, long shapeSeq) {
	}

	private Gesture create(CollaborationClient sender, long clientSeq, String name) {
		UUID key = UUID.randomUUID();
		UUID shape = UUID.randomUUID();
		sender.send("{\"type\":\"ops\",\"clientSeq\":" + clientSeq + ",\"ops\":[{\"kind\":\"entity.create\",\"target\":\"" + key
				+ "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\"" + this.metatype + "\",\"name\":\"" + name
				+ "\"},{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"newEntityKey\":\"" + key
				+ "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}]}");
		JsonNode ack = sender.next("ack");
		long first = ack.path("serverSeq").asLong();
		return new Gesture(ack.path("created").path(key.toString()).asInt(), shape, first, first + 1);
	}

	private String undoOfCreation(long clientSeq, Gesture gesture) {
		return "{\"type\":\"ops\",\"clientSeq\":" + clientSeq + ",\"ops\":[{\"kind\":\"shape.remove\",\"target\":\"" + gesture.shape()
				+ "\",\"undoOf\":" + gesture.shapeSeq() + "},{\"kind\":\"entity.delete\",\"target\":\"" + gesture.entityId()
				+ "\",\"undoOf\":" + gesture.createSeq() + "}]}";
	}

	private boolean deleted(int entityId) {
		return this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class, entityId);
	}

	private int newEntity(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, this.metatype, name);
	}

	// Positive case

	@Test
	void anOwnCreationNobodyUsedIsUndoneByASoftDeleteWithAnAuditEvent() {
		CollaborationClient anna = joinAndWelcome(editor());
		Gesture gesture = create(anna, 1, "Billing");
		anna.send(undoOfCreation(2, gesture));
		assertThat(anna.next("ack")).isNotNull();
		assertThat(deleted(gesture.entityId())).isTrue();
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'entity.deleted' AND target_id = ?
				AND details ->> 'reason' = 'undo-of-creation' AND (details ->> 'undoOf')::bigint = ?""", Integer.class,
				Integer.toString(gesture.entityId()), gesture.createSeq())).isEqualTo(1);
	}

	// Negative cases: the rules that block the undo of a creation

	/** Makes the creation used in one of the five ways of the rules 1 to 5 (rule 6 has its own test). */
	private void use(int rule, Gesture gesture) {
		switch (rule) {
			case 1 -> {
				CollaborationClient kurt = joinAndWelcome(editor());
				kurt.send(op(1, "{\"kind\":\"entity.set\",\"target\":\"" + gesture.entityId()
						+ "\",\"attribute\":\"name\",\"value\":\"Renamed by Kurt\"}"));
				assertThat(kurt.next("ack")).isNotNull();
			}
			case 2 -> {
				int connection = newEntity("Connection");
				this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
						connection, gesture.entityId(), newEntity("Other end"));
			}
			case 3 -> this.jdbc.update("INSERT INTO entities (metatype_id, name, created_by, parent_entity_id) VALUES (?, 'Child', (SELECT min(id) FROM persons), ?)",
					this.metatype, gesture.entityId());
			case 4 -> {
				CollaborationClient kurt = joinAndWelcome(editor());
				kurt.send(op(1, "{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"entityId\":" + gesture.entityId()
						+ ",\"x\":300,\"y\":0,\"width\":100,\"height\":40}"));
				assertThat(kurt.next("ack")).isNotNull();
			}
			case 5 -> {
				UUID reference = this.jdbc.queryForObject("""
						INSERT INTO property_definitions (name, sql_column_name, data_type, ref_metatype_id)
						VALUES (?, 'p_' || substr(md5(?), 1, 12), 'reference', ?) RETURNING id""", UUID.class,
						"Ref " + gesture.entityId(), "ref" + gesture.entityId(), this.metatype);
				this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_ref) VALUES (?, ?, ?)",
						newEntity("Referrer"), reference, gesture.entityId());
			}
			case 6 -> {
				UUID solution = this.jdbc.queryForObject("""
						INSERT INTO solutions (id, name, owner_id, created_by)
						VALUES (gen_random_uuid(), 'Solution ' || gen_random_uuid(), (SELECT min(id) FROM persons), (SELECT min(id) FROM persons))
						RETURNING id""", UUID.class);
				this.jdbc.update("""
						INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by)
						VALUES (gen_random_uuid(), ?, 'modified', ?, (SELECT min(id) FROM persons))""", solution, gesture.entityId());
			}
			default -> throw new IllegalArgumentException("rule " + rule);
		}
	}

	@ParameterizedTest(name = "rule {0} blocks the undo of a creation")
	@ValueSource(ints = { 1, 2, 3, 4, 5, 6 })
	void aUseOfTheCreationByAnotherChangeBlocksItsUndoAndChangesNothing(int rule) {
		CollaborationClient anna = joinAndWelcome(editor());
		Gesture gesture = create(anna, 1, "Billing " + rule);
		use(rule, gesture);
		int version = this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, gesture.entityId());
		anna.send(undoOfCreation(2, gesture));
		JsonNode reject = anna.next("reject");
		assertThat(reject.path("code").asString()).isEqualTo("undo-superseded");
		assertThat(deleted(gesture.entityId())).isFalse();
		assertThat(this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, gesture.entityId()))
			.isEqualTo(version);
		// the own shape is not removed either: the batch is atomic
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE id = ?", Integer.class,
				gesture.shape())).isEqualTo(1);
	}

	@Test
	void theRulesNameThePersonWhoChangedTheEntity() {
		CollaborationClient anna = joinAndWelcome(editor());
		Gesture gesture = create(anna, 1, "Billing");
		use(1, gesture);
		anna.send(undoOfCreation(2, gesture));
		JsonNode reject = anna.next("reject");
		assertThat(reject.path("person").asString()).isNotBlank();
	}

	@Test
	void anOpenIssueOfASolutionBlocksTheUndoWithEntityBlocked() {
		CollaborationClient anna = joinAndWelcome(editor());
		Gesture gesture = create(anna, 1, "Billing");
		UUID solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by)
				VALUES (gen_random_uuid(), 'Solution ' || gen_random_uuid(), (SELECT min(id) FROM persons), (SELECT min(id) FROM persons))
				RETURNING id""", UUID.class);
		// the violation still holds: a mandatory property of the metatype without a value
		UUID mandatory = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), 'string') RETURNING id""", UUID.class, "Owner " + solution, "owner" + solution);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'mandatory', DATE '2026-01-01', 'organization')""", this.metatype, mandatory);
		this.jdbc.update("""
				INSERT INTO solution_open_issues (id, solution_id, entity_id, field, property_def_id, kind)
				VALUES (gen_random_uuid(), ?, ?, 'owner', ?, 'mandatory-missing')""", solution, gesture.entityId(), mandatory);
		anna.send(undoOfCreation(2, gesture));
		assertThat(anna.next("reject").path("code").asString()).isEqualTo("entity-blocked");
		assertThat(deleted(gesture.entityId())).isFalse();
	}

	@Test
	void theCreationOfAnotherPersonAndAnEntityDeleteAreNotUndoable() {
		CollaborationClient anna = joinAndWelcome(editor());
		CollaborationClient kurt = joinAndWelcome(editor());
		Gesture gesture = create(anna, 1, "Billing");
		kurt.send(undoOfCreation(1, gesture));
		assertThat(kurt.next("reject").path("code").asString()).isEqualTo("not-undoable");
		assertThat(deleted(gesture.entityId())).isFalse();
		// the deletion from the repository cannot be taken back as an undo
		Gesture second = create(anna, 2, "Shipping");
		anna.send(op(3, "{\"kind\":\"entity.delete\",\"target\":\"" + second.entityId() + "\"}"));
		long deletion = anna.next("ack").path("serverSeq").asLong();
		anna.send(op(4, "{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"entityId\":" + second.entityId()
				+ ",\"x\":0,\"y\":0,\"width\":100,\"height\":40,\"undoOf\":" + deletion + "}"));
		assertThat(anna.next("reject").path("code").asString()).isEqualTo("not-undoable");
	}

	@Test
	void anEntityDeleteWithUndoOfOfAnOperationThatCreatedNothingIsNotUndoable() {
		CollaborationClient anna = joinAndWelcome(editor());
		Gesture gesture = create(anna, 1, "Billing");
		// undoOf names the shape, not the creation
		anna.send(op(2, "{\"kind\":\"entity.delete\",\"target\":\"" + gesture.entityId() + "\",\"undoOf\":" + gesture.shapeSeq() + "}"));
		JsonNode reject = anna.next("reject");
		assertThat(reject.path("code").asString()).as(reject.toString()).isEqualTo("not-undoable");
	}

	// Rule 6 and the soft delete: restoring is possible after an undone creation

	@Test
	void anUndoneCreationIsRestorableLikeAnyDeletedEntity() {
		CollaborationClient anna = joinAndWelcome(editor());
		Gesture gesture = create(anna, 1, "Billing");
		anna.send(undoOfCreation(2, gesture));
		anna.next("ack");
		assertThat(this.jdbc.queryForObject("SELECT deleted_by IS NOT NULL AND deleted_at IS NOT NULL FROM entities WHERE id = ?",
				Boolean.class, gesture.entityId())).isTrue();
	}

	// Access messages (design D10)

	@Test
	void theEndOfWriteAccessIsSentAsAccessMessageAndItsReturnToo() {
		TestSession session = current(this.principals.personWithIdpRoles("enterprise-architect", "viewer"));
		CollaborationClient client = joinAndWelcome(session);
		// no change: no message
		this.sweep.sweep();
		assertThat(client.quiet(Duration.ofMillis(300))).isTrue();
		this.jdbc.update("UPDATE session_idp_roles SET role_id = 'viewer' WHERE session_id = ? AND role_id = 'enterprise-architect'", session.sessionId());
		this.permissions.evictAll();
		this.sweep.sweep();
		assertThat(client.next("access").path("canEdit").asBoolean()).isFalse();
		// an operation is rejected as forbidden meanwhile
		client.send(op(1, "{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"entityId\":" + newEntity("X")
				+ ",\"x\":0,\"y\":0,\"width\":100,\"height\":40}"));
		assertThat(client.next("reject").path("code").asString()).isEqualTo("forbidden");
		this.jdbc.update("UPDATE session_idp_roles SET role_id = 'enterprise-architect' WHERE session_id = ? AND role_id = 'viewer' AND idp_group_mapping_id IN (SELECT idp_group_mapping_id FROM session_idp_roles WHERE session_id = ? ORDER BY derived_at LIMIT 1)", session.sessionId(), session.sessionId());
		this.permissions.evictAll();
		this.sweep.sweep();
		assertThat(client.next("access").path("canEdit").asBoolean()).isTrue();
		// unchanged again: nothing more
		this.sweep.sweep();
		assertThat(client.quiet(Duration.ofMillis(300))).isTrue();
	}

}
