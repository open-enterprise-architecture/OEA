package io.oea.steps.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.metamodel.MetamodelInstance;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Steps for features/metamodel/metamodel-export.feature. The scenarios share one new instance and its logins.
 */
public class MetamodelExportSteps {

	private static MetamodelInstance shared;

	private HttpResponse<String> response;

	@Given("a new instance for the export with a metamodel administrator and a viewer logged in through the IdP")
	public void instance() throws Exception {
		synchronized (MetamodelExportSteps.class) {
			if (shared == null) {
				shared = MetamodelInstance.start();
				shared.oidc().update("""
						INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
						VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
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

	@Given("the starter package {string} has been imported for the export")
	public void importStarter(String packageId) throws Exception {
		if (!"0".equals(shared.oidc().single("SELECT count(*)::text FROM metatypes WHERE source_package_id = '"
				+ packageId + "'"))) {
			return;
		}
		HttpResponse<String> imported = shared.post("/api/v1/metamodel/starter-packages/" + packageId + "/import", "",
				shared.metamodelAdmin());
		assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
	}

	@Given("the organization created the entity type {string} based on {string}")
	public void ownType(String name, String base) throws Exception {
		if ("0".equals(shared.oidc().single("SELECT count(*)::text FROM metatypes WHERE name = '" + name + "'"))) {
			shared.oidc().update("INSERT INTO metatypes (id, config_id, name, base_metatype_id) VALUES ('"
					+ UUID.randomUUID() + "', '00000000-0000-0000-0000-000000000001', '" + name
					+ "', (SELECT id FROM metatypes WHERE name = '" + base + "'))");
		}
	}

	@When("the metamodel administrator exports the metamodel with {string}")
	public void administratorExports(String query) throws Exception {
		this.response = shared.get("/api/v1/metamodel/export" + (query.isEmpty() ? "" : "?" + query),
				shared.metamodelAdmin());
	}

	@When("the viewer exports the metamodel with {string}")
	public void viewerExports(String query) throws Exception {
		this.response = shared.get("/api/v1/metamodel/export" + (query.isEmpty() ? "" : "?" + query),
				shared.viewer());
	}

	@Then("the export is downloaded as {string} under a name like {string}")
	public void downloaded(String contentType, String pattern) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(this.response.headers().firstValue("Content-Type").orElseThrow()).startsWith(contentType);
		String disposition = this.response.headers().firstValue("Content-Disposition").orElseThrow();
		String today = LocalDate.now(ZoneOffset.UTC).toString();
		assertThat(disposition).isEqualTo("attachment; filename=\"" + pattern.replace("<date>", today) + "\"");
		assertThat(this.response.headers().firstValue("Cache-Control").orElseThrow()).isEqualTo("no-store");
	}

	@Then("the file starts with a comment naming the instance {string}")
	public void comment(String slug) {
		assertThat(this.response.body().lines().findFirst().orElseThrow())
			.startsWith("# OEA metamodel export | instance: " + slug + " | exported: ");
	}

	@Then("the file holds the metatype {string} with the scope {string} and the package {string}")
	public void holdsImported(String name, String scope, String packageId) {
		JsonNode type = metatype(name);
		assertThat(type.path("scope").asString()).isEqualTo(scope);
		assertThat(type.path("packageId").asString()).isEqualTo(packageId);
	}

	@Then("the file holds the metatype {string} with the scope {string}")
	public void holds(String name, String scope) {
		JsonNode type = metatype(name);
		assertThat(type.path("scope").asString()).isEqualTo(scope);
		assertThat(type.has("packageId")).isFalse();
	}

	@Then("the file holds no metatype {string}")
	public void holdsNot(String name) {
		assertThat(file().path("metatypes").valueStream().map((type) -> type.path("name").asString()))
			.doesNotContain(name);
	}

	@Then("the file lists the package {string}")
	public void lists(String packageId) {
		assertThat(file().path("packages").valueStream().map((entry) -> entry.path("packageId").asString()))
			.contains(packageId);
	}

	@Then("the audit trail contains an export of the format {string} and the content {string}")
	public void audited(String format, String content) throws Exception {
		assertThat(shared.oidc().audit("metamodel.exported", "\"format\": \"" + format + "\"",
				"\"content\": \"" + content + "\"")).isPositive();
	}

	@Then("the JSON file and the YAML file hold the same data")
	public void sameData() throws Exception {
		JsonNode json = JsonMapper.shared().readTree(this.response.body());
		HttpResponse<String> yaml = shared.get("/api/v1/metamodel/export?format=yaml", shared.metamodelAdmin());
		JsonNode fromYaml = YAMLMapper.shared().readTree(yaml.body());
		assertThat(withoutTime(json)).isEqualTo(withoutTime(fromYaml));
	}

	@Then("the export is rejected with {int} as a problem")
	public void rejectedAsProblem(int status) {
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(this.response.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/problem+json");
	}

	@Then("the export is rejected with {int} and no file is sent")
	public void rejectedWithoutFile(int status) {
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(this.response.headers().firstValue("Content-Disposition")).isEmpty();
	}

	private JsonNode file() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		String type = this.response.headers().firstValue("Content-Type").orElseThrow();
		return type.startsWith("application/json") ? JsonMapper.shared().readTree(this.response.body())
				: YAMLMapper.shared().readTree(this.response.body());
	}

	private JsonNode metatype(String name) {
		List<JsonNode> types = file().path("metatypes")
			.valueStream()
			.filter((type) -> name.equals(type.path("name").asString()))
			.toList();
		assertThat(types).hasSize(1);
		return types.get(0);
	}

	private static JsonNode withoutTime(JsonNode file) {
		tools.jackson.databind.node.ObjectNode copy = (tools.jackson.databind.node.ObjectNode) file.deepCopy();
		copy.remove("exportedAt");
		return copy;
	}

}
