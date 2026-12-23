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
import java.util.ArrayList;
import java.util.List;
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

/** Spec platform/event-stream, requirement "Limits of the stream": the limit of an instance (design D4). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "oea.sse.max-streams=3", "oea.web.rate-limit.requests-per-minute=100000" })
class EventStreamLimitTests {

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
	void thirdStreamIsAcceptedAndTheFourthGets503WithRetryAfter() throws Exception {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		List<SseClient> clients = new ArrayList<>();
		try {
			for (int i = 1; i <= 3; i++) {
				SseClient client = SseClient.open(this.port, principals.personWithIdpRole("viewer").token(), Map.of());
				clients.add(client);
				assertThat(client.status()).as("stream " + i).isEqualTo(200);
			}
			HttpResponse<String> refused = SseClient.refused(this.port,
					principals.personWithIdpRole("viewer").token(), Map.of());
			assertThat(refused.statusCode()).isEqualTo(503);
			assertThat(refused.headers().firstValue("Retry-After")).contains("30");
			assertThat(JsonMapper.shared().readTree(refused.body()).path("type").asString())
				.isEqualTo("urn:oea:problem:limit-reached");
		}
		finally {
			clients.forEach(SseClient::close);
		}
	}

}
