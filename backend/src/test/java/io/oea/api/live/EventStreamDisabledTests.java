package io.oea.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.live.SseClient;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/** Spec platform/event-stream, scenario "Turned off": {@code oea.sse.enabled=false} answers 404. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "oea.sse.enabled=false", "oea.web.rate-limit.requests-per-minute=100000" })
class EventStreamDisabledTests {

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
	void turnedOffTheStreamAnswers404() throws Exception {
		var viewer = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("viewer");
		HttpResponse<String> refused = SseClient.refused(this.port, viewer.token(), Map.of());
		assertThat(refused.statusCode()).isEqualTo(404);
		assertThat(JsonMapper.shared().readTree(refused.body()).path("type").asString())
			.isEqualTo("urn:oea:problem:not-found");
	}

}
