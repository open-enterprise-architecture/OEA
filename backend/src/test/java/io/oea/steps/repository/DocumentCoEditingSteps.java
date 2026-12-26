package io.oea.steps.repository;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.steps.diagram.CollaborationPresenceSteps;
import io.oea.testsupport.auth.OidcTestInstance;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationClient.Refused;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/repository/documentation-co-editing.feature (us-178-document-co-editing): real WebSocket clients
 * against the instance of the collaboration features. Kurt is {@code dev-architect} (writes), Michael
 * {@code dev-viewer} (reads only), Nora {@code dev-no-role}.
 */
public class DocumentCoEditingSteps {

	private static final String SUBPROTOCOL = "oea.documentation.v1";

	private static final Map<String, String> USERS = Map.of("Kurt", "dev-architect", "Michael", "dev-viewer", "Nora",
			"dev-no-role");

	private static final Map<String, String> TOKENS = new HashMap<>();

	private static final JsonMapper JSON = JsonMapper.shared();

	private OidcTestInstance instance;

	private int entity;

	private UUID collection;

	private UUID chapter;

	private final Map<String, CollaborationClient> clients = new LinkedHashMap<>();

	private final Map<String, String> epochs = new HashMap<>();

	private final List<CollaborationClient> crowd = new ArrayList<>();

	private Refused refused;

	private CollaborationClient extra;

	private JsonNode answer;

	@After
	public void close() throws Exception {
		this.clients.values().forEach(CollaborationClient::close);
		this.crowd.forEach(CollaborationClient::close);
		if (this.extra != null) {
			this.extra.close();
		}
	}

	private synchronized String token(String name) throws Exception {
		String cached = TOKENS.get(name);
		if (cached != null && this.instance.get("/api/v1/me", cached).statusCode() == 401) {
			TOKENS.remove(name);
		}
		return TOKENS.computeIfAbsent(name, (key) -> {
			String token = this.instance.login(USERS.get(key)).sessionToken();
			assertThat(token).as("login of " + key).isNotNull();
			return token;
		});
	}

	private int port() {
		return URI.create(this.instance.url()).getPort();
	}

	private String path() {
		return "/entities/" + this.entity + "/documentation/" + this.collection + "/collaboration";
	}

	private ObjectNode message(String type) {
		return JSON.createObjectNode().put("type", type).put("chapter", this.chapter.toString());
	}

	private static String data(int bytes) {
		byte[] raw = new byte[bytes];
		Arrays.fill(raw, (byte) 7);
		return Base64.getEncoder().encodeToString(raw);
	}

	@Given("the document {string} of an entity with the chapter {string} exists")
	public void document(String collectionName, String chapterTitle) throws Exception {
		this.instance = CollaborationPresenceSteps.shared();
		String suffix = UUID.randomUUID().toString();
		this.instance.update("INSERT INTO metatypes (id, config_id, name, scope) VALUES (gen_random_uuid(), "
				+ "'00000000-0000-0000-0000-000000000001'::uuid, 'doc-type " + suffix + "', 'organization')");
		String type = this.instance.single("SELECT id::text FROM metatypes WHERE name = 'doc-type " + suffix + "'");
		this.instance.update("INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + type + "', 'Doc " + suffix
				+ "', (SELECT min(id) FROM persons))");
		this.entity = Integer.parseInt(this.instance.single("SELECT id::text FROM entities WHERE name = 'Doc " + suffix + "'"));
		this.instance.update("INSERT INTO document_collections (name, base_locale) VALUES ('" + collectionName + " " + suffix
				+ "', 'en')");
		this.collection = UUID.fromString(this.instance
			.single("SELECT id::text FROM document_collections WHERE name = '" + collectionName + " " + suffix + "'"));
		this.instance.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES ('" + this.collection
				+ "', '" + type + "')");
		this.instance.update("INSERT INTO entity_documents (entity_id, collection_id, created_by) VALUES (" + this.entity + ", '"
				+ this.collection + "', (SELECT min(id) FROM persons))");
		this.instance.update("INSERT INTO entity_document_chapters (document_id, title, content, position, updated_by) "
				+ "VALUES ((SELECT id FROM entity_documents WHERE entity_id = " + this.entity + "), '" + chapterTitle
				+ "', 'start', 0, (SELECT min(id) FROM persons))");
		this.chapter = UUID.fromString(this.instance.single(
				"SELECT id::text FROM entity_document_chapters WHERE document_id = (SELECT id FROM entity_documents WHERE entity_id = "
						+ this.entity + ")"));
	}

	private CollaborationClient open(String name) throws Exception {
		CollaborationClient client = CollaborationClient
			.connect(Options.ofPath(port(), path(), token(name), SUBPROTOCOL));
		this.clients.put(name, client);
		assertThat(client.next("welcome")).isNotNull();
		return client;
	}

	private JsonNode enter(String name, boolean write) throws Exception {
		CollaborationClient client = this.clients.containsKey(name) ? this.clients.get(name) : open(name);
		client.send(message("enter").put("write", write).put("schema", 1).toString());
		JsonNode state = client.next("state");
		if (write && state.path("writer").asBoolean()) {
			this.epochs.put(name, state.path("epoch").asString());
			JsonNode request = client.next("seed-request");
			if (request != null) {
				client.send(message("seed").put("version", request.path("version").asLong()).put("client", 1)
					.put("counter", 1).put("data", data(10)).toString());
				assertThat(client.next("ack")).isNotNull();
			}
		}
		return state;
	}

	// Joining

	@When("Michael opens the chapter {string} of the document for reading")
	public void michaelReads(String title) throws Exception {
		this.answer = enter("Michael", false);
	}

	@Then("he joins as a reader")
	public void joinedAsReader() {
		assertThat(this.answer.path("writer").asBoolean()).isFalse();
	}

	@When("{word} attempts to join the document")
	public void attempts(String name) throws Exception {
		this.refused = CollaborationClient.refused(Options.ofPath(port(), path(), token(name), SUBPROTOCOL));
	}

	@When("Michael attempts to join the document from the origin {string}")
	public void attemptsFromOrigin(String origin) throws Exception {
		Options options = Options.ofPath(port(), path(), token("Michael"), SUBPROTOCOL);
		this.refused = CollaborationClient.refused(options.origin(origin));
	}

	@When("Michael attempts to join a document that does not exist")
	public void attemptsUnknown() throws Exception {
		this.refused = CollaborationClient.refused(Options.ofPath(port(), "/entities/" + this.entity + "/documentation/"
				+ UUID.randomUUID() + "/collaboration", token("Michael"), SUBPROTOCOL));
	}

	@Then("the document handshake is refused with {int}")
	public void refusedWith(int status) {
		assertThat(this.refused.status()).as(this.refused.body()).isEqualTo(status);
	}

	@Then("the document handshake is refused with {int} and the problem {string}")
	public void refusedWithProblem(int status, String problem) {
		refusedWith(status);
		assertThat(this.refused.body()).contains("urn:oea:problem:" + problem);
	}

	// Saving

	@Given("Kurt has the chapter {string} open for writing")
	public void kurtWrites(String title) throws Exception {
		enter("Kurt", true);
	}

	@Given("Michael has the chapter {string} open for reading")
	public void michaelHasOpen(String title) throws Exception {
		enter("Michael", false);
	}

	@Given("Kurt and Michael have the chapter {string} open, Kurt for writing")
	public void both(String title) throws Exception {
		enter("Kurt", true);
		enter("Michael", false);
	}

	private void typeAndSend(String name, String text) {
		CollaborationClient client = this.clients.get(name);
		String epoch = this.epochs.get(name);
		client.send(message("update").put("epoch", epoch).put("client", 1).put("counter", 2).put("data", data(10)).toString());
		assertThat(client.next("ack")).isNotNull();
		client.send(message("text").put("epoch", epoch).put("seq", 2).put("content", text).toString());
	}

	@When("Kurt types and sends the text {string}")
	public void kurtSends(String text) {
		typeAndSend("Kurt", text);
	}

	@Then("the chapter {string} holds the text {string} in a new version")
	public void holds(String title, String text) throws Exception {
		assertThat(this.clients.get("Kurt").next("saved").path("version").asLong()).isGreaterThan(1);
		assertThat(this.instance.single("SELECT content FROM entity_document_chapters WHERE id = '" + this.chapter + "'"))
			.isEqualTo(text);
	}

	@Then("Michael sees the saved text {string}")
	public void michaelSees(String text) {
		assertThat(this.clients.get("Michael").next("saved").path("content").asString()).isEqualTo(text);
	}

	@When("Kurt sends a text of {int} characters")
	public void kurtSendsLength(int characters) {
		typeAndSend("Kurt", "x".repeat(characters));
	}

	@Then("the text is {word}")
	public void textIs(String outcome) throws Exception {
		CollaborationClient client = this.clients.get("Kurt");
		if ("saved".equals(outcome)) {
			assertThat(client.next("saved")).isNotNull();
		}
		else {
			assertThat(client.next("text-rejected").path("reason").asString()).isEqualTo("too-long");
		}
	}

	// Access

	@When("Michael sends a change to the shared text")
	public void michaelChanges() {
		this.clients.get("Michael").send(message("update").put("epoch", this.epochs.getOrDefault("Kurt", UUID.randomUUID().toString()))
			.put("client", 9).put("counter", 1).put("data", data(5)).toString());
	}

	@Then("the change is rejected as forbidden")
	public void forbidden() {
		assertThat(this.clients.get("Michael").next("reject").path("reason").asString()).isEqualTo("forbidden");
	}

	@Then("Kurt hears nothing of it")
	public void kurtHearsNothing() {
		JsonNode next = this.clients.get("Kurt").next(Duration.ofMillis(500));
		assertThat(next == null || !"update".equals(next.path("type").asString())).isTrue();
	}

	// Limits

	@When("Kurt sends an update of {int} bytes")
	public void kurtUpdate(int bytes) {
		this.clients.get("Kurt").send(message("update").put("epoch", this.epochs.get("Kurt")).put("client", 1).put("counter", 2)
			.put("data", data(bytes)).toString());
	}

	@Then("the update is {word}")
	public void updateIs(String outcome) {
		CollaborationClient client = this.clients.get("Kurt");
		if ("accepted".equals(outcome)) {
			assertThat(client.next("ack").path("seq").asLong()).isEqualTo(2);
		}
		else {
			assertThat(client.next("reject").path("reason").asString()).isEqualTo("too-large");
		}
	}

	@Given("{int} participants have the document open")
	public void crowd(int count) throws Exception {
		String token = token("Michael");
		for (int index = 0; index < count; index++) {
			CollaborationClient client = CollaborationClient.connect(Options.ofPath(port(), path(), token, SUBPROTOCOL));
			this.crowd.add(client);
			assertThat(client.next("welcome")).isNotNull();
		}
	}

	@When("one more participant attempts to join the document")
	public void oneMore() throws Exception {
		this.extra = CollaborationClient.connect(Options.ofPath(port(), path(), token("Michael"), SUBPROTOCOL));
	}

	@Then("the connection is closed with {int} {string}")
	public void closedWith(int code, String reason) {
		assertThat(this.extra.awaitClose(Duration.ofSeconds(10))).isEqualTo(code);
		assertThat(this.extra.closeReason()).isEqualTo(reason);
	}

}
