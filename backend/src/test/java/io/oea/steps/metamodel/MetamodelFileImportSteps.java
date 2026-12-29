package io.oea.steps.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.metamodel.MetamodelInstance;
import io.oea.testsupport.metamodel.MetamodelInstance.Session;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/metamodel/metamodel-file-import.feature. The scenarios share one new instance and its logins; the
 * names of the types of each scenario are its own.
 */
public class MetamodelFileImportSteps {

	private static final JsonMapper JSON = JsonMapper.shared();

	private static MetamodelInstance shared;

	private ObjectNode file;

	private String fileName = "file.json";

	private byte[] fileBytes;

	private HttpResponse<String> response;

	private JsonNode preview;

	private String batchId;

	private int importsBefore;

	@Given("a new instance for the file import with a metamodel administrator and a viewer logged in through the IdP")
	public void instance() throws Exception {
		synchronized (MetamodelFileImportSteps.class) {
			if (shared == null) {
				shared = MetamodelInstance.start();
				shared.oidc().update("""
						INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
						VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
			}
		}
		this.file = null;
		this.fileBytes = null;
		this.preview = null;
	}

	@AfterAll
	public static void stop() {
		if (shared != null) {
			shared.close();
			shared = null;
		}
	}

	@Given("the starter package {string} has been imported for the file import")
	public void importStarter(String packageId) throws Exception {
		if ("0".equals(shared.oidc().single("SELECT count(*)::text FROM metatypes WHERE source_package_id = '" + packageId
				+ "'"))) {
			HttpResponse<String> imported = shared.post("/api/v1/metamodel/starter-packages/" + packageId + "/import", "",
					shared.metamodelAdmin());
			assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
		}
	}

	// ── the file ──────────────────────────────────────────────────────────────

	private ObjectNode head() throws Exception {
		HttpResponse<String> exported = shared.get("/api/v1/metamodel/export?format=json&content=organization",
				shared.metamodelAdmin());
		assertThat(exported.statusCode()).as(exported.body()).isEqualTo(200);
		return (ObjectNode) JSON.readTree(exported.body());
	}

	private static ObjectNode type(ObjectNode file, String name) {
		ObjectNode type = ((ArrayNode) file.get("metatypes")).addObject();
		type.put("id", UUID.randomUUID().toString()).put("name", name).put("isConnection", false)
			.put("isComposition", false).put("mentionableBeforeGoLive", false).put("sortOrder", 0)
			.put("scope", "organization");
		type.putArray("connectionConstraints");
		type.putArray("propertyMappings");
		return type;
	}

	@Given("a file of the export with the new types {string}, {string}, {string}, {string} and {string}")
	public void fiveTypes(String a, String b, String c, String d, String e) throws Exception {
		this.file = head();
		for (String name : List.of(a, b, c, d, e)) {
			type(this.file, name);
		}
	}

	@Given("a file of the export with the new type {string}")
	public void oneType(String name) throws Exception {
		this.file = head();
		type(this.file, name);
	}

	@Given("a file of the export with a new type named {string}")
	public void namedType(String name) throws Exception {
		oneType(name);
	}

	@Given("a file of the export with the new types {string}, {string} and {string} and the changed type {string}")
	public void chosen(String a, String b, String c, String existing) throws Exception {
		shared.oidc().update("DELETE FROM metatypes WHERE name = '" + existing + "'");
		shared.oidc().update("INSERT INTO metatypes (id, config_id, name, abbreviation) VALUES ('" + UUID.randomUUID()
				+ "', '00000000-0000-0000-0000-000000000001', '" + existing + "', 'OLD')");
		String id = shared.oidc().single("SELECT id::text FROM metatypes WHERE name = '" + existing + "'");
		this.file = head();
		for (String name : List.of(a, b, c)) {
			type(this.file, name);
		}
		// the export holds the existing type: the file changes it
		for (JsonNode type : this.file.get("metatypes")) {
			if (id.equals(type.path("id").asString())) {
				((ObjectNode) type).put("abbreviation", "NEW");
			}
		}
	}

	@Given("a file {string} with the content {string}")
	public void raw(String name, String content) throws Exception {
		this.importsBefore = shared.oidc().audit("metamodel.file-imported");
		this.fileName = name;
		this.fileBytes = content.getBytes(StandardCharsets.UTF_8);
	}

	@Given("the metamodel accepts imports only")
	public void importOnly() throws Exception {
		shared.oidc().update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE scope = 'instance'");
	}

	// ── requests ──────────────────────────────────────────────────────────────

	private byte[] bytes() throws Exception {
		return (this.fileBytes != null) ? this.fileBytes : JSON.writeValueAsBytes(this.file);
	}

	@When("the metamodel administrator previews the file")
	public void administratorPreviews() throws Exception {
		this.response = multipart(shared.metamodelAdmin(), "/api/v1/metamodel/import/file/preview", null, null);
		if (this.response.statusCode() == 200) {
			this.preview = JSON.readTree(this.response.body());
		}
	}

	@When("the viewer previews the file")
	public void viewerPreviews() throws Exception {
		this.response = multipart(shared.viewer(), "/api/v1/metamodel/import/file/preview", null, null);
	}

	@When("the metamodel administrator imports the preselected entries")
	public void importPreselected() throws Exception {
		administratorPreviews();
		List<String> keys = new ArrayList<>();
		this.preview.path("entries").forEach((entry) -> {
			if (entry.path("selected").asBoolean()) {
				keys.add(entry.path("key").asString());
			}
		});
		importKeys(keys);
	}

	@When("the metamodel administrator imports the entries {string}, {string} and {string}")
	public void importNamed(String a, String b, String c) throws Exception {
		importKeys(keysOf(List.of(a, b, c)));
	}

	private List<String> keysOf(List<String> names) {
		List<String> keys = new ArrayList<>();
		this.preview.path("entries").forEach((entry) -> {
			if (names.contains(entry.path("name").asString())) {
				keys.add(entry.path("key").asString());
			}
		});
		assertThat(keys).hasSameSizeAs(names);
		return keys;
	}

	private void importKeys(List<String> keys) throws Exception {
		String fingerprint = this.preview.path("fingerprint").asString();
		this.response = multipart(shared.metamodelAdmin(), "/api/v1/metamodel/import/file",
				JSON.writeValueAsString(keys), fingerprint);
		if (this.response.statusCode() == 200) {
			this.batchId = JSON.readTree(this.response.body()).path("batchId").asString();
		}
	}

	@When("the metamodel administrator renames the type {string} to {string}")
	public void rename(String name, String to) throws Exception {
		String id = shared.oidc().single("SELECT id::text FROM metatypes WHERE name = '" + name + "'");
		String version = shared.oidc().single("SELECT version::text FROM metatypes WHERE id = '" + id + "'");
		ObjectNode body = JSON.createObjectNode();
		body.put("name", to).put("configId", "00000000-0000-0000-0000-000000000001");
		this.response = shared.send("PUT", "/api/v1/metamodel/metatypes/" + id, body.toString(), shared.metamodelAdmin(),
				java.util.Map.of("If-Match", "\"" + version + "\""));
	}

	// ── results ───────────────────────────────────────────────────────────────

	@Then("the preview lists the {int} types as {string} and preselected")
	public void listed(int count, String status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		long matching = this.preview.path("entries")
			.valueStream()
			.filter((entry) -> "metatype".equals(entry.path("kind").asString()))
			.filter((entry) -> status.equals(entry.path("status").asString()) && entry.path("selected").asBoolean())
			.count();
		assertThat(matching).isEqualTo(count);
	}

	@Then("the preview shows the type {string} as {string} with the reason {string}")
	public void blocked(String name, String status, String reason) {
		JsonNode entry = entryNamed(name);
		assertThat(entry.path("status").asString()).isEqualTo(status);
		assertThat(entry.path("reason").asString()).isEqualTo(reason);
	}

	private JsonNode entryNamed(String name) {
		return this.preview.path("entries")
			.valueStream()
			.filter((each) -> "metatype".equals(each.path("kind").asString()) && name.equals(each.path("name").asString()))
			.findFirst()
			.orElseThrow();
	}

	@Then("importing the type {string} is rejected with {int} and nothing is stored")
	public void importRejected(String name, int status) throws Exception {
		String key = entryNamed(name).path("key").asString();
		int before = Integer.parseInt(shared.oidc().single("SELECT count(*)::text FROM metatypes"));
		importKeys(List.of(key));
		assertThat(this.response.statusCode()).isEqualTo(status);
		assertThat(Integer.parseInt(shared.oidc().single("SELECT count(*)::text FROM metatypes"))).isEqualTo(before);
	}

	@Then("the preview is rejected with 422 naming a line and a column")
	public void rejectedWithPosition() throws Exception {
		assertThat(this.response.statusCode()).isEqualTo(422);
		JsonNode error = JSON.readTree(this.response.body()).path("errors").get(0);
		assertThat(error.path("line").asInt()).isPositive();
		assertThat(error.path("message").asString()).containsPattern("column \\d+");
	}

	@Then("the preview is rejected with {int}")
	public void rejected(int status) {
		assertThat(this.response.statusCode()).isEqualTo(status);
	}

	@Then("the import answers 200 with the batch ID")
	public void imported() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
		assertThat(this.batchId).isNotBlank();
	}

	@Then("the rename answers 200")
	public void renamed() {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@Then("the instance holds the {int} types with the scope {string}")
	public void holdsFive(int count, String scope) throws Exception {
		assertThat(Integer.parseInt(shared.oidc().single("SELECT count(*)::text FROM metatypes WHERE name LIKE 'File A%' AND scope = '"
				+ scope + "'"))).isEqualTo(count);
	}

	@Then("the instance holds the type {string}")
	public void holds(String name) throws Exception {
		assertThat(shared.oidc().single("SELECT count(*)::text FROM metatypes WHERE name = '" + name + "'")).isEqualTo("1");
	}

	@Then("the instance holds no type {string}")
	public void holdsNot(String name) throws Exception {
		assertThat(shared.oidc().single("SELECT count(*)::text FROM metatypes WHERE name = '" + name + "'")).isEqualTo("0");
	}

	@Then("the type {string} still has the abbreviation {string}")
	public void abbreviation(String name, String abbreviation) throws Exception {
		assertThat(shared.oidc().single("SELECT abbreviation FROM metatypes WHERE name = '" + name + "'"))
			.isEqualTo(abbreviation);
	}

	@Then("the audit trail holds {int} type imports with the batch ID of the import")
	public void audited(int count) throws Exception {
		assertThat(shared.oidc().audit("metamodel.metatype-imported", "\"batchId\": \"" + this.batchId + "\"")).isEqualTo(count);
	}

	@Then("the audit trail holds no import of the file")
	public void notAudited() throws Exception {
		assertThat(shared.oidc().audit("metamodel.file-imported")).isEqualTo(this.importsBefore);
	}

	// ── multipart ─────────────────────────────────────────────────────────────

	private HttpResponse<String> multipart(Session session, String path, String entries, String fingerprint) throws Exception {
		String boundary = "----oea" + UUID.randomUUID();
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + this.fileName
				+ "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.writeBytes(bytes());
		body.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
		if (entries != null) {
			body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"entries\"\r\n"
					+ "Content-Type: application/json\r\n\r\n" + entries + "\r\n").getBytes(StandardCharsets.UTF_8));
		}
		if (fingerprint != null) {
			body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"fingerprint\"\r\n\r\n"
					+ fingerprint + "\r\n").getBytes(StandardCharsets.UTF_8));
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
