package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.documentation.DocumentationChanged;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * Spec documentation/document-co-editing, saving (task 2.3, design D5), the versions of a session and their audit with a
 * fixed clock (task 2.4, design D6), and the live hints of a save.
 */
@Import(DocumentSavingTests.HintRecorder.class)
class DocumentSavingTests extends DocumentTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	/** Collects the hints a save gives to the live views. */
	@Component
	static class HintRecorder {

		final List<DocumentationChanged> hints = new CopyOnWriteArrayList<>();

		@EventListener
		void on(DocumentationChanged event) {
			this.hints.add(event);
		}

	}

	@Autowired
	private HintRecorder recorder;

	@BeforeEach
	void resetWindows() {
		this.jdbc.update("UPDATE system_settings SET collaboration_version_idle_minutes = 2, collaboration_version_max_minutes = 15");
		this.recorder.hints.clear();
	}

	// ------------------------------------------------------------------ saving

	@ParameterizedTest
	@CsvSource({ "1,superseded", "2,superseded", "3,saved", "4,none" })
	void aTextIsSavedOnlyAboveTheSavedSeqAndNotAboveTheStateAndTheOthersAreAnsweredSuperseded(long seq, String outcome) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		update(anna, epoch, 1, 3, 10);
		save(anna, epoch, 2, "first");
		long before = version();
		send(anna, message("text").put("epoch", epoch).put("seq", seq).put("content", "second"));
		switch (outcome) {
			case "superseded" -> {
				assertThat(anna.next("text-rejected").path("reason").asString()).isEqualTo("superseded");
				assertThat(content()).isEqualTo("first");
			}
			case "saved" -> {
				assertThat(anna.next("saved").path("version").asLong()).isGreaterThan(before);
				assertThat(content()).isEqualTo("second");
			}
			default -> {
				// a text for updates the server does not have is ignored
				assertThat(within(anna, "text-rejected", Duration.ofMillis(500))).isNull();
				assertThat(content()).isEqualTo("first");
				assertThat(version()).isEqualTo(before);
			}
		}
	}

	@ParameterizedTest
	@CsvSource({ "4999,false", "5000,true" })
	void textThatIsNotSavedFor5SecondsIsAskedForByTheServer(long millis, boolean asked) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		step(Duration.ofMillis(millis));
		if (asked) {
			JsonNode request = anna.next("text-request");
			assertThat(request.path("seq").asLong()).isEqualTo(2);
			// asked once: not again within the next 4999 ms
			step(Duration.ofMillis(4999));
			assertThat(within(anna, "text-request", Duration.ofMillis(300))).isNull();
		}
		else {
			assertThat(within(anna, "text-request", Duration.ofMillis(500))).isNull();
		}
	}

	@Test
	void whenTheAuthorOfUnsavedUpdatesLeavesAnotherWriterIsAskedForTheTextAtOnce() {
		CollaborationClient anna = join(writer());
		CollaborationClient ben = join(writer());
		String epoch = seeded(anna);
		enter(ben, true);
		update(anna, epoch, 1, 2, 10);
		send(anna, message("leave"));
		JsonNode request = ben.next("text-request");
		assertThat(request.path("seq").asLong()).isEqualTo(2);
		assertThat(save(ben, epoch, 2, "annas text").path("version").asLong()).isEqualTo(version());
		assertThat(content()).isEqualTo("annas text");
	}

	@Test
	void aTextThatEqualsTheSavedTextWritesNoVersionAndNoAudit() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "same");
		long version = version();
		int audits = auditCount("documentation.chapter-updated");
		update(anna, epoch, 1, 3, 10);
		JsonNode again = save(anna, epoch, 3, "same");
		assertThat(again.path("version").asLong()).isEqualTo(version);
		assertThat(version()).isEqualTo(version);
		assertThat(versions("true")).isEqualTo(1);
		assertThat(auditCount("documentation.chapter-updated")).isEqualTo(audits);
		assertThat(this.recorder.hints).hasSize(1);
	}

	@ParameterizedTest
	@CsvSource({ "1999,false", "2000,true" })
	void readersGetTheSavedTextAtMostEvery2SecondsAndTheHeldBackOneWhenTheTimeIsUp(long millis, boolean delivered) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		CollaborationClient reader = join(reader());
		enter(reader, false);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "first");
		assertThat(reader.next("saved").path("content").asString()).isEqualTo("first");
		update(anna, epoch, 1, 3, 10);
		save(anna, epoch, 3, "second");
		assertThat(within(reader, "saved", Duration.ofMillis(300))).isNull();
		step(Duration.ofMillis(millis));
		if (delivered) {
			assertThat(reader.next("saved").path("content").asString()).isEqualTo("second");
		}
		else {
			assertThat(within(reader, "saved", Duration.ofMillis(300))).isNull();
		}
	}

	@ParameterizedTest
	@CsvSource({ "200,true", "201,false" })
	void aTitleOf200CharactersIsAcceptedAndOneOf201IsRejected(int length, boolean accepted) {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		send(anna, message("rename").put("title", "t".repeat(length)));
		if (accepted) {
			assertThat(anna.next("renamed").path("title").asString()).hasSize(length);
		}
		else {
			JsonNode rejected = anna.next("rename-rejected");
			assertThat(rejected.path("field").asString()).isEqualTo("title");
			assertThat(title()).isEqualTo("Intro");
		}
	}

	@ParameterizedTest
	@CsvSource({ "''", "'   '" })
	void aBlankTitleIsRejected(String title) {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		send(anna, message("rename").put("title", title));
		assertThat(anna.next("rename-rejected").path("field").asString()).isEqualTo("title");
		assertThat(title()).isEqualTo("Intro");
	}

	@Test
	void anAliasThatAnotherChapterHasIsRejectedAndOneThatIsFreeIsAccepted() {
		this.jdbc.update("""
				INSERT INTO entity_document_chapters (document_id, title, alias, content, position, updated_by)
				VALUES (?, 'Other', 'taken', '', 1, ?)""", this.doc.document(), this.doc.owner());
		CollaborationClient anna = join(writer());
		enter(anna, true);
		send(anna, message("rename").put("title", "Intro").put("alias", "Taken"));
		assertThat(anna.next("rename-rejected").path("field").asString()).isEqualTo("alias");
		send(anna, message("rename").put("title", "Intro").put("alias", "free-alias"));
		assertThat(anna.next("renamed").path("alias").asString()).isEqualTo("free-alias");
	}

	@ParameterizedTest
	@CsvSource({ "a,true", "'a-b',true", "A,false", "a--b,false", "-a,false", "a b,false" })
	void anAliasHasLowerCaseLettersDigitsAndSingleHyphens(String alias, boolean accepted) {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		send(anna, message("rename").put("title", "Intro").put("alias", alias));
		assertThat(anna.next(accepted ? "renamed" : "rename-rejected")).isNotNull();
	}

	@ParameterizedTest
	@CsvSource({ "60,true", "61,false" })
	void anAliasOf60CharactersIsAcceptedAndOneOf61IsRejected(int length, boolean accepted) {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		send(anna, message("rename").put("title", "Intro").put("alias", "a".repeat(length)));
		assertThat(anna.next(accepted ? "renamed" : "rename-rejected")).isNotNull();
	}

	@Test
	void theMarkerChangedOfASolutionChapterFollowsTheSavedTextAndDiffersFromTheBase() {
		this.jdbc.update("""
				UPDATE solution_document_chapters SET base_version = NULL, base_title = 'Intro', base_alias = NULL,
				base_content = 'start', changed = false WHERE id = ?""", solution().chapter());
		CollaborationClient anna = joinSolution(writer());
		send(anna, message("enter", solution().chapter()).put("write", true).put("schema", 1));
		String epoch = anna.next("state").path("epoch").asString();
		JsonNode request = anna.next("seed-request");
		send(anna, message("seed", solution().chapter()).put("version", request.path("version").asLong()).put("client", 1)
			.put("counter", 1).put("data", data(10)));
		anna.next("ack");
		update(anna, solution().chapter(), epoch, 1, 2, 10);
		save(anna, solution().chapter(), epoch, 2, "changed text");
		assertThat(solutionChanged()).isTrue();
		update(anna, solution().chapter(), epoch, 1, 3, 10);
		save(anna, solution().chapter(), epoch, 3, "start");
		assertThat(solutionChanged()).isFalse();
		// the marker moved twice: both saves announced the solution at once
		assertThat(this.recorder.hints).hasSize(2);
		assertThat(this.recorder.hints).allSatisfy((hint) -> {
			assertThat(hint.solutionId()).isEqualTo(solution().solution());
			assertThat(hint.entityId()).isNull();
		});
	}

	private boolean solutionChanged() {
		return this.jdbc.queryForObject("SELECT changed FROM solution_document_chapters WHERE id = ?", Boolean.class,
				solution().chapter());
	}

	private String title() {
		return this.jdbc.queryForObject("SELECT title FROM entity_document_chapters WHERE id = ?", String.class,
				this.doc.chapter());
	}

	private int auditCount(String type) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ? AND details->>'chapterId' = ?",
				Integer.class, type, this.doc.chapter().toString());
	}

	private int closedAudit(String reason) {
		return this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'documentation.chapter-version-closed'
				AND details->>'chapterId' = ? AND details->>'reason' = ?""", Integer.class, this.doc.chapter().toString(), reason);
	}

	/** The writer saves a text that differs from the saved one; the counter is the next of its client. */
	private long edit(CollaborationClient client, String epoch, long counter, String text) {
		update(client, epoch, 1, counter, 10);
		return save(client, epoch, counter, text).path("version").asLong();
	}

	// ------------------------------------------------------------------ versions (D6)

	@ParameterizedTest
	@CsvSource({ "119,false", "120,true" })
	void anOpenVersionClosesAfter2MinutesWithoutASaveAndNotBefore(long seconds, boolean closed) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		edit(anna, epoch, 2, "text");
		assertThat(versions("closed_at IS NULL")).isOne();
		step(Duration.ofSeconds(seconds));
		assertThat(versions("closed_at IS NULL")).isEqualTo(closed ? 0 : 1);
		assertThat(versions("close_reason = 'idle'")).isEqualTo(closed ? 1 : 0);
		assertThat(closedAudit("idle")).isEqualTo(closed ? 1 : 0);
	}

	@ParameterizedTest
	@CsvSource({ "59,false", "60,true" })
	void aVersionOfAPersonWhoKeepsSavingClosesAfter15MinutesAndNotBefore(long lastSeconds, boolean closed) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		edit(anna, epoch, 2, "text 1");
		for (int minute = 1; minute <= 14; minute++) {
			step(Duration.ofMinutes(1));
			edit(anna, epoch, 2 + minute, "text " + (minute + 1));
		}
		// 14:00 after the opening, the last save is 14:00 old; the maximum comes in 1 minute
		step(Duration.ofSeconds(lastSeconds));
		assertThat(versions("closed_at IS NULL")).isEqualTo(closed ? 0 : 1);
		assertThat(versions("close_reason = 'max'")).isEqualTo(closed ? 1 : 0);
		assertThat(closedAudit("max")).isEqualTo(closed ? 1 : 0);
	}

	@Test
	void theWindowsAreTakenAtTheOpeningAndAChangedSettingAppliesToVersionsOpenedAfterwards() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		edit(anna, epoch, 2, "text");
		this.jdbc.update("UPDATE system_settings SET collaboration_version_idle_minutes = 1");
		step(Duration.ofSeconds(60));
		// the version opened with 2 minutes
		assertThat(versions("closed_at IS NULL")).isOne();
		assertThat(versions("idle_minutes = 2")).isOne();
		step(Duration.ofSeconds(60));
		assertThat(versions("closed_at IS NULL")).isZero();
		edit(anna, epoch, 3, "text two");
		assertThat(versions("closed_at IS NULL AND idle_minutes = 1")).isOne();
		step(Duration.ofSeconds(60));
		assertThat(versions("closed_at IS NULL")).isZero();
	}

	@Test
	void twoPersonsEachHaveAnOpenVersionAndASaveMovesOnlyItsOwn() {
		TestSession annaSession = writer();
		TestSession benSession = writer();
		CollaborationClient anna = join(annaSession);
		CollaborationClient ben = join(benSession);
		String epoch = seeded(anna);
		enter(ben, true);
		long first = edit(anna, epoch, 2, "annas text");
		long second = edit(ben, epoch, 3, "bens text");
		assertThat(versions("closed_at IS NULL")).isEqualTo(2);
		assertThat(versions("closed_at IS NULL AND version = " + first)).isOne();
		assertThat(versions("closed_at IS NULL AND version = " + second)).isOne();
		long moved = edit(anna, epoch, 4, "annas second");
		assertThat(versions("closed_at IS NULL AND version = " + moved + " AND saved_by = " + personId(annaSession))).isOne();
		assertThat(versions("closed_at IS NULL AND version = " + second)).isOne();
	}

	@Test
	void aVersionStaysOpenWhileAnotherConnectionOfThePersonWritesAndClosesWhenTheLastOneLeaves() {
		TestSession person = writer();
		CollaborationClient first = join(person);
		CollaborationClient second = join(person);
		String epoch = seeded(first);
		enter(second, true);
		edit(first, epoch, 2, "text");
		send(first, message("leave"));
		sleep(500);
		assertThat(versions("closed_at IS NULL")).isOne();
		send(second, message("leave"));
		awaitTrue("closed", () -> versions("closed_at IS NULL") == 0);
		assertThat(versions("close_reason = 'left'")).isOne();
	}

	@Test
	void aWriteFromElsewhereClosesTheOpenVersionsOfAllPersonsWithTheReasonWrite() {
		TestSession annaSession = writer();
		CollaborationClient anna = join(annaSession);
		CollaborationClient ben = join(writer());
		String epoch = seeded(anna);
		enter(ben, true);
		long annas = edit(anna, epoch, 2, "annas text");
		edit(ben, epoch, 3, "bens text");
		assertThat(versions("closed_at IS NULL")).isEqualTo(2);
		MvcTestResult saved = apiSave(annaSession, version(), "from the API");
		assertThat(saved).hasStatus(HttpStatus.OK);
		assertThat(versions("closed_at IS NULL AND close_reason IS NULL AND saved_by IS NOT NULL AND version <= " + annas)).isZero();
		assertThat(versions("close_reason = 'write'")).isEqualTo(2);
		assertThat(closedAudit("write")).isEqualTo(2);
	}

	@Test
	void aRestoreClosesTheOpenVersionsOfAllPersonsWithTheReasonRestore() {
		TestSession annaSession = writer();
		CollaborationClient anna = join(annaSession);
		String epoch = seeded(anna);
		edit(anna, epoch, 2, "annas text");
		assertThat(versions("closed_at IS NULL")).isOne();
		this.jdbc.update("""
				INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by, opened_at, closed_at)
				VALUES (?, 1, 'Intro', 'start', ?, now(), now())""", this.doc.chapter(), this.doc.owner());
		MvcTestResult restored = api(HttpMethod.POST, chapterPath() + "/restore", JSON.createObjectNode().put("version", 1),
				annaSession, version());
		assertThat(restored).hasStatus(HttpStatus.OK);
		assertThat(versions("close_reason = 'restore'")).isOne();
		assertThat(closedAudit("restore")).isOne();
	}

	@Test
	void aVersionThatMovedUpAnswers404ForReadingAndRestoringAndTheListShowsTheNewNumber() throws Exception {
		TestSession annaSession = writer();
		CollaborationClient anna = join(annaSession);
		String epoch = seeded(anna);
		long first = edit(anna, epoch, 2, "one");
		long second = edit(anna, epoch, 3, "two");
		assertThat(second).isGreaterThan(first);
		assertThat(api(HttpMethod.GET, chapterPath() + "/versions/" + first, null, annaSession, null))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(api(HttpMethod.POST, chapterPath() + "/restore", JSON.createObjectNode().put("version", first), annaSession,
				version())).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(api(HttpMethod.GET, chapterPath() + "/versions/" + second, null, annaSession, null)).hasStatus(HttpStatus.OK);
		MvcTestResult list = api(HttpMethod.GET, chapterPath() + "/versions", null, annaSession, null);
		assertThat(list).hasStatus(HttpStatus.OK);
		assertThat(list.getResponse().getContentAsString()).contains("\"version\":" + second)
			.doesNotContain("\"version\":" + first + ",");
	}

	@Test
	void theAuditNamesTheOpeningAndTheEndWithReasonAndFinalNumberAndNoText() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		edit(anna, epoch, 2, "secret words");
		long last = edit(anna, epoch, 3, "more secret words");
		assertThat(auditCount("documentation.chapter-updated")).isOne();
		send(anna, message("leave"));
		awaitTrue("closed", () -> versions("closed_at IS NULL") == 0);
		JsonNode event = JSON.readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'documentation.chapter-version-closed'
				AND details->>'chapterId' = ?""", String.class, this.doc.chapter().toString()));
		assertThat(event.path("reason").asString()).isEqualTo("left");
		assertThat(event.path("version").asLong()).isEqualTo(last);
		assertThat(event.toString()).doesNotContain("secret");
		assertThat(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'documentation.chapter-updated'
				AND details->>'chapterId' = ?""", String.class, this.doc.chapter().toString())).doesNotContain("secret");
	}

	// ------------------------------------------------------------------ live hints (D6)

	@ParameterizedTest
	@CsvSource({ "4999,false", "5000,true" })
	void aSaveHintsTheLiveViewsAtMostOncePer5SecondsForAChapter(long millis, boolean hinted) {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		edit(anna, epoch, 2, "one");
		assertThat(this.recorder.hints).hasSize(1);
		assertThat(this.recorder.hints.get(0).entityId()).isEqualTo(this.doc.entity());
		assertThat(this.recorder.hints.get(0).solutionId()).isNull();
		step(Duration.ofMillis(millis));
		edit(anna, epoch, 3, "two");
		assertThat(this.recorder.hints).hasSize(hinted ? 2 : 1);
	}

	@Test
	void aChangeOfProgressHintsAtOnceAlsoWithinThe5Seconds() {
		CollaborationClient anna = join(writer());
		String epoch = seeded(anna);
		edit(anna, epoch, 2, "one");
		assertThat(this.recorder.hints).hasSize(1);
		// the chapter becomes empty: the progress changes
		edit(anna, epoch, 3, "");
		assertThat(this.recorder.hints).as("after the empty text").hasSize(2);
		edit(anna, epoch, 4, "again");
		assertThat(this.recorder.hints).as("after again, content is [" + content() + "]").hasSize(3);
		// no change of progress: held back
		edit(anna, epoch, 5, "more");
		assertThat(this.recorder.hints).hasSize(3);
	}

}
