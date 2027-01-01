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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec identity/authorization-roles, changing and deleting custom roles (US-183, REQ-240, UC-23 A9; design of
 * us-183-change-delete-custom-role).
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthorizationRoleChangeTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String ROLES = "/api/v1/admin/roles";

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
	private ApprovalRequests approvals;

	@Autowired
	private PlatformTransactionManager transactions;

	private ApprovalFixture fixture;

	private TestPrincipals principals;

	private TestSession max;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.fixture = new ApprovalFixture(this.mvc, this.jdbc, this.principals);
		this.jdbc.update("UPDATE approval_requests SET status = 'cancelled', decided_at = now(), cancel_cause = 'setting-off' "
				+ "WHERE status = 'pending'");
		this.fixture.instance(false);
		this.jdbc.update("UPDATE system_settings SET second_factor_exempt_roles = '{}'");
		this.max = this.fixture.administrator();
	}

	// Requirement: Change a custom role

	@Test
	void removedPermissionIsLostByTheHolders() {
		String role = role("entity:read", "entity:write");
		TestSession erika = this.principals.personWithIdpRole(role);
		assertThat(permissions(erika)).containsExactly("entity:read", "entity:write");
		MvcTestResult result = put(role, definition(role, false, "entity:read"), "\"1\"");
		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		assertThat(ApprovalFixture.body(result).path("version").asInt()).isEqualTo(2);
		// the same session, which is not ended
		assertThat(permissions(erika)).containsExactly("entity:read");
		JsonNode details = event("role.changed", role, "info");
		assertThat(details.path("old").toString()).isEqualTo("{\"permissions\":[\"entity:read\",\"entity:write\"]}");
		assertThat(details.path("new").toString()).isEqualTo("{\"permissions\":[\"entity:read\"]}");
		assertThat(details.path("descriptionChanged").asBoolean()).isFalse();
	}

	@Test
	void everyValueChangesAlone() {
		String role = role("entity:read");
		ObjectNode definition = definition(role, false, "entity:read").put("name", "Renamed");
		assertThat(ApprovalFixture.body(changed(role, definition)).path("name").asString()).isEqualTo("Renamed");
		assertThat(event("role.changed", role, "info").path("new").toString()).isEqualTo("{\"name\":\"Renamed\"}");
		definition.put("description", "For the migration");
		assertThat(ApprovalFixture.body(changed(role, definition)).path("description").asString())
			.isEqualTo("For the migration");
		assertThat(event("role.changed", role, "info").path("descriptionChanged").asBoolean()).isTrue();
		definition.put("assignableToServiceAccounts", true);
		assertThat(ApprovalFixture.body(changed(role, definition)).path("assignableToServiceAccounts").asBoolean()).isTrue();
		assertThat(event("role.changed", role, "info").path("new").toString())
			.isEqualTo("{\"assignableToServiceAccounts\":true}");
		definition.putArray("permissions");
		assertThat(ApprovalFixture.body(changed(role, definition)).path("permissions")).isEmpty();
		// the description is removed again
		definition.putNull("description");
		assertThat(ApprovalFixture.body(changed(role, definition)).path("description").isNull()).isTrue();
		assertThat(version(role)).isEqualTo(6);
	}

	@Test
	void addedAdministrativePermissionIsAuditedHighAndNotified() {
		TestSession paul = this.fixture.administrator();
		String role = role("entity:read");
		assertThat(ApprovalFixture.body(changed(role, definition(role, false, "entity:read", "person:manage")))
			.path("privileged")
			.asBoolean()).isTrue();
		assertThat(event("role.changed", role, "high").path("privileged").asBoolean()).isTrue();
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "privileged-change")).isOne();
		// removing it is a change of a privileged role
		changed(role, definition(role, false, "entity:read"));
		assertThat(event("role.changed", role, "high").path("privileged").asBoolean()).isFalse();
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "privileged-change")).isOne();
	}

	@Test
	void nothingChangedWritesNothing() {
		String role = role("entity:read", "portal:read");
		assertThat(changed(role, definition(role, false, "portal:read", "entity:read")).getResponse().getHeader("ETag"))
			.isEqualTo("\"1\"");
		assertThat(this.fixture.audit("role.changed", role)).isZero();
	}

	@Test
	void versionIsRequiredAndCurrent() {
		String role = role("entity:read");
		ObjectNode definition = definition(role, false);
		changed(role, definition(role, false, "portal:read"));
		assertThat(put(role, definition, "\"1\"")).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(this.fixture.call(HttpMethod.DELETE, ROLES + "/" + role, this.max, null, "\"1\""))
			.hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(this.fixture.callWithoutVersionFilter(HttpMethod.PUT, ROLES + "/" + role, this.max, definition.toString()))
			.hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		assertThat(this.fixture.callWithoutVersionFilter(HttpMethod.DELETE, ROLES + "/" + role, this.max, ""))
			.hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		assertThat(version(role)).isEqualTo(2);
		assertThat(get(role).getResponse().getHeader("ETag")).isEqualTo("\"2\"");
	}

	@ParameterizedTest
	@CsvSource({ "1, 0, 0, 200", "100, 1000, 0, 200", "0, 0, 0, 400", "101, 0, 0, 400", "10, 1001, 0, 400",
			"10, 0, 50, 422", "10, 0, 51, 400" })
	void limits(int nameLength, int descriptionLength, int permissionCount, int status) {
		String role = role("entity:read");
		// distinct unknown permissions: 50 pass the contract and reach the check of the catalog (422)
		String[] permissions = IntStream.range(0, permissionCount)
			.mapToObj((i) -> "unknown:p" + (char) ('a' + i % 26) + (char) ('a' + i / 26))
			.toArray(String[]::new);
		ObjectNode definition = definition(role, false, permissions).put("name", "n".repeat(nameLength))
			.put("description", "d".repeat(descriptionLength));
		assertThat(put(role, definition, null)).hasStatus(status);
		assertThat(version(role)).isEqualTo((status == 200) ? 2 : 1);
	}

	// Requirement: Rejected changes of a role

	@ParameterizedTest
	@CsvSource({ "entity:fly, false, permissions", "visibility:configure, false, permissions",
			"visibility-scope:assign, false, permissions", "person:manage, true, assignableToServiceAccounts" })
	void invalidDefinition(String added, boolean assignable, String field) {
		String role = role("metamodel:write");
		assertInvalid(put(role, definition(role, assignable, "metamodel:write", added), null), field);
		assertUnchanged(role);
	}

	@Test
	void roleOfAServiceAccount() {
		String role = role("entity:read");
		changed(role, definition(role, true, "entity:read"));
		assign(serviceAccount(), role, null, null);
		assertInvalid(put(role, definition(role, true, "person:manage"), null), "assignableToServiceAccounts");
		assertInvalid(put(role, definition(role, false, "person:manage"), null), "assignableToServiceAccounts");
		assertInvalid(put(role, definition(role, false, "entity:read"), null), "assignableToServiceAccounts");
		assertThat(version(role)).isEqualTo(2);
		changed(role, definition(role, true, "entity:read", "entity:write"));
	}

	@Test
	void roleExemptFromTheSecondFactor() {
		String role = role("entity:read");
		exempt(role);
		assertInvalid(put(role, definition(role, false, "person:manage"), null), "permissions");
		assertUnchanged(role);
		changed(role, definition(role, false, "entity:write"));
	}

	@Test
	void unknownAndDeletedRole() {
		assertThat(put("nobody", definition("nobody", false), null)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(delete("nobody")).hasStatus(HttpStatus.NOT_FOUND);
		String role = role();
		assertThat(delete(role)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(put(role, definition(role, false), null)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(delete(role)).hasStatus(HttpStatus.NOT_FOUND);
	}

	// Requirement: Built-in and own roles are protected

	@Test
	void builtInRole() {
		int version = version("viewer");
		assertThat(put("viewer", definition("viewer", true, "entity:read"), null)).hasStatus(HttpStatus.CONFLICT);
		assertThat(delete("viewer")).hasStatus(HttpStatus.CONFLICT);
		assertThat(version("viewer")).isEqualTo(version);
		assertThat(get("viewer")).hasStatus(HttpStatus.OK);
	}

	@ParameterizedTest
	@ValueSource(strings = { "group", "assignment", "begins tomorrow" })
	void ownRole(String how) {
		String role = role("entity:read");
		if ("group".equals(how)) {
			this.max = this.principals.personWithIdpRoles("security-admin", role);
		}
		else {
			assign(this.fixture.personId(this.max), role,
					"assignment".equals(how) ? null : Instant.now().plusSeconds(86_400), null);
		}
		for (MvcTestResult result : List.of(put(role, definition(role, false, "entity:write"), null), delete(role))) {
			assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(ApprovalFixture.body(result).path("reason").asString()).isEqualTo("self-administration");
		}
		assertUnchanged(role);
		assertThat(this.fixture.audit("authz.denied", role)).isEqualTo(2);
	}

	@Test
	void withoutRoleAssign() {
		String role = role("entity:read");
		this.max = this.principals.personWithIdpRole("metamodel-admin");
		assertThat(put(role, definition(role, false), null)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(delete(role)).hasStatus(HttpStatus.FORBIDDEN);
		assertUnchanged(role);
	}

	// Requirement: Delete a custom role

	@Test
	void unusedRoleIsDeleted() {
		String role = role("entity:read");
		long erika = this.fixture.personId(this.fixture.person());
		String assignment = ApprovalFixture.body(this.fixture.assign(this.max, erika, "{\"roleId\":\"" + role + "\"}"))
			.path("id")
			.asString();
		assertThat(this.fixture.post("/api/v1/admin/persons/" + erika + "/role-assignments/" + assignment + "/revoke",
				this.max, "{}")).hasStatus(HttpStatus.OK);
		// neither a deleted mapping nor the history visibility keeps the role
		this.jdbc.update("UPDATE idp_group_mappings SET deleted_at = now() WHERE id = ?", mapping(role, true));
		this.jdbc.update("INSERT INTO history_visibility_settings (role_id, metatype_id, mode) "
				+ "SELECT ?, id, 'hide' FROM metatypes LIMIT 1", role);
		assertThat(delete(role)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(get(role)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(ApprovalFixture.text(this.fixture.get(ROLES, this.max))).doesNotContain(role);
		assertThat(this.fixture.count("SELECT count(*) FROM history_visibility_settings WHERE role_id = '" + role + "'"))
			.isZero();
		assertThat(ApprovalFixture.text(this.fixture
			.get("/api/v1/admin/persons/" + erika + "/role-assignments?status=revoked", this.max))).contains(role);
		JsonNode details = event("role.deleted", role, "info");
		assertThat(details.path("name").asString()).isEqualTo(role);
		assertThat(details.path("permissions").toString()).isEqualTo("[\"entity:read\"]");
		// neither assignable nor mappable, and the ID stays taken
		assertInvalid(this.fixture.assign(this.max, erika, "{\"roleId\":\"" + role + "\"}"), "roleId");
		assertInvalid(this.fixture.post("/api/v1/admin/idp-group-mappings", this.max,
				"{\"authProviderId\":\"" + provider() + "\",\"groupIdentifier\":\"" + UUID.randomUUID()
						+ "\",\"roleId\":\"" + role + "\"}"),
				"roleId");
		assertThat(this.fixture.post(ROLES, this.max, definition(role, false).put("id", role).toString()))
			.hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void privilegedRoleIsDeletedWithHighSeverity() {
		String role = role("person:manage");
		assertThat(delete(role)).hasStatus(HttpStatus.NO_CONTENT);
		event("role.deleted", role, "high");
	}

	// Requirement: A role in use is not deleted

	private enum Use {

		PERSON, FUTURE, PENDING, SERVICE_ACCOUNT, MAPPING, INACTIVE_MAPPING, PROPOSED_MAPPING, PROPERTY, OVERRIDE, EXEMPTION

	}

	@ParameterizedTest
	@EnumSource(Use.class)
	void eachUseKeepsTheRole(Use use) {
		String role = role("entity:read");
		String field = use(use, role);
		MvcTestResult result = delete(role);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		JsonNode problem = ApprovalFixture.body(result);
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:role-in-use");
		ObjectNode expected = JsonMapper.shared().createObjectNode();
		for (String count : List.of("persons", "serviceAccounts", "idpGroupMappings", "properties")) {
			expected.put(count, count.equals(field) ? 1 : 0);
		}
		for (String member : List.of("overrideList", "secondFactorExemption")) {
			expected.put(member, member.equals(field));
		}
		assertThat(problem.path("usage").toString()).isEqualTo(expected.toString());
		assertUnchanged(role);
		assertThat(get(role)).hasStatus(HttpStatus.OK);
	}

	@Test
	void retiredPropertyDoesNotKeepTheRole() {
		String role = role();
		UUID property = property(role);
		assertThat(delete(role)).hasStatus(HttpStatus.CONFLICT);
		this.jdbc.update("UPDATE property_definitions SET retired_at = now() WHERE id = ?", property);
		assertThat(delete(role)).hasStatus(HttpStatus.NO_CONTENT);
	}

	@ParameterizedTest
	@CsvSource({ "60, 409", "0, 204", "-60, 204" })
	void endOfTheAssignment(int secondsFromNow, int status) {
		String role = role("entity:read");
		assign(this.fixture.personId(this.fixture.person()), role, Instant.now().minusSeconds(3600),
				Instant.now().plusSeconds(secondsFromNow));
		assertThat(delete(role)).hasStatus(status);
	}

	@Test
	void assignedWhileItIsDeleted() throws Exception {
		String role = role("entity:read");
		long erika = this.fixture.personId(this.fixture.person());
		// an assignment that has read the role and is not committed yet: the deletion waits for it and then sees it
		CompletableFuture<MvcTestResult> deletion = new TransactionTemplate(this.transactions).execute((status) -> {
			this.jdbc.queryForList("SELECT id FROM authorization_roles WHERE id = ? FOR SHARE", role);
			CompletableFuture<MvcTestResult> waiting = CompletableFuture.supplyAsync(() -> delete(role));
			assertWaits(waiting);
			assign(erika, role, null, null);
			return waiting;
		});
		assertThat(deletion.get(20, TimeUnit.SECONDS)).hasStatus(HttpStatus.CONFLICT);
		// and the other way round: the assignment waits for the deletion and then does not find the role
		String other = role("entity:read");
		CompletableFuture<MvcTestResult> assignment = new TransactionTemplate(this.transactions).execute((status) -> {
			this.jdbc.update("UPDATE authorization_roles SET deleted_at = now() WHERE id = ?", other);
			CompletableFuture<MvcTestResult> waiting = CompletableFuture
				.supplyAsync(() -> this.fixture.assign(this.max, erika, "{\"roleId\":\"" + other + "\"}"));
			assertWaits(waiting);
			return waiting;
		});
		assertInvalid(assignment.get(20, TimeUnit.SECONDS), "roleId");
	}

	// Requirement: Administrative permissions added to a role wait for approval

	@Test
	void addedAdministrativePermissionWaits() {
		String role = role("entity:read");
		TestSession erika = this.principals.personWithIdpRole(role);
		this.jdbc.update("UPDATE sessions SET second_factor_verified = false WHERE id = ?", erika.sessionId());
		this.fixture.instance(true);
		TestSession paul = this.fixture.administrator();
		MvcTestResult result = put(role, definition(role, false, "entity:read", "portal:read", "visibility:configure")
			.put("name", "Steward"), null);
		assertThat(result).hasStatus(HttpStatus.ACCEPTED);
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		JsonNode request = ApprovalFixture.body(result);
		assertThat(request.path("kind").asString()).isEqualTo("role-permission");
		assertThat(request.path("permissions").toString()).isEqualTo("[\"visibility:configure\"]");
		JsonNode changed = ApprovalFixture.body(get(role));
		assertThat(changed.path("name").asString()).isEqualTo("Steward");
		assertThat(changed.path("pendingPermissions").toString()).isEqualTo("[\"visibility:configure\"]");
		assertThat(event("role.changed", role, "high").path("pendingPermissions").toString())
			.isEqualTo("[\"visibility:configure\"]");
		// a holder without a second factor keeps what the role granted and gets the other permission
		assertThat(permissions(erika)).containsExactly("entity:read", "portal:read");
		for (MvcTestResult refused : List.of(put(role, definition(role, false), null), delete(role))) {
			assertThat(refused).hasStatus(HttpStatus.CONFLICT);
			assertThat(ApprovalFixture.body(refused).path("type").asString())
				.isEqualTo("urn:oea:problem:role-approval-pending");
		}
		assertThat(version(role)).isEqualTo(2);
		String id = request.path("id").asString();
		assertThat(this.fixture.approve(paul, id, null)).hasStatus(HttpStatus.OK);
		assertThat(version(role)).isEqualTo(3);
		// privileged now: effective only with a second factor (SoD-8)
		assertThat(permissions(erika)).isEmpty();
		assertThat(permissions(this.principals.personWithIdpRole(role))).contains("visibility:configure");
	}

	@ParameterizedTest
	@ValueSource(strings = { "withdrawn", "expired", "switched off" })
	void undecidedPermissionIsGone(String how) {
		this.fixture.instance(true);
		String role = role("entity:read");
		String request = ApprovalFixture.body(put(role, definition(role, false, "entity:read", "person:manage"), null))
			.path("id")
			.asString();
		switch (how) {
			case "withdrawn" -> assertThat(this.fixture.reject(this.max, request, "Mistake")).hasStatus(HttpStatus.OK);
			case "expired" -> {
				this.jdbc.update("UPDATE approval_requests SET requested_at = requested_at - interval '8 days', "
						+ "expires_at = expires_at - interval '8 days' WHERE id = ?::uuid", request);
				assertThat(this.approvals.expireDue()).isOne();
			}
			default -> assertThat(this.fixture.call(HttpMethod.PUT, "/api/v1/admin/settings/privileged-change-approval",
					this.fixture.settingsAdministrator(), "{\"enabled\":false,\"timeoutDays\":7}", null))
				.hasStatus(HttpStatus.OK);
		}
		JsonNode after = ApprovalFixture.body(get(role));
		assertThat(after.path("permissions").toString()).isEqualTo("[\"entity:read\"]");
		assertThat(after.path("pendingPermissions")).isEmpty();
		assertThat(after.path("version").asInt()).isEqualTo(3);
		changed(role, definition(role, false, "portal:read"));
	}

	@Test
	void removalAndOtherChangesDoNotWait() {
		String role = role("entity:read", "person:manage");
		this.fixture.instance(true);
		changed(role, definition(role, false, "entity:write", "person:manage"));
		changed(role, definition(role, false, "entity:write"));
		assertThat(this.fixture.count("SELECT count(*) FROM approval_requests WHERE role_id = '" + role + "'")).isZero();
	}

	// helpers

	private String role(String... permissions) {
		String id = "role-" + UUID.randomUUID().toString().substring(0, 8);
		boolean approval = Boolean.TRUE
			.equals(this.jdbc.queryForObject("SELECT privileged_assignment_approval FROM system_settings", Boolean.class));
		this.fixture.instance(false);
		assertThat(this.fixture.post(ROLES, this.max, definition(id, false, permissions).put("id", id).toString()))
			.hasStatus(HttpStatus.CREATED);
		this.fixture.instance(approval);
		// the notification of a privileged creation is not the subject of these tests
		this.jdbc.update("DELETE FROM notifications");
		return id;
	}

	private static ObjectNode definition(String name, boolean assignable, String... permissions) {
		ObjectNode definition = JsonMapper.shared()
			.createObjectNode()
			.put("name", name)
			.put("assignableToServiceAccounts", assignable);
		List.of(permissions).forEach(definition.putArray("permissions")::add);
		return definition;
	}

	private MvcTestResult put(String role, ObjectNode definition, String ifMatch) {
		return this.fixture.call(HttpMethod.PUT, ROLES + "/" + role, this.max, definition.toString(), ifMatch);
	}

	private MvcTestResult changed(String role, ObjectNode definition) {
		MvcTestResult result = put(role, definition, null);
		assertThat(result).as(() -> ApprovalFixture.text(result)).hasStatus(HttpStatus.OK);
		return result;
	}

	private MvcTestResult delete(String role) {
		return this.fixture.call(HttpMethod.DELETE, ROLES + "/" + role, this.max, null, null);
	}

	private MvcTestResult get(String role) {
		return this.fixture.get(ROLES + "/" + role, this.max);
	}

	private int version(String role) {
		return this.fixture.count("SELECT version FROM authorization_roles WHERE id = '" + role + "'");
	}

	private void assertUnchanged(String role) {
		assertThat(version(role)).isOne();
		assertThat(this.fixture.audit("role.changed", role) + this.fixture.audit("role.deleted", role)).isZero();
	}

	private static void assertInvalid(MvcTestResult result, String field) {
		assertThat(result).as(() -> ApprovalFixture.text(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(ApprovalFixture.body(result).path("invalidFields").toString()).isEqualTo("[\"" + field + "\"]");
	}

	private static void assertWaits(CompletableFuture<?> waiting) {
		try {
			waiting.get(500, TimeUnit.MILLISECONDS);
			throw new AssertionError("did not wait for the lock of the role");
		}
		catch (java.util.concurrent.TimeoutException ex) {
			// as expected
		}
		catch (InterruptedException | java.util.concurrent.ExecutionException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The details of the latest event of the role, which has the severity. */
	private JsonNode event(String type, String role, String severity) {
		var row = this.jdbc.queryForMap("SELECT severity, details::text AS details FROM audit.events WHERE event_type = ? "
				+ "AND target_type = 'authorization-role' AND target_id = ? ORDER BY occurred_at DESC, id DESC LIMIT 1", type,
				role);
		assertThat(row.get("severity")).isEqualTo(severity);
		return JsonMapper.shared().readTree((String) row.get("details"));
	}

	private List<String> permissions(TestSession session) {
		return ApprovalFixture.body(this.fixture.me(session))
			.path("permissions")
			.valueStream()
			.map((granted) -> granted.path("permission").asString())
			.distinct()
			.sorted()
			.collect(Collectors.toList());
	}

	private String use(Use use, String role) {
		switch (use) {
			case PERSON -> assign(this.fixture.personId(this.fixture.person()), role, null, null);
			case FUTURE -> assign(this.fixture.personId(this.fixture.person()), role, Instant.now().plusSeconds(3600), null);
			case PENDING -> this.jdbc.update("UPDATE role_assignments SET status = 'pending', approval_required = true "
					+ "WHERE id = ?", assign(this.fixture.personId(this.fixture.person()), role, null, null));
			case SERVICE_ACCOUNT -> assign(serviceAccount(), role, null, null);
			case MAPPING -> mapping(role, true);
			case INACTIVE_MAPPING -> mapping(role, false);
			case PROPOSED_MAPPING -> this.jdbc.update("""
					INSERT INTO approval_requests (kind, role_id, idp_group_mapping_id, proposed_auth_provider_id,
					    proposed_group_identifier, proposed_role_id, proposed_active, requested_by_person_id, requested_at,
					    expires_at)
					SELECT 'idp-group-mapping', ?, id, auth_provider_id, group_identifier, ?, true, ?, now(),
					       now() + interval '1 day' FROM idp_group_mappings WHERE id = ?""", role, role,
					this.fixture.personId(this.max), mapping("viewer", true));
			case PROPERTY -> property(role);
			case OVERRIDE -> this.jdbc.update(
					"UPDATE authorization_roles SET overrides_property_visibility = true WHERE id = ?", role);
			case EXEMPTION -> exempt(role);
		}
		return switch (use) {
			case PERSON, FUTURE, PENDING -> "persons";
			case SERVICE_ACCOUNT -> "serviceAccounts";
			case MAPPING, INACTIVE_MAPPING, PROPOSED_MAPPING -> "idpGroupMappings";
			case PROPERTY -> "properties";
			case OVERRIDE -> "overrideList";
			case EXEMPTION -> "secondFactorExemption";
		};
	}

	private UUID assign(long personId, String role, Instant from, Instant to) {
		long granter = this.fixture.personId(this.fixture.person());
		return this.jdbc.queryForObject("""
				INSERT INTO role_assignments (person_id, role_id, granted_by_person_id, valid_from, valid_to)
				VALUES (?, ?, ?, coalesce(?::timestamptz, now()), ?::timestamptz) RETURNING id""", UUID.class, personId,
				role, granter, (from != null) ? from.toString() : null, (to != null) ? to.toString() : null);
	}

	private long serviceAccount() {
		Long id = this.jdbc.queryForObject("INSERT INTO persons (name, status, person_type) "
				+ "VALUES (?, 'active', 'service-account') RETURNING id", Long.class, "Importer " + UUID.randomUUID());
		return (id != null) ? id : 0;
	}

	private UUID provider() {
		return this.jdbc.queryForObject("INSERT INTO auth_providers (name, issuer, client_id) VALUES (?, ?, 'oea') "
				+ "RETURNING id", UUID.class, "Provider " + UUID.randomUUID(),
				"https://" + UUID.randomUUID() + ".example.org/test");
	}

	private UUID mapping(String role, boolean active) {
		return this.jdbc.queryForObject("""
				INSERT INTO idp_group_mappings (auth_provider_id, issuer, group_identifier, role_id, active,
				                                created_by_person_id)
				SELECT id, issuer, ?, ?, ?, ? FROM auth_providers WHERE id = ? RETURNING id""", UUID.class,
				UUID.randomUUID().toString(), role, active, this.fixture.personId(this.max), provider());
	}

	private UUID property(String role) {
		UUID property = this.jdbc.queryForObject("INSERT INTO property_definitions (name, sql_column_name, data_type) "
				+ "VALUES (?, ?, 'string') RETURNING id", UUID.class, "Classification " + UUID.randomUUID(),
				"c_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
		// read and write role of the same property: one use
		for (String access : List.of("read", "write")) {
			this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?, ?, ?)",
					property, role, access);
		}
		return property;
	}

	private void exempt(String role) {
		this.jdbc.update("UPDATE system_settings SET second_factor_exempt_roles = ARRAY[?]", role);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-authorization-role-change").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
