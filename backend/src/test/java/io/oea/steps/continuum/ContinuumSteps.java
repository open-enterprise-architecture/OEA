package io.oea.steps.continuum;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Scenario;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/continuum/continuum-building-blocks.feature (us-107-continuum-building-blocks). The imports
 * change the metamodel of the instance, so the feature has an instance of its own. Entities are addressed by their
 * names within the feature.
 */
public class ContinuumSteps {

	private static final List<String> PACKAGES = List.of("oea-starter-togaf-classic", "oea-starter-continuum");

	private static final String BATCH = "/api/v1/entities/batch";

	private static final String LIBRARY = "/api/v1/continuum/building-blocks";

	private static RepositoryInstance shared;

	/** The last scenario of each feature that uses the instance: the instance is closed after it. */
	private static final java.util.Set<String> LAST_SCENARIOS = java.util.Set.of(
			"A part of the continuum model of the wrong kind", "Drift without the deprecated value", "Implements part unset",
			"Documentation of an imported entity", "Preview and cascade", "Without entity:read", "Deviating entity");

	private static final Map<String, Integer> ENTITIES = new HashMap<>();

	private HttpResponse<String> response;

	@Given("an instance of its own with the continuum and the TOGAF package")
	public void instance() throws Exception {
		synchronized (ContinuumSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start();
				for (String id : PACKAGES) {
					HttpResponse<String> imported = shared.post("/api/v1/metamodel/starter-packages/" + id + "/import", "",
							shared.metamodelAdmin(), Map.of());
					assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
				}
			}
		}
	}

	/**
	 * Every running instance holds its database connections until the end of the run, and the
	 * database accepts few of them (see MetatypeEditingSteps): the instance of this feature is closed
	 * after its last scenario, so that the features that follow still get their connections.
	 */
	@After
	public void closeAfterTheLastScenario(Scenario scenario) {
		if (LAST_SCENARIOS.contains(scenario.getName())) {
			stop();
		}
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
			ENTITIES.clear();
		}
	}

	/** The instance of the continuum features. */
	static RepositoryInstance shared() {
		return shared;
	}

	/** The ID of the entity of this name in the features of the continuum. */
	static int entity(String name) {
		Integer id = ENTITIES.get(name);
		assertThat(id).as("entity " + name).isNotNull();
		return id;
	}

	static boolean has(String name) {
		return ENTITIES.containsKey(name);
	}

	static void remember(String name, int id) {
		ENTITIES.put(name, id);
	}

	// Given

	@Given("the ABB {string} on the level {string}")
	public void abb(String name, String level) throws Exception {
		createAbb(name, level);
	}

	@Given("the ABBs {string} and {string} on the level {string}")
	public void twoAbbs(String first, String second, String level) throws Exception {
		createAbb(first, level);
		createAbb(second, level);
	}

	@Given("the ABBs {string}, {string} and {string} on the level {string}")
	public void threeAbbs(String first, String second, String third, String level) throws Exception {
		twoAbbs(first, second, level);
		createAbb(third, level);
	}

	@Given("the SBB {string} with the status {string}")
	public void sbb(String name, String status) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "sbb").put("name", name);
		body.putArray("properties").add(property("SBB Governance Status", status));
		HttpResponse<String> created = shared.post(LIBRARY, body.toString(), shared.architect(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		ENTITIES.put(name, JsonMapper.shared().readTree(created.body()).path("entityId").asInt());
	}

	@Given("the ABBs {string}, {string}, {string} and {string} on the level {string}")
	public void fourAbbs(String first, String second, String third, String fourth, String level) throws Exception {
		threeAbbs(first, second, third, level);
		createAbb(fourth, level);
	}

	@Given("{string} refines {string}")
	public void refines(String source, String target) throws Exception {
		write("Refines", source, target);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		ENTITIES.put(source + " refines " + target,
				JsonMapper.shared().readTree(this.response.body()).path("items").get(0).path("id").asInt());
	}

	// When

	@When("Kurt creates the ABB {string} on the level {string} refining {string}")
	public void createRefining(String name, String level, String refined) throws Exception {
		ObjectNode body = abbBody(name, level, null);
		body.putArray("refinesIds").add(ENTITIES.get(refined));
		this.response = shared.post(LIBRARY, body.toString(), shared.architect(), Map.of());
		remember(name);
	}

	@When("Kurt creates the SBB {string} with the status {string} implementing {string} and {string}")
	public void createImplementing(String name, String status, String first, String second) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "sbb").put("name", name);
		body.putArray("properties").add(property("SBB Governance Status", status));
		body.putArray("implementsIds").add(ENTITIES.get(first)).add(ENTITIES.get(second));
		this.response = shared.post(LIBRARY, body.toString(), shared.architect(), Map.of());
		remember(name);
	}

	@When("Kurt creates the ABB {string} on the level {string} without industry")
	public void createWithoutIndustry(String name, String level) throws Exception {
		this.response = shared.post(LIBRARY, abbBody(name, level, null).toString(), shared.architect(), Map.of());
	}

	@When("Kurt creates the ABB {string} on the level {string} with the industry {string}")
	public void createWithIndustry(String name, String level, String industry) throws Exception {
		this.response = shared.post(LIBRARY, abbBody(name, level, industry).toString(), shared.architect(), Map.of());
	}

	@When("Kurt connects {string} to {string} by {string}")
	public void connects(String source, String target, String type) throws Exception {
		write(type, source, target);
	}

	@When("the viewer lists the building blocks with the page size {int}")
	public void listWithPageSize(int size) throws Exception {
		this.response = shared.send("GET", LIBRARY + "?pageSize=" + size, null, shared.viewer());
	}

	@When("Kurt writes the SBB {string} through the batch without a governance status")
	public void batchWithoutStatus(String name) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", false);
		body.putArray("entities")
			.addObject()
			.put("name", name)
			.put("metatypeId", metatype("Solution Building Block"));
		this.response = shared.post(BATCH, body.toString(), shared.architect(), Map.of());
	}

	@When("a metamodel administrator sets the connection metatype {string} as ABB")
	public void setsAbb(String type) throws Exception {
		HttpResponse<String> current = shared.send("GET", "/api/v1/metamodel/continuum-model", null, shared.metamodelAdmin());
		String etag = current.headers().firstValue("ETag").orElseThrow();
		ObjectNode body = JsonMapper.shared().createObjectNode().put("abb", metatype(type));
		this.response = shared.send("PUT", "/api/v1/metamodel/continuum-model", body.toString(), shared.metamodelAdmin(),
				Map.of("If-Match", etag));
	}

	// Then

	@Then("the answer is 201 with one connection")
	public void createdOne() throws Exception {
		createdWith(1);
	}

	@Then("the answer is 201 with {int} connections")
	public void createdWith(int connections) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("connectionIds")).hasSize(connections);
	}

	@Then("the answer is 422 {string}")
	public void unprocessable(String code) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(this.response.body()).contains(code);
	}

	@Then("the answer is 422 {string} at {string}")
	public void unprocessableAt(String code, String field) throws Exception {
		unprocessable(code);
		JsonNode errors = JsonMapper.shared().readTree(this.response.body()).path("errors");
		assertThat(errors.valueStream().map((error) -> error.path("field").asString())).contains(field);
	}

	@Then("the library lists {string} under {string} refining {string}")
	public void listsUnder(String name, String level, String refined) throws Exception {
		JsonNode item = listed(name);
		assertThat(item.path("kind").asString()).isEqualTo("abb");
		assertThat(item.path("level").path("value").asString()).isEqualTo(level);
		assertThat(item.path("refines").get(0).path("name").asString()).isEqualTo(refined);
		assertThat(item.path("refinesCount").asInt()).isOne();
	}

	@Then("the library lists the SBB {string} with the status {string} and {int} implemented ABBs")
	public void listsSbb(String name, String status, int count) throws Exception {
		JsonNode item = listed(name);
		assertThat(item.path("kind").asString()).isEqualTo("sbb");
		assertThat(item.path("governanceStatus").asString()).isEqualTo(status);
		assertThat(item.path("implementsCount").asInt()).isEqualTo(count);
	}

	@Then("{string} is not in the library")
	public void notListed(String name) throws Exception {
		HttpResponse<String> page = shared.send("GET", LIBRARY + "?q=" + URLEncoder.encode(name, StandardCharsets.UTF_8),
				null, shared.viewer());
		assertThat(page.statusCode()).isEqualTo(200);
		assertThat(JsonMapper.shared().readTree(page.body()).path("items")).isEmpty();
	}

	@Then("the connection write is rejected with 422 {string} and the message {string}")
	public void rejected(String code, String message) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		JsonNode error = JsonMapper.shared().readTree(this.response.body()).path("errors").get(0);
		assertThat(error.path("code").asString()).isEqualTo(code);
		assertThat(error.path("message").asString()).isEqualTo(message);
	}

	@Then("the connection write is accepted")
	public void accepted() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Then("the library answers {int}")
	public void answers(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the written SBB is rejected with {string}")
	public void itemRejected(String code) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode item = JsonMapper.shared().readTree(this.response.body()).path("items").get(0);
		assertThat(item.path("status").asString()).isEqualTo("error");
		assertThat(item.path("errors").get(0).path("code").asString()).isEqualTo(code);
	}

	@Then("the setting is rejected with 422 naming {string}")
	public void settingRejected(String part) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("invalidFields").valueStream()
			.map(JsonNode::asString)).contains(part);
	}

	// helpers

	private JsonNode listed(String name) throws Exception {
		HttpResponse<String> page = shared.send("GET", LIBRARY + "?q=" + URLEncoder.encode(name, StandardCharsets.UTF_8),
				null, shared.viewer());
		assertThat(page.statusCode()).as(page.body()).isEqualTo(200);
		JsonNode items = JsonMapper.shared().readTree(page.body()).path("items");
		return items.valueStream()
			.filter((item) -> name.equals(item.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(name + " is not listed: " + page.body()));
	}

	private void remember(String name) throws Exception {
		if (this.response.statusCode() == 201) {
			ENTITIES.put(name, JsonMapper.shared().readTree(this.response.body()).path("entityId").asInt());
		}
	}

	private void createAbb(String name, String level) throws Exception {
		HttpResponse<String> created = shared.post(LIBRARY, abbBody(name, level, null).toString(), shared.architect(),
				Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		ENTITIES.put(name, JsonMapper.shared().readTree(created.body()).path("entityId").asInt());
	}

	private ObjectNode abbBody(String name, String level, String industry) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "abb").put("name", name);
		ArrayNode properties = body.putArray("properties");
		properties.add(property("Continuum Level", level));
		properties.add(property("Maturity Level", "established"));
		properties.add(property("ABB Governance Status", "proposed"));
		if (industry != null) {
			properties.add(property("Industry", industry));
		}
		return body;
	}

	private ObjectNode property(String name, String value) throws Exception {
		return JsonMapper.shared().createObjectNode().put("propertyDefId", propertyId(name)).put("value", value);
	}

	private void write(String type, String source, String target) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("connections")
			.addObject()
			.put("connectionMetatypeId", metatype(type))
			.put("sourceId", ENTITIES.get(source))
			.put("targetId", ENTITIES.get(target));
		this.response = shared.post(BATCH, body.toString(), shared.architect(), Map.of());
	}

	private static String metatype(String name) throws Exception {
		return shared.oidc().single("SELECT id::text FROM metatypes WHERE name = '" + name + "'");
	}

	private static String propertyId(String name) throws Exception {
		return shared.oidc().single("SELECT id::text FROM property_definitions WHERE name = '" + name + "'");
	}

}
