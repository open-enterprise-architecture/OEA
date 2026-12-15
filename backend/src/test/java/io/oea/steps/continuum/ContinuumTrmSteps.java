package io.oea.steps.continuum;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/continuum/trm-categories.feature (us-115-trm-categories). The feature shares the instance of
 * the continuum features (see {@link ContinuumSteps}); categories and SBBs are addressed by their names within the
 * feature.
 */
public class ContinuumTrmSteps {

	private static final String TRM = "/api/v1/continuum/trm";

	private HttpResponse<String> response;

	private static RepositoryInstance instance() {
		return ContinuumSteps.shared();
	}

	// Given

	@Given("the TRM category {string}")
	public void category(String name) throws Exception {
		create(name, null);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@Given("the TRM category {string} under {string}")
	public void categoryUnder(String name, String parent) throws Exception {
		create(name, parent);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@Given("a chain of {int} TRM categories named {string}")
	public void chain(int levels, String prefix) throws Exception {
		String parent = null;
		for (int level = 1; level <= levels; level++) {
			String name = prefix + level;
			create(name, parent);
			assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
			parent = name;
		}
	}

	@Given("the TRM category {string} is the preferred standard {string}")
	public void preferred(String category, String sbb) throws Exception {
		assign("Preferred Standard", category, sbb);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Given("the TRM category {string} was last reviewed {int} days ago")
	public void reviewedDaysAgo(String category, int days) throws Exception {
		instance().oidc().update("INSERT INTO entity_property_values (entity_id, property_def_id, value_date) "
				+ "SELECT " + ContinuumSteps.entity(category) + ", id, '" + LocalDate.now(ZoneOffset.UTC).minusDays(days)
				+ "'::date FROM property_definitions WHERE name = 'Last Reviewed' "
				+ "ON CONFLICT (entity_id, property_def_id) DO UPDATE SET value_date = EXCLUDED.value_date");
	}

	// When

	@When("Kurt creates the TRM category {string}")
	public void createTop(String name) throws Exception {
		create(name, null);
	}

	@When("Kurt creates the TRM category {string} under {string}")
	public void createUnder(String name, String parent) throws Exception {
		create(name, parent);
	}

	@When("Kurt creates a TRM category with a name of {int} characters")
	public void createLong(int length) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", "n".repeat(length)).put("description", "");
		this.response = instance().post(TRM, body.toString(), instance().architect(), Map.of());
	}

	@When("Kurt moves the TRM category {string} under {string}")
	public void move(String category, String parent) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("parentEntityId", ContinuumSteps.entity(parent));
		this.response = instance().send("PUT", "/api/v1/entities/" + ContinuumSteps.entity(category) + "/parent",
				body.toString(), instance().architect(),
				Map.of("If-Match", "\"" + version(ContinuumSteps.entity(category)) + "\""));
	}

	@When("Kurt assigns the SBB {string} to {string} as {string}")
	public void assignAs(String sbb, String category, String type) throws Exception {
		assign(type, category, sbb);
	}

	@When("Kurt marks the TRM category {string} as reviewed")
	public void reviewed(String category) throws Exception {
		JsonNode current = get(category);
		ObjectNode body = JsonMapper.shared().createObjectNode()
			.put("name", current.path("name").asString())
			.put("description", current.path("description").asString())
			.put("evaluationCriteria", current.path("evaluationCriteria").isNull() ? "" : current.path("evaluationCriteria").asString());
		if (current.path("preferredStandard").isNull()) {
			body.putNull("preferredStandardId");
		}
		else {
			body.put("preferredStandardId", current.path("preferredStandard").path("entityId").asInt());
		}
		body.putArray("acceptedAlternativeIds");
		body.putArray("deprecatedOptionIds");
		this.response = instance().send("PUT", TRM + "/" + ContinuumSteps.entity(category), body.toString(),
				instance().architect(), Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
	}

	@When("Kurt saves the TRM category {string} with a stale version")
	public void staleSave(String category) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", category).put("description", "")
			.put("evaluationCriteria", "");
		body.putNull("preferredStandardId");
		body.putArray("acceptedAlternativeIds");
		body.putArray("deprecatedOptionIds");
		this.response = instance().send("PUT", TRM + "/" + ContinuumSteps.entity(category), body.toString(),
				instance().architect(), Map.of("If-Match", "\"99\""));
	}

	@When("the viewer opens the TRM tree with the interval of {int} months")
	public void tree(int months) throws Exception {
		this.response = instance().send("GET", TRM + "?staleMonths=" + months, null, instance().viewer());
	}

	@When("the viewer creates the TRM category {string}")
	public void viewerCreates(String name) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name).put("description", "");
		this.response = instance().post(TRM, body.toString(), instance().viewer(), Map.of());
	}

	@When("Kurt deletes the TRM category {string}")
	public void delete(String category) throws Exception {
		int id = ContinuumSteps.entity(category);
		this.response = instance().send("DELETE", "/api/v1/entities/" + id, null, instance().architect(),
				Map.of("If-Match", "\"" + version(id) + "\""));
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	// Then

	@Then("the TRM answer is {int}")
	public void answer(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the TRM answer is 422 {string}")
	public void unprocessable(String code) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(this.response.body()).contains(code);
	}

	@Then("the TRM category {string} has the level {int}")
	public void level(String category, int level) throws Exception {
		assertThat(get(category).path("level").asInt()).isEqualTo(level);
	}

	@Then("the TRM category {string} has the review date of today")
	public void today(String category) throws Exception {
		assertThat(get(category).path("lastReviewed").asString()).isEqualTo(LocalDate.now(ZoneOffset.UTC).toString());
	}

	@Then("the TRM tree lists {string} before {string}")
	public void order(String first, String second) throws Exception {
		JsonNode tree = readTree(12);
		int a = indexOf(tree, ContinuumSteps.entity(first));
		int b = indexOf(tree, ContinuumSteps.entity(second));
		assertThat(a).isNotNegative();
		assertThat(a).isLessThan(b);
	}

	@Then("the TRM tree shows {string} as the preferred standard of {string}")
	public void shows(String sbb, String category) throws Exception {
		JsonNode node = node(readTree(12), ContinuumSteps.entity(category));
		assertThat(node.path("preferredStandard").path("entityId").asInt()).isEqualTo(ContinuumSteps.entity(sbb));
	}

	@Then("the TRM category {string} is {string} in the tree")
	public void staleState(String category, String state) throws Exception {
		JsonNode node = node(readTree(12), ContinuumSteps.entity(category));
		assertThat(node.path("stale").asBoolean()).isEqualTo("stale".equals(state));
	}

	@Then("the TRM category {string} is deleted and the entity {string} is not")
	public void deleted(String category, String entity) throws Exception {
		assertThat(isDeleted(ContinuumSteps.entity(category))).isTrue();
		assertThat(isDeleted(ContinuumSteps.entity(entity))).isFalse();
	}

	@Then("the TRM category {string} is deleted")
	public void deletedOnly(String category) throws Exception {
		assertThat(isDeleted(ContinuumSteps.entity(category))).isTrue();
	}

	// helpers

	private void create(String name, String parent) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name).put("description", "");
		if (parent != null) {
			body.put("parentEntityId", ContinuumSteps.entity(parent));
		}
		this.response = instance().post(TRM, body.toString(), instance().architect(), Map.of());
		if (this.response.statusCode() == 201) {
			ContinuumSteps.remember(name, JsonMapper.shared().readTree(this.response.body()).path("entityId").asInt());
		}
	}

	private void assign(String type, String category, String sbb) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("connections")
			.addObject()
			.put("connectionMetatypeId", instance().oidc().single("SELECT id::text FROM metatypes WHERE name = '" + type + "'"))
			.put("sourceId", ContinuumSteps.entity(category))
			.put("targetId", ContinuumSteps.entity(sbb));
		this.response = instance().post("/api/v1/entities/batch", body.toString(), instance().architect(), Map.of());
	}

	private JsonNode get(String category) throws Exception {
		HttpResponse<String> category200 = instance().send("GET", TRM + "/" + ContinuumSteps.entity(category), null,
				instance().viewer());
		assertThat(category200.statusCode()).as(category200.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(category200.body());
	}

	private JsonNode readTree(int months) throws Exception {
		HttpResponse<String> tree = instance().send("GET", TRM + "?staleMonths=" + months, null, instance().viewer());
		assertThat(tree.statusCode()).as(tree.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(tree.body());
	}

	private static int indexOf(JsonNode tree, int id) {
		int index = 0;
		for (JsonNode item : tree.path("items")) {
			if (item.path("entityId").asInt() == id) {
				return index;
			}
			index++;
		}
		return -1;
	}

	private static JsonNode node(JsonNode tree, int id) {
		int index = indexOf(tree, id);
		assertThat(index).as("category " + id + " in the tree").isNotNegative();
		return tree.path("items").get(index);
	}

	private static int version(int entity) throws Exception {
		return Integer.parseInt(instance().oidc().single("SELECT version::text FROM entities WHERE id = " + entity));
	}

	private static boolean isDeleted(int entity) throws Exception {
		return Boolean.parseBoolean(instance().oidc()
			.single("SELECT (deleted_at IS NOT NULL)::text FROM entities WHERE id = " + entity));
	}

}
