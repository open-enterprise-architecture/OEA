package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.DocumentFixtures;
import io.oea.testsupport.collaboration.DocumentFixtures.EntityDocument;
import io.oea.testsupport.collaboration.DocumentFixtures.SolutionDocument;
import io.oea.testsupport.time.MutableClock;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Real WebSocket clients against the started server for the tests of the session of a document (change
 * us-178-document-co-editing): the injected clock can be moved, the sweep does not run by itself and is called by the
 * test, the server does not read the updates so the tests send arbitrary bytes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(DocumentTestBase.ClockConfiguration.class)
@TestPropertySource(properties = { "oea.collaboration.sweep-interval=PT1H", "oea.web.rate-limit.requests-per-minute=100000" })
abstract class DocumentTestBase {

	protected static final JsonMapper JSON = JsonMapper.shared();

	protected static final String SUBPROTOCOL = "oea.documentation.v1";

	@LocalServerPort
	protected int port;

	@Autowired
	protected JdbcTemplate jdbc;

	@Autowired
	protected Sessions sessions;

	@Autowired
	protected SystemAdminAccountRepository accounts;

	@Autowired
	protected PermissionResolver resolver;

	@Autowired
	protected DocumentSweep sweep;

	@Autowired
	protected DocumentSessions documents;

	@Autowired
	protected MutableClock clock;

	@Autowired
	protected MockMvcTester mvc;

	protected TestPrincipals principals;

	protected EntityDocument doc;

	private SolutionDocument solutionDoc;

	protected final List<CollaborationClient> clients = new ArrayList<>();

	@BeforeEach
	void documentFixture() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.doc = DocumentFixtures.entityDocument(this.jdbc);
		this.solutionDoc = null;
	}

	@AfterEach
	void documentClean() {
		this.clients.forEach(CollaborationClient::close);
		this.clients.clear();
		awaitTrue("connections closed", () -> this.documents.connections().isEmpty());
		DocumentFixtures.clean(this.jdbc);
	}

	protected SolutionDocument solution() {
		if (this.solutionDoc == null) {
			this.solutionDoc = DocumentFixtures.solutionDocument(this.jdbc, this.doc);
		}
		return this.solutionDoc;
	}

	// ------------------------------------------------------------------ people

	protected TestSession writer() {
		return current(this.principals.personWithIdpRole("enterprise-architect"));
	}

	protected TestSession reader() {
		return current(this.principals.personWithIdpRole("viewer"));
	}

	/** A person with the permissions of a role of its own. */
	protected TestSession holder(String role, String... permissions) {
		DocumentFixtures.role(this.jdbc, role, permissions);
		return current(this.principals.personWithIdpRole(role));
	}

	/** The sessions are stored with the time of the database; the clock of the test says another time. */
	protected TestSession current(TestSession session) {
		this.jdbc.update("UPDATE sessions SET authenticated_at = ?, last_activity_at = ? WHERE id = ?",
				Timestamp.from(this.clock.instant()), Timestamp.from(this.clock.instant()), session.sessionId());
		return session;
	}

	protected long personId(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, session.sessionId());
	}

	// ------------------------------------------------------------------ connections

	protected CollaborationClient join(TestSession session) {
		return open(this.doc.path(), session);
	}

	protected CollaborationClient joinSolution(TestSession session) {
		return open(solution().path(), session);
	}

	protected CollaborationClient open(String path, TestSession session) {
		CollaborationClient client = CollaborationClient.connect(Options.ofPath(this.port, path, session.token(), SUBPROTOCOL));
		this.clients.add(client);
		client.next("welcome");
		return client;
	}

	protected static void send(CollaborationClient client, ObjectNode message) {
		client.send(message.toString());
	}

	protected ObjectNode message(String type) {
		return message(type, this.doc.chapter());
	}

	protected static ObjectNode message(String type, UUID chapter) {
		return JSON.createObjectNode().put("type", type).put("chapter", chapter.toString());
	}

	protected JsonNode enter(CollaborationClient client, boolean write) {
		return enter(client, this.doc.chapter(), write);
	}

	protected JsonNode enter(CollaborationClient client, UUID chapter, boolean write) {
		send(client, message("enter", chapter).put("write", write).put("schema", 1));
		return client.next("state");
	}

	protected static String data(int bytes) {
		byte[] raw = new byte[bytes];
		Arrays.fill(raw, (byte) 7);
		return Base64.getEncoder().encodeToString(raw);
	}

	protected JsonNode seed(CollaborationClient client, long counter) {
		return seed(client, this.doc.chapter(), counter, 10);
	}

	protected JsonNode seed(CollaborationClient client, UUID chapter, long counter, int bytes) {
		JsonNode request = client.next("seed-request");
		assertThat(request).isNotNull();
		send(client, message("seed", chapter).put("version", request.path("version").asLong()).put("client", 1)
			.put("counter", counter).put("data", data(bytes)));
		return client.next("ack");
	}

	protected JsonNode update(CollaborationClient client, String epoch, long clientId, long counter, int bytes) {
		return update(client, this.doc.chapter(), epoch, clientId, counter, bytes);
	}

	protected JsonNode update(CollaborationClient client, UUID chapter, String epoch, long clientId, long counter, int bytes) {
		send(client, message("update", chapter).put("epoch", epoch).put("client", clientId).put("counter", counter)
			.put("data", data(bytes)));
		return client.next("ack");
	}

	protected JsonNode save(CollaborationClient client, String epoch, long seq, String content) {
		return save(client, this.doc.chapter(), epoch, seq, content);
	}

	protected JsonNode save(CollaborationClient client, UUID chapter, String epoch, long seq, String content) {
		send(client, message("text", chapter).put("epoch", epoch).put("seq", seq).put("content", content));
		return client.next("saved");
	}

	/** A writer in the entity chapter whose state has the seed (seq 1); the epoch. */
	protected String seeded(CollaborationClient client) {
		String epoch = enter(client, true).path("epoch").asString();
		seed(client, 1);
		return epoch;
	}

	// ------------------------------------------------------------------ the chapter

	protected String content() {
		return this.jdbc.queryForObject("SELECT content FROM entity_document_chapters WHERE id = ?", String.class, this.doc.chapter());
	}

	protected long version() {
		return this.jdbc.queryForObject("SELECT version FROM entity_document_chapters WHERE id = ?", Long.class, this.doc.chapter());
	}

	/** A write from elsewhere: a new version of the chapter with another text. */
	protected long writeElsewhere(String content) {
		this.jdbc.update("UPDATE entity_document_chapters SET content = ?, version = version + 1 WHERE id = ?", content,
				this.doc.chapter());
		return version();
	}

	protected int versions(String where) {
		return this.jdbc.queryForObject(
				"SELECT count(*) FROM entity_document_chapter_versions WHERE chapter_id = ? AND " + where, Integer.class,
				this.doc.chapter());
	}

	protected int states() {
		return this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_states", Integer.class);
	}

	protected int updates() {
		return this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_updates", Integer.class);
	}

	// ------------------------------------------------------------------ the REST API

	/** A call of the API as the person; {@code ifMatch} is the version of the chapter or document, or null. */
	protected MvcTestResult api(HttpMethod method, String path, ObjectNode body, TestSession session, Long ifMatch) {
		var request = this.mvc.method(method)
			.uri("/api/v1" + path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken());
		if (ifMatch != null) {
			request = request.header("If-Match", "\"" + ifMatch + "\"");
		}
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	protected String chapterPath() {
		return "/entities/" + this.doc.entity() + "/documentation/" + this.doc.collection() + "/chapters/" + this.doc.chapter();
	}

	/** Saves the chapter through the API (a write from elsewhere). */
	protected MvcTestResult apiSave(TestSession session, long ifMatch, String content) {
		return api(HttpMethod.PUT, chapterPath(), JSON.createObjectNode().put("title", "Intro").put("content", content)
			.putNull("alias"), session, ifMatch);
	}

	// ------------------------------------------------------------------ time

	/** Moves the clock, lets every client answer with a pong (a frame at the new time), then runs the sweep. */
	protected void step(Duration by) {
		this.clock.advance(by);
		this.clients.forEach(CollaborationClient::pong);
		awaitTrue("frames at now", () -> this.documents.connections()
			.stream()
			.allMatch((connection) -> !connection.lastFrame().isBefore(this.clock.instant())));
		this.sweep.run();
	}

	protected static void awaitTrue(String what, BooleanSupplier condition) {
		long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (System.nanoTime() < end) {
			if (condition.getAsBoolean()) {
				return;
			}
			sleep(10);
		}
		throw new AssertionError("timeout waiting for: " + what);
	}

	protected static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	/** True when nothing arrives within the time. */
	protected static boolean silent(CollaborationClient client) {
		return client.quiet(Duration.ofMillis(400));
	}

	/** The next message of the type, skipping others; or null when none comes. */
	protected static JsonNode within(CollaborationClient client, String type, Duration time) {
		long end = System.nanoTime() + time.toNanos();
		while (System.nanoTime() < end) {
			JsonNode next = client.next(Duration.ofMillis(100));
			if (next != null && type.equals(next.path("type").asString())) {
				return next;
			}
		}
		return null;
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfiguration {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock();
		}

	}

}
