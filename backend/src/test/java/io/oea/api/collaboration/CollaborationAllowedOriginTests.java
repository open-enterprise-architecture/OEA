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

/** Spec diagram/collaboration-session, "Join": a handshake with an origin of {@code oea.security.cors.allowed-origins} is upgraded (design D1 of us-161-collaboration-presence), another foreign origin is refused. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = { "oea.security.cors.allowed-origins=https://portal.example.org" })
class CollaborationAllowedOriginTests {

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
	void anAllowedOriginIsUpgradedAndAnotherForeignOriginIsRefused() {
		TestSession viewer = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("viewer");
		UUID diagram = CollaborationFixtures.diagram(this.jdbc);
		Options options = Options.of(this.port, diagram, viewer.token());
		try (CollaborationClient client = CollaborationClient.connect(options.origin("https://portal.example.org"))) {
			assertThat(client.next().path("type").asString()).isEqualTo("welcome");
		}
		assertThat(CollaborationClient.refused(options.origin("https://other.example.org")).status()).isEqualTo(403);
	}

}
