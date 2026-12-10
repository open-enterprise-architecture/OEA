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
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/platform/diagram-rendering.feature (change us-078-plantuml-drawio). The feature has an
 * instance of its own; every scenario resets the settings. The administrator is a local system admin account
 * ({@code settings:manage}); the architect holds {@code entity:read} and {@code entity:write}.
 */
public class DiagramRenderingSteps {

	private static final String SETTINGS = "/api/v1/admin/diagram-rendering";

	private static final String SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>stub</text></svg>";

	private static RepositoryInstance shared;

	private static Session administrator;

	private HttpServer plantuml;

	private final AtomicInteger requests = new AtomicInteger();

	private final AtomicReference<String> path = new AtomicReference<>();

	private final AtomicReference<String> type = new AtomicReference<>();

	private final AtomicReference<String> received = new AtomicReference<>();

	private HttpResponse<String> response;

	private JsonNode settings;

	private int auditBefore;

	@Given("an instance of its own for the diagram rendering with a stub PlantUML server")
	public void instance() throws Exception {
		synchronized (DiagramRenderingSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start();
				var context = shared.oidc().application();
				TestPrincipals.TestSession admin = new TestPrincipals(context.getBean(Sessions.class),
						context.getBean(SystemAdminAccountRepository.class), context.getBean(JdbcTemplate.class))
					.systemAdmin();
				administrator = new Session(admin.token(), admin.csrfToken());
			}
		}
		shared.oidc().update("""
				UPDATE diagram_rendering_settings SET plantuml_server_url = NULL, allowed_hosts = '{}',
				drawio_editor_url = NULL, drawio_entity_search = FALSE, version = 1""");
		this.auditBefore = Integer.parseInt(shared.oidc()
			.single("SELECT count(*) FROM audit.events WHERE event_type = 'settings.diagram-rendering-changed'"));
		this.requests.set(0);
		this.plantuml = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		this.plantuml.createContext("/", (exchange) -> {
			this.requests.incrementAndGet();
			this.path.set(exchange.getRequestURI().getPath());
			this.type.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			this.received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] body = SVG.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "image/svg+xml");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		this.plantuml.start();
		this.response = null;
	}

	@After("@diagram-rendering")
	public void stopStub() {
		if (this.plantuml != null) {
			this.plantuml.stop(0);
		}
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	@Given("the stub PlantUML server is configured and its host allowed")
	public void configured() throws Exception {
		put(stubUrl(), List.of("localhost"), null, 1);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Given("the PlantUML server {string} is configured")
	public void configuredUrl(String url) throws Exception {
		put(url, List.of(), null, 1);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@When("the administrator reads the diagram rendering settings")
	public void read() throws Exception {
		this.response = shared.send("GET", SETTINGS, null, administrator);
		this.settings = JsonMapper.shared().readTree(this.response.body());
	}

	@When("the viewer reads the diagram rendering settings")
	public void viewerReads() throws Exception {
		this.response = shared.send("GET", SETTINGS, null, shared.viewer());
	}

	@When("the administrator sets the Draw.io editor {string} and the stub PlantUML server with its host allowed")
	public void setBoth(String drawio) throws Exception {
		put(stubUrl(), List.of("localhost"), drawio, 1);
	}

	@When("the administrator switches the Draw.io entity search on with the Draw.io editor {string}")
	public void searchOn(String drawio) throws Exception {
		put(null, List.of(), drawio, true, 1);
	}

	@When("the administrator switches the Draw.io entity search on without a Draw.io editor")
	public void searchOnWithoutEditor() throws Exception {
		put(null, List.of(), null, true, 1);
	}

	@When("the administrator saves the settings with a stale version")
	public void stale() throws Exception {
		put(null, List.of(), null, 7);
	}

	@When("the administrator sets the PlantUML server {string} without allowing {string}")
	public void withoutAllowing(String url, String host) throws Exception {
		put(url, List.of(), null, 1);
	}

	@When("the administrator sets the PlantUML server {string} and allows {string}")
	public void allowing(String url, String host) throws Exception {
		put(url, List.of(host), null, 1);
	}

	@When("the architect renders the PlantUML source {string}")
	public void render(String source) throws Exception {
		this.response = shared.send("POST", "/api/v1/rendering/plantuml",
				JsonMapper.shared().createObjectNode().put("source", source.replace("\\n", "\n")).toString(),
				shared.architect());
	}

	@When("the administrator tests the stub PlantUML server with its host allowed")
	public void testStub() throws Exception {
		test(stubUrl(), List.of("localhost"));
	}

	@When("the administrator tests the PlantUML server {string} without allowing hosts")
	public void testUrl(String url) throws Exception {
		test(url, List.of());
	}

	@Then("neither a PlantUML server nor a Draw.io editor is configured and no host is allowed")
	public void nothingConfigured() {
		assertThat(this.response.statusCode()).isEqualTo(200);
		assertThat(this.settings.path("plantumlServerUrl").isNull()).isTrue();
		assertThat(this.settings.path("drawioEditorUrl").isNull()).isTrue();
		assertThat(this.settings.path("allowedHosts")).isEmpty();
	}

	@Then("the architect is offered no rendering, and a PlantUML source is answered with 409 and sent nowhere")
	public void notOffered() throws Exception {
		JsonNode capabilities = JsonMapper.shared()
			.readTree(shared.send("GET", "/api/v1/rendering/capabilities", null, shared.architect()).body());
		assertThat(capabilities.path("plantuml").asBoolean()).isFalse();
		assertThat(capabilities.path("drawioEditorUrl").isNull()).isTrue();
		render("@startuml\nA -> B\n@enduml");
		assertThat(this.response.statusCode()).isEqualTo(409);
		assertThat(this.requests).hasValue(0);
	}

	@Then("the settings are stored with the next version and the audit records {string}")
	public void stored(String event) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(this.response.headers().firstValue("ETag")).hasValue("\"2\"");
		assertThat(Integer.parseInt(shared.oidc()
			.single("SELECT count(*) FROM audit.events WHERE event_type = '" + event + "'")) - this.auditBefore).isOne();
	}

	@Then("the settings are stored with the next version")
	public void storedOnly() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(this.response.headers().firstValue("ETag")).hasValue("\"2\"");
	}

	@Then("the entity search is on with the next version and the audit records {string} with the old and the new value")
	public void searchStored(String event) throws Exception {
		storedOnly();
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("drawioEntitySearch").asBoolean()).isTrue();
		JsonNode details = JsonMapper.shared()
			.readTree(shared.oidc()
				.single("SELECT details::text FROM audit.events WHERE event_type = '" + event
						+ "' ORDER BY id DESC LIMIT 1"));
		assertThat(details.path("old").path("drawioEntitySearch").asBoolean(true)).isFalse();
		assertThat(details.path("new").path("drawioEntitySearch").asBoolean(false)).isTrue();
		assertThat(Integer.parseInt(shared.oidc()
			.single("SELECT count(*) FROM audit.events WHERE event_type = '" + event + "'")) - this.auditBefore).isOne();
	}

	@Then("the entity search is off, and the architect is offered no Draw.io entity search")
	public void searchOffByDefault() throws Exception {
		assertThat(this.settings.path("drawioEntitySearch").asBoolean(true)).isFalse();
		JsonNode capabilities = JsonMapper.shared()
			.readTree(shared.send("GET", "/api/v1/rendering/capabilities", null, shared.architect()).body());
		assertThat(capabilities.path("drawioEntitySearch").asBoolean(true)).isFalse();
	}

	@Then("the architect is offered the Draw.io entity search")
	public void searchOffered() throws Exception {
		JsonNode capabilities = JsonMapper.shared()
			.readTree(shared.send("GET", "/api/v1/rendering/capabilities", null, shared.architect()).body());
		assertThat(capabilities.path("drawioEntitySearch").asBoolean(false)).isTrue();
	}

	@Then("the architect is offered PlantUML rendering and the Draw.io editor {string}")
	public void offered(String drawio) throws Exception {
		JsonNode capabilities = JsonMapper.shared()
			.readTree(shared.send("GET", "/api/v1/rendering/capabilities", null, shared.architect()).body());
		assertThat(capabilities.path("plantuml").asBoolean()).isTrue();
		assertThat(capabilities.path("drawioEditorUrl").asString()).isEqualTo(drawio);
	}

	@Then("the call is rejected with {int} and nothing is stored")
	public void rejectedNothingStored(int status) throws Exception {
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(shared.oidc().single("SELECT version FROM diagram_rendering_settings")).isEqualTo("1");
	}

	@Then("the call is rejected with {int} naming {string}")
	public void rejectedNaming(int status, String field) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("invalidFields").get(0).asString())
			.isEqualTo(field);
	}

	@Then("the call is rejected with {int} naming {string} and the server received nothing")
	public void rejectedNamingNothingSent(int status, String field) {
		rejectedNaming(status, field);
		assertThat(this.requests).hasValue(0);
	}

	@Then("the call is rejected with {int}")
	public void rejected(int status) {
		assertThat(this.response.statusCode()).isEqualTo(status);
	}

	@Then("the SVG of the server is returned and the server received the source as plain text at {string}")
	public void rendered(String requestPath) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(this.response.body()).isEqualTo(SVG);
		assertThat(this.path).hasValue(requestPath);
		assertThat(this.type).hasValue("text/plain; charset=UTF-8");
		assertThat(this.received).hasValue("@startuml\nAlice -> Bob: hi\n@enduml");
	}

	@Then("the rendering fails with {int} and the reason {string} and the server received nothing")
	public void failed(int status, String reason) {
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("reason").asString()).isEqualTo(reason);
		assertThat(this.requests).hasValue(0);
	}

	@Then("the test reports success without the server's response")
	public void testOk() {
		assertThat(this.response.statusCode()).isEqualTo(200);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("ok").asBoolean()).isTrue();
		assertThat(this.response.body()).doesNotContain("svg");
	}

	@Then("the test reports the reason {string}")
	public void testReason(String reason) {
		assertThat(this.response.statusCode()).isEqualTo(200);
		JsonNode result = JsonMapper.shared().readTree(this.response.body());
		assertThat(result.path("ok").asBoolean()).isFalse();
		assertThat(result.path("reason").asString()).isEqualTo(reason);
	}

	private String stubUrl() {
		return "http://localhost:" + this.plantuml.getAddress().getPort();
	}

	private void put(String plantumlUrl, List<String> hosts, String drawio, int version) throws Exception {
		put(plantumlUrl, hosts, drawio, false, version);
	}

	private void put(String plantumlUrl, List<String> hosts, String drawio, boolean entitySearch, int version)
			throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		body.put("plantumlServerUrl", plantumlUrl);
		ArrayNode array = body.putArray("allowedHosts");
		hosts.forEach(array::add);
		body.put("drawioEditorUrl", drawio);
		body.put("drawioEntitySearch", entitySearch);
		this.response = shared.send("PUT", SETTINGS, body.toString(), administrator,
				java.util.Map.of("If-Match", "\"" + version + "\""));
	}

	private void test(String url, List<String> hosts) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("plantumlServerUrl", url);
		ArrayNode array = body.putArray("allowedHosts");
		hosts.forEach(array::add);
		this.response = shared.post(SETTINGS + "/plantuml-test", body.toString(), administrator, java.util.Map.of());
	}

}
