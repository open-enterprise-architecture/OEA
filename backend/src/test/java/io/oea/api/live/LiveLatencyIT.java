package io.oea.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.live.SseClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Spec platform/live-views (US-167, REQ-202 AC3; design D2, D3, D4 of us-167-live-views): 200 open streams (20
 * sessions with 10 streams each), 10 committed changes per second for 10 s through the audit writer. The latency of
 * a change is the time from before its commit to its hint at each stream (one JVM clock, loopback), including the
 * 500 ms window of the hub. p95 at most 1 s, and no hint is lost. The percentiles are printed and recorded in
 * ADR-047 "Validation Result".
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "oea.web.rate-limit.requests-per-minute=100000" })
class LiveLatencyIT {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final int SESSIONS = 20;

	private static final int STREAMS_PER_SESSION = 10;

	private static final int CHANGES_PER_SECOND = 10;

	private static final int SECONDS = 10;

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

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private AuditWriter audit;

	@Test
	void twoHundredStreamsGetEveryHintWithinOneSecondAtP95() throws Exception {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		List<SseClient> clients = new ArrayList<>();
		try {
			for (int i = 0; i < SESSIONS; i++) {
				String token = principals.personWithIdpRole("viewer").token();
				for (int j = 0; j < STREAMS_PER_SESSION; j++) {
					SseClient client = SseClient.open(this.port, token, Map.of());
					assertThat(client.status()).isEqualTo(200);
					clients.add(client);
				}
			}
			int total = CHANGES_PER_SECOND * SECONDS;
			Long person = this.jdbc.queryForObject(
					"INSERT INTO persons (name, email, status) VALUES ('P', ?, 'active') RETURNING id", Long.class,
					"p-" + UUID.randomUUID() + "@example.org");
			UUID type = this.jdbc.queryForObject("""
					INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
					UUID.class, "Latency " + UUID.randomUUID());
			List<Integer> ids = new ArrayList<>();
			for (int i = 0; i < total; i++) {
				ids.add(this.jdbc.queryForObject("""
						INSERT INTO entities (metatype_id, name, description, is_logical, version, created_by)
						VALUES (?, 'E', '', false, 1, ?) RETURNING id""", Integer.class, type, person));
			}
			Thread.sleep(500);
			Map<Integer, Instant> committed = new HashMap<>();
			ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
			java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(total);
			for (int i = 0; i < total; i++) {
				int id = ids.get(i);
				scheduler.schedule(() -> {
					Instant before = Instant.now();
					synchronized (committed) {
						committed.put(id, before);
					}
					this.transactions.executeWithoutResult((status) -> this.audit.append(
							new AuditEvent("entity.updated", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
									AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, AuditEvent.Actor.system(),
									"entity", String.valueOf(id), Map.of()),
							new AuditEvent.EntityTarget(id, "E"), AuditEvent.Agent.NONE, List.of()));
					done.countDown();
				}, i * 1000L / CHANGES_PER_SECOND, TimeUnit.MILLISECONDS);
			}
			assertThat(done.await(SECONDS + 10, TimeUnit.SECONDS)).isTrue();
			scheduler.shutdown();
			// every hint is in within the window and the limit of the test
			Thread.sleep(3000);
			List<Long> latencies = new ArrayList<>();
			int lost = 0;
			for (SseClient client : clients) {
				Map<Integer, Instant> seen = new HashMap<>();
				for (SseClient.Received received : client.received()) {
					JsonNode event = received.event();
					if ("changes".equals(event.path("type").asString())) {
						event.path("entities").forEach((item) -> seen.putIfAbsent(item.path("id").asInt(), received.at()));
					}
				}
				for (int id : ids) {
					Instant at = seen.get(id);
					if (at == null) {
						lost++;
					}
					else {
						latencies.add(Duration.between(committed.get(id), at).toMillis());
					}
				}
			}
			long[] sorted = latencies.stream().mapToLong(Long::longValue).sorted().toArray();
			long p50 = sorted[sorted.length / 2];
			long p95 = sorted[(int) Math.ceil(sorted.length * 0.95) - 1];
			long max = sorted[sorted.length - 1];
			System.out.println("LIVE-LATENCY streams=" + clients.size() + " changes=" + total + " hints=" + sorted.length
					+ " lost=" + lost + " p50=" + p50 + "ms p95=" + p95 + "ms max=" + max + "ms");
			assertThat(lost).as("hints lost").isZero();
			assertThat(p95).as("p95 in ms: " + Arrays.toString(Arrays.copyOfRange(sorted, sorted.length - 5, sorted.length)))
				.isLessThanOrEqualTo(1000);
		}
		finally {
			clients.forEach(SseClient::close);
		}
	}

}
