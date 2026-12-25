package io.oea.app.dataproblem;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.SqlRecorder;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import io.oea.testsupport.time.MutableClock;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec platform/message-log (design D3 of us-172-message-log): the list is computed once per state of the repository
 * and instance, keyed by the head of the audit chain and the date. A computation is the statement that anti-joins the
 * rules with the stored values; the tests count it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ SqlRecorder.class, DataProblemSharedListTests.ClockConfiguration.class })
class DataProblemSharedListTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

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

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private AuditWriter audit;

	@Autowired
	private MutableClock clock;

	private TestSession session;

	private UUID type;

	private UUID owner;

	private long creator;

	@BeforeEach
	void instance() {
		this.session = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("viewer");
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		this.creator = this.jdbc.queryForObject("INSERT INTO persons (name, email) VALUES ('Creator', ?) RETURNING id",
				Long.class, "p-" + UUID.randomUUID() + "@example.org");
		this.type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, "Application " + suffix);
		this.owner = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES (?, ?, 'string') RETURNING id""",
				UUID.class, "Owner " + suffix, "owner_" + suffix);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, sort_order, scope)
				VALUES (?, ?, 'mandatory', DATE '2026-01-01', 0, 'organization')""", this.type, this.owner);
		bump();
	}

	@Test
	void theListIsComputedOnceForAnUnchangedRepository() {
		entity("SAP ERP");
		bump();
		SqlRecorder.clear();
		assertThat(total(read())).isEqualTo(1);
		assertThat(total(read())).isEqualTo(1);
		assertThat(total(read())).isEqualTo(1);
		assertThat(computations()).isEqualTo(1);
	}

	@Test
	void aWriteRecomputesAndTheWriterReadsItsOwnWrite() {
		entity("SAP ERP");
		bump();
		assertThat(total(read())).isEqualTo(1);
		SqlRecorder.clear();
		// the write and its audit event commit before the client reads again
		entity("Billing");
		bump();
		assertThat(total(read())).isEqualTo(2);
		assertThat(computations()).isEqualTo(1);
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) SELECT id, ?, 'Kurt' FROM entities WHERE name = 'Billing' AND metatype_id = ?",
				this.owner, this.type);
		bump();
		assertThat(total(read())).isEqualTo(1);
		assertThat(computations()).isEqualTo(2);
	}

	@Test
	void aNewDateRecomputesWithoutAWrite() {
		entity("SAP ERP");
		bump();
		read();
		SqlRecorder.clear();
		read();
		assertThat(computations()).isZero();
		// the session must outlive the day that passes
		this.jdbc.update("""
				UPDATE sessions SET absolute_expires_at = now() + interval '5 days',
				       idp_claims_evaluated_at = now() + interval '5 days', last_activity_at = now() + interval '1 day'
				WHERE id = ?""", this.session.sessionId());
		this.clock.advance(Duration.ofDays(1));
		read();
		assertThat(computations()).isEqualTo(1);
		read();
		assertThat(computations()).isEqualTo(1);
	}

	@Test
	void aWriteOfAnotherInstanceRecomputes() {
		entity("SAP ERP");
		bump();
		assertThat(total(read())).isEqualTo(1);
		// another instance writes into the same database: its change and its audit event, without this instance's writer
		entity("Billing");
		this.jdbc.update("""
				INSERT INTO audit.events (event_type, event_category, severity, outcome, source, actor_type)
				VALUES ('entity.created', 'change', 'info', 'success', 'API', 'system')""");
		assertThat(total(read())).isEqualTo(2);
	}

	@Test
	void parallelReadsOfOneStateWaitForOneComputation() throws Exception {
		for (int i = 0; i < 30; i++) {
			entity("Entity " + i);
		}
		bump();
		SqlRecorder.clear();
		ExecutorService pool = Executors.newFixedThreadPool(16);
		try {
			List<Future<Integer>> results = new ArrayList<>();
			for (int i = 0; i < 40; i++) {
				Callable<Integer> read = () -> total(read());
				results.add(pool.submit(read));
			}
			for (Future<Integer> result : results) {
				assertThat(result.get()).isEqualTo(30);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(computations()).isEqualTo(1);
	}

	private long computations() {
		return SqlRecorder.statements()
			.stream()
			.filter((sql) -> sql.contains("unnest(") && sql.contains("entity_property_values") && sql.contains("JOIN entities e"))
			.count();
	}

	private MvcTestResult read() {
		return this.mvc.get()
			.uri("/api/v1/data-problems?metatypeId=" + this.type + "&pageSize=1")
			.cookie(new Cookie(SessionCookie.NAME, this.session.token()))
			.exchange();
	}

	private static int total(MvcTestResult result) {
		assertThat(result).hasStatus(HttpStatus.OK);
		try {
			JsonNode body = JsonMapper.shared().readTree(result.getResponse().getContentAsString());
			return body.path("page").path("totalElements").asInt();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private void entity(String name) {
		this.jdbc.update("INSERT INTO entities (metatype_id, name, version, created_by) VALUES (?, ?, 1, ?)", this.type, name,
				this.creator);
	}

	private void bump() {
		this.transactions.executeWithoutResult((status) -> this.audit.append(
				new AuditEvent("entity.updated", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
						AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, AuditEvent.Actor.system(), "entity", "1", Map.of())));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-data-problems-shared").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfiguration {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock();
		}

	}

}
