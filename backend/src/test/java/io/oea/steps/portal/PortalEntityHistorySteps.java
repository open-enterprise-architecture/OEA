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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Steps for features/portal/portal-entity-lineage-history.feature (us-071-portal-entity-lineage-history), on the instance
 * of {@link CatalogSteps} and the sessions of {@link PortalSteps}. Entities are created with SQL and addressed by their
 * names, which are unique per scenario. The lineage model of the instance is set once, with metatypes created for it.
 */
public class PortalEntityHistorySteps {

	private static final String PORTAL = "/api/v1/portal/entities/";

	private HttpResponse<String> response;

	@ParameterType("portal reader|enterprise architect|person without role")
	public Session historyReader(String role) throws Exception {
		return switch (role) {
			case "portal reader" -> PortalSteps.portalReader();
			case "person without role" -> PortalSteps.personWithoutRole();
			default -> instance().architect();
		};
	}

	@Given("the portal history entity {string} with 3 versions by Kurt and Michael")
	public void history(String name) throws Exception {
		String kurt = person("Kurt");
		String michael = person("Michael");
		String id = instance().oidc().single("""
				INSERT INTO entities (metatype_id, name, description, version, created_by)
				VALUES ((SELECT id FROM metatypes WHERE name = 'Application Component'), '%s', 'Core CRM', 3, %s)
				RETURNING id::text""".formatted(quote(name), kurt));
		instance().oidc().update("""
				INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at) VALUES
				(%1$s, 1, %2$s, TIMESTAMPTZ '2026-11-02 09:00:00+00'),
				(%1$s, 2, %3$s, TIMESTAMPTZ '2026-11-02 10:00:00+00'),
				(%1$s, 3, %2$s, TIMESTAMPTZ '2026-11-02 11:00:00+00')""".formatted(id, kurt, michael));
		instance().oidc().update("""
				INSERT INTO entity_system_field_history (entity_id, entity_version, field_name, old_value, new_value, changed_by)
				VALUES (%s, 2, 'description', '', 'Core CRM', %s)""".formatted(id, michael));
	}

	@Given("the portal history entity {string} is deleted")
	public void delete(String name) throws Exception {
		instance().oidc()
			.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE id = " + id(name));
	}

	@Given("the portal lineage of {string} to {string} to {string} carrying {string}")
	public void lineage(String first, String second, String third, String object) throws Exception {
		lineageModel();
		int a = element(first, "Application Component");
		int b = element(second, "Application Component");
		int c = element(third, "Application Component");
		int data = element(object, "Portal Lineage Data Object");
		int flowOne = connection("Data Flow", a, b);
		connection("Portal Lineage Carries Data", flowOne, data);
		int flowTwo = connection("Data Flow", b, c);
		connection("Portal Lineage Carries Data", flowTwo, data);
	}

	@When("the {historyReader} reads the portal history of {string}")
	public void read(Session session, String name) throws Exception {
		this.response = instance().oidc().get(PORTAL + id(name) + "/history", session.token());
	}

	@When("the portal reader reads the portal history of {string} with the page size {int}")
	public void readPageSize(String name, int size) throws Exception {
		this.response = instance().oidc()
			.get(PORTAL + id(name) + "/history?pageSize=" + size, PortalSteps.portalReader().token());
	}

	@When("the portal reader reads the portal history of {string} from {string} to {string}")
	public void readPeriod(String name, String from, String to) throws Exception {
		this.response = instance().oidc()
			.get(PORTAL + id(name) + "/history?from=" + from + "&to=" + to, PortalSteps.portalReader().token());
	}

	@When("the portal reader reads the version {int} of {string}")
	public void readVersion(int version, String name) throws Exception {
		this.response = instance().oidc()
			.get(PORTAL + id(name) + "/versions/" + version, PortalSteps.portalReader().token());
	}

	@When("the portal reader compares the versions {int} and {int} of {string}")
	public void compare(int from, int to, String name) throws Exception {
		this.response = instance().oidc()
			.get(PORTAL + id(name) + "/diff?from=" + from + "&to=" + to, PortalSteps.portalReader().token());
	}

	@When("the {historyReader} queries the lineage of {string} downstream")
	public void lineageDownstream(Session session, String name) throws Exception {
		this.response = instance().oidc().get(PORTAL + id(name) + "/lineage?direction=downstream", session.token());
	}

	@When("the portal reader queries the lineage of {string} with the depth {int}")
	public void lineageDepth(String name, int depth) throws Exception {
		this.response = instance().oidc()
			.get(PORTAL + id(name) + "/lineage?maxDepth=" + depth, PortalSteps.portalReader().token());
	}

	@When("the portal reader queries the lineage of the first flow of {string}")
	public void lineageOfFlow(String name) throws Exception {
		String flow = instance().oidc()
			.single("SELECT entity_id::text FROM entity_connections WHERE source_entity_id = " + id(name)
					+ " ORDER BY entity_id LIMIT 1");
		this.response = instance().oidc().get(PORTAL + flow + "/lineage", PortalSteps.portalReader().token());
	}

	@Then("the portal history request is answered with {int}")
	public void answered(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the portal history problem names the field {string}")
	public void names(String field) {
		JsonNode fields = JsonMapper.shared().readTree(this.response.body()).path("invalidFields");
		assertThat(fields.valueStream().map(JsonNode::asString).toList()).contains(field);
	}

	@Then("the portal history lists the versions 3, 2 and 1 and the actors Kurt and Michael")
	public void listed() {
		JsonNode body = body();
		List<Integer> versions = new ArrayList<>();
		body.path("versions").forEach((version) -> versions.add(version.path("version").asInt()));
		assertThat(versions).containsExactly(3, 2, 1);
		List<String> actors = new ArrayList<>();
		body.path("actors").forEach((actor) -> actors.add(actor.path("name").asString()));
		assertThat(actors).containsExactlyInAnyOrder("Kurt", "Michael");
		assertThat(body.path("openIssues")).isEmpty();
	}

	@Then("the portal diff lists the field {string} from nothing to {string}")
	public void diff(String field, String value) {
		JsonNode change = body().path("changes").get(0);
		assertThat(change.path("field").asString()).isEqualTo(field);
		assertThat(change.path("oldValue").isNull()).isTrue();
		assertThat(change.path("newValue").asString()).isEqualTo(value);
	}

	@Then("the portal lineage has the nodes {string} at depth {int} and {string} at depth {int}")
	public void nodes(String first, int firstDepth, String second, int secondDepth) {
		List<String> nodes = new ArrayList<>();
		body().path("nodes").forEach((node) -> nodes.add(node.path("name").asString() + ":" + node.path("depth").asInt()));
		assertThat(nodes).containsExactlyInAnyOrder(first + ":" + firstDepth, second + ":" + secondDepth);
	}

	private JsonNode body() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(this.response.body());
	}

	/** The data object and carries-data metatypes of the model are created once, the flow type is the starter's. */
	private static void lineageModel() throws Exception {
		instance().oidc().update("""
				INSERT INTO metatypes (config_id, name, is_connection)
				SELECT '00000000-0000-0000-0000-000000000001', n.name, n.connection
				FROM (VALUES ('Portal Lineage Data Object', false), ('Portal Lineage Carries Data', true)) AS n (name, connection)
				WHERE NOT EXISTS (SELECT 1 FROM metatypes WHERE name = n.name)""");
		instance().oidc().update("""
				UPDATE lineage_model SET
				    data_object_metatype_id = (SELECT id FROM metatypes WHERE name = 'Portal Lineage Data Object'),
				    data_flow_metatype_id = (SELECT id FROM metatypes WHERE name = 'Data Flow'),
				    carries_data_metatype_id = (SELECT id FROM metatypes WHERE name = 'Portal Lineage Carries Data')""");
	}

	private static int element(String name, String type) throws Exception {
		return Integer.parseInt(instance().oidc().single("""
				INSERT INTO entities (metatype_id, name, created_by)
				VALUES ((SELECT id FROM metatypes WHERE name = '%s'), '%s', (SELECT min(id) FROM persons))
				RETURNING id::text""".formatted(quote(type), quote(name))));
	}

	private static int connection(String type, int source, int target) throws Exception {
		int id = element("Link " + UUID.randomUUID(), type);
		instance().oidc()
			.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (%d, %d, %d)"
				.formatted(id, source, target));
		return id;
	}

	private static String person(String name) throws Exception {
		return instance().oidc()
			.single("INSERT INTO persons (name, email) VALUES ('%s', '%s') RETURNING id::text".formatted(name,
					name.toLowerCase() + "-" + UUID.randomUUID() + "@example.org"));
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
