package io.oea.app.presence;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Spec platform/presence, requirements "Participants of an object", "Edited field" and "Limits of presence" (US-168 AC1,
 * AC3, AC8; REQ-197 AC2, AC4; design D3): who sees whom, the messages and their limits, and the markers of properties a
 * participant may not read.
 */
class PresenceSessionTests extends PresenceTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private ObjectKey solutionEntity() {
		return ObjectKey.solutionEntity(solution(), entity());
	}

	// participants

	@Test
	void twoPersonsSeeEachOtherWithDifferentColoursAndLeaveWhenTheyClose() {
		ObjectKey key = ObjectKey.catalog(catalog("instance", viewer()));
		CollaborationClient first = join(key, viewer());
		JsonNode firstWelcome = first.next("welcome");
		assertThat(firstWelcome.path("participants")).isEmpty();
		assertThat(firstWelcome.path("self").path("displayName").asString()).isNotBlank();
		TestSession franz = viewer();
		CollaborationClient second = join(key, franz);
		JsonNode secondWelcome = second.next("welcome");
		assertThat(secondWelcome.path("participants")).hasSize(1);
		JsonNode seen = first.next("joined").path("participant");
		assertThat(seen.path("personId").asLong()).isEqualTo(personId(franz));
		assertThat(seen.path("colour").asInt()).isNotEqualTo(firstWelcome.path("self").path("colour").asInt());
		second.close();
		assertThat(first.next("left").path("participantId").asString())
			.isEqualTo(participantId(secondWelcome).toString());
	}

	@Test
	void theSamePersonInTwoTabsKeepsOneColour() {
		ObjectKey key = ObjectKey.dashboard(dashboard("instance", viewer()));
		TestSession kurt = viewer();
		CollaborationClient observer = joinAndWelcome(key, viewer());
		JsonNode tab1 = join(key, kurt).next("welcome").path("self");
		JsonNode tab2 = join(key, kurt).next("welcome").path("self");
		assertThat(tab2.path("colour").asInt()).isEqualTo(tab1.path("colour").asInt());
		assertThat(tab2.path("participantId").asString()).isNotEqualTo(tab1.path("participantId").asString());
		JsonNode a = observer.next("joined").path("participant");
		JsonNode b = observer.next("joined").path("participant");
		assertThat(a.path("personId").asLong()).isEqualTo(b.path("personId").asLong());
		assertThat(a.path("colour").asInt()).isEqualTo(b.path("colour").asInt());
	}

	// limits

	@Test
	void fiftyConnectionsToAnObjectAreAcceptedAndThe51stClosesWithObjectFull() {
		ObjectKey key = ObjectKey.entity(entity());
		TestSession one = viewer();
		List<CollaborationClient> clients = new ArrayList<>();
		for (int i = 0; i < 50; i++) {
			clients.add(joinAndWelcome(key, one));
		}
		CollaborationClient fiftyFirst = join(key, one);
		assertThat(fiftyFirst.awaitClose(TEN)).isEqualTo(1013);
		assertThat(fiftyFirst.closeReason()).isEqualTo("object-full");
		assertThat(clients).allSatisfy((client) -> assertThat(client.closeCode()).isEqualTo(-1));
		assertThat(this.registry.connectionsOf(key)).hasSize(50);
		assertThat(type(join(ObjectKey.entity(entity()), one).next("welcome"))).isEqualTo("welcome");
	}

	// frames and invalid messages

	private static String padded(int bytes) {
		String message = "{\"type\":\"focus\",\"field\":\"name\"}";
		return message + " ".repeat(bytes - message.length());
	}

	@Test
	void aFrameOf1024BytesIsProcessedAndOneOf1025BytesClosesWith1009() {
		ObjectKey key = solutionEntity();
		CollaborationClient sender = joinAndWelcome(key, viewer());
		CollaborationClient observer = joinAndWelcome(key, viewer());
		sender.next("joined");
		sender.send(padded(1024));
		assertThat(focusOf(observer).path("field").asString()).isEqualTo("name");
		sender.send(padded(1025));
		assertThat(sender.awaitClose(TEN)).isEqualTo(1009);
	}

	@Test
	void theNinthInvalidMessageIsKeptAndTheTenthClosesWith1008() {
		ObjectKey key = solutionEntity();
		CollaborationClient sender = joinAndWelcome(key, viewer());
		CollaborationClient observer = joinAndWelcome(key, viewer());
		sender.next("joined");
		for (int i = 0; i < 9; i++) {
			sender.send("not json " + i);
		}
		focus(sender, "name");
		assertThat(focusOf(observer).path("field").asString()).isEqualTo("name");
		assertThat(sender.closeCode()).isEqualTo(-1);
		sender.send("{}");
		assertThat(sender.awaitClose(TEN)).isEqualTo(1008);
	}

	static Stream<Arguments> invalidMessages() {
		String uuid = UUID.randomUUID().toString();
		return Stream.of("{\"type\":\"focus\",\"field\":\"Name\"}", "{\"type\":\"focus\",\"field\":\"title\"}",
				"{\"type\":\"focus\",\"field\":\"value:\"}", "{\"type\":\"focus\",\"field\":\"value:abc\"}",
				"{\"type\":\"focus\",\"field\":\"value:" + uuid + "x\"}",
				"{\"type\":\"focus\",\"field\":\"name\",\"text\":\"Cost 5\"}", "{\"type\":\"focus\"}",
				"{\"type\":\"focus\",\"field\":7}", "{\"type\":\"pointer\",\"x\":1,\"y\":1}", "[]")
			.map(Arguments::of);
	}

	@ParameterizedTest
	@MethodSource("invalidMessages")
	void anInvalidMessageIsRelayedToNobodyAndCountsTowardsTheLimit(String message) {
		ObjectKey key = solutionEntity();
		CollaborationClient sender = joinAndWelcome(key, viewer());
		CollaborationClient observer = joinAndWelcome(key, viewer());
		sender.next("joined");
		for (int i = 0; i < 10; i++) {
			sender.send(message);
		}
		assertThat(sender.awaitClose(TEN)).isEqualTo(1008);
		assertThat(focusWithin(observer, Duration.ofMillis(300))).isNull();
	}

	@Test
	void aValueFieldWithAUuidIsValid() {
		ObjectKey key = solutionEntity();
		CollaborationClient sender = joinAndWelcome(key, viewer());
		CollaborationClient observer = joinAndWelcome(key, viewer());
		sender.next("joined");
		String field = "value:" + property("role-restricted", "viewer");
		focus(sender, field);
		assertThat(focusOf(observer).path("field").asString()).isEqualTo(field);
		focus(sender, null);
		assertThat(focusOf(observer).path("field").isNull()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "entity", "catalog", "dashboard" })
	void aFocusMessageOutsideTheDialogIsInvalidAndRelayedToNobody(String room) {
		TestSession owner = viewer();
		ObjectKey key = switch (room) {
			case "entity" -> ObjectKey.entity(entity());
			case "catalog" -> ObjectKey.catalog(catalog("instance", owner));
			default -> ObjectKey.dashboard(dashboard("instance", owner));
		};
		CollaborationClient sender = joinAndWelcome(key, viewer());
		CollaborationClient observer = joinAndWelcome(key, viewer());
		sender.next("joined");
		for (int i = 0; i < 9; i++) {
			focus(sender, "name");
		}
		assertThat(sender.closeCode()).isEqualTo(-1);
		focus(sender, "name");
		assertThat(sender.awaitClose(TEN)).isEqualTo(1008);
		assertThat(focusWithin(observer, Duration.ofMillis(300))).isNull();
	}

	// the limit of 10 focus messages per second

	@Test
	void tenFocusMessagesPerSecondAreRelayedAndTheLatestOfTheRestAtTheEndOfTheSecond() {
		ObjectKey key = solutionEntity();
		CollaborationClient sender = joinAndWelcome(key, viewer());
		CollaborationClient observer = joinAndWelcome(key, viewer());
		sender.next("joined");
		for (int i = 0; i < 10; i++) {
			focus(sender, (i % 2 == 0) ? "name" : "description");
		}
		for (int i = 0; i < 10; i++) {
			assertThat(focusOf(observer)).as("message " + (i + 1)).isNotNull();
		}
		focus(sender, "description");
		focus(sender, "name");
		assertThat(focusWithin(observer, Duration.ofMillis(400))).isNull();
		step(Duration.ofSeconds(1), sender, observer);
		assertThat(focusOf(observer).path("field").asString()).isEqualTo("name");
		assertThat(focusWithin(observer, Duration.ofMillis(300))).isNull();
	}

	@Test
	void theHeldBackMessageIsSentOnceAndANewSecondRelaysAgain() {
		ObjectKey key = solutionEntity();
		CollaborationClient sender = joinAndWelcome(key, viewer());
		CollaborationClient observer = joinAndWelcome(key, viewer());
		sender.next("joined");
		for (int i = 0; i < 11; i++) {
			focus(sender, (i % 2 == 0) ? "name" : "description");
		}
		for (int i = 0; i < 10; i++) {
			focusOf(observer);
		}
		step(Duration.ofSeconds(1), sender, observer);
		assertThat(focusOf(observer).path("field").asString()).isEqualTo("name");
		step(Duration.ofSeconds(1), sender, observer);
		assertThat(focusWithin(observer, Duration.ofMillis(300))).isNull();
		focus(sender, null);
		assertThat(focusOf(observer).path("field").isNull()).isTrue();
	}

	// markers of properties a participant may not read

	@Test
	void aMarkerOfAHiddenPropertyReachesNobodyWithoutTheRightNeitherInFocusNorInWelcome() {
		ObjectKey key = solutionEntity();
		String field = "value:" + property("role-restricted", "enterprise-architect");
		CollaborationClient kurt = joinAndWelcome(key, person("enterprise-architect"));
		CollaborationClient franz = joinAndWelcome(key, viewer());
		kurt.next("joined");
		focus(kurt, field);
		assertThat(focusWithin(franz, Duration.ofMillis(400))).isNull();
		JsonNode later = join(key, viewer()).next("welcome");
		assertThat(later.path("participants")).isNotEmpty();
		assertThat(later.toString()).doesNotContain(field);
		JsonNode architect = join(key, person("enterprise-architect")).next("welcome");
		assertThat(architect.toString()).contains(field);
	}

	@Test
	void aMarkerOfAHiddenPropertyIsWithdrawnWhenTheParticipantChangesToIt() {
		ObjectKey key = solutionEntity();
		String hidden = "value:" + property("role-restricted", "enterprise-architect");
		CollaborationClient kurt = joinAndWelcome(key, person("enterprise-architect"));
		CollaborationClient franz = joinAndWelcome(key, viewer());
		kurt.next("joined");
		focus(kurt, "name");
		assertThat(focusOf(franz).path("field").asString()).isEqualTo("name");
		focus(kurt, hidden);
		JsonNode withdrawn = focusOf(franz);
		assertThat(withdrawn.path("field").isNull()).isTrue();
		assertThat(withdrawn.toString()).doesNotContain(hidden);
	}

	@Test
	void aMarkerOfAConnectionScopedPropertyOutsideTheScopeOfTheReaderIsHidden() {
		ObjectKey key = solutionEntity();
		String field = "value:" + property("connection-scoped");
		CollaborationClient kurt = joinAndWelcome(key, person("enterprise-architect"));
		CollaborationClient franz = joinAndWelcome(key, viewer());
		kurt.next("joined");
		focus(kurt, field);
		assertThat(focusWithin(franz, Duration.ofMillis(400))).isNull();
		assertThat(join(key, viewer()).next("welcome").toString()).doesNotContain(field);
	}

	@Test
	void aHolderOfAnOverrideRoleIsToldAboutAHiddenProperty() {
		ObjectKey key = solutionEntity();
		String field = "value:" + property("role-restricted", "enterprise-architect");
		this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = (id = 'analyst')");
		this.permissions.evictAll();
		try {
			CollaborationClient kurt = joinAndWelcome(key, person("enterprise-architect"));
			CollaborationClient analyst = joinAndWelcome(key, person("analyst"));
			kurt.next("joined");
			focus(kurt, field);
			assertThat(focusOf(analyst).path("field").asString()).isEqualTo(field);
			assertThat(join(key, person("analyst")).next("welcome").toString()).contains(field);
		}
		finally {
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = false");
			this.permissions.evictAll();
		}
	}

	// nothing is stored or audited

	private Map<String, Long> rowCounts() {
		Map<String, Long> counts = new TreeMap<>();
		List<String> tables = this.jdbc.queryForList("""
				SELECT table_schema || '.' || table_name FROM information_schema.tables
				WHERE table_schema IN ('public', 'audit') AND table_type = 'BASE TABLE'""", String.class);
		for (String table : tables) {
			counts.put(table, this.jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class));
		}
		return counts;
	}

	@Test
	void joiningAndChangingTheFocusStoresAndAuditsNothing() {
		ObjectKey key = solutionEntity();
		UUID property = property("role-restricted", "viewer");
		TestSession kurt = person("enterprise-architect");
		TestSession franz = viewer();
		Map<String, Long> before = rowCounts();
		CollaborationClient first = joinAndWelcome(key, kurt);
		CollaborationClient second = joinAndWelcome(key, franz);
		first.next("joined");
		focus(first, "name");
		focusOf(second);
		focus(first, "description");
		focus(first, "value:" + property);
		focus(first, null);
		second.close();
		first.next("left");
		first.close();
		await("all left", () -> this.registry.connections().isEmpty());
		assertThat(rowCounts()).isEqualTo(before);
	}

}
