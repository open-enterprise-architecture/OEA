package io.oea.steps.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.steps.diagram.CollaborationPresenceSteps;
import io.oea.testsupport.auth.OidcTestInstance;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Steps for features/platform/presence.feature (us-168-presence-and-concurrent-editing): real WebSocket clients on
 * the presence of an entity, against the instance of the collaboration features. Kurt is `dev-architect`, Michael
 * `dev-viewer`, Franz `dev-analyst`.
 */
public class PresenceSteps {

	private static final Map<String, String> USERS = Map.of("Kurt", "dev-architect", "Michael", "dev-viewer", "Franz",
			"dev-analyst");

	private static final Duration WITHIN = Duration.ofSeconds(5);

	private OidcTestInstance instance;

	private int entity;

	private UUID cost;

	private String path;

	private final Map<String, CollaborationClient> clients = new LinkedHashMap<>();

	private final Map<String, JsonNode> welcomes = new LinkedHashMap<>();

	@After
	public void closeClients() {
		this.clients.values().forEach(CollaborationClient::close);
	}

	@Given("an entity with the property {string} that only enterprise architects may read")
	public void entity(String property) throws Exception {
		this.instance = CollaborationPresenceSteps.shared();
		String suffix = UUID.randomUUID().toString().replace("-", "");
		this.entity = Integer.parseInt(this.instance.single("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT (SELECT id FROM metatypes WHERE is_connection = false LIMIT 1), 'Presence %s', min(id) FROM persons
				RETURNING id""".formatted(suffix.substring(0, 8))));
		this.path = "/entities/" + this.entity + "/presence";
		this.cost = UUID.fromString(this.instance.single("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES ('%s %s', 'p_%s', 'string', 'role-restricted') RETURNING id""".formatted(property,
				suffix.substring(0, 8), suffix.substring(0, 20))));
		this.instance.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES ('"
				+ this.cost + "', 'enterprise-architect', 'read')");
	}

	@Given("the entity is shown in the state of a solution")
	public void inSolution() throws Exception {
		String solution = this.instance.single("""
				INSERT INTO solutions (id, name, owner_id, created_by)
				SELECT gen_random_uuid(), 'Presence ' || gen_random_uuid(), min(id), min(id) FROM persons RETURNING id""");
		this.path = "/solutions/" + solution + "/entities/" + this.entity + "/presence";
	}

	private CollaborationClient open(String name) {
		String token = this.instance.login(USERS.get(name)).sessionToken();
		int port = URI.create(this.instance.url()).getPort();
		CollaborationClient client = CollaborationClient.connect(Options
			.ofPath(port, this.path, token, "oea.presence.v1"));
		this.clients.put(name, client);
		this.welcomes.put(name, client.next("welcome"));
		return client;
	}

	@Given("Kurt has the entity open")
	public void kurtOpens() {
		open("Kurt");
	}

	@Given("Kurt and Michael have the entity open")
	public void kurtAndMichael() {
		open("Kurt");
		open("Michael");
		this.clients.get("Kurt").next("joined");
	}

	@Given("Kurt, Michael and Franz have the entity open")
	public void threeOpen() {
		kurtAndMichael();
		open("Franz");
		this.clients.get("Kurt").next("joined");
		this.clients.get("Michael").next("joined");
	}

	@When("Michael opens the entity")
	public void michaelOpens() {
		open("Michael");
	}

	@Then("Kurt and Michael see each other with their names and the colours stay the same")
	public void seeEachOther() {
		JsonNode joined = this.clients.get("Kurt").next("joined").path("participant");
		assertThat(joined.path("displayName").asString()).isEqualTo("dev-viewer");
		assertThat(joined.path("colour").asInt())
			.isEqualTo(this.welcomes.get("Michael").path("self").path("colour").asInt());
		JsonNode kurt = this.welcomes.get("Michael").path("participants").get(0);
		assertThat(kurt.path("displayName").asString()).isEqualTo("dev-architect");
		assertThat(kurt.path("colour").asInt()).isEqualTo(this.welcomes.get("Kurt").path("self").path("colour").asInt());
	}

	@When("Michael closes the entity")
	public void michaelCloses() {
		this.clients.get("Michael").close();
	}

	@When("the connection of Michael is lost")
	public void michaelLost() {
		this.clients.get("Michael").abort();
	}

	@Then("within 5 seconds Kurt no longer sees Michael")
	public void kurtSeesNoMichael() {
		String id = this.welcomes.get("Michael").path("self").path("participantId").asString();
		long end = System.nanoTime() + WITHIN.toNanos();
		while (System.nanoTime() < end) {
			JsonNode message = this.clients.get("Kurt").next(Duration.ofMillis(200));
			if (message != null && "left".equals(message.path("type").asString())
					&& id.equals(message.path("participantId").asString())) {
				return;
			}
		}
		throw new AssertionError("Michael did not leave within 5 seconds");
	}

	@When("Kurt places the cursor in the field {string}")
	public void focus(String field) {
		String name = "Cost".equals(field) ? "value:" + this.cost : field.toLowerCase(java.util.Locale.ROOT);
		this.clients.get("Kurt").send("{\"type\":\"focus\",\"field\":\"" + name + "\"}");
	}

	@Then("Michael sees the field {string} marked with the name of Kurt")
	public void markerSeen(String field) {
		JsonNode focus = this.clients.get("Michael").next("focus");
		assertThat(focus).isNotNull();
		assertThat(focus.path("field").asString()).isEqualTo(field.toLowerCase(java.util.Locale.ROOT));
	}

	@Then("Michael and Franz see no marker of the field {string}")
	public void noMarker(String field) {
		for (String name : new String[] { "Michael", "Franz" }) {
			CollaborationClient client = this.clients.get(name);
			JsonNode message;
			while ((message = client.next(Duration.ofMillis(500))) != null) {
				assertThat(message.toString()).as(name + " got " + message).doesNotContain("value:");
			}
		}
	}

	@When("the session of Michael on the entity is revoked")
	public void revoke() throws Exception {
		this.instance.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE person_id = (SELECT id FROM persons WHERE name = 'dev-viewer') AND revoked_at IS NULL");
		CollaborationPresenceSteps.forget("Michael");
	}

	@Then("within 5 seconds the connection of Michael is closed with {int}")
	public void closedWith(int code) {
		assertThat(this.clients.get("Michael").awaitClose(WITHIN)).isEqualTo(code);
	}

	@Then("the database and the audit trail hold nothing about the presence or the focus")
	public void nothingStored() throws Exception {
		assertThat(this.instance.single("""
				SELECT count(*) FROM audit.events WHERE strpos(details::text, 'focus') > 0
				OR strpos(details::text, 'presence') > 0 OR strpos(event_type, 'presence') > 0"""))
			.isEqualTo("0");
		assertThat(this.instance.single("""
				SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'
				AND (table_name ILIKE '%presence%' OR table_name ILIKE '%focus%')"""))
			.isEqualTo("0");
	}

}
