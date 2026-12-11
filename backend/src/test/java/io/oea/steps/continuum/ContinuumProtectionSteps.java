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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/continuum/continuum-building-blocks.feature (multiple refinement, restore),
 * continuum-governance.feature and imported-building-blocks.feature (us-108-sbb-governance-protection). They use the
 * instance and the entity names of {@link ContinuumSteps}; an imported entity is marked by SQL, as the content import of
 * S21 will do.
 */
public class ContinuumProtectionSteps {

	private static final String BATCH = "/api/v1/entities/batch";

	private static final String LIBRARY = "/api/v1/continuum/building-blocks";

	private HttpResponse<String> response;

	private HttpResponse<String> restoreResponse;

	private int lastDeletedConnection;

	private JsonNode lastDetails;

	private String lastCatalog;

	private String savedModel;

	private boolean overrideRole;

	private String restrictedProperty;

	private static RepositoryInstance shared() {
		return ContinuumSteps.shared();
	}

	/** Restores what a scenario changed in the continuum model, the visibility and the roles. */
	@After
	public void restore() throws Exception {
		if (shared() == null) {
			// the instance of the last scenario of a feature is closed already
			return;
		}
		if (this.savedModel != null) {
			shared().oidc().update("UPDATE continuum_model SET " + this.savedModel);
			this.savedModel = null;
		}
		if (this.restrictedProperty != null) {
			shared().oidc().update("DELETE FROM property_visibility_roles WHERE property_def_id = '" + this.restrictedProperty + "'");
			shared().oidc().update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = '"
					+ this.restrictedProperty + "'");
			this.restrictedProperty = null;
		}
		if (this.overrideRole) {
			shared().oidc().update("UPDATE authorization_roles SET overrides_property_visibility = false WHERE id = 'viewer'");
			this.overrideRole = false;
		}
	}

	// ---- multiple refinement and restore

	@Then("{string} refines {int} building blocks")
	public void refinesCount(String name, int count) throws Exception {
		assertThat(listed(name).path("refinesCount").asInt()).isEqualTo(count);
	}

	@Given("{string} is deleted with its connections")
	public void deleted(String name) throws Exception {
		delete(ContinuumSteps.entity(name));
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@When("Kurt restores the deleted {string}")
	public void restores(String name) throws Exception {
		this.restoreResponse = undelete(ContinuumSteps.entity(name));
	}

	@Given("the deleted connection {string}")
	public void deletedConnection(String key) throws Exception {
		String[] ends = key.split(" refines ");
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("connections").addObject().put("connectionMetatypeId", metatype("Refines"))
			.put("sourceId", ContinuumSteps.entity(ends[0])).put("targetId", ContinuumSteps.entity(ends[1]));
		HttpResponse<String> written = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
		int id = JsonMapper.shared().readTree(written.body()).path("items").get(0).path("id").asInt();
		ContinuumSteps.remember(key, id);
		delete(id);
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		this.lastDeletedConnection = id;
	}

	@When("Kurt restores the deleted connection")
	public void restoresConnection() throws Exception {
		this.restoreResponse = undelete(this.lastDeletedConnection);
		this.response = this.restoreResponse;
	}

	@Then("the refinement {string} is restored")
	public void connectionRestored(String key) throws Exception {
		assertThat(this.restoreResponse.statusCode()).as(this.restoreResponse.body()).isEqualTo(200);
		assertThat(shared().oidc().single("SELECT (deleted_at IS NULL)::text FROM entities WHERE id = "
				+ ContinuumSteps.entity(key))).isEqualTo("true");
	}

	@Then("the refinement {string} stays deleted with the reason {string}")
	public void connectionStaysDeleted(String key, String reason) throws Exception {
		JsonNode notRestored = JsonMapper.shared().readTree(this.restoreResponse.body()).path("notRestored");
		assertThat(notRestored.valueStream().map((entry) -> entry.path("entityId").asInt() + ":" + entry.path("reason").asString()))
			.contains(ContinuumSteps.entity(key) + ":" + reason);
	}

	@Given("{int} ABBs named {string} on the level {string}")
	public void manyAbbs(int count, String name, String level) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		ArrayNode entities = body.putArray("entities");
		for (int i = 1; i <= count; i++) {
			ObjectNode item = entities.addObject().put("name", name + " " + i).put("metatypeId", metatype("Architecture Building Block"));
			ArrayNode properties = item.putArray("properties");
			properties.add(property("Continuum Level", level));
			properties.add(property("Maturity Level", "established"));
			properties.add(property("ABB Governance Status", "proposed"));
		}
		HttpResponse<String> written = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
		JsonNode items = JsonMapper.shared().readTree(written.body()).path("items");
		for (int i = 0; i < count; i++) {
			ContinuumSteps.remember(name + " " + (i + 1), items.get(i).path("id").asInt());
		}
	}

	@When("Kurt creates the ABB {string} refining all the ABBs named {string}")
	public void refiningAll(String name, String group) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "abb").put("name", name);
		ArrayNode properties = body.putArray("properties");
		properties.add(property("Continuum Level", "organization"));
		properties.add(property("Maturity Level", "established"));
		properties.add(property("ABB Governance Status", "proposed"));
		ArrayNode refined = body.putArray("refinesIds");
		for (int i = 1; ContinuumSteps.has(group + " " + i); i++) {
			refined.add(ContinuumSteps.entity(group + " " + i));
		}
		this.response = shared().post(LIBRARY, body.toString(), shared().architect(), Map.of());
	}

	@Then("the building block answer is {int}")
	public void answer(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	// ---- the notices (continuum/sbb-governance)

	@Given("the application component {string} is an instance of the SBB {string} with the status {string}")
	public void instanceOfSbb(String component, String product, String status) throws Exception {
		sbb(product, status);
		component(component);
		instanceOf(component, product);
	}

	@Given("the application component {string} is an instance of {int} SBBs named {string} with the status {string}")
	public void instanceOfMany(String component, int count, String group, String status) throws Exception {
		component(component);
		for (int i = 1; i <= count; i++) {
			String product = group + " " + String.format("%02d", i);
			sbb(product, status);
			instanceOf(component, product);
		}
	}

	@When("Kurt sets the governance status of {string} to {string}")
	public void setsStatus(String product, String status) throws Exception {
		int id = ContinuumSteps.entity(product);
		shared().oidc().update("UPDATE entities SET external_id = 'status:" + id + "' WHERE id = " + id);
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true).put("strategy", "upsert");
		ObjectNode item = body.putArray("entities").addObject().put("externalId", "status:" + id).put("name", product)
			.put("metatypeId", metatype("Solution Building Block"));
		item.putArray("properties").add(property("SBB Governance Status", status));
		this.response = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@When("Kurt deletes the connection {string}")
	public void connectionDeleted(String key) throws Exception {
		delete(ContinuumSteps.entity(key));
	}

	@Given("the prohibited value of the continuum model is unset")
	public void prohibitedUnset() throws Exception {
		unset("prohibited_status_value_id");
	}

	@Given("the implements part of the continuum model is unset")
	public void implementsUnset() throws Exception {
		unset("implements_metatype_id");
	}

	@When("Michael opens the details of {string}")
	public void opens(String name) throws Exception {
		this.lastDetails = details(name, shared().architect());
	}

	@Then("the details show the notice naming {string}")
	public void noticeNaming(String product) {
		assertThat(this.lastDetails.path("prohibitedProducts").valueStream().map((p) -> p.path("name").asString()))
			.contains(product);
	}

	@Then("the details show no notice")
	public void noNotice() {
		assertThat(this.lastDetails.path("prohibitedProducts")).isEmpty();
		assertThat(this.lastDetails.path("prohibitedProductCount").asInt()).isZero();
	}

	@Then("the details name {int} products with the number {int}")
	public void nameProducts(int named, int count) {
		assertThat(this.lastDetails.path("prohibitedProducts")).hasSize(named);
		assertThat(this.lastDetails.path("prohibitedProductCount").asInt()).isEqualTo(count);
	}

	@When("a portal reader opens {string} in the web portal")
	public void portalOpens(String name) throws Exception {
		HttpResponse<String> read = shared().send("GET", "/api/v1/portal/entities/" + ContinuumSteps.entity(name), null,
				shared().architect());
		assertThat(read.statusCode()).as(read.body()).isEqualTo(200);
		this.lastDetails = JsonMapper.shared().readTree(read.body());
	}

	@When("Michael opens a diagram that shows the ABB {string}")
	public void diagram(String name) throws Exception {
		String viewpoint = shared().oidc().single("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'");
		HttpResponse<String> created = shared().post("/api/v1/diagrams", JsonMapper.shared().createObjectNode()
			.put("name", "Notice diagram").put("viewpointId", viewpoint).toString(), shared().architect(), Map.of());
		String id = JsonMapper.shared().readTree(created.body()).path("id").asString();
		ObjectNode layout = JsonMapper.shared().createObjectNode();
		layout.putArray("shapes").addObject().put("id", java.util.UUID.randomUUID().toString())
			.put("entityId", ContinuumSteps.entity(name)).put("x", 0).put("y", 0).put("width", 100).put("height", 60);
		HttpResponse<String> saved = shared().send("PUT", "/api/v1/views/diagrams/" + id, layout.toString(),
				shared().architect(), Map.of("If-Match", "\"1\""));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		this.response = shared().send("GET", "/api/v1/views/diagrams/" + id, null, shared().architect());
	}

	@Then("its shape carries no notice")
	public void noShapeNotice() {
		assertThat(this.response.body()).doesNotContain("prohibited");
	}

	@When("Kurt renames {string} to {string}")
	public void renames(String name, String renamed) throws Exception {
		int id = ContinuumSteps.entity(name);
		shared().oidc().update("UPDATE entities SET external_id = 'rename:" + id + "' WHERE id = " + id);
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true).put("strategy", "upsert");
		body.putArray("entities").addObject().put("externalId", "rename:" + id).put("name", renamed)
			.put("metatypeId", metatype("Application Component"));
		this.response = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
	}

	@Then("the change is stored")
	public void changeStored() throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("items").get(0).path("status").asString())
			.isEqualTo("updated");
	}

	@When("Michael opens the catalog of application components")
	public void opensCatalog() throws Exception {
		HttpResponse<String> created = shared().post("/api/v1/catalogs", JsonMapper.shared().createObjectNode()
			.put("name", "Application components " + System.nanoTime()).put("primaryMetatypeId", metatype("Application Component"))
			.put("scope", "instance").toString(), shared().architect(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		this.lastCatalog = JsonMapper.shared().readTree(created.body()).path("id").asString();
	}

	@Then("the row of {string} shows the marker and the row of {string} does not")
	public void marker(String marked, String unmarked) throws Exception {
		assertThat(row("/api/v1/catalogs/", marked).path("prohibitedProductInUse").asBoolean()).isTrue();
		assertThat(row("/api/v1/catalogs/", unmarked).path("prohibitedProductInUse").asBoolean()).isFalse();
	}

	@Then("the row of {string} in the shared catalog of the web portal shows the marker")
	public void portalMarker(String name) throws Exception {
		assertThat(row("/api/v1/portal/catalogs/", name).path("prohibitedProductInUse").asBoolean()).isTrue();
	}

	@Given("the governance status is readable by the role {string} only")
	public void restricts(String role) throws Exception {
		this.restrictedProperty = propertyId("SBB Governance Status");
		shared().oidc().update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = '"
				+ this.restrictedProperty + "'");
		shared().oidc().update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES ('"
				+ this.restrictedProperty + "', '" + role + "', 'read')");
	}

	@Given("the viewer holds an override role")
	public void overrideRole() throws Exception {
		shared().oidc().update("UPDATE authorization_roles SET overrides_property_visibility = true WHERE id = 'viewer'");
		this.overrideRole = true;
	}

	@Then("a viewer without that role sees neither the notice in the details of {string} nor the marker in the catalog")
	public void viewerSeesNothing(String name) throws Exception {
		JsonNode viewer = details(name, shared().viewer());
		assertThat(viewer.path("prohibitedProducts")).isEmpty();
		assertThat(viewer.path("prohibitedProductCount").asInt()).isZero();
		assertThat(row("/api/v1/catalogs/", name, shared().viewer()).path("prohibitedProductInUse").asBoolean()).isFalse();
	}

	@Then("an enterprise architect sees both for {string}")
	public void architectSeesBoth(String name) throws Exception {
		assertThat(details(name, shared().architect()).path("prohibitedProductCount").asInt()).isOne();
		assertThat(row("/api/v1/catalogs/", name).path("prohibitedProductInUse").asBoolean()).isTrue();
	}

	@Then("no property override event is written for the governance status when the viewer opens {string}")
	public void noOverrideEvent(String name) throws Exception {
		String before = shared().oidc().single("SELECT count(*)::text FROM audit.events WHERE event_type = 'property-override-access'");
		JsonNode viewer = details(name, shared().viewer());
		assertThat(viewer.path("prohibitedProducts")).isEmpty();
		assertThat(shared().oidc().single("SELECT count(*)::text FROM audit.events WHERE event_type = 'property-override-access'"))
			.isEqualTo(before);
	}

	// ---- the warning for an SBB without ABB

	@Then("the details show the warning for an SBB without ABB reference")
	public void warning() {
		assertThat(this.lastDetails.path("withoutAbbReference").asBoolean()).isTrue();
	}

	@Then("the details show no warning")
	public void noWarning() {
		assertThat(this.lastDetails.path("withoutAbbReference").asBoolean()).isFalse();
	}

	@Then("the card of {string} shows the warning in the library")
	public void cardWarning(String name) throws Exception {
		assertThat(listed(name).path("withoutAbbReference").asBoolean()).isTrue();
	}

	@Then("the card of {string} shows no warning in the library")
	public void cardNoWarning(String name) throws Exception {
		assertThat(listed(name).path("withoutAbbReference").asBoolean()).isFalse();
	}

	@When("the ABB {string} is deleted")
	public void abbDeleted(String name) throws Exception {
		delete(ContinuumSteps.entity(name));
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Given("the SBB {string} implements only the ABB {string}")
	public void implementsOnly(String sbb, String abb) throws Exception {
		sbbWith(sbb, "approved");
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("connections").addObject().put("connectionMetatypeId", metatype("Implements"))
			.put("sourceId", ContinuumSteps.entity(sbb)).put("targetId", ContinuumSteps.entity(abb));
		HttpResponse<String> written = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
	}

	// ---- imported building blocks (continuum/imported-building-blocks)

	@Given("the ABB {string} is imported from the package {string} in version {string}")
	public void imported(String name, String packageName, String version) throws Exception {
		int id = ContinuumSteps.entity(name);
		shared().oidc().update("UPDATE entities SET external_id = 'imported:" + id + "', source_package_id = '"
				+ packageName.toLowerCase().replace(' ', '-') + "', source_package_version = '" + version
				+ "', source_package_name = '" + packageName + "' WHERE id = " + id);
	}

	@Given("the connection {string} is imported from {string}")
	public void importedConnection(String key, String packageName) throws Exception {
		int id = ContinuumSteps.entity(key);
		shared().oidc().update("UPDATE entities SET external_id = 'imported:" + id + "', source_package_id = '"
				+ packageName.toLowerCase().replace(' ', '-') + "', source_package_version = '10.0.0', "
				+ "source_package_name = '" + packageName + "' WHERE id = " + id);
	}

	@Given("the organization mapped its own property {string} to the ABB type")
	public void ownerProperty(String name) throws Exception {
		String existing = shared().oidc().single("SELECT count(*)::text FROM property_definitions WHERE name = '" + name + "'");
		if ("0".equals(existing)) {
			HttpResponse<String> created = shared().post("/api/v1/metamodel/property-definitions",
					JsonMapper.shared().createObjectNode().put("name", name).put("dataType", "string").toString(),
					shared().metamodelAdmin(), Map.of());
			assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		}
		shared().oidc().update("INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, "
				+ "scope, effective_applied_at) VALUES ('" + metatype("Architecture Building Block") + "', '"
				+ propertyId(name) + "', 'optional', current_date - 1, 'organization', now()) ON CONFLICT DO NOTHING");
	}

	@When("Kurt renames the imported ABB {string} to {string} in an atomic batch")
	public void renameImported(String name, String renamed) throws Exception {
		this.response = upsert(name, renamed, null, null, null, true);
	}

	@When("Kurt changes the maturity level of the imported ABB {string} in a batch")
	public void maturityInBatch(String name) throws Exception {
		this.response = upsert(name, name, null, "emerging", null, false);
	}

	@When("Kurt changes {string} to {string} and renames the imported ABB {string} in one batch item")
	public void ownerAndName(String property, String value, String name) throws Exception {
		this.response = upsert(name, "Renamed " + name, null, null, value, true);
	}

	@When("Kurt sets {string} of the imported ABB {string} to {string} in a batch")
	public void setOwner(String property, String name, String value) throws Exception {
		this.response = upsert(name, name, null, null, value, true);
	}

	@When("a batch upserts the imported ABB {string} with its current name, description and values")
	public void unchangedUpsert(String name) throws Exception {
		this.response = upsert(name, name, null, null, null, true);
	}

	@When("Kurt deletes {string}")
	public void deletes(String name) throws Exception {
		delete(ContinuumSteps.entity(name));
	}

	@When("Kurt moves the imported ABB {string} below the ABB {string}")
	public void moves(String name, String parent) throws Exception {
		int id = ContinuumSteps.entity(name);
		this.response = shared().send("PUT", "/api/v1/entities/" + id + "/parent",
				JsonMapper.shared().createObjectNode().put("parentEntityId", ContinuumSteps.entity(parent)).toString(),
				shared().architect(), Map.of("If-Match", "\"" + version(id) + "\""));
	}

	@Given("the imported ABB {string} is a child of the own ABB {string}")
	public void childOf(String name, String parent) throws Exception {
		int id = ContinuumSteps.entity(name);
		shared().oidc().update("UPDATE entities SET parent_entity_id = " + ContinuumSteps.entity(parent) + " WHERE id = " + id);
	}

	@When("Kurt restores the deleted entity {string}")
	public void restoresEntity(String name) throws Exception {
		this.response = undelete(ContinuumSteps.entity(name));
	}

	@Given("the deleted ABB {string} is imported from {string}")
	public void deletedImported(String name, String packageName) throws Exception {
		int id = ContinuumSteps.entity(name);
		delete(id);
		imported(name, packageName, "10.0.0");
	}

	@Given("the imported ABB {string} whose first version had the description {string}")
	public void withHistory(String name, String description) throws Exception {
		int id = ContinuumSteps.entity(name);
		shared().oidc().update("UPDATE entities SET external_id = 'history:" + id + "', description = '" + description
				+ "' WHERE id = " + id);
		// version 2: another description, written through the batch before the entity is marked as imported
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true).put("strategy", "upsert");
		body.putArray("entities").addObject().put("externalId", "history:" + id).put("name", name)
			.put("description", "Second description").put("metatypeId", metatype("Architecture Building Block"))
			.putArray("properties").add(property("Continuum Level", "organization"))
			.add(property("Maturity Level", "established")).add(property("ABB Governance Status", "proposed"));
		HttpResponse<String> written = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
		imported(name, "TOGAF 10 TRM", "10.0.0");
	}

	@When("Kurt restores version 1 of {string}")
	public void restoresVersion(String name) throws Exception {
		int id = ContinuumSteps.entity(name);
		this.response = shared().post("/api/v1/entities/" + id + "/restore",
				JsonMapper.shared().createObjectNode().put("targetVersion", 1).toString(), shared().architect(),
				Map.of("If-Match", "\"" + version(id) + "\""));
	}

	@When("Kurt selects the description of {string} in a partial restore")
	public void partialRestore(String name) throws Exception {
		int id = ContinuumSteps.entity(name);
		ObjectNode body = JsonMapper.shared().createObjectNode().put("targetVersion", 1);
		body.putArray("fields").add("description");
		this.response = shared().post("/api/v1/entities/" + id + "/restore", body.toString(), shared().architect(),
				Map.of("If-Match", "\"" + version(id) + "\""));
	}

	@When("Michael captures a delta modified of the description and then a delta retiring of the imported ABB {string} in a solution")
	public void deltas(String name) throws Exception {
		String solution = JsonMapper.shared().readTree(shared().post("/api/v1/solutions",
				JsonMapper.shared().createObjectNode().put("name", "Imported " + System.nanoTime()).toString(),
				shared().architect(), Map.of()).body()).path("id").asString();
		ObjectNode modified = JsonMapper.shared().createObjectNode().put("deltaType", "modified")
			.put("entityId", ContinuumSteps.entity(name)).put("description", "Changed");
		HttpResponse<String> first = shared().post("/api/v1/solutions/" + solution + "/deltas", modified.toString(),
				shared().architect(), Map.of());
		ObjectNode retiring = JsonMapper.shared().createObjectNode().put("deltaType", "retiring")
			.put("entityId", ContinuumSteps.entity(name));
		this.response = shared().post("/api/v1/solutions/" + solution + "/deltas", retiring.toString(),
				shared().architect(), Map.of());
		assertThat(first.statusCode()).as(first.body()).isEqualTo(422);
		assertThat(first.body()).contains("IMPORTED_READ_ONLY");
	}

	@When("Kurt creates the ABB {string} refining the imported ABB {string}")
	public void refiningImported(String name, String imported) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "abb").put("name", name);
		ArrayNode properties = body.putArray("properties");
		properties.add(property("Continuum Level", "organization"));
		properties.add(property("Maturity Level", "established"));
		properties.add(property("ABB Governance Status", "proposed"));
		body.putArray("refinesIds").add(ContinuumSteps.entity(imported));
		this.response = shared().post(LIBRARY, body.toString(), shared().architect(), Map.of());
		if (this.response.statusCode() == 201) {
			ContinuumSteps.remember(name, JsonMapper.shared().readTree(this.response.body()).path("entityId").asInt());
			ContinuumSteps.remember(name + " refines " + imported,
					JsonMapper.shared().readTree(this.response.body()).path("connectionIds").get(0).asInt());
		}
	}

	@Given("the own SBB {string} implements the imported ABB {string}")
	public void ownSbbImplements(String sbb, String abb) throws Exception {
		implementsOnly(sbb, abb);
		ContinuumSteps.remember(sbb + " implements " + abb, JsonMapper.shared()
			.readTree(shared().oidc().single("SELECT json_build_object('id', max(id))::text FROM entities WHERE name = '"
					+ sbb + " → " + abb + "'"))
			.path("id").asInt());
	}

	@When("Michael captures a delta retiring of the own SBB {string} in a solution")
	public void retiringOwn(String name) throws Exception {
		String solution = JsonMapper.shared().readTree(shared().post("/api/v1/solutions",
				JsonMapper.shared().createObjectNode().put("name", "Own " + System.nanoTime()).toString(),
				shared().architect(), Map.of()).body()).path("id").asString();
		this.response = shared().post("/api/v1/solutions/" + solution + "/deltas", JsonMapper.shared().createObjectNode()
			.put("deltaType", "retiring").put("entityId", ContinuumSteps.entity(name)).toString(), shared().architect(),
				Map.of());
	}

	@Then("the request is rejected with 422 {string} naming {string}")
	public void rejectedNaming(String code, String field) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		JsonNode body = JsonMapper.shared().readTree(this.response.body());
		assertThat(body.path("errors").valueStream().map((error) -> error.path("code").asString())).contains(code);
		assertThat(body.path("errors").valueStream().map((error) -> error.path("field").asString()))
			.anyMatch((found) -> found.startsWith(field));
	}

	@Then("the request is rejected with 422 {string}")
	public void rejectedWith(String code) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(this.response.body()).contains(code);
	}

	@Then("the item fails with {string}")
	public void itemFails(String code) throws Exception {
		JsonNode body = JsonMapper.shared().readTree(this.response.body());
		JsonNode item = body.path("items").isArray() ? body.path("items").get(0) : body.path("errors").get(0);
		String found = body.path("items").isArray() ? item.path("errors").get(0).path("code").asString()
				: item.path("code").asString();
		assertThat(found).isEqualTo(code);
	}

	@Then("the item succeeds without a new version")
	public void itemUnchanged() throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("items").get(0).path("status").asString())
			.isEqualTo("unchanged");
	}

	@Then("the ABB {string} is still named {string}")
	public void stillNamed(String name, String stored) throws Exception {
		assertThat(shared().oidc().single("SELECT name FROM entities WHERE id = " + ContinuumSteps.entity(name)))
			.isEqualTo(stored);
	}

	@Then("{string} stays active")
	public void staysActive(String name) throws Exception {
		assertThat(shared().oidc().single("SELECT (deleted_at IS NULL)::text FROM entities WHERE id = "
				+ ContinuumSteps.entity(name))).isEqualTo("true");
	}

	@Then("{string} stays deleted")
	public void staysDeleted(String name) throws Exception {
		assertThat(shared().oidc().single("SELECT (deleted_at IS NOT NULL)::text FROM entities WHERE id = "
				+ ContinuumSteps.entity(name))).isEqualTo("true");
	}

	@Then("the value {string} of {string} is {string}")
	public void ownerValue(String property, String name, String value) throws Exception {
		assertThat(shared().oidc().single("SELECT coalesce((SELECT value_text FROM entity_property_values WHERE entity_id = "
				+ ContinuumSteps.entity(name) + " AND property_def_id = '" + propertyId(property) + "'), '-')"))
			.isEqualTo(value);
	}

	@Then("the connection {string} is deleted and {string} is unchanged")
	public void ownConnectionDeleted(String key, String name) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(shared().oidc().single("SELECT (deleted_at IS NOT NULL)::text FROM entities WHERE id = "
				+ ContinuumSteps.entity(key))).isEqualTo("true");
		assertThat(shared().oidc().single("SELECT version::text FROM entities WHERE id = " + ContinuumSteps.entity(name)))
			.isEqualTo("1");
	}

	@Then("the details of {string} name the package {string} in version {string}")
	public void packageNamed(String name, String packageName, String version) throws Exception {
		JsonNode details = details(name, shared().architect());
		assertThat(details.path("sourcePackage").path("name").asString()).isEqualTo(packageName);
		assertThat(details.path("sourcePackage").path("version").asString()).isEqualTo(version);
	}

	@Then("the details of {string} name no package")
	public void noPackage(String name) throws Exception {
		assertThat(details(name, shared().architect()).path("sourcePackage").isNull()).isTrue();
	}

	@Then("the restore reports the description as not restored with the reason {string} and the version stays {int}")
	public void notRestored(String reason, int version) throws Exception {
		assertThat(this.response.body()).contains("nothing-to-restore");
		assertThat(this.response.statusCode()).isEqualTo(422);
		assertThat(reason).isEqualTo("imported");
		assertThat(shared().oidc().single("SELECT max(version)::text FROM entities WHERE source_package_id IS NOT NULL"))
			.isNotNull();
		assertThat(version).isEqualTo(2);
	}

	@Then("the delta is stored")
	public void deltaStored() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
	}

	@Then("the answer is 201 and the connection {string} is own")
	public void connectionOwn(String key) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
		assertThat(shared().oidc().single("SELECT (source_package_id IS NULL)::text FROM entities WHERE id = "
				+ ContinuumSteps.entity(key))).isEqualTo("true");
	}

	@When("Kurt deletes the own connection {string} of the building block")
	public void deletesConnection(String key) throws Exception {
		delete(ContinuumSteps.entity(key));
	}

	@When("Kurt deletes the own SBB {string}")
	public void deletesSbb(String name) throws Exception {
		delete(ContinuumSteps.entity(name));
	}

	@When("Kurt, holding the permission to write entities, starts the documentation of the imported ABB {string} and saves a chapter")
	public void documentation(String name) throws Exception {
		int id = ContinuumSteps.entity(name);
		ObjectNode collection = JsonMapper.shared().createObjectNode().put("name", "Imported docs").put("description", "");
		collection.putArray("metatypeIds").add(metatype("Architecture Building Block"));
		collection.putArray("chapters").addObject().put("chapterId", "introduction").put("title", "Introduction")
			.put("prompt", "Prompt");
		HttpResponse<String> created = shared().post("/api/v1/metamodel/document-collections", collection.toString(),
				shared().metamodelAdmin(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		String collectionId = JsonMapper.shared().readTree(created.body()).path("id").asString();
		HttpResponse<String> document = shared().post("/api/v1/entities/" + id + "/documentation",
				JsonMapper.shared().createObjectNode().put("collectionId", collectionId).toString(), shared().architect(),
				Map.of());
		assertThat(document.statusCode()).as(document.body()).isEqualTo(201);
		JsonNode chapter = JsonMapper.shared().readTree(document.body()).path("chapters").get(0);
		this.response = shared().send("PUT", "/api/v1/entities/" + id + "/documentation/" + collectionId + "/chapters/"
				+ chapter.path("id").asString(), JsonMapper.shared().createObjectNode().put("title", "Introduction")
			.putNull("alias").put("content", "Written").toString(), shared().architect(),
				Map.of("If-Match", "\"" + chapter.path("version").asInt() + "\""));
	}

	@Then("the chapter is stored")
	public void chapterStored() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	// ---- helpers

	private void unset(String column) throws Exception {
		this.savedModel = column + " = '" + shared().oidc().single("SELECT " + column + "::text FROM continuum_model") + "'";
		shared().oidc().update("UPDATE continuum_model SET " + column + " = NULL");
	}

	private HttpResponse<String> upsert(String name, String newName, String description, String maturity, String owner,
			boolean atomic) throws Exception {
		int id = ContinuumSteps.entity(name);
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", atomic).put("strategy", "upsert");
		ObjectNode item = body.putArray("entities").addObject()
			.put("externalId", shared().oidc().single("SELECT external_id FROM entities WHERE id = " + id))
			.put("name", newName).put("metatypeId", metatype("Architecture Building Block"));
		String current = shared().oidc().single("SELECT description FROM entities WHERE id = " + id);
		item.put("description", (description != null) ? description : current);
		ArrayNode properties = item.putArray("properties");
		properties.add(property("Continuum Level", "organization"));
		properties.add(property("Maturity Level", (maturity != null) ? maturity : "established"));
		properties.add(property("ABB Governance Status", "proposed"));
		if (owner != null) {
			properties.add(property("Owner", owner));
		}
		return shared().post(BATCH, body.toString(), shared().architect(), Map.of());
	}

	private void sbb(String name, String status) throws Exception {
		sbbWith(name, status);
	}

	private void sbbWith(String name, String status) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("kind", "sbb").put("name", name);
		body.putArray("properties").add(property("SBB Governance Status", status));
		HttpResponse<String> created = shared().post(LIBRARY, body.toString(), shared().architect(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		ContinuumSteps.remember(name, JsonMapper.shared().readTree(created.body()).path("entityId").asInt());
	}

	private void component(String name) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("entities").addObject().put("name", name).put("metatypeId", metatype("Application Component"));
		HttpResponse<String> written = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
		ContinuumSteps.remember(name, JsonMapper.shared().readTree(written.body()).path("items").get(0).path("id").asInt());
	}

	private void instanceOf(String component, String product) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("connections").addObject().put("connectionMetatypeId", metatype("Instance Of"))
			.put("sourceId", ContinuumSteps.entity(component)).put("targetId", ContinuumSteps.entity(product));
		HttpResponse<String> written = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
		ContinuumSteps.remember(component + " instance of " + product,
				JsonMapper.shared().readTree(written.body()).path("items").get(0).path("id").asInt());
	}

	private JsonNode details(String name, RepositoryInstance.Session session) throws Exception {
		HttpResponse<String> read = shared().send("GET", "/api/v1/entities/" + ContinuumSteps.entity(name) + "/details", null,
				session);
		assertThat(read.statusCode()).as(read.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(read.body());
	}

	private JsonNode row(String base, String name) throws Exception {
		return row(base, name, shared().architect());
	}

	private JsonNode row(String base, String name, RepositoryInstance.Session session) throws Exception {
		HttpResponse<String> page = shared().send("GET", base + this.lastCatalog + "/query?pageSize=200", null, session);
		assertThat(page.statusCode()).as(page.body()).isEqualTo(200);
		int id = ContinuumSteps.entity(name);
		for (JsonNode row : JsonMapper.shared().readTree(page.body()).path("rows")) {
			if (row.path("entityId").asInt() == id) {
				return row;
			}
		}
		throw new AssertionError("no row of " + name);
	}

	private JsonNode listed(String name) throws Exception {
		HttpResponse<String> page = shared().send("GET", LIBRARY + "?q=" + URLEncoder.encode(name, StandardCharsets.UTF_8),
				null, shared().viewer());
		assertThat(page.statusCode()).as(page.body()).isEqualTo(200);
		List<JsonNode> items = new ArrayList<>();
		JsonMapper.shared().readTree(page.body()).path("items").forEach(items::add);
		return items.stream().filter((item) -> name.equals(item.path("name").asString())).findFirst()
			.orElseThrow(() -> new AssertionError(name + " is not listed"));
	}

	private void delete(int id) throws Exception {
		this.response = shared().send("DELETE", "/api/v1/entities/" + id, null, shared().architect(),
				Map.of("If-Match", "\"" + version(id) + "\""));
	}

	private HttpResponse<String> undelete(int id) throws Exception {
		return shared().post("/api/v1/entities/" + id + "/undelete", "", shared().architect(),
				Map.of("If-Match", "\"" + version(id) + "\""));
	}

	private int version(int id) throws Exception {
		return Integer.parseInt(shared().oidc().single("SELECT version::text FROM entities WHERE id = " + id));
	}

	private static String metatype(String name) throws Exception {
		return shared().oidc().single("SELECT id::text FROM metatypes WHERE name = '" + name + "'");
	}

	private static String propertyId(String name) throws Exception {
		return shared().oidc().single("SELECT id::text FROM property_definitions WHERE name = '" + name + "'");
	}

	private static ObjectNode property(String name, String value) throws Exception {
		return JsonMapper.shared().createObjectNode().put("propertyDefId", propertyId(name)).put("value", value);
	}

}
