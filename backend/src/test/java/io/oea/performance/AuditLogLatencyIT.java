package io.oea.performance;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
 * Spec audit/audit-log-view, design D2 of us-182-read-audit-log: the 95th percentile of reading the audit log of
 * 1,000,000 events over seven years stays below 1 s for the first page and the page after a cursor, for every filter
 * alone, a person with one month, 20 event types, and all filters together. The events are written directly with
 * the triggers of the chain switched off (the chain is not under test); the plans of the filters are checked with
 * {@code EXPLAIN}.
 */
@SpringBootTest(properties = { "oea.web.rate-limit.requests-per-minute=1000000" })
@AutoConfigureMockMvc
class AuditLogLatencyIT {

	private static final Logger LOG = LoggerFactory.getLogger(AuditLogLatencyIT.class);

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final int EVENTS = 1_000_000;

	private static final int PERSONS = 200;

	private static final int SERVICE_ACCOUNTS = 5;

	private static final int WARM_UP = 3;

	private static final int MEASURED = 30;

	private static final double TARGET_MILLIS = 1000;

	private static Seed seed;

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

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private TestSession auditor;

	/** The first and the last person, the middle of the seven years and the IDs the scenarios filter by. */
	private record Seed(long person, long serviceAccount, UUID admin, String month, String monthEnd) {
	}

	@BeforeEach
	void instance() throws SQLException {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.auditor = principals.personWithIdpRole("auditor");
		if (seed == null) {
			TestSession admin = principals.systemAdmin();
			UUID adminId = this.jdbc.queryForObject("SELECT system_admin_account_id FROM sessions WHERE id = ?",
					UUID.class, admin.sessionId());
			seed = seed(adminId);
		}
	}

	@Test
	void everyFilterAloneAndTheCombinationsStayBelowOneSecond() {
		List<String> failures = new ArrayList<>();
		for (String[] scenario : new String[][] { { "no filter", "" },
				{ "one month", "from=" + seed.month + "&to=" + seed.monthEnd },
				{ "person", "actorType=person&actorRef=" + seed.person },
				{ "service account", "actorType=service-account&actorRef=" + seed.serviceAccount },
				{ "local administrator", "actorType=system-admin-account&actorRef=" + seed.admin },
				{ "kind person", "actorType=person" }, { "kind service account", "actorType=service-account" },
				{ "kind system", "actorType=system" }, { "kind unauthenticated", "actorType=unauthenticated" },
				{ "event type", "eventType=type.42" }, { "20 event types", eventTypes(20) },
				{ "category", "category=security" }, { "severity high", "severity=high" },
				{ "severity critical", "severity=critical" }, { "severity two", "severity=high&severity=critical" },
				{ "outcome denied", "outcome=denied" }, { "outcome failure", "outcome=failure" },
				{ "person and one month", "actorType=person&actorRef=" + seed.person + "&from=" + seed.month + "&to="
						+ seed.monthEnd },
				{ "all filters", "actorType=person&actorRef=" + seed.person + "&eventType=type.2&eventType=type.6"
						+ "&category=access&severity=info&outcome=success&from=2019-01-01T00:00:00Z" } }) {
			Measure first = measure(scenario[1], false);
			Measure next = measure(scenario[1], true);
			LOG.info("Audit log latency {}: first page median {} ms, p95 {} ms, max {} ms; page after the cursor "
					+ "median {} ms, p95 {} ms, max {} ms ({} events)", scenario[0], first.median(), first.p95(),
					first.max(), next.median(), next.p95(), next.max(), EVENTS);
			if (first.p95() >= TARGET_MILLIS) {
				failures.add(scenario[0] + " first page p95 " + first.p95() + " ms");
			}
			if (next.p95() >= TARGET_MILLIS) {
				failures.add(scenario[0] + " page after the cursor p95 " + next.p95() + " ms");
			}
		}
		assertThat(failures).isEmpty();
	}

	@Test
	void theFilterAloneReadsThroughTheIndexOfItsKind() throws SQLException {
		String person = "actor_person_id = " + seed.person;
		assertThat(plan("TRUE")).as("whole log").contains("events_occurred");
		assertThat(plan(person)).as("person").contains("events_actor_person");
		assertThat(plan("event_type = 'type.42'")).as("event type").contains("events_type");
		assertThat(plan("actor_admin_id = '" + seed.admin + "'")).as("administrator").contains("events_actor_admin");
		assertThat(plan("severity = 'critical'")).as("severity").contains("events_occurred");
		assertThat(plan("occurred_at >= TIMESTAMPTZ '" + seed.month + "' AND occurred_at <= TIMESTAMPTZ '"
				+ seed.monthEnd + "'")).as("period").contains("events_occurred");
	}

	// helpers

	private record Measure(long median, long p95, long max) {
	}

	private Measure measure(String query, boolean afterCursor) {
		String path = "/api/v1/audit/events?" + (query.isEmpty() ? "" : query + "&");
		String cursor = null;
		if (afterCursor) {
			JsonNode first = ok(path + "pageSize=50");
			cursor = first.path("nextCursor").isString() ? first.path("nextCursor").asString() : null;
			assertThat(cursor).as("a second page of " + query).isNotNull();
		}
		String request = path + "pageSize=50" + (cursor != null ? "&cursor=" + cursor : "");
		for (int i = 0; i < WARM_UP; i++) {
			ok(request);
		}
		List<Long> times = new ArrayList<>();
		for (int i = 0; i < MEASURED; i++) {
			long started = System.nanoTime();
			JsonNode page = ok(request);
			times.add((System.nanoTime() - started) / 1_000_000);
			assertThat(page.path("items")).as(request).isNotEmpty();
		}
		Collections.sort(times);
		return new Measure(times.get(times.size() / 2), times.get((int) Math.ceil(0.95 * times.size()) - 1),
				times.getLast());
	}

	private JsonNode ok(String path) {
		MvcTestResult result = this.mvc.get()
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, this.auditor.token()))
			.header(CsrfOriginFilter.HEADER, this.auditor.csrfToken())
			.exchange();
		try {
			assertThat(result.getResponse().getStatus()).as(path + " " + result.getResponse().getContentAsString())
				.isEqualTo(HttpStatus.OK.value());
			return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String eventTypes(int count) {
		StringBuilder types = new StringBuilder();
		for (int i = 0; i < count; i++) {
			types.append(i == 0 ? "" : "&").append("eventType=type.").append(i * 5);
		}
		return types.toString();
	}

	/** The plan of the inner select of the page of {@code AuditLogStore}: latest first, 51 rows. */
	private String plan(String where) throws SQLException {
		StringBuilder plan = new StringBuilder();
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery("EXPLAIN SELECT e.id FROM audit.events e WHERE " + where
						+ " ORDER BY e.occurred_at DESC, e.id DESC LIMIT 51")) {
			while (rs.next()) {
				plan.append(rs.getString(1)).append('\n');
			}
		}
		LOG.info("Audit log plan for {}:\n{}", where, plan);
		return plan.toString();
	}

	/** 1,000,000 events as the design describes them; the triggers of the chain are off for the load. */
	private Seed seed(UUID admin) throws SQLException {
		long firstPerson;
		long firstService;
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			statement.execute("""
					INSERT INTO persons (name, email, status)
					SELECT 'Person ' || n, 'lat-' || n || '@example.org', 'active' FROM generate_series(1, %d) n"""
				.formatted(PERSONS));
			statement.execute("""
					INSERT INTO persons (person_type, name, status)
					SELECT 'service-account', 'Service ' || n, 'active' FROM generate_series(1, %d) n"""
				.formatted(SERVICE_ACCOUNTS));
			firstPerson = scalar(statement, "SELECT min(id) FROM persons WHERE name LIKE 'Person %'");
			firstService = scalar(statement, "SELECT min(id) FROM persons WHERE name LIKE 'Service %'");
			statement.execute("SET session_replication_role = replica");
			long started = System.nanoTime();
			statement.execute("""
					INSERT INTO audit.events (event_type, event_category, severity, outcome, source, actor_type,
					    actor_person_id, actor_admin_id, occurred_at, chain_seq, hash_version, prev_hash, record_hash)
					SELECT 'type.' || (i %% 100),
					       (ARRAY['change', 'security', 'access', 'system'])[1 + i %% 4],
					       CASE WHEN i %% 1000 < 800 THEN 'info' WHEN i %% 1000 < 950 THEN 'warning'
					            WHEN i %% 1000 < 999 THEN 'high' ELSE 'critical' END,
					       CASE WHEN i %% 20 = 0 THEN 'denied' WHEN i %% 20 = 1 THEN 'failure' ELSE 'success' END,
					       'API',
					       CASE WHEN i %% 100 < 90 THEN 'person' WHEN i %% 100 < 94 THEN 'service-account'
					            WHEN i %% 100 = 94 THEN 'system-admin-account' WHEN i %% 100 < 98 THEN 'system'
					            ELSE 'unauthenticated' END,
					       CASE WHEN i %% 100 < 90 THEN %d + (i / 7) %% %d WHEN i %% 100 < 94 THEN %d + i %% %d END,
					       CASE WHEN i %% 100 = 94 THEN '%s'::uuid END,
					       now() - interval '7 years' + i * (interval '7 years' / %d),
					       1000000000 + i, 1, decode(repeat('00', 32), 'hex'), decode(repeat('00', 32), 'hex')
					FROM generate_series(1, %d) i"""
				.formatted(firstPerson, PERSONS, firstService, SERVICE_ACCOUNTS, admin, EVENTS, EVENTS));
			statement.execute("""
					INSERT INTO audit.event_changes (event_id, property_name, system_field, old_value, new_value,
					    chain_seq, hash_version, prev_hash, record_hash)
					SELECT id, 'name', true, 'a', 'b', 2000000000 + id, 1, decode(repeat('00', 32), 'hex'), decode(repeat('00', 32), 'hex') FROM audit.events
					WHERE id % 10 = 0""");
			statement.execute("SET session_replication_role = DEFAULT");
			statement.execute("ANALYZE audit.events");
			statement.execute("ANALYZE audit.event_changes");
			LOG.info("Seeded {} audit events in {} s", EVENTS, (System.nanoTime() - started) / 1_000_000_000);
			// a month in the middle of the seven years
			String month = scalarText(statement,
					"SELECT to_char(now() - interval '3 years 6 months', 'YYYY-MM-DD\"T\"00:00:00\"Z\"')");
			String monthEnd = scalarText(statement,
					"SELECT to_char(now() - interval '3 years 5 months', 'YYYY-MM-DD\"T\"00:00:00\"Z\"')");
			return new Seed(firstPerson, firstService, admin, month, monthEnd);
		}
	}

	private static long scalar(Statement statement, String sql) throws SQLException {
		try (ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static String scalarText(Statement statement, String sql) throws SQLException {
		try (ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-audit-log-latency").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
