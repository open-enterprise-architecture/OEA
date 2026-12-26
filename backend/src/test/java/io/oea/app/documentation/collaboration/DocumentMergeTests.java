package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * Spec documentation/document-co-editing, structure and writes from elsewhere (task 2.5, design D2 and D7), the merge of
 * a write through the API into the shared text and the rollbacks of the server (findings A3, A4, A7, A9, A10 of review 1).
 */
class DocumentMergeTests extends DocumentTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private static void sql(String statement) {
		try (Connection connection = OeaDatabases.asSuperuser(postgres); Statement run = connection.createStatement()) {
			run.execute(statement);
		}
		catch (SQLException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The writer of the two that is asked for a merge; null when none is. */
	private static CollaborationClient asked(CollaborationClient first, CollaborationClient second, JsonNode[] request) {
		long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (System.nanoTime() < end) {
			for (CollaborationClient client : new CollaborationClient[] { first, second }) {
				JsonNode next = client.next(Duration.ofMillis(50));
				if (next != null && "merge-request".equals(next.path("type").asString())) {
					request[0] = next;
					return client;
				}
			}
		}
		return null;
	}

	// ------------------------------------------------------------------ structure (D2)

	@Test
	void aStructureChangeThroughTheApiIsToldAfterTheCommitWithTheVersionAndTheParticipant() {
		TestSession annaSession = writer();
		CollaborationClient anna = join(annaSession);
		CollaborationClient reader = join(reader());
		enter(anna, true);
		long documentVersion = this.jdbc.queryForObject("SELECT version FROM entity_documents WHERE id = ?", Long.class,
				this.doc.document());
		MvcTestResult created = api(HttpMethod.POST, "/entities/" + this.doc.entity() + "/documentation/" + this.doc.collection()
				+ "/chapters", JSON.createObjectNode().put("title", "New chapter"), annaSession, documentVersion);
		assertThat(created).hasStatus(HttpStatus.CREATED);
		JsonNode structure = reader.next("structure");
		assertThat(structure.path("version").asLong()).isEqualTo(documentVersion + 1);
		JsonNode own = anna.next("structure");
		assertThat(own.path("participant").isNull()).isFalse();
		assertThat(structure.path("participant").isNull()).isFalse();
	}

	@Test
	void aRejectedStructureChangeTellsNobody() {
		TestSession annaSession = writer();
		CollaborationClient reader = join(reader());
		enter(reader, false);
		// a stale If-Match: the API refuses and nothing is told
		MvcTestResult refused = api(HttpMethod.POST, "/entities/" + this.doc.entity() + "/documentation/" + this.doc.collection()
				+ "/chapters", JSON.createObjectNode().put("title", "New chapter"), annaSession, 999L);
		assertThat(refused.getResponse().getStatus()).isGreaterThanOrEqualTo(400);
		assertThat(within(reader, "structure", Duration.ofMillis(500))).isNull();
	}

	@Test
	void aChapterDeletedThroughTheApiEndsTheSessionOfItAndNamesThePerson() {
		TestSession annaSession = writer();
		TestSession benSession = writer();
		CollaborationClient anna = join(annaSession);
		enter(anna, true);
		long documentVersion = this.jdbc.queryForObject("SELECT version FROM entity_documents WHERE id = ?", Long.class,
				this.doc.document());
		MvcTestResult deleted = api(HttpMethod.DELETE, chapterPath(), null, benSession, documentVersion);
		assertThat(deleted).hasStatus(HttpStatus.OK);
		JsonNode closed = anna.next("chapter-closed");
		assertThat(closed.path("reason").asString()).isEqualTo("deleted");
		String name = this.jdbc.queryForObject("SELECT name FROM persons WHERE id = ?", String.class, personId(benSession));
		assertThat(closed.path("person").asString()).isEqualTo(name);
		// the sweep does not tell again
		this.sweep.run();
		assertThat(within(anna, "chapter-closed", Duration.ofMillis(500))).isNull();
	}

	// ------------------------------------------------------------------ writes from elsewhere (D7)

	@Test
	void aWriteThroughTheApiBesideUnsavedTextIsAskedForMergeAndTheTextWaitsUntilItIsMerged() {
		TestSession annaSession = writer();
		CollaborationClient anna = join(annaSession);
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		long before = version();
		MvcTestResult written = apiSave(writer(), before, "from the API");
		assertThat(written).hasStatus(HttpStatus.OK);
		// the API write is not held up by the session
		assertThat(content()).isEqualTo("from the API");
		this.sweep.run();
		JsonNode request = anna.next("merge-request");
		assertThat(request.path("version").asLong()).isEqualTo(before + 1);
		assertThat(request.path("content").asString()).isEqualTo("from the API");
		assertThat(request.path("base").asString()).isEqualTo("start");
		send(anna, message("text").put("epoch", epoch).put("seq", 2).put("content", "annas old state"));
		assertThat(anna.next("text-rejected").path("reason").asString()).isEqualTo("merge-pending");
		assertThat(content()).isEqualTo("from the API");
		send(anna, message("merge").put("epoch", epoch).put("version", before + 1).put("client", 1).put("counter", 3)
			.put("data", data(20)));
		assertThat(anna.next("ack").path("seq").asLong()).isEqualTo(3);
		assertThat(save(anna, epoch, 3, "merged").path("version").asLong()).isEqualTo(before + 2);
		assertThat(content()).isEqualTo("merged");
	}

	@Test
	void aRestoreIsMergedLikeAWriteThroughTheApi() {
		TestSession annaSession = writer();
		CollaborationClient anna = join(annaSession);
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		this.jdbc.update("""
				INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by, opened_at, closed_at)
				VALUES (?, 1, 'Intro', 'the old text', ?, now(), now())""", this.doc.chapter(), this.doc.owner());
		MvcTestResult restored = api(HttpMethod.POST, chapterPath() + "/restore", JSON.createObjectNode().put("version", 1),
				annaSession, version());
		assertThat(restored).hasStatus(HttpStatus.OK);
		this.sweep.run();
		JsonNode request = anna.next("merge-request");
		assertThat(request.path("content").asString()).isEqualTo("the old text");
	}

	@Test
	void aMergeIsAskedOnceAndAskedOfTheNextWriterAfter5SecondsOrWhenTheAskedOneLeaves() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		String epoch = seeded(anna);
		enter(ben, true);
		update(anna, epoch, 1, 2, 10);
		apiSave(writer(), version(), "from the API");
		this.sweep.run();
		JsonNode[] request = new JsonNode[1];
		CollaborationClient first = asked(anna, ben, request);
		CollaborationClient second = (first == anna) ? ben : anna;
		assertThat(first).isNotNull();
		// asked once: not again within the time
		step(Duration.ofMillis(4999));
		assertThat(within(first, "merge-request", Duration.ofMillis(300))).isNull();
		assertThat(within(second, "merge-request", Duration.ofMillis(300))).isNull();
		step(Duration.ofMillis(1));
		assertThat(second.next("merge-request")).isNotNull();
		// the first answer is accepted, a late one of the writer asked before is refused
		long version = request[0].path("version").asLong();
		send(second, message("merge").put("epoch", epoch).put("version", version).put("client", 5).put("counter", 1)
			.put("data", data(20)));
		assertThat(second.next("ack")).isNotNull();
		send(first, message("merge").put("epoch", epoch).put("version", version).put("client", 6).put("counter", 1)
			.put("data", data(20)));
		assertThat(first.next("merge-refused")).isNotNull();
	}

	@Test
	void whenTheWriterWhoIsAskedLeavesTheNextOneIsAskedAtOnce() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		String epoch = seeded(anna);
		enter(ben, true);
		update(anna, epoch, 1, 2, 10);
		apiSave(writer(), version(), "from the API");
		this.sweep.run();
		JsonNode[] request = new JsonNode[1];
		CollaborationClient first = asked(anna, ben, request);
		CollaborationClient second = (first == anna) ? ben : anna;
		assertThat(first).isNotNull();
		send(first, message("leave"));
		assertThat(second.next("merge-request")).isNotNull();
	}

	@Test
	void twoWritesBeforeTheMergeGiveOneMergeWithTheFirstBase() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		TestSession api = writer();
		apiSave(api, version(), "first write");
		apiSave(api, version(), "second write");
		this.sweep.run();
		JsonNode request = anna.next("merge-request");
		assertThat(request.path("content").asString()).isEqualTo("second write");
		assertThat(request.path("version").asLong()).isEqualTo(version());
		assertThat(request.path("base").asString()).isEqualTo("start");
		this.sweep.run();
		assertThat(within(anna, "merge-request", Duration.ofMillis(300))).isNull();
	}

	@Test
	void withoutAWriterAWriteFromElsewhereNeedsNoMergeWhenNothingIsUnsavedAndIsMergedAtTheNextJoinWhenSomethingIs() {
		// nothing unsaved: the state ended with the last writer, the next one seeds the new text
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "saved text");
		send(anna, message("leave"));
		awaitTrue("ended", () -> states() == 0);
		long written = writeElsewhere("written while nobody wrote");
		CollaborationClient ben = join(writer());
		enter(ben, true);
		assertThat(ben.next("seed-request").path("content").asString()).isEqualTo("written while nobody wrote");
		assertThat(written).isEqualTo(version());
	}

	@Test
	void aWriteFromElsewhereWithUnsavedTextWithoutAWriterIsAskedAtTheNextJoin() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		send(anna, message("leave"));
		awaitTrue("left", () -> this.documents.connections().stream().allMatch((c) -> c.seats().isEmpty()));
		long written = writeElsewhere("written while nobody wrote");
		assertThat(states()).isOne();
		CollaborationClient ben = join(writer());
		enter(ben, true);
		assertThat(ben.next("merge-request").path("version").asLong()).isEqualTo(written);
	}

	// ------------------------------------------------------------------ rollbacks (A3, A4)

	@Test
	void anUpdateWhoseCommitFailsIsNeitherAcknowledgedNorRelayedAndCanBeSentAgain() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		String epoch = seeded(anna);
		enter(ben, true);
		update(anna, epoch, 1, 2, 10);
		ben.next("update");
		sql("ALTER TABLE documentation_text_updates ADD CONSTRAINT fail_on_three CHECK (seq <> 3) NOT VALID");
		try {
			send(anna, message("update").put("epoch", epoch).put("client", 1).put("counter", 3).put("data", data(10)));
			assertThat(anna.next("reject").path("reason").asString()).isEqualTo("invalid");
			assertThat(within(anna, "ack", Duration.ofMillis(400))).isNull();
			assertThat(within(ben, "update", Duration.ofMillis(400))).isNull();
			assertThat(updates()).isEqualTo(2);
		}
		finally {
			sql("ALTER TABLE documentation_text_updates DROP CONSTRAINT fail_on_three");
		}
		// the same message again is a new update, not a duplicate
		JsonNode ack = update(anna, epoch, 1, 3, 10);
		assertThat(ack.path("seq").asLong()).isEqualTo(3);
		assertThat(ack.path("duplicate").asBoolean()).isFalse();
		assertThat(ben.next("update").path("seq").asLong()).isEqualTo(3);
	}

	@Test
	void aTextWhoseRecordFailsRollsBackTheChapterWithIt() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		long before = version();
		int versionRows = versions("true");
		sql("ALTER TABLE documentation_text_states ADD CONSTRAINT fail_on_two CHECK (saved_seq <> 2) NOT VALID");
		try {
			send(anna, message("text").put("epoch", epoch).put("seq", 2).put("content", "never saved"));
			assertThat(anna.next("reject").path("reason").asString()).isEqualTo("invalid");
			assertThat(content()).isEqualTo("start");
			assertThat(version()).isEqualTo(before);
			assertThat(versions("true")).isEqualTo(versionRows);
			assertThat(this.jdbc.queryForObject("SELECT saved_seq FROM documentation_text_states", Long.class)).isEqualTo(1);
		}
		finally {
			sql("ALTER TABLE documentation_text_states DROP CONSTRAINT fail_on_two");
		}
		assertThat(save(anna, epoch, 2, "saved now").path("version").asLong()).isEqualTo(before + 1);
		assertThat(content()).isEqualTo("saved now");
	}

	// ------------------------------------------------------------------ the waits (A9)

	@ParameterizedTest
	@CsvSource({ "4999,false", "5000,true" })
	void aWriterWhoRefusedAMergeIsNotAskedAgainBefore5Seconds(long millis, boolean asked) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		long written = writeElsewhere("from elsewhere");
		this.sweep.run();
		anna.next("merge-request");
		// answers for another version: refused
		send(anna, message("merge").put("epoch", epoch).put("version", written - 1).put("client", 1).put("counter", 3)
			.put("data", data(20)));
		assertThat(anna.next("merge-refused")).isNotNull();
		assertThat(within(anna, "merge-request", Duration.ofMillis(300))).isNull();
		step(Duration.ofMillis(millis));
		if (asked) {
			assertThat(anna.next("merge-request").path("version").asLong()).isEqualTo(written);
		}
		else {
			assertThat(within(anna, "merge-request", Duration.ofMillis(300))).isNull();
		}
	}

	@Test
	void aTextThatIsTooLongIsNotAskedForAgainForThatSeqButForALaterOne() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		send(anna, message("text").put("epoch", epoch).put("seq", 2).put("content", "x".repeat(100_001)));
		assertThat(anna.next("text-rejected").path("reason").asString()).isEqualTo("too-long");
		step(Duration.ofSeconds(6));
		step(Duration.ofSeconds(6));
		assertThat(within(anna, "text-request", Duration.ofMillis(300))).isNull();
		update(anna, epoch, 1, 3, 10);
		step(Duration.ofSeconds(5));
		assertThat(anna.next("text-request").path("seq").asLong()).isEqualTo(3);
	}

	// ------------------------------------------------------------------ the size of a merge (A10)

	@ParameterizedTest
	@CsvSource({ "784896,true", "784897,false" })
	void aMergeOfTheLastSizeThatFitsAFrameIsAcceptedAndOneByteMoreMakesTheChapterReadOnlyInTheSession(int bytes,
			boolean accepted) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		long written = writeElsewhere("from elsewhere");
		this.sweep.run();
		anna.next("merge-request");
		send(anna, message("merge").put("epoch", epoch).put("version", written).put("client", 1).put("counter", 3)
			.put("data", data(bytes)));
		if (accepted) {
			assertThat(anna.next("ack").path("seq").asLong()).isEqualTo(3);
		}
		else {
			assertThat(anna.next("merge-refused")).isNotNull();
			assertThat(anna.next("reject").path("reason").asString()).isEqualTo("too-large");
			// no loop: not asked again
			step(Duration.ofSeconds(6));
			assertThat(within(anna, "merge-request", Duration.ofMillis(300))).isNull();
			assertThat(updates()).isEqualTo(2);
		}
	}

}
