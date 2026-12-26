package io.oea.app.documentation;

import static io.oea.app.documentation.SolutionDocumentationSupport.content;
import static io.oea.app.documentation.SolutionDocumentationSupport.json;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.documentation.collaboration.DocumentSweep;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec documentation/document-co-editing, writes from elsewhere and the go-live (task 2.5, design D6 and D7; finding A14
 * of review 1): with open sessions, the go-live of a solution and of a plateau closes the open versions, ends the sessions
 * of the solution with {@code went-live} and asks for the merge of what it wrote into the repository; the resolution
 * of a documentation conflict and a write of the solution are merged like a write through the API.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestPropertySource(properties = { "oea.collaboration.sweep-interval=PT1H", "oea.web.rate-limit.requests-per-minute=100000" })
class DocumentSessionGoLiveTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@LocalServerPort
	private int port;

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@Autowired
	private DocumentSweep sweep;

	private SolutionDocumentationSupport s;

	private final List<CollaborationClient> clients = new ArrayList<>();

	@BeforeEach
	void fixture() {
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
		this.s = new SolutionDocumentationSupport(this.mvc, this.jdbc, this.sessions, this.accounts);
		this.s.fixture();
	}

	@AfterEach
	void clean() {
		this.clients.forEach(CollaborationClient::close);
		this.clients.clear();
		sleep(300);
		this.jdbc.update("DELETE FROM documentation_text_states");
		this.s.clean();
	}

	// ------------------------------------------------------------------ a session of a chapter

	/** A writer of the chapter with a seeded state; {@code saved} is saved as its text, one more update stays unsaved. */
	private final class Session {

		final CollaborationClient client;

		final UUID chapter;

		final String epoch;

		Session(String path, TestSession person, String chapterId, String saved) {
			this.client = CollaborationClient.connect(Options.ofPath(DocumentSessionGoLiveTests.this.port, path, person.token(),
					"oea.documentation.v1"));
			DocumentSessionGoLiveTests.this.clients.add(this.client);
			this.client.next("welcome");
			this.chapter = UUID.fromString(chapterId);
			this.client.send(message("enter").put("write", true).put("schema", 1).toString());
			this.epoch = this.client.next("state").path("epoch").asString();
			JsonNode request = this.client.next("seed-request");
			this.client.send(message("seed").put("version", request.path("version").asLong()).put("client", 1).put("counter", 1)
				.put("data", data(10)).toString());
			this.client.next("ack");
			if (saved != null) {
				update(2);
				this.client.send(message("text").put("epoch", this.epoch).put("seq", 2).put("content", saved).toString());
				this.client.next("saved");
			}
		}

		ObjectNode message(String type) {
			return json().put("type", type).put("chapter", this.chapter.toString());
		}

		void update(long counter) {
			this.client.send(message("update").put("epoch", this.epoch).put("client", 1).put("counter", counter)
				.put("data", data(10)).toString());
			this.client.next("ack");
		}

	}

	private static String data(int bytes) {
		byte[] raw = new byte[bytes];
		Arrays.fill(raw, (byte) 7);
		return Base64.getEncoder().encodeToString(raw);
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private String solutionPath(JsonNode document) {
		return "/solutions/" + document.path("solutionId").asString() + "/documents/" + document.path("id").asString()
				+ "/collaboration";
	}

	private String entityPath() {
		return "/entities/" + this.s.entity + "/documentation/" + this.s.collection + "/collaboration";
	}

	private static JsonNode within(CollaborationClient client, String type, Duration time) {
		long end = System.nanoTime() + time.toNanos();
		while (System.nanoTime() < end) {
			JsonNode next = client.next(Duration.ofMillis(100));
			if (next != null && type.equals(next.path("type").asString())) {
				return next;
			}
		}
		return null;
	}

	private int open(String table, String chapterId) {
		return this.jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE chapter_id = ?::uuid AND closed_at IS NULL",
				Integer.class, chapterId);
	}

	private int closedBy(String table, String chapterId, String reason) {
		return this.jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE chapter_id = ?::uuid AND close_reason = ?",
				Integer.class, chapterId, reason);
	}

	// ------------------------------------------------------------------ the go-live of a solution

	@Test
	void theGoLiveOfASolutionClosesTheOpenVersionsEndsItsSessionsWithWentLiveAndAsksTheRepositoryWritersForTheMerge() {
		this.s.repositoryWithContent("Original");
		String repositoryChapter = this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("id").asString();
		// anna writes the repository chapter in a session: an open version of the repository chapter, unsaved text beside it
		Session anna = new Session(entityPath(), this.s.anna, repositoryChapter, "Original, edited by Anna");
		anna.update(3);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		String solutionChapter = this.s.chapter(document, "Introduction").path("id").asString();
		// michael writes the chapter of the solution in a session
		Session michael = new Session(solutionPath(document), this.s.michael, solutionChapter, "Solution text live");
		michael.update(3);
		assertThat(open("solution_document_chapter_versions", solutionChapter)).isOne();

		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		this.sweep.run();
		JsonNode closed = within(michael.client, "chapter-closed", Duration.ofSeconds(10));
		assertThat(closed).isNotNull();
		assertThat(closed.path("reason").asString()).isEqualTo("went-live");
		assertThat(open("solution_document_chapter_versions", solutionChapter)).isZero();
		assertThat(closedBy("solution_document_chapter_versions", solutionChapter, "go-live")).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_states WHERE solution_chapter_id = ?::uuid",
				Integer.class, solutionChapter)).isZero();
		// the repository chapter it wrote: the version of anna is closed before, and her session is asked for the merge
		assertThat(open("entity_document_chapter_versions", repositoryChapter)).isZero();
		assertThat(closedBy("entity_document_chapter_versions", repositoryChapter, "go-live")).isOne();
		JsonNode merge = within(anna.client, "merge-request", Duration.ofSeconds(10));
		assertThat(merge).isNotNull();
		assertThat(merge.path("content").asString()).isEqualTo("Solution text live");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'documentation.chapter-version-closed' AND details->>'reason' = 'go-live'",
				Integer.class)).isEqualTo(2);
	}

	@Test
	void aGoLiveWithUnsavedTextEndsTheSessionAndNothingOfTheStateIsKept() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		String chapter = this.s.chapter(document, "Introduction").path("id").asString();
		Session michael = new Session(solutionPath(document), this.s.michael, chapter, null);
		michael.update(2);
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		this.sweep.run();
		assertThat(within(michael.client, "chapter-closed", Duration.ofSeconds(10)).path("reason").asString())
			.isEqualTo("went-live");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_states", Integer.class)).isZero();
		// the session is read-only: a later update is refused
		michael.client.send(michael.message("update").put("epoch", michael.epoch).put("client", 1).put("counter", 9)
			.put("data", data(5)).toString());
		assertThat(within(michael.client, "reject", Duration.ofSeconds(5))).isNotNull();
	}

	// ------------------------------------------------------------------ the go-live of a plateau

	@Test
	void theGoLiveOfAPlateauEndsTheSessionsOfItsSolutionsAndClosesTheirVersions() {
		this.s.repositoryWithContent("Original");
		String baseline = this.s.baselineId();
		String target = this.s.plateau("Target 2027", baseline, "catalog");
		String crm = this.s.solutionIn(target, "CRM Replacement");
		JsonNode document = this.s.start(crm, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Plateau text");
		String chapter = this.s.chapter(document, "Introduction").path("id").asString();
		Session michael = new Session(solutionPath(document), this.s.michael, chapter, "Plateau text live");
		michael.update(3);
		assertThat(open("solution_document_chapter_versions", chapter)).isOne();

		MvcTestResult result = this.s.plateauGoLive(target);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		this.sweep.run();
		JsonNode closed = within(michael.client, "chapter-closed", Duration.ofSeconds(10));
		assertThat(closed).isNotNull();
		assertThat(closed.path("reason").asString()).isEqualTo("went-live");
		assertThat(open("solution_document_chapter_versions", chapter)).isZero();
		assertThat(closedBy("solution_document_chapter_versions", chapter, "go-live")).isOne();
	}

	// ------------------------------------------------------------------ a write of the solution and a resolution

	@Test
	void aWriteThroughTheApiInASolutionDocumentIsMergedIntoTheSessionOfItsChapter() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String chapter = this.s.chapter(document, "Introduction").path("id").asString();
		Session michael = new Session(solutionPath(document), this.s.michael, chapter, null);
		michael.update(2);
		this.s.saveOk(document, "Introduction", null, "Written through the API");
		this.sweep.run();
		JsonNode request = within(michael.client, "merge-request", Duration.ofSeconds(10));
		assertThat(request).isNotNull();
		assertThat(request.path("content").asString()).isEqualTo("Written through the API");
	}

	@Test
	void theResolutionOfADocumentationConflictIsMergedIntoTheSessionOfTheSolutionChapter() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		String chapter = this.s.chapter(document, "Introduction").path("id").asString();
		Session michael = new Session(solutionPath(document), this.s.michael, chapter, null);
		michael.update(2);
		JsonNode conflict = this.s.conflicts(this.s.solution).get(0);
		long version = this.s.chapter(document, "Introduction").path("version").asLong();
		ObjectNode body = json().put("resolution", "merged").put("repositoryVersion", 3).put("title", "Introduction")
			.put("content", "Merged text");
		body.putNull("alias");
		MvcTestResult resolved = this.s.resolve(document, conflict.path("chapterId").asString(), body, version);
		assertThat(resolved).as(() -> content(resolved)).hasStatus(HttpStatus.OK);
		this.sweep.run();
		JsonNode request = within(michael.client, "merge-request", Duration.ofSeconds(10));
		assertThat(request).isNotNull();
		assertThat(request.path("content").asString()).isEqualTo("Merged text");
	}

}
