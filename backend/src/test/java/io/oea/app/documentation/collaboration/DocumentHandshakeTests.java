package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationClient.Refused;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * Spec documentation/document-co-editing, requirement "Join the session of a document" (task 2.1): the answer of every
 * check of the handshake, the limits of a document (50 and 51 participants) and of the instance, and the end of the
 * session of a person.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = { "oea.collaboration.max-connections=6", "oea.collaboration.max-participants-per-diagram=3" })
class DocumentHandshakeTests extends DocumentTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Autowired
	private MockMvcTester mvc;

	private Instant startedAt;

	@BeforeEach
	void rememberTime() {
		this.startedAt = this.clock.instant();
	}

	/** The tests of the idle timeout move the clock by half an hour; the sessions of the tests after them are made at the real time. */
	@AfterEach
	void restoreTime() {
		this.clock.set(this.startedAt);
	}

	private Options options(TestSession session) {
		return Options.ofPath(this.port, this.doc.path(), session.token(), SUBPROTOCOL);
	}

	private static String problem(Refused refused) {
		return refused.body();
	}

	// ------------------------------------------------------------------ accepted

	@Test
	void aPersonWithReadPermissionJoinsAndGetsTheWelcomeAsReader() {
		try (CollaborationClient client = CollaborationClient.connect(options(reader()))) {
			assertThat(client.subprotocol()).isEqualTo(SUBPROTOCOL);
			JsonNode welcome = client.next();
			assertThat(welcome.path("type").asString()).isEqualTo("welcome");
			assertThat(welcome.path("participants")).isEmpty();
		}
	}

	@Test
	void aSolutionDocumentIsJoinedWithTheSamePermissions() {
		CollaborationClient client = joinSolution(reader());
		assertThat(client).isNotNull();
		assertThat(enter(client, solution().chapter(), false).path("writer").asBoolean()).isFalse();
	}

	// ------------------------------------------------------------------ 401

	@Test
	void withoutASessionTheAnswerIs401() {
		Refused refused = CollaborationClient.refused(Options.ofPath(this.port, this.doc.path(), null, SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(401);
		assertThat(problem(refused)).contains("urn:oea:problem:unauthenticated");
	}

	@Test
	void withARevokedSessionTheAnswerIs401() {
		TestSession viewer = reader();
		this.jdbc.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE id = ?", viewer.sessionId());
		assertThat(CollaborationClient.refused(options(viewer)).status()).isEqualTo(401);
	}

	// ------------------------------------------------------------------ 403

	@Test
	void withoutReadPermissionTheAnswerIs403() {
		TestSession franz = this.principals.personWithoutRole();
		Refused refused = CollaborationClient.refused(options(franz));
		assertThat(refused.status()).isEqualTo(403);
		assertThat(problem(refused)).contains("urn:oea:problem:forbidden");
	}

	@Test
	void aSolutionDocumentWithoutReadPermissionGets403() {
		TestSession franz = this.principals.personWithoutRole();
		Refused refused = CollaborationClient
			.refused(Options.ofPath(this.port, solution().path(), franz.token(), SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(403);
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://evil.example.org", "http://localhost:1", "null", "not a url" })
	@NullSource
	void aForeignOrAMissingOriginGets403CsrfRejected(String origin) {
		Refused refused = CollaborationClient.refused(options(reader()).origin(origin));
		assertThat(refused.status()).isEqualTo(403);
		assertThat(problem(refused)).contains("urn:oea:problem:csrf-rejected");
	}

	@Test
	void aServiceAccountWithReadPermissionGets403() throws Exception {
		TestSession admin = this.principals.personWithIdpRole("system-admin");
		this.jdbc.update("UPDATE sessions SET authenticated_at = now() WHERE id = ?", admin.sessionId());
		MvcTestResult created = this.mvc.post()
			.uri("/api/v1/admin/service-accounts")
			.cookie(new Cookie(SessionCookie.NAME, admin.token()))
			.header(CsrfOriginFilter.HEADER, admin.csrfToken())
			.contentType("application/json")
			.content("{\"name\":\"doc-" + UUID.randomUUID().toString().substring(0, 8) + "\",\"roles\":[\"viewer\"]}")
			.exchange();
		assertThat(created).hasStatus(HttpStatus.CREATED);
		JsonNode account = JSON.readTree(created.getResponse().getContentAsString());
		String basic = "Basic " + Base64.getEncoder()
			.encodeToString((account.path("id").asString() + ":" + account.path("clientSecret").asString())
				.getBytes(StandardCharsets.UTF_8));
		MvcTestResult token = this.mvc.post()
			.uri("/api/v1/oauth2/token")
			.header("Authorization", basic)
			.contentType("application/x-www-form-urlencoded")
			.content("grant_type=client_credentials")
			.exchange();
		assertThat(token).hasStatus(HttpStatus.OK);
		String bearer = JSON.readTree(token.getResponse().getContentAsString()).path("access_token").asString();
		Refused refused = CollaborationClient
			.refused(Options.ofPath(this.port, this.doc.path(), null, SUBPROTOCOL).header("Authorization", "Bearer " + bearer));
		assertThat(refused.status()).isEqualTo(403);
	}

	// ------------------------------------------------------------------ 404

	@Test
	void anUnknownEntityGets404() {
		Refused refused = CollaborationClient.refused(Options.ofPath(this.port,
				"/entities/2000000000/documentation/" + this.doc.collection() + "/collaboration", reader().token(), SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(404);
		assertThat(problem(refused)).contains("urn:oea:problem:not-found");
	}

	@Test
	void aDeletedEntityGets404() {
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE id = ?", this.doc.entity());
		assertThat(CollaborationClient.refused(options(reader())).status()).isEqualTo(404);
	}

	@Test
	void aCollectionWithoutDocumentOfTheEntityGets404() {
		Refused refused = CollaborationClient.refused(Options.ofPath(this.port,
				"/entities/" + this.doc.entity() + "/documentation/" + UUID.randomUUID() + "/collaboration", reader().token(),
				SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(404);
	}

	@Test
	void aSolutionDocumentOfAnotherSolutionGets404() {
		UUID other = this.jdbc.queryForObject(
				"INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?) RETURNING id",
				UUID.class, "Other " + UUID.randomUUID(), this.doc.owner(), this.doc.owner());
		Refused refused = CollaborationClient.refused(Options.ofPath(this.port,
				"/solutions/" + other + "/documents/" + solution().document() + "/collaboration", reader().token(), SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(404);
	}

	@Test
	void anUnknownSolutionDocumentGets404() {
		Refused refused = CollaborationClient.refused(Options.ofPath(this.port,
				"/solutions/" + solution().solution() + "/documents/" + UUID.randomUUID() + "/collaboration", reader().token(),
				SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(404);
	}

	// ------------------------------------------------------------------ 400

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "oea.documentation.v2", "oea.collaboration.v1", "other" })
	void withoutTheSubprotocolTheAnswerIs400(String subprotocol) {
		Refused refused = CollaborationClient.refused(options(reader()).subprotocol(subprotocol));
		assertThat(refused.status()).isEqualTo(400);
		assertThat(problem(refused)).contains("urn:oea:problem:validation-failed");
	}

	@Test
	void aPlainGetWithoutUpgradeHeadersGets400() throws Exception {
		HttpResponse<String> response = HttpClient.newHttpClient()
			.send(HttpRequest
				.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + this.doc.path()))
				.header("Cookie", SessionCookie.NAME + "=" + reader().token())
				.header("Origin", "http://localhost:" + this.port)
				.header("Sec-WebSocket-Protocol", SUBPROTOCOL)
				.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(400);
	}

	// ------------------------------------------------------------------ the limits

	@Test
	void theLastParticipantOfADocumentJoinsAndTheNextOneIsClosedWithDocumentFull() {
		TestSession person = reader();
		for (int index = 0; index < 3; index++) {
			join(person);
		}
		assertThat(this.documents.connections()).hasSize(3);
		CollaborationClient refused = CollaborationClient.connect(options(person));
		this.clients.add(refused);
		assertThat(refused.awaitClose(Duration.ofSeconds(10))).isEqualTo(1013);
		assertThat(refused.closeReason()).isEqualTo("document-full");
		assertThat(this.documents.connections()).hasSize(3);
		// another document is not full
		assertThat(joinSolution(person)).isNotNull();
	}

	@Test
	void aPlaceOfALeavingParticipantIsFreeAgain() {
		TestSession person = reader();
		List<CollaborationClient> joined = new ArrayList<>();
		for (int index = 0; index < 3; index++) {
			joined.add(join(person));
		}
		joined.get(0).close();
		awaitTrue("a place", () -> this.documents.connections().size() == 2);
		assertThat(join(person)).isNotNull();
	}

	@Test
	void documentsAndDiagramsShareTheInstanceLimitInBothOrders() {
		TestSession person = reader();
		UUID first = CollaborationFixtures.diagram(this.jdbc);
		UUID second = CollaborationFixtures.diagram(this.jdbc);
		// 3 diagram connections, then 3 document connections fill the 6 places; the 7th of either kind is refused
		List<CollaborationClient> opened = new ArrayList<>();
		for (int index = 0; index < 3; index++) {
			opened.add(diagram(person, index < 2 ? first : second));
		}
		for (int index = 0; index < 3; index++) {
			opened.add(join(person));
		}
		CollaborationClient documentRefused = CollaborationClient.connect(Options.ofPath(this.port, solution().path(),
				person.token(), SUBPROTOCOL));
		this.clients.add(documentRefused);
		assertThat(documentRefused.awaitClose(Duration.ofSeconds(10))).isEqualTo(1013);
		assertThat(documentRefused.closeReason()).isEqualTo("instance-full");
		CollaborationClient diagramRefused = CollaborationClient.connect(Options.of(this.port, second, person.token()));
		this.clients.add(diagramRefused);
		assertThat(diagramRefused.awaitClose(Duration.ofSeconds(10))).isEqualTo(1013);
		assertThat(diagramRefused.closeReason()).isEqualTo("instance-full");
		// a document connection that leaves frees a place for a diagram, and a diagram one for a document
		opened.get(3).close();
		awaitTrue("a place", () -> this.documents.connections().size() == 2);
		assertThat(diagram(person, second)).isNotNull();
		opened.get(0).close();
		awaitTrue("a place of a diagram", () -> this.documents.connections().size() == 2);
		sleep(300);
		assertThat(joinSolution(person)).isNotNull();
	}

	private CollaborationClient diagram(TestSession person, UUID diagram) {
		CollaborationClient client = CollaborationClient.connect(Options.of(this.port, diagram, person.token()));
		this.clients.add(client);
		client.next("welcome");
		return client;
	}

	// ------------------------------------------------------------------ the end of the session

	@Test
	void aSessionThatEndedClosesTheConnectionWithin5Seconds() {
		TestSession person = writer();
		CollaborationClient client = join(person);
		this.jdbc.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE id = ?", person.sessionId());
		step(Duration.ofSeconds(1));
		assertThat(client.awaitClose(Duration.ofSeconds(10))).isEqualTo(4401);
		assertThat(client.closeReason()).isEqualTo("session-ended");
	}

	@Test
	void aPersonWhoLostReadPermissionIsClosedAndOneWhoStillHasItIsNot() {
		TestSession losing = holder("doc-loses-read", "portal:read", "entity:read", "entity:write");
		TestSession keeping = reader();
		CollaborationClient gone = join(losing);
		CollaborationClient stays = join(keeping);
		this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ?", losing.sessionId());
		this.resolver.evictAll();
		step(Duration.ofSeconds(1));
		assertThat(gone.awaitClose(Duration.ofSeconds(10))).isEqualTo(4403);
		assertThat(gone.closeReason()).isEqualTo("access-withdrawn");
		assertThat(stays.closeCode()).isEqualTo(-1);
	}

	@Test
	void aDocumentThatIsDeletedClosesTheConnectionWith4404() {
		CollaborationClient client = join(reader());
		this.jdbc.update("DELETE FROM entity_documents WHERE id = ?", this.doc.document());
		step(Duration.ofSeconds(1));
		assertThat(client.awaitClose(Duration.ofSeconds(10))).isEqualTo(4404);
		assertThat(client.closeReason()).isEqualTo("document-deleted");
	}

	@Test
	void anEntityThatWasDeletedEndsTheSessionWith4404() {
		CollaborationClient client = join(reader());
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE id = ?", this.doc.entity());
		step(Duration.ofSeconds(1));
		assertThat(client.awaitClose(Duration.ofSeconds(10))).isEqualTo(4404);
	}

	@Test
	void aWriterLosesAndRegainsWriteAccessWithAMessage() {
		TestSession person = holder("doc-writer-toggle", "portal:read", "entity:read", "entity:write");
		CollaborationClient client = join(person);
		assertThat(enter(client, true).path("writer").asBoolean()).isTrue();
		this.jdbc.update("DELETE FROM role_permissions WHERE role_id = 'doc-writer-toggle' AND permission_id = 'entity:write'");
		this.resolver.evictAll();
		step(Duration.ofSeconds(1));
		assertThat(client.next("access").path("writable").asBoolean()).isFalse();
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES ('doc-writer-toggle', 'entity:write')");
		this.resolver.evictAll();
		step(Duration.ofSeconds(1));
		assertThat(client.next("access").path("writable").asBoolean()).isTrue();
	}

	@ParameterizedTest
	@CsvSource({ "2999,false", "3000,true" })
	void aConnectionWithoutAFrameForTheLivenessTimeIsClosedAndOneJustBeforeIsNot(long silentMillis, boolean closed) {
		CollaborationClient client = join(reader());
		this.clock.advance(Duration.ofMillis(silentMillis));
		this.sweep.run();
		if (closed) {
			assertThat(client.awaitClose(Duration.ofSeconds(10))).isEqualTo(1001);
			assertThat(client.closeReason()).isEqualTo("timeout");
			assertThat(this.documents.connections()).isEmpty();
		}
		else {
			assertThat(client.closeCode()).isEqualTo(-1);
			assertThat(this.documents.connections()).hasSize(1);
		}
	}

	// ------------------------------------------------------------------ read-only by the state of the document

	@ParameterizedTest
	@ValueSource(strings = { "archived", "not-assigned" })
	void aDocumentThatBecameReadOnlyEndsTheWritingStatesWithTheReason(String reason) {
		CollaborationClient client = join(writer());
		String epoch = seeded(client);
		assertThat(epoch).isNotEmpty();
		if ("archived".equals(reason)) {
			this.jdbc.update("UPDATE document_collections SET archived_at = now(), archived_by = ? WHERE id = ?",
					this.doc.owner(), this.doc.collection());
		}
		else {
			this.jdbc.update("DELETE FROM document_collection_metatypes WHERE collection_id = ?", this.doc.collection());
		}
		step(Duration.ofSeconds(1));
		assertThat(client.next("chapter-closed").path("reason").asString()).isEqualTo(reason);
		assertThat(states()).isZero();
		// a later request to write is answered as reader with the reason
		CollaborationClient late = join(writer());
		assertThat(enter(late, true).path("writer").asBoolean()).isFalse();
		assertThat(late.next("chapter-closed").path("reason").asString()).isEqualTo(reason);
	}

	@Test
	void aFinishedSolutionEndsTheStateOfItsDocumentWithWentLive() {
		CollaborationClient client = joinSolution(writer());
		enter(client, solution().chapter(), true);
		client.next("seed-request");
		this.jdbc.update("UPDATE solutions SET status = 'implemented' WHERE id = ?", solution().solution());
		step(Duration.ofSeconds(1));
		assertThat(client.next("chapter-closed").path("reason").asString()).isEqualTo("went-live");
	}


	// ------------------------------------------------------------------ background connections (US-179, design D7)

	private Instant lastActivity(TestSession session) {
		return this.jdbc.queryForObject("SELECT last_activity_at FROM sessions WHERE id = ?", Timestamp.class,
				session.sessionId()).toInstant();
	}

	private String pathOf(String kind) {
		return "entity".equals(kind) ? this.doc.path() : solution().path();
	}

	private CollaborationClient open(String path, String query, TestSession session) {
		CollaborationClient client = CollaborationClient
			.connect(Options.ofPath(this.port, path + query, session.token(), SUBPROTOCOL));
		this.clients.add(client);
		client.next("welcome");
		return client;
	}

	@ParameterizedTest
	@CsvSource({ "entity,?background=true,false", "solution,?background=true,false", "entity,,true", "solution,,true",
			"entity,?background=false,true", "solution,?background=false,true", "entity,?background=1,true",
			"entity,?background=TRUE,true", "entity,?background=,true", "entity,?other=true,true",
			"entity,?background=true&background=false,false" })
	void theHandshakeCountsAsActivityUnlessItIsMarkedAsBackground(String kind, String query, boolean counts) {
		TestSession person = reader();
		Instant before = lastActivity(person);
		this.clock.advance(Duration.ofSeconds(61));
		CollaborationClient client = open(pathOf(kind), (query == null) ? "" : query, person);
		assertThat(client.subprotocol()).isEqualTo(SUBPROTOCOL);
		if (counts) {
			assertThat(lastActivity(person)).isAfter(before);
		}
		else {
			assertThat(lastActivity(person)).isEqualTo(before);
		}
	}

	@ParameterizedTest
	@CsvSource({ "entity,?background=true,false", "solution,?background=true,false", "entity,,true", "solution,,true",
			"entity,?background=false,true", "entity,?background=yes,true" })
	void theMessagesCountAsActivityUnlessTheConnectionIsMarkedAsBackground(String kind, String query, boolean counts) {
		TestSession person = reader();
		CollaborationClient client = open(pathOf(kind), (query == null) ? "" : query, person);
		Instant before = lastActivity(person);
		step(Duration.ofSeconds(61));
		assertThat(lastActivity(person)).isEqualTo(before);
		UUID chapter = "entity".equals(kind) ? this.doc.chapter() : solution().chapter();
		assertThat(enter(client, chapter, false)).isNotNull();
		this.sweep.run();
		if (counts) {
			assertThat(lastActivity(person)).isAfter(before);
		}
		else {
			assertThat(lastActivity(person)).isEqualTo(before);
		}
	}

	@ParameterizedTest
	@CsvSource({ "16,101", "17,400" })
	void aValueOfTheParameterIsAcceptedUpToSixteenCharacters(int length, int status) {
		String query = "?background=" + "a".repeat(length);
		if (status == 101) {
			assertThat(open(this.doc.path(), query, reader()).subprotocol()).isEqualTo(SUBPROTOCOL);
		}
		else {
			assertThat(CollaborationClient.refused(Options.ofPath(this.port, this.doc.path() + query, reader().token(),
					SUBPROTOCOL)).status()).isEqualTo(400);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "?background=true", "?background=false" })
	void anExpiredSessionIsRefusedWithAndWithoutTheParameter(String query) {
		TestSession person = reader();
		this.clock.advance(Duration.ofMinutes(30));
		Refused refused = CollaborationClient
			.refused(Options.ofPath(this.port, this.doc.path() + query, person.token(), SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(401);
		assertThat(problem(refused)).contains("urn:oea:problem:unauthenticated");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "?background=true", "?background=false" })
	void aSessionThatIsOneSecondShortOfTheIdleTimeoutIsAcceptedWithAndWithoutTheParameter(String query) {
		TestSession person = reader();
		this.clock.advance(Duration.ofMinutes(30).minusSeconds(1));
		assertThat(open(this.doc.path(), query, person).subprotocol()).isEqualTo(SUBPROTOCOL);
	}

	@Test
	void theParameterGrantsNothingTheOtherChecksOfTheHandshakeStay() {
		TestSession franz = this.principals.personWithoutRole();
		assertThat(CollaborationClient.refused(Options.ofPath(this.port, this.doc.path() + "?background=true", franz.token(),
				SUBPROTOCOL)).status()).isEqualTo(403);
		assertThat(CollaborationClient.refused(Options.ofPath(this.port, this.doc.path() + "?background=true", null,
				SUBPROTOCOL)).status()).isEqualTo(401);
		Refused origin = CollaborationClient.refused(
				Options.ofPath(this.port, this.doc.path() + "?background=true", reader().token(), SUBPROTOCOL)
					.origin("https://evil.example.org"));
		assertThat(origin.status()).isEqualTo(403);
		assertThat(problem(origin)).contains("urn:oea:problem:csrf-rejected");
		assertThat(CollaborationClient.refused(Options.ofPath(this.port,
				"/entities/2000000000/documentation/" + this.doc.collection() + "/collaboration?background=true",
				reader().token(), SUBPROTOCOL)).status()).isEqualTo(404);
		assertThat(CollaborationClient.refused(
				Options.ofPath(this.port, this.doc.path() + "?background=true", reader().token(), "oea.documentation.v2"))
			.status()).isEqualTo(400);
	}

	@Test
	void aSessionThatEndedClosesABackgroundConnectionWith4401() {
		TestSession person = writer();
		CollaborationClient client = open(this.doc.path(), "?background=true", person);
		this.jdbc.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE id = ?", person.sessionId());
		step(Duration.ofSeconds(1));
		assertThat(client.awaitClose(Duration.ofSeconds(10))).isEqualTo(4401);
		assertThat(client.closeReason()).isEqualTo("session-ended");
	}

	@Test
	void aBackgroundConnectionDoesNotKeepTheSessionAliveAnOrdinaryOneDoes() {
		TestSession background = reader();
		TestSession ordinary = reader();
		CollaborationClient quiet = open(this.doc.path(), "?background=true", background);
		CollaborationClient active = open(this.doc.path(), "", ordinary);
		// both send a message every 61 s (the activity of a session is recorded at most once per 60 s); only those of the
		// ordinary connection are activity
		for (int round = 0; round < 20; round++) {
			step(Duration.ofSeconds(61));
			send(quiet, message("leave"));
			send(active, message("leave"));
			sleep(50);
		}
		// 29 minutes and 50 seconds after the handshake: the idle timeout is 30 minutes
		step(Duration.ofSeconds(9 * 60 + 30));
		assertThat(quiet.closeCode()).isEqualTo(-1);
		assertThat(active.closeCode()).isEqualTo(-1);
		step(Duration.ofSeconds(11));
		assertThat(quiet.awaitClose(Duration.ofSeconds(10))).isEqualTo(4401);
		assertThat(active.closeCode()).isEqualTo(-1);
	}

}
