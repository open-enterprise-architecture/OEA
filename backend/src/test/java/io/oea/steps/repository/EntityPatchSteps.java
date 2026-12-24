package io.oea.steps.repository;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import io.oea.testsupport.repository.RepositoryInstance.Session;
import java.net.http.HttpResponse;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/repository/entity-patch.feature (us-174-edit-in-properties-panel), on the instance of
 * {@link EntitySteps}: the change of one entity by its ID with the version it was read in.
 */
public class EntityPatchSteps {

	private HttpResponse<String> response;

	@When("the enterprise architect changes {string} with the version {int} to the description {string}")
	public void description(String externalId, int version, String description) throws Exception {
		patch(externalId, "\"" + version + "\"", shared().architect(),
				JsonMapper.shared().createObjectNode().put("description", description));
	}

	@When("the enterprise architect changes {string} without a version to the description {string}")
	public void withoutVersion(String externalId, String description) throws Exception {
		patch(externalId, null, shared().architect(),
				JsonMapper.shared().createObjectNode().put("description", description));
	}

	@When("the viewer changes {string} with the version {int} to the description {string}")
	public void viewer(String externalId, int version, String description) throws Exception {
		patch(externalId, "\"" + version + "\"", shared().viewer(),
				JsonMapper.shared().createObjectNode().put("description", description));
	}

	@When("the enterprise architect changes {string} with the version {int} to the description {string} and the {string} {string}")
	public void descriptionAndValue(String externalId, int version, String description, String property, String value)
			throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("description", description);
		body.putArray("properties").addObject().put("propertyDefId", propertyId(property)).put("value", value);
		patch(externalId, "\"" + version + "\"", shared().architect(), body);
	}

	@When("the enterprise architect changes {string} with the version {int} to the {string} {string}")
	public void value(String externalId, int version, String property, String value) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		body.putArray("properties").addObject().put("propertyDefId", propertyId(property)).put("value", value);
		patch(externalId, "\"" + version + "\"", shared().architect(), body);
	}

	@When("the enterprise architect changes {string} with the version {int} to a name of {int} characters")
	public void name(String externalId, int version, int length) throws Exception {
		patch(externalId, "\"" + version + "\"", shared().architect(),
				JsonMapper.shared().createObjectNode().put("name", "n".repeat(length)));
	}

	@Then("the change is answered with {int}")
	public void status(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the change is answered with 200 and the version {int}")
	public void statusAndVersion(int version) throws Exception {
		status(200);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("version").asInt()).isEqualTo(version);
		assertThat(this.response.headers().firstValue("ETag")).hasValue("\"" + version + "\"");
	}

	@Then("the history of version {int} of {string} contains the previous {string} {string} and the description")
	public void history(int version, String externalId, String property, String value) throws Exception {
		String entity = "(SELECT id FROM entities WHERE external_id = '" + externalId + "')";
		assertThat(shared().oidc().column("SELECT field_name FROM entity_system_field_history WHERE entity_id = " + entity
				+ " AND entity_version = " + version)).containsExactly("description");
		assertThat(shared().oidc().column("""
				SELECT d.name || '=' || h.value_enum FROM entity_property_value_history h
				JOIN property_definitions d ON d.id = h.property_def_id
				WHERE h.entity_id = %s AND h.entity_version = %d""".formatted(entity, version)))
			.containsExactly(property + "=" + value);
	}

	private void patch(String externalId, String ifMatch, Session session, ObjectNode body) throws Exception {
		String id = shared().oidc().single("SELECT id FROM entities WHERE external_id = '" + externalId + "'");
		this.response = shared().send("PATCH", "/api/v1/entities/" + id, body.toString(), session,
				(ifMatch != null) ? Map.of("If-Match", ifMatch) : Map.of());
	}

	private static String propertyId(String name) throws Exception {
		return shared().oidc().single("SELECT id::text FROM property_definitions WHERE name = '" + name + "'");
	}

	private static RepositoryInstance shared() {
		return EntitySteps.shared();
	}

}
