package io.oea.steps.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.steps.metamodel.MetatypeEditingSteps;
import io.oea.testsupport.repository.RepositoryInstance;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Steps for features/platform/optimistic-locking.feature (change api-2-if-match-shared-resources, ADR-052). The
 * instance is the one of the metamodel editing features; each scenario creates its own plateaus. The architects of a
 * collision are requests based on the same read version; who sends them does not matter for the check.
 */
public class OptimisticLockingPlatformSteps {

	private static final String PLATEAUS = "/api/v1/plateaus";

	private RepositoryInstance shared;

	private String target;

	private String baseline;

	private int readVersion;

	private HttpResponse<String> first;

	private HttpResponse<String> second;

	private HttpResponse<String> response;

	private String firstName;

	@Given("a running instance for the locking of shared resources")
	public void instance() throws Exception {
		this.shared = MetatypeEditingSteps.sharedInstance();
	}

	@Given("a baseline plateau and the plateau {string}")
	public void plateaus(String name) throws Exception {
		// plateau mode is on for the instance after the first scenario; the baseline may exist already
		JsonNode all = body(send("GET", PLATEAUS, null, null));
		String existing = null;
		for (JsonNode plateau : all) {
			if ("baseline".equals(plateau.path("status").asString())) {
				existing = plateau.path("id").asString();
			}
		}
		this.baseline = (existing != null) ? existing : created(PLATEAUS,
				"{\"name\":\"Baseline " + unique() + "\",\"status\":\"baseline\"}");
		this.target = created(PLATEAUS, "{\"name\":\"" + name + " " + unique() + "\",\"status\":\"target\",\"succeeds\":\""
				+ this.baseline + "\",\"basis\":\"catalog\"}");
	}

	@Given("Michael and Anna have read the plateau {string} in the same version")
	public void bothRead(String name) throws Exception {
		this.readVersion = version();
		assertThat(this.readVersion).isOne();
	}

	@Given("Kurt has read the plateau {string}")
	public void kurtRead(String name) throws Exception {
		this.readVersion = version();
	}

	@Given("Anna renamed the plateau meanwhile")
	public void annaRenamed() throws Exception {
		HttpResponse<String> changed = rename("Changed by Anna " + unique(), "\"" + this.readVersion + "\"");
		assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
	}

	@When("Kurt renames the plateau {string} with the version he read")
	public void kurtRenames(String name) throws Exception {
		this.response = rename("Renamed " + unique(), "\"" + version() + "\"");
	}

	@When("Michael renames the plateau with the version he read")
	public void michaelRenames() throws Exception {
		this.firstName = "Michael " + unique();
		this.first = rename(this.firstName, "\"" + this.readVersion + "\"");
	}

	@When("Anna renames the plateau with the version she read")
	public void annaRenames() throws Exception {
		this.second = rename("Anna " + unique(), "\"" + this.readVersion + "\"");
	}

	@When("a script renames the plateau without If-Match")
	public void scriptRenames() throws Exception {
		// the filter of the tests that adds the version is off: the request reaches the application as written
		this.response = this.shared.send("PUT", PLATEAUS + "/" + this.target, update("Script " + unique()),
				this.shared.architect(), Map.of("X-Test-Without-Version-Filter", "true"));
	}

	@When("Kurt confirms the go-live with the version he read")
	public void goLive() throws Exception {
		String name = body(send("GET", PLATEAUS + "/" + this.target, null, null)).path("name").asString();
		this.response = send("POST", PLATEAUS + "/" + this.target + "/go-live", "{\"name\":\"" + name + "\"}",
				"\"" + this.readVersion + "\"");
	}

	@When("Michael changes his language preference without If-Match")
	public void preference() throws Exception {
		this.response = this.shared.send("PUT", "/api/v1/me/preferences", "{\"uiLanguage\":\"de\"}", this.shared.architect(),
				Map.of("X-Test-Without-Version-Filter", "true"));
	}

	@Then("the answer carries version {int} and the ETag {string}")
	public void answer(int version, String etag) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(body(this.response).path("version").asInt()).isEqualTo(version);
		assertThat(this.response.headers().firstValue("ETag")).hasValue("\"" + etag + "\"");
	}

	@Then("a read of the plateau returns version {int}")
	public void read(int version) throws Exception {
		HttpResponse<String> read = send("GET", PLATEAUS + "/" + this.target, null, null);
		assertThat(body(read).path("version").asInt()).isEqualTo(version);
		assertThat(read.headers().firstValue("ETag")).hasValue("\"" + version + "\"");
	}

	@Then("Michael's change succeeded with version {int}")
	public void firstSucceeded(int version) {
		assertThat(this.first.statusCode()).as(this.first.body()).isEqualTo(200);
		assertThat(body(this.first).path("version").asInt()).isEqualTo(version);
	}

	@Then("Anna's change is rejected with 412 {string} and the current version {int}")
	public void secondRejected(String type, int current) {
		assertThat(this.second.statusCode()).as(this.second.body()).isEqualTo(412);
		assertThat(body(this.second).path("type").asString()).isEqualTo("urn:oea:problem:" + type);
		assertThat(body(this.second).path("currentVersion").asInt()).isEqualTo(current);
	}

	@Then("the plateau keeps Michael's name")
	public void keepsName() throws Exception {
		assertThat(body(send("GET", PLATEAUS + "/" + this.target, null, null)).path("name").asString())
			.isEqualTo(this.firstName);
	}

	@Then("the request is rejected with 428 {string}")
	public void preconditionRequired(String type) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(428);
		assertThat(body(this.response).path("type").asString()).isEqualTo("urn:oea:problem:" + type);
	}

	@Then("the plateau has version {int}")
	public void hasVersion(int version) throws Exception {
		assertThat(version()).isEqualTo(version);
	}

	@Then("the go-live is rejected with 412 {string}")
	public void goLiveRejected(String type) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(412);
		assertThat(body(this.response).path("type").asString()).isEqualTo("urn:oea:problem:" + type);
	}

	@Then("the plateau {string} is not the baseline")
	public void notBaseline(String name) throws Exception {
		assertThat(body(send("GET", PLATEAUS + "/" + this.target, null, null)).path("status").asString())
			.isNotEqualTo("baseline");
	}

	@Then("the change succeeds")
	public void succeeds() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(204);
	}

	private HttpResponse<String> rename(String name, String ifMatch) throws Exception {
		return send("PUT", PLATEAUS + "/" + this.target, update(name), ifMatch);
	}

	private String update(String name) {
		return "{\"name\":\"" + name + "\",\"succeeds\":\"" + this.baseline + "\",\"basis\":\"catalog\"}";
	}

	private int version() throws Exception {
		return body(send("GET", PLATEAUS + "/" + this.target, null, null)).path("version").asInt();
	}

	private String created(String path, String body) throws Exception {
		HttpResponse<String> created = send("POST", path, body, null);
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		return body(created).path("id").asString();
	}

	private HttpResponse<String> send(String method, String path, String body, String ifMatch) throws Exception {
		return this.shared.send(method, path, body, this.shared.architect(),
				(ifMatch != null) ? Map.of("If-Match", ifMatch) : Map.of());
	}

	private static String unique() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static JsonNode body(HttpResponse<String> response) {
		return JsonMapper.shared().readTree(response.body());
	}

}
