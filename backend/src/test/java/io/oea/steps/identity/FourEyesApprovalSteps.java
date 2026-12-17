package io.oea.steps.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.app.access.ApprovalRequests;
import io.oea.app.notification.Notifications;
import io.oea.app.security.Sessions;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Steps for features/identity/four-eyes-approval.feature and notifications.feature; the persons, their sessions and the
 * instance come from {@link RoleAssignmentSteps} and {@link LocalLoginSteps} of the same scenario.
 */
public class FourEyesApprovalSteps {

	private final LocalLoginSteps instance;

	private final RoleAssignmentSteps people;

	/** Request IDs by assignee and role. */
	private final Map<String, String> requests = new HashMap<>();

	public FourEyesApprovalSteps(LocalLoginSteps instance, RoleAssignmentSteps people) {
		this.instance = instance;
		this.people = people;
	}

	@Given("no notifications exist")
	public void noNotifications() throws Exception {
		this.instance.superuser("DELETE FROM notifications");
	}

	@Given("{string} has a session with a second factor now")
	public void secondFactor(String name) throws Exception {
		this.instance.superuser("UPDATE sessions SET second_factor_verified = true WHERE person_id = " + this.people.personId(name));
	}

	@Given("four-eyes approval is on")
	public void approvalOn() throws Exception {
		this.instance.superuser("UPDATE system_settings SET privileged_assignment_approval = true");
	}

	@Given("four-eyes approval is off")
	public void approvalOff() throws Exception {
		this.instance.superuser("UPDATE system_settings SET privileged_assignment_approval = false");
	}

	@When("{string} requests {string} for {string}")
	@Given("{string} has requested {string} for {string}")
	public void requests(String actor, String role, String assignee) throws Exception {
		this.instance.response = call(actor, "POST", "/api/v1/admin/persons/" + this.people.personId(assignee)
				+ "/role-assignments", "{\"roleId\":\"" + role + "\"}", null);
		if (this.instance.response.statusCode() == 202) {
			this.requests.put(assignee + "/" + role, LocalLoginSteps.json(this.instance.response).path("id").asString());
		}
	}

	@When("{string} assigns {string} to {string} with approval on")
	public void assigns(String actor, String role, String assignee) throws Exception {
		this.instance.response = call(actor, "POST", "/api/v1/admin/persons/" + this.people.personId(assignee)
				+ "/role-assignments", "{\"roleId\":\"" + role + "\"}", null);
	}

	@When("{string} approves the request of {string} for {string}")
	public void approves(String actor, String role, String assignee) throws Exception {
		this.instance.response = decide(actor, "approve", "{}", role, assignee);
	}

	@When("the system admin approves the request of {string} for {string}")
	public void systemAdminApproves(String role, String assignee) throws Exception {
		this.instance.response = this.instance.post("/api/v1/admin/approval-requests/" + this.requests.get(assignee + "/"
				+ role) + "/approve", "{}", true);
	}

	@When("{string} rejects the request of {string} for {string} with the reason {string}")
	public void rejects(String actor, String role, String assignee, String reason) throws Exception {
		this.instance.response = decide(actor, "reject", "{\"reason\":\"" + reason + "\"}", role, assignee);
	}

	@When("{string} rejects the request of {string} for {string} with a reason of {int} characters")
	public void rejectsWithLength(String actor, String role, String assignee, int length) throws Exception {
		this.instance.response = decide(actor, "reject", "{\"reason\":\"" + "a".repeat(length) + "\"}", role, assignee);
	}

	@When("the request of {string} for {string} is due")
	public void due(String role, String assignee) throws Exception {
		this.instance.superuser("UPDATE approval_requests SET requested_at = requested_at - interval '8 days', "
				+ "expires_at = expires_at - interval '8 days' WHERE id = '" + this.requests.get(assignee + "/" + role) + "'");
	}

	@When("the approval expiry job runs")
	public void expiryJob() {
		this.instance.bean(ApprovalRequests.class).expireDue();
	}

	@When("{string} switches four-eyes approval off")
	public void switchesOff(String actor) throws Exception {
		JsonNode setting = LocalLoginSteps.json(call(actor, "GET", "/api/v1/admin/settings/privileged-change-approval", null, null));
		HttpResponse<String> current = call(actor, "GET", "/api/v1/admin/settings/privileged-change-approval", null, null);
		String etag = current.headers().firstValue("ETag").orElseThrow();
		assertThat(setting.path("enabled").asBoolean()).isTrue();
		this.instance.response = call(actor, "PUT", "/api/v1/admin/settings/privileged-change-approval",
				"{\"enabled\":false,\"timeoutDays\":7}", etag);
	}

	@Then("the request is accepted for approval with a pending request")
	public void accepted() {
		assertThat(this.instance.response.statusCode()).as(this.instance.response.body()).isEqualTo(202);
		assertThat(LocalLoginSteps.json(this.instance.response).path("status").asString()).isEqualTo("pending");
	}

	@Then("the approval answer is {int}")
	public void answer(int status) {
		assertThat(this.instance.response.statusCode()).as(this.instance.response.body()).isEqualTo(status);
	}

	@Then("the approval answer is {int} with the reason {string}")
	public void answerWithReason(int status, String reason) {
		answer(status);
		assertThat(LocalLoginSteps.json(this.instance.response).path("reason").asString()).isEqualTo(reason);
	}

	@Then("the assignment of {string} to {string} has the status {string}")
	public void assignmentStatus(String role, String assignee, String status) throws Exception {
		assertThat(this.instance.single("SELECT status FROM role_assignments WHERE person_id = "
				+ this.people.personId(assignee) + " AND role_id = '" + role + "' ORDER BY granted_at DESC LIMIT 1"))
			.isEqualTo(status);
	}

	@Then("the request of {string} for {string} is {string}")
	public void requestStatus(String role, String assignee, String status) throws Exception {
		assertThat(this.instance.single("SELECT status FROM approval_requests WHERE id = '" + this.requests.get(assignee
				+ "/" + role) + "'")).isEqualTo(status);
	}

	@Then("the audit trail contains the event {string} with the reason {string} for the request of {string} for {string}")
	public void auditWithReason(String eventType, String reason, String role, String assignee) throws Exception {
		assertThat(this.instance.single("SELECT details ->> 'reason' FROM audit.events WHERE event_type = '" + eventType
				+ "' AND target_id = '" + this.requests.get(assignee + "/" + role) + "'")).isEqualTo(reason);
	}

	@Then("the audit trail contains the event {string} naming the withdrawal for the request of {string} for {string}")
	public void auditWithdrawn(String eventType, String role, String assignee) throws Exception {
		assertThat(this.instance.single("SELECT details ->> 'withdrawn' FROM audit.events WHERE event_type = '" + eventType
				+ "' AND target_id = '" + this.requests.get(assignee + "/" + role) + "'")).isEqualTo("true");
	}

	@Then("the audit event {string} denied with the reason {string} exists")
	public void denied(String eventType, String reason) throws Exception {
		assertThat(Integer.parseInt(this.instance.single("SELECT count(*)::text FROM audit.events WHERE event_type = '"
				+ eventType + "' AND details ->> 'reason' = '" + reason + "'"))).isPositive();
	}

	@Then("the setting change event has the cancelled count {int}")
	public void cancelledCount(int count) throws Exception {
		assertThat(this.instance.single("SELECT details ->> 'cancelledCount' FROM audit.events WHERE event_type = "
				+ "'settings.privileged-change-approval-changed' ORDER BY id DESC LIMIT 1")).isEqualTo(Integer.toString(count));
	}

	@Then("{string} has {int} notification(s) of the kind {string}")
	public void notifications(String name, int count, String kind) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM notifications WHERE person_id = "
				+ this.people.personId(name) + " AND kind = '" + kind + "'")).isEqualTo(Integer.toString(count));
	}

	@When("{string} lists the approval requests")
	public void lists(String actor) throws Exception {
		this.instance.response = call(actor, "GET", "/api/v1/admin/approval-requests", null, null);
	}

	@Then("only the pending request of {string} for {string} is listed")
	public void onlyPending(String role, String assignee) {
		JsonNode items = LocalLoginSteps.json(this.instance.response).path("items");
		assertThat(items).hasSize(1);
		assertThat(items.get(0).path("id").asString()).isEqualTo(this.requests.get(assignee + "/" + role));
	}

	// notifications.feature

	@Given("{string} has {int} notifications")
	public void hasNotifications(String name, int count) throws Exception {
		this.instance.superuser("INSERT INTO notifications (person_id, kind, created_at) SELECT "
				+ this.people.personId(name) + ", 'privileged-change', now() - (g || ' seconds')::interval "
				+ "FROM generate_series(1, " + count + ") g");
	}

	@When("{string} lists the own notifications")
	public void listsNotifications(String actor) throws Exception {
		this.instance.response = call(actor, "GET", "/api/v1/me/notifications", null, null);
	}

	@When("{string} marks {int} notifications as read")
	public void marksRead(String actor, int count) throws Exception {
		java.util.List<String> ids = new java.util.ArrayList<>();
		for (int i = 0; i < count; i++) {
			ids.add(this.instance.single("SELECT coalesce((SELECT id FROM notifications WHERE person_id = "
					+ this.people.personId(actor) + " ORDER BY id OFFSET " + i + " LIMIT 1), " + (900000 + i) + ")::text"));
		}
		this.instance.response = call(actor, "POST", "/api/v1/me/notifications/read", "{\"ids\":[" + String.join(",", ids) + "]}",
				null);
	}

	@When("{string} marks an empty list of notifications as read")
	public void marksNone(String actor) throws Exception {
		this.instance.response = call(actor, "POST", "/api/v1/me/notifications/read", "{\"ids\":[]}", null);
	}

	@Then("{int} of the notifications of {string} are unread")
	public void unread(int count, String name) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM notifications WHERE read_at IS NULL AND person_id = "
				+ this.people.personId(name))).isEqualTo(Integer.toString(count));
	}

	@Then("only notifications of {string} are listed with {int} unread")
	public void onlyOwn(String name, int unread) throws Exception {
		JsonNode body = LocalLoginSteps.json(this.instance.response);
		assertThat(body.path("unreadCount").asInt()).isEqualTo(unread);
		assertThat(body.path("items")).isNotEmpty();
		for (JsonNode item : body.path("items")) {
			assertThat(this.instance.single("SELECT person_id::text FROM notifications WHERE id = " + item.path("id").asLong()))
				.isEqualTo(Long.toString(this.people.personId(name)));
		}
	}

	@Given("a notification of {string} is {int} days old")
	public void ageing(String name, int days) throws Exception {
		this.instance.superuser("INSERT INTO notifications (person_id, kind, created_at) VALUES (" + this.people.personId(name)
				+ ", 'privileged-change', now() - interval '" + days + " days')");
	}

	@When("the daily notification cleanup runs")
	public void cleanup() {
		this.instance.bean(Notifications.class).deleteExpired();
	}

	@Then("{string} has {int} notifications left")
	public void left(String name, int count) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM notifications WHERE person_id = "
				+ this.people.personId(name))).isEqualTo(Integer.toString(count));
	}

	/** A request of the named person, with the CSRF token of the session. */
	private HttpResponse<String> call(String actor, String method, String path, String body, String ifMatch) throws Exception {
		String token = this.people.sessionToken(actor);
		HttpRequest.Builder request = HttpRequest.newBuilder(this.instance.uri(path))
			.header("Cookie", "__Host-OEA_SESSION=" + token)
			.header("X-XSRF-TOKEN", Sessions.csrfToken(token));
		if (ifMatch != null) {
			request.header("If-Match", ifMatch);
		}
		if (body != null) {
			request.header("Content-Type", "application/json");
		}
		request.method(method, (body != null) ? HttpRequest.BodyPublishers.ofString(body) : HttpRequest.BodyPublishers.noBody());
		return this.instance.send(request);
	}

	private HttpResponse<String> decide(String actor, String operation, String body, String role, String assignee)
			throws Exception {
		String id = this.requests.getOrDefault(assignee + "/" + role, UUID.randomUUID().toString());
		return call(actor, "POST", "/api/v1/admin/approval-requests/" + id + "/" + operation, body, null);
	}

}
