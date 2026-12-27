package io.oea.steps.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.metamodel.MetamodelInstance;
import io.oea.testsupport.metamodel.TestPackages;
import java.net.http.HttpResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/metamodel/package-import.feature. All scenarios share one instance and one
 * login (the IdP accepts a TOTP code only once); each scenario uses its own package identifiers.
 */
public class PackageImportSteps {

	private static final String IMPORT = "/api/v1/metamodel/import";

	private static MetamodelInstance shared;

	private HttpResponse<String> response;

	@Given("a running instance with a metamodel administrator logged in through the IdP")
	public void instance() throws Exception {
		synchronized (PackageImportSteps.class) {
			if (shared == null) {
				shared = MetamodelInstance.start("--oea.metamodel.import.max-size=64KB");
			}
		}
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	@When("the metamodel administrator imports a file that is not valid JSON")
	public void faultyJson() throws Exception {
		this.response = shared.post(IMPORT, "{\n  \"packageId\": \"faulty\",\n  oops\n}", shared.metamodelAdmin());
	}

	@When("the metamodel administrator imports the package {string} with a metatype without a name")
	public void withoutName(String packageId) throws Exception {
		ObjectNode pkg = TestPackages.pkg(packageId, 1);
		((ObjectNode) pkg.withArray("metatypes").get(0)).remove("name");
		this.response = shared.post(IMPORT, pkg.toString(), shared.metamodelAdmin());
	}

	@When("the metamodel administrator imports the package {string} with more than 64 KB")
	public void tooLarge(String packageId) throws Exception {
		ObjectNode pkg = TestPackages.pkg(packageId, 1).put("sourceInstanceId", "x".repeat(70 * 1024));
		this.response = shared.post(IMPORT, pkg.toString(), shared.metamodelAdmin());
	}

	@When("the metamodel administrator imports the package {string} with shape assignments")
	public void withShapeAssignments(String packageId) throws Exception {
		ObjectNode pkg = TestPackages.pkg(packageId, 1);
		pkg.putArray("shapeAssignments")
			.addObject()
			.put("viewpointKey", "landscape")
			.put("metatypeId", java.util.UUID.randomUUID().toString())
			.put("shapeKey", "box");
		this.response = shared.post(IMPORT, pkg.toString(), shared.metamodelAdmin());
	}

	@When("the metamodel administrator imports the package {string} with a label for a metatype of another package")
	public void withForeignLabel(String packageId) throws Exception {
		ObjectNode pkg = TestPackages.pkg(packageId, 1);
		// Application Component of the starter package
		pkg.withObject("i18nBundles").withObject("de").put("metatype.bcf1b833-1942-51c6-9e0b-95fd6a30677a.name", "Fremd");
		this.response = shared.post(IMPORT, pkg.toString(), shared.metamodelAdmin());
	}

	@Given("the metamodel administrator has imported the package {string} with {int} metatypes")
	@When("the metamodel administrator imports the package {string} with {int} metatypes")
	public void importPackage(String packageId, int metatypes) throws Exception {
		this.response = shared.post(IMPORT, TestPackages.pkg(packageId, metatypes).toString(), shared.metamodelAdmin());
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@When("the metamodel administrator imports the package {string} again with one metatype renamed")
	public void reimport(String packageId) throws Exception {
		ObjectNode pkg = TestPackages.pkg(packageId, 3);
		((ObjectNode) pkg.withArray("metatypes").get(1)).put("name", packageId + " Renamed");
		this.response = shared.post(IMPORT, pkg.toString(), shared.metamodelAdmin());
	}

	@When("a person without role imports the package {string} with {int} metatypes")
	public void importWithoutRole(String packageId, int metatypes) throws Exception {
		this.response = shared.post(IMPORT, TestPackages.pkg(packageId, metatypes).toString(), shared.noRole());
	}

	@When("the metamodel administrator imports the package {string} whose second metatype is named {string}")
	public void conflictingName(String packageId, String name) throws Exception {
		ObjectNode pkg = TestPackages.pkg(packageId, 2);
		((ObjectNode) pkg.withArray("metatypes").get(1)).put("name", name);
		this.response = shared.post(IMPORT, pkg.toString(), shared.metamodelAdmin());
	}

	@Then("the import is rejected with 422 naming line and column")
	public void rejectedWithLocation() {
		assertThat(this.response.statusCode()).isEqualTo(422);
		JsonNode problem = body();
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:invalid-package");
		assertThat(problem.path("location").path("line").asInt()).isEqualTo(3);
		assertThat(problem.path("location").path("column").asInt()).isPositive();
	}

	@Then("the import is rejected with 422 pointing to {string}")
	public void rejectedWithPointer(String pointer) {
		assertThat(this.response.statusCode()).isEqualTo(422);
		assertThat(body().path("pointer").asString()).isEqualTo(pointer);
	}

	@Then("the import is rejected with 422 as unsupported content")
	public void rejectedAsUnsupported() {
		assertThat(this.response.statusCode()).isEqualTo(422);
		assertThat(body().path("type").asString()).isEqualTo("urn:oea:problem:unsupported-package-content");
	}

	@Then("the import is rejected with 422 as an invalid package")
	public void rejectedAsInvalid() {
		assertThat(this.response.statusCode()).isEqualTo(422);
		assertThat(body().path("type").asString()).isEqualTo("urn:oea:problem:invalid-package");
	}

	@Then("the import is rejected with {int}")
	public void rejected(int status) {
		assertThat(this.response.statusCode()).isEqualTo(status);
	}

	@Then("no metatype of the package exists")
	public void noMetatypeOfFaultyPackage() throws Exception {
		noMetatype("faulty");
	}

	@Then("no metatype of the package {string} exists")
	public void noMetatype(String packageId) throws Exception {
		assertThat(shared.oidc().single("SELECT count(*)::text FROM metatypes WHERE source_package_id = '"
				+ packageId + "'")).isEqualTo("0");
	}

	@Then("{int} metatypes are created with scope {string} and the origin {string} {word}")
	public void created(int count, String scope, String packageId, String version) throws Exception {
		assertThat(body().path("created").asInt()).isEqualTo(count);
		assertThat(shared.oidc().column("SELECT scope || ':' || source_package_version FROM metatypes WHERE "
				+ "source_package_id = '" + packageId + "'")).hasSize(count).allMatch((scope + ":" + version)::equals);
	}

	@Then("the audit trail contains the package import and {int} metatype imports with the same batch ID")
	public void batch(int metatypes) throws Exception {
		String batchId = body().path("batchId").asString();
		assertThat(shared.oidc().audit("metamodel.package-imported", batchId)).isOne();
		assertThat(shared.oidc().audit("metamodel.metatype-imported", batchId)).isEqualTo(metatypes);
	}

	@Then("the result reports {int} created and {int} updated metatypes")
	public void counts(int created, int updated) {
		assertThat(this.response.statusCode()).isEqualTo(200);
		assertThat(body().path("created").asInt()).isEqualTo(created);
		assertThat(body().path("updated").asInt()).isEqualTo(updated);
	}

	@Then("the package {string} has {int} metatypes")
	public void metatypeCount(String packageId, int count) throws Exception {
		assertThat(shared.oidc().single("SELECT count(*)::text FROM metatypes WHERE source_package_id = '"
				+ packageId + "'")).isEqualTo(String.valueOf(count));
	}

	@Then("the import is rejected with 409 listing {string} as conflict with another package")
	public void conflict(String element) {
		assertThat(this.response.statusCode()).isEqualTo(409);
		assertThat(this.response.headers().firstValue("Content-Type")).hasValueSatisfying(
				(type) -> assertThat(type).startsWith("application/problem+json"));
		assertThat(body().path("type").asString()).isEqualTo("urn:oea:problem:package-conflict");
		JsonNode conflict = body().path("conflictList").get(0);
		assertThat(conflict.path("element").asString()).isEqualTo(element);
		assertThat(conflict.path("reason").asString()).isEqualTo("other-package");
	}

	// us-091-viewpoint-notations

	@Given("the metamodel administrator has imported the package {string} with a viewpoint {string}")
	@When("the metamodel administrator imports the package {string} with a viewpoint {string}")
	public void withViewpoint(String packageId, String name) throws Exception {
		this.response = shared.post(IMPORT, viewpointPackage(packageId, name,
				TestPackages.pkg(packageId, 1).withArray("metatypes").get(0).path("id").asString()).toString(),
				shared.metamodelAdmin());
	}

	@When("the metamodel administrator imports the package {string} with a viewpoint {string} that asks for a new parent: {word}")
	public void withAskNewParent(String packageId, String name, String value) throws Exception {
		ObjectNode pkg = viewpointPackage(packageId, name,
				TestPackages.pkg(packageId, 1).withArray("metatypes").get(0).path("id").asString());
		((ObjectNode) pkg.withArray("viewpoints").get(0)).put("askNewParent", Boolean.parseBoolean(value));
		this.response = shared.post(IMPORT, pkg.toString(), shared.metamodelAdmin());
	}

	@When("the metamodel administrator imports the package {string} with a viewpoint {string} whose default course is {string}")
	public void withDefaultRouting(String packageId, String name, String course) throws Exception {
		ObjectNode pkg = viewpointPackage(packageId, name,
				TestPackages.pkg(packageId, 1).withArray("metatypes").get(0).path("id").asString());
		if (!"omitted".equals(course)) {
			((ObjectNode) pkg.withArray("viewpoints").get(0)).put("defaultRouting", course);
		}
		this.response = shared.post(IMPORT, pkg.toString(), shared.metamodelAdmin());
	}

	@Then("the system-defined viewpoint {string} of the package {string} stores defaultRouting {word}")
	public void storesDefaultRouting(String name, String packageId, String value) throws Exception {
		assertThat(shared.oidc().single("SELECT default_routing FROM viewpoints WHERE name = '" + name
				+ "' AND source_package_id = '" + packageId + "' AND viewpoint_type = 'system-defined'")).isEqualTo(value);
	}

	@Then("the system-defined viewpoint {string} of the package {string} stores askNewParent {word}")
	public void storesAskNewParent(String name, String packageId, String value) throws Exception {
		assertThat(shared.oidc().single("SELECT ask_new_parent::text FROM viewpoints WHERE name = '" + name
				+ "' AND source_package_id = '" + packageId + "' AND viewpoint_type = 'system-defined'")).isEqualTo(value);
	}

	@When("the metamodel administrator imports the package {string} with a viewpoint that allows an unknown metatype")
	public void withUnknownType(String packageId) throws Exception {
		this.response = shared.post(IMPORT, viewpointPackage(packageId, "Unknown Type View",
				java.util.UUID.randomUUID().toString()).toString(), shared.metamodelAdmin());
	}

	@When("the metamodel administrator imports the package {string} with a viewpoint named with {int} characters")
	public void withLongName(String packageId, int length) throws Exception {
		this.response = shared.post(IMPORT, viewpointPackage(packageId, "n".repeat(length),
				TestPackages.pkg(packageId, 1).withArray("metatypes").get(0).path("id").asString()).toString(),
				shared.metamodelAdmin());
	}

	@Then("the import answer is {int}")
	public void answer(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the package {string} has the system-defined viewpoint {string} with the notation {string}")
	public void systemDefined(String packageId, String name, String notation) throws Exception {
		assertThat(shared.oidc().single("SELECT viewpoint_type || ':' || notation FROM viewpoints WHERE name = '" + name
				+ "' AND source_package_id = '" + packageId + "'")).isEqualTo("system-defined:" + notation);
	}

	@Then("the package {string} still has the system-defined viewpoint {string}")
	public void stillHas(String packageId, String name) throws Exception {
		systemDefined(packageId, name, "archimate3");
	}

	@Then("the result reports {int} created viewpoints")
	public void viewpointCounts(int created) {
		assertThat(this.response.statusCode()).isEqualTo(200);
		assertThat(body().path("viewpointsCreated").asInt()).isEqualTo(created);
	}

	private static ObjectNode viewpointPackage(String packageId, String name, String metatypeId) {
		ObjectNode pkg = TestPackages.pkg(packageId, 1);
		ObjectNode viewpoint = pkg.putArray("viewpoints").addObject();
		viewpoint.put("id", java.util.UUID.nameUUIDFromBytes((packageId + "/" + name).getBytes()).toString())
			.put("name", name)
			.put("notation", "archimate3");
		viewpoint.putArray("metatypeIds").add(metatypeId);
		viewpoint.putArray("mappings")
			.addObject()
			.put("metatypeId", metatypeId)
			.put("notationElement", "archimate:ApplicationComponent");
		return pkg;
	}

	private JsonNode body() {
		return JsonMapper.shared().readTree(this.response.body());
	}

}
