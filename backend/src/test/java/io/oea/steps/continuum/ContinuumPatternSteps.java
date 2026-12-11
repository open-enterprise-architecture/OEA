package io.oea.steps.continuum;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/continuum/continuum-patterns.feature and continuum-plateau-blueprint.feature
 * (us-109-patterns-reference-architectures). They use the instance and the entity names of {@link ContinuumSteps}, so
 * that no instance of their own is opened (the test database accepts few connections).
 */
public class ContinuumPatternSteps {

	private static final String LIBRARY = "/api/v1/continuum/building-blocks";

	private static final String PLATEAUS = "/api/v1/plateaus";

	private HttpResponse<String> response;

	private String restoredStatus;

	private String savedApprovedPart;

	private static RepositoryInstance shared() {
		return ContinuumSteps.shared();
	}

	/** Restores what a scenario changed in the instance. */
	@After
	public void restore() throws Exception {
		if (shared() == null) {
			return;
		}
		if (this.savedApprovedPart != null) {
			shared().oidc().update("UPDATE continuum_model SET approved_status_value_id = '" + this.savedApprovedPart + "'");
			this.savedApprovedPart = null;
		}
	}

	// ---- patterns and reference architectures

	@Given("the pattern {string}")
	public void pattern(String name) throws Exception {
		create(patternBody(name, "A problem to solve", null, List.of()));
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@Given("the patterns {string} and {string} exist")
	public void patterns(String first, String second) throws Exception {
		pattern(first);
		pattern(second);
	}

	@Given("the reference architecture {string} with the status {string}")
	public void reference(String name, String status) throws Exception {
		create(referenceBody(name, "organization", status, null, List.of()));
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@When("Kurt creates the pattern {string} with the problem {string} and the solution {string}")
	public void createPattern(String name, String problem, String solution) throws Exception {
		create(patternBody(name, problem, solution, List.of()));
	}

	@When("Kurt creates the pattern {string} with the problem {string}")
	public void createProblemOnly(String name, String problem) throws Exception {
		create(patternBody(name, problem, null, List.of()));
	}

	@When("Kurt creates the pattern {string} without a problem")
	public void createWithoutProblem(String name) throws Exception {
		create(patternBody(name, null, null, List.of()));
	}

	@When("Kurt creates the pattern {string} related to {string} and {string}")
	public void createRelated(String name, String first, String second) throws Exception {
		create(patternBody(name, "A problem to solve", null, List.of(first, second)));
	}

	@When("Kurt creates the reference architecture {string} with the status {string} composed of {string}, {string}, {string} and {string}")
	public void createComposed(String name, String status, String a, String b, String c, String d) throws Exception {
		create(referenceBody(name, "organization", status, null, List.of(a, b, c, d)));
	}

	@When("Kurt creates the reference architecture {string} with the status {string} composed of nothing")
	public void createEmpty(String name, String status) throws Exception {
		create(referenceBody(name, "organization", status, null, List.of()));
	}

	@When("Kurt creates the reference architecture {string} composed of the SBB {string}")
	public void createWithSbb(String name, String sbb) throws Exception {
		create(referenceBody(name, "organization", "proposed", null, List.of(sbb)));
	}

	@When("Kurt creates the reference architecture {string} on the level {string} with the industry {string}")
	public void createWithIndustry(String name, String level, String industry) throws Exception {
		create(referenceBody(name, level, "proposed", industry, List.of()));
	}

	@When("Kurt creates the reference architecture {string} on the level {string} without industry")
	public void createWithoutIndustry(String name, String level) throws Exception {
		create(referenceBody(name, level, "proposed", null, List.of()));
	}

	@When("Kurt lists only the approved reference architectures named {string}")
	public void listsApproved(String name) throws Exception {
		this.response = shared().send("GET", LIBRARY + "?kind=referenceArchitecture&approved=true&q="
				+ URLEncoder.encode(name, StandardCharsets.UTF_8), null, shared().architect());
	}

	@Then("the pattern answer is {int}")
	public void answer(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the pattern answer is 201 with {int} connections")
	public void created(int connections) throws Exception {
		answer(201);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("connectionIds")).hasSize(connections);
	}

	@Then("the pattern answer is 422 {string} at {string} with the message {string}")
	public void rejectedWithMessage(String code, String field, String message) throws Exception {
		JsonNode error = rejected(code, field);
		assertThat(error.path("message").asString()).isEqualTo(message);
	}

	@Then("the pattern answer is 422 {string} at {string}")
	public void rejectedAt(String code, String field) throws Exception {
		rejected(code, field);
	}

	@Then("the library lists the pattern {string} with {int} related patterns")
	public void listsPattern(String name, int related) throws Exception {
		JsonNode item = listed(name);
		assertThat(item.path("kind").asString()).isEqualTo("pattern");
		assertThat(item.path("relatedCount").asInt()).isEqualTo(related);
		assertThat(item.path("governanceStatus").isNull()).isTrue();
	}

	@Then("the library lists the pattern {string} with the related pattern {string}")
	public void listsRelated(String name, String related) throws Exception {
		JsonNode item = listed(name);
		assertThat(item.path("related").valueStream().map((ref) -> ref.path("name").asString())).contains(related);
	}

	@Then("the library lists the reference architecture {string} with the status {string}, {int} ABBs and {int} patterns")
	public void listsReference(String name, String status, int abbs, int patterns) throws Exception {
		JsonNode item = listed(name);
		assertThat(item.path("kind").asString()).isEqualTo("referenceArchitecture");
		assertThat(item.path("governanceStatus").asString()).isEqualTo(status);
		assertThat(item.path("composedOfAbbCount").asInt()).isEqualTo(abbs);
		assertThat(item.path("composedOfPatternCount").asInt()).isEqualTo(patterns);
	}

	@Then("the reference architecture {string} is marked as an empty blueprint")
	public void marked(String name) throws Exception {
		assertThat(listed(name).path("withoutComposition").asBoolean()).isTrue();
	}

	@Then("the reference architecture {string} is not marked as an empty blueprint")
	public void notMarked(String name) throws Exception {
		assertThat(listed(name).path("withoutComposition").asBoolean()).isFalse();
	}

	@Then("only the reference architecture {string} is listed")
	public void onlyListed(String name) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("items").valueStream()
			.map((item) -> item.path("name").asString())).containsExactly(name);
	}

	@Then("the pattern {string} is not in the library")
	public void notListed(String name) throws Exception {
		HttpResponse<String> page = shared().send("GET", LIBRARY + "?q=" + URLEncoder.encode(name, StandardCharsets.UTF_8),
				null, shared().viewer());
		assertThat(JsonMapper.shared().readTree(page.body()).path("items")).isEmpty();
	}

	@Given("the pattern {string} is imported from the package {string} in version {string}")
	public void imported(String name, String packageName, String version) throws Exception {
		shared().oidc().update("UPDATE entities SET source_package_id = 'cloud-patterns', source_package_version = '" + version
				+ "', source_package_name = '" + packageName + "' WHERE id = " + ContinuumSteps.entity(name));
	}

	@When("Kurt changes the problem of {string} in a batch")
	public void changesProblem(String name) throws Exception {
		int id = ContinuumSteps.entity(name);
		shared().oidc().update("UPDATE entities SET external_id = 'pattern:" + id + "' WHERE id = " + id);
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true).put("strategy", "upsert");
		ObjectNode item = body.putArray("entities").addObject().put("externalId", "pattern:" + id).put("name", name)
			.put("metatypeId", metatype("Architecture Pattern"));
		item.putArray("properties").add(property("Pattern Problem", "Another problem"));
		this.response = shared().post("/api/v1/entities/batch", body.toString(), shared().architect(), Map.of());
	}

	@Then("the batch item of the pattern is rejected with {string}")
	public void itemRejected(String code) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isIn(200, 422);
		assertThat(this.response.body()).contains(code);
	}

	// ---- the blueprint of a plateau

	@Given("a plateau baseline for blueprints exists")
	public void baseline() throws Exception {
		if (!"0".equals(shared().oidc().single("SELECT count(*) FROM plateaus WHERE status = 'baseline'"))) {
			return;
		}
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", "Baseline 2026").put("status", "baseline");
		HttpResponse<String> created = shared().post(PLATEAUS, body.toString(), shared().architect(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
	}

	@When("Kurt creates the target plateau {string} with the blueprint {string}")
	public void createsTarget(String name, String blueprint) throws Exception {
		this.response = shared().post(PLATEAUS, plateauBody(name, ContinuumSteps.entity(blueprint)).toString(),
				shared().architect(), Map.of());
	}

	@When("Kurt creates the target plateau {string} with the unknown blueprint ID {int}")
	public void createsTargetUnknown(String name, int id) throws Exception {
		this.response = shared().post(PLATEAUS, plateauBody(name, id).toString(), shared().architect(), Map.of());
	}

	@When("Kurt creates the target plateau {string} without a blueprint")
	public void createsPlain(String name) throws Exception {
		this.response = shared().post(PLATEAUS, plateauBody(name, null).toString(), shared().architect(), Map.of());
	}

	@When("Kurt changes the blueprint of the plateau {string} to {string}")
	public void changesBlueprint(String plateau, String blueprint) throws Exception {
		updateBlueprint(plateau, ContinuumSteps.entity(blueprint));
	}

	@When("Kurt clears the blueprint of the plateau {string}")
	public void clearsBlueprint(String plateau) throws Exception {
		updateBlueprint(plateau, null);
	}

	@When("Kurt renames the plateau {string} to {string}")
	public void renames(String plateau, String name) throws Exception {
		JsonNode current = plateau(plateau);
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name)
			.put("succeeds", current.path("succeeds").asString()).put("basis", current.path("basis").asString());
		if (!current.path("blueprint").isNull()) {
			body.put("blueprintId", current.path("blueprint").path("entityId").asInt());
		}
		this.response = shared().send("PUT", PLATEAUS + "/" + current.path("id").asString(), body.toString(),
				shared().architect(), Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
	}

	@Given("the reference architecture {string} is set to the status {string}")
	public void setStatus(String name, String status) throws Exception {
		shared().oidc().update("UPDATE entity_property_values SET value_enum = '" + status + "' WHERE entity_id = "
				+ ContinuumSteps.entity(name) + " AND property_def_id = (SELECT id FROM property_definitions WHERE name = "
				+ "'ABB Governance Status')");
	}

	@Given("the reference architecture {string} is deleted")
	public void deleteReference(String name) throws Exception {
		int id = ContinuumSteps.entity(name);
		String version = shared().oidc().single("SELECT version FROM entities WHERE id = " + id);
		HttpResponse<String> deleted = shared().send("DELETE", "/api/v1/entities/" + id, null, shared().architect(),
				Map.of("If-Match", "\"" + version + "\""));
		assertThat(deleted.statusCode()).as(deleted.body()).isEqualTo(200);
	}

	@Given("the reference architecture {string} is restored")
	public void restoreReference(String name) throws Exception {
		int id = ContinuumSteps.entity(name);
		String version = shared().oidc().single("SELECT version FROM entities WHERE id = " + id);
		HttpResponse<String> restored = shared().post("/api/v1/entities/" + id + "/undelete", "", shared().architect(),
				Map.of("If-Match", "\"" + version + "\""));
		assertThat(restored.statusCode()).as(restored.body()).isEqualTo(200);
	}

	@Given("the realized plateau {string} with the blueprint {string}")
	public void realized(String name, String blueprint) throws Exception {
		shared().oidc().update("INSERT INTO plateaus (id, name, status, valid_to, created_by, blueprint_entity_id) "
				+ "VALUES (gen_random_uuid(), '" + name + "', 'realized', DATE '2026-01-01', (SELECT min(id) FROM persons), "
				+ ContinuumSteps.entity(blueprint) + ")");
	}

	@Given("the approved status of the continuum model is unset")
	public void approvedUnset() throws Exception {
		this.savedApprovedPart = shared().oidc().single("SELECT approved_status_value_id::text FROM continuum_model");
		shared().oidc().update("UPDATE continuum_model SET approved_status_value_id = NULL");
	}

	@Then("the blueprint request answers {int}")
	public void plateauAnswer(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the blueprint request answers 422 naming {string}")
	public void plateauRejected(String field) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("invalidFields").valueStream()
			.map(JsonNode::asString)).containsExactly(field);
	}

	@Then("the blueprint request answers 422 with the detail {string}")
	public void plateauDetail(String detail) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("detail").asString()).isEqualTo(detail);
	}

	@Then("the plateau {string} has the blueprint {string} in the state {string}")
	public void blueprintState(String plateau, String blueprint, String state) throws Exception {
		JsonNode ref = plateau(plateau).path("blueprint");
		assertThat(ref.path("state").asString()).isEqualTo(state);
		assertThat(ref.path("name").asString()).isEqualTo(blueprint);
	}

	@Then("the plateau {string} has the deleted blueprint without a name")
	public void deletedBlueprint(String plateau) throws Exception {
		JsonNode ref = plateau(plateau).path("blueprint");
		assertThat(ref.path("state").asString()).isEqualTo("deleted");
		assertThat(ref.path("name").isNull()).isTrue();
	}

	@Then("the plateau {string} has no blueprint")
	public void noBlueprint(String plateau) throws Exception {
		assertThat(plateau(plateau).path("blueprint").isNull()).isTrue();
	}

	@Then("the creation of the plateau {string} added no entity")
	public void noEntity(String plateau) throws Exception {
		assertThat(shared().oidc().single("SELECT count(*) FROM entities WHERE name = '" + plateau + "'")).isEqualTo("0");
	}

	@When("Michael reads the target of the plateau {string}")
	public void readsTarget(String plateau) throws Exception {
		this.response = shared().send("GET", PLATEAUS + "/" + plateau(plateau).path("id").asString() + "/blueprint", null,
				shared().architect());
	}

	@When("a person with entity:read only reads the target of the plateau {string}")
	public void viewerReadsTarget(String plateau) throws Exception {
		this.response = shared().send("GET", PLATEAUS + "/" + plateau(plateau).path("id").asString() + "/blueprint", null,
				shared().viewer());
	}

	@Then("the target lists {int} ABBs and {int} patterns")
	public void targetCounts(int abbs, int patterns) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode target = JsonMapper.shared().readTree(this.response.body());
		assertThat(target.path("abbs")).hasSize(abbs);
		assertThat(target.path("abbCount").asInt()).isEqualTo(abbs);
		assertThat(target.path("patterns")).hasSize(patterns);
		assertThat(target.path("patternCount").asInt()).isEqualTo(patterns);
	}

	// helpers

	private JsonNode rejected(String code, String field) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		JsonNode errors = JsonMapper.shared().readTree(this.response.body()).path("errors");
		JsonNode match = errors.valueStream()
			.filter((error) -> code.equals(error.path("code").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(code + " is missing in " + this.response.body()));
		String actual = match.path("field").asString();
		assertThat(actual.startsWith("properties[") ? "properties[" + propertyName(actual) + "]" : actual)
			.isEqualTo(field);
		return match;
	}

	private String propertyName(String field) throws Exception {
		String id = field.substring("properties[".length(), field.length() - 1);
		return shared().oidc().single("SELECT name FROM property_definitions WHERE id = '" + id + "'");
	}

	private void create(ObjectNode body) throws Exception {
		this.response = shared().post(LIBRARY, body.toString(), shared().architect(), Map.of());
		if (this.response.statusCode() == 201) {
			ContinuumSteps.remember(body.path("name").asString(),
					JsonMapper.shared().readTree(this.response.body()).path("entityId").asInt());
		}
	}

	private ObjectNode patternBody(String name, String problem, String solution, List<String> related) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "pattern").put("name", name);
		ArrayNode properties = body.putArray("properties");
		if (problem != null) {
			properties.add(property("Pattern Problem", problem));
		}
		if (solution != null) {
			properties.add(property("Pattern Solution", solution));
		}
		ArrayNode ids = body.putArray("relatedIds");
		for (String entity : related) {
			ids.add(ContinuumSteps.entity(entity));
		}
		return body;
	}

	private ObjectNode referenceBody(String name, String level, String status, String industry, List<String> composed)
			throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "referenceArchitecture").put("name", name);
		ArrayNode properties = body.putArray("properties");
		properties.add(property("Continuum Level", level));
		properties.add(property("Maturity Level", "established"));
		properties.add(property("ABB Governance Status", status));
		if (industry != null) {
			properties.add(property("Industry", industry));
		}
		ArrayNode ids = body.putArray("composedOfIds");
		for (String entity : composed) {
			ids.add(ContinuumSteps.entity(entity));
		}
		return body;
	}

	private ObjectNode plateauBody(String name, Integer blueprint) throws Exception {
		String baseline = shared().oidc().single("SELECT id::text FROM plateaus WHERE status = 'baseline'");
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name).put("status", "target")
			.put("succeeds", baseline).put("basis", "catalog");
		if (blueprint != null) {
			body.put("blueprintId", blueprint);
		}
		return body;
	}

	private void updateBlueprint(String plateau, Integer blueprint) throws Exception {
		JsonNode current = plateau(plateau);
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", current.path("name").asString());
		for (String field : List.of("succeeds", "basis")) {
			if (!current.path(field).isNull()) {
				body.put(field, current.path(field).asString());
			}
		}
		if (blueprint != null) {
			body.put("blueprintId", blueprint);
		}
		this.response = shared().send("PUT", PLATEAUS + "/" + current.path("id").asString(), body.toString(),
				shared().architect(), Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
	}

	private JsonNode plateau(String name) throws Exception {
		HttpResponse<String> list = shared().send("GET", PLATEAUS, null, shared().architect());
		assertThat(list.statusCode()).as(list.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(list.body()).valueStream()
			.filter((plateau) -> name.equals(plateau.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no plateau " + name));
	}

	private JsonNode listed(String name) throws Exception {
		HttpResponse<String> page = shared().send("GET", LIBRARY + "?q=" + URLEncoder.encode(name, StandardCharsets.UTF_8),
				null, shared().viewer());
		assertThat(page.statusCode()).as(page.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(page.body()).path("items").valueStream()
			.filter((item) -> name.equals(item.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(name + " is not listed: " + page.body()));
	}

	private static String metatype(String name) throws Exception {
		return shared().oidc().single("SELECT id::text FROM metatypes WHERE name = '" + name + "'");
	}

	private ObjectNode property(String name, String value) throws Exception {
		return JsonMapper.shared().createObjectNode()
			.put("propertyDefId", shared().oidc().single("SELECT id::text FROM property_definitions WHERE name = '" + name + "'"))
			.put("value", value);
	}

}
