package io.oea.app.diagram.collaboration;

import io.oea.app.shared.CollaborationColours;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Spec diagram/collaboration-session, requirements "Presence of participants" and "Limits of a session"
 * (US-161 AC1, AC2, AC7; REQ-197 AC1, AC4; REQ-202): participants, colours, the limits of every message,
 * the 10th invalid message, the frame size, the limit of 50 participants and the rate of pointer messages.
 */
class CollaborationPresenceTests extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private static final Duration QUIET = Duration.ofMillis(300);

	// Participants

	@Test
	void welcomeListsThePresentParticipantsAndJoinAndLeaveReachTheOthers() {
		CollaborationClient kurt = join(viewer());
		JsonNode kurtWelcome = kurt.next("welcome");
		assertThat(kurtWelcome.path("participants")).isEmpty();
		CollaborationClient michael = join(viewer());
		JsonNode michaelWelcome = michael.next("welcome");
		assertThat(michaelWelcome.path("participants")).hasSize(1);
		assertThat(michaelWelcome.path("participants").get(0).path("participantId").asString())
			.isEqualTo(kurtWelcome.path("self").path("participantId").asString());

		JsonNode joined = kurt.next("joined");
		assertThat(joined.path("participant").path("participantId").asString())
			.isEqualTo(michaelWelcome.path("self").path("participantId").asString());
		assertThat(joined.path("participant").path("displayName").asString()).isEqualTo("Holder of viewer");

		michael.close();
		JsonNode left = kurt.next("left");
		assertThat(left.path("participantId").asString())
			.isEqualTo(michaelWelcome.path("self").path("participantId").asString());
	}

	@Test
	void aParticipantNeverGetsItsOwnPointerOrSelection() {
		CollaborationClient kurt = joinAndWelcome(viewer());
		CollaborationClient michael = joinAndWelcome(viewer());
		kurt.next("joined");
		kurt.pointer(10, 20);
		kurt.send(selectionOf(2));
		assertThat(michael.next("pointer")).isNotNull();
		assertThat(michael.next("selection")).isNotNull();
		assertThat(kurt.quiet(QUIET)).isTrue();
	}

	@Test
	void aLateJoinerSeesTheCurrentSelectionsOfTheOthers() {
		CollaborationClient michael = joinAndWelcome(viewer());
		UUID shape = UUID.randomUUID();
		michael.selection(shape);
		// the selection reached the server before the next participant joins
		await("selection stored", () -> !this.registry.connections().getFirst().selection().isEmpty());
		CollaborationClient kurt = join(viewer());
		kurt.next("welcome");
		JsonNode selection = kurt.next("selection");
		assertThat(selection.path("shapeIds").get(0).asString()).isEqualTo(shape.toString());
	}

	// Colours

	private int colourOf(CollaborationClient client) {
		return client.next("welcome").path("self").path("colour").asInt();
	}

	@Test
	void thePersonKeepsTheColourInASecondConnection() {
		TestSession anna = viewer();
		int first = colourOf(join(anna));
		int second = colourOf(join(anna));
		assertThat(second).isEqualTo(first).isEqualTo(CollaborationColours.preferred(personId(anna)));
	}

	@Test
	void theLocalSystemAdminAccountGetsIndexZero() {
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES ('system-admin', 'entity:read')");
		try {
			this.permissions.evictAll();
			assertThat(colourOf(join(this.principals.systemAdmin()))).isZero();
		}
		finally {
			this.jdbc.update("DELETE FROM role_permissions WHERE role_id = 'system-admin' AND permission_id = 'entity:read'");
			this.permissions.evictAll();
		}
	}

	@ParameterizedTest
	@CsvSource({ "0, 1", "5, 6", "11, 0" })
	void aSecondPersonWhosePreferredIndexIsHeldGetsTheNextFreeOne(int preferred, int expected) {
		assertThat(colourOf(join(personWithResidue(preferred)))).isEqualTo(preferred);
		assertThat(colourOf(join(personWithResidue(preferred)))).isEqualTo(expected);
	}

	@Test
	void withAllTwelveIndicesHeldThe13thPersonGetsItsPreferredIndex() {
		Map<Integer, Integer> held = new LinkedHashMap<>();
		for (int residue = 0; residue < 12; residue++) {
			held.put(residue, colourOf(join(personWithResidue(residue))));
		}
		assertThat(held.values()).containsExactlyInAnyOrder(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
		assertThat(colourOf(join(personWithResidue(7)))).isEqualTo(7);
	}

	// Limits of a message

	private record Pair(String x, String y) {
	}

	private void relayed(String pointerJson, String x, String y) {
		CollaborationClient sender = joinAndWelcome(viewer());
		CollaborationClient receiver = joinAndWelcome(viewer());
		sender.next("joined");
		sender.send(pointerJson);
		JsonNode pointer = receiver.next("pointer");
		assertThat(pointer).as(pointerJson).isNotNull();
		assertThat(pointer.path("x").isNull()).isEqualTo(x == null);
		if (x != null) {
			assertThat(pointer.path("x").decimalValue()).isEqualByComparingTo(x);
			assertThat(pointer.path("y").decimalValue()).isEqualByComparingTo(y);
		}
	}

	/** The invalid message is ignored: the next message the receiver gets is the marker sent right after it. */
	private void ignored(String invalid) {
		CollaborationClient sender = joinAndWelcome(viewer());
		CollaborationClient receiver = joinAndWelcome(viewer());
		sender.next("joined");
		sender.send(invalid);
		sender.pointer(1, 1);
		JsonNode next = receiver.next();
		assertThat(type(next)).as(invalid).isEqualTo("pointer");
		assertThat(next.path("x").decimalValue()).as(invalid).isEqualByComparingTo("1");
	}

	@ParameterizedTest
	@CsvSource({ "-100000, -100000", "100000, 100000", "-100000, 100000", "12.34, 0", "12.340, 0", "0, -0.01",
			"1e2, 2.5E1" })
	void pointersWithinTheLimitsAreRelayed(String x, String y) {
		relayed("{\"type\":\"pointer\",\"x\":" + x + ",\"y\":" + y + "}", new java.math.BigDecimal(x).toPlainString(),
				new java.math.BigDecimal(y).toPlainString());
	}

	@Test
	void aPointerThatLeftTheCanvasIsRelayedAsNull() {
		relayed("{\"type\":\"pointer\",\"x\":null,\"y\":null}", null, null);
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"type\":\"pointer\",\"x\":-100000.01,\"y\":0}",
			"{\"type\":\"pointer\",\"x\":100000.01,\"y\":0}", "{\"type\":\"pointer\",\"x\":0,\"y\":-100000.01}",
			"{\"type\":\"pointer\",\"x\":0,\"y\":100000.01}", "{\"type\":\"pointer\",\"x\":12.345,\"y\":0}",
			"{\"type\":\"pointer\",\"x\":0,\"y\":12.345}", "{\"type\":\"pointer\",\"x\":1e6,\"y\":0}",
			"{\"type\":\"pointer\",\"x\":1,\"y\":null}", "{\"type\":\"pointer\",\"x\":\"1\",\"y\":2}",
			"{\"type\":\"pointer\",\"x\":1}", "{\"type\":\"unknown\"}", "{\"x\":1,\"y\":2}", "not json", "{\"type\":",
			"[1,2]", "\"pointer\"", "{\"type\":\"pointer\",\"x\":1,\"y\":2} trailing" })
	void invalidPointersAndOtherMessagesAreIgnored(String invalid) {
		ignored(invalid);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 1, 100 })
	void selectionsOfUpTo100ShapesAreRelayed(int count) {
		CollaborationClient sender = joinAndWelcome(viewer());
		CollaborationClient receiver = joinAndWelcome(viewer());
		sender.next("joined");
		sender.send(selectionOf(count));
		JsonNode selection = receiver.next("selection");
		assertThat(selection.path("shapeIds")).hasSize(count);
	}

	@Test
	void aSelectionOf101ShapesIsIgnored() {
		ignored(selectionOf(101));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"type\":\"selection\",\"shapeIds\":[\"not-a-uuid\"]}",
			"{\"type\":\"selection\",\"shapeIds\":[1]}", "{\"type\":\"selection\",\"shapeIds\":\"x\"}",
			"{\"type\":\"selection\"}", "{\"type\":\"selection\",\"shapeIds\":[\"1-1-1-1-1\"]}" })
	void invalidSelectionsAreIgnored(String invalid) {
		ignored(invalid);
	}

	@Test
	void the9thInvalidMessageKeepsTheConnectionAndThe10thClosesIt() {
		CollaborationClient sender = joinAndWelcome(viewer());
		CollaborationClient receiver = joinAndWelcome(viewer());
		sender.next("joined");
		for (int i = 0; i < 9; i++) {
			sender.send("not json");
		}
		sender.pointer(5, 5);
		assertThat(receiver.next("pointer").path("x").asInt()).isEqualTo(5);
		assertThat(sender.closeCode()).isEqualTo(-1);
		sender.send("not json");
		assertThat(sender.awaitClose(Duration.ofSeconds(10))).isEqualTo(1008);
		assertThat(sender.closeReason()).isEqualTo("invalid-messages");
		assertThat(receiver.next("left")).isNotNull();
	}

	// Size of a frame

	private static String paddedPointer(int bytes) {
		String message = "{\"type\":\"pointer\",\"x\":7,\"y\":7}";
		return message + " ".repeat(bytes - message.length());
	}

	@Test
	void aFrameOf262144BytesIsAcceptedAndOneOf262145BytesClosesTheConnection() {
		CollaborationClient sender = joinAndWelcome(viewer());
		CollaborationClient receiver = joinAndWelcome(viewer());
		sender.next("joined");
		sender.send(paddedPointer(262_144));
		assertThat(receiver.next("pointer").path("x").asInt()).isEqualTo(7);
		assertThat(sender.closeCode()).isEqualTo(-1);
		sender.send(paddedPointer(262_145));
		assertThat(sender.awaitClose(Duration.ofSeconds(10))).isEqualTo(1009);
		assertThat(receiver.next("left")).isNotNull();
	}

	// Limits of participants and rate

	@Test
	void the50thParticipantJoinsAndThe51stIsClosedWithDiagramFullWithoutAJoined() {
		TestSession anna = viewer();
		CollaborationClient first = joinAndWelcome(anna);
		List<CollaborationClient> others = new ArrayList<>();
		for (int i = 1; i < 50; i++) {
			CollaborationClient client = joinAndWelcome(anna);
			others.add(client);
		}
		assertThat(connections()).isEqualTo(50);
		// the first participant heard of the 49 joins and of no other
		for (int i = 1; i < 50; i++) {
			assertThat(type(first.next())).isEqualTo("joined");
		}
		CollaborationClient refused = join(anna);
		assertThat(refused.awaitClose(Duration.ofSeconds(10))).isEqualTo(1013);
		assertThat(refused.closeReason()).isEqualTo("diagram-full");
		assertThat(refused.quiet(QUIET)).isTrue();
		assertThat(first.quiet(QUIET)).isTrue();
		assertThat(connections()).isEqualTo(50);
		// a place becomes free again
		others.getFirst().close();
		await("left", () -> connections() == 49);
		assertThat(colourOf(join(anna))).isGreaterThanOrEqualTo(0);
	}

	@Test
	void thirtyPointersPerSecondAreRelayedThe31stIsDroppedAndTheNextSecondRelaysAgain() {
		CollaborationClient sender = joinAndWelcome(viewer());
		CollaborationClient receiver = joinAndWelcome(viewer());
		sender.next("joined");
		for (int i = 1; i <= 31; i++) {
			sender.pointer(i, i);
		}
		// not rate limited, so it tells that the 31st pointer was handled before it
		sender.send(selectionOf(0));
		for (int i = 1; i <= 30; i++) {
			assertThat(receiver.next("pointer").path("x").asInt()).isEqualTo(i);
		}
		assertThat(type(receiver.next())).isEqualTo("selection");
		assertThat(sender.closeCode()).isEqualTo(-1);

		this.clock.advance(Duration.ofSeconds(1));
		sender.pointer(99, 99);
		assertThat(receiver.next("pointer").path("x").asInt()).isEqualTo(99);
	}

	// Nothing is stored

	@Test
	void aSessionWithPointersAndSelectionsLeavesNoRowAndNoAuditEvent() {
		TestSession kurt = viewer();
		TestSession michael = viewer();
		Map<String, Long> before = rowCounts();
		CollaborationClient a = joinAndWelcome(kurt);
		CollaborationClient b = joinAndWelcome(michael);
		a.next("joined");
		for (int i = 0; i < 5; i++) {
			a.pointer(i, i);
			b.send(selectionOf(3));
		}
		assertThat(b.next("pointer")).isNotNull();
		assertThat(a.next("selection")).isNotNull();
		a.close();
		b.close();
		await("closed", () -> connections() == 0);
		assertThat(rowCounts()).isEqualTo(before);
	}

	/** The number of rows of every table of the schemas {@code public} and {@code audit}. */
	private Map<String, Long> rowCounts() {
		Map<String, Long> counts = new LinkedHashMap<>();
		List<String> tables = this.jdbc.queryForList("""
				SELECT table_schema || '.' || table_name FROM information_schema.tables
				WHERE table_schema IN ('public', 'audit') AND table_type = 'BASE TABLE' ORDER BY 1""", String.class);
		for (String table : tables) {
			counts.put(table, this.jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class));
		}
		return counts;
	}

}
