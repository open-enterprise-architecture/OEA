package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec diagram/collaboration-editing, requirement "Merge on reconnect", scenario "Limits of a replay" (US-164; design D4 of
 * us-164-offline-diagram-editing): the parsing of a {@code replay} message with both sides of every limit.
 */
class CollaborationReplayMessageTests {

	private static String move(int x) {
		return "{\"kind\":\"shape.set\",\"target\":\"" + UUID.randomUUID() + "\",\"x\":" + x + "}";
	}

	private static String group(int operations) {
		List<String> ops = new ArrayList<>();
		for (int i = 0; i < operations; i++) {
			ops.add(move(i));
		}
		return "{\"ops\":[" + String.join(",", ops) + "]}";
	}

	private static String groups(int groups, int operationsEach) {
		List<String> list = new ArrayList<>();
		for (int i = 0; i < groups; i++) {
			list.add(group(operationsEach));
		}
		return String.join(",", list);
	}

	private static String replay(String baseSeq, String groups) {
		return "{\"type\":\"replay\",\"clientSeq\":1,\"baseSeq\":" + baseSeq + ",\"groups\":[" + groups + "]}";
	}

	private static boolean valid(String payload) {
		return CollaborationMessages.parse(payload).orElse(null) instanceof CollaborationMessages.Replay;
	}

	@Test
	void aReplayIsReadWithItsGroups() {
		var parsed = CollaborationMessages.parse(replay("7", group(2) + "," + group(1)));
		assertThat(parsed).get().isInstanceOf(CollaborationMessages.Replay.class);
		var replay = (CollaborationMessages.Replay) parsed.get();
		assertThat(replay.clientSeq()).isEqualTo(1);
		assertThat(replay.baseSeq()).isEqualTo(7);
		assertThat(replay.groups()).hasSize(2);
		assertThat(replay.operations()).isEqualTo(3);
	}

	@ParameterizedTest(name = "{0} groups of {1} operations -> {2}")
	@CsvSource({ "1,500,true", "500,1,true", "250,2,true", "1,501,false", "2,251,false", "251,2,false", "1,1,true" })
	void theLimitOf500OperationsInAllAcceptsTheLastValidCountAndRejectsTheFirstInvalidOne(int groups, int each, boolean valid) {
		assertThat(valid(replay("0", groups(groups, each)))).isEqualTo(valid);
	}

	@Test
	void twoGroupsOf250And251OperationsAreInvalidAndOf250And250Valid() {
		assertThat(valid(replay("0", group(250) + "," + group(251)))).isFalse();
		assertThat(valid(replay("0", group(250) + "," + group(250)))).isTrue();
	}

	@Test
	void aGroupWithoutOperationsAndNoGroupsAreInvalid() {
		assertThat(valid(replay("0", "{\"ops\":[]}"))).isFalse();
		assertThat(valid(replay("0", group(1) + ",{\"ops\":[]}"))).isFalse();
		assertThat(valid(replay("0", ""))).isFalse();
		assertThat(valid(replay("0", "{}"))).isFalse();
		assertThat(valid(replay("0", "1"))).isFalse();
	}

	@Test
	void the500thGroupIsValidAndThe501stInvalid() {
		assertThat(valid(replay("0", groups(500, 1)))).isTrue();
		assertThat(valid(replay("0", groups(501, 1)))).isFalse();
	}

	@ParameterizedTest(name = "baseSeq {0} -> {1}")
	@CsvSource({ "0,true", "1,true", "-1,false", "1.5,false", "\"3\",false", "null,false" })
	void baseSeqIsAnIntegerFromZero(String baseSeq, boolean valid) {
		assertThat(valid(replay(baseSeq, group(1)))).isEqualTo(valid);
	}

	@Test
	void aMissingBaseSeqAndAMissingClientSeqAreInvalid() {
		assertThat(valid("{\"type\":\"replay\",\"clientSeq\":1,\"groups\":[" + group(1) + "]}")).isFalse();
		var parsed = CollaborationMessages.parse("{\"type\":\"replay\",\"baseSeq\":0,\"groups\":[" + group(1) + "]}");
		assertThat(parsed).get().isInstanceOf(CollaborationMessages.BadOperations.class);
		assertThat(((CollaborationMessages.BadOperations) parsed.get()).clientSeq()).isNull();
	}

	@Test
	void aBadReplayWithAClientSeqIsAnsweredWithItsNumber() {
		var parsed = CollaborationMessages.parse(replay("-1", group(1)));
		assertThat(parsed).get().isInstanceOf(CollaborationMessages.BadOperations.class);
		assertThat(((CollaborationMessages.BadOperations) parsed.get()).clientSeq()).isEqualTo(1L);
	}

	// the operations of the groups

	private static List<List<JsonNode>> groupsOf(String... ops) {
		List<JsonNode> list = new ArrayList<>();
		for (String op : ops) {
			list.add(JsonMapper.shared().readTree(op));
		}
		return List.of(list);
	}

	@ParameterizedTest(name = "undoOf on {0} -> {1}")
	@CsvSource({ "entity.delete,true", "shape.set,false", "shape.remove,false", "entity.set,false", "shape.add,false" })
	void undoOfIsAllowedOnAnEntityDeleteOnly(String kind, boolean valid) {
		String op = switch (kind) {
			case "entity.delete" -> "{\"kind\":\"entity.delete\",\"target\":\"5\",\"undoOf\":3}";
			case "shape.set" -> "{\"kind\":\"shape.set\",\"target\":\"" + UUID.randomUUID() + "\",\"x\":1,\"undoOf\":3}";
			case "shape.remove" -> "{\"kind\":\"shape.remove\",\"target\":\"" + UUID.randomUUID() + "\",\"undoOf\":3}";
			case "entity.set" -> "{\"kind\":\"entity.set\",\"target\":\"5\",\"attribute\":\"name\",\"value\":\"A\",\"undoOf\":3}";
			default -> "{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID()
					+ "\",\"entityId\":5,\"x\":1,\"y\":1,\"width\":10,\"height\":10,\"undoOf\":3}";
		};
		assertThat(DiagramReplay.parse(groupsOf(op))).isInstanceOf(valid ? DiagramReplay.Valid.class : DiagramReplay.Refused.class);
	}

	@ParameterizedTest(name = "x {0} -> {1}")
	@CsvSource({ "100000,true", "100000.01,false", "-100000,true", "-100000.01,false" })
	void anInvalidOperationInAGroupMakesTheMessageInvalidAndCountsTowardTheInvalidMessages(String x, boolean valid) {
		Object parsed = DiagramReplay.parse(groupsOf("{\"kind\":\"shape.set\",\"target\":\"" + UUID.randomUUID() + "\",\"x\":" + x + "}"));
		assertThat(parsed).isInstanceOf(valid ? DiagramReplay.Valid.class : DiagramReplay.Refused.class);
		if (!valid) {
			DiagramReplay.Refused refused = (DiagramReplay.Refused) parsed;
			assertThat(refused.rejected().code()).isEqualTo("invalid");
			assertThat(refused.counts()).isTrue();
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"kind\":\"nothing\",\"target\":\"1\"}", "[]", "3" })
	void anUnknownOperationIsInvalid(String op) {
		assertThat(DiagramReplay.parse(groupsOf(op))).isInstanceOf(DiagramReplay.Refused.class);
	}

}
