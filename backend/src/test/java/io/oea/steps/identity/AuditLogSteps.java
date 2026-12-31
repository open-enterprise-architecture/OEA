package io.oea.steps.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Steps for features/audit/audit-log.feature (us-182-read-audit-log); the instance, the people and their sessions come
 * from {@link LocalLoginSteps} and {@link RoleAssignmentSteps} of the same scenario. Events are written with SQL (a
 * chosen time and actor) or through the audit writer of the instance (changes of properties, encrypted as the
 * application encrypts them).
 */
public class AuditLogSteps {

	private static final String EVENTS = "/api/v1/audit/events";

	private static final String COOKIE = "__Host-OEA_SESSION";

	private final LocalLoginSteps instance;

	private final RoleAssignmentSteps persons;

	/** Sessions started by "logs in again", by person. */
	private final Map<String, String> newSessions = new HashMap<>();

	private final Map<String, String> properties = new HashMap<>();

	private HttpResponse<String> response;

	private String lastEvent;

	private String lastCursor;

	private String lastReader;

	private int nextEntity = 1000;

	public AuditLogSteps(LocalLoginSteps instance, RoleAssignmentSteps persons) {
		this.instance = instance;
		this.persons = persons;
	}

	// Events

	@Given("the audit trail contains the event {string} by {string} at {string} for the target {string} {string}")
	public void event(String type, String person, String at, String targetType, String target) throws Exception {
		boolean entity = "entity".equals(targetType);
		this.lastEvent = this.instance.single("""
				INSERT INTO audit.events (event_type, event_category, severity, outcome, source, actor_type, actor_person_id,
				    target_type, target_id, entity_name, details, occurred_at, chain_seq, hash_version, prev_hash,
				    record_hash)
				VALUES ('%s', 'change', 'info', 'success', 'API', 'person', %d, '%s', '%s', %s, %s, TIMESTAMPTZ '%s', 0, 0,
				    ''::bytea, ''::bytea) RETURNING id::text""".formatted(type, this.persons.personId(person), targetType,
				target, entity ? "'" + target + "'" : "NULL",
				entity ? "NULL" : "'{\"name\": \"" + target + "\"}'::jsonb", at));
	}

	@Given("the audit trail contains the event {string} by {string} at {string} with the outcome {string} and the severity {string}")
	public void eventWithOutcome(String type, String person, String at, String outcome, String severity)
			throws Exception {
		this.lastEvent = this.instance.single("""
				INSERT INTO audit.events (event_type, event_category, severity, outcome, source, actor_type, actor_person_id,
				    occurred_at, chain_seq, hash_version, prev_hash, record_hash)
				VALUES ('%s', 'security', '%s', '%s', 'API', 'person', %d, TIMESTAMPTZ '%s', 0, 0, ''::bytea, ''::bytea)
				RETURNING id::text""".formatted(type, severity, outcome, this.persons.personId(person), at));
	}

	@Given("the audit trail contains the login of {string} from the IP address {string}")
	public void login(String person, String address) throws Exception {
		this.lastEvent = this.instance.single("""
				INSERT INTO audit.events (event_type, event_category, severity, outcome, source, source_ip, actor_type,
				    actor_person_id, details, occurred_at, chain_seq, hash_version, prev_hash, record_hash)
				VALUES ('auth.login', 'security', 'info', 'success', 'API', '%s'::inet, 'person', %d,
				    '{"method": "password"}'::jsonb, TIMESTAMPTZ '2026-03-01T10:00:00Z', 0, 0, ''::bytea, ''::bytea)
				RETURNING id::text""".formatted(address, this.persons.personId(person)));
	}

	@Given("the person {string} is renamed to {string}")
	public void rename(String person, String name) throws Exception {
		this.instance.superuser("UPDATE persons SET name = '" + name + "' WHERE id = " + this.persons.personId(person));
	}

	@Given("the public property {string} exists")
	public void publicProperty(String name) throws Exception {
		property(name, "public", null);
	}

	@Given("the property {string} is restricted to the role {string}")
	public void restricted(String name, String role) throws Exception {
		property(name, "role-restricted", role);
	}

	@Given("the property {string} is restricted afterwards to the role {string}")
	public void restrictedAfterwards(String name, String role) throws Exception {
		this.instance.superuser("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = '"
				+ this.properties.get(name) + "'; INSERT INTO property_visibility_roles (property_def_id, role_id, access) "
				+ "VALUES ('" + this.properties.get(name) + "', '" + role + "', 'read')");
	}

	@Given("the role {string} overrides the visibility of properties")
	public void override(String role) throws Exception {
		this.instance.superuser("UPDATE authorization_roles SET overrides_property_visibility = true WHERE id = '" + role
				+ "'");
	}

	@Given("{string} changed the property {string} of {string} from {string} to {string}")
	public void changed(String person, String property, String entity, String oldValue, String newValue) {
		AuditWriter writer = this.instance.application().getBean(AuditWriter.class);
		int entityId = this.nextEntity++;
		this.lastEvent = Long.toString(writer.append(
				new AuditEvent("entity.updated", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
						AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API,
						new AuditEvent.Actor("person", this.persons.personId(person), null), "entity",
						Integer.toString(entityId), Map.of()),
				new AuditEvent.EntityTarget(entityId, entity), AuditEvent.Agent.NONE,
				List.of(new AuditEvent.Change(UUID.fromString(this.properties.get(property)), property, false,
						oldValue, newValue)))
			.id());
	}

	// Reading

	@When("{string} opens the audit log")
	public void open(String person) throws Exception {
		read(person, EVENTS);
	}

	@When("{string} opens the audit log with the filter {string}")
	public void openFiltered(String person, String query) throws Exception {
		read(person, EVENTS + "?" + resolve(query));
		this.lastCursor = null;
		if (this.response.statusCode() == 200) {
			JsonNode cursor = body().path("nextCursor");
			this.lastCursor = cursor.isString() ? cursor.asString() : null;
		}
		this.lastQuery = resolve(query);
	}

	private String lastQuery;

	@When("{string} loads the next page")
	public void nextPage(String person) throws Exception {
		assertThat(this.lastCursor).as("a cursor of the first page").isNotNull();
		read(person, EVENTS + "?" + this.lastQuery + "&cursor=" + this.lastCursor);
	}

	@When("{string} sends the cursor of this page together with the filter {string}")
	public void foreignCursor(String person, String query) throws Exception {
		assertThat(this.lastCursor).as("a cursor of the first page").isNotNull();
		read(person, EVENTS + "?" + this.lastQuery + "&" + query + "&cursor=" + this.lastCursor);
	}

	@When("{string} opens the last event")
	public void openLast(String person) throws Exception {
		read(person, EVENTS + "/" + this.lastEvent + "/changes");
	}

	@When("{string} opens the event {int}")
	public void openEvent(String person, int id) throws Exception {
		read(person, EVENTS + "/" + id + "/changes");
	}

	@When("{string} searches the audit actors for {string}")
	public void search(String person, String text) throws Exception {
		read(person, "/api/v1/audit/actors?q=" + text);
	}

	@When("{string} calls {word} on the last event")
	public void change(String person, String method) throws Exception {
		String token = token(person);
		this.response = this.instance.send(HttpRequest.newBuilder(this.instance.uri(EVENTS + "/" + this.lastEvent + "/changes"))
			.header("Cookie", COOKIE + "=" + token)
			.header("X-XSRF-TOKEN", Sessions.csrfToken(token))
			.method(method, HttpRequest.BodyPublishers.noBody()));
	}

	@When("{string} logs in again")
	public void again(String person) throws Exception {
		String token = UUID.randomUUID().toString() + UUID.randomUUID();
		this.instance.superuser("""
				INSERT INTO sessions (token_hash, person_id, client_type, auth_method, second_factor_verified,
				                      authenticated_at, last_activity_at, absolute_expires_at)
				VALUES (sha256(convert_to('%s', 'UTF8')), %d, 'web-portal', 'password', true, now(), now(),
				        now() + interval '12 hours')""".formatted(token, this.persons.personId(person)));
		this.newSessions.put(person, token);
	}

	// Results

	@Then("the audit log lists {string} above {string}")
	public void above(String first, String second) {
		List<String> types = types();
		assertThat(types).contains(first, second);
		assertThat(types.indexOf(first)).isLessThan(types.indexOf(second));
	}

	@Then("the audit log lists the event {string} with the actor {string}, the target {string} and the outcome {string}")
	public void listed(String type, String actor, String target, String outcome) {
		JsonNode item = item(type);
		assertThat(item.path("actorDisplayName").asString()).isEqualTo(actor);
		assertThat(item.path("targetName").asString()).isEqualTo(target);
		assertThat(item.path("outcome").asString()).isEqualTo(outcome);
		assertThat(item.path("occurredAt").asString()).isNotBlank();
	}

	@Then("no item of the audit log contains {string} or the details")
	public void noAddress(String address) {
		assertThat(this.response.body()).doesNotContain(address).doesNotContain("password");
		body().path("items").forEach((item) -> assertThat(item.has("details") || item.has("sourceIp")).isFalse());
	}

	@Then("the audit log lists the targets {string} on this page")
	public void targets(String targets) {
		List<String> names = new ArrayList<>();
		body().path("items").forEach((item) -> names.add(item.path("targetName").asString()));
		assertThat(names).containsExactly(targets.split(","));
	}

	@Then("the newer event {string} is not listed on this page")
	public void notListed(String target) {
		assertThat(this.response.body()).doesNotContain("\"" + target + "\"");
	}

	@Then("only the events {string} are listed")
	public void only(String types) {
		assertThat(types()).containsExactly(types.split(","));
	}

	@Then("the audit log answers {int}")
	public void answers(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the audit log answers {int} and names {string}")
	public void answersNaming(int status, String field) {
		answers(status);
		List<String> fields = new ArrayList<>();
		body().path("invalidFields").forEach((value) -> fields.add(value.asString()));
		assertThat(fields).containsExactly(field);
	}

	@Then("the offered actors are {string} and no e-mail address is returned")
	public void actors(String names) {
		assertThat(this.response.statusCode()).isEqualTo(200);
		List<String> found = new ArrayList<>();
		body().forEach((actor) -> found.add(actor.path("name").asString()));
		assertThat(found).containsExactly(names.split(","));
		assertThat(this.response.body()).doesNotContain("@").doesNotContain("email");
	}

	@Then("the change {string} shows the old value {string} and the new value {string}")
	public void values(String property, String oldValue, String newValue) {
		JsonNode change = change(property);
		assertThat(change.path("oldValue").asString()).isEqualTo(oldValue);
		assertThat(change.path("newValue").asString()).isEqualTo(newValue);
		assertThat(change.path("redacted").asBoolean()).isFalse();
	}

	@Then("the change {string} is shown as restricted without values")
	public void restrictedChange(String property) {
		JsonNode change = change(property);
		assertThat(change.path("redacted").asBoolean()).isTrue();
		assertThat(change.path("oldValue").isNull()).isTrue();
		assertThat(change.path("newValue").isNull()).isTrue();
		assertThat(this.response.body()).doesNotContain("\"100\"").doesNotContain("\"120\"").doesNotContain("SAP SE");
	}

	@Then("{string} holds only the permission {string}")
	public void onlyPermission(String person, String permission) throws Exception {
		String token = token(person);
		HttpResponse<String> me = this.instance
			.send(HttpRequest.newBuilder(this.instance.uri("/api/v1/me")).header("Cookie", COOKIE + "=" + token));
		JsonNode permissions = JsonMapper.shared().readTree(me.body()).path("permissions");
		assertThat(permissions).hasSize(1);
		assertThat(permissions.toString()).contains(permission);
	}

	@Then("the details of the event show the IP address {string}")
	public void address(String address) {
		assertThat(body().path("sourceIp").asString()).isEqualTo(address);
		assertThat(body().path("details").path("method").asString()).isEqualTo("password");
	}

	@Then("the override audit names the property {string} and the channel {string}")
	public void overrideAudit(String property, String channel) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM audit.events WHERE event_type = 'property-override-access'"
				+ " AND target_type = 'audit-event' AND target_id = '" + this.lastEvent + "' AND details ->> 'channel' = '"
				+ channel + "' AND details::text LIKE '%" + property + "%'")).isEqualTo("1");
	}

	@Then("the audit trail contains {int} events {string} by {string}")
	public void byPerson(int count, String type, String person) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM audit.events WHERE event_type = '" + type
				+ "' AND actor_person_id = " + this.persons.personId(person))).isEqualTo(Integer.toString(count));
	}

	@Then("the event {string} still exists")
	public void exists(String type) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM audit.events WHERE id = " + this.lastEvent
				+ " AND event_type = '" + type + "'")).isEqualTo("1");
	}

	// helpers

	private void property(String name, String mode, String role) throws Exception {
		String id = this.instance.single("INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode) "
				+ "VALUES ('" + name + "', 'c_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
				+ "', 'string', '" + mode + "') RETURNING id::text");
		this.properties.put(name, id);
		if (role != null) {
			this.instance.superuser("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES ('" + id
					+ "', '" + role + "', 'read')");
		}
	}

	private void read(String person, String path) throws Exception {
		this.lastReader = person;
		this.response = this.instance
			.send(HttpRequest.newBuilder(this.instance.uri(path)).header("Cookie", COOKIE + "=" + token(person)));
	}

	private String token(String person) {
		return this.newSessions.containsKey(person) ? this.newSessions.get(person) : this.persons.sessionToken(person);
	}

	private String resolve(String query) {
		Matcher matcher = Pattern.compile("\\{([^}]+)}").matcher(query);
		StringBuilder resolved = new StringBuilder();
		while (matcher.find()) {
			matcher.appendReplacement(resolved, Long.toString(this.persons.personId(matcher.group(1))));
		}
		matcher.appendTail(resolved);
		return resolved.toString();
	}

	private JsonNode body() {
		return JsonMapper.shared().readTree(this.response.body());
	}

	private List<String> types() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		List<String> types = new ArrayList<>();
		body().path("items").forEach((item) -> types.add(item.path("eventType").asString()));
		return types;
	}

	private JsonNode item(String type) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		for (JsonNode item : body().path("items")) {
			if (type.equals(item.path("eventType").asString())) {
				return item;
			}
		}
		throw new AssertionError("no event " + type + " in " + this.response.body());
	}

	private JsonNode change(String property) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		for (JsonNode change : body().path("changes")) {
			if (property.equals(change.path("propertyName").asString())) {
				return change;
			}
		}
		throw new AssertionError("no change " + property + " in " + this.response.body());
	}

}
