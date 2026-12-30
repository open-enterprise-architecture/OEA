package io.oea.app.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import io.oea.app.metamodel.MetamodelLabels;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditWriter;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.catalog.CatalogQueryStore;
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
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec catalog/catalog-export, requirement "Time limit of the export" (change us-181-catalog-csv-export, task 2.4),
 * with a statement limit of 1 second: a statement above its limit, the total of 50 seconds with an injected clock, and
 * the limit of four exports at the same time.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CatalogExportTimeoutTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CATALOGS = "/api/v1/catalogs";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
		registry.add("oea.catalog.query-timeout", () -> "1s");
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
	private DataSource dataSource;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@Autowired
	private CatalogQueries queries;

	@MockitoSpyBean
	private CatalogQueryStore store;

	@Autowired
	private MetamodelLabels labels;

	@Autowired
	private AuditWriter audit;

	@Autowired
	private PlatformTransactionManager transactions;

	@Autowired
	private CatalogQueryProperties properties;

	private TestPrincipals principals;

	private TestSession architect;

	private long architectId;

	private String catalog;

	private UUID type;

	@BeforeEach
	void instance() {
		reset(this.store);
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.architect = this.principals.personWithIdpRole("enterprise-architect");
		this.architectId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.architect.sessionId());
		this.type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, "Timeout Type " + UUID.randomUUID().toString().substring(0, 8));
		this.jdbc.update("INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'CRM System', ?)", this.type,
				this.architectId);
		this.catalog = createCatalog(this.architect);
	}

	@AfterEach
	void release() {
		reset(this.store);
	}

	// Scenario: Export takes too long

	@Test
	void aStatementAboveTheLimitIsAnsweredWith503WithoutAFileAndAudited() throws SQLException {
		int exported = events("catalog.exported");
		int timeouts = events("catalog.query-timeout");
		long started = System.nanoTime();
		MvcTestResult result;
		try (Connection lock = this.dataSource.getConnection()) {
			lock.setAutoCommit(false);
			try (Statement statement = lock.createStatement()) {
				statement.execute("LOCK TABLE entities IN ACCESS EXCLUSIVE MODE");
			}
			result = export(this.catalog, this.architect);
			lock.rollback();
		}
		long millis = (System.nanoTime() - started) / 1_000_000;

		assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
		JsonNode problem = JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:query-timeout");
		assertThat(result.getResponse().getHeader("Content-Disposition")).isNull();
		assertThat(millis).isBetween(1000L, 9000L);
		assertThat(events("catalog.exported")).isEqualTo(exported);
		assertThat(events("catalog.query-timeout")).isEqualTo(timeouts + 1);
		JsonNode details = JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'catalog.query-timeout' AND target_id = ?
				ORDER BY chain_seq DESC LIMIT 1""", String.class, this.catalog));
		assertThat(details.path("export").asBoolean()).isTrue();
		assertThat(details.path("limitMillis").asInt()).isEqualTo(1000);
		assertThat(details.path("channel").asString()).isEqualTo("catalog");
		assertThat(export(this.catalog, this.architect)).as("the slot is free again").hasStatus(HttpStatus.OK);
	}

	// total of 50 seconds

	@ParameterizedTest
	@ValueSource(longs = { 50_000, 50_001, 120_000 })
	void anExportAtOrAboveTheTotalLimitIsAnsweredWith503(long elapsed) {
		doNothing().when(this.store).limitStatements(anyLong());
		int timeouts = events("catalog.query-timeout");
		int exported = events("catalog.exported");
		CatalogExports exports = exports(elapsing(0, elapsed));

		assertThatThrownBy(() -> exports.export(principal(), UUID.fromString(this.catalog), request(),
				CatalogQueries.Channel.CATALOG, "en"))
			.isInstanceOf(CatalogQueryTimeoutException.class);

		assertThat(events("catalog.query-timeout")).isEqualTo(timeouts + 1);
		assertThat(events("catalog.exported")).isEqualTo(exported);
		JsonNode details = JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'catalog.query-timeout' AND target_id = ?
				ORDER BY chain_seq DESC LIMIT 1""", String.class, this.catalog));
		assertThat(details.path("limitMillis").asInt()).isEqualTo(50_000);
		assertThat(details.path("export").asBoolean()).isTrue();
	}

	/** 49,999 ms leave 1 ms; the statement limit of the block is cut to the rest, below the 1 s of the query. */
	@ParameterizedTest
	@ValueSource(longs = { 0, 48_999, 49_000, 49_500, 49_999 })
	void theStatementLimitIsTheQueryLimitButNotBeyondTheRestOfTheTotal(long elapsed) {
		doNothing().when(this.store).limitStatements(anyLong());
		CatalogExports exports = exports(elapsing(0, elapsed));

		CatalogExports.Export export = exports.export(principal(), UUID.fromString(this.catalog), request(),
				CatalogQueries.Channel.CATALOG, "en");

		assertThat(export.rows()).isEqualTo(1);
		ArgumentCaptor<Long> limits = ArgumentCaptor.forClass(Long.class);
		verify(this.store, atLeastOnce()).limitStatements(limits.capture());
		assertThat(limits.getAllValues()).allMatch((limit) -> limit == Math.min(1000, 50_000 - elapsed));
	}

	// Scenario: Fifth export at the same time

	@Test
	void theFifthExportAtTheSameTimeIsAnsweredWith429AndAFreeSlotIsUsedAgain() throws Exception {
		List<TestSession> readers = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			readers.add(this.principals.personWithIdpRole("viewer"));
		}
		String shared = this.catalog;
		CountDownLatch entered = new CountDownLatch(CatalogExports.MAX_CONCURRENT);
		CountDownLatch gate = new CountDownLatch(1);
		doAnswer((invocation) -> {
			entered.countDown();
			if (!gate.await(30, TimeUnit.SECONDS)) {
				throw new IllegalStateException("not released");
			}
			return invocation.callRealMethod();
		}).when(this.store).page(any(), any(), any(), any(), any(), anyLong(), anyInt(), any());
		int exported = events("catalog.exported");
		int throttled = events("auth.throttled");

		List<CompletableFuture<MvcTestResult>> running = new ArrayList<>();
		for (int i = 0; i < CatalogExports.MAX_CONCURRENT; i++) {
			TestSession reader = readers.get(i);
			// a thread per export: the common pool has fewer than four threads on a machine with four cores
			running.add(CompletableFuture.supplyAsync(() -> export(shared, reader),
					(task) -> Thread.ofPlatform().daemon().start(task)));
		}
		assertThat(entered.await(30, TimeUnit.SECONDS)).as("four exports are being built").isTrue();
		MvcTestResult fifth = export(shared, readers.get(4));

		assertThat(fifth).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(fifth.getResponse().getHeader("Retry-After")).isEqualTo("5");
		assertThat(fifth.getResponse().getContentType()).startsWith("application/problem+json");
		JsonNode problem = JsonMapper.shared().readTree(fifth.getResponse().getContentAsByteArray());
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:too-many-requests");
		assertThat(fifth.getResponse().getHeader("Content-Disposition")).isNull();
		assertThat(events("catalog.exported")).isEqualTo(exported);
		gate.countDown();
		for (CompletableFuture<MvcTestResult> done : running) {
			assertThat(done.get(30, TimeUnit.SECONDS)).hasStatus(HttpStatus.OK);
		}
		assertThat(events("catalog.exported")).isEqualTo(exported + CatalogExports.MAX_CONCURRENT);
		assertThat(events("auth.throttled")).as("no principal exceeded a limit").isEqualTo(throttled);
		assertThat(export(shared, readers.get(4))).as("a slot is free after the exports ended").hasStatus(HttpStatus.OK);
		assertThat(export(shared, readers.get(5))).hasStatus(HttpStatus.OK);
	}

	// helpers

	private MvcTestResult export(String id, TestSession session) {
		return this.mvc.get()
			.uri("/api/v1/catalogs/" + id + "/export")
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	private OeaPrincipal principal() {
		return this.sessions.authenticate(this.architect.token()).orElseThrow();
	}

	private static CatalogQueries.Request request() {
		return new CatalogQueries.Request(0, 1, null, java.util.Map.of(), List.of(), null, null, null, false);
	}

	private CatalogExports exports(Clock clock) {
		return new CatalogExports(this.queries, this.store, this.labels, this.audit, this.transactions, this.properties,
				clock);
	}

	/**
	 * A clock that tells {@code first} milliseconds after its start the first time and {@code later} milliseconds
	 * after it every time after: the start of the export, then the checks before the blocks.
	 */
	private static Clock elapsing(long first, long later) {
		Instant start = Instant.parse("2026-12-30T10:00:00Z");
		AtomicInteger calls = new AtomicInteger();
		return new Clock() {

			@Override
			public ZoneOffset getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(java.time.ZoneId zone) {
				return this;
			}

			@Override
			public Instant instant() {
				return start.plus(Duration.ofMillis((calls.getAndIncrement() == 0) ? first : later));
			}

		};
	}

	private int events(String type) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ?", Integer.class, type);
	}

	private String createCatalog(TestSession session) {
		MvcTestResult created = this.mvc.method(HttpMethod.POST)
			.uri(CATALOGS)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json")
			.content(JsonMapper.shared()
				.createObjectNode()
				.put("name", "Catalog " + UUID.randomUUID())
				.put("primaryMetatypeId", this.type.toString())
				.put("scope", "instance")
				.toString())
			.exchange();
		assertThat(created).hasStatus(HttpStatus.CREATED);
		return JsonMapper.shared().readTree(created.getResponse().getContentAsByteArray()).path("id").asString();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-catalog-export-timeout").toString();
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

}
