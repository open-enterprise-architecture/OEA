package io.oea.steps.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import io.oea.testsupport.repository.RepositoryInstance.Session;
import java.net.http.HttpResponse;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Steps for features/catalog/catalog-update.feature (us-174-edit-in-properties-panel): the change of name and
 * description of a catalog, on the instance of {@link CatalogSteps}.
 */
public class CatalogUpdateSteps {

	private HttpResponse<String> response;

	@When("the {role} renames the catalog {string} to {string} with the description {string}")
	public void rename(Session session, String catalog, String name, String description) throws Exception {
		update(session, catalog, name, description);
	}

	@When("the enterprise architect renames the catalog {string} to {string} with a description of {int} characters")
	public void renameWithLength(String catalog, String name, int length) throws Exception {
		update(shared().architect(), catalog, name, "d".repeat(length));
	}

	@Then("the catalog change is answered with {int}")
	public void status(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the catalog change is answered with 200 and the version {int}")
	public void statusAndVersion(int version) throws Exception {
		status(200);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("version").asInt()).isEqualTo(version);
	}

	@Then("the catalog change is answered with 422 naming {string}")
	public void invalid(String field) throws Exception {
		status(422);
		JsonNode body = JsonMapper.shared().readTree(this.response.body());
		assertThat(body.path("invalidFields").get(0).asString()).isEqualTo(field);
	}

	@Then("the catalog {string} has the description {string}")
	public void description(String name, String description) throws Exception {
		assertThat(shared().oidc().single("SELECT description FROM catalogs WHERE name = '" + name + "'"))
			.isEqualTo(description);
	}

	private void update(Session session, String catalog, String name, String description) throws Exception {
		String id = shared().oidc().single("SELECT id::text FROM catalogs WHERE name = '" + catalog + "'");
		String version = shared().oidc().single("SELECT version::text FROM catalogs WHERE name = '" + catalog + "'");
		this.response = shared().send("PUT", "/api/v1/catalogs/" + id,
				JsonMapper.shared().createObjectNode().put("name", name).put("description", description).put("scope", "instance").toString(),
				session, Map.of("If-Match", "\"" + version + "\""));
	}

	private static RepositoryInstance shared() {
		return CatalogSteps.shared();
	}

}
