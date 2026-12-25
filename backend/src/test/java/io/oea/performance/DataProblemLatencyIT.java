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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * REQ-226 and the requirement "Latency of the log" (design D3 of us-172-message-log): with 10,000 entities, 1,000
 * problems and 50 concurrent sessions, the first page of 50 data problems with the number is answered within 500 ms
 * (p95). A write commits between the rounds of reads, so that the computation of the shared list is part of the
 * measured times: the first reader of a round triggers it, the other 49 wait for it. One round without measurement
 * warms up the JVM. The case of 10,000 problems is measured without a target.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "oea.web.rate-limit.requests-per-minute=1000000" })
class DataProblemLatencyIT {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final int ENTITIES = 10_000;

	private static final int SESSIONS = 50;

	private static final int ROUNDS = 20;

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
	void firstPageOfTheLogWithinHalfASecondAtP95() throws Exception {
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
		// 10,000 entities, of which 1,000 lack the mandatory owner
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?, 'System ' || g, ? FROM generate_series(1, %d) g""".formatted(ENTITIES), type, person);
		this.jdbc.update("""
				INSERT INTO entity_property_values (entity_id, property_def_id, value_text)
				SELECT id, ?, 'Kurt' FROM (SELECT id, row_number() OVER (ORDER BY id) AS n FROM entities WHERE metatype_id = ?) e
				WHERE n % 10 <> 0""", owner, type);
		List<String> tokens = new ArrayList<>();
		for (int i = 0; i < SESSIONS; i++) {
			tokens.add(principals.personWithIdpRole("viewer").token());
		}
		HttpClient client = HttpClient.newBuilder().executor(Executors.newVirtualThreadPerTaskExecutor()).build();
		List<Integer> problemEntities = this.jdbc.queryForList("""
				SELECT e.id FROM entities e WHERE e.metatype_id = ?
				AND NOT EXISTS (SELECT 1 FROM entity_property_values v WHERE v.entity_id = e.id) ORDER BY e.id""", Integer.class, type);
		assertThat(problemEntities).hasSize(1000);

		round(client, tokens, 1000);
		List<Long> millis = new ArrayList<>();
		for (int round = 0; round < ROUNDS; round++) {
			// a write between the rounds: a problem is solved or comes back, so that the list changes
			int entity = problemEntities.get(round);
			boolean solve = round % 2 == 0;
			write(entity, owner, solve);
			millis.addAll(round(client, tokens, solve ? 999 : 1000));
			if (solve) {
				write(entity, owner, false);
			}
		}
		long[] sorted = millis.stream().mapToLong(Long::longValue).sorted().toArray();
		long p50 = sorted[sorted.length / 2];
		long p95 = sorted[(int) Math.ceil(sorted.length * 0.95) - 1];
		long max = sorted[sorted.length - 1];
		System.out.println("DATA-PROBLEM-LATENCY entities=" + ENTITIES + " problems=1000 sessions=" + SESSIONS + " reads="
				+ sorted.length + " p50=" + p50 + "ms p95=" + p95 + "ms max=" + max + "ms");

		// 10,000 problems, without a target
		this.jdbc.update("DELETE FROM entity_property_values WHERE property_def_id = ?", owner);
		bump(1);
		round(client, tokens, ENTITIES);
		List<Long> many = new ArrayList<>();
		for (int round = 0; round < 5; round++) {
			bump(round + 2);
			many.addAll(round(client, tokens, ENTITIES));
		}
		long[] big = many.stream().mapToLong(Long::longValue).sorted().toArray();
		System.out.println("DATA-PROBLEM-LATENCY entities=" + ENTITIES + " problems=" + ENTITIES + " sessions=" + SESSIONS
				+ " reads=" + big.length + " p50=" + big[big.length / 2] + "ms p95="
				+ big[(int) Math.ceil(big.length * 0.95) - 1] + "ms max=" + big[big.length - 1] + "ms (no target)");

		assertThat(p95).as("p95 in ms of the first page with the number, largest values "
				+ java.util.Arrays.toString(java.util.Arrays.copyOfRange(sorted, sorted.length - 5, sorted.length)))
			.isLessThanOrEqualTo(500);
	}

	/** One round: all sessions read the first page at once; the milliseconds of each read. */
	private List<Long> round(HttpClient client, List<String> tokens, int expectedTotal) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Long> millis = Collections.synchronizedList(new ArrayList<>());
		try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
			List<Future<?>> reads = new ArrayList<>();
			for (String token : tokens) {
				reads.add(pool.submit(() -> {
					HttpRequest request = HttpRequest
						.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1/data-problems?pageSize=50"))
						.header("Cookie", "__Host-OEA_SESSION=" + token)
						.build();
					start.await();
					long started = System.nanoTime();
					HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
					millis.add((System.nanoTime() - started) / 1_000_000);
					assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
					var body = JsonMapper.shared().readTree(response.body());
					assertThat(body.path("items")).hasSize(50);
					assertThat(body.path("page").path("totalElements").asInt()).isEqualTo(expectedTotal);
					return null;
				}));
			}
			start.countDown();
			for (Future<?> read : reads) {
				read.get();
			}
		}
		return millis;
	}

	private void write(int entity, UUID owner, boolean solve) {
		this.transactions.executeWithoutResult((status) -> {
			if (solve) {
				this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, 'Kurt')",
						entity, owner);
			}
			else {
				this.jdbc.update("DELETE FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?", entity, owner);
			}
			appendEvent(entity);
		});
	}

	private void bump(int entity) {
		this.transactions.executeWithoutResult((status) -> appendEvent(entity));
	}

	private void appendEvent(int entity) {
		this.audit.append(new AuditEvent("entity.updated", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, AuditEvent.Actor.system(), "entity",
				String.valueOf(entity), Map.of()));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-data-problem-latency").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
