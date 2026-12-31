package io.oea.app.audit;

import static io.oea.app.audit.AuditLogSupport.EVENTS;
import static io.oea.app.audit.AuditLogSupport.anotherSession;
import static io.oea.app.audit.AuditLogSupport.bearer;
import static io.oea.app.audit.AuditLogSupport.call;
import static io.oea.app.audit.AuditLogSupport.get;
import static io.oea.app.audit.AuditLogSupport.json;
import static io.oea.app.audit.AuditLogSupport.ok;
import static io.oea.app.audit.AuditLogSupport.person;
import static io.oea.app.audit.AuditLogSupport.personOf;
import static io.oea.app.audit.AuditLogSupport.suffix;
import static io.oea.testsupport.audit.AuditEvents.event;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * Specs audit/audit-log-view "Reading the audit log is recorded" and "Access to the audit log" of
 * us-182-read-audit-log, on an own database with a time limit of one second for the 503.
 */
@SpringBootTest(properties = "oea.catalog.query-timeout=1s")
@AutoConfigureMockMvc
class AuditLogReadRecordTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CHANGES = EVENTS + "/%d/changes";

	private static final String ACTORS = "/api/v1/audit/actors?q=ab";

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

	private TestPrincipals principals;

	private TestSession max;

	private long maxId;

	private long anEvent;

	@BeforeEach
	void auditor() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.max = this.principals.personWithIdpRole("auditor");
		this.maxId = personOf(this.jdbc, this.max);
		this.anEvent = event(this.jdbc, "entity.updated").person(person(this.jdbc, "Anna " + suffix())).insert();
	}

	// Scenario: Once per session

	@Test
	void oneEventForTheListTheDetailsAndTheSecondPageOfOneSession() {
		long anna = person(this.jdbc, "Anna " + suffix());
		event(this.jdbc, "entity.updated").person(anna).insert();
		event(this.jdbc, "entity.updated").person(anna).insert();
		String filter = "actorType=person&actorRef=" + anna + "&pageSize=1";
		JsonNode first = ok(get(this.mvc, this.max, EVENTS + "?" + filter));
		assertThat(reads(this.maxId)).isOne();
		ok(get(this.mvc, this.max, EVENTS + "?" + filter + "&cursor=" + first.path("nextCursor").asString()));
		ok(get(this.mvc, this.max, EVENTS + "?eventType=audit.read"));
		ok(get(this.mvc, this.max, CHANGES.formatted(this.anEvent)));
		ok(get(this.mvc, this.max, CHANGES.formatted(this.anEvent)));
		assertThat(reads(this.maxId)).isOne();
		// the event: the reader, the access category, no target ID, no details
		var row = this.jdbc.queryForMap("""
				SELECT event_category, severity, outcome, source, actor_type, target_type, target_id, details
				FROM audit.events WHERE event_type = 'audit.read' AND actor_person_id = ?""", this.maxId);
		assertThat(row).containsEntry("event_category", "access")
			.containsEntry("severity", "info")
			.containsEntry("outcome", "success")
			.containsEntry("source", "API")
			.containsEntry("actor_type", "person")
			.containsEntry("target_type", "audit-log")
			.containsEntry("target_id", null)
			.containsEntry("details", null);
		assertThat(this.jdbc.queryForObject("SELECT audit_read_recorded_at IS NOT NULL FROM sessions WHERE id = ?",
				Boolean.class, this.max.sessionId())).isTrue();
	}

	@Test
	void aSecondSessionWritesASecondEvent() {
		ok(get(this.mvc, this.max, EVENTS));
		TestSession second = anotherSession(this.jdbc, this.max);
		ok(get(this.mvc, second, EVENTS));
		ok(get(this.mvc, second, EVENTS));
		ok(get(this.mvc, this.max, EVENTS));
		assertThat(reads(this.maxId)).isEqualTo(2);
	}

	@Test
	void theFirstPageContainsTheNewEvent() {
		JsonNode page = ok(get(this.mvc, this.max, EVENTS + "?actorType=person&actorRef=" + this.maxId));
		assertThat(page.path("items")).hasSize(1);
		JsonNode item = page.path("items").get(0);
		assertThat(item.path("eventType").asString()).isEqualTo("audit.read");
		assertThat(item.path("targetType").asString()).isEqualTo("audit-log");
		assertThat(item.path("category").asString()).isEqualTo("access");
	}

	@Test
	void twoConcurrentRequestsOfOneSessionWriteOneEvent() throws Exception {
		CyclicBarrier together = new CyclicBarrier(2);
		ExecutorService threads = Executors.newFixedThreadPool(2);
		try {
			List<Future<Integer>> results = new ArrayList<>();
			for (int i = 0; i < 2; i++) {
				results.add(threads.submit(() -> {
					together.await(30, TimeUnit.SECONDS);
					return get(this.mvc, this.max, EVENTS).getResponse().getStatus();
				}));
			}
			for (Future<Integer> result : results) {
				assertThat(result.get(60, TimeUnit.SECONDS)).isEqualTo(200);
			}
		}
		finally {
			threads.shutdownNow();
		}
		assertThat(reads(this.maxId)).isOne();
	}

	// Scenario: Service account

	@Test
	void aServiceAccountWritesOneEventPerAccessToken() {
		AuditLogSupport.ServiceAccount account = AuditLogSupport.serviceAccount(this.jdbc, "Robot " + suffix(),
				"auditor");
		String first = account.newToken(this.jdbc);
		String second = account.newToken(this.jdbc);
		assertThat(bearer(this.mvc, first, EVENTS)).hasStatus(HttpStatus.OK);
		assertThat(bearer(this.mvc, first, CHANGES.formatted(this.anEvent))).hasStatus(HttpStatus.OK);
		assertThat(bearer(this.mvc, first, EVENTS)).hasStatus(HttpStatus.OK);
		assertThat(reads(account.personId())).isOne();
		assertThat(bearer(this.mvc, second, EVENTS)).hasStatus(HttpStatus.OK);
		assertThat(reads(account.personId())).isEqualTo(2);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'audit.read' AND actor_type = 'service-account'
				AND actor_person_id = ? AND agent_id = ?""", Integer.class, account.personId(),
				account.clientId().toString())).isEqualTo(2);
	}

	// Scenario: Rejected request

	@Test
	void nothingIsRecordedForAnUnauthenticatedAForbiddenOrAnInvalidRequest() {
		int before = allReads();
		assertThat(this.mvc.get().uri(EVENTS).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
		TestSession anna = this.principals.personWithIdpRole("viewer");
		assertThat(get(this.mvc, anna, EVENTS)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(this.mvc, anna, CHANGES.formatted(this.anEvent))).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(denied(personOf(this.jdbc, anna))).isEqualTo(2);
		assertThat(get(this.mvc, this.max, EVENTS + "?from=2026-03-02T00:00:00Z&to=2026-03-01T00:00:00Z"))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(get(this.mvc, this.max, EVENTS + "?pageSize=0")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(get(this.mvc, this.max, EVENTS + "?cursor=garbage")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(get(this.mvc, this.max, EVENTS + "/0/changes")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(allReads()).isEqualTo(before);
		assertThat(reads(personOf(this.jdbc, anna))).isZero();
		assertThat(this.jdbc.queryForObject("SELECT audit_read_recorded_at IS NULL FROM sessions WHERE id = ?",
				Boolean.class, this.max.sessionId())).isTrue();
	}

	@Test
	void anUnknownEventStillRecordsTheRead() {
		assertThat(get(this.mvc, this.max, CHANGES.formatted(999_999_999L))).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(reads(this.maxId)).isOne();
		ok(get(this.mvc, this.max, EVENTS));
		assertThat(reads(this.maxId)).isOne();
	}

	@Test
	void searchingActorsRecordsNothing() {
		ok(get(this.mvc, this.max, ACTORS));
		assertThat(reads(this.maxId)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT audit_read_recorded_at IS NULL FROM sessions WHERE id = ?",
				Boolean.class, this.max.sessionId())).isTrue();
	}

	@Test
	void aReadAboveTheTimeLimitAnswers503AndKeepsTheRecord() throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			su.setAutoCommit(false);
			// a lock on the changes holds the count of every listed event: the read waits for it until the limit
			statement.execute("LOCK TABLE audit.event_changes IN ACCESS EXCLUSIVE MODE");
			long started = System.nanoTime();
			MvcTestResult result = get(this.mvc, this.max, EVENTS);
			long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
			su.rollback();
			assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
			assertThat(json(result).path("type").asString()).isEqualTo("urn:oea:problem:query-timeout");
			assertThat(elapsedMillis).isBetween(900L, 20_000L);
		}
		assertThat(reads(this.maxId)).isOne();
		ok(get(this.mvc, this.max, EVENTS));
		assertThat(reads(this.maxId)).isOne();
	}

	// Scenario: Event cannot be written

	@Test
	void whenTheEventCannotBeWrittenTheAnswerIs500AndNothingIsMarked() throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			statement.execute("REVOKE INSERT ON audit.events FROM oea_app");
			try {
				MvcTestResult failed = tryGet(this.max, EVENTS);
				assertThat(failed.getUnresolvedException() != null || failed.getResponse().getStatus() == 500)
					.as("no events are returned").isTrue();
				if (failed.getUnresolvedException() == null) {
					assertThat(json(failed).has("items")).isFalse();
				}
			}
			finally {
				statement.execute("GRANT INSERT ON audit.events TO oea_app");
			}
		}
		assertThat(reads(this.maxId)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT audit_read_recorded_at IS NULL FROM sessions WHERE id = ?",
				Boolean.class, this.max.sessionId())).isTrue();
		ok(get(this.mvc, this.max, EVENTS));
		assertThat(reads(this.maxId)).isOne();
	}

	// Requirement: Access to the audit log

	@ParameterizedTest
	@ValueSource(strings = { "portal-reader", "viewer", "analyst", "solution-architect", "enterprise-architect",
			"integration-writer", "metamodel-admin", "security-admin", "system-admin" })
	void everyOtherBuiltInRoleGets403AndAnAuthzDeniedEventOnAllThreeOperations(String role) {
		TestSession session = this.principals.personWithIdpRole(role);
		long person = personOf(this.jdbc, session);
		assertThat(get(this.mvc, session, EVENTS)).as(role).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(this.mvc, session, CHANGES.formatted(this.anEvent))).as(role).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(this.mvc, session, ACTORS)).as(role).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(denied(person)).isEqualTo(3);
		assertThat(reads(person)).isZero();
	}

	@Test
	void theListOfRolesCoversEveryBuiltInRoleWithoutAuditRead() {
		List<String> builtIn = this.jdbc.queryForList("""
				SELECT id FROM authorization_roles WHERE is_builtin AND id NOT IN
				    (SELECT role_id FROM role_permissions WHERE permission_id = 'audit:read') ORDER BY id""",
				String.class);
		assertThat(builtIn).containsExactlyInAnyOrder("portal-reader", "viewer", "analyst", "solution-architect",
				"enterprise-architect", "integration-writer", "metamodel-admin", "security-admin", "system-admin");
	}

	@Test
	void theLocalAdministratorAccountHasNoAuditRead() {
		TestSession admin = this.principals.systemAdmin();
		assertThat(get(this.mvc, admin, EVENTS)).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void theAuditorReadsAllThreeOperations() {
		assertThat(get(this.mvc, this.max, EVENTS)).hasStatus(HttpStatus.OK);
		assertThat(get(this.mvc, this.max, CHANGES.formatted(this.anEvent))).hasStatus(HttpStatus.OK);
		assertThat(get(this.mvc, this.max, ACTORS)).hasStatus(HttpStatus.OK);
		assertThat(denied(this.maxId)).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "POST", "PUT", "PATCH", "DELETE" })
	void everyMethodThatChangesAnEventAnswers405AndChangesNothing(String method) {
		int events = this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Integer.class);
		for (String path : List.of(EVENTS, CHANGES.formatted(this.anEvent), "/api/v1/audit/actors")) {
			MvcTestResult result = call(this.mvc, HttpMethod.valueOf(method), this.max, path);
			assertThat(result.getResponse().getStatus()).as(method + " " + path).isEqualTo(405);
		}
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Integer.class)).isEqualTo(events);
	}

	// helpers

	private MvcTestResult tryGet(TestSession session, String path) {
		return get(this.mvc, session, path);
	}

	private int reads(long personId) {
		return this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'audit.read' AND actor_person_id = ?",
				Integer.class, personId);
	}

	private int allReads() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'audit.read'",
				Integer.class);
	}

	private int denied(long personId) {
		return this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'authz.denied' AND actor_person_id = ?""",
				Integer.class, personId);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-audit-log-reads").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
