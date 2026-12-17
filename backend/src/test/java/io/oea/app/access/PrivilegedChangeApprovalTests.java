package io.oea.app.access;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.app.security.Sessions;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * Spec identity/four-eyes-approval, requirements "Setting Four-eyes approval", "Enabling needs two administrators" and
 * "Switching off cancels pending requests" (US-150 AC1, AC6; design D1 of us-150-four-eyes-approval).
 */
@SpringBootTest
@AutoConfigureMockMvc
class PrivilegedChangeApprovalTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String SETTING = "/api/v1/admin/settings/privileged-change-approval";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) throws Exception {
		Path tokenFile = Files.createTempDirectory("oea-approval-setting").resolve("setup-token");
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
	private DataSource dataSource;

	private ApprovalFixture fixture;

	@BeforeEach
	void instance() {
		this.fixture = new ApprovalFixture(this.mvc, this.jdbc, new TestPrincipals(this.sessions, this.accounts, this.jdbc));
		this.fixture.instance(false);
		this.jdbc.update("UPDATE system_settings SET privileged_change_approval_version = 1");
		this.jdbc.update("UPDATE approval_requests SET status = 'cancelled', decided_at = now() WHERE status = 'pending'");
		// the audit trail is append-only: the tests count the events written since this test started
		this.baseline = rawEvents();
	}

	private int baseline;

	private int rawEvents() {
		return this.fixture.count("SELECT count(*) FROM audit.events WHERE event_type = "
				+ "'settings.privileged-change-approval-changed'");
	}

	private int events() {
		return rawEvents() - this.baseline;
	}

	private String lastEvent() {
		return this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'settings.privileged-change-approval-changed'
				ORDER BY id DESC LIMIT 1""", String.class);
	}

	// Requirement: Setting "Four-eyes approval"

	@Test
	void defaultIsOffWithSevenDays() {
		TestSession admin = this.fixture.settingsAdministrator();
		MvcTestResult result = this.fixture.get(SETTING, admin);
		assertThat(result).hasStatus(HttpStatus.OK);
		JsonNode body = ApprovalFixture.body(result);
		assertThat(body.path("enabled").asBoolean()).isFalse();
		assertThat(body.path("timeoutDays").asInt()).isEqualTo(7);
		assertThat(body.path("pendingCount").asInt()).isZero();
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
	}

	/** the timeout: 1 and 30 days are saved, 0 and 31 are rejected and change nothing */
	@ParameterizedTest
	@CsvSource({ "1, 200", "30, 200", "0, 400", "31, 400", "-1, 400" })
	void timeoutBoundaries(int days, int status) {
		TestSession admin = this.fixture.settingsAdministrator();
		MvcTestResult result = this.fixture.call(HttpMethod.PUT, SETTING, admin,
				"{\"enabled\":false,\"timeoutDays\":" + days + "}", "\"1\"");
		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		if (status == 200) {
			assertThat(ApprovalFixture.body(result).path("timeoutDays").asInt()).isEqualTo(days);
			assertThat(events()).isOne();
		}
		else {
			assertThat(this.fixture.count("SELECT approval_timeout_days FROM system_settings")).isEqualTo(7);
			assertThat(this.fixture.count("SELECT privileged_change_approval_version FROM system_settings")).isOne();
		}
	}

	@Test
	void missingFieldsAreRejected() {
		TestSession admin = this.fixture.settingsAdministrator();
		assertThat(this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":false}", "\"1\""))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"timeoutDays\":7}", "\"1\""))
			.hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void changeIsAuditedWithOldAndNewValues() {
		neutralizeOtherAdministrators();
		TestSession admin = this.fixture.settingsAdministrator();
		this.fixture.administrator();
		MvcTestResult result = this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":true,\"timeoutDays\":14}",
				"\"1\"");
		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		String details = lastEvent();
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'settings.privileged-change-approval-changed'
				  AND target_type = 'settings' AND target_id = 'privileged-change-approval'""", Integer.class))
			.isPositive();
		assertThat(details).contains("\"old\"", "\"new\"", "\"timeoutDays\": 14", "\"timeoutDays\": 7")
			.contains("\"cancelledCount\": 0");
		assertThat(this.jdbc.queryForObject("""
				SELECT severity FROM audit.events WHERE event_type = 'settings.privileged-change-approval-changed'
				ORDER BY id DESC LIMIT 1""", String.class)).isEqualTo("high");
	}

	@Test
	void putWithoutChangeKeepsVersionAndWritesNoEvent() {
		TestSession admin = this.fixture.settingsAdministrator();
		MvcTestResult result = this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":false,\"timeoutDays\":7}",
				"\"1\"");
		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
		assertThat(events()).isZero();
	}

	@Test
	void ifMatchIsRequiredAndStaleVersionIsRejected() {
		TestSession admin = this.fixture.settingsAdministrator();
		assertThat(this.fixture.callWithoutVersionFilter(HttpMethod.PUT, SETTING, admin,
				"{\"enabled\":false,\"timeoutDays\":9}")).hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		MvcTestResult stale = this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":false,\"timeoutDays\":9}",
				"\"7\"");
		assertThat(stale).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(this.fixture.count("SELECT approval_timeout_days FROM system_settings")).isEqualTo(7);
	}

	@Test
	void missingPermissionIsDeniedAndAudited() {
		TestSession administrator = this.fixture.administrator();
		assertThat(this.fixture.get(SETTING, administrator)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.fixture.call(HttpMethod.PUT, SETTING, administrator, "{\"enabled\":false,\"timeoutDays\":9}",
				"\"1\"")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.fixture.count("SELECT count(*) FROM audit.events WHERE event_type = 'authz.denied' "
				+ "AND details ->> 'operation' IN ('getPrivilegedChangeApproval', 'updatePrivilegedChangeApproval')"))
			.isEqualTo(2);
		assertThat(this.fixture.count("SELECT approval_timeout_days FROM system_settings")).isEqualTo(7);
	}

	// Requirement: Enabling needs two administrators

	@Test
	void oneAdministratorIsNotEnough() {
		neutralizeOtherAdministrators();
		TestSession admin = this.fixture.settingsAdministrator();
		// the local system admin account and a service account without a privileged role do not count
		this.fixture.principals.systemAdmin();
		Long serviceAccount = this.jdbc.queryForObject(
				"INSERT INTO persons (person_type, name, status) VALUES ('service-account', 'Sync', 'active') RETURNING id",
				Long.class);
		this.jdbc.update("INSERT INTO role_assignments (person_id, role_id, granted_by_person_id) VALUES (?, 'viewer', ?)",
				serviceAccount, this.fixture.personId(admin));
		MvcTestResult result = this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":true,\"timeoutDays\":7}",
				"\"1\"");
		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(ApprovalFixture.body(result).path("type").asString())
			.isEqualTo("urn:oea:problem:approval-needs-two-administrators");
		assertThat(this.fixture.count("SELECT count(*) FROM system_settings WHERE privileged_assignment_approval"))
			.isZero();
		assertThat(this.fixture.count("SELECT privileged_change_approval_version FROM system_settings")).isOne();
		assertThat(events()).isZero();
	}

	@Test
	void twoAdministratorsAllowEnabling() {
		neutralizeOtherAdministrators();
		TestSession admin = this.fixture.settingsAdministrator();
		this.fixture.administrator();
		MvcTestResult result = this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":true,\"timeoutDays\":7}",
				"\"1\"");
		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(ApprovalFixture.body(result).path("enabled").asBoolean()).isTrue();
		assertThat(events()).isOne();
	}

	/** an administrator through a local assignment counts, one through an IdP role only in a live session */
	@ParameterizedTest
	@CsvSource({ "true, 200", "false, 422" })
	void idpDerivedAdministratorCountsOnlyInALiveSession(boolean liveSession, int status) {
		neutralizeOtherAdministrators();
		TestSession admin = this.fixture.settingsAdministrator();
		TestSession idp = this.fixture.administrator();
		if (!liveSession) {
			this.jdbc.update("UPDATE sessions SET revoked_at = now() WHERE id = ?", idp.sessionId());
		}
		assertThat(this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":true,\"timeoutDays\":7}", "\"1\"")
			.getResponse()
			.getStatus()).isEqualTo(status);
	}

	@Test
	void localAssignmentCountsAsAdministrator() {
		neutralizeOtherAdministrators();
		TestSession admin = this.fixture.settingsAdministrator();
		TestSession local = this.fixture.person();
		this.jdbc.update("INSERT INTO role_assignments (person_id, role_id, granted_by_person_id) VALUES (?, 'security-admin', ?)",
				this.fixture.personId(local), this.fixture.personId(admin));
		assertThat(this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":true,\"timeoutDays\":7}", "\"1\""))
			.hasStatus(HttpStatus.OK);
	}

	@Test
	void switchingOffIsNotRestrictedByTheNumberOfAdministrators() {
		neutralizeOtherAdministrators();
		TestSession admin = this.fixture.settingsAdministrator();
		this.jdbc.update("UPDATE system_settings SET privileged_assignment_approval = true");
		assertThat(this.fixture.call(HttpMethod.PUT, SETTING, admin, "{\"enabled\":false,\"timeoutDays\":7}", "\"1\""))
			.hasStatus(HttpStatus.OK);
	}

	// Requirement: Switching off cancels pending requests

	@Test
	void switchingOffCancelsPendingRequestsOfDifferentKinds() {
		this.fixture.instance(true);
		TestSession settingsAdmin = this.fixture.settingsAdministrator();
		TestSession max = this.fixture.administrator();
		long erika = this.fixture.personId(this.fixture.person());
		String assignment = this.fixture.request(max, erika, "system-admin");
		MvcTestResult role = this.fixture.post("/api/v1/admin/roles", max,
				"{\"id\":\"data-steward\",\"name\":\"Data steward\",\"permissions\":[\"entity:read\",\"visibility:configure\"]}");
		assertThat(role).hasStatus(HttpStatus.ACCEPTED);
		String permission = ApprovalFixture.body(role).path("id").asString();
		assertThat(ApprovalFixture.body(this.fixture.get(SETTING, settingsAdmin)).path("pendingCount").asInt()).isEqualTo(2);

		MvcTestResult off = this.fixture.call(HttpMethod.PUT, SETTING, settingsAdmin,
				"{\"enabled\":false,\"timeoutDays\":7}", "\"1\"");
		assertThat(off).hasStatus(HttpStatus.OK);
		assertThat(ApprovalFixture.body(off).path("cancelledCount").asInt()).isEqualTo(2);
		assertThat(ApprovalFixture.body(off).path("pendingCount").asInt()).isZero();
		// without effect: the pending assignment is rejected, the pending permission removed
		assertThat(this.fixture.status(assignment)).isEqualTo("cancelled");
		assertThat(this.fixture.status(permission)).isEqualTo("cancelled");
		assertThat(this.jdbc.queryForObject("SELECT status FROM role_assignments WHERE person_id = ? AND role_id = 'system-admin'",
				String.class, erika)).isEqualTo("rejected");
		assertThat(this.fixture.count("SELECT count(*) FROM role_permissions WHERE role_id = 'data-steward' "
				+ "AND permission_id = 'visibility:configure'")).isZero();
		assertThat(this.fixture.count("SELECT count(*) FROM role_permissions WHERE role_id = 'data-steward' "
				+ "AND approval_status = 'approved'")).isOne();
		assertThat(this.fixture.audit("approval.cancelled", assignment)).isOne();
		assertThat(this.fixture.audit("approval.cancelled", permission)).isOne();
		assertThat(this.fixture.count("SELECT count(*) FROM audit.events WHERE event_type = 'approval.cancelled' "
				+ "AND details ->> 'cause' = 'setting-off' AND target_id IN ('" + assignment + "', '" + permission
				+ "')")).isEqualTo(2);
		// the requester is told twice, and nothing can be approved any more
		assertThat(this.fixture.notifications(this.fixture.personId(max), "approval-cancelled")).isEqualTo(2);
		TestSession paul = this.fixture.administrator();
		assertThat(this.fixture.approve(paul, assignment, null)).hasStatus(HttpStatus.CONFLICT);
		String details = lastEvent();
		assertThat(details).contains("\"cancelledCount\": 2");
	}

	@Test
	void changeOfARequestWaitsForAConcurrentSwitchOff() throws Exception {
		this.fixture.instance(true);
		TestSession max = this.fixture.administrator();
		long erika = this.fixture.personId(this.fixture.person());
		try (java.sql.Connection holder = this.dataSource.getConnection()) {
			holder.setAutoCommit(false);
			try (java.sql.Statement lock = holder.createStatement()) {
				// the switch-off holds the row of the settings
				lock.execute("SELECT * FROM system_settings WHERE id = 1 FOR UPDATE");
				CompletableFuture<MvcTestResult> assignment = CompletableFuture.supplyAsync(
						() -> this.fixture.assign(max, erika, "{\"roleId\":\"system-admin\"}"));
				Thread.sleep(700);
				assertThat(assignment).isNotDone();
				lock.execute("UPDATE system_settings SET privileged_assignment_approval = false");
				holder.commit();
				// the setting is off when the change reads it: it takes effect at once, without a request
				assertThat(assignment.get(30, TimeUnit.SECONDS)).hasStatus(HttpStatus.CREATED);
			}
		}
		assertThat(this.fixture.count("SELECT count(*) FROM approval_requests WHERE person_id = " + erika)).isZero();
	}

	/** Sessions and persons of earlier tests do not count as administrators. */
	private void neutralizeOtherAdministrators() {
		this.jdbc.update("UPDATE persons SET status = 'inactive'");
		this.jdbc.update("UPDATE sessions SET revoked_at = now() WHERE revoked_at IS NULL");
	}

}
