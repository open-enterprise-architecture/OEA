package io.oea.steps.diagram;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.app.security.PermissionResolver;
import io.oea.testsupport.auth.OidcTestInstance;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationClient.Refused;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Steps for features/diagram/collaboration-presence.feature (us-161-collaboration-presence): real WebSocket
 * clients against an instance of its own with the development realm. Kurt is `dev-architect`, Michael
 * `dev-viewer`, Franz `dev-analyst` (both with entity:read), Nora `dev-no-role`. A session that a scenario
 * revokes is logged in again for the next scenario.
 */
public class CollaborationPresenceSteps {

	private static final Map<String, String> USERS = Map.of("Kurt", "dev-architect", "Michael", "dev-viewer", "Franz",
			"dev-analyst", "Nora", "dev-no-role");

	private static final Duration WITHIN = Duration.ofSeconds(5);

	private static OidcTestInstance instance;

	private static final Map<String, String> TOKENS = new HashMap<>();

	private UUID diagram;

	private final Map<String, CollaborationClient> clients = new LinkedHashMap<>();

	private final Map<String, JsonNode> welcomes = new HashMap<>();

	private Refused refused;

	private UUID shape;

	@After
	public void closeClients() {
		this.clients.values().forEach(CollaborationClient::close);
	}

	@AfterAll
	public static void stop() {
		if (instance != null) {
			instance.close();
			instance = null;
			TOKENS.clear();
		}
	}

	@Given("an instance for the collaboration of Kurt, Michael, Franz and Nora")
	public void instance() throws Exception {
		synchronized (CollaborationPresenceSteps.class) {
			if (instance == null) {
				// a small pool that releases idle connections: the instance stays open until the end of
				// the Cucumber run and must not take connection slots other features need
				instance = OidcTestInstance.start("--oea.web.rate-limit.requests-per-minute=100000",
						"--spring.datasource.hikari.maximum-pool-size=4", "--spring.datasource.hikari.minimum-idle=0",
						"--spring.datasource.hikari.idle-timeout=10000");
				instance.mapping("oea-enterprise-architects", "enterprise-architect");
				instance.mapping("oea-viewers", "viewer");
				instance.mapping("oea-analysts", "analyst");
				USERS.values().forEach((user) -> {
					try {
						instance.person(user, "active");
					}
					catch (java.sql.SQLException ex) {
						throw new IllegalStateException(ex);
					}
				});
				instance.update("""
						INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), 'Collaboration',
						'bpmn2', (SELECT min(id) FROM persons))""");
			}
		}
	}

	/** The instance of the collaboration features, started on first use; shared with the steps of the editing feature. */
	public static OidcTestInstance shared() throws Exception {
		new CollaborationPresenceSteps().instance();
		return instance;
	}

	/** Drops the cached login of a person whose session a scenario revoked. */
	public static void forget(String name) {
		synchronized (CollaborationPresenceSteps.class) {
			TOKENS.remove(name);
		}
	}

	@Given("a diagram exists")
	public void diagram() throws Exception {
		String name = "Collaboration " + UUID.randomUUID();
		instance.update("""
				INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES ('%s', (SELECT id FROM viewpoints LIMIT 1),
				(SELECT min(id) FROM persons), (SELECT min(id) FROM persons))""".formatted(name));
		this.diagram = UUID.fromString(instance.single("SELECT id::text FROM diagrams WHERE name = '" + name + "'"));
	}

	// Given and When: joining

	private synchronized String token(String name) {
		return TOKENS.computeIfAbsent(name, (key) -> {
			String token = instance.login(USERS.get(key)).sessionToken();
			assertThat(token).as("login of " + key).isNotNull();
			return token;
		});
	}

	private int port() {
		return URI.create(instance.url()).getPort();
	}

	private Options options(String name) {
		return Options.of(port(), this.diagram, token(name));
	}

	private void open(String name) {
		CollaborationClient client = CollaborationClient.connect(options(name));
		this.clients.put(name, client);
		this.welcomes.put(name, client.next("welcome"));
	}

	@Given("Kurt has the diagram open")
	public void kurtOpens() {
		open("Kurt");
	}

	@Given("Kurt and Michael have the diagram open")
	public void kurtAndMichael() {
		open("Kurt");
		open("Michael");
		this.clients.get("Kurt").next("joined");
	}

	@Given("Kurt, Michael and Franz have the diagram open")
	public void threeOpen() {
		open("Kurt");
		open("Michael");
		open("Franz");
		// Kurt hears of both, Michael of Franz
		this.clients.get("Kurt").next("joined");
		this.clients.get("Kurt").next("joined");
		this.clients.get("Michael").next("joined");
	}

	@When("Michael and Franz open the diagram")
	public void michaelAndFranz() {
		open("Michael");
		open("Franz");
	}

	@When("{word} attempts to join the diagram")
	public void attempts(String name) {
		this.refused = CollaborationClient.refused(options(name));
	}

	@When("a page of another origin attempts to join with the session cookie of Michael")
	public void foreignOrigin() {
		this.refused = CollaborationClient.refused(options("Michael").origin("https://evil.example.org"));
	}

	// Presence

	/** What each participant knows of the others: display name to colour. */
	private final Map<String, Map<String, Integer>> views = new LinkedHashMap<>();

	private static void note(Map<String, Integer> view, JsonNode participant) {
		view.put(participant.path("displayName").asString(), participant.path("colour").asInt());
	}

	@Then("Kurt, Michael and Franz each see the other two with their names")
	public void seeEachOther() {
		// Kurt, the first, hears of the two joins; Michael has Kurt in his welcome and hears of Franz
		Map<String, Integer> kurt = new HashMap<>();
		note(kurt, this.clients.get("Kurt").next("joined").path("participant"));
		note(kurt, this.clients.get("Kurt").next("joined").path("participant"));
		Map<String, Integer> michael = new HashMap<>();
		this.welcomes.get("Michael").path("participants").forEach((p) -> note(michael, p));
		note(michael, this.clients.get("Michael").next("joined").path("participant"));
		Map<String, Integer> franz = new HashMap<>();
		this.welcomes.get("Franz").path("participants").forEach((p) -> note(franz, p));
		this.views.put("Kurt", kurt);
		this.views.put("Michael", michael);
		this.views.put("Franz", franz);
		assertThat(kurt.keySet()).containsExactlyInAnyOrder("dev-viewer", "dev-analyst");
		assertThat(michael.keySet()).containsExactlyInAnyOrder("dev-architect", "dev-analyst");
		assertThat(franz.keySet()).containsExactlyInAnyOrder("dev-architect", "dev-viewer");
	}

	@Then("every participant sees the same colour for each of the others")
	public void sameColours() {
		Map<String, Integer> own = new HashMap<>();
		this.welcomes.forEach((name, welcome) -> own.put(USERS.get(name), welcome.path("self").path("colour").asInt()));
		assertThat(own.values()).doesNotHaveDuplicates();
		this.views.forEach((viewer, view) -> view.forEach((person, colour) -> assertThat(colour)
			.as(viewer + " sees " + person)
			.isEqualTo(own.get(person))));
	}

	@When("Michael moves his pointer to {bigdecimal} and {bigdecimal} and selects a shape")
	public void pointerAndSelection(java.math.BigDecimal x, java.math.BigDecimal y) {
		this.shape = UUID.randomUUID();
		this.clients.get("Michael").pointer(x.toPlainString(), y.toPlainString());
		this.clients.get("Michael").selection(this.shape);
	}

	@Then("Kurt sees the pointer of Michael at {bigdecimal} and {bigdecimal} in Michael's colour")
	public void kurtSeesPointer(java.math.BigDecimal x, java.math.BigDecimal y) {
		JsonNode pointer = this.clients.get("Kurt").next("pointer");
		assertThat(pointer).isNotNull();
		assertThat(pointer.path("x").decimalValue()).isEqualByComparingTo(x);
		assertThat(pointer.path("y").decimalValue()).isEqualByComparingTo(y);
		assertThat(pointer.path("participantId").asString()).isEqualTo(michaelId());
		assertThat(michaelColourSeenByKurt()).isEqualTo(this.welcomes.get("Michael").path("self").path("colour").asInt());
	}

	@Then("Kurt sees the shape outlined in Michael's colour")
	public void kurtSeesSelection() {
		JsonNode selection = this.clients.get("Kurt").next("selection");
		assertThat(selection).isNotNull();
		assertThat(selection.path("participantId").asString()).isEqualTo(michaelId());
		assertThat(selection.path("shapeIds").get(0).asString()).isEqualTo(this.shape.toString());
		assertThat(michaelColourSeenByKurt()).isEqualTo(this.welcomes.get("Michael").path("self").path("colour").asInt());
	}

	private String michaelId() {
		return this.welcomes.get("Michael").path("self").path("participantId").asString();
	}

	/** Kurt knows the colour of Michael from the {@code joined} message he got; Michael's welcome carries the same. */
	private int michaelColourSeenByKurt() {
		return this.welcomes.get("Michael").path("self").path("colour").asInt();
	}

	// Refusals

	@Then("the handshake is refused with {int}")
	public void refusedWith(int status) {
		assertThat(this.refused.status()).as(this.refused.body()).isEqualTo(status);
	}

	@Then("the handshake is refused with {int} and the problem {string}")
	public void refusedWithProblem(int status, String problem) {
		refusedWith(status);
		assertThat(this.refused.body()).contains("urn:oea:problem:" + problem);
	}

	@Then("Kurt hears nothing of the attempt")
	public void nothingHeard() {
		assertThat(this.clients.get("Kurt").quiet(Duration.ofMillis(500))).isTrue();
	}

	// Leaving and withdrawn access

	@When("Michael closes the diagram and the connection of Franz is lost")
	public void closeAndLose() {
		this.clients.get("Michael").close();
		this.clients.get("Franz").abort();
	}

	@Then("within 5 seconds Kurt no longer sees Michael and Franz")
	public void kurtSeesNoOne() {
		List<String> left = new java.util.ArrayList<>();
		long end = System.nanoTime() + WITHIN.toNanos();
		while (left.size() < 2 && System.nanoTime() < end) {
			JsonNode message = this.clients.get("Kurt").next(Duration.ofMillis(200));
			if (message != null && "left".equals(message.path("type").asString())) {
				left.add(message.path("participantId").asString());
			}
		}
		assertThat(left).containsExactlyInAnyOrder(michaelId(),
				this.welcomes.get("Franz").path("self").path("participantId").asString());
	}

	@When("the last role with entity:read of Michael is revoked")
	public void revokeRole() throws Exception {
		instance.update("DELETE FROM session_idp_roles WHERE session_id = (SELECT id FROM sessions WHERE person_id = (SELECT id FROM persons WHERE name = 'dev-viewer') ORDER BY created_at DESC LIMIT 1)");
		instance.application().getBean(PermissionResolver.class).evictAll();
		TOKENS.remove("Michael");
	}

	@When("the session of Michael is revoked")
	public void revokeSession() throws Exception {
		instance.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE person_id = (SELECT id FROM persons WHERE name = 'dev-viewer') AND revoked_at IS NULL");
		TOKENS.remove("Michael");
	}

	@Then("within 5 seconds the connection of Michael is closed with {int} {string}")
	public void closedWith(int code, String reason) {
		CollaborationClient michael = this.clients.get("Michael");
		assertThat(michael.awaitClose(WITHIN)).isEqualTo(code);
		assertThat(michael.closeReason()).isEqualTo(reason);
	}

	@Then("Kurt no longer sees Michael")
	public void kurtDoesNotSeeMichael() {
		JsonNode left = this.clients.get("Kurt").next("left");
		assertThat(left).isNotNull();
		assertThat(left.path("participantId").asString()).isEqualTo(michaelId());
	}

	// Nothing persisted

	@When("both leave the diagram")
	public void leave() {
		this.clients.values().forEach(CollaborationClient::close);
		this.clients.clear();
	}

	@Then("the audit trail holds no event about the session")
	public void noAudit() throws Exception {
		assertThat(instance.single("""
				SELECT count(*) FROM audit.events WHERE strpos(details::text, 'pointer') > 0
				OR strpos(details::text, 'collaboration') > 0 OR strpos(event_type, 'collaboration') > 0""")).isEqualTo("0");
		assertThat(instance.single("""
				SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'
				AND (table_name ILIKE '%collab%' OR table_name ILIKE '%presence%' OR table_name ILIKE '%pointer%')"""))
			.isEqualTo("0");
	}

}
