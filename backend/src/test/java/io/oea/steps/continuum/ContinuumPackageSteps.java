package io.oea.steps.continuum;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Scenario;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.repository.RepositoryInstance;
import io.oea.testsupport.repository.RepositoryInstance.Session;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Steps for features/continuum/content-packages.feature (us-112-continuum-content-import). The scenarios share an
 * instance of their own; the last scenario closes it.
 */
public class ContinuumPackageSteps {

	private static final Set<String> LAST_SCENARIOS = Set.of("Concurrent imports of the same package", "File one byte above the limit");

	private static final String BASE = "/api/v1/continuum/packages";

	private static RepositoryInstance shared;

	private HttpResponse<String> response;

	private HttpResponse<String> first;

	private HttpResponse<String> second;

	private String packageId;

	private String version = "1.0.0";

	private String seed;

	private final List<Map<String, Object>> elements = new ArrayList<>();

	private final List<Map<String, Object>> connections = new ArrayList<>();

	private String lastBatch;

	@Given("an instance of its own with the continuum model for content packages")
	public void instance() throws Exception {
		synchronized (ContinuumPackageSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start();
				for (String id : List.of("oea-starter-togaf-classic", "oea-starter-continuum")) {
					HttpResponse<String> imported = shared.post("/api/v1/metamodel/starter-packages/" + id + "/import",
							"", shared.metamodelAdmin(), Map.of());
					assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
				}
			}
		}
	}

	@Given("an instance of its own with the continuum model and the package limit of {int} bytes")
	public void limitedInstance(int bytes) throws Exception {
		synchronized (ContinuumPackageSteps.class) {
			if (shared == null) {
				shared = RepositoryInstance.start("--oea.metamodel.import.max-size=" + bytes + "B");
				for (String id : List.of("oea-starter-togaf-classic", "oea-starter-continuum")) {
					HttpResponse<String> imported = shared.post("/api/v1/metamodel/starter-packages/" + id + "/import",
							"", shared.metamodelAdmin(), Map.of());
					assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
				}
			}
		}
	}

	@After
	public void removeFault() throws Exception {
		if (shared != null) {
			shared.oidc().update("DROP TRIGGER IF EXISTS injected_fault ON entities");
		}
	}

	@After
	public void closeAfterTheLastScenario(Scenario scenario) {
		if (LAST_SCENARIOS.contains(scenario.getName())) {
			stop();
		}
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	// ---- When

	@When("the metamodel administrator previews the shipped package {string}")
	public void previewShipped(String id) throws Exception {
		this.response = shared.send("GET", BASE + "/" + id + "/preview", null, shared.metamodelAdmin());
	}

	@When("the metamodel administrator imports the shipped package {string}")
	public void importShipped(String id) throws Exception {
		this.response = shared.send("POST", BASE + "/" + id + "/import", "{\"update\": []}", shared.metamodelAdmin());
	}

	@When("the architect imports the shipped package {string}")
	public void architectImports(String id) throws Exception {
		this.response = shared.send("POST", BASE + "/" + id + "/import", "{\"update\": []}", shared.architect());
	}

	@When("the metamodel administrator uploads the package {string} in version {string} with the ABB name {string}")
	public void upload(String id, String version, String name) throws Exception {
		this.response = multipart(BASE + "/import", id + ".json", miniPackage(id, version, name, false), null);
	}

	@When("the metamodel administrator uploads the package {string} in version {string} with the ABB name {string} and updates the ABB")
	public void uploadWithUpdate(String id, String version, String name) throws Exception {
		this.response = multipart(BASE + "/import", id + ".json", miniPackage(id, version, name, false),
				"[\"" + elementId(id) + "\"]");
	}

	@When("the metamodel administrator uploads a package with a refinement cycle")
	public void cycle() throws Exception {
		this.response = multipart(BASE + "/import", "cycle.json", miniPackage("cycle", "1.0.0", "Cycle A", true), null);
	}

	@When("the metamodel administrator uploads a file named {string}")
	public void uploadNamed(String fileName) throws Exception {
		this.response = multipart(BASE + "/import", fileName, "{}", null);
	}

	@Given("an own ABB with the ID of the element of the package {string}")
	public void ownAbb(String id) throws Exception {
		shared.oidc().update("INSERT INTO entities (external_id, metatype_id, name, created_by) SELECT '"
				+ elementId(id) + "', abb_metatype_id, 'Own foreign', (SELECT min(id) FROM persons) FROM continuum_model");
	}

	// ---- Then

	@Then("the request succeeds with the preview of {string} without conflicts")
	public void previewSucceeds(String id) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode body = json();
		assertThat(body.path("packageId").asString()).isEqualTo(id);
		assertThat(body.path("conflictCount").asInt()).isZero();
		assertThat(body.path("counts").path("abb").asInt()).isGreaterThan(30);
		assertThat(body.path("counts").path("trmCategory").asInt()).isGreaterThan(30);
	}

	@Then("no entity of the package {string} exists")
	public void noEntities(String id) throws Exception {
		assertThat(count("SELECT count(*) FROM entities WHERE source_package_id = '" + id + "'")).isZero();
	}

	@Then("the import log shows created entities and no skipped ones")
	public void created() throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode body = json();
		assertThat(body.path("skippedCount").asInt()).isZero();
		int created = 0;
		for (JsonNode kind : body.path("kinds")) {
			created += kind.path("created").asInt();
		}
		assertThat(created).isGreaterThan(70);
		assertThat(count("SELECT count(*) FROM entities WHERE source_package_id = 'oea-trm'")).isGreaterThan(70);
		assertThat(count("SELECT count(DISTINCT source_package_version) FROM entities WHERE source_package_id = 'oea-trm'"))
			.isEqualTo(1);
	}

	@Then("the package {string} is listed as imported in its version")
	public void listed(String id) throws Exception {
		HttpResponse<String> list = shared.send("GET", BASE, null, shared.metamodelAdmin());
		assertThat(list.statusCode()).isEqualTo(200);
		JsonNode entry = null;
		for (JsonNode candidate : JsonMapper.shared().readTree(list.body())) {
			if (id.equals(candidate.path("packageId").asString())) {
				entry = candidate;
			}
		}
		assertThat(entry).isNotNull();
		assertThat(entry.path("importedVersion").asString()).isEqualTo(entry.path("version").asString());
	}

	@Then("every imported ABB is proposed and classified")
	public void proposed() throws Exception {
		assertThat(count("""
				SELECT count(*) FROM entities e JOIN continuum_model m ON m.abb_metatype_id = e.metatype_id
				WHERE e.source_package_id = 'oea-trm'""")).isGreaterThan(30);
		assertThat(count("""
				SELECT count(*) FROM entities e JOIN continuum_model m ON m.abb_metatype_id = e.metatype_id
				WHERE e.source_package_id = 'oea-trm'
				AND NOT EXISTS (SELECT 1 FROM entity_connections c JOIN entities ce ON ce.id = c.entity_id
				                JOIN metatypes ct ON ct.id = ce.metatype_id
				                WHERE c.source_entity_id = e.id AND ct.name = 'Classified In')""")).isZero();
	}

	@Then("the import log shows nothing created and every element skipped")
	public void nothingCreated() throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode body = json();
		for (JsonNode kind : body.path("kinds")) {
			assertThat(kind.path("created").asInt()).isZero();
		}
		assertThat(body.path("skippedCount").asInt()).isGreaterThan(70);
	}

	@Then("the import log shows {int} created ABB")
	public void createdAbb(int count) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(kind("abb").path("created").asInt()).isEqualTo(count);
	}

	@Then("the import log shows {int} skipped element")
	public void skippedElement(int count) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(json().path("skippedCount").asInt()).isEqualTo(count);
	}

	@Then("the import log shows {int} updated ABB")
	public void updatedAbb(int count) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(kind("abb").path("updated").asInt()).isEqualTo(count);
	}

	@Then("the ABB {string} exists")
	public void abbExists(String name) throws Exception {
		assertThat(count("SELECT count(*) FROM entities WHERE name = '" + name + "' AND deleted_at IS NULL")).isEqualTo(1);
	}

	@Then("the content package request is rejected with 422 {string}")
	public void packageRejected(String code) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		assertThat(this.response.body()).contains(code);
	}

	@Then("the request is rejected with 422 {string} and the error {string} with a line")
	public void rejectedWithLine(String problem, String code) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		JsonNode body = json();
		assertThat(body.path("type").asString()).endsWith(problem);
		JsonNode error = body.path("errors").get(0);
		assertThat(error.path("code").asString()).isEqualTo(code);
		assertThat(error.path("line").asInt()).isPositive();
	}

	@Then("the request is answered with status {int}")
	public void status(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}


	// ---- the package under construction

	private static String idOf(String seed, String key) {
		return UUID.nameUUIDFromBytes((seed + "/" + key).getBytes(StandardCharsets.UTF_8)).toString();
	}

	private String id(String key) {
		return idOf(this.seed, key);
	}

	@Given("the package {string} in version {string}")
	public void startPackage(String id, String version) {
		this.packageId = id;
		this.version = version;
		this.seed = id;
		this.elements.clear();
		this.connections.clear();
	}

	@Given("the package uses the IDs of the package {string}")
	public void usesIds(String seed) {
		this.seed = seed;
	}

	private void element(String key, String part, String name, String parentKey) {
		this.elements.removeIf((entry) -> entry.get("key").equals(key));
		Map<String, Object> entry = new LinkedHashMap<>();
		entry.put("key", key);
		entry.put("part", part);
		entry.put("name", name);
		entry.put("parent", parentKey);
		this.elements.add(entry);
	}

	@Given("the package has the ABB {string}")
	public void abbKey(String key) {
		element(key, "abb", key, null);
	}

	@Given("the package has the ABB {string} named {string}")
	public void abbNamed(String key, String name) {
		element(key, "abb", name, null);
	}

	@Given("the package has {int} ABBs numbered with the prefix {string}")
	public void abbs(int count, String prefix) {
		for (int i = 1; i <= count; i++) {
			element(prefix + " " + i, "abb", prefix + " " + i, null);
		}
	}

	@Given("the package has the TRM category {string}")
	public void category(String key) {
		element(key, "trmCategory", key, null);
	}

	@Given("the package has the TRM category {string} below {string}")
	public void categoryBelow(String key, String parent) {
		element(key, "trmCategory", key, parent);
	}

	@Given("the package has the connection {string} of the type {string} from {string} to {string}")
	public void connection(String key, String part, String source, String target) {
		this.connections.removeIf((entry) -> entry.get("key").equals(key));
		this.connections.add(Map.of("key", key, "part", part, "source", source, "target", target));
	}

	private String built() {
		ObjectNode root = JsonMapper.shared().createObjectNode();
		root.put("formatVersion", "1").put("kind", "continuum-content").put("packageId", this.packageId)
			.put("packageVersion", this.version).put("name", "Package " + this.packageId).put("publisher", "Test");
		ArrayNode list = root.putArray("elements");
		for (Map<String, Object> entry : this.elements) {
			ObjectNode node = list.addObject()
				.put("id", id((String) entry.get("key")))
				.put("part", (String) entry.get("part"))
				.put("name", (String) entry.get("name"))
				.put("description", "d");
			if (entry.get("parent") != null) {
				node.put("parentId", id((String) entry.get("parent")));
			}
			if (entry.get("part").equals("abb")) {
				ObjectNode values = node.putObject("values");
				values.put("continuumLevel", "foundation").put("architectureGovernanceStatus", "proposed")
					.put("89cb9355-6ca8-570a-81d7-0a16009f1d9b", "established");
			}
		}
		ArrayNode links = root.putArray("connections");
		for (Map<String, Object> entry : this.connections) {
			links.addObject()
				.put("id", id((String) entry.get("key")))
				.put("part", (String) entry.get("part"))
				.put("sourceId", id((String) entry.get("source")))
				.put("targetId", id((String) entry.get("target")));
		}
		return root.toString();
	}

	private String idsOf(String keys) {
		ArrayNode ids = JsonMapper.shared().createArrayNode();
		for (String key : keys.split(",")) {
			ids.add(id(key.trim()));
		}
		return ids.toString();
	}

	private String randomIds(int count) {
		ArrayNode ids = JsonMapper.shared().createArrayNode();
		for (int i = 0; i < count; i++) {
			ids.add(new UUID(0xABCDL, i).toString());
		}
		return ids.toString();
	}

	@When("the metamodel administrator previews the built package")
	public void previewBuilt() throws Exception {
		this.response = multipart(BASE + "/preview", "built.json", built(), null);
	}

	@When("the metamodel administrator imports the built package")
	public void importBuilt() throws Exception {
		this.response = multipart(BASE + "/import", "built.json", built(), null);
		remember();
	}

	@When("the metamodel administrator imports the built package updating {string}")
	public void importBuiltUpdating(String keys) throws Exception {
		this.response = multipart(BASE + "/import", "built.json", built(), idsOf(keys));
		remember();
	}

	@When("the metamodel administrator imports the built package with {int} IDs in the update list")
	public void importBuiltWithIds(int count) throws Exception {
		this.response = multipart(BASE + "/import", "built.json", built(), randomIds(count));
		remember();
	}

	private void remember() throws Exception {
		if (this.response.statusCode() == 200) {
			this.lastBatch = json().path("batchId").asString();
		}
	}

	@When("the metamodel administrator imports the built package twice at the same time")
	public void importTwice() throws Exception {
		String body = built();
		CompletableFuture<HttpResponse<String>> one = CompletableFuture.supplyAsync(() -> run(body));
		CompletableFuture<HttpResponse<String>> two = CompletableFuture.supplyAsync(() -> run(body));
		this.response = one.get();
		this.second = two.get();
	}

	private HttpResponse<String> run(String body) {
		try {
			return multipart(BASE + "/import", "built.json", body, null);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	@When("the metamodel administrator uploads the built package padded to {int} bytes")
	public void importPadded(int bytes) throws Exception {
		StringBuilder text = new StringBuilder(built());
		assertThat(text.length()).as("the package is smaller than the size").isLessThanOrEqualTo(bytes);
		while (text.length() < bytes) {
			text.append(' ');
		}
		this.response = multipart(BASE + "/import", "built.json", text.toString(), null);
	}

	@When("the database refuses the entity named {string}")
	public void fault(String name) throws Exception {
		shared.oidc().update("""
				CREATE OR REPLACE FUNCTION injected_fault() RETURNS trigger AS $$
				BEGIN IF NEW.name = '%s' THEN RAISE EXCEPTION 'injected fault'; END IF; RETURN NEW; END $$ LANGUAGE plpgsql"""
			.formatted(name));
		shared.oidc().update(
				"CREATE TRIGGER injected_fault BEFORE INSERT ON entities FOR EACH ROW EXECUTE FUNCTION injected_fault()");
	}

	@Given("the package names the ABB {string} {string}")
	public void rename(String key, String name) {
		element(key, "abb", name, null);
	}

	// ---- the repository before the import

	@Given("an own ABB has the ID of the element {string}")
	public void ownAbbOf(String key) throws Exception {
		shared.oidc().update("INSERT INTO entities (external_id, metatype_id, name, created_by) SELECT '" + id(key)
				+ "', abb_metatype_id, 'Own ' || '" + key + "', (SELECT min(id) FROM persons) FROM continuum_model");
	}

	@Given("the entity of the element {string} is deleted")
	public void deleted(String key) throws Exception {
		shared.oidc().update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) "
				+ "WHERE external_id = '" + id(key) + "'");
	}

	@Given("the entity of the element {string} has an open issue of a solution")
	public void blockedEntity(String key) throws Exception {
		String token = UUID.randomUUID().toString().substring(0, 8);
		String solution = shared.oidc().single(
				"INSERT INTO solutions (id, name, owner_id, created_by, status) VALUES (gen_random_uuid(), 'Blocking " + token
						+ "', (SELECT min(id) FROM persons), (SELECT min(id) FROM persons), 'draft') RETURNING id::text");
		String property = shared.oidc().single(
				"INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Gone " + token
						+ "', 'p_' || substr(md5('" + token + "'), 1, 12), 'string') RETURNING id::text");
		shared.oidc().update(
				"INSERT INTO solution_open_issues (id, solution_id, entity_id, field, property_def_id, kind, kept_value) "
						+ "VALUES (gen_random_uuid(), '" + solution + "', (SELECT id FROM entities WHERE external_id = '"
						+ id(key) + "'), '" + property + "', '" + property + "', 'not-in-metamodel', 'kept')");
	}

	@Given("the evaluation criteria of the category {string} are changed to {string} by the organization")
	public void criteria(String key, String text) throws Exception {
		String entity = shared.oidc().single("SELECT id FROM entities WHERE external_id = '" + id(key) + "'");
		HttpResponse<String> category = shared.send("GET", "/api/v1/continuum/trm/" + entity, null, shared.architect());
		assertThat(category.statusCode()).as(category.body()).isEqualTo(200);
		JsonNode current = JsonMapper.shared().readTree(category.body());
		ObjectNode body = JsonMapper.shared().createObjectNode()
			.put("name", current.path("name").asString())
			.put("description", current.path("description").asString())
			.put("evaluationCriteria", text);
		body.putNull("preferredStandardId");
		body.putArray("acceptedAlternativeIds");
		body.putArray("deprecatedOptionIds");
		HttpResponse<String> saved = shared.send("PUT", "/api/v1/continuum/trm/" + entity, body.toString(),
				shared.architect(), Map.of("If-Match", "\"" + current.path("version").asInt() + "\""));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
	}

	@Given("the organization refines the element {string} with an own ABB")
	public void ownRefinement(String key) throws Exception {
		shared.oidc().update("INSERT INTO entities (metatype_id, name, created_by) SELECT abb_metatype_id, 'Own refiner "
				+ key + "', (SELECT min(id) FROM persons) FROM continuum_model");
		String own = shared.oidc().single("SELECT id FROM entities WHERE name = 'Own refiner " + key + "'");
		String target = shared.oidc().single("SELECT id FROM entities WHERE external_id = '" + id(key) + "'");
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("connections")
			.addObject()
			.put("connectionMetatypeId",
					shared.oidc().single("SELECT id::text FROM metatypes WHERE name = 'Refines'"))
			.put("sourceId", Integer.parseInt(own))
			.put("targetId", Integer.parseInt(target));
		HttpResponse<String> written = shared.post("/api/v1/entities/batch", body.toString(), shared.architect(),
				Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
	}

	// ---- batch writes after the import

	@When("the architect renames the entity of the element {string} to {string} in a batch")
	public void renameInBatch(String key, String name) throws Exception {
		this.response = batchUpsert(id(key), name, "SELECT abb_metatype_id::text FROM continuum_model");
	}

	@When("the architect writes an entity with the unused external ID of the element {string} named {string}")
	public void createByExternalId(String key, String name) throws Exception {
		this.response = batchUpsert(id(key), name,
				"SELECT id::text FROM metatypes WHERE name = 'Application Component'");
	}

	private HttpResponse<String> batchUpsert(String externalId, String name, String metatypeSql) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true).put("strategy", "upsert");
		body.putArray("entities")
			.addObject()
			.put("externalId", externalId)
			.put("name", name)
			.put("metatypeId", shared.oidc().single(metatypeSql));
		return shared.post("/api/v1/entities/batch", body.toString(), shared.architect(), Map.of());
	}

	@Then("the entity {string} is an own entity")
	public void ownEntity(String name) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(count("SELECT count(*) FROM entities WHERE name = '" + name
				+ "' AND source_package_id IS NULL AND deleted_at IS NULL")).isEqualTo(1);
	}

	@When("the architect calls {string} without the permission to change the metamodel")
	public void withoutPermission(String operation) throws Exception {
		Session architect = shared.architect();
		switch (operation) {
			case "listContinuumPackages" -> this.response = shared.send("GET", BASE, null, architect);
			case "previewShippedContinuumPackage" ->
				this.response = shared.send("GET", BASE + "/oea-trm/preview", null, architect);
			case "importShippedContinuumPackage" ->
				this.response = shared.send("POST", BASE + "/oea-trm/import", "{\"update\": []}", architect);
			case "previewContinuumPackage" ->
				this.response = multipart(architect, BASE + "/preview", "a.json", "{}", null);
			case "importContinuumPackage" ->
				this.response = multipart(architect, BASE + "/import", "a.json", "{}", null);
			default -> throw new IllegalArgumentException(operation);
		}
	}

	@When("the architect with the permission to change the metamodel uploads a package with a refinement cycle")
	public void rejectedAudit() throws Exception {
		this.response = multipart(BASE + "/import", "cycle.json", miniPackage("cycle-audit", "1.0.0", "Cycle B", true),
				null);
	}

	// ---- further assertions

	@Then("the request is answered with status {int} and the problem {string}")
	public void statusAndProblem(int status, String type) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		assertThat(this.response.body()).contains("urn:oea:problem:" + type);
	}

	@Then("the request fails with a server error")
	public void serverError() {
		assertThat(this.response.statusCode()).as(this.response.body()).isGreaterThanOrEqualTo(500);
	}

	@Then("nothing of the package {string} is stored")
	public void nothingStored(String id) throws Exception {
		assertThat(count("SELECT count(*) FROM entities WHERE source_package_id = '" + id + "'")).isZero();
		assertThat(count("SELECT count(*) FROM continuum_package_imports WHERE package_id = '" + id + "'")).isZero();
		assertThat(count("SELECT count(*) FROM entities WHERE name LIKE 'Rb %' OR name = 'FAULT'")).isZero();
		assertThat(shared.oidc().audit("continuum.package-imported", id)).isZero();
	}

	@Then("the preview lists the conflict {string} as {string}")
	public void conflictReason(String key, String reason) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode conflict = conflict(key);
		assertThat(conflict.path("updatable").asBoolean()).isEqualTo(reason.equals("updatable"));
		assertThat(conflict.path("reason").isNull() ? "updatable" : conflict.path("reason").asString())
			.isEqualTo(reason);
	}

	private JsonNode conflict(String key) throws Exception {
		for (JsonNode candidate : json().path("conflicts")) {
			if (id(key).equals(candidate.path("id").asString())) {
				return candidate;
			}
		}
		throw new AssertionError("no conflict " + key + " in " + this.response.body());
	}

	@Then("the import log shows {int} created, {int} updated, {int} unchanged and {int} skipped ABBs")
	public void abbCounts(int created, int updated, int unchanged, int skipped) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		JsonNode abb = kind("abb");
		assertThat(List.of(abb.path("created").asInt(), abb.path("updated").asInt(), abb.path("unchanged").asInt(),
				abb.path("skipped").asInt())).containsExactly(created, updated, unchanged, skipped);
	}

	@Then("the import log lists {int} skipped with the reason {string}")
	public void skippedReason(int count, String reason) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		int found = 0;
		for (JsonNode skipped : json().path("skipped")) {
			if (reason.equals(skipped.path("reason").asString())) {
				found++;
			}
		}
		assertThat(found).as(this.response.body()).isEqualTo(count);
	}

	@Then("the import log names {int} elements no longer in the package and lists {int} names")
	public void noLonger(int count, int names) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(json().path("noLongerInPackageCount").asInt()).isEqualTo(count);
		assertThat(json().path("noLongerInPackage").size()).isEqualTo(names);
	}

	@Then("the preview names {int} elements no longer in the package and lists {int} names")
	public void previewNoLonger(int count, int names) throws Exception {
		noLonger(count, names);
	}

	@Then("the {int} entities no longer in the package keep the version {string}")
	public void keepVersion(int count, String version) throws Exception {
		assertThat(count("SELECT count(*) FROM entities WHERE source_package_id = '" + this.packageId
				+ "' AND source_package_version = '" + version + "' AND deleted_at IS NULL")).isEqualTo(count);
	}

	@Then("the origin of the element {string} names the version {string}")
	public void originVersion(String key, String version) throws Exception {
		assertThat(shared.oidc().single("SELECT source_package_version FROM entities WHERE external_id = '" + id(key) + "'"))
			.isEqualTo(version);
	}

	@Then("the entity of the element {string} is named {string}")
	public void entityName(String key, String name) throws Exception {
		assertThat(shared.oidc().single("SELECT name FROM entities WHERE external_id = '" + id(key) + "'")).isEqualTo(name);
	}

	private final Map<String, String> versions = new LinkedHashMap<>();

	@Given("the entity version of the element {string} is noted")
	public void noteVersion(String key) throws Exception {
		this.versions.put(key,
				shared.oidc().single("SELECT version FROM entities WHERE external_id = '" + id(key) + "'"));
	}

	@Then("the entity version of the element {string} is {string} than noted")
	public void versionChange(String key, String change) throws Exception {
		String now = shared.oidc().single("SELECT version FROM entities WHERE external_id = '" + id(key) + "'");
		int before = Integer.parseInt(this.versions.get(key));
		assertThat(Integer.parseInt(now)).isEqualTo(change.equals("higher") ? before + 1 : before);
	}

	@Then("the evaluation criteria of the category {string} are {string}")
	public void criteriaAre(String key, String text) throws Exception {
		String entity = shared.oidc().single("SELECT id FROM entities WHERE external_id = '" + id(key) + "'");
		HttpResponse<String> category = shared.send("GET", "/api/v1/continuum/trm/" + entity, null, shared.architect());
		assertThat(JsonMapper.shared().readTree(category.body()).path("evaluationCriteria").asString()).isEqualTo(text);
	}

	@Then("the own refinement of the element {string} still exists")
	public void refinementExists(String key) throws Exception {
		assertThat(count("""
				SELECT count(*) FROM entity_connections c JOIN entities s ON s.id = c.source_entity_id
				JOIN entities t ON t.id = c.target_entity_id
				WHERE s.name = 'Own refiner %s' AND t.external_id = '%s' AND t.deleted_at IS NULL""".formatted(key, id(key))))
			.isEqualTo(1);
	}

	@Then("one batch ID is on the import event and on every entity event of the import")
	public void oneBatch() throws Exception {
		assertThat(this.lastBatch).isNotBlank();
		assertThat(shared.oidc().audit("continuum.package-imported", this.lastBatch)).isEqualTo(1);
		int created = shared.oidc().audit("entity.created", this.lastBatch);
		assertThat(created).isEqualTo(count("SELECT count(*) FROM entities WHERE source_package_id = '" + this.packageId
				+ "'"));
	}

	@Then("the rejected import is audited as {string}")
	public void rejectedAudited(String event) throws Exception {
		assertThat(this.response.statusCode()).isEqualTo(422);
		assertThat(shared.oidc().audit(event)).isGreaterThanOrEqualTo(1);
	}

	@Then("the preview of the package was not audited as rejected")
	public void previewNotAudited() throws Exception {
		int before = shared.oidc().audit("continuum.package-rejected");
		HttpResponse<String> preview = multipart(BASE + "/preview", "cycle.json",
				miniPackage("cycle-preview", "1.0.0", "Cycle P", true), null);
		assertThat(preview.statusCode()).isEqualTo(422);
		assertThat(shared.oidc().audit("continuum.package-rejected")).isEqualTo(before);
	}

	@Then("both imports are answered with status 200 and together create {int} ABBs once")
	public void serialized(int count) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(this.second.statusCode()).as(this.second.body()).isEqualTo(200);
		JsonNode a = JsonMapper.shared().readTree(this.response.body());
		JsonNode b = JsonMapper.shared().readTree(this.second.body());
		int createdA = 0;
		int createdB = 0;
		for (JsonNode kind : a.path("kinds")) {
			createdA += kind.path("created").asInt();
		}
		for (JsonNode kind : b.path("kinds")) {
			createdB += kind.path("created").asInt();
		}
		assertThat(List.of(createdA, createdB)).containsExactlyInAnyOrder(count, 0);
		assertThat(count("SELECT count(*) FROM entities WHERE source_package_id = '" + this.packageId + "'"))
			.isEqualTo(count);
		assertThat(count("SELECT count(*) FROM continuum_package_imports WHERE package_id = '" + this.packageId + "'"))
			.isEqualTo(2);
	}

	@Then("the package {string} is not offered by the starter packages")
	public void notStarter(String id) throws Exception {
		HttpResponse<String> starters = shared.send("GET", "/api/v1/metamodel/starter-packages", null,
				shared.metamodelAdmin());
		assertThat(starters.statusCode()).isEqualTo(200);
		assertThat(starters.body()).doesNotContain(id);
	}

	@Then("the TRM tree of the package {string} has {int} levels")
	public void treeLevels(String id, int levels) throws Exception {
		int deepest = 0;
		for (int level = 1; level <= 6; level++) {
			StringBuilder sql = new StringBuilder("SELECT count(*) FROM entities e0");
			for (int i = 1; i < level; i++) {
				sql.append(" JOIN entities e").append(i).append(" ON e").append(i).append(".id = e").append(i - 1)
					.append(".parent_entity_id");
			}
			sql.append(" WHERE e0.source_package_id = '").append(id).append("' AND e").append(level - 1)
				.append(".parent_entity_id IS NULL AND e0.metatype_id = (SELECT trm_category_metatype_id FROM continuum_model)");
			if (count(sql.toString()) > 0) {
				deepest = level;
			}
		}
		assertThat(deepest).isEqualTo(levels);
	}

	@Then("the coverage analysis counts {int} approved ABBs and at least {int} ABBs")
	public void coverage(int approved, int total) throws Exception {
		HttpResponse<String> coverage = shared.send("GET", "/api/v1/continuum/coverage", null, shared.architect());
		assertThat(coverage.statusCode()).as(coverage.body()).isEqualTo(200);
		JsonNode body = JsonMapper.shared().readTree(coverage.body());
		assertThat(body.path("approvedAbbCount").asInt()).isEqualTo(approved);
		assertThat(body.path("abbCount").asInt()).isGreaterThanOrEqualTo(total);
	}

	@Then("the second import of the package changed nothing")
	public void unchangedAfterSecond() throws Exception {
		assertThat(count("SELECT count(*) FROM entities WHERE source_package_id = 'oea-trm' AND version > 1")).isZero();
	}

	@When("the metamodel administrator lists the packages")
	public void list() throws Exception {
		this.response = shared.send("GET", BASE, null, shared.metamodelAdmin());
	}

	// ---- helpers

	private JsonNode json() throws Exception {
		return JsonMapper.shared().readTree(this.response.body());
	}

	private JsonNode kind(String kind) throws Exception {
		for (JsonNode candidate : json().path("kinds")) {
			if (kind.equals(candidate.path("kind").asString())) {
				return candidate;
			}
		}
		throw new AssertionError("no kind " + kind + " in " + this.response.body());
	}

	private static int count(String sql) throws Exception {
		return Integer.parseInt(shared.oidc().single(sql));
	}

	private static String elementId(String packageId) {
		return UUID.nameUUIDFromBytes((packageId + ":abb").getBytes(StandardCharsets.UTF_8)).toString();
	}

	private static String miniPackage(String id, String version, String name, boolean cycle) {
		String abb = abb(elementId(id), name);
		String second = abb(UUID.nameUUIDFromBytes((id + ":second").getBytes(StandardCharsets.UTF_8)).toString(),
				name + " Second");
		String third = abb(UUID.nameUUIDFromBytes((id + ":third").getBytes(StandardCharsets.UTF_8)).toString(),
				name + " Third");
		String a = elementId(id);
		String b = UUID.nameUUIDFromBytes((id + ":second").getBytes(StandardCharsets.UTF_8)).toString();
		String c = UUID.nameUUIDFromBytes((id + ":third").getBytes(StandardCharsets.UTF_8)).toString();
		String elements = cycle ? abb + "," + second + "," + third : abb;
		String connections = cycle ? connection(a, b, "1") + "," + connection(b, c, "2") + "," + connection(c, a, "3")
				: "";
		return """
				{
				  "formatVersion": "1",
				  "kind": "continuum-content",
				  "packageId": "%s",
				  "packageVersion": "%s",
				  "name": "Package %s",
				  "publisher": "Test",
				  "elements": [%s],
				  "connections": [%s]
				}
				""".formatted(id, version, id, elements, connections);
	}

	private static String abb(String id, String name) {
		return """
				{"id": "%s", "part": "abb", "name": "%s", "description": "d",
				 "values": {"continuumLevel": "foundation", "architectureGovernanceStatus": "proposed",
				            "89cb9355-6ca8-570a-81d7-0a16009f1d9b": "established"}}"""
			.formatted(id, name);
	}

	private static String connection(String source, String target, String n) {
		return """
				{"id": "%s", "part": "refines", "sourceId": "%s", "targetId": "%s"}"""
			.formatted(UUID.nameUUIDFromBytes(("c" + n + source).getBytes(StandardCharsets.UTF_8)), source, target);
	}

	private HttpResponse<String> multipart(String path, String fileName, String content, String update)
			throws Exception {
		return multipart(shared.metamodelAdmin(), path, fileName, content, update);
	}

	private static HttpResponse<String> multipart(Session session, String path, String fileName, String content,
			String update) throws Exception {
		String boundary = "----oea" + UUID.randomUUID();
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + fileName
				+ "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.writeBytes(content.getBytes(StandardCharsets.UTF_8));
		body.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
		if (update != null) {
			body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"update\"\r\n"
					+ "Content-Type: application/json\r\n\r\n" + update + "\r\n").getBytes(StandardCharsets.UTF_8));
		}
		body.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(shared.oidc().url() + path))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token())
			.header("X-XSRF-TOKEN", session.csrfToken())
			.header("Content-Type", "multipart/form-data; boundary=" + boundary)
			.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
		return shared.oidc().send(request);
	}

}
