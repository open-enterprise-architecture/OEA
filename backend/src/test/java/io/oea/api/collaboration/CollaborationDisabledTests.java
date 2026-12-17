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

/** Spec diagram/collaboration-session, "Join": with {@code oea.collaboration.enabled=false} an authorized handshake answers 404 (design D6 of us-161-collaboration-presence). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = { "oea.collaboration.enabled=false" })
class CollaborationDisabledTests {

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
	void anAuthorizedHandshakeAnswers404() {
		TestSession viewer = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("viewer");
		UUID diagram = CollaborationFixtures.diagram(this.jdbc);
		CollaborationClient.Refused refused = CollaborationClient
			.refused(Options.of(this.port, diagram, viewer.token()));
		assertThat(refused.status()).isEqualTo(404);
		assertThat(refused.body()).contains("urn:oea:problem:not-found");
	}

}
