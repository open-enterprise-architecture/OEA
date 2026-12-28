package io.oea.steps.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import io.oea.testsupport.repository.RepositoryInstance.Session;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/metamodel/viewpoints.feature (us-090-viewpoints D2, D3), on the instance of the
 * metamodel features. The architect (`enterprise-architect`) holds `viewpoint:manage`; the viewer
 * only `entity:read`. Names carry a run suffix, and the steps name them without it.
 */
public class ViewpointSteps {

	private static final String VIEWPOINTS = "/api/v1/admin/viewpoints";

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private final String suffix = " " + UUID.randomUUID().toString().substring(0, 8);

	private final Map<String, String> metatypes = new HashMap<>();

	private final Map<String, JsonNode> viewpoints = new HashMap<>();

	private HttpResponse<String> response;

	@Given("the instance has the metatypes {string} and {string} and the connection type {string}")
	public void metatypes(String first, String second, String connection) throws Exception {
		metatype(first, false);
		metatype(second, false);
		metatype(connection, true);
	}

	@Given("the viewpoint {string} allows {string}")
	public void viewpoint(String name, String metatype) throws Exception {
		createWith(name, List.of(metatype), List.of(), architect());
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
		this.viewpoints.put(name, json());
	}

	@When("the architect creates the viewpoint {string} with {string} and {string} and the connection type {string}")
	public void create(String name, String first, String second, String connection) throws Exception {
		createWith(name, List.of(first, second), List.of(connection), architect());
	}

	@When("the architect creates a viewpoint {string} with the connection type {string} as metatype")
	public void createWithConnection(String name, String connection) throws Exception {
		createWith(name, List.of(connection), List.of(), architect());
	}

	@When("the viewer creates the viewpoint {string} with {string}")
	public void viewerCreates(String name, String metatype) throws Exception {
		createWith(name, List.of(metatype), List.of(), instance().viewer());
	}

	@When("the architect creates a viewpoint with a name of {int} characters")
	public void createWithLength(int length) throws Exception {
		String prefix = UUID.randomUUID().toString().substring(0, 8);
		ObjectNode body = body(prefix + "n".repeat(length - prefix.length()), List.of(this.metatypes.values().iterator().next()),
				List.of());
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), architect());
	}

	@When("the architect changes the description of {string} with its version")
	public void changeDescription(String name) throws Exception {
		change(name, "\"" + this.viewpoints.get(name).path("version").asInt() + "\"");
	}

	@When("the architect changes the description of {string} with the version {int}")
	public void changeWithVersion(String name, int version) throws Exception {
		change(name, "\"" + version + "\"");
	}

	@When("the architect deletes {string} with its version")
	public void delete(String name) throws Exception {
		JsonNode viewpoint = this.viewpoints.get(name);
		this.response = instance().send("DELETE", VIEWPOINTS + "/" + viewpoint.path("id").asString(), null, architect(),
				Map.of("If-Match", "\"" + viewpoint.path("version").asInt() + "\""));
	}

	@When("the viewer lists the viewpoints")
	public void viewerLists() throws Exception {
		this.response = instance().oidc().get(VIEWPOINTS, instance().viewer().token());
	}

	@Then("the viewpoint answer is {int}")
	public void status(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the viewpoint answer is 422 naming {string}")
	public void invalid(String field) throws Exception {
		status(422);
		assertThat(json().path("invalidFields").toString()).isEqualTo("[\"" + field + "\"]");
	}

	@Then("the viewpoint allows {string} and {string} and the connection type {string}")
	public void allows(String first, String second, String connection) throws Exception {
		status(201);
		JsonNode viewpoint = json();
		assertThat(ids(viewpoint.path("allowedMetatypes"))).containsExactlyInAnyOrder(this.metatypes.get(first),
				this.metatypes.get(second));
		assertThat(ids(viewpoint.path("allowedRelations"))).containsExactly(this.metatypes.get(connection));
		assertThat(viewpoint.path("version").asInt()).isOne();
	}

	@Then("the viewpoint has the version {int}")
	public void version(int version) throws Exception {
		status(200);
		assertThat(json().path("version").asInt()).isEqualTo(version);
	}

	@Then("the viewpoint list holds {string}")
	public void listed(String name) throws Exception {
		status(200);
		List<String> names = new ArrayList<>();
		json().forEach((viewpoint) -> names.add(viewpoint.path("name").asString()));
		assertThat(names).contains(name + this.suffix);
	}

	@Then("{string} is no longer listed")
	public void notListed(String name) throws Exception {
		HttpResponse<String> list = instance().oidc().get(VIEWPOINTS, architect().token());
		List<String> names = new ArrayList<>();
		JsonMapper.shared().readTree(list.body()).forEach((viewpoint) -> names.add(viewpoint.path("name").asString()));
		assertThat(names).doesNotContain(name + this.suffix);
	}

	// us-091-viewpoint-notations

	@When("the architect creates the viewpoint {string} with the notation {string} and {string}")
	public void createWithNotation(String name, String notation, String metatype) throws Exception {
		ObjectNode body = body(name + this.suffix, List.of(this.metatypes.get(metatype)), List.of());
		body.put("notation", notation);
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), architect());
	}

	@When("the architect maps {string} to {string} in the new {string} viewpoint {string}")
	public void mapIn(String metatype, String element, String notation, String name) throws Exception {
		map(metatype, element, null, null, notation, name);
	}

	@When("the architect maps {string} to {string} with the width {int} and height {int} in the new {string} viewpoint {string}")
	public void mapWithSize(String metatype, String element, int width, int height, String notation, String name)
			throws Exception {
		map(metatype, element, width, height, notation, name);
	}

	@When("the architect reads the element catalog")
	public void readCatalog() throws Exception {
		this.response = instance().oidc().get(VIEWPOINTS + "/notations", architect().token());
	}

	@When("the architect creates the viewpoint {string} with a forged system-defined origin")
	public void forged(String name) throws Exception {
		ObjectNode body = body(name + this.suffix, List.of(this.metatypes.get("VP Application")), List.of());
		body.put("viewpointType", "system-defined");
		body.putObject("sourcePackage").put("packageId", "oea-starter-togaf-classic").put("version", "1.2.0");
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), architect());
	}

	@Given("the system-defined viewpoint {string} of the package {string}")
	public void systemDefined(String name, String packageId) throws Exception {
		String id = instance().oidc().single("""
				INSERT INTO viewpoints (id, name, viewpoint_type, source_package_id, source_package_version, created_by)
				VALUES (gen_random_uuid(), '%s', 'system-defined', '%s', '1.0.0', (SELECT min(id) FROM persons))
				RETURNING id::text""".formatted(name + this.suffix, packageId));
		ObjectNode viewpoint = JsonMapper.shared().createObjectNode().put("id", id).put("name", name + this.suffix).put(
				"version", 1);
		viewpoint.putArray("allowedMetatypes").addObject().put("id", this.metatypes.get("VP Application"));
		this.viewpoints.put(name, viewpoint);
	}

	@Then("the viewpoint has the notation {string}")
	public void notation(String notation) throws Exception {
		assertThat(json().path("notation").asString()).isEqualTo(notation);
	}

	@Then("the viewpoint {string} has the notation {string} and is user-defined")
	public void readNotation(String name, String notation) throws Exception {
		JsonNode viewpoint = this.viewpoints.get(name);
		HttpResponse<String> read = instance().oidc().get(VIEWPOINTS + "/" + viewpoint.path("id").asString(),
				architect().token());
		JsonNode body = JsonMapper.shared().readTree(read.body());
		assertThat(body.path("notation").asString()).isEqualTo(notation);
		assertThat(body.path("viewpointType").asString()).isEqualTo("user-defined");
	}

	@Then("{string} is mapped to {string}")
	public void mapped(String metatype, String element) throws Exception {
		for (JsonNode mapping : json().path("mappings")) {
			if (mapping.path("metatypeId").asString().equals(this.metatypes.get(metatype))) {
				assertThat(mapping.path("notationElement").asString()).isEqualTo(element);
				return;
			}
		}
		throw new AssertionError("no mapping of " + metatype);
	}

	@Then("the effective element of {string} is {string} as a fallback")
	public void effective(String metatype, String element) throws Exception {
		status(201);
		for (JsonNode mapping : json().path("effectiveMappings")) {
			if (mapping.path("metatypeId").asString().equals(this.metatypes.get(metatype))) {
				assertThat(mapping.path("notationElement").asString()).isEqualTo(element);
				assertThat(mapping.path("fallback").asBoolean()).isTrue();
				return;
			}
		}
		throw new AssertionError("no effective element of " + metatype);
	}

	@Then("the catalog holds {string} as an element of {string}")
	public void catalogElement(String key, String notation) throws Exception {
		catalogEntry(key, notation, "element");
	}

	@Then("the catalog holds {string} as a relationship of {string}")
	public void catalogRelationship(String key, String notation) throws Exception {
		catalogEntry(key, notation, "relationship");
	}

	@Then("the viewpoint answer is 422 as read-only")
	public void readOnly() throws Exception {
		status(422);
		assertThat(json().path("type").asString()).isEqualTo("urn:oea:problem:read-only-viewpoint");
		assertThat(json().path("detail").asString()).isEqualTo("System-defined viewpoints are read-only");
	}

	@Then("{string} is still listed")
	public void stillListed(String name) throws Exception {
		HttpResponse<String> list = instance().oidc().get(VIEWPOINTS, architect().token());
		List<String> names = new ArrayList<>();
		JsonMapper.shared().readTree(list.body()).forEach((viewpoint) -> names.add(viewpoint.path("name").asString()));
		assertThat(names).contains(name + this.suffix);
	}

	@Then("the viewpoint is user-defined without a package")
	public void userDefined() throws Exception {
		assertThat(json().path("viewpointType").asString()).isEqualTo("user-defined");
		assertThat(json().path("sourcePackage").isNull()).isTrue();
	}

	// us-074-diagram-nesting

	@Given("the architect has set the new parent question of {string} to {string}")
	@When("the architect sets the new parent question of {string} to {string}")
	public void setAskNewParent(String name, String choice) throws Exception {
		JsonNode viewpoint = this.viewpoints.get(name);
		ObjectNode body = replacement(viewpoint);
		switch (choice) {
			case "Ask" -> body.put("askNewParent", true);
			case "Do not ask" -> body.put("askNewParent", false);
			default -> body.putNull("askNewParent");
		}
		put(name, viewpoint, body);
	}

	@Given("the architect has set the course of new connections of {string} to {string}")
	@When("the architect sets the course of new connections of {string} to {string}")
	public void setDefaultRouting(String name, String course) throws Exception {
		JsonNode viewpoint = this.viewpoints.get(name);
		ObjectNode body = replacement(viewpoint);
		body.put("defaultRouting", course);
		put(name, viewpoint, body);
	}

	@Then("the viewpoint stores defaultRouting {word} with the version {int}")
	public void storesDefaultRouting(String value, int version) {
		storesDefaultRouting(value);
		assertThat(json().path("version").asInt()).isEqualTo(version);
	}

	@Then("the viewpoint stores defaultRouting {word}")
	public void storesDefaultRouting(String value) {
		assertThat(this.response.statusCode()).as(this.response.body()).isIn(200, 201);
		assertThat(json().path("defaultRouting").asString()).isEqualTo(value);
	}

	@When("the architect replaces {string} without the new parent question")
	public void replaceWithoutAskNewParent(String name) throws Exception {
		JsonNode viewpoint = this.viewpoints.get(name);
		put(name, viewpoint, replacement(viewpoint));
	}

	@Then("the viewpoint stores askNewParent {word} with the version {int}")
	public void storesAskNewParent(String value, int version) {
		assertThat(json().path("askNewParent").asBoolean()).isEqualTo(Boolean.parseBoolean(value));
		assertThat(json().path("version").asInt()).isEqualTo(version);
	}

	@Then("the viewpoint stores no askNewParent")
	public void storesNoAskNewParent() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(json().path("askNewParent").isNull() || json().path("askNewParent").isMissingNode()).isTrue();
	}

	@Then("the update of {string} is audited with the changed field {string}")
	public void updateAudited(String name, String field) throws Exception {
		String id = this.viewpoints.get(name).path("id").asString();
		assertThat(instance().oidc()
			.single("SELECT details -> 'fields' ? '" + field + "' FROM audit.events WHERE event_type = 'viewpoint.updated' "
					+ "AND target_id = '" + id + "' ORDER BY id DESC LIMIT 1")).isEqualTo("t");
	}

	private ObjectNode replacement(JsonNode viewpoint) {
		List<String> types = new ArrayList<>();
		viewpoint.path("allowedMetatypes").forEach((type) -> types.add(type.path("id").asString()));
		return body(viewpoint.path("name").asString(), types, List.of());
	}

	/** Replaces the viewpoint and keeps the answer as its current state, with the version for the next write. */
	private void put(String name, JsonNode viewpoint, ObjectNode body) throws Exception {
		this.response = instance().send("PUT", VIEWPOINTS + "/" + viewpoint.path("id").asString(), body.toString(),
				architect(), Map.of("If-Match", "\"" + viewpoint.path("version").asInt() + "\""));
		if (this.response.statusCode() == 200) {
			this.viewpoints.put(name, json());
		}
	}

	// s17-viewpoint-default-sizes

	@When("the architect stores the width {int} and height {int} for {string} in the new viewpoint {string}")
	public void storeSize(int width, int height, String metatype, String name) throws Exception {
		ObjectNode body = body(name + this.suffix, List.of(this.metatypes.get(metatype)), List.of());
		body.putArray("sizes").addObject().put("metatypeId", this.metatypes.get(metatype)).put("width", width).put(
				"height", height);
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), architect());
	}

	@When("the architect stores the length {int} for {string} in the new viewpoint {string}")
	public void storeLength(int length, String connection, String name) throws Exception {
		ObjectNode body = body(name + this.suffix, List.of(this.metatypes.get("VP Application")),
				List.of(this.metatypes.get(connection)));
		body.putArray("sizes").addObject().put("metatypeId", this.metatypes.get(connection)).put("length", length);
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), architect());
	}

	@When("the architect creates the viewpoint {string} with the wrong size {string}")
	public void wrongSize(String name, String kind) throws Exception {
		String element = this.metatypes.get("VP Application");
		String other = this.metatypes.get("VP Data Object");
		String flow = this.metatypes.get("VP Data Flow");
		ObjectNode body = body(name + this.suffix, List.of(element), List.of(flow));
		ArrayNode sizes = body.putArray("sizes");
		switch (kind) {
			case "length on element" -> sizes.addObject().put("metatypeId", element).put("length", 100);
			case "width on connection" -> sizes.addObject().put("metatypeId", flow).put("width", 100);
			case "width without height" -> sizes.addObject().put("metatypeId", element).put("width", 100);
			case "metatype not allowed" -> sizes.addObject().put("metatypeId", other).put("width", 100).put("height", 50);
			case "two sizes" -> {
				sizes.addObject().put("metatypeId", element).put("width", 100).put("height", 50);
				sizes.addObject().put("metatypeId", element).put("width", 110).put("height", 60);
			}
			default -> throw new IllegalArgumentException(kind);
		}
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), architect());
	}

	@Given("the viewpoint {string} allows {string} and {string} with the size {int} x {int} each")
	public void viewpointWithSizes(String name, String first, String second, int width, int height) throws Exception {
		ObjectNode body = body(name + this.suffix, List.of(this.metatypes.get(first), this.metatypes.get(second)),
				List.of());
		ArrayNode sizes = body.putArray("sizes");
		for (String type : List.of(first, second)) {
			sizes.addObject().put("metatypeId", this.metatypes.get(type)).put("width", width).put("height", height);
		}
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), architect());
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(201);
		this.viewpoints.put(name, json());
	}

	@When("the architect removes {string} from {string}")
	public void remove(String metatype, String name) throws Exception {
		JsonNode viewpoint = this.viewpoints.get(name);
		List<String> types = new ArrayList<>();
		viewpoint.path("allowedMetatypes").forEach((type) -> types.add(type.path("id").asString()));
		types.remove(this.metatypes.get(metatype));
		ObjectNode body = body(viewpoint.path("name").asString(), types, List.of());
		this.response = instance().send("PUT", VIEWPOINTS + "/" + viewpoint.path("id").asString(), body.toString(),
				architect(), Map.of("If-Match", "\"" + viewpoint.path("version").asInt() + "\""));
	}

	@Then("^the effective size of \"([^\"]*)\" is (\\d+) x (\\d+) pt and (not )?stored$")
	public void effectiveSize(String metatype, int width, int height, String not) throws Exception {
		JsonNode effective = effectiveOf(metatype);
		assertThat(effective.path("width").asInt()).isEqualTo(width);
		assertThat(effective.path("height").asInt()).isEqualTo(height);
		assertThat(effective.path("length").isNull()).isTrue();
		assertThat(effective.path("sizeStored").asBoolean()).isEqualTo(not == null);
	}

	@Then("^the effective length of \"([^\"]*)\" is (\\d+) pt and (not )?stored$")
	public void effectiveLength(String metatype, int length, String not) throws Exception {
		JsonNode effective = effectiveOf(metatype);
		assertThat(effective.path("length").asInt()).isEqualTo(length);
		assertThat(effective.path("width").isNull()).isTrue();
		assertThat(effective.path("height").isNull()).isTrue();
		assertThat(effective.path("sizeStored").asBoolean()).isEqualTo(not == null);
	}

	@Then("the viewpoint stores no size")
	public void noSize() throws Exception {
		assertThat(json().path("sizes")).isEmpty();
	}

	@Then("the viewpoint stores no size for {string}")
	public void noSizeFor(String metatype) throws Exception {
		for (JsonNode size : json().path("sizes")) {
			assertThat(size.path("metatypeId").asString()).isNotEqualTo(this.metatypes.get(metatype));
		}
	}

	private JsonNode effectiveOf(String metatype) throws Exception {
		for (JsonNode mapping : json().path("effectiveMappings")) {
			if (mapping.path("metatypeId").asString().equals(this.metatypes.get(metatype))) {
				return mapping;
			}
		}
		throw new AssertionError("no effective element of " + metatype);
	}

	private void catalogEntry(String key, String notation, String kind) throws Exception {
		status(200);
		for (JsonNode element : json()) {
			if (element.path("key").asString().equals(key)) {
				assertThat(element.path("notation").asString()).isEqualTo(notation);
				assertThat(element.path("kind").asString()).isEqualTo(kind);
				return;
			}
		}
		throw new AssertionError("no catalog element " + key);
	}

	private void map(String metatype, String element, Integer width, Integer height, String notation, String name)
			throws Exception {
		ObjectNode body = body(name + this.suffix, List.of(this.metatypes.get(metatype)), List.of());
		body.put("notation", notation);
		ObjectNode mapping = body.putArray("mappings")
			.addObject()
			.put("metatypeId", this.metatypes.get(metatype))
			.put("notationElement", element);
		if (width != null) {
			// the size moved out of the mapping: the API ignores it as an unknown property
			mapping.put("defaultWidth", width).put("defaultHeight", height);
		}
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), architect());
	}

	private void change(String name, String ifMatch) throws Exception {
		JsonNode viewpoint = this.viewpoints.get(name);
		List<String> types = new ArrayList<>();
		viewpoint.path("allowedMetatypes").forEach((type) -> types.add(type.path("id").asString()));
		ObjectNode body = body(viewpoint.path("name").asString(), types, List.of()).put("description", "Changed");
		this.response = instance().send("PUT", VIEWPOINTS + "/" + viewpoint.path("id").asString(), body.toString(),
				architect(), Map.of("If-Match", ifMatch));
	}

	private void createWith(String name, List<String> metatypeNames, List<String> connectionNames, Session session)
			throws Exception {
		ObjectNode body = body(name + this.suffix, metatypeNames.stream().map(this.metatypes::get).toList(),
				connectionNames.stream().map(this.metatypes::get).toList());
		this.response = instance().send("POST", VIEWPOINTS, body.toString(), session);
	}

	private static ObjectNode body(String name, List<String> metatypeIds, List<String> connectionIds) {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name);
		ArrayNode types = body.putArray("metatypeIds");
		metatypeIds.forEach(types::add);
		ArrayNode connections = body.putArray("connectionTypeIds");
		connectionIds.forEach(connections::add);
		return body;
	}

	private void metatype(String name, boolean connection) throws Exception {
		this.metatypes.put(name, instance().oidc().single("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES ('%s', '%s', %s) RETURNING id::text"""
			.formatted(INSTANCE, name + this.suffix, connection)));
	}

	private static List<String> ids(JsonNode types) {
		List<String> ids = new ArrayList<>();
		types.forEach((type) -> ids.add(type.path("id").asString()));
		return ids;
	}

	private JsonNode json() {
		return JsonMapper.shared().readTree(this.response.body());
	}

	private static Session architect() throws Exception {
		return instance().architect();
	}

	private static RepositoryInstance instance() throws Exception {
		return MetatypeEditingSteps.sharedInstance();
	}

}
