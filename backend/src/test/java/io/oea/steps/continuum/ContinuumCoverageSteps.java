package io.oea.steps.continuum;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/continuum/continuum-coverage.feature (us-118-abb-coverage): the conformance analysis, its scope
 * and the deprecated value of the continuum model. They use the instance and the entity names of
 * {@link ContinuumSteps}, so that no instance of their own is opened (the test database accepts few connections).
 * Plateaus, solutions and deltas are written with SQL: the analysis reads them, and their write APIs are not under test.
 */
public class ContinuumCoverageSteps {

	private static final String COVERAGE = "/api/v1/continuum/coverage";

	private static final String DRIFT = "/api/v1/continuum/drift";

	private static final String PLATEAUS = "/api/v1/continuum/analysis/plateaus";

	private static final String MODEL = "/api/v1/metamodel/continuum-model";

	private static final String BATCH = "/api/v1/entities/batch";

	private static final String LIBRARY = "/api/v1/continuum/building-blocks";

	private HttpResponse<String> response;

	private JsonNode before;

	private JsonNode result;

	private String savedDeprecatedPart;

	private static RepositoryInstance shared() {
		return ContinuumSteps.shared();
	}

	/** Restores what a scenario changed in the instance. */
	@After
	public void restore() throws Exception {
		if (shared() == null) {
			return;
		}
		if (this.savedDeprecatedPart != null) {
			shared().oidc().update("UPDATE continuum_model SET deprecated_status_value_id = '" + this.savedDeprecatedPart
					+ "'");
			this.savedDeprecatedPart = null;
		}
	}

	// ---- Given

	@Given("the coverage summary is noted")
	public void noteSummary() throws Exception {
		this.before = get(COVERAGE + "?pageSize=1", shared().architect());
	}

	@Given("the approved ABB {string}")
	public void approvedAbb(String name) throws Exception {
		create(name, "approved");
	}

	@Given("the approved ABBs {string}, {string}, {string}, {string} and {string}")
	public void fiveApprovedAbbs(String first, String second, String third, String fourth, String fifth)
			throws Exception {
		for (String name : List.of(first, second, third, fourth, fifth)) {
			create(name, "approved");
		}
	}

	@Given("the application component {string}")
	public void applicationComponent(String name) throws Exception {
		application(name);
	}

	@Given("the application components {string} and {string}")
	public void twoApplications(String first, String second) throws Exception {
		application(first);
		application(second);
	}

	@Given("the application components {string}, {string} and {string}")
	public void threeApplications(String first, String second, String third) throws Exception {
		application(first);
		application(second);
		application(third);
	}

	@Given("{string} conforms to {string}")
	public void conformsTo(String source, String target) throws Exception {
		connect("Conforms To", source, target);
	}

	@Given("{string} implements {string}")
	public void implementsAbb(String source, String target) throws Exception {
		connect("Implements", source, target);
	}

	@Given("{string} is an instance of {string}")
	public void instanceOf(String source, String target) throws Exception {
		connect("Instance Of", source, target);
	}

	@Given("the target plateau {string} with the active solution {string} that retires {string}")
	public void targetRetiring(String plateau, String solution, String entity) throws Exception {
		target(plateau, solution);
		retire(solution, ContinuumSteps.entity(entity));
	}

	@Given("the target plateau {string} with the active solution {string} that retires the connection {string} instance of {string}")
	public void targetRetiringConnection(String plateau, String solution, String source, String target)
			throws Exception {
		target(plateau, solution);
		String connection = shared().oidc()
			.single("SELECT entity_id::text FROM entity_connections WHERE source_entity_id = "
					+ ContinuumSteps.entity(source) + " AND target_entity_id = " + ContinuumSteps.entity(target)
					+ " LIMIT 1");
		retire(solution, Integer.parseInt(connection));
	}

	@Given("the realized plateau {string} without a blueprint")
	public void realized(String name) throws Exception {
		if ("0".equals(shared().oidc().single("SELECT count(*) FROM plateaus WHERE name = '" + name + "'"))) {
			shared().oidc().update("INSERT INTO plateaus (id, name, status, valid_to, created_by) VALUES (gen_random_uuid(), '"
					+ name + "', 'realized', DATE '2026-01-01', (SELECT min(id) FROM persons))");
		}
	}

	@Given("the deprecated value of the continuum model is unset")
	public void deprecatedUnset() throws Exception {
		this.savedDeprecatedPart = shared().oidc().single("SELECT deprecated_status_value_id::text FROM continuum_model");
		shared().oidc().update("UPDATE continuum_model SET deprecated_status_value_id = NULL");
	}

	// ---- When: coverage

	@When("Kurt opens the coverage analysis")
	public void opens() throws Exception {
		this.response = shared().send("GET", COVERAGE + "?pageSize=200", null, shared().architect());
	}

	@When("Kurt opens the coverage analysis for the plateau {string}")
	public void opensForPlateau(String name) throws Exception {
		this.response = shared().send("GET", COVERAGE + "?pageSize=200&plateauId=" + plateau(name), null,
				shared().architect());
	}

	@When("the viewer opens the coverage analysis for the plateau {string}")
	public void viewerOpensForPlateau(String name) throws Exception {
		this.response = shared().send("GET", COVERAGE + "?plateauId=" + plateau(name), null, shared().viewer());
	}

	@When("Kurt opens the coverage analysis for the realized plateau {string}")
	public void opensRealized(String name) throws Exception {
		this.response = shared().send("GET", COVERAGE + "?plateauId=" + plateau(name), null, shared().architect());
	}

	@When("Kurt opens the coverage analysis for an unknown plateau")
	public void opensUnknownPlateau() throws Exception {
		this.response = shared().send("GET", COVERAGE + "?plateauId=" + UUID.randomUUID(), null, shared().architect());
	}

	@When("Kurt opens the coverage analysis for an unknown solution")
	public void opensUnknownSolution() throws Exception {
		this.response = shared().send("GET", COVERAGE + "?solutionId=" + UUID.randomUUID(), null, shared().architect());
	}

	@When("Kurt opens the coverage analysis for a plateau and a solution together")
	public void opensBoth() throws Exception {
		this.response = shared().send("GET", COVERAGE + "?plateauId=" + UUID.randomUUID() + "&solutionId="
				+ UUID.randomUUID(), null, shared().architect());
	}

	@When("the viewer lists the coverage with the page size {int}")
	public void listWithPageSize(int size) throws Exception {
		this.response = shared().send("GET", COVERAGE + "?pageSize=" + size, null, shared().viewer());
	}

	@When("a portal reader opens the coverage analysis")
	public void portalOpens() throws Exception {
		this.response = shared().send("GET", COVERAGE, null, shared().sharedLogin("dev-portal-reader"));
	}

	@When("the viewer lists the plateaus of the analysis")
	public void viewerListsPlateaus() throws Exception {
		this.response = shared().send("GET", PLATEAUS, null, shared().viewer());
	}

	@When("Kurt opens the coverage detail of {string}")
	public void opensDetail(String name) throws Exception {
		this.response = shared().send("GET", COVERAGE + "/" + ContinuumSteps.entity(name), null, shared().architect());
	}

	// ---- When: drift

	@When("Kurt lists the drift")
	public void listsDrift() throws Exception {
		this.response = shared().send("GET", DRIFT + "?pageSize=200", null, shared().architect());
	}

	@When("Kurt lists the drift with the status {string}")
	public void listsDriftWithStatus(String status) throws Exception {
		this.response = shared().send("GET", DRIFT + "?pageSize=200&status=" + status, null, shared().architect());
	}

	@When("Kurt lists the drift for the plateau {string}")
	public void listsDriftForPlateau(String name) throws Exception {
		this.response = shared().send("GET", DRIFT + "?pageSize=200&plateauId=" + plateau(name), null,
				shared().architect());
	}

	@When("a portal reader lists the drift")
	public void portalListsDrift() throws Exception {
		this.response = shared().send("GET", DRIFT, null, shared().sharedLogin("dev-portal-reader"));
	}

	// ---- When: continuum model

	@When("a metamodel administrator sets the deprecated value {string} of {string}")
	public void setsDeprecated(String value, String property) throws Exception {
		ObjectNode body = currentModel();
		String propertyId = shared().oidc().single("SELECT id::text FROM property_definitions WHERE name = '" + property
				+ "'");
		String valueId = shared().oidc().single("SELECT id::text FROM property_enum_values WHERE property_def_id = '"
				+ propertyId + "' AND value = '" + value + "'");
		body.put("deprecatedStatus", valueId);
		put(body);
	}

	@When("a metamodel administrator sets the prohibited value as deprecated value")
	public void setsProhibitedAsDeprecated() throws Exception {
		ObjectNode body = currentModel();
		body.put("deprecatedStatus", body.path("prohibitedStatus").asString());
		put(body);
	}

	// ---- Then: coverage

	@Then("the coverage answers {int}")
	public void answers(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the coverage answers {int} naming {string}")
	public void answersNaming(int status, String field) throws Exception {
		answers(status);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("invalidFields").valueStream()
			.map(JsonNode::asString)).contains(field);
	}

	@Then("the approved ABBs grew by {int} and the ABBs without coverage by {int}")
	public void summaryGrew(int approved, int uncovered) throws Exception {
		this.result = body();
		assertThat(this.result.path("approvedAbbCount").asInt() - this.before.path("approvedAbbCount").asInt())
			.isEqualTo(approved);
		assertThat(this.result.path("uncoveredAbbCount").asInt() - this.before.path("uncoveredAbbCount").asInt())
			.isEqualTo(uncovered);
	}

	@Then("the gap rate is the rounded share of the ABBs without coverage")
	public void gapRate() {
		int approved = this.result.path("approvedAbbCount").asInt();
		int uncovered = this.result.path("uncoveredAbbCount").asInt();
		double expected = BigDecimal.valueOf(uncovered * 100L)
			.divide(BigDecimal.valueOf(approved), 1, RoundingMode.HALF_UP)
			.doubleValue();
		assertThat(this.result.path("gapRate").asDouble()).isEqualTo(expected);
	}

	@Then("the coverage lists {string} and {string} as gaps")
	public void listsGaps(String first, String second) throws Exception {
		for (String name : List.of(first, second)) {
			assertThat(row(name).path("covered").asBoolean()).as(name).isFalse();
		}
	}

	@Then("{string} is covered with {int} conforming entities, {int} entities via SBB and {int} implementing SBBs")
	public void covered(String name, int conforming, int via, int implementing) throws Exception {
		JsonNode row = row(name);
		assertThat(row.path("covered").asBoolean()).isTrue();
		assertThat(row.path("conformingCount").asInt()).isEqualTo(conforming);
		assertThat(row.path("viaSbbCount").asInt()).isEqualTo(via);
		assertThat(row.path("implementingSbbCount").asInt()).isEqualTo(implementing);
	}

	@Then("{string} is a gap with {int} implementing SBBs")
	public void gap(String name, int implementing) throws Exception {
		JsonNode row = row(name);
		assertThat(row.path("covered").asBoolean()).isFalse();
		assertThat(row.path("implementingSbbCount").asInt()).isEqualTo(implementing);
	}

	@Then("{string} is not listed in the coverage")
	public void notListed(String name) throws Exception {
		assertThat(this.response.statusCode()).isEqualTo(200);
		assertThat(body().path("items").valueStream().map((row) -> row.path("abb").path("name").asString()))
			.doesNotContain(name);
	}

	@Then("the detail lists the implementing SBB {string}, the conforming entity {string} and the entity {string} via {string}")
	public void detail(String sbb, String conforming, String instance, String via) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode detail = body();
		assertThat(detail.path("implementingSbbs").valueStream().map((s) -> s.path("name").asString()))
			.contains(sbb);
		assertThat(detail.path("conformingEntities").valueStream().map((e) -> e.path("name").asString()))
			.contains(conforming);
		JsonNode entry = detail.path("instances")
			.valueStream()
			.filter((e) -> instance.equals(e.path("name").asString()))
			.findFirst()
			.orElseThrow();
		assertThat(entry.path("entityId").asInt()).isEqualTo(ContinuumSteps.entity(instance));
		assertThat(entry.path("via").valueStream().map((s) -> s.path("name").asString())).containsExactly(via);
	}

	@Then("the plateaus of the analysis include {string} and no realized plateau")
	public void plateausIncluded(String name) throws Exception {
		JsonNode items = body().path("items");
		assertThat(items.valueStream().map((p) -> p.path("name").asString())).contains(name);
		assertThat(items.valueStream().map((p) -> p.path("status").asString())).doesNotContain("realized");
	}

	// ---- Then: drift

	@Then("the drift answers {int}")
	public void driftAnswers(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the drift lists {string}, {string} and {string} with the prohibited product {string}")
	public void driftListsThree(String first, String second, String third, String product) throws Exception {
		for (String name : List.of(first, second, third)) {
			driftListsOne(name, product);
		}
	}

	@Then("the drift lists {string} with the prohibited product {string}")
	public void driftListsOne(String name, String product) throws Exception {
		JsonNode entry = driftEntry(name);
		assertThat(entry.path("products").valueStream()
			.anyMatch((p) -> product.equals(p.path("name").asString())
					&& "prohibited".equals(p.path("status").asString()))).isTrue();
	}

	@Then("the drift lists {string} once with {string} as prohibited before {string} as deprecated")
	public void driftBoth(String name, String prohibited, String deprecated) throws Exception {
		assertThat(body().path("items").valueStream().filter((e) -> name.equals(e.path("name").asString())).count())
			.isOne();
		JsonNode products = driftEntry(name).path("products");
		assertThat(products.get(0).path("name").asString()).isEqualTo(prohibited);
		assertThat(products.get(0).path("status").asString()).isEqualTo("prohibited");
		assertThat(products.get(1).path("name").asString()).isEqualTo(deprecated);
		assertThat(products.get(1).path("status").asString()).isEqualTo("deprecated");
	}

	@Then("the drift does not list {string}")
	public void driftNotListed(String name) throws Exception {
		assertThat(body().path("items").valueStream().map((e) -> e.path("name").asString())).doesNotContain(name);
	}

	@Then("the drift names the missing part {string}")
	public void driftMissing(String part) throws Exception {
		assertThat(body().path("missingParts").valueStream().map(JsonNode::asString)).contains(part);
	}

	@Then("the drift lists no deprecated product")
	public void noDeprecated() throws Exception {
		JsonNode drift = body();
		assertThat(drift.path("deprecatedEntityCount").asInt()).isZero();
		assertThat(drift.path("items").valueStream()
			.flatMap((e) -> e.path("products").valueStream())
			.map((p) -> p.path("status").asString())).doesNotContain("deprecated");
	}

	// ---- Then: continuum model

	@Then("the continuum model request answers {int}")
	public void modelAnswers(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the continuum model request is rejected with 422 naming {string}")
	public void modelRejected(String part) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("invalidFields").valueStream()
			.map(JsonNode::asString)).contains(part);
	}

	@Then("the continuum model names the deprecated value {string}")
	public void modelNames(String value) throws Exception {
		assertThat(get(MODEL, shared().viewer()).path("deprecatedStatus").path("value").asString()).isEqualTo(value);
	}

	// ---- helpers

	private JsonNode get(String path, RepositoryInstance.Session session) throws Exception {
		HttpResponse<String> read = shared().send("GET", path, null, session);
		assertThat(read.statusCode()).as(read.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(read.body());
	}

	private JsonNode body() throws Exception {
		return JsonMapper.shared().readTree(this.response.body());
	}

	/** The row of the ABB: the coverage of the last request, or a query by its name. */
	private JsonNode row(String name) throws Exception {
		JsonNode page = (this.response != null && this.response.statusCode() == 200
				&& this.response.uri().getPath().endsWith("/coverage")) ? body()
						: get(COVERAGE + "?q=" + encode(name), shared().architect());
		return page.path("items")
			.valueStream()
			.filter((row) -> name.equals(row.path("abb").path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(name + " is not in the coverage: " + page));
	}

	private JsonNode driftEntry(String name) throws Exception {
		return body().path("items")
			.valueStream()
			.filter((entry) -> name.equals(entry.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(name + " is not in the drift: " + this.response.body()));
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	private void create(String name, String status) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "abb").put("name", name);
		body.putArray("properties")
			.add(property("Continuum Level", "organization"))
			.add(property("Maturity Level", "established"))
			.add(property("ABB Governance Status", status));
		HttpResponse<String> created = shared().post(LIBRARY, body.toString(), shared().architect(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		ContinuumSteps.remember(name, JsonMapper.shared().readTree(created.body()).path("entityId").asInt());
	}

	private void application(String name) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("entities")
			.addObject()
			.put("name", name)
			.put("metatypeId", shared().oidc().single("SELECT id::text FROM metatypes WHERE name = 'Application Component'"));
		HttpResponse<String> created = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(200);
		ContinuumSteps.remember(name, JsonMapper.shared().readTree(created.body()).path("items").get(0).path("id").asInt());
	}

	private void connect(String type, String source, String target) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("connections")
			.addObject()
			.put("connectionMetatypeId", shared().oidc().single("SELECT id::text FROM metatypes WHERE name = '" + type + "'"))
			.put("sourceId", ContinuumSteps.entity(source))
			.put("targetId", ContinuumSteps.entity(target));
		HttpResponse<String> written = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
	}

	private ObjectNode property(String name, String value) throws Exception {
		return JsonMapper.shared()
			.createObjectNode()
			.put("propertyDefId", shared().oidc().single("SELECT id::text FROM property_definitions WHERE name = '" + name + "'"))
			.put("value", value);
	}

	private void target(String plateau, String solution) throws Exception {
		if (!"0".equals(shared().oidc().single("SELECT count(*) FROM plateaus WHERE name = '" + plateau + "'"))) {
			return;
		}
		String baseline = shared().oidc().single("SELECT id::text FROM plateaus WHERE status = 'baseline'");
		String id = UUID.randomUUID().toString();
		shared().oidc().update("INSERT INTO plateaus (id, name, status, succeeds, basis, created_by) VALUES ('" + id + "', '"
				+ plateau + "', 'target', '" + baseline + "', 'catalog', (SELECT min(id) FROM persons))");
		shared().oidc().update("INSERT INTO solutions (id, name, status, from_plateau_id, to_plateau_id, owner_id, created_by) "
				+ "VALUES (gen_random_uuid(), '" + solution + "', 'approved', '" + baseline + "', '" + id + "', "
				+ "(SELECT min(id) FROM persons), (SELECT min(id) FROM persons))");
	}

	private void retire(String solution, int entity) throws Exception {
		shared().oidc().update("INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by) "
				+ "VALUES (gen_random_uuid(), (SELECT id FROM solutions WHERE name = '" + solution + "'), 'retiring', "
				+ entity + ", (SELECT min(id) FROM persons))");
	}

	private String plateau(String name) throws Exception {
		return shared().oidc().single("SELECT id::text FROM plateaus WHERE name = '" + name + "'");
	}

	/** The current parts of the continuum model as the body of a write. */
	private ObjectNode currentModel() throws Exception {
		HttpResponse<String> current = shared().send("GET", MODEL, null, shared().metamodelAdmin());
		JsonNode model = JsonMapper.shared().readTree(current.body());
		ObjectNode body = JsonMapper.shared().createObjectNode();
		model.properties().forEach((entry) -> {
			if (entry.getValue().isObject()) {
				entry.getValue().properties()
					.stream()
					.filter((field) -> field.getKey().endsWith("Id") && !field.getValue().isNull())
					.forEach((field) -> body.put(entry.getKey(), field.getValue().asString()));
			}
		});
		this.etag = current.headers().firstValue("ETag").orElseThrow();
		return body;
	}

	private String etag;

	private void put(ObjectNode body) throws Exception {
		this.response = shared().send("PUT", MODEL, body.toString(), shared().metamodelAdmin(),
				Map.of("If-Match", this.etag));
	}

}
