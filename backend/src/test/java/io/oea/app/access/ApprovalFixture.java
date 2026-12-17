package io.oea.app.access;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.ifmatch.CurrentVersionFilter;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Helper of the tests of four-eyes approval (US-150): sessions of administrators, calls of the API and reads of the
 * stored state. An administrator holds {@code security-admin} (with {@code role:assign}) through an IdP group mapping
 * and logged in with a second factor; a settings administrator holds {@code system-admin} as well.
 */
final class ApprovalFixture {

	static final String APPROVALS = "/api/v1/admin/approval-requests";

	final MockMvcTester mvc;

	final JdbcTemplate jdbc;

	final TestPrincipals principals;

	ApprovalFixture(MockMvcTester mvc, JdbcTemplate jdbc, TestPrincipals principals) {
		this.mvc = mvc;
		this.jdbc = jdbc;
		this.principals = principals;
	}

	/** The setup phase has ended (ADR-042) and four-eyes approval is in the given state, without pending requests. */
	void instance(boolean approval) {
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
		this.jdbc.update("UPDATE system_settings SET privileged_assignment_approval = ?, approval_timeout_days = 7",
				approval);
	}

	TestSession administrator() {
		return this.principals.personWithIdpRole("security-admin");
	}

	TestSession settingsAdministrator() {
		return this.principals.personWithIdpRoles("security-admin", "system-admin");
	}

	long personId(TestSession session) {
		Long id = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, session.sessionId());
		return (id != null) ? id : 0;
	}

	MvcTestResult call(HttpMethod method, String uri, TestSession session, String body, String ifMatch) {
		MockMvcTester.MockMvcRequestBuilder builder = this.mvc.method(method).uri(uri);
		if (session != null) {
			builder = builder.cookie(new Cookie(SessionCookie.NAME, session.token()))
				.header(CsrfOriginFilter.HEADER, session.csrfToken());
		}
		if (ifMatch != null) {
			builder = builder.header("If-Match", ifMatch);
		}
		if (body != null) {
			builder = builder.contentType("application/json").content(body);
		}
		return builder.exchange();
	}

	/** A write exactly as sent: the version filter of the tests adds no {@code If-Match}. */
	MvcTestResult callWithoutVersionFilter(HttpMethod method, String uri, TestSession session, String body) {
		return this.mvc.method(method)
			.uri(uri)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.header(CurrentVersionFilter.WITHOUT_FILTER, "true")
			.contentType("application/json")
			.content(body)
			.exchange();
	}

	MvcTestResult get(String uri, TestSession session) {
		return call(HttpMethod.GET, uri, session, null, null);
	}

	MvcTestResult post(String uri, TestSession session, String body) {
		return call(HttpMethod.POST, uri, session, body, null);
	}

	MvcTestResult assign(TestSession session, long personId, String body) {
		return post("/api/v1/admin/persons/" + personId + "/role-assignments", session, body);
	}

	/** Requests a role for a person and returns the request ID of the {@code 202}. */
	String request(TestSession session, long personId, String roleId) {
		MvcTestResult result = assign(session, personId, "{\"roleId\":\"" + roleId + "\"}");
		assertThat(result).hasStatus(HttpStatus.ACCEPTED);
		return body(result).path("id").asString();
	}

	MvcTestResult approve(TestSession session, String requestId, String body) {
		return post(APPROVALS + "/" + requestId + "/approve", session, body);
	}

	MvcTestResult reject(TestSession session, String requestId, String reason) {
		return post(APPROVALS + "/" + requestId + "/reject", session, "{\"reason\":\"" + reason + "\"}");
	}

	MvcTestResult me(TestSession session) {
		return get("/api/v1/me", session);
	}

	/** A person without roles and a session of the person. */
	TestSession person() {
		return this.principals.personWithoutRole();
	}

	String status(String requestId) {
		return this.jdbc.queryForObject("SELECT status FROM approval_requests WHERE id = ?::uuid", String.class, requestId);
	}

	int audit(String eventType, String targetId) {
		return count("SELECT count(*) FROM audit.events WHERE event_type = '" + eventType + "' AND target_id = '"
				+ targetId + "'");
	}

	int count(String sql) {
		Integer count = this.jdbc.queryForObject(sql, Integer.class);
		return (count != null) ? count : 0;
	}

	int notifications(long personId, String kind) {
		return count("SELECT count(*) FROM notifications WHERE person_id = " + personId + " AND kind = '" + kind + "'");
	}

	static String uuid() {
		return UUID.randomUUID().toString();
	}

	static String text(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	static JsonNode body(MvcTestResult result) {
		try {
			return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

}
