package io.oea.api.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Spec diagram/collaboration-session, "Join": the handshake counts for the request limit of the principal (REQ-186); with a limit of 3 per minute the third handshake upgrades and the fourth is refused with 429. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = { "oea.web.rate-limit.requests-per-minute=3" })
class CollaborationRateLimitTests {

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

	@Test
	void theLastAllowedHandshakeUpgradesAndTheNextIsRefused() {
		TestSession viewer = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("viewer");
		UUID diagram = CollaborationFixtures.diagram(this.jdbc);
		Options options = Options.of(this.port, diagram, viewer.token());
		for (int i = 0; i < 3; i++) {
			try (CollaborationClient client = CollaborationClient.connect(options)) {
				assertThat(client.next().path("type").asString()).isEqualTo("welcome");
			}
		}
		CollaborationClient.Refused refused = CollaborationClient.refused(options);
		assertThat(refused.status()).isEqualTo(429);
		assertThat(refused.body()).contains("urn:oea:problem:too-many-requests");
	}

}
