package io.oea.api.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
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
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec diagram/collaboration-session, requirement "Join the collaboration session of a diagram" (US-161 AC4,
 * AC5; REQ-203 AC1, AC6; REQ-187): a real WebSocket client against the started server, through all
 * filters, with the answer of every check of the handshake and the first message of an accepted one.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class CollaborationHandshakeTests {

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

	private TestPrincipals principals;

	private UUID diagram;

	@BeforeEach
	void fixtures() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.diagram = CollaborationFixtures.diagram(this.jdbc);
		// after the setup phase, as on a running instance
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
	}

	private Options options(TestSession session) {
		return Options.of(this.port, this.diagram, session.token());
	}

	private static JsonNode problem(Refused refused) {
		return JsonMapper.shared().readTree(refused.body());
	}

	// Accepted

	@Test
	void personWithReadPermissionJoinsAndGetsTheWelcome() {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		try (CollaborationClient client = CollaborationClient.connect(options(viewer))) {
			assertThat(client.subprotocol()).isEqualTo("oea.collaboration.v1");
			JsonNode welcome = client.next();
			assertThat(welcome.path("type").asString()).isEqualTo("welcome");
			assertThat(welcome.path("self").path("displayName").asString()).isEqualTo("Holder of viewer");
			assertThat(welcome.path("participants")).isEmpty();
		}
	}

	@Test
	void localSystemAdminAccountJoinsWithoutPersonIdWhenItsRoleHoldsReadPermission() {
		TestSession admin = this.principals.systemAdmin();
		// the built-in role administers the instance and holds no entity:read: the account is refused
		assertThat(CollaborationClient.refused(options(admin)).status()).isEqualTo(403);
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES ('system-admin', 'entity:read')");
		try {
			this.permissions.evictAll();
			try (CollaborationClient client = CollaborationClient.connect(options(admin))) {
				JsonNode self = client.next().path("self");
				assertThat(self.path("personId").isNull()).isTrue();
				assertThat(self.path("colour").asInt()).isZero();
			}
		}
		finally {
			this.jdbc.update("DELETE FROM role_permissions WHERE role_id = 'system-admin' AND permission_id = 'entity:read'");
			this.permissions.evictAll();
		}
	}

	// Refused

	@Test
	void withoutASessionTheAnswerIs401() {
		Refused refused = CollaborationClient.refused(Options.of(this.port, this.diagram, null));
		assertThat(refused.status()).isEqualTo(401);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:unauthenticated");
	}

	@Test
	void withARevokedSessionTheAnswerIs401() {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		this.jdbc.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE id = ?",
				viewer.sessionId());
		assertThat(CollaborationClient.refused(options(viewer)).status()).isEqualTo(401);
	}

	@Test
	void withoutReadPermissionTheAnswerIs403AndTheDenialIsAudited() {
		TestSession franz = this.principals.personWithoutRole();
		Refused refused = CollaborationClient.refused(options(franz));
		assertThat(refused.status()).isEqualTo(403);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:forbidden");
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events e JOIN sessions s ON s.person_id = e.actor_person_id
				WHERE e.event_type = 'authz.denied' AND s.id = ?""", Integer.class, franz.sessionId())).isOne();
	}

	@Test
	void aSessionThatMustChangeItsPasswordGets403() {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		this.jdbc.update("UPDATE sessions SET required_action = 'change-password' WHERE id = ?", viewer.sessionId());
		Refused refused = CollaborationClient.refused(options(viewer));
		assertThat(refused.status()).isEqualTo(403);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:password-change-required");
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
			.content("{\"name\":\"collab-" + UUID.randomUUID().toString().substring(0, 8) + "\",\"roles\":[\"viewer\"]}")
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
		assertThat(token).hasStatus(HttpStatus.OK);
		String bearer = JsonMapper.shared()
			.readTree(token.getResponse().getContentAsString())
			.path("access_token")
			.asString();
		// the bearer is accepted by the API (read permission), the session is not
		assertThat(HttpClient.newHttpClient()
			.send(HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1/diagrams/" + this.diagram))
				.header("Authorization", "Bearer " + bearer)
				.build(), HttpResponse.BodyHandlers.ofString())
			.statusCode()).isEqualTo(200);
		Refused refused = CollaborationClient
			.refused(Options.of(this.port, this.diagram, null).header("Authorization", "Bearer " + bearer));
		assertThat(refused.status()).isEqualTo(403);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:forbidden");
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://evil.example.org", "http://localhost:1", "null", "not a url" })
	@NullSource
	void aForeignOrAMissingOriginGets403CsrfRejected(String origin) {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		Refused refused = CollaborationClient.refused(options(viewer).origin(origin));
		assertThat(refused.status()).isEqualTo(403);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:csrf-rejected");
	}

	@Test
	void anUnknownDiagramGets404() {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		Refused refused = CollaborationClient
			.refused(Options.of(this.port, UUID.randomUUID(), viewer.token()));
		assertThat(refused.status()).isEqualTo(404);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:not-found");
	}

	@Test
	void aDeletedDiagramGets404() {
		CollaborationFixtures.deleteDiagram(this.jdbc, this.diagram);
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		assertThat(CollaborationClient.refused(options(viewer)).status()).isEqualTo(404);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "oea.collaboration.v2", "other" })
	void withoutTheSubprotocolTheAnswerIs400(String subprotocol) {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		Refused refused = CollaborationClient.refused(options(viewer).subprotocol(subprotocol));
		assertThat(refused.status()).isEqualTo(400);
		assertThat(problem(refused).path("type").asString()).isEqualTo("urn:oea:problem:validation-failed");
	}

	@Test
	void aPlainGetWithoutUpgradeHeadersGets400() throws Exception {
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		HttpResponse<String> response = HttpClient.newHttpClient()
			.send(HttpRequest
				.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1/diagrams/" + this.diagram
						+ "/collaboration"))
				.header("Cookie", SessionCookie.NAME + "=" + viewer.token())
				.header("Origin", "http://localhost:" + this.port)
				.header("Sec-WebSocket-Protocol", "oea.collaboration.v1")
				.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(JsonMapper.shared().readTree(response.body()).path("type").asString())
			.isEqualTo("urn:oea:problem:validation-failed");
	}

}
