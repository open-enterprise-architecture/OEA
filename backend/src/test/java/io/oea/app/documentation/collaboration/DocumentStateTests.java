package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** Spec documentation/document-co-editing, the shared state of a chapter (task 2.2, design D4): seed, updates, compaction, size limits, end and restart. */
class DocumentStateTests extends DocumentTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	// ------------------------------------------------------------------ seed

	private JsonNode seedAnswer(CollaborationClient client, JsonNode request, long counter) {
		send(client, message("seed").put("version", request.path("version").asLong()).put("client", 1).put("counter", counter)
			.put("data", data(10)));
		return client.next("ack");
	}

	@Test
	void ofTwoOpeningsAtOnceOnlyOneIsAskedToSeed() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		enter(ben, true);
		JsonNode request = anna.next("seed-request");
		assertThat(request).isNotNull();
		assertThat(within(ben, "seed-request", Duration.ofMillis(500))).isNull();
		// the one who is asked seeds, the other one gets the seed as an update
		JsonNode ack = seedAnswer(anna, request, 1);
		assertThat(ack.path("seq").asLong()).isEqualTo(1);
		assertThat(within(ben, "update", Duration.ofSeconds(5)).path("seq").asLong()).isEqualTo(1);
		assertThat(updates()).isEqualTo(1);
	}

	@ParameterizedTest
	@CsvSource({ "4999,false", "5000,true" })
	void aSeedingClientThatIsSilentFor5SecondsIsReplacedAndItsLateSeedIsRefused(long silentMillis, boolean replaced) {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		JsonNode request = anna.next("seed-request");
		enter(ben, true);
		step(Duration.ofMillis(silentMillis));
		if (!replaced) {
			assertThat(within(ben, "seed-request", Duration.ofMillis(500))).isNull();
			return;
		}
		assertThat(ben.next("seed-request")).isNotNull();
		send(anna, message("seed").put("version", request.path("version").asLong()).put("client", 1).put("counter", 1)
			.put("data", data(10)));
		assertThat(anna.next("reject").path("reason").asString()).isEqualTo("refused");
		assertThat(updates()).isZero();
	}

	@Test
	void whenTheSeedingClientLeavesTheNextOneIsAskedAtOnce() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		enter(anna, true);
		anna.next("seed-request");
		enter(ben, true);
		send(anna, message("leave"));
		assertThat(ben.next("seed-request")).isNotNull();
	}

	@Test
	void aSeedOfAnOlderChapterVersionIsRefusedAndNothingIsStored() {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		JsonNode request = anna.next("seed-request");
		writeElsewhere("written meanwhile");
		send(anna, message("seed").put("version", request.path("version").asLong()).put("client", 1).put("counter", 1)
			.put("data", data(10)));
		assertThat(anna.next("reject").path("reason").asString()).isEqualTo("refused");
		assertThat(updates()).isZero();
		assertThat(content()).isEqualTo("written meanwhile");
	}

	@ParameterizedTest
	@CsvSource({ "784896,true", "784897,false" })
	void aSeedOfTheLastSizeThatFitsAFrameIsAcceptedAndOneByteMoreIsRefused(int bytes, boolean accepted) {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		JsonNode request = anna.next("seed-request");
		send(anna, message("seed").put("version", request.path("version").asLong()).put("client", 1).put("counter", 1)
			.put("data", data(bytes)));
		if (accepted) {
			assertThat(anna.next("ack").path("seq").asLong()).isEqualTo(1);
			assertThat(updates()).isEqualTo(1);
		}
		else {
			assertThat(anna.next("reject").path("reason").asString()).isEqualTo("too-large");
			assertThat(updates()).isZero();
		}
	}

	// ------------------------------------------------------------------ updates

	@Test
	void updatesOfTwoWritersAtOnceGetGapFreeNumbersAndEveryConnectionHearsThemInOrder() throws Exception {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		String epoch = seeded(anna);
		enter(ben, true);
		CountDownLatch go = new CountDownLatch(1);
		Thread first = new Thread(() -> sendAll(anna, epoch, 1, go));
		Thread second = new Thread(() -> sendAll(ben, epoch, 2, go));
		first.start();
		second.start();
		go.countDown();
		first.join();
		second.join();
		List<Long> annaSeqs = seqs(anna, 30 * 2 - 15);
		List<Long> benSeqs = seqs(ben, 30 * 2 - 15);
		assertThat(this.jdbc.queryForList("SELECT seq FROM documentation_text_updates ORDER BY seq", Long.class))
			.isEqualTo(LongStream.rangeClosed(1, 31).boxed().toList());
		assertThat(annaSeqs).isSorted();
		assertThat(benSeqs).isSorted();
		assertThat(annaSeqs).doesNotHaveDuplicates();
		assertThat(benSeqs).doesNotHaveDuplicates();
	}

	private void sendAll(CollaborationClient client, String epoch, long clientId, CountDownLatch go) {
		try {
			go.await();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		for (int counter = 1; counter <= 15; counter++) {
			send(client, message("update").put("epoch", epoch).put("client", clientId).put("counter", counter + 1)
				.put("data", data(5)));
		}
	}

	/** The numbers of the acknowledgements and relays the connection got, in the order of arrival. */
	private static List<Long> seqs(CollaborationClient client, int expected) {
		List<Long> seqs = new ArrayList<>();
		long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (seqs.size() < expected && System.nanoTime() < end) {
			JsonNode next = client.next(Duration.ofMillis(200));
			if (next != null && ("ack".equals(next.path("type").asString()) || "update".equals(next.path("type").asString()))) {
				seqs.add(next.path("seq").asLong());
			}
		}
		return seqs;
	}

	@ParameterizedTest
	@CsvSource({ "20,false", "21,true" })
	void aConnectionMayChange20TimesAndNotThe21stInOneSecondAndMayAgainInTheNext(int count, boolean limited) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		JsonNode last = null;
		for (int counter = 2; counter < 2 + count; counter++) {
			send(anna, message("update").put("epoch", epoch).put("client", 1).put("counter", counter).put("data", data(5)));
			last = anna.next(limited && counter == 1 + count ? "reject" : "ack");
		}
		assertThat(last.path("type").asString()).isEqualTo(limited ? "reject" : "ack");
		if (limited) {
			assertThat(last.path("reason").asString()).isEqualTo("rate-limited");
			assertThat(updates()).isEqualTo(21);
		}
		step(Duration.ofSeconds(1));
		assertThat(update(anna, epoch, 1, 100, 5).path("seq").asLong()).isGreaterThan(1);
	}

	@ParameterizedTest
	@CsvSource({ "1048576,false", "1048577,true" })
	void aFrameOf1048576BytesIsReadAndOneOf1048577BytesClosesTheConnection(int bytes, boolean closed) {
		CollaborationClient anna = join(writer());
		String prefix = "{\"type\":\"nonsense\",\"pad\":\"";
		String suffix = "\"}";
		String frame = prefix + "x".repeat(bytes - prefix.length() - suffix.length()) + suffix;
		assertThat(frame.length()).isEqualTo(bytes);
		anna.send(frame);
		if (closed) {
			assertThat(anna.awaitClose(Duration.ofSeconds(10))).isEqualTo(1009);
		}
		else {
			// read as an invalid message: ignored, the connection works
			assertThat(enter(anna, true).path("writer").asBoolean()).isTrue();
			assertThat(anna.closeCode()).isEqualTo(-1);
		}
	}

	// ------------------------------------------------------------------ compaction

	private void presetUpdates(int upTo) {
		UUID state = this.jdbc.queryForObject("SELECT id FROM documentation_text_states", UUID.class);
		this.jdbc.update("""
				INSERT INTO documentation_text_updates (state_id, seq, client, counter, data)
				SELECT ?, n, 99, n, decode('0707', 'hex') FROM generate_series(2, ?) n""", state, upTo);
		this.jdbc.update("UPDATE documentation_text_states SET seq = ?, saved_seq = ? WHERE id = ?", upTo, upTo, state);
	}

	@ParameterizedTest
	@CsvSource({ "500,false", "501,true" })
	void aSnapshotIsAskedForAbove500UpdatesAndNotAtExactly500(int total, boolean asked) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		presetUpdates(total - 1);
		update(anna, epoch, 1, 1000, 5);
		if (asked) {
			assertThat(anna.next("snapshot-request").path("epoch").asString()).isEqualTo(epoch);
		}
		else {
			assertThat(within(anna, "snapshot-request", Duration.ofMillis(500))).isNull();
		}
	}

	@ParameterizedTest
	@CsvSource({ "1048576,false", "1048577,true" })
	void aSnapshotIsAskedForAbove1MiBOfUpdatesAndNotAtExactly1MiB(int total, boolean asked) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		// the seed holds 10 bytes
		update(anna, epoch, 1, 2, 524_288);
		update(anna, epoch, 1, 3, total - 10 - 524_288 - 1);
		assertThat(within(anna, "snapshot-request", Duration.ofMillis(500))).isNull();
		update(anna, epoch, 1, 4, asked ? 2 : 1);
		if (asked) {
			assertThat(anna.next("snapshot-request")).isNotNull();
		}
		else {
			assertThat(within(anna, "snapshot-request", Duration.ofMillis(500))).isNull();
		}
	}

	@Test
	void oneSnapshotIsAskedForAtATimeAndAJoinAfterItGetsTheSnapshotAndTheLaterUpdates() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		String epoch = seeded(anna);
		enter(ben, true);
		presetUpdates(500);
		update(anna, epoch, 1, 1000, 5);
		// the one writer who is asked answers; nobody else is asked meanwhile
		CollaborationClient asked = (within(anna, "snapshot-request", Duration.ofSeconds(5)) != null) ? anna : ben;
		CollaborationClient other = (asked == anna) ? ben : anna;
		assertThat(asked == ben ? within(ben, "snapshot-request", Duration.ofSeconds(5)) : asked).isNotNull();
		update(anna, epoch, 1, 1001, 5);
		assertThat(within(asked, "snapshot-request", Duration.ofMillis(400))).isNull();
		assertThat(within(other, "snapshot-request", Duration.ofMillis(100))).isNull();
		// the snapshot covers the update 501, the update 502 comes after it
		send(asked, message("snapshot").put("epoch", epoch).put("seq", 501).put("data", data(40)));
		sleep(300);
		CollaborationClient carla = join(writer());
		JsonNode state = enter(carla, true);
		assertThat(state.path("snapshotSeq").asLong()).isEqualTo(501);
		assertThat(state.path("snapshot").asString()).isEqualTo(data(40));
		assertThat(state.path("updates")).hasSize(1);
		assertThat(state.path("updates").get(0).path("seq").asLong()).isEqualTo(502);
		assertThat(state.path("seq").asLong()).isEqualTo(502);
	}

	// ------------------------------------------------------------------ state-full and the end

	private void fillTo(long bytes, boolean covered) {
		UUID state = this.jdbc.queryForObject("SELECT id FROM documentation_text_states", UUID.class);
		this.jdbc.update("INSERT INTO documentation_text_updates (state_id, seq, client, counter, data) VALUES (?, 2, 99, 2, ?)",
				state, new byte[(int) (bytes - 10)]);
		this.jdbc.update("UPDATE documentation_text_states SET seq = 2, saved_seq = ? WHERE id = ?", covered ? 2 : 1, state);
	}

	@Test
	void anUpdateThatFillsTheStateToExactly8MiBIsAcceptedAndOneByteMoreIsRejectedStateFull() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		fillTo(8_388_608 - 100, false);
		assertThat(update(anna, epoch, 1, 3, 100).path("seq").asLong()).isEqualTo(3);
		send(anna, message("update").put("epoch", epoch).put("client", 1).put("counter", 4).put("data", data(1)));
		assertThat(anna.next("reject").path("reason").asString()).isEqualTo("state-full");
		// the text is not saved: the epoch goes on
		assertThat(within(anna, "epoch-ended", Duration.ofMillis(400))).isNull();
		assertThat(states()).isOne();
	}

	@Test
	void aFullStateEndsTheEpochWhenTheSavedTextCoversIt() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		fillTo(8_388_608 - 100, true);
		send(anna, message("update").put("epoch", epoch).put("client", 1).put("counter", 4).put("data", data(101)));
		assertThat(anna.next("reject").path("reason").asString()).isEqualTo("state-full");
		JsonNode ended = anna.next("epoch-ended");
		assertThat(ended.path("epoch").asString()).isEqualTo(epoch);
		assertThat(states()).isZero();
		// the next opening starts a new epoch
		String next = enter(anna, true).path("epoch").asString();
		assertThat(next).isNotEqualTo(epoch);
	}

	@Test
	void theStateEndsWhenTheLastWriterLeavesAfterEverythingIsSavedAndStaysIfTextIsNotSaved() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "saved");
		send(anna, message("leave"));
		awaitTrue("state ended", () -> states() == 0);
		CollaborationClient ben = join(writer());
		String second = seeded(ben);
		update(ben, second, 1, 2, 10);
		send(ben, message("leave"));
		awaitTrue("room left", () -> this.documents.connections().stream().allMatch((c) -> c.seats().isEmpty()));
		assertThat(states()).isOne();
		assertThat(updates()).isEqualTo(2);
	}

	@Test
	void aJoinAndTheEndOfTheStateAtTheSameMomentNeverLeaveTheJoinerWithoutAStateOrASeedRequest() {
		for (int round = 0; round < 8; round++) {
			CollaborationClient anna = join(writer());
			seeded(anna);
			CollaborationClient ben = join(writer());
			send(ben, message("enter").put("write", true).put("schema", 1));
			send(anna, message("leave"));
			JsonNode state = ben.next("state");
			assertThat(state).as("round " + round).isNotNull();
			if (state.path("seq").asLong() == 0) {
				assertThat(ben.next("seed-request")).as("round " + round).isNotNull();
			}
			send(ben, message("leave"));
			awaitTrue("left", () -> this.documents.connections().stream().allMatch((c) -> c.seats().isEmpty()));
			awaitTrue("ended", () -> states() == 0);
		}
	}

	@Test
	void ofTwoWritersThatLeaveAtTheSameMomentWithUnsavedTextTheOthersSeeBothLeave() {
		TestSession first = writer();
		TestSession second = writer();
		CollaborationClient watcher = join(reader());
		for (int round = 0; round < 30; round++) {
			CollaborationClient anna = join(first);
			CollaborationClient ben = join(second);
			String epoch = enter(anna, true).path("epoch").asString();
			if (round == 0) {
				seed(anna, 1);
			}
			enter(ben, true);
			update(anna, epoch, 1, 2 * round + 2, 10);
			update(ben, epoch, 2, 2 * round + 3, 10);
			// the second one leaves while the first one is handled: a little later in every round
			long later = round * 200_000L;
			CompletableFuture<Void> leaving = CompletableFuture.runAsync(() -> {
				LockSupport.parkNanos(later);
				ben.close();
			});
			anna.close();
			leaving.join();
			assertThat(watcher.next("left")).as("round " + round).isNotNull();
			assertThat(watcher.next("left")).as("round " + round).isNotNull();
			// what nobody saved stays for the next writer
			assertThat(states()).as("round " + round).isEqualTo(1);
		}
	}

	// ------------------------------------------------------------------ restart

	@Test
	void afterARestartAnOpenSeedRequestIsAskedAgainAtTheNextJoin() {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		anna.next("seed-request");
		anna.close();
		awaitTrue("gone", () -> this.documents.connections().isEmpty());
		CollaborationClient ben = join(writer());
		enter(ben, true);
		assertThat(ben.next("seed-request")).isNotNull();
	}

	@Test
	void afterARestartAnOpenTextRequestIsAskedAgainAtOnce() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		step(Duration.ofMillis(5001));
		assertThat(anna.next("text-request").path("seq").asLong()).isEqualTo(2);
		anna.close();
		awaitTrue("gone", () -> this.documents.connections().isEmpty());
		CollaborationClient ben = join(writer());
		enter(ben, true);
		this.sweep.run();
		assertThat(ben.next("text-request").path("seq").asLong()).isEqualTo(2);
	}

	@Test
	void afterARestartAnOpenMergeRequestIsAskedAgainAtTheNextJoin() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		long written = writeElsewhere("from elsewhere");
		this.sweep.run();
		assertThat(anna.next("merge-request").path("version").asLong()).isEqualTo(written);
		anna.close();
		awaitTrue("gone", () -> this.documents.connections().isEmpty());
		CollaborationClient ben = join(writer());
		enter(ben, true);
		assertThat(ben.next("merge-request").path("version").asLong()).isEqualTo(written);
	}

}
