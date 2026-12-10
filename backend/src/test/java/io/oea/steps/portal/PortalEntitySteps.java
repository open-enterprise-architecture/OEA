package io.oea.steps.portal;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.ParameterType;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.steps.catalog.CatalogSteps;
import io.oea.testsupport.repository.RepositoryInstance;
import io.oea.testsupport.repository.RepositoryInstance.Session;
import java.net.http.HttpResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Steps for features/portal/portal-entity-view.feature (us-071-portal-entity-view), on the instance of
 * {@link CatalogSteps} and the sessions of {@link PortalSteps}. Entities are created with SQL and addressed by their
 * names, which are unique per scenario.
 */
public class PortalEntitySteps {

	private static final String PORTAL = "/api/v1/portal/entities/";

	private HttpResponse<String> response;

	@ParameterType("portal reader|enterprise architect|person without role")
	public Session entityReader(String role) throws Exception {
		return switch (role) {
			case "portal reader" -> PortalSteps.portalReader();
			case "person without role" -> PortalSteps.personWithoutRole();
			default -> instance().architect();
		};
	}

	@Given("the portal entities {string} exist")
	public void exist(String name) throws Exception {
		create(name);
	}

	@Given("the portal entities {string} and {string} exist")
	public void exist(String first, String second) throws Exception {
		create(first);
		create(second);
	}

	@Given("{string} serves {string}")
	public void serves(String source, String target) throws Exception {
		String flow = instance().oidc()
			.single("""
					INSERT INTO entities (metatype_id, name, created_by)
					VALUES ((SELECT id FROM metatypes WHERE name = 'Data Flow'), 'Flow %1$s to %2$s', (SELECT min(id) FROM persons))
					RETURNING id::text""".formatted(quote(source), quote(target)));
		instance().oidc()
			.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (%s, %s, %s)"
				.formatted(flow, id(source), id(target)));
	}

	@Given("the portal entity {string} is deleted")
	public void delete(String name) throws Exception {
		instance().oidc()
			.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE id = " + id(name));
	}

	@Given("the property {string} of {string} is restricted to the enterprise architect")
	public void restricted(String property, String entity) throws Exception {
		String metatype = instance().oidc().single("SELECT metatype_id::text FROM entities WHERE id = " + id(entity));
		String definition = instance().oidc().single("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES ('%1$s', 'pv_%2$s', 'string', 'role-restricted') RETURNING id::text"""
			.formatted(quote(property), Integer.toHexString(property.hashCode() & 0xfffffff)));
		instance().oidc().update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES ('%s', '%s', 'optional', DATE '2026-01-01', 'organization')""".formatted(metatype, definition));
		instance().oidc()
			.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES ('%s', 'enterprise-architect', 'read')"
				.formatted(definition));
		instance().oidc()
			.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (%s, '%s', '900')"
				.formatted(id(entity), definition));
	}

	@When("the {entityReader} reads the portal entity {string}")
	public void read(Session session, String name) throws Exception {
		this.response = instance().oidc().get(PORTAL + id(name), session.token());
	}

	@When("the portal reader reads the portal entity with the ID {int}")
	public void readId(int id) throws Exception {
		this.response = instance().oidc().get(PORTAL + id, PortalSteps.portalReader().token());
	}

	@When("the portal reader lists the outgoing {string} connections of {string}")
	public void list(String type, String name) throws Exception {
		list(type, name, null);
	}

	@When("the portal reader lists the outgoing {string} connections of {string} with {word}")
	public void list(String type, String name, String parameter) throws Exception {
		String metatype = instance().oidc().single("SELECT id::text FROM metatypes WHERE name = '" + quote(type) + "'");
		this.response = instance().oidc()
			.get(PORTAL + id(name) + "/connections?direction=outgoing&metatypeId=" + metatype
					+ ((parameter != null) ? "&" + parameter : ""),
					PortalSteps.portalReader().token());
	}

	@Then("the portal entity request is answered with {int}")
	public void answered(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the portal entity request is answered with the entity or 404")
	public void answeredOrNotFound() {
		assertThat(this.response.statusCode()).as(this.response.body()).isIn(200, 404);
	}

	@Then("the portal entity answer has the name {string}, a version, a last change and {int} outgoing {string} connection")
	public void answer(String name, int count, String type) {
		JsonNode body = body(200);
		assertThat(body.path("name").asString()).isEqualTo(name);
		assertThat(body.path("version").asInt()).isPositive();
		assertThat(body.path("changedAt").asString()).isNotBlank();
		boolean found = false;
		for (JsonNode entry : body.path("connectionCounts")) {
			if (entry.path("metatype").path("name").asString().equals(type)
					&& entry.path("direction").asString().equals("outgoing")) {
				assertThat(entry.path("count").asInt()).isEqualTo(count);
				found = true;
			}
		}
		assertThat(found).isTrue();
	}

	@Then("the property {string} is redacted without a value")
	public void redacted(String property) {
		JsonNode value = value(property);
		assertThat(value.path("redacted").asBoolean()).isTrue();
		assertThat(value.path("valueText").isNull()).isTrue();
	}

	@Then("the property {string} has the value {string}")
	public void hasValue(String property, String expected) {
		JsonNode value = value(property);
		assertThat(value.path("redacted").asBoolean()).isFalse();
		assertThat(value.path("valueText").asString()).isEqualTo(expected);
	}

	@Then("the portal connection list names {string}")
	public void names(String other) {
		JsonNode items = body(200).path("items");
		assertThat(items).hasSize(1);
		assertThat(items.get(0).path("otherEnd").path("name").asString()).isEqualTo(other);
	}

	private JsonNode value(String property) {
		for (JsonNode value : body(200).path("properties")) {
			if (value.path("propertyName").asString().equals(property)) {
				return value;
			}
		}
		throw new AssertionError("no property " + property + " in " + this.response.body());
	}

	private JsonNode body(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		return JsonMapper.shared().readTree(this.response.body());
	}

	private static void create(String name) throws Exception {
		instance().oidc().update("""
				INSERT INTO entities (metatype_id, name, created_by)
				VALUES ((SELECT id FROM metatypes WHERE name = 'Application Component'), '%s', (SELECT min(id) FROM persons))"""
			.formatted(quote(name)));
	}

	private static String id(String name) throws Exception {
		return instance().oidc().single("SELECT id::text FROM entities WHERE name = '" + quote(name) + "'");
	}

	private static String quote(String text) {
		return text.replace("'", "''");
	}

	private static RepositoryInstance instance() {
		return CatalogSteps.shared();
	}

}
