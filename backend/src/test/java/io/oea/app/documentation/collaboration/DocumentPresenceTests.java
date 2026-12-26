package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Spec documentation/document-co-editing, presence (task 2.6, design D8): cursors and pointers, their limits, the chapter they stay in, and that nothing is stored. */
class DocumentPresenceTests extends DocumentTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private ObjectNode pointer(double x, double y, int block) {
		ObjectNode node = message("pointer").put("block", block);
		node.put("x", x);
		node.put("y", y);
		return node;
	}

	@ParameterizedTest
	@CsvSource({ "256,true", "257,false" })
	void aCursorOfPositionsOf256BytesIsRelayedAndOneOf257IsNot(int bytes, boolean relayed) {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		send(anna, message("cursor").put("anchor", data(bytes)).put("head", data(8)));
		if (relayed) {
			JsonNode cursor = ben.next("cursor");
			assertThat(cursor.path("anchor").asString()).isEqualTo(data(bytes));
			assertThat(cursor.path("participantId").asString()).isNotEmpty();
		}
		else {
			assertThat(within(ben, "cursor", Duration.ofMillis(500))).isNull();
		}
	}

	@ParameterizedTest
	@CsvSource({ "256,true", "257,false" })
	void aPointerPositionOf256BytesIsRelayedAndOneOf257IsNot(int bytes, boolean relayed) {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		send(anna, pointer(0.5, 0.5, 3).put("position", data(bytes)));
		if (relayed) {
			assertThat(ben.next("pointer").path("position").asString()).isEqualTo(data(bytes));
		}
		else {
			assertThat(within(ben, "pointer", Duration.ofMillis(500))).isNull();
		}
	}

	@ParameterizedTest
	@CsvSource({ "0.0,true", "1.0,true", "-0.01,false", "1.01,false" })
	void aFractionFrom0To1IsRelayedAndOneOutsideIsNot(double fraction, boolean relayed) {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		send(anna, pointer(fraction, 0.5, 1));
		assertThat(within(ben, "pointer", Duration.ofMillis(relayed ? 5000 : 500)) != null).isEqualTo(relayed);
		send(anna, pointer(0.5, fraction, 1));
		assertThat(within(ben, "pointer", Duration.ofMillis(relayed ? 5000 : 500)) != null).isEqualTo(relayed);
	}

	@ParameterizedTest
	@CsvSource({ "0,true", "100000,true", "100001,false", "-1,false" })
	void aBlockIndexFrom0To100000IsRelayed(int block, boolean relayed) {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		send(anna, pointer(0.5, 0.5, block));
		assertThat(within(ben, "pointer", Duration.ofMillis(relayed ? 5000 : 500)) != null).isEqualTo(relayed);
	}

	@Test
	void aPointerOrCursorCannotNameAnotherParticipantOrCarryOtherFields() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		// the sender is told of others only, not of itself
		assertThat(within(ben, "joined", Duration.ofMillis(300))).isNull();
		String benId = anna.next("joined").path("participant").path("participantId").asString();
		String other = UUID.randomUUID().toString();
		enter(anna, true);
		enter(ben, true);
		send(ben, pointer(0.5, 0.5, 1).put("participantId", other).put("extra", "text"));
		JsonNode pointer = anna.next("pointer");
		assertThat(pointer.path("participantId").asString()).isEqualTo(benId);
		assertThat(pointer.has("extra")).isFalse();
		send(ben, message("cursor").put("anchor", data(8)).put("head", data(8)).put("participantId", other).put("extra", "text"));
		JsonNode cursor = anna.next("cursor");
		assertThat(cursor.path("participantId").asString()).isEqualTo(benId);
		assertThat(cursor.has("extra")).isFalse();
	}

	@Test
	void aReaderSendsOnlyTheBlockIndexAndNoPositionAndItsCursorIsNotRelayed() {
		CollaborationClient anna = join(writer());
		CollaborationClient reader = join(reader());
		enter(anna, true);
		enter(reader, false);
		send(reader, pointer(0.25, 0.75, 4).put("position", data(8)));
		JsonNode seen = anna.next("pointer");
		assertThat(seen.path("block").asInt()).isEqualTo(4);
		assertThat(seen.path("position").isNull()).isTrue();
		send(reader, message("cursor").put("anchor", data(8)).put("head", data(8)));
		assertThat(within(anna, "cursor", Duration.ofMillis(500))).isNull();
	}

	@Test
	void readersSeeThePointersOfWritersButNotTheirTextCursors() {
		CollaborationClient anna = join(writer());
		CollaborationClient reader = join(reader());
		enter(anna, true);
		enter(reader, false);
		send(anna, message("cursor").put("anchor", data(8)).put("head", data(8)));
		assertThat(within(reader, "cursor", Duration.ofMillis(500))).isNull();
		send(anna, pointer(0.5, 0.5, 1));
		assertThat(reader.next("pointer")).isNotNull();
	}

	@ParameterizedTest
	@CsvSource({ "30,0", "31,1" })
	void aConnectionSends30PointersPerSecondAndTheExcessIsDropped(int sent, int dropped) {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		for (int index = 0; index < sent; index++) {
			send(anna, pointer(0.5, 0.5, index));
		}
		int received = 0;
		long end = System.nanoTime() + Duration.ofSeconds(5).toNanos();
		while (received < sent - dropped && System.nanoTime() < end) {
			if (within(ben, "pointer", Duration.ofMillis(200)) != null) {
				received++;
			}
		}
		assertThat(received).isEqualTo(sent - dropped);
		assertThat(within(ben, "pointer", Duration.ofMillis(400))).isNull();
		// the next second gets 30 again
		step(Duration.ofSeconds(1));
		send(anna, pointer(0.5, 0.5, 99));
		assertThat(ben.next("pointer").path("block").asInt()).isEqualTo(99);
	}

	@ParameterizedTest
	@CsvSource({ "30,0", "31,1" })
	void aConnectionSends30CursorsPerSecondAndTheExcessIsDropped(int sent, int dropped) {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		for (int index = 0; index < sent; index++) {
			send(anna, message("cursor").put("anchor", data(8)).put("head", data(8 + index)));
		}
		int received = 0;
		long end = System.nanoTime() + Duration.ofSeconds(5).toNanos();
		while (received < sent - dropped && System.nanoTime() < end) {
			if (within(ben, "cursor", Duration.ofMillis(200)) != null) {
				received++;
			}
		}
		assertThat(received).isEqualTo(sent - dropped);
		assertThat(within(ben, "cursor", Duration.ofMillis(400))).isNull();
	}

	@Test
	void presenceIsRelayedOnlyToTheParticipantsOfTheSameChapter() {
		UUID other = this.jdbc.queryForObject("""
				INSERT INTO entity_document_chapters (document_id, title, content, position, updated_by)
				VALUES (?, 'Other', '', 1, ?) RETURNING id""", UUID.class, this.doc.document(), this.doc.owner());
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		CollaborationClient carla = join(writer());
		enter(carla, other, true);
		enter(anna, true);
		enter(ben, true);
		// everyone learns the chapter a participant is in
		assertThat(carla.next("placed").path("chapter").asString()).isEqualTo(this.doc.chapter().toString());
		send(anna, pointer(0.5, 0.5, 2));
		send(anna, message("cursor").put("anchor", data(8)).put("head", data(8)));
		assertThat(ben.next("pointer")).isNotNull();
		assertThat(ben.next("cursor")).isNotNull();
		assertThat(within(carla, "pointer", Duration.ofMillis(500))).isNull();
		assertThat(within(carla, "cursor", Duration.ofMillis(100))).isNull();
	}

	@Test
	void nothingOfPresenceIsStoredOrAudited() {
		int audits = this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Integer.class);
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		send(anna, pointer(0.5, 0.5, 1));
		send(anna, message("cursor").put("anchor", data(8)).put("head", data(8)));
		ben.next("cursor");
		assertThat(updates()).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Integer.class)).isEqualTo(audits);
	}

	@Test
	void presenceDisappearsWhenAConnectionIsLost() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		anna.close();
		assertThat(ben.next("left").path("participant").asString()).isNotEmpty();
	}

}
