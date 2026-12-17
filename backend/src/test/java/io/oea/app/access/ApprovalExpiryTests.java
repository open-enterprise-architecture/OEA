package io.oea.app.access;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import io.oea.testsupport.time.MutableClock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Spec identity/four-eyes-approval, requirement "Requests expire" (US-150 AC5; design D5 of
 * us-150-four-eyes-approval). The expiry is days away; the tests move {@code expires_at} next to the controlled clock
 * instead, so the sessions of the approvers stay valid.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(ApprovalExpiryTests.ClockConfiguration.class)
class ApprovalExpiryTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) throws Exception {
		Path tokenFile = Files.createTempDirectory("oea-approval-expiry").resolve("setup-token");
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", tokenFile::toString);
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
	private MutableClock clock;

	@Autowired
	private ApprovalRequests approvals;

	private ApprovalFixture fixture;

	private TestSession max;

	private TestSession paul;

	private long erika;

	@BeforeEach
	void instance() {
		this.fixture = new ApprovalFixture(this.mvc, this.jdbc, new TestPrincipals(this.sessions, this.accounts, this.jdbc));
		this.fixture.instance(true);
		this.jdbc.update("UPDATE approval_requests SET status = 'cancelled', decided_at = now() WHERE status = 'pending'");
		this.max = this.fixture.administrator();
		this.paul = this.fixture.administrator();
		this.erika = this.fixture.personId(this.fixture.person());
	}

	/** Puts the expiry of the request {@code offsetMillis} after the clock; negative values lie in the past. */
	private void expireAt(String request, long offsetMillis) {
		Instant expires = this.clock.instant().truncatedTo(ChronoUnit.MICROS).plusMillis(offsetMillis);
		this.jdbc.update("UPDATE approval_requests SET requested_at = ?, expires_at = ? WHERE id = ?::uuid",
				OffsetDateTime.ofInstant(expires.minus(Duration.ofDays(7)), ZoneOffset.UTC),
				OffsetDateTime.ofInstant(expires, ZoneOffset.UTC), request);
	}

	/** a request is approvable 1 ms before {@code expiresAt}; at {@code expiresAt} and after it is expired */
	@ParameterizedTest
	@CsvSource({ "1, 200, approved", "0, 409, expired", "-1, 409, expired" })
	void boundaryOfTheDecision(long offsetMillis, int status, String expected) {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		expireAt(request, offsetMillis);
		MvcTestResult result = this.fixture.approve(this.paul, request, null);
		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		assertThat(this.fixture.status(request)).isEqualTo(expected);
	}

	@Test
	void sameBoundaryHoldsForTheClockMovingOn() {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		expireAt(request, 5);
		assertThat(this.approvals.expireDue()).isZero();
		this.clock.advance(Duration.ofMillis(4));
		assertThat(this.approvals.expireDue()).isZero();
		assertThat(this.fixture.status(request)).isEqualTo("pending");
		this.clock.advance(Duration.ofMillis(1));
		assertThat(this.approvals.expireDue()).isOne();
		assertThat(this.fixture.status(request)).isEqualTo("expired");
	}

	@Test
	void jobExpiresTheRequestAndRemovesItsEffect() {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		expireAt(request, 0);
		assertThat(this.approvals.expireDue()).isOne();
		assertThat(this.fixture.status(request)).isEqualTo("expired");
		assertThat(this.fixture.audit("approval.expired", request)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT source || ',' || actor_type FROM audit.events "
				+ "WHERE event_type = 'approval.expired' AND target_id = ?", String.class, request))
			.isEqualToIgnoringCase("job,system");
		assertThat(this.jdbc.queryForObject("SELECT status FROM role_assignments WHERE person_id = ? AND role_id = 'security-admin'",
				String.class, this.erika)).isEqualTo("rejected");
		assertThat(this.fixture.notifications(this.fixture.personId(this.max), "approval-expired")).isOne();
		// the job runs again: nothing left to do
		assertThat(this.approvals.expireDue()).isZero();
		assertThat(this.fixture.audit("approval.expired", request)).isOne();
	}

	@Test
	void jobLeavesDecidedRequestsUnchanged() {
		String approved = this.fixture.request(this.max, this.erika, "security-admin");
		assertThat(this.fixture.approve(this.paul, approved, null)).hasStatus(HttpStatus.OK);
		long other = this.fixture.personId(this.fixture.person());
		String rejected = this.fixture.request(this.max, other, "security-admin");
		assertThat(this.fixture.reject(this.paul, rejected, "No")).hasStatus(HttpStatus.OK);
		expireAt(approved, -10);
		expireAt(rejected, -10);
		assertThat(this.approvals.expireDue()).isZero();
		assertThat(this.fixture.status(approved)).isEqualTo("approved");
		assertThat(this.fixture.status(rejected)).isEqualTo("rejected");
	}

	@Test
	void changedTimeoutLeavesExistingRequestsUnchanged() {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		java.sql.Timestamp before = this.jdbc.queryForObject("SELECT expires_at FROM approval_requests WHERE id = ?::uuid",
				java.sql.Timestamp.class, request);
		TestSession admin = this.fixture.settingsAdministrator();
		assertThat(this.fixture.call(HttpMethod.PUT, "/api/v1/admin/settings/privileged-change-approval", admin,
				"{\"enabled\":true,\"timeoutDays\":30}", "\"" + this.jdbc.queryForObject(
						"SELECT privileged_change_approval_version FROM system_settings", Integer.class) + "\""))
			.hasStatus(HttpStatus.OK);
		assertThat(this.jdbc.queryForObject("SELECT expires_at FROM approval_requests WHERE id = ?::uuid",
				java.sql.Timestamp.class, request)).isEqualTo(before);
		// a new request gets the new timeout
		long other = this.fixture.personId(this.fixture.person());
		String fresh = this.fixture.request(this.max, other, "security-admin");
		assertThat(this.jdbc.queryForObject("SELECT expires_at - requested_at = interval '30 days' FROM approval_requests "
				+ "WHERE id = ?::uuid", Boolean.class, fresh)).isTrue();
	}

	@Test
	void approvalAndJobAtTheSameTimeNeverBothWin() throws Exception {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		expireAt(request, 0);
		CompletableFuture<MvcTestResult> approve = CompletableFuture
			.supplyAsync(() -> this.fixture.approve(this.paul, request, null));
		CompletableFuture<Integer> job = CompletableFuture.supplyAsync(this.approvals::expireDue);
		MvcTestResult result = approve.get(60, TimeUnit.SECONDS);
		job.get(60, TimeUnit.SECONDS);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(this.fixture.status(request)).isEqualTo("expired");
		assertThat(this.fixture.audit("approval.expired", request)).isOne();
		assertThat(this.fixture.audit("approval.approved", request)).isZero();
		assertThat(List.of(this.fixture.count("SELECT count(*) FROM role_assignments WHERE person_id = " + this.erika
				+ " AND status = 'granted'"))).containsExactly(0);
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
