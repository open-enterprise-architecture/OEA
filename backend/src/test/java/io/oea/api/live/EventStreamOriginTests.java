package io.oea.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.live.SseClient;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec platform/event-stream, requirement "Limits of the stream", scenario "Foreign origin" (design D1): without
 * allowed origins the check of the controller answers 403 {@code csrf-rejected}; a missing {@code Origin}, as a
 * same-origin GET sends it, is accepted.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "oea.web.rate-limit.requests-per-minute=100000" })
class EventStreamOriginTests {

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
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@ParameterizedTest
	@ValueSource(strings = { "https://evil.example.org", "http://localhost:1", "null", "not a url" })
	void foreignOriginGets403CsrfRejected(String origin) throws Exception {
		TestSession viewer = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("viewer");
		HttpResponse<String> refused = SseClient.refused(this.port, viewer.token(), Map.of("Origin", origin));
		assertThat(refused.statusCode()).isEqualTo(403);
		assertThat(JsonMapper.shared().readTree(refused.body()).path("type").asString())
			.isEqualTo("urn:oea:problem:csrf-rejected");
	}

	@Test
	void aMissingOriginIsAccepted() throws Exception {
		TestSession viewer = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("viewer");
		try (SseClient client = SseClient.open(this.port, viewer.token(), Map.of())) {
			assertThat(client.status()).isEqualTo(200);
		}
	}

}
