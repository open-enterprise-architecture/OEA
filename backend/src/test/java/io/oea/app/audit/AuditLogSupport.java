package io.oea.app.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Requests, sessions and people of the tests of the audit log (US-182). */
final class AuditLogSupport {

	static final String EVENTS = "/api/v1/audit/events";

	private AuditLogSupport() {
	}

	static MvcTestResult get(MockMvcTester mvc, TestSession session, String path) {
		return call(mvc, HttpMethod.GET, session, path);
	}

	static MvcTestResult call(MockMvcTester mvc, HttpMethod method, TestSession session, String path) {
		return mvc.method(method)
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.exchange();
	}

	static MvcTestResult bearer(MockMvcTester mvc, String token, String path) {
		return mvc.get().uri(path).header("Authorization", "Bearer " + token).exchange();
	}

	static JsonNode ok(MvcTestResult result) {
		assertThat(result.getResponse().getStatus()).as(() -> text(result)).isEqualTo(200);
		return json(result);
	}

	static JsonNode json(MvcTestResult result) {
		return JsonMapper.shared().readTree(text(result));
	}

	static String text(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The invalid fields of a 400 problem. */
	static java.util.List<String> invalidFields(MvcTestResult result) {
		assertThat(result).as(() -> text(result)).hasStatus(HttpStatus.BAD_REQUEST);
		java.util.List<String> fields = new java.util.ArrayList<>();
		json(result).path("invalidFields").forEach((field) -> fields.add(field.asString()));
		return fields;
	}

	static java.util.List<Long> ids(JsonNode page) {
		java.util.List<Long> ids = new java.util.ArrayList<>();
		page.path("items").forEach((item) -> ids.add(item.path("id").asLong()));
		return ids;
	}

	static long person(JdbcTemplate jdbc, String name) {
		return jdbc.queryForObject("""
				INSERT INTO persons (name, email, status) VALUES (?, ?, 'active') RETURNING id""", Long.class, name,
				"p-" + UUID.randomUUID() + "@example.org");
	}

	static long personOf(JdbcTemplate jdbc, TestSession session) {
		return jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, session.sessionId());
	}

	static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	/** Another session of the person of the session, with the same roles. */
	static TestSession anotherSession(JdbcTemplate jdbc, TestSession session) {
		byte[] bytes = new byte[32];
		new SecureRandom().nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		UUID id = jdbc.queryForObject("""
				INSERT INTO sessions (token_hash, person_id, client_type, auth_method, auth_provider_id,
				    second_factor_verified, authenticated_at, last_activity_at, absolute_expires_at,
				    idp_claims_evaluated_at, idp_groups_claim_status, idp_group_identifiers)
				SELECT ?, person_id, client_type, auth_method, auth_provider_id, second_factor_verified,
				       authenticated_at, last_activity_at, absolute_expires_at, idp_claims_evaluated_at,
				       idp_groups_claim_status, idp_group_identifiers
				FROM sessions WHERE id = ? RETURNING id""", UUID.class, sha256(token), session.sessionId());
		jdbc.update("""
				INSERT INTO session_idp_roles (session_id, idp_group_mapping_id, role_id)
				SELECT ?, idp_group_mapping_id, role_id FROM session_idp_roles WHERE session_id = ?""", id,
				session.sessionId());
		return new TestSession(token, Sessions.csrfToken(token), id);
	}

	/** A service account with the role and an access token; returns the token. */
	static ServiceAccount serviceAccount(JdbcTemplate jdbc, String name, String role) {
		long person = jdbc.queryForObject("""
				INSERT INTO persons (person_type, name, status) VALUES ('service-account', ?, 'active') RETURNING id""",
				Long.class, name);
		long granter = person(jdbc, "Granter " + suffix());
		jdbc.update("""
				INSERT INTO role_assignments (person_id, role_id, granted_by_person_id) VALUES (?, ?, ?)""", person, role,
				granter);
		UUID client = UUID.randomUUID();
		UUID credential = jdbc.queryForObject("""
				INSERT INTO machine_credentials (client_id, person_id, client_secret_hash, expires_at)
				VALUES (?, ?, 'unused', now() + interval '1 year') RETURNING id""", UUID.class, client, person);
		return new ServiceAccount(person, client, credential);
	}

	/** A service account; {@link #newToken} issues a token as the token endpoint stores it. */
	record ServiceAccount(long personId, UUID clientId, UUID credentialId) {

		String newToken(JdbcTemplate jdbc) {
			String token = io.oea.app.login.AccessTokens.TOKEN_PREFIX + UUID.randomUUID();
			jdbc.update("""
					INSERT INTO access_tokens (token_hash, client_id, credential_id, issued_at, expires_at)
					VALUES (?, ?, ?, now(), now() + interval '900 seconds')""", io.oea.app.login.AccessTokens.hash(token),
					this.clientId, this.credentialId);
			return token;
		}

	}

	private static byte[] sha256(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
		}
		catch (java.security.GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
