package io.oea.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.infrastructure.secrets.KeyRing;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
 * Spec diagram/collaboration-session, requirement "Offline key" (US-164; design D3 of us-164-offline-diagram-editing):
 * every scenario of the requirement, through the filters of the application.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OfflineKeyTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String URI = "/api/v1/me/offline-key";

	private static Path former;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
		// the shared key is the former one of the rotated instance, a new file is the current one
		former = Path.of(OeaTestKeys.sharedKeyFile());
		registry.add("oea.security.kek.current", () -> {
			Path current = OeaTestKeys.newKeyFile();
			return current.toString();
		});
		registry.add("oea.security.kek.previous[0]", former::toString);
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

	@BeforeEach
	void fixtures() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
	}

	private MvcTestResult get(TestSession session, String query) {
		var request = this.mvc.get().uri(URI + query);
		if (session != null) {
			request = request.cookie(new Cookie(SessionCookie.NAME, session.token()));
		}
		return request.exchange();
	}

	private static JsonNode body(MvcTestResult result) {
		try {
			return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private TestSession editor() {
		return this.principals.personWithIdpRole("enterprise-architect");
	}

	/** A second session of the person, as after a new login. */
	private TestSession loginAgain(TestSession session) throws Exception {
		byte[] bytes = new byte[32];
		new SecureRandom().nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		try {
			byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
			UUID id = this.jdbc.queryForObject("""
					INSERT INTO sessions (token_hash, person_id, client_type, auth_method, auth_provider_id,
					    second_factor_verified, authenticated_at, last_activity_at, absolute_expires_at,
					    idp_claims_evaluated_at, idp_groups_claim_status, idp_group_identifiers)
					SELECT ?, person_id, client_type, auth_method, auth_provider_id, second_factor_verified, now(), now(),
					    absolute_expires_at, idp_claims_evaluated_at, idp_groups_claim_status, idp_group_identifiers
					FROM sessions WHERE id = ? RETURNING id""", UUID.class, hash, session.sessionId());
			this.jdbc.update("""
					INSERT INTO session_idp_roles (session_id, idp_group_mapping_id, role_id)
					SELECT ?, idp_group_mapping_id, role_id FROM session_idp_roles WHERE session_id = ?""", id,
					session.sessionId());
			return new TestSession(token, Sessions.csrfToken(token), id);
		}
		catch (java.security.NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@Test
	void theSamePersonGetsTheSameKeyAfterANewLoginAndItIsNotCached() throws Exception {
		TestSession first = editor();
		MvcTestResult one = get(first, "");
		assertThat(one).hasStatus(HttpStatus.OK);
		assertThat(one.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		TestSession second = loginAgain(first);
		MvcTestResult two = get(second, "");
		assertThat(two).hasStatus(HttpStatus.OK);
		assertThat(two.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(body(two).path("key").asString()).isEqualTo(body(one).path("key").asString());
		assertThat(body(two).path("keyId").asString()).isEqualTo(body(one).path("keyId").asString());
		byte[] key = Base64.getUrlDecoder().decode(body(one).path("key").asString());
		assertThat(key).hasSize(32);
		assertThat(body(one).path("key").asString()).matches("[A-Za-z0-9_-]{43}");
	}

	@Test
	void twoPersonsGetDifferentKeys() {
		assertThat(body(get(editor(), "")).path("key").asString()).isNotEqualTo(body(get(editor(), "")).path("key").asString());
	}

	@Test
	void theFormerKeyIdGivesTheKeyOfTheFormerKekAndAnUnknownOneIs404() {
		TestSession franz = editor();
		JsonNode current = body(get(franz, ""));
		String formerId = KeyRing.keyId(KeyRing.readKey(former));
		MvcTestResult old = get(franz, "?keyId=" + formerId);
		assertThat(old).hasStatus(HttpStatus.OK);
		assertThat(body(old).path("keyId").asString()).isEqualTo(formerId);
		assertThat(body(old).path("key").asString()).isNotEqualTo(current.path("key").asString());
		assertThat(get(franz, "?keyId=" + "0".repeat(16))).hasStatus(HttpStatus.NOT_FOUND);
		// the current key by its ID is the default one
		assertThat(body(get(franz, "?keyId=" + current.path("keyId").asString())).path("key").asString())
			.isEqualTo(current.path("key").asString());
	}

	@ParameterizedTest
	@ValueSource(strings = { "0123456789abcde", "0123456789abcdef0", "0123456789abcdeg", "0123456789ABCDEF", "" })
	void aKeyIdThatIsNotSixteenLowercaseHexDigitsIs400(String keyId) {
		assertThat(get(editor(), "?keyId=" + keyId)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void aKeyIdOfSixteenHexDigitsIsAccepted() {
		TestSession franz = editor();
		String id = body(get(franz, "")).path("keyId").asString();
		assertThat(id).matches("[0-9a-f]{16}");
		assertThat(get(franz, "?keyId=" + id)).hasStatus(HttpStatus.OK);
	}

	@Test
	void aPersonWithoutEntityWriteAndSolutionWriteGets403() {
		assertThat(get(this.principals.personWithIdpRole("viewer"), "")).hasStatus(HttpStatus.FORBIDDEN);
	}

	/** A role that grants only the given permissions (US-169: solution:write without entity:write). */
	private TestSession personWithRoleOf(String roleId, String... permissions) {
		this.jdbc.update("INSERT INTO authorization_roles (id, name, is_builtin) VALUES (?, ?, false)", roleId, roleId);
		for (String permission : permissions) {
			this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?)", roleId, permission);
		}
		return this.principals.personWithIdpRole(roleId);
	}

	@Test
	void solutionWriteWithoutEntityWriteGets200() {
		TestSession michael = personWithRoleOf("solution-only", "entity:read", "solution:write");
		assertThat(get(michael, "")).hasStatus(HttpStatus.OK);
	}

	@Test
	void entityWriteWithoutSolutionWriteGets200() {
		TestSession diagrams = personWithRoleOf("entity-only", "entity:read", "entity:write");
		assertThat(get(diagrams, "")).hasStatus(HttpStatus.OK);
	}

	@Test
	void aRoleWithOtherWritePermissionsOnlyGets403() {
		TestSession other = personWithRoleOf("catalog-only", "entity:read", "solution-metamodel:write");
		assertThat(get(other, "")).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void theKeyIsTheSameForBothPermissions() {
		TestSession person = personWithRoleOf("solution-only-2", "entity:read", "solution:write");
		JsonNode first = body(get(person, ""));
		// the same person now also holds entity:write: the key is bound to the person, not to the permission
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES ('solution-only-2', 'entity:write')");
		JsonNode second = body(get(person, ""));
		assertThat(second.path("key").asString()).isEqualTo(first.path("key").asString());
		assertThat(second.path("keyId").asString()).isEqualTo(first.path("keyId").asString());
	}

	@Test
	void theLocalSystemAdminAccountGets403() {
		assertThat(get(this.principals.systemAdmin(), "")).hasStatus(HttpStatus.FORBIDDEN);
	}

	/** A service account cannot hold a role with entity:write (SoD-4); the operations of the own account refuse it anyway. */
	@Test
	void aServiceAccountGets403() throws Exception {
		TestSession admin = this.principals.personWithIdpRole("system-admin");
		this.jdbc.update("UPDATE sessions SET authenticated_at = now() WHERE id = ?", admin.sessionId());
		MvcTestResult created = this.mvc.post()
			.uri("/api/v1/admin/service-accounts")
			.cookie(new Cookie(SessionCookie.NAME, admin.token()))
			.header(CsrfOriginFilter.HEADER, admin.csrfToken())
			.contentType("application/json")
			.content("{\"name\":\"offline-" + UUID.randomUUID().toString().substring(0, 8)
					+ "\",\"roles\":[\"viewer\"]}")
			.exchange();
		assertThat(created).as(created.getResponse().getContentAsString()).hasStatus(HttpStatus.CREATED);
		JsonNode account = body(created);
		String basic = "Basic " + Base64.getEncoder()
			.encodeToString((account.path("id").asString() + ":" + account.path("clientSecret").asString())
				.getBytes(StandardCharsets.UTF_8));
		MvcTestResult token = this.mvc.post()
			.uri("/api/v1/oauth2/token")
			.header("Authorization", basic)
			.contentType("application/x-www-form-urlencoded")
			.content("grant_type=client_credentials")
			.exchange();
		assertThat(token).hasStatus(HttpStatus.OK);
		String bearer = body(token).path("access_token").asString();
		assertThat(this.mvc.get().uri(URI).header("Authorization", "Bearer " + bearer).exchange())
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void aRequestWithoutASessionGets401() {
		assertThat(get(null, "")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

}
