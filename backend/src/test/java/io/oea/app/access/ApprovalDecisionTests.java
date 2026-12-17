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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * Spec identity/four-eyes-approval, requirements "Approval", "Rejection and withdrawal" and "Listing" (US-150 AC3 to AC5;
 * design D4 and D5 of us-150-four-eyes-approval).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApprovalDecisionTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String MAPPINGS = "/api/v1/admin/idp-group-mappings";

	private static final String ROLES = "/api/v1/admin/roles";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) throws Exception {
		Path tokenFile = Files.createTempDirectory("oea-approval-decisions").resolve("setup-token");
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

	// Requirement: Approval

	@Test
	void approvalOfAnAssignmentAppliesTheEffect() {
		TestSession holder = this.fixture.person();
		long holderId = this.fixture.personId(holder);
		String request = this.fixture.request(this.max, holderId, "system-admin");
		MvcTestResult approved = this.fixture.approve(this.paul, request, "{\"reason\":\"Checked\"}");
		assertThat(approved).hasStatus(HttpStatus.OK);
		JsonNode body = ApprovalFixture.body(approved);
		assertThat(body.path("status").asString()).isEqualTo("approved");
		assertThat(body.path("decidedBy").path("id").asInt()).isEqualTo((int) this.fixture.personId(this.paul));
		String assignmentId = body.path("assignmentId").asString();
		assertThat(this.fixture.audit("approval.approved", request)).isOne();
		assertThat(this.fixture.audit("role.assigned", assignmentId)).isOne();
		String effect = this.jdbc.queryForObject("SELECT details::text FROM audit.events WHERE event_type = 'role.assigned' "
				+ "AND target_id = ?", String.class, assignmentId);
		assertThat(effect).contains(request);
		// effective at the next request, granted by the requester, approved by the approver
		assertThat(this.fixture.get("/api/v1/admin/settings/privileged-change-approval", holder).getResponse().getStatus())
			.isNotEqualTo(401);
		assertThat(this.jdbc.queryForObject("SELECT status || ',' || granted_by_person_id FROM role_assignments WHERE id = ?::uuid",
				String.class, assignmentId)).isEqualTo("granted," + this.fixture.personId(this.max));
		assertThat(this.jdbc.queryForObject("SELECT (granted_at = (SELECT decided_at FROM approval_requests WHERE id = ?::uuid))"
				+ " FROM role_assignments WHERE id = ?::uuid", Boolean.class, request, assignmentId)).isTrue();
		assertThat(this.fixture.notifications(this.fixture.personId(this.max), "approval-approved")).isOne();
	}

	@Test
	void futureValidFromIsKept() {
		MvcTestResult requested = this.fixture.assign(this.max, this.erika,
				"{\"roleId\":\"security-admin\",\"validFrom\":\"2099-01-01T00:00:00Z\"}");
		assertThat(requested).hasStatus(HttpStatus.ACCEPTED);
		String request = ApprovalFixture.body(requested).path("id").asString();
		assertThat(this.fixture.approve(this.paul, request, null)).hasStatus(HttpStatus.OK);
		assertThat(this.jdbc.queryForObject("SELECT valid_from FROM role_assignments WHERE person_id = ? "
				+ "AND role_id = 'security-admin'", java.time.OffsetDateTime.class, this.erika).getYear()).isEqualTo(2099);
	}

	@Test
	void approvalOfAMappingAppliesTheProposedValues() {
		UUID provider = provider();
		UUID mapping = storedMapping(provider, g("g-old"), "viewer", true);
		String request = ApprovalFixture.body(this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
				mappingBody(provider, g("g-new"), "security-admin", true), null)).path("id").asString();
		assertThat(this.fixture.approve(this.paul, request, null)).hasStatus(HttpStatus.OK);
		assertThat(this.jdbc.queryForObject("SELECT group_identifier || ',' || role_id || ',' || approval_status "
				+ "FROM idp_group_mappings WHERE id = ?", String.class, mapping)).isEqualTo(g("g-new") + ",security-admin,approved");
		assertThat(this.fixture.audit("idp-mapping.changed", mapping.toString())).isOne();
		assertThat(this.fixture.audit("approval.approved", request)).isOne();
	}

	@Test
	void approvalOfANewMappingAndOfPermissions() {
		UUID provider = provider();
		JsonNode created = ApprovalFixture.body(this.fixture.post(MAPPINGS, this.max,
				mappingBody(provider, g("g-fresh"), "security-admin", true)));
		assertThat(this.fixture.approve(this.paul, created.path("id").asString(), null)).hasStatus(HttpStatus.OK);
		String mappingId = created.path("idpGroupMappingId").asString();
		assertThat(this.fixture.audit("idp-mapping.created", mappingId)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT approval_status FROM idp_group_mappings WHERE id = ?::uuid", String.class,
				mappingId)).isEqualTo("approved");

		String roleId = "steward-" + UUID.randomUUID().toString().substring(0, 8);
		JsonNode role = ApprovalFixture.body(this.fixture.post(ROLES, this.max,
				"{\"id\":\"" + roleId + "\",\"name\":\"S\",\"permissions\":[\"entity:read\",\"visibility:configure\"]}"));
		assertThat(this.fixture.approve(this.paul, role.path("id").asString(), null)).hasStatus(HttpStatus.OK);
		assertThat(this.fixture.audit("role.permissions-approved", roleId)).isOne();
		JsonNode view = ApprovalFixture.body(this.fixture.get(ROLES + "/" + roleId, this.max));
		assertThat(view.path("permissions").toString()).contains("visibility:configure");
		assertThat(view.path("pendingPermissions")).isEmpty();
	}

	// eligibility

	@ParameterizedTest
	@ValueSource(strings = { "requester", "assignee", "mapped-group", "proposed-group", "role-holder-local",
			"role-holder-idp" })
	void selfApprovalIsForbidden(String who) {
		String request;
		TestSession approver;
		switch (who) {
			case "requester" -> {
				request = this.fixture.request(this.max, this.erika, "system-admin");
				approver = this.max;
			}
			case "assignee" -> {
				// the assignee holds an administrator role (role:assign), is assigned another role by Max
				approver = this.fixture.administrator();
				request = this.fixture.request(this.max, this.fixture.personId(approver), "system-admin");
			}
			case "mapped-group", "proposed-group" -> {
				UUID provider = provider();
				String group = UUID.randomUUID().toString();
				approver = this.fixture.administrator();
				String issuer = this.jdbc.queryForObject("SELECT issuer FROM auth_providers WHERE id = ?", String.class, provider);
				// the approver's session comes from the provider of the mapping and carries the group
				this.jdbc.update("UPDATE sessions SET auth_provider_id = ?, idp_group_identifiers = ARRAY[?]::text[] WHERE id = ?",
						provider, group, approver.sessionId());
				assertThat(issuer).isNotBlank();
				if ("mapped-group".equals(who)) {
					UUID mapping = storedMapping(provider, group, "viewer", true);
					request = ApprovalFixture.body(this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
							mappingBody(provider, UUID.randomUUID().toString(), "security-admin", true), null)).path("id").asString();
				}
				else {
					UUID mapping = storedMapping(provider, UUID.randomUUID().toString(), "viewer", true);
					MvcTestResult update = this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
							mappingBody(provider, group, "security-admin", true), null);
					assertThat(update).hasStatus(HttpStatus.ACCEPTED);
					request = ApprovalFixture.body(update).path("id").asString();
				}
			}
			default -> {
				String roleId = "held-" + UUID.randomUUID().toString().substring(0, 8);
				request = ApprovalFixture.body(this.fixture.post(ROLES, this.max,
						"{\"id\":\"" + roleId + "\",\"name\":\"H\",\"permissions\":[\"entity:read\",\"visibility:configure\"]}"))
					.path("id").asString();
				if ("role-holder-local".equals(who)) {
					approver = this.fixture.administrator();
					this.jdbc.update("INSERT INTO role_assignments (person_id, role_id, granted_by_person_id) VALUES (?, ?, ?)",
							this.fixture.personId(approver), roleId, this.fixture.personId(this.max));
				}
				else {
					approver = this.fixture.principals.personWithIdpRoles("security-admin", roleId);
				}
			}
		}
		MvcTestResult result = this.fixture.approve(approver, request, null);
		assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(ApprovalFixture.body(result).path("reason").asString()).isEqualTo("self-approval");
		assertThat(this.fixture.status(request)).isEqualTo("pending");
		assertThat(this.fixture.count("SELECT count(*) FROM audit.events WHERE event_type = 'authz.denied' AND target_id = '"
				+ request + "' AND details ->> 'reason' = 'self-approval'")).isPositive();
		assertThat(this.fixture.audit("approval.approved", request)).isZero();
	}

	@Test
	void systemAdminAccountCannotDecideButCanWithdraw() {
		TestSession account = this.fixture.principals.systemAdmin();
		String foreign = this.fixture.request(this.max, this.erika, "security-admin");
		for (MvcTestResult result : List.of(this.fixture.approve(account, foreign, null),
				this.fixture.reject(account, foreign, "No"))) {
			assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(ApprovalFixture.body(result).path("reason").asString()).isEqualTo("approver-not-person");
		}
		assertThat(this.fixture.status(foreign)).isEqualTo("pending");
		assertThat(this.fixture.count("SELECT count(*) FROM audit.events WHERE event_type = 'authz.denied' AND target_id = '"
				+ foreign + "' AND details ->> 'reason' = 'approver-not-person'")).isEqualTo(2);
		// own request: the account asks and withdraws
		long other = this.fixture.personId(this.fixture.person());
		MvcTestResult own = this.fixture.assign(account, other, "{\"roleId\":\"security-admin\"}");
		assertThat(own).hasStatus(HttpStatus.ACCEPTED);
		String ownId = ApprovalFixture.body(own).path("id").asString();
		MvcTestResult withdrawn = this.fixture.reject(account, ownId, "Mistake");
		assertThat(withdrawn).hasStatus(HttpStatus.OK);
		assertThat(ApprovalFixture.body(withdrawn).path("withdrawn").asBoolean()).isTrue();
		assertThat(this.fixture.approve(account, ownId, null)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void withoutRoleAssignPermissionIsForbiddenAndUnknownIs404() {
		String request = this.fixture.request(this.max, this.erika, "system-admin");
		TestSession nobody = this.fixture.person();
		assertThat(this.fixture.approve(nobody, request, null)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.fixture.reject(nobody, request, "No")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.fixture.status(request)).isEqualTo("pending");
		assertThat(this.fixture.approve(this.paul, UUID.randomUUID().toString(), null)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(this.fixture.reject(this.paul, UUID.randomUUID().toString(), "No")).hasStatus(HttpStatus.NOT_FOUND);
	}

	@ParameterizedTest
	@ValueSource(strings = { "approved", "rejected", "expired", "cancelled" })
	void decidedRequestCannotBeDecidedAgain(String status) {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		this.jdbc.update("UPDATE approval_requests SET status = ?, decided_at = now() WHERE id = ?::uuid", status, request);
		assertThat(this.fixture.approve(this.paul, request, null)).hasStatus(HttpStatus.CONFLICT);
		assertThat(this.fixture.reject(this.paul, request, "No")).hasStatus(HttpStatus.CONFLICT);
		assertThat(this.fixture.status(request)).isEqualTo(status);
	}

	@Test
	void requestPastItsExpiryBecomesExpiredAndIsRefused() {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		this.jdbc.update("UPDATE approval_requests SET requested_at = requested_at - interval '8 days', "
				+ "expires_at = expires_at - interval '8 days' WHERE id = ?::uuid", request);
		assertThat(this.fixture.approve(this.paul, request, null)).hasStatus(HttpStatus.CONFLICT);
		assertThat(this.fixture.status(request)).isEqualTo("expired");
		assertThat(this.fixture.audit("approval.expired", request)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT status FROM role_assignments WHERE person_id = ? AND role_id = 'security-admin'",
				String.class, this.erika)).isEqualTo("rejected");
	}

	// rules checked again

	@ParameterizedTest
	@CsvSource({ "offboarded", "role-deleted", "not-privileged", "assigned-meanwhile", "valid-to-passed" })
	void assignmentThatIsNoLongerValidStaysPending(String change) {
		String roleId = "custom-" + UUID.randomUUID().toString().substring(0, 8);
		if (!"offboarded".equals(change) && !"assigned-meanwhile".equals(change) && !"valid-to-passed".equals(change)) {
			this.fixture.instance(false);
			this.fixture.post(ROLES, this.max, "{\"id\":\"" + roleId + "\",\"name\":\"C\",\"permissions\":[\"entity:read\",\"visibility:configure\"]}");
			this.fixture.instance(true);
		}
		String role = "offboarded".equals(change) || "assigned-meanwhile".equals(change) || "valid-to-passed".equals(change)
				? "security-admin" : roleId;
		String request;
		if ("valid-to-passed".equals(change)) {
			request = ApprovalFixture.body(this.fixture.assign(this.max, this.erika,
					"{\"roleId\":\"security-admin\",\"validTo\":\"" + java.time.Instant.now().plusSeconds(3600) + "\"}"))
				.path("id").asString();
		}
		else {
			request = this.fixture.request(this.max, this.erika, role);
		}
		switch (change) {
			case "offboarded" -> this.jdbc.update("UPDATE persons SET status = 'offboarded' WHERE id = ?", this.erika);
			case "role-deleted" -> this.jdbc.update("UPDATE authorization_roles SET deleted_at = now() WHERE id = ?", roleId);
			case "not-privileged" -> this.jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_id = 'visibility:configure'",
					roleId);
			case "assigned-meanwhile" -> this.jdbc.update("INSERT INTO role_assignments (person_id, role_id, granted_by_person_id) "
					+ "VALUES (?, 'security-admin', ?)", this.erika, this.fixture.personId(this.max));
			default -> this.jdbc.update("UPDATE approval_requests SET valid_to = now() - interval '1 second' WHERE id = ?::uuid", request);
		}
		MvcTestResult result = this.fixture.approve(this.paul, request, null);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(ApprovalFixture.body(result).path("type").asString()).isEqualTo("urn:oea:problem:approval-no-longer-valid");
		assertThat(this.fixture.status(request)).isEqualTo("pending");
		assertThat(this.fixture.audit("approval.approved", request)).isZero();
	}

	@Test
	void approvalThatWouldRemoveTheLastAdministrationPathIsRefused() {
		this.fixture.principals.systemAdmin();
		UUID provider = provider();
		UUID mapping = storedMapping(provider, g("admins"), "system-admin", true);
		this.jdbc.update("UPDATE idp_group_mappings SET last_matched_at = now() WHERE id = ?", mapping);
		MvcTestResult update = this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
				mappingBody(provider, g("other-admins"), "system-admin", true), null);
		assertThat(update).hasStatus(HttpStatus.ACCEPTED);
		String request = ApprovalFixture.body(update).path("id").asString();
		// the mapping is the only path left
		this.jdbc.update("UPDATE system_admin_accounts SET status = 'deactivated', deactivated_at = now()");
		this.jdbc.update("UPDATE role_assignments SET valid_to = valid_from + interval '1 second' WHERE role_id = 'system-admin' "
				+ "AND valid_to IS NULL");
		MvcTestResult result = this.fixture.approve(this.paul, request, null);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(ApprovalFixture.body(result).path("type").asString()).isEqualTo("urn:oea:problem:last-admin-path");
		assertThat(this.fixture.status(request)).isEqualTo("pending");
		assertThat(this.jdbc.queryForObject("SELECT group_identifier FROM idp_group_mappings WHERE id = ?", String.class, mapping))
			.isEqualTo(g("admins"));
	}

	@Test
	void sodConflictThatAroseMeanwhileIsRecordedAndDoesNotBlock() {
		long anna = this.fixture.personId(this.fixture.person());
		String request = this.fixture.request(this.max, anna, "security-admin");
		this.jdbc.update("INSERT INTO role_assignments (person_id, role_id, granted_by_person_id) VALUES (?, 'metamodel-admin', ?)",
				anna, this.fixture.personId(this.max));
		MvcTestResult result = this.fixture.approve(this.paul, request, null);
		assertThat(result).hasStatus(HttpStatus.OK);
		String assignment = ApprovalFixture.body(result).path("assignmentId").asString();
		assertThat(this.jdbc.queryForObject("SELECT details ->> 'sodConflict' FROM audit.events WHERE event_type = 'approval.approved' "
				+ "AND target_id = ?", String.class, request)).isEqualTo("true");
		assertThat(this.jdbc.queryForObject("SELECT details ->> 'sodConflict' FROM audit.events WHERE event_type = 'role.assigned' "
				+ "AND target_id = ?", String.class, assignment)).isEqualTo("true");
	}

	// concurrency

	@Test
	void twoConcurrentApprovalsGiveOneAssignment() throws Exception {
		TestSession third = this.fixture.administrator();
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		CompletableFuture<MvcTestResult> a = CompletableFuture.supplyAsync(() -> this.fixture.approve(this.paul, request, null));
		CompletableFuture<MvcTestResult> b = CompletableFuture.supplyAsync(() -> this.fixture.approve(third, request, null));
		assertThat(List.of(a.get(60, TimeUnit.SECONDS).getResponse().getStatus(), b.get(60, TimeUnit.SECONDS).getResponse().getStatus()))
			.containsExactlyInAnyOrder(200, 409);
		assertThat(this.fixture.count("SELECT count(*) FROM role_assignments WHERE person_id = " + this.erika
				+ " AND status = 'granted'")).isOne();
		assertThat(this.fixture.audit("approval.approved", request)).isOne();
	}

	@Test
	void approvalAndRejectionAtTheSameTimeGiveOneOutcome() throws Exception {
		TestSession third = this.fixture.administrator();
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		CompletableFuture<MvcTestResult> a = CompletableFuture.supplyAsync(() -> this.fixture.approve(this.paul, request, null));
		CompletableFuture<MvcTestResult> b = CompletableFuture.supplyAsync(() -> this.fixture.reject(third, request, "No"));
		assertThat(List.of(a.get(60, TimeUnit.SECONDS).getResponse().getStatus(), b.get(60, TimeUnit.SECONDS).getResponse().getStatus()))
			.containsExactlyInAnyOrder(200, 409);
		assertThat(this.fixture.audit("approval.approved", request) + this.fixture.audit("approval.rejected", request)).isOne();
	}

	// reasons

	/** the approval comment: 500 characters accepted, 501 rejected */
	@ParameterizedTest
	@CsvSource({ "500, 200", "501, 400" })
	void approvalReasonBoundary(int length, int status) {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		MvcTestResult result = this.fixture.approve(this.paul, request, "{\"reason\":\"" + "a".repeat(length) + "\"}");
		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		assertThat(this.fixture.status(request)).isEqualTo(status == 200 ? "approved" : "pending");
	}

	/** the rejection reason: 1 and 500 accepted; empty, blank and 501 rejected and nothing changes */
	@ParameterizedTest
	@CsvSource({ "1, 200", "500, 200", "0, 400", "-3, 400", "501, 400" })
	void rejectionReasonBoundary(int length, int status) {
		String request = this.fixture.request(this.max, this.erika, "security-admin");
		String reason = length >= 0 ? "a".repeat(length) : " ".repeat(-length);
		MvcTestResult result = this.fixture.reject(this.paul, request, reason);
		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		assertThat(this.fixture.status(request)).isEqualTo(status == 200 ? "rejected" : "pending");
		if (status == 400) {
			assertThat(this.fixture.audit("approval.rejected", request)).isZero();
		}
	}

	// rejection and withdrawal

	@Test
	void rejectionRemovesTheEffectOfEachKind() {
		JsonNode assignment = ApprovalFixture.body(this.fixture.assign(this.max, this.erika, "{\"roleId\":\"security-admin\"}"));
		MvcTestResult rejected = this.fixture.reject(this.paul, assignment.path("id").asString(), "No need");
		assertThat(rejected).hasStatus(HttpStatus.OK);
		assertThat(ApprovalFixture.body(rejected).path("withdrawn").asBoolean()).isFalse();
		assertThat(this.jdbc.queryForObject("SELECT status FROM role_assignments WHERE id = ?::uuid", String.class,
				assignment.path("assignmentId").asString())).isEqualTo("rejected");
		assertThat(this.fixture.audit("role.assigned", assignment.path("assignmentId").asString())).isZero();
		assertThat(this.fixture.notifications(this.fixture.personId(this.max), "approval-rejected")).isOne();

		String roleId = "rej-" + UUID.randomUUID().toString().substring(0, 8);
		JsonNode role = ApprovalFixture.body(this.fixture.post(ROLES, this.max,
				"{\"id\":\"" + roleId + "\",\"name\":\"R\",\"permissions\":[\"entity:read\",\"visibility:configure\"]}"));
		assertThat(this.fixture.reject(this.paul, role.path("id").asString(), "No")).hasStatus(HttpStatus.OK);
		JsonNode view = ApprovalFixture.body(this.fixture.get(ROLES + "/" + roleId, this.max));
		assertThat(view.path("permissions").toString()).isEqualTo("[\"entity:read\"]");
		assertThat(view.path("pendingPermissions")).isEmpty();

		UUID provider = provider();
		JsonNode created = ApprovalFixture.body(this.fixture.post(MAPPINGS, this.max,
				mappingBody(provider, g("g-rej"), "security-admin", true)));
		assertThat(this.fixture.reject(this.paul, created.path("id").asString(), "No")).hasStatus(HttpStatus.OK);
		assertThat(this.jdbc.queryForObject("SELECT approval_status || ',' || (deleted_at IS NOT NULL) FROM idp_group_mappings "
				+ "WHERE id = ?::uuid", String.class, created.path("idpGroupMappingId").asString())).isEqualTo("rejected,true");
		// the same mapping can be requested again
		assertThat(this.fixture.post(MAPPINGS, this.max, mappingBody(provider, g("g-rej"), "security-admin", true)))
			.hasStatus(HttpStatus.ACCEPTED);

		UUID mapping = storedMapping(provider, g("g-keep"), "viewer", true);
		String update = ApprovalFixture.body(this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
				mappingBody(provider, g("g-keep"), "security-admin", true), null)).path("id").asString();
		assertThat(this.fixture.reject(this.paul, update, "No")).hasStatus(HttpStatus.OK);
		assertThat(this.jdbc.queryForObject("SELECT role_id || ',' || approval_status FROM idp_group_mappings WHERE id = ?",
				String.class, mapping)).isEqualTo("viewer,approved");
	}

	@Test
	void requesterWithdrawsAndAssigneeCannotDecide() {
		TestSession assignee = this.fixture.administrator();
		String request = this.fixture.request(this.max, this.fixture.personId(assignee), "system-admin");
		MvcTestResult denied = this.fixture.reject(assignee, request, "I do not want it");
		assertThat(denied).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(ApprovalFixture.body(denied).path("reason").asString()).isEqualTo("self-approval");
		MvcTestResult withdrawn = this.fixture.reject(this.max, request, "Wrong person");
		assertThat(withdrawn).hasStatus(HttpStatus.OK);
		assertThat(ApprovalFixture.body(withdrawn).path("withdrawn").asBoolean()).isTrue();
		assertThat(this.fixture.status(request)).isEqualTo("rejected");
		// nobody is notified of a withdrawal
		assertThat(this.fixture.notifications(this.fixture.personId(this.max), "approval-rejected")).isZero();
	}

	// Requirement: Listing

	@Test
	void listingFiltersOrdersAndPages() {
		this.jdbc.update("UPDATE approval_requests SET status = 'cancelled', decided_at = now() WHERE status = 'pending'");
		long second = this.fixture.personId(this.fixture.person());
		String first = this.fixture.request(this.max, this.erika, "security-admin");
		String newest = this.fixture.request(this.max, second, "security-admin");
		this.fixture.reject(this.paul, first, "No");
		JsonNode pending = ApprovalFixture.body(this.fixture.get(ApprovalFixture.APPROVALS, this.max));
		assertThat(pending.path("items")).hasSize(1);
		assertThat(pending.path("items").get(0).path("id").asString()).isEqualTo(newest);
		this.fixture.request(this.max, this.fixture.personId(this.fixture.person()), "security-admin");
		JsonNode pageOne = ApprovalFixture.body(this.fixture.get(ApprovalFixture.APPROVALS + "?pageSize=1", this.max));
		assertThat(pageOne.path("items")).hasSize(1);
		assertThat(pageOne.path("page").path("totalElements").asInt()).isEqualTo(2);
		assertThat(pageOne.path("items").get(0).path("id").asString()).isNotEqualTo(newest);
		JsonNode rejected = ApprovalFixture.body(this.fixture.get(ApprovalFixture.APPROVALS + "?status=rejected", this.max));
		assertThat(rejected.path("items").get(0).path("id").asString()).isEqualTo(first);
		assertThat(ApprovalFixture.body(this.fixture.get(ApprovalFixture.APPROVALS + "?kind=idp-group-mapping", this.max))
			.path("items")).isEmpty();
		assertThat(ApprovalFixture.body(this.fixture.get(ApprovalFixture.APPROVALS + "?kind=role-assignment", this.max))
			.path("items")).hasSize(2);
	}

	@ParameterizedTest
	@CsvSource({ "pageSize=1, 200", "pageSize=200, 200", "pageSize=0, 400", "pageSize=201, 400", "page=0, 200", "page=-1, 400",
			"status=unknown, 400", "kind=unknown, 400" })
	void listingBoundaries(String query, int status) {
		assertThat(this.fixture.get(ApprovalFixture.APPROVALS + "?" + query, this.max).getResponse().getStatus())
			.isEqualTo(status);
	}

	@Test
	void listingNeedsRoleAssignPermission() {
		assertThat(this.fixture.get(ApprovalFixture.APPROVALS, this.fixture.person())).hasStatus(HttpStatus.FORBIDDEN);
	}

	// helpers

	private UUID provider() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		return this.jdbc.queryForObject("""
				INSERT INTO auth_providers (name, issuer, client_id) VALUES (?, ?, 'oea') RETURNING id""", UUID.class,
				"Provider " + suffix, "https://idp-" + suffix + ".example.org/realms/test");
	}

	private UUID storedMapping(UUID provider, String group, String roleId, boolean active) {
		return this.jdbc.queryForObject("""
				INSERT INTO idp_group_mappings (auth_provider_id, issuer, group_identifier, role_id, active,
				                                created_by_person_id)
				SELECT id, issuer, ?, ?, ?, ? FROM auth_providers WHERE id = ? RETURNING id""", UUID.class, group,
				roleId, active, this.fixture.personId(this.max), provider);
	}

	/** A stable group identifier per label, in the UUID form the IdPs use. */
	private static String g(String label) {
		return UUID.nameUUIDFromBytes(label.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
	}

	private static String mappingBody(UUID provider, String group, String roleId, boolean active) {
		return "{\"authProviderId\":\"" + provider + "\",\"groupIdentifier\":\"" + group + "\",\"roleId\":\"" + roleId
				+ "\",\"active\":" + active + "}";
	}

}
