package io.oea.steps.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.repository.RepositoryInstance;
import io.oea.testsupport.repository.RepositoryInstance.Session;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/platform/spell-checking.feature (change us-082-spell-checking). The feature has an instance
 * of its own; every scenario resets the settings. The administrator is a local system admin account
 * ({@code settings:manage}); the architect holds {@code entity:write}, the viewer only {@code entity:read}.
 */
public class SpellCheckingSteps {

	private static final String SETTINGS = "/api/v1/admin/spell-checking";

	private static final String CHECK = "/api/v1/documentation/spell-check";

	private static final String PREFERENCES = "/api/v1/me/preferences/spell-checking";

	private static RepositoryInstance shared;

	private static Session administrator;

	private HttpServer languageTool;

	private final AtomicInteger requests = new AtomicInteger();

	private final AtomicReference<String> path = new AtomicReference<>();

	private final AtomicReference<String> type = new AtomicReference<>();

	private final AtomicReference<String> received = new AtomicReference<>();

	private volatile int status = 200;

	private volatile String answerBody = "{\"matches\":[]}";

	private HttpResponse<String> response;

	private JsonNode settings;

	private int auditBefore;

	private int requestsBefore;

	private int checked;

	@Given("an instance of its own for the spell checking with a stub LanguageTool server")
	public void instance() throws Exception {
		synchronized (SpellCheckingSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start();
				var context = shared.oidc().application();
				TestPrincipals.TestSession admin = new TestPrincipals(context.getBean(Sessions.class),
						context.getBean(SystemAdminAccountRepository.class), context.getBean(JdbcTemplate.class))
					.systemAdmin();
				administrator = new Session(admin.token(), admin.csrfToken());
			}
		}
		shared.oidc()
			.update("UPDATE spell_checking_settings SET language_tool_url = NULL, allowed_hosts = '{}', version = 1");
		shared.oidc()
			.update("UPDATE persons SET spell_check_enabled = TRUE, spell_check_style_hints = TRUE, "
					+ "spell_check_language = NULL");
		this.auditBefore = auditCount();
		this.requests.set(0);
		this.status = 200;
		this.answerBody = "{\"matches\":[]}";
		this.languageTool = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		this.languageTool.createContext("/", (exchange) -> {
			this.requests.incrementAndGet();
			this.path.set(exchange.getRequestURI().getPath());
			this.type.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			this.received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] body = this.answerBody.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(this.status, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		this.languageTool.start();
		this.response = null;
	}

	@After("@spell-checking")
	public void stopStub() {
		if (this.languageTool != null) {
			this.languageTool.stop(0);
		}
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	@Given("the stub LanguageTool server is configured and its host allowed")
	public void configured() throws Exception {
		put(stubUrl(), List.of("localhost"), 1);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		this.auditBefore = auditCount();
	}

	@Given("the LanguageTool server {string} is configured")
	public void configuredUrl(String url) throws Exception {
		put(url, List.of(), 1);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Given("the stub server reports a misspelling on {string} with the replacement {string} and a grammar rule on {string}")
	public void reports(String misspelled, String replacement, String grammar) {
		String text = "Das ist ein Fehlr. Er gehen.";
		this.answerBody = "{\"matches\":[{\"offset\":" + text.indexOf(grammar) + ",\"length\":" + grammar.length()
				+ ",\"message\":\"Grammatik\",\"replacements\":[],\"rule\":{\"issueType\":\"grammar\"}},{\"offset\":"
				+ text.indexOf(misspelled) + ",\"length\":" + misspelled.length()
				+ ",\"message\":\"Tippfehler\",\"replacements\":[{\"value\":\"" + replacement
				+ "\"}],\"rule\":{\"issueType\":\"misspelling\"}}]}";
	}

	@Given("the stub server answers with status {int}")
	public void answers(int status) {
		this.status = status;
	}

	@When("the spell checking administrator reads the settings")
	public void read() throws Exception {
		this.response = shared.send("GET", SETTINGS, null, administrator);
		this.settings = JsonMapper.shared().readTree(this.response.body());
	}

	@When("the spell checking viewer reads the settings")
	public void viewerReads() throws Exception {
		this.response = shared.send("GET", SETTINGS, null, shared.viewer());
	}

	@When("the spell checking administrator stores the stub server with its host allowed")
	public void storeStub() throws Exception {
		put(stubUrl(), List.of("localhost"), 1);
	}

	@When("the spell checking administrator stores the settings with a stale version")
	public void stale() throws Exception {
		put(null, List.of(), 7);
	}

	@When("the spell checking administrator stores the server {string} without allowing {string}")
	public void withoutAllowing(String url, String host) throws Exception {
		put(url, List.of(), 1);
	}

	@When("the spell checking administrator stores the server {string} and allows {string}")
	public void allowing(String url, String host) throws Exception {
		put(url, List.of(host), 1);
	}

	@When("the spell checking administrator allows {string} and {string}")
	public void allowsTwo(String first, String second) throws Exception {
		put(null, List.of(first, second), 1);
	}

	@When("the architect checks {string} in {string}")
	public void check(String text, String language) throws Exception {
		this.requestsBefore = this.requests.get();
		this.response = shared.send("POST", CHECK,
				JsonMapper.shared().createObjectNode().put("text", text).put("language", language).toString(),
				shared.architect());
	}

	@When("the spell checking viewer checks {string} in {string}")
	public void viewerChecks(String text, String language) throws Exception {
		this.response = shared.send("POST", CHECK,
				JsonMapper.shared().createObjectNode().put("text", text).put("language", language).toString(),
				shared.viewer());
	}

	@When("the architect checks a text of {int} characters in {string}")
	public void checkLength(int length, String language) throws Exception {
		this.requestsBefore = this.requests.get();
		this.response = shared.send("POST", CHECK, JsonMapper.shared()
			.createObjectNode()
			.put("text", "a".repeat(length))
			.put("language", language)
			.toString(), shared.architect());
		if (this.response.statusCode() == 200) {
			this.checked++;
		}
	}

	@When("the spell checking administrator tests the stub server with its host allowed")
	public void testStub() throws Exception {
		test(stubUrl(), List.of("localhost"));
	}

	@When("the spell checking administrator tests the server {string} without allowing hosts")
	public void testUrl(String url) throws Exception {
		test(url, List.of());
	}

	@When("the architect stores the spell checking preferences off, without style hints and the language {string}")
	public void storePreferences(String language) throws Exception {
		this.response = shared.send("PUT", PREFERENCES, JsonMapper.shared()
			.createObjectNode()
			.put("enabled", false)
			.put("styleHints", false)
			.put("language", language)
			.toString(), shared.architect());
	}

	@When("the architect stores the spell checking language {string}")
	public void storeLanguage(String language) throws Exception {
		this.response = shared.send("PUT", PREFERENCES, JsonMapper.shared()
			.createObjectNode()
			.put("enabled", true)
			.put("styleHints", true)
			.put("language", language)
			.toString(), shared.architect());
	}

	@Then("no LanguageTool server is configured and no host is allowed")
	public void nothingConfigured() {
		assertThat(this.response.statusCode()).isEqualTo(200);
		assertThat(this.settings.path("languageToolUrl").isNull()).isTrue();
		assertThat(this.settings.path("allowedHosts")).isEmpty();
	}

	@Then("the editor is offered no LanguageTool check, and a text is answered with 409 and sent nowhere")
	public void notOffered() throws Exception {
		assertThat(capabilities().path("spellChecking").asBoolean(true)).isFalse();
		check("Fehlr", "en-US");
		assertThat(this.response.statusCode()).isEqualTo(409);
		assertThat(this.requests).hasValue(0);
	}

	@Then("the editor is offered the LanguageTool check")
	public void offered() throws Exception {
		assertThat(capabilities().path("spellChecking").asBoolean(false)).isTrue();
	}

	@Then("the spell checking settings are stored with the next version and the audit records {string}")
	public void stored(String event) throws Exception {
		storedOnly();
		assertThat(auditCount() - this.auditBefore).isOne();
		JsonNode details = JsonMapper.shared()
			.readTree(shared.oidc()
				.single("SELECT details::text FROM audit.events WHERE event_type = '" + event
						+ "' ORDER BY id DESC LIMIT 1"));
		assertThat(details.path("old").path("languageToolUrl").isNull()).isTrue();
		assertThat(details.path("new").path("languageToolUrl").asString()).isEqualTo(stubUrl());
	}

	@Then("the spell checking settings are stored with the next version")
	public void storedOnly() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(this.response.headers().firstValue("ETag")).hasValue("\"2\"");
	}

	@Then("the spell checking call is rejected with {int} and nothing is stored")
	public void rejectedNothingStored(int status) throws Exception {
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(shared.oidc().single("SELECT version FROM spell_checking_settings")).isEqualTo("1");
	}

	@Then("the spell checking call is rejected with {int} naming {string}")
	public void rejectedNaming(int status, String field) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("invalidFields").get(0).asString())
			.isEqualTo(field);
	}

	@Then("the spell checking call is rejected with {int} and the server received nothing")
	public void rejectedNothingSent(int status) {
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(this.requests).hasValue(0);
	}

	@Then("the spell checking call is rejected with {int} and the server received no further request")
	public void rejectedNoFurther(int status) {
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(this.requests.get()).isEqualTo(this.requestsBefore);
	}

	@Then("the spell checking call is rejected with {int}")
	public void rejected(int status) {
		assertThat(this.response.statusCode()).isEqualTo(status);
	}

	@Then("the spell checking call is rejected with {int} and the preferences are unchanged")
	public void rejectedPreferences(int status) throws Exception {
		assertThat(this.response.statusCode()).isEqualTo(status);
		JsonNode stored = preferencesOfArchitect();
		assertThat(stored.path("language").asString()).isEqualTo("de-CH");
		assertThat(stored.path("enabled").asBoolean(true)).isFalse();
	}

	@Then("the answer holds a {string} match for {string} with the suggestion {string} and a {string} match for {string}")
	public void answerHolds(String category, String word, String suggestion, String otherCategory, String otherWord) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		String text = "Das ist ein Fehlr. Er gehen.";
		JsonNode matches = JsonMapper.shared().readTree(this.response.body()).path("matches");
		assertThat(matches).hasSize(2);
		assertThat(matches.get(0).path("category").asString()).isEqualTo(category);
		assertThat(text.substring(matches.get(0).path("offset").asInt(),
				matches.get(0).path("offset").asInt() + matches.get(0).path("length").asInt())).isEqualTo(word);
		assertThat(matches.get(0).path("suggestions").get(0).asString()).isEqualTo(suggestion);
		assertThat(matches.get(1).path("category").asString()).isEqualTo(otherCategory);
		assertThat(text.substring(matches.get(1).path("offset").asInt(),
				matches.get(1).path("offset").asInt() + matches.get(1).path("length").asInt())).isEqualTo(otherWord);
	}

	@Then("nothing about the check is audited")
	public void nothingAudited() throws Exception {
		assertThat(auditCount() - this.auditBefore).isZero();
	}

	@Then("the server received the text and the language {string} as a form at {string}")
	public void receivedForm(String language, String requestPath) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(this.path).hasValue(requestPath);
		assertThat(this.type).hasValue("application/x-www-form-urlencoded; charset=UTF-8");
		Map<String, String> form = new LinkedHashMap<>();
		for (String pair : this.received.get().split("&")) {
			int eq = pair.indexOf('=');
			form.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
					URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
		}
		assertThat(form).containsEntry("text", "Fehlr ä").containsEntry("language", language);
	}

	@Then("both texts are checked")
	public void bothChecked() {
		assertThat(this.checked).isEqualTo(2);
		assertThat(this.requests).hasValue(2);
	}

	@Then("the check fails with {int} and the reason {string} without the server's answer")
	public void failed(int status, String reason) {
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("reason").asString()).isEqualTo(reason);
		assertThat(this.response.body()).doesNotContain("matches");
	}

	@Then("the spell checking test reports success without the server's response")
	public void testOk() {
		assertThat(this.response.statusCode()).isEqualTo(200);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("ok").asBoolean()).isTrue();
		assertThat(this.response.body()).doesNotContain("matches");
	}

	@Then("the spell checking test reports the reason {string}")
	public void testReason(String reason) {
		assertThat(this.response.statusCode()).isEqualTo(200);
		JsonNode result = JsonMapper.shared().readTree(this.response.body());
		assertThat(result.path("ok").asBoolean()).isFalse();
		assertThat(result.path("reason").asString()).isEqualTo(reason);
	}

	@Then("the spell checking preferences of the architect read back as stored")
	public void preferencesStored() throws Exception {
		assertThat(this.response.statusCode()).isEqualTo(204);
		JsonNode stored = preferencesOfArchitect();
		assertThat(stored.path("enabled").asBoolean(true)).isFalse();
		assertThat(stored.path("styleHints").asBoolean(true)).isFalse();
		assertThat(stored.path("language").asString()).isEqualTo("de-CH");
	}

	private JsonNode preferencesOfArchitect() throws Exception {
		return JsonMapper.shared()
			.readTree(shared.send("GET", "/api/v1/me", null, shared.architect()).body())
			.path("spellChecking");
	}

	private JsonNode capabilities() throws Exception {
		return JsonMapper.shared()
			.readTree(shared.send("GET", "/api/v1/rendering/capabilities", null, shared.architect()).body());
	}

	private int auditCount() throws Exception {
		return Integer.parseInt(shared.oidc()
			.single("SELECT count(*) FROM audit.events WHERE event_type = 'settings.spell-checking-changed'"));
	}

	private String stubUrl() {
		return "http://localhost:" + this.languageTool.getAddress().getPort();
	}

	private void put(String url, List<String> hosts, int version) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		body.put("languageToolUrl", url);
		ArrayNode array = body.putArray("allowedHosts");
		hosts.forEach(array::add);
		this.response = shared.send("PUT", SETTINGS, body.toString(), administrator,
				Map.of("If-Match", "\"" + version + "\""));
	}

	private void test(String url, List<String> hosts) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("languageToolUrl", url);
		ArrayNode array = body.putArray("allowedHosts");
		hosts.forEach(array::add);
		this.response = shared.post(SETTINGS + "/test", body.toString(), administrator, Map.of());
	}

}
