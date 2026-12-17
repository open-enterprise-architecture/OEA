package io.oea.app.access;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.access.IdpMappingStore;
import io.oea.core.access.SessionStore;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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
 * Spec identity/four-eyes-approval "Privileged changes wait for approval", identity/role-assignments "Pending
 * assignment of a privileged role", identity/authorization-roles "Pending administrative permissions of a new role"
 * and identity/access-administration "Pending IdP group mapping to a privileged role" (US-150 AC2; design D2 of
 * us-150-four-eyes-approval).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApprovalRequestTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String MAPPINGS = "/api/v1/admin/idp-group-mappings";

	private static final String ROLES = "/api/v1/admin/roles";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) throws Exception {
		Path tokenFile = Files.createTempDirectory("oea-approval-requests").resolve("setup-token");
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
	private SessionStore sessionStore;

	@Autowired
	private IdpMappingStore mappingStore;

	@Autowired
	private ApprovalRequests approvals;

	private ApprovalFixture fixture;

	private TestSession max;

	private long erika;

	@BeforeEach
	void instance() {
		this.fixture = new ApprovalFixture(this.mvc, this.jdbc, new TestPrincipals(this.sessions, this.accounts, this.jdbc));
		this.fixture.instance(true);
		this.jdbc.update("UPDATE approval_requests SET status = 'cancelled', decided_at = now() WHERE status = 'pending'");
		this.max = this.fixture.administrator();
		this.erika = this.fixture.personId(this.fixture.person());
		this.requestsBefore = this.fixture.count("SELECT count(*) FROM approval_requests");
	}

	private int requestsBefore;

	/** The requests created since the test started. */
	private int requests() {
		return this.fixture.count("SELECT count(*) FROM approval_requests") - this.requestsBefore;
	}

	/** The three kinds of request, each created by the change that needs approval. */
	enum Kind {

		ASSIGNMENT, MAPPING, PERMISSION

	}

	private JsonNode requestOf(Kind kind) {
		MvcTestResult result = switch (kind) {
			case ASSIGNMENT -> this.fixture.assign(this.max, this.erika, "{\"roleId\":\"security-admin\"}");
			case MAPPING -> this.fixture.post(MAPPINGS, this.max, mapping(provider(), group(), "security-admin", true));
			case PERMISSION -> this.fixture.post(ROLES, this.max, role(id("steward"), "entity:read", "visibility:configure"));
		};
		assertThat(result).hasStatus(HttpStatus.ACCEPTED);
		return ApprovalFixture.body(result);
	}

	// Requirement: Privileged changes wait for approval

	/** with the setting on, a privileged assignment, mapping or role permission answers 202 and has no effect */
	@ParameterizedTest
	@EnumSource(Kind.class)
	void privilegedChangeWaitsForApproval(Kind kind) {
		JsonNode request = requestOf(kind);
		assertThat(request.path("status").asString()).isEqualTo("pending");
		assertThat(request.path("kind").asString()).isEqualTo(switch (kind) {
			case ASSIGNMENT -> "role-assignment";
			case MAPPING -> "idp-group-mapping";
			case PERMISSION -> "role-permission";
		});
		Instant requestedAt = Instant.parse(request.path("requestedAt").asString());
		Instant expiresAt = Instant.parse(request.path("expiresAt").asString());
		assertThat(expiresAt).isEqualTo(requestedAt.plus(java.time.Duration.ofDays(7)));
		String id = request.path("id").asString();
		assertThat(this.fixture.audit("approval.requested", id)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT severity FROM audit.events WHERE event_type = 'approval.requested' "
				+ "AND target_id = ?", String.class, id)).isEqualTo("high");
		// the pending part writes no effect event of its own
		assertThat(this.fixture.count("SELECT count(*) FROM audit.events WHERE event_type IN ('role.assigned', "
				+ "'idp-mapping.created', 'role.permissions-approved') AND details::text LIKE '%" + id + "%'")).isZero();
		// and it is listed
		MvcTestResult listed = this.fixture.get(ApprovalFixture.APPROVALS, this.max);
		assertThat(ApprovalFixture.body(listed).path("items").toString()).contains(id);
	}

	@Test
	void pendingAssignmentGrantsNothing() {
		TestSession erikaSession = this.fixture.person();
		long id = this.fixture.personId(erikaSession);
		JsonNode request = ApprovalFixture.body(this.fixture.assign(this.max, id, "{\"roleId\":\"system-admin\"}"));
		assertThat(request.path("kind").asString()).isEqualTo("role-assignment");
		assertThat(request.path("person").path("id").asInt()).isEqualTo((int) id);
		assertThat(request.path("assignmentId").asString()).isNotBlank();
		// an operation that needs settings:manage stays forbidden, and no role.assigned is written
		assertThat(this.fixture.get("/api/v1/admin/settings/privileged-change-approval", erikaSession))
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(ApprovalFixture.text(this.fixture.me(erikaSession))).doesNotContain("system-admin");
		assertThat(this.fixture.audit("role.assigned", request.path("assignmentId").asString())).isZero();
		// listed with the status pending and its request, by default
		JsonNode listed = ApprovalFixture.body(this.fixture.get("/api/v1/admin/persons/" + id + "/role-assignments", this.max));
		assertThat(listed).hasSize(1);
		assertThat(listed.get(0).path("status").asString()).isEqualTo("pending");
		assertThat(listed.get(0).path("approvalRequestId").asString()).isEqualTo(request.path("id").asString());
	}

	@Test
	void nonPrivilegedChangesAreNotAffected() {
		assertThat(this.fixture.assign(this.max, this.erika, "{\"roleId\":\"viewer\"}")).hasStatus(HttpStatus.CREATED);
		MvcTestResult mapping = this.fixture.post(MAPPINGS, this.max, mapping(provider(), group(), "viewer", true));
		assertThat(mapping).hasStatus(HttpStatus.CREATED);
		assertThat(ApprovalFixture.body(mapping).path("approvalStatus").asString()).isEqualTo("approved");
		MvcTestResult role = this.fixture.post(ROLES, this.max, role(id("reader"), "entity:read"));
		assertThat(role).hasStatus(HttpStatus.CREATED);
		assertThat(requests()).isZero();
	}

	/** the existing checks keep their answers with the setting on, and no request is stored */
	@Test
	void existingChecksKeepTheirAnswers() {
		// SoD-1
		MvcTestResult own = this.fixture.assign(this.max, this.fixture.personId(this.max), "{\"roleId\":\"system-admin\"}");
		assertThat(own).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(ApprovalFixture.body(own).path("reason").asString()).isEqualTo("self-administration");
		// SoD-4
		Long serviceAccount = this.jdbc.queryForObject(
				"INSERT INTO persons (person_type, name, status) VALUES ('service-account', 'Sync "
						+ UUID.randomUUID() + "', 'active') RETURNING id", Long.class);
		assertThat(this.fixture.assign(this.max, serviceAccount, "{\"roleId\":\"system-admin\"}"))
			.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		// SoD-3 without acknowledgement
		long anna = this.fixture.personId(this.fixture.person());
		grant(anna, "metamodel-admin");
		MvcTestResult sod = this.fixture.assign(this.max, anna, "{\"roleId\":\"security-admin\"}");
		assertThat(sod).hasStatus(HttpStatus.CONFLICT);
		assertThat(ApprovalFixture.body(sod).path("type").asString()).isEqualTo("urn:oea:problem:sod-conflict");
		// the acknowledged combination waits for approval and carries the flag
		MvcTestResult acknowledged = this.fixture.assign(this.max, anna,
				"{\"roleId\":\"security-admin\",\"acknowledgeSodConflict\":true}");
		assertThat(acknowledged).hasStatus(HttpStatus.ACCEPTED);
		assertThat(ApprovalFixture.body(acknowledged).path("sodConflict").asBoolean()).isTrue();
		// SoD-2
		assertThat(this.fixture.post(ROLES, this.max, role(id("mixed"), "metamodel:write", "visibility:configure")))
			.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		// a duplicate
		grant(this.erika, "system-admin");
		MvcTestResult duplicate = this.fixture.assign(this.max, this.erika, "{\"roleId\":\"system-admin\"}");
		assertThat(duplicate).hasStatus(HttpStatus.CONFLICT);
		assertThat(ApprovalFixture.body(duplicate).path("type").asString()).isEqualTo("urn:oea:problem:conflict");
		assertThat(requests()).isOne();
	}

	@Test
	void secondRequestForTheSameTargetIsRefused() {
		requestOf(Kind.ASSIGNMENT);
		TestSession paul = this.fixture.administrator();
		MvcTestResult second = this.fixture.assign(paul, this.erika, "{\"roleId\":\"security-admin\"}");
		assertThat(second).hasStatus(HttpStatus.CONFLICT);
		assertThat(this.fixture.count("SELECT count(*) FROM approval_requests WHERE person_id = " + this.erika)).isOne();
		assertThat(this.fixture.count("SELECT count(*) FROM role_assignments WHERE person_id = " + this.erika)).isOne();
	}

	@Test
	void twoConcurrentRequestsCreateOneRequestAndNever500() throws Exception {
		TestSession paul = this.fixture.administrator();
		CompletableFuture<MvcTestResult> first = CompletableFuture
			.supplyAsync(() -> this.fixture.assign(this.max, this.erika, "{\"roleId\":\"system-admin\"}"));
		CompletableFuture<MvcTestResult> second = CompletableFuture
			.supplyAsync(() -> this.fixture.assign(paul, this.erika, "{\"roleId\":\"system-admin\"}"));
		List<Integer> statuses = List.of(first.get(60, TimeUnit.SECONDS).getResponse().getStatus(),
				second.get(60, TimeUnit.SECONDS).getResponse().getStatus());
		assertThat(statuses).containsExactlyInAnyOrder(202, 409);
		assertThat(this.fixture.count("SELECT count(*) FROM approval_requests WHERE person_id = " + this.erika)).isOne();
		assertThat(this.fixture.count("SELECT count(*) FROM role_assignments WHERE person_id = " + this.erika)).isOne();
	}

	@Test
	void revocationIsNotDelayedAndAPendingAssignmentCannotBeRevoked() {
		UUID granted = grant(this.erika, "system-admin");
		MvcTestResult revoked = this.fixture.post("/api/v1/admin/persons/" + this.erika + "/role-assignments/" + granted
				+ "/revoke", this.max, "{}");
		assertThat(revoked).hasStatus(HttpStatus.OK);
		assertThat(ApprovalFixture.body(revoked).path("status").asString()).isEqualTo("revoked");
		assertThat(requests()).isZero();

		JsonNode request = requestOf(Kind.ASSIGNMENT);
		MvcTestResult pending = this.fixture.post("/api/v1/admin/persons/" + this.erika + "/role-assignments/"
				+ request.path("assignmentId").asString() + "/revoke", this.max, "{}");
		assertThat(pending).hasStatus(HttpStatus.CONFLICT);
		assertThat(this.fixture.status(request.path("id").asString())).isEqualTo("pending");
	}

	// Setting off: the same changes take effect and notify

	@Test
	void withSettingOffTheChangeTakesEffectAndNotifiesTheOtherAdministrators() {
		this.fixture.instance(false);
		TestSession paul = this.fixture.administrator();
		MvcTestResult assigned = this.fixture.assign(this.max, this.erika, "{\"roleId\":\"security-admin\"}");
		assertThat(assigned).hasStatus(HttpStatus.CREATED);
		assertThat(this.jdbc.queryForObject("SELECT severity FROM audit.events WHERE event_type = 'role.assigned' "
				+ "AND target_id = ?", String.class, ApprovalFixture.body(assigned).path("id").asString())).isEqualTo("high");
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "privileged-change")).isOne();
		assertThat(this.fixture.notifications(this.fixture.personId(this.max), "privileged-change")).isZero();
		String payload = this.jdbc.queryForObject("SELECT payload::text FROM notifications WHERE person_id = ? "
				+ "AND kind = 'privileged-change' ORDER BY id DESC LIMIT 1", String.class, this.fixture.personId(paul));
		assertThat(payload).contains("Security Admin").contains("\"actor\"").contains("\"assignee\"");
		// a mapping to a privileged role and a role with an administrative permission take effect as well
		assertThat(this.fixture.post(MAPPINGS, this.max, mapping(provider(), group(), "security-admin", true)))
			.hasStatus(HttpStatus.CREATED);
		assertThat(this.fixture.post(ROLES, this.max, role(id("steward"), "entity:read", "visibility:configure")))
			.hasStatus(HttpStatus.CREATED);
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "privileged-change")).isEqualTo(3);
		// a non-privileged assignment notifies nobody
		assertThat(this.fixture.assign(this.max, this.erika, "{\"roleId\":\"viewer\"}")).hasStatus(HttpStatus.CREATED);
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "privileged-change")).isEqualTo(3);
	}

	// Requirement: Pending IdP group mapping to a privileged role

	@Test
	void pendingMappingIsNotEvaluatedAtLogin() {
		UUID provider = provider();
		String group = group();
		MvcTestResult created = this.fixture.post(MAPPINGS, this.max, mapping(provider, group, "security-admin", true));
		assertThat(created).hasStatus(HttpStatus.ACCEPTED);
		String mappingId = ApprovalFixture.body(created).path("idpGroupMappingId").asString();
		assertThat(ApprovalFixture.body(created).path("proposedMapping").path("roleId").asString()).isEqualTo("security-admin");
		JsonNode listed = ApprovalFixture.body(this.fixture.get(MAPPINGS + "?authProviderId=" + provider, this.max));
		JsonNode entry = find(listed, "id", mappingId);
		assertThat(entry.path("approvalStatus").asString()).isEqualTo("pending");
		assertThat(entry.path("approvalRequestId").asString()).isEqualTo(ApprovalFixture.body(created).path("id").asString());
		String issuer = this.jdbc.queryForObject("SELECT issuer FROM auth_providers WHERE id = ?", String.class, provider);
		assertThat(this.mappingStore.findActiveForGroups(issuer, List.of(group))).isEmpty();
		// a session that carries a derived role of the unapproved mapping gains nothing
		TestSession member = this.fixture.person();
		this.jdbc.update("INSERT INTO session_idp_roles (session_id, idp_group_mapping_id, role_id) VALUES (?, ?::uuid, 'security-admin')",
				member.sessionId(), mappingId);
		assertThat(this.sessionStore.effectiveDerivedRoles(member.sessionId())).isEmpty();
		this.jdbc.update("UPDATE idp_group_mappings SET approval_status = 'approved' WHERE id = ?::uuid", mappingId);
		assertThat(this.sessionStore.effectiveDerivedRoles(member.sessionId())).hasSize(1);
	}

	/** an update that widens a mapping waits and keeps the old effect, the version is raised */
	@ParameterizedTest
	@CsvSource({ "inactive-to-active, true", "group-change, true", "role-change-to-privileged, true",
			"deactivation, false", "change-to-non-privileged, false", "unchanged-values, false" })
	void mappingUpdateWaitsOnlyWhenItWidens(String change, boolean waits) {
		UUID provider = provider();
		String group = group();
		String role = "role-change-to-privileged".equals(change) ? "viewer" : "security-admin";
		boolean active = !"inactive-to-active".equals(change);
		UUID mapping = storedMapping(provider, group, role, active);
		this.jdbc.update("UPDATE idp_group_mappings SET last_matched_at = now() WHERE id = ?", mapping);
		String newGroup = "group-change".equals(change) ? group() : group;
		String newRole = switch (change) {
			case "role-change-to-privileged" -> "security-admin";
			case "change-to-non-privileged" -> "viewer";
			default -> "security-admin";
		};
		boolean newActive = !"deactivation".equals(change);
		MvcTestResult result = this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
				mapping(provider, newGroup, newRole, newActive), null);
		assertThat(result).hasStatus(waits ? HttpStatus.ACCEPTED : HttpStatus.OK);
		if (waits) {
			// the mapping keeps its stored values and its effect, including its last match; the version is raised
			assertThat(this.jdbc.queryForObject("SELECT role_id || ',' || active || ',' || group_identifier FROM idp_group_mappings "
					+ "WHERE id = ?", String.class, mapping)).isEqualTo(role + "," + active + "," + group);
			assertThat(this.fixture.count("SELECT count(*) FROM idp_group_mappings WHERE id = '" + mapping
					+ "' AND last_matched_at IS NOT NULL")).isOne();
			assertThat(this.fixture.count("SELECT version FROM idp_group_mappings WHERE id = '" + mapping + "'")).isEqualTo(2);
			assertThat(this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
					mapping(provider, newGroup, newRole, newActive), "\"1\"")).hasStatus(HttpStatus.PRECONDITION_FAILED);
			assertThat(ApprovalFixture.body(result).path("proposedMapping").path("roleId").asString()).isEqualTo(newRole);
			assertThat(this.fixture.audit("idp-mapping.changed", mapping.toString())).isZero();
		}
		else {
			assertThat(this.fixture.count("SELECT count(*) FROM approval_requests WHERE idp_group_mapping_id = '" + mapping
					+ "'")).isZero();
			assertThat(this.fixture.audit("idp-mapping.changed", mapping.toString())).isOne();
		}
	}

	@Test
	void furtherUpdateWhilePendingIsRefusedAndDeactivationCancelsTheRequest() {
		UUID provider = provider();
		String group = group();
		UUID mapping = storedMapping(provider, group, "viewer", true);
		MvcTestResult update = this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
				mapping(provider, group, "security-admin", true), null);
		assertThat(update).hasStatus(HttpStatus.ACCEPTED);
		String request = ApprovalFixture.body(update).path("id").asString();
		// any other update while the request is pending
		assertThat(this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
				mapping(provider, group, "viewer", true), null)).hasStatus(HttpStatus.CONFLICT);
		assertThat(this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
				mapping(provider, group, "security-admin", true), null)).hasStatus(HttpStatus.CONFLICT);
		assertThat(this.fixture.status(request)).isEqualTo("pending");
		// a deactivation takes effect at once and cancels the request
		MvcTestResult deactivated = this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
				mapping(provider, group, "viewer", false), null);
		assertThat(deactivated).hasStatus(HttpStatus.OK);
		assertThat(ApprovalFixture.body(deactivated).path("active").asBoolean()).isFalse();
		assertThat(this.fixture.status(request)).isEqualTo("cancelled");
		assertThat(this.jdbc.queryForObject("SELECT cancel_cause FROM approval_requests WHERE id = ?::uuid", String.class, request))
			.isEqualTo("mapping-changed");
		assertThat(this.fixture.audit("approval.cancelled", request)).isOne();
	}

	/** a deactivation or deletion of a mapping with a pending request, new or update, takes effect at once */
	@ParameterizedTest
	@CsvSource({ "new, deactivate, mapping-changed", "new, delete, mapping-deleted", "update, deactivate, mapping-changed",
			"update, delete, mapping-deleted" })
	void deactivationAndDeletionCancelThePendingRequest(String origin, String action, String cause) {
		UUID provider = provider();
		String group = group();
		String requestId;
		UUID mapping;
		if ("new".equals(origin)) {
			JsonNode request = requestMapping(provider, group);
			requestId = request.path("id").asString();
			mapping = UUID.fromString(request.path("idpGroupMappingId").asString());
		}
		else {
			mapping = storedMapping(provider, group, "viewer", true);
			MvcTestResult update = this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
					mapping(provider, group, "security-admin", true), null);
			assertThat(update).hasStatus(HttpStatus.ACCEPTED);
			requestId = ApprovalFixture.body(update).path("id").asString();
		}
		MvcTestResult result = "deactivate".equals(action)
				? this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + mapping, this.max,
						mapping(provider, group, "new".equals(origin) ? "security-admin" : "viewer", false), null)
				: this.fixture.call(HttpMethod.DELETE, MAPPINGS + "/" + mapping, this.max, null, null);
		assertThat(result.getResponse().getStatus()).isEqualTo("deactivate".equals(action) ? 200 : 204);
		assertThat(this.fixture.status(requestId)).isEqualTo("cancelled");
		assertThat(this.jdbc.queryForObject("SELECT cancel_cause FROM approval_requests WHERE id = ?::uuid", String.class, requestId))
			.isEqualTo(cause);
		String details = this.jdbc.queryForObject("SELECT details::text FROM audit.events WHERE event_type = 'approval.cancelled' "
				+ "AND target_id = ?", String.class, requestId);
		assertThat(details).contains(cause);
		// nothing of the request is effective: a deleted mapping is gone, a deactivated one is inactive
		if ("delete".equals(action)) {
			assertThat(this.fixture.count("SELECT count(*) FROM idp_group_mappings WHERE id = '" + mapping
					+ "' AND deleted_at IS NOT NULL")).isOne();
		}
		else {
			assertThat(this.fixture.count("SELECT count(*) FROM idp_group_mappings WHERE id = '" + mapping
					+ "' AND NOT active AND approval_status = 'approved'")).isOne();
		}
	}

	@Test
	void secondRequestForTheSameMappingIsRefused() {
		UUID provider = provider();
		String group = group();
		requestMapping(provider, group);
		assertThat(this.fixture.post(MAPPINGS, this.max, mapping(provider, group, "security-admin", true)))
			.hasStatus(HttpStatus.CONFLICT);
		assertThat(requests()).isOne();
	}

	// Requirement: Pending administrative permissions of a new role

	@Test
	void roleWithAPendingPermission() {
		String roleId = id("data-steward");
		MvcTestResult created = this.fixture.post(ROLES, this.max, role(roleId, "entity:read", "visibility:configure"));
		assertThat(created).hasStatus(HttpStatus.ACCEPTED);
		JsonNode request = ApprovalFixture.body(created);
		assertThat(request.path("kind").asString()).isEqualTo("role-permission");
		assertThat(request.path("permissions").toString()).isEqualTo("[\"visibility:configure\"]");
		JsonNode role = ApprovalFixture.body(this.fixture.get(ROLES + "/" + roleId, this.max));
		assertThat(role.path("permissions").toString()).isEqualTo("[\"entity:read\"]");
		assertThat(role.path("pendingPermissions").toString()).isEqualTo("[\"visibility:configure\"]");
		assertThat(role.path("privileged").asBoolean()).isTrue();
		assertThat(role.path("approvalRequestId").asString()).isEqualTo(request.path("id").asString());
		String event = this.jdbc.queryForObject("SELECT details::text FROM audit.events WHERE event_type = 'role.created' "
				+ "AND target_id = ?", String.class, roleId);
		assertThat(event).contains("pendingPermissions").contains("visibility:configure");
		// the holder of the role gains the approved permission only
		TestSession holder = this.fixture.principals.personWithIdpRole(roleId);
		String permissions = ApprovalFixture.text(this.fixture.me(holder));
		assertThat(permissions).contains("entity:read").doesNotContain("visibility:configure");
		// the role is privileged: it cannot be assignable to service accounts, and the second factor is not exempt
		assertThat(this.fixture.count("SELECT count(*) FROM role_permissions WHERE role_id = '" + roleId
				+ "' AND approval_status = 'pending'")).isOne();
	}

	@ParameterizedTest
	@CsvSource({ "assignment", "service-account", "mapping-create", "mapping-update" })
	void roleWithPendingPermissionsIsNeitherAssignableNorMappable(String target) {
		String roleId = id("blocked");
		assertThat(this.fixture.post(ROLES, this.max, role(roleId, "entity:read", "visibility:configure")))
			.hasStatus(HttpStatus.ACCEPTED);
		UUID provider = provider();
		UUID existing = storedMapping(provider, group(), "viewer", true);
		long accounts = this.fixture.count("SELECT count(*) FROM role_assignments");
		long mappings = this.fixture.count("SELECT count(*) FROM idp_group_mappings");
		MvcTestResult result = switch (target) {
			case "assignment" -> this.fixture.assign(this.max, this.erika, "{\"roleId\":\"" + roleId + "\"}");
			case "service-account" -> {
				Long serviceAccount = this.jdbc.queryForObject(
						"INSERT INTO persons (person_type, name, status) VALUES ('service-account', 'Sync "
								+ UUID.randomUUID() + "', 'active') RETURNING id", Long.class);
				yield this.fixture.assign(this.max, serviceAccount, "{\"roleId\":\"" + roleId + "\"}");
			}
			case "mapping-create" -> this.fixture.post(MAPPINGS, this.max, mapping(provider, group(), roleId, true));
			default -> this.fixture.call(HttpMethod.PUT, MAPPINGS + "/" + existing, this.max,
					mapping(provider, group(), roleId, true), null);
		};
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(ApprovalFixture.body(result).path("type").asString()).isEqualTo("urn:oea:problem:role-approval-pending");
		assertThat(this.fixture.count("SELECT count(*) FROM role_assignments")).isEqualTo((int) accounts);
		assertThat(this.fixture.count("SELECT count(*) FROM idp_group_mappings")).isEqualTo((int) mappings);
		assertThat(this.fixture.count("SELECT count(*) FROM approval_requests WHERE role_id = '" + roleId
				+ "' AND kind <> 'role-permission'")).isZero();
		assertThat(this.fixture.count("SELECT count(*) FROM idp_group_mappings WHERE id = '" + existing
				+ "' AND role_id = 'viewer'")).isOne();
	}

	/** after the rejection or the expiry of the request, the role is assignable again */
	@ParameterizedTest
	@CsvSource({ "rejection", "expiry" })
	void roleIsAssignableAgainAfterTheRequestIsDecided(String how) {
		String roleId = id("again");
		String request = ApprovalFixture.body(this.fixture.post(ROLES, this.max,
				role(roleId, "entity:read", "visibility:configure"))).path("id").asString();
		if ("rejection".equals(how)) {
			TestSession paul = this.fixture.administrator();
			assertThat(this.fixture.reject(paul, request, "No")).hasStatus(HttpStatus.OK);
		}
		else {
			this.jdbc.update("UPDATE approval_requests SET requested_at = requested_at - interval '8 days', "
					+ "expires_at = expires_at - interval '8 days' WHERE id = ?::uuid", request);
			assertThat(this.approvals.expireDue()).isOne();
		}
		assertThat(this.fixture.count("SELECT count(*) FROM role_permissions WHERE role_id = '" + roleId
				+ "' AND permission_id = 'visibility:configure'")).isZero();
		// the role holds only its approved permission now and is not privileged: it is assigned at once
		assertThat(this.fixture.assign(this.max, this.erika, "{\"roleId\":\"" + roleId + "\"}")).hasStatus(HttpStatus.CREATED);
	}

	@Test
	void roleIsAssignableAgainAfterTheApproval() {
		String roleId = id("approved");
		String request = ApprovalFixture.body(this.fixture.post(ROLES, this.max,
				role(roleId, "entity:read", "visibility:configure"))).path("id").asString();
		assertThat(this.fixture.approve(this.fixture.administrator(), request, null)).hasStatus(HttpStatus.OK);
		// privileged now: the assignment waits for approval
		assertThat(this.fixture.assign(this.max, this.erika, "{\"roleId\":\"" + roleId + "\"}"))
			.hasStatus(HttpStatus.ACCEPTED);
	}

	// Requirement: listing

	@Test
	void rejectedAssignmentIsNeverListedAsAnAssignment() {
		JsonNode request = requestOf(Kind.ASSIGNMENT);
		assertThat(this.fixture.reject(this.fixture.administrator(), request.path("id").asString(), "No")).hasStatus(HttpStatus.OK);
		JsonNode listed = ApprovalFixture.body(this.fixture.get("/api/v1/admin/persons/" + this.erika + "/role-assignments",
				this.max));
		assertThat(listed).isEmpty();
		assertThat(ApprovalFixture.text(this.fixture.get("/api/v1/admin/persons/" + this.erika
				+ "/role-assignments?status=pending,scheduled,active,expired,revoked", this.max))).doesNotContain("rejected");
	}

	// helpers

	private JsonNode requestMapping(UUID provider, String group) {
		MvcTestResult result = this.fixture.post(MAPPINGS, this.max, mapping(provider, group, "security-admin", true));
		assertThat(result).hasStatus(HttpStatus.ACCEPTED);
		return ApprovalFixture.body(result);
	}

	private UUID grant(long personId, String roleId) {
		return this.jdbc.queryForObject("""
				INSERT INTO role_assignments (person_id, role_id, granted_by_person_id) VALUES (?, ?, ?) RETURNING id""",
				UUID.class, personId, roleId, this.fixture.personId(this.max));
	}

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

	private static String group() {
		return UUID.randomUUID().toString();
	}

	private static String id(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
	}

	private static String mapping(UUID provider, String group, String roleId, boolean active) {
		return "{\"authProviderId\":\"" + provider + "\",\"groupIdentifier\":\"" + group + "\",\"roleId\":\"" + roleId
				+ "\",\"active\":" + active + "}";
	}

	private static String role(String id, String... permissions) {
		return "{\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"permissions\":[\""
				+ String.join("\",\"", permissions) + "\"]}";
	}

	private static JsonNode find(JsonNode array, String field, String value) {
		for (JsonNode entry : array) {
			if (value.equals(entry.path(field).asString())) {
				return entry;
			}
		}
		throw new AssertionError("no entry with " + field + " " + value + " in " + array);
	}

}
