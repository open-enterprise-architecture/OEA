package io.oea.performance;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import io.oea.testsupport.live.SseClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * REQ-226 and the requirement "Latency of the log" (design D3 of us-172-message-log, as {@code LiveLatencyIT}): 200
 * open streams (20 sessions with 10 streams each) with 10,000 entities and 1,000 problems; Michael solves 20 problems,
 * one per second. At each hint a stream reads the first page 0 to 300 ms later, as the live views do. The latency of
 * a solved problem is the time from before the commit to the answer of the read that no longer holds the row, at
 * each stream. p95 at most 2 s.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "oea.web.rate-limit.requests-per-minute=1000000" })
class DataProblemLiveLatencyIT {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final int SESSIONS = 20;

	private static final int STREAMS_PER_SESSION = 10;

	private static final int SOLVES = 20;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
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
	void aSolvedProblemDisappearsFromTwoHundredLogsWithinTwoSecondsAtP95() throws Exception {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		long person = this.jdbc.queryForObject("INSERT INTO persons (name, email) VALUES ('P', ?) RETURNING id", Long.class,
				"p-" + UUID.randomUUID() + "@example.org");
		UUID type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, "Application " + UUID.randomUUID().toString().substring(0, 8));
		UUID owner = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Owner', ?, 'string') RETURNING id""",
				UUID.class, "owner_" + UUID.randomUUID().toString().substring(0, 8));
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, sort_order, scope)
				VALUES (?, ?, 'mandatory', DATE '2026-01-01', 0, 'organization')""", type, owner);
		// 10,000 entities; the 1,000 problems are those with the names "A 0001" to "A 1000", which lead the first page
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?, CASE WHEN g <= 1000 THEN 'A ' || lpad(g::text, 4, '0') ELSE 'System ' || g END, ?
				FROM generate_series(1, 10000) g""", type, person);
		this.jdbc.update("""
				INSERT INTO entity_property_values (entity_id, property_def_id, value_text)
				SELECT id, ?, 'Kurt' FROM entities WHERE metatype_id = ? AND name NOT LIKE 'A %'""", owner, type);
		List<Integer> problems = this.jdbc.queryForList(
				"SELECT id FROM entities WHERE metatype_id = ? AND name LIKE 'A %' ORDER BY name", Integer.class, type);
		assertThat(problems).hasSize(1000);

		HttpClient http = HttpClient.newBuilder().executor(Executors.newVirtualThreadPerTaskExecutor()).build();
		List<SseClient> clients = new ArrayList<>();
		List<String> tokenOf = new ArrayList<>();
		Map<Integer, Instant> committed = new ConcurrentHashMap<>();
		List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
		AtomicInteger stale = new AtomicInteger();
		AtomicBoolean running = new AtomicBoolean(true);
		CountDownLatch ready = new CountDownLatch(SESSIONS * STREAMS_PER_SESSION);
		List<Thread> readers = new ArrayList<>();
		try {
			for (int i = 0; i < SESSIONS; i++) {
				String token = principals.personWithIdpRole("viewer").token();
				for (int j = 0; j < STREAMS_PER_SESSION; j++) {
					SseClient client = SseClient.open(this.port, token, Map.of());
					assertThat(client.status()).isEqualTo(200);
					clients.add(client);
					tokenOf.add(token);
				}
			}
			for (int i = 0; i < clients.size(); i++) {
				SseClient client = clients.get(i);
				String token = tokenOf.get(i);
				readers.add(Thread.ofVirtual().start(() -> {
					ready.countDown();
					try {
						while (running.get()) {
							SseClient.Received hint = client.next("changes", Duration.ofMillis(500));
							if (hint == null) {
								continue;
							}
							List<Integer> solved = new ArrayList<>();
							hint.event().path("entities").forEach((item) -> solved.add(item.path("id").asInt()));
							// the live views read 0 to 300 ms after a hint
							Thread.sleep(ThreadLocalRandom.current().nextInt(0, 301));
							JsonNode page = firstPage(http, token);
							for (int id : solved) {
								Instant at = committed.get(id);
								if (at == null) {
									continue;
								}
								boolean still = false;
								for (JsonNode item : page.path("items")) {
									still |= item.path("entityId").asInt() == id;
								}
								if (still) {
									stale.incrementAndGet();
								}
								else {
									latencies.add(Duration.between(at, Instant.now()).toMillis());
								}
							}
						}
					}
					catch (InterruptedException ex) {
						Thread.currentThread().interrupt();
					}
					catch (Exception ex) {
						System.out.println("reader failed: " + ex);
					}
				}));
			}
			ready.await();
			// warm up the list and the JVM with one read per session
			firstPage(http, tokenOf.get(0));
			Thread.sleep(500);
			ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
			CountDownLatch done = new CountDownLatch(SOLVES);
			for (int i = 0; i < SOLVES; i++) {
				int id = problems.get(i);
				scheduler.schedule(() -> {
					committed.put(id, Instant.now());
					this.transactions.executeWithoutResult((status) -> {
						this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, 'Kurt')",
								id, owner);
						this.audit.append(new AuditEvent("entity.updated", AuditEvent.Category.CHANGE,
								AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API,
								AuditEvent.Actor.system(), "entity", String.valueOf(id), Map.of()),
								new AuditEvent.EntityTarget(id, "A"), AuditEvent.Agent.NONE, List.of());
					});
					done.countDown();
				}, i * 1000L, TimeUnit.MILLISECONDS);
			}
			assertThat(done.await(SOLVES + 20, TimeUnit.SECONDS)).isTrue();
			scheduler.shutdown();
			Thread.sleep(3000);
		}
		finally {
			running.set(false);
			clients.forEach(SseClient::close);
			readers.forEach(Thread::interrupt);
		}
		long[] sorted = latencies.stream().mapToLong(Long::longValue).sorted().toArray();
		int expected = SOLVES * clients.size();
		long p50 = sorted[sorted.length / 2];
		long p95 = sorted[(int) Math.ceil(sorted.length * 0.95) - 1];
		long max = sorted[sorted.length - 1];
		System.out.println("DATA-PROBLEM-LIVE-LATENCY streams=" + clients.size() + " solved=" + SOLVES + " answers="
				+ sorted.length + "/" + expected + " stale=" + stale.get() + " p50=" + p50 + "ms p95=" + p95 + "ms max="
				+ max + "ms");
		assertThat(sorted.length).as("streams that saw every solved problem gone").isEqualTo(expected);
		assertThat(stale.get()).as("reads after a hint that still held the row").isZero();
		assertThat(p95).as("p95 in ms, largest " + Arrays.toString(Arrays.copyOfRange(sorted, sorted.length - 5, sorted.length)))
			.isLessThanOrEqualTo(2000);
	}

	private JsonNode firstPage(HttpClient http, String token) throws Exception {
		HttpRequest request = HttpRequest
			.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1/data-problems?pageSize=50"))
			.header("Cookie", "__Host-OEA_SESSION=" + token)
			.build();
		HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(response.body());
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-data-problem-live-latency").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
