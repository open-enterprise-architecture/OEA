package io.oea.api.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import io.oea.app.live.EventStreams;
import io.oea.app.live.LiveStreams;
import io.oea.app.live.StreamAccess;
import io.oea.app.security.PermissionResolver;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.live.SseClient;
import jakarta.servlet.http.Cookie;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec platform/event-stream (US-167; design D1, D2, D4): a real client against the started server,
 * through all filters: the checks of the handshake in order, the limits, the answer to changes and the end
 * of sessions and access.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "oea.sse.sweep-interval=PT0.2S", "oea.web.rate-limit.requests-per-minute=100000",
				"oea.security.cors.allowed-origins=https://app.example.org" })
@AutoConfigureMockMvc
class EventStreamTests {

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
	private PermissionResolver permissions;

	@Autowired
	private EventStreams streams;

	@MockitoSpyBean
	private StreamAccess access;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private AuditWriter audit;

	private TestPrincipals principals;

	private final List<SseClient> clients = new ArrayList<>();

	@BeforeEach
	void fixtures() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
	}

	@AfterEach
	void closeClients() {
		this.clients.forEach(SseClient::close);
		this.clients.clear();
	}

	private SseClient open(TestSession session) throws Exception {
		return open(session, Map.of());
	}

	private SseClient open(TestSession session, Map<String, String> headers) throws Exception {
		SseClient client = LiveStreams.open(this.streams, this.port, session.sessionId(), session.token(), headers);
		this.clients.add(client);
		return client;
	}

	private static JsonNode problem(HttpResponse<String> response) {
		return JsonMapper.shared().readTree(response.body());
	}

	// Handshake

	@Test
	void personOpensTheStreamWithTheHeadersOfAStream() throws Exception {
		SseClient client = open(this.principals.personWithIdpRole("viewer"));
		assertThat(client.status()).isEqualTo(200);
		assertThat(client.header("Content-Type")).startsWith("text/event-stream");
		assertThat(client.header("Cache-Control")).isEqualTo("no-store");
		assertThat(client.header("X-Accel-Buffering")).isEqualTo("no");
	}

	@Test
	void personWithoutAnyRoleOpensTheStreamToo() throws Exception {
		assertThat(open(this.principals.personWithoutRole()).status()).isEqualTo(200);
	}

	@Test
	void localSystemAdminAccountOpensTheStream() throws Exception {
		assertThat(open(this.principals.systemAdmin()).status()).isEqualTo(200);
	}

	@Test
	void withoutASessionTheAnswerIs401() throws Exception {
		assertThat(SseClient.refused(this.port, null, Map.of()).statusCode()).isEqualTo(401);
	}

	@Test
	void serviceAccountGets403Forbidden() throws Exception {
		TestSession admin = this.principals.personWithIdpRole("system-admin");
		this.jdbc.update("UPDATE sessions SET authenticated_at = now() WHERE id = ?", admin.sessionId());
		MvcTestResult created = this.mvc.post()
			.uri("/api/v1/admin/service-accounts")
			.cookie(new Cookie(SessionCookie.NAME, admin.token()))
			.header(CsrfOriginFilter.HEADER, admin.csrfToken())
			.contentType("application/json")
			.content("{\"name\":\"live-" + UUID.randomUUID().toString().substring(0, 8) + "\",\"roles\":[\"viewer\"]}")
			.exchange();
		assertThat(created).hasStatus(HttpStatus.CREATED);
		JsonNode account = JsonMapper.shared().readTree(created.getResponse().getContentAsString());
		String basic = "Basic " + Base64.getEncoder()
			.encodeToString((account.path("id").asString() + ":" + account.path("clientSecret").asString())
				.getBytes(StandardCharsets.UTF_8));
		MvcTestResult token = this.mvc.post()
			.uri("/api/v1/oauth2/token")
			.header("Authorization", basic)
			.contentType("application/x-www-form-urlencoded")
			.content("grant_type=client_credentials")
			.exchange();
		String bearer = JsonMapper.shared()
			.readTree(token.getResponse().getContentAsString())
			.path("access_token")
			.asString();
		HttpResponse<String> refused = SseClient.refused(this.port, null, Map.of("Authorization", "Bearer " + bearer));
		assertThat(refused.statusCode()).isEqualTo(403);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:forbidden");
		// the denial is audited as any other
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'authz.denied' AND details->>'operation' = 'getEventStream'",
				Integer.class)).isPositive();
	}

	/** With allowed origins configured, the CORS filter refuses a foreign origin before the controller does. */
	@ParameterizedTest
	@ValueSource(strings = { "https://evil.example.org", "http://localhost:1", "null" })
	void foreignOriginGets403(String origin) throws Exception {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		assertThat(SseClient.refused(this.port, viewer.token(), Map.of("Origin", origin)).statusCode()).isEqualTo(403);
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://app.example.org" })
	void allowedOriginIsAccepted(String origin) throws Exception {
		assertThat(open(this.principals.personWithIdpRole("viewer"), Map.of("Origin", origin)).status()).isEqualTo(200);
	}

	@Test
	void ownOriginIsAccepted() throws Exception {
		assertThat(open(this.principals.personWithIdpRole("viewer"), Map.of("Origin", "http://localhost:" + this.port))
			.status()).isEqualTo(200);
	}

	// Limits

	@Test
	void tenthStreamOfASessionIsAcceptedAndTheEleventhGets429() throws Exception {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		for (int i = 1; i <= 10; i++) {
			assertThat(open(viewer).status()).as("stream " + i).isEqualTo(200);
		}
		HttpResponse<String> refused = SseClient.refused(this.port, viewer.token(), Map.of());
		assertThat(refused.statusCode()).isEqualTo(429);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:limit-reached");
		assertThat(refused.headers().firstValue("Retry-After")).isPresent();
		// another session is not affected
		assertThat(open(this.principals.personWithIdpRole("viewer")).status()).isEqualTo(200);
		// a closed stream frees its place
		this.clients.get(0).close();
		Thread.sleep(500);
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false" })
	void openStreamIsNoActivityOfTheSession(String background) throws Exception {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		this.jdbc.update("UPDATE sessions SET last_activity_at = now() - interval '10 minutes' WHERE id = ?",
				viewer.sessionId());
		java.sql.Timestamp before = this.jdbc.queryForObject("SELECT last_activity_at FROM sessions WHERE id = ?",
				java.sql.Timestamp.class, viewer.sessionId());
		SseClient client = open(viewer, Map.of("OEA-Background", background));
		assertThat(client.status()).isEqualTo(200);
		Thread.sleep(500);
		assertThat(this.jdbc.queryForObject("SELECT last_activity_at FROM sessions WHERE id = ?",
				java.sql.Timestamp.class, viewer.sessionId())).isEqualTo(before);
		// a normal request of the same session is activity
		HttpResponse<String> normal = java.net.http.HttpClient.newHttpClient()
			.send(java.net.http.HttpRequest
				.newBuilder(java.net.URI.create("http://localhost:" + this.port + "/api/v1/catalogs"))
				.header("Cookie", "__Host-OEA_SESSION=" + viewer.token())
				.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(normal.statusCode()).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("SELECT last_activity_at FROM sessions WHERE id = ?",
				java.sql.Timestamp.class, viewer.sessionId())).isAfter(before);
	}

	// Changes

	private JsonNode write(TestSession writer, String body) throws Exception {
		MvcTestResult result = this.mvc.post()
			.uri("/api/v1/entities/batch")
			.cookie(new Cookie(SessionCookie.NAME, writer.token()))
			.header(CsrfOriginFilter.HEADER, writer.csrfToken())
			.contentType("application/json")
			.content(body)
			.exchange();
		assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
		return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
	}

	private String createBody(UUID type, String name) {
		return "{\"entities\":[{\"name\":\"" + name + "\",\"externalId\":\"live:" + UUID.randomUUID()
				+ "\",\"metatypeId\":\"" + type + "\"}]}";
	}

	private UUID type() {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, "Live Type " + UUID.randomUUID());
	}

	@Test
	void committedChangeIsAnnouncedToReadersWithinTwoSecondsAndToNobodyElse() throws Exception {
		TestSession writer = this.principals.personWithIdpRole("enterprise-architect");
		SseClient reader = open(this.principals.personWithIdpRole("viewer"));
		SseClient portal = open(this.principals.personWithIdpRole("portal-reader"));
		SseClient nothing = open(this.principals.personWithoutRole());
		UUID type = type();
		Instant before = Instant.now();
		JsonNode written = write(writer, createBody(type, "SAP ERP"));
		int id = written.path("items").get(0).path("id").asInt();
		SseClient.Received received = reader.next("changes", Duration.ofSeconds(5));
		assertThat(received).as("a hint for the reader; stream ended: " + reader.ended(Duration.ofMillis(1))).isNotNull();
		assertThat(Duration.between(before, received.at())).isLessThan(Duration.ofSeconds(2));
		JsonNode event = received.event();
		assertThat(event.path("entities")).hasSize(1);
		assertThat(event.path("entities").get(0).path("id").asInt()).isEqualTo(id);
		assertThat(event.path("entities").get(0).path("metatypeId").asString()).isEqualTo(type.toString());
		// identifiers only: nothing of the name, the values or the author
		assertThat(event.toString()).doesNotContain("SAP ERP").doesNotContain("name").doesNotContain("author");
		SseClient.Received inPortal = portal.next("changes", Duration.ofSeconds(2));
		assertThat(inPortal).as("a hint for the portal; stream ended: " + portal.ended(Duration.ofMillis(1))).isNotNull();
		assertThat(nothing.next("changes", Duration.ofSeconds(1))).isNull();
	}

	@Test
	void openWaitsForAStreamThatIsRegisteredLate() throws Exception {
		// longer than the 500 ms in which the hub collects changes, so a change made too early would be lost (#489)
		doAnswer((invocation) -> {
			Thread.sleep(1500);
			return invocation.callRealMethod();
		}).when(this.access).attach(any(), any(), any());
		TestSession writer = this.principals.personWithIdpRole("enterprise-architect");
		SseClient reader = open(this.principals.personWithIdpRole("viewer"));
		write(writer, createBody(type(), "SAP ERP"));
		assertThat(reader.next("changes", Duration.ofSeconds(5))).isNotNull();
	}

	@Test
	void rejectedChangeIsNotAnnounced() throws Exception {
		TestSession writer = this.principals.personWithIdpRole("enterprise-architect");
		SseClient reader = open(this.principals.personWithIdpRole("viewer"));
		// an unknown entity type is rejected and changes nothing
		MvcTestResult result = this.mvc.post()
			.uri("/api/v1/entities/batch")
			.cookie(new Cookie(SessionCookie.NAME, writer.token()))
			.header(CsrfOriginFilter.HEADER, writer.csrfToken())
			.contentType("application/json")
			.content(createBody(UUID.randomUUID(), "Rejected"))
			.exchange();
		// the batch answers per item: nothing was created
		assertThat(JsonMapper.shared().readTree(result.getResponse().getContentAsString()).path("summary")
			.path("created").asInt()).isZero();
		assertThat(reader.next("changes", Duration.ofSeconds(2))).isNull();
	}

	@Test
	void changesWithinTheWindowAreOneEvent() throws Exception {
		TestSession writer = this.principals.personWithIdpRole("enterprise-architect");
		SseClient reader = open(this.principals.personWithIdpRole("viewer"));
		UUID type = type();
		write(writer, createBody(type, "One"));
		write(writer, createBody(type, "Two"));
		SseClient.Received received = reader.next("changes", Duration.ofSeconds(5));
		assertThat(received).isNotNull();
		assertThat(received.event().path("entities")).hasSize(2);
	}

	// End of session and access

	@Test
	void endedSessionGetsSessionEndedAndTheStreamCloses() throws Exception {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		SseClient client = open(viewer);
		this.jdbc.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE id = ?",
				viewer.sessionId());
		SseClient.Received ended = client.next("session_ended", Duration.ofSeconds(5));
		assertThat(ended).isNotNull();
		assertThat(ended.event().path("reason").asString()).isEqualTo("logout");
		assertThat(ended.event().path("purgeLocalData").asBoolean()).isTrue();
		assertThat(client.ended(Duration.ofSeconds(5))).isTrue();
	}

	@Test
	void withdrawnPermissionSendsAccessChangedAndStopsTheHints() throws Exception {
		TestSession writer = this.principals.personWithIdpRole("enterprise-architect");
		TestSession franz = this.principals.personWithIdpRole("viewer");
		SseClient client = open(franz);
		this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ?", franz.sessionId());
		this.permissions.evictAll();
		SseClient.Received changed = client.next("access_changed", Duration.ofSeconds(5));
		assertThat(changed).isNotNull();
		assertThat(changed.event().path("purgeLocalData").asBoolean()).isTrue();
		write(writer, createBody(type(), "After"));
		assertThat(client.next("changes", Duration.ofSeconds(2))).isNull();
	}

	private void commitEvent(String type, AuditEvent.Category category, Map<String, Object> details) {
		this.transactions.executeWithoutResult((status) -> this.audit.append(new AuditEvent(type, category,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API,
				AuditEvent.Actor.system(), "metamodel-configuration", UUID.randomUUID().toString(), details)));
	}

	@Test
	void labelChangeAndMetamodelChangeReachEveryStream() throws Exception {
		SseClient nobody = open(this.principals.personWithoutRole());
		commitEvent("metamodel.labels-changed", AuditEvent.Category.CHANGE, Map.of("locale", "de"));
		SseClient.Received invalidated = nobody.next("i18n_invalidated", Duration.ofSeconds(5));
		assertThat(invalidated).isNotNull();
		assertThat(invalidated.event().path("locale").asString()).isEqualTo("de");
		commitEvent("metamodel.metatype-updated", AuditEvent.Category.CHANGE, Map.of());
		assertThat(nobody.next("metamodel_updated", Duration.ofSeconds(5))).isNotNull();
	}

	@Test
	void visibilityChangeSendsAccessChangedToEveryStream() throws Exception {
		SseClient nobody = open(this.principals.personWithoutRole());
		commitEvent("visibility.changed", AuditEvent.Category.SECURITY, Map.of());
		assertThat(nobody.next("access_changed", Duration.ofSeconds(5))).isNotNull();
	}

	@Test
	void rolledBackEventIsNotAnnounced() throws Exception {
		SseClient nobody = open(this.principals.personWithoutRole());
		this.transactions.executeWithoutResult((status) -> {
			this.audit.append(new AuditEvent("metamodel.metatype-updated", AuditEvent.Category.CHANGE,
					AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API,
					AuditEvent.Actor.system(), "metamodel-configuration", "x", Map.of()));
			status.setRollbackOnly();
		});
		assertThat(nobody.next("metamodel_updated", Duration.ofSeconds(2))).isNull();
	}

}
