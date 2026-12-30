package io.oea.steps.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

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
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Steps for features/metamodel/viewpoint-exchange.feature (change us-079-viewpoint-exchange), on the instance of the
 * metamodel features. The architect holds {@code viewpoint:manage}, the viewer does not. Names carry no suffix: the
 * instance is shared, so every scenario has its own names.
 */
public class ViewpointExchangeSteps {

	private static final String VIEWPOINTS = "/api/v1/admin/viewpoints";

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private final Map<String, String> ids = new HashMap<>();

	private HttpResponse<byte[]> download;

	private HttpResponse<String> response;

	private byte[] file;

	private String fileText;

	private UUID fileViewpoint;

	private String packageViewpointName;

	private static RepositoryInstance instance() throws Exception {
		return MetatypeEditingSteps.sharedInstance();
	}

	@Given("the instance for the viewpoint exchange has the name {string}")
	public void slug(String slug) throws Exception {
		instance().oidc().update("INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, "
				+ "setup_phase_ended_by_action) VALUES (1, '" + slug + "', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING");
	}

	@Given("the starter package {string} has been imported for the viewpoint exchange")
	public void starter(String packageId) throws Exception {
		if ("0".equals(instance().oidc().single("SELECT count(*)::text FROM metatypes WHERE source_package_id = '"
				+ packageId + "'"))) {
			HttpResponse<String> imported = instance().post("/api/v1/metamodel/starter-packages/" + packageId + "/import",
					"", instance().metamodelAdmin(), Map.of());
			assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
		}
	}

	private String type(String name) throws Exception {
		String existing = instance().oidc().single("SELECT coalesce(max(id::text), '') FROM metatypes WHERE name = '" + name
				+ "' AND config_id = '" + INSTANCE + "'");
		if (!existing.isEmpty()) {
			return existing;
		}
		String id = UUID.randomUUID().toString();
		instance().oidc().update("INSERT INTO metatypes (id, config_id, name, scope) VALUES ('" + id + "', '" + INSTANCE
				+ "', '" + name + "', 'organization')");
		return id;
	}

	@Given("the architect created the viewpoint {string} with the types {string} and {string}")
	public void created(String name, String first, String second) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name);
		ArrayNode types = body.putArray("metatypeIds");
		types.add(type(first));
		types.add(type(second));
		HttpResponse<String> created = instance().send("POST", VIEWPOINTS, body.toString(), instance().architect());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		this.ids.put(name, JsonMapper.shared().readTree(created.body()).path("id").asString());
	}

	private HttpResponse<byte[]> export(Session session, String id, String format) throws Exception {
		return instance().getBytes(VIEWPOINTS + "/" + id + "/export?format=" + format, session, Map.of());
	}

	@When("the architect exports the viewpoint {string} as {string}")
	public void exports(String name, String format) throws Exception {
		this.download = export(instance().architect(), this.ids.get(name), format);
		this.fileText = new String(this.download.body(), StandardCharsets.UTF_8);
	}

	@When("the viewer exports the viewpoint {string} as {string}")
	public void viewerExports(String name, String format) throws Exception {
		this.download = export(instance().viewer(), this.ids.get(name), format);
		this.response = null;
	}

	@Given("the architect exported the viewpoint {string} as {string} and it is no longer in the instance")
	public void exportedAndRemoved(String name, String format) throws Exception {
		exportedAs(name, format);
		this.fileViewpoint = UUID.fromString(this.ids.get(name));
		instance().oidc().update("DELETE FROM viewpoints WHERE id = '" + this.ids.get(name) + "'");
	}

	@Given("the architect exported the viewpoint {string} as {string}")
	public void exportedAs(String name, String format) throws Exception {
		HttpResponse<byte[]> exported = export(instance().architect(), this.ids.get(name), format);
		assertThat(exported.statusCode()).isEqualTo(200);
		this.file = exported.body();
		this.fileViewpoint = UUID.fromString(this.ids.get(name));
	}

	@Given("the architect exported the viewpoint {string} as {string} and the type {string} is removed from the file")
	public void exportedWithoutType(String name, String format, String type) throws Exception {
		exportedAs(name, format);
		// the type is a type of another instance: it gets an ID and a name this instance lacks
		String id = type(type);
		this.file = new String(this.file, StandardCharsets.UTF_8).replace(id, UUID.randomUUID().toString())
			.replace(type, "Lost " + type)
			.getBytes(StandardCharsets.UTF_8);
	}

	@Given("the architect exported the first viewpoint of a package as {string}")
	public void exportedPackageViewpoint(String format) throws Exception {
		String id = instance().oidc().single("SELECT id::text FROM viewpoints WHERE viewpoint_type = 'system-defined' ORDER BY name LIMIT 1");
		this.packageViewpointName = instance().oidc().single("SELECT name FROM viewpoints WHERE id = '" + id + "'");
		HttpResponse<byte[]> exported = export(instance().architect(), id, format);
		assertThat(exported.statusCode()).isEqualTo(200);
		this.file = exported.body();
	}

	@When("the architect imports the file as a new viewpoint")
	public void importsNew() throws Exception {
		this.response = upload(instance().architect(), "create", null, null, null);
	}

	@When("the architect imports the file as a new viewpoint named {string}")
	public void importsNamed(String name) throws Exception {
		this.response = upload(instance().architect(), "create", name, null, null);
	}

	@When("the architect overwrites the viewpoint {string} with the file")
	public void overwrites(String name) throws Exception {
		String version = instance().oidc().single("SELECT version::text FROM viewpoints WHERE id = '" + this.ids.get(name)
				+ "'");
		this.response = upload(instance().architect(), "overwrite", null, this.ids.get(name), version);
	}

	@When("the viewer imports a file")
	public void viewerImports() throws Exception {
		this.response = upload(instance().viewer(), "create", null, null, null);
	}

	private HttpResponse<String> upload(Session session, String mode, String name, String target, String version)
			throws Exception {
		String boundary = "----oea" + UUID.randomUUID();
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"viewpoint.yaml\"\r\n"
				+ "Content-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.writeBytes((this.file != null) ? this.file : "{}".getBytes(StandardCharsets.UTF_8));
		body.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
		for (Map.Entry<String, String> part : java.util.Arrays.asList(Map.entry("mode", mode),
				Map.entry("name", name == null ? "" : name), Map.entry("targetId", target == null ? "" : target),
				Map.entry("targetVersion", version == null ? "" : version))) {
			if (!part.getValue().isEmpty()) {
				body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + part.getKey() + "\"\r\n\r\n"
						+ part.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
			}
		}
		body.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(instance().oidc().url() + VIEWPOINTS + "/import"))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token())
			.header("X-XSRF-TOKEN", session.csrfToken())
			.header("Content-Type", "multipart/form-data; boundary=" + boundary)
			.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
		return instance().oidc().send(request);
	}

	// ── results ───────────────────────────────────────────────────────────────

	@Then("the exchange answer is {int}")
	public void status(int status) {
		if (this.response != null) {
			assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
		}
		else {
			assertThat(this.download.statusCode()).isEqualTo(status);
		}
	}

	@Then("the exchange answer is {int} with a file named for {string}")
	public void fileNamed(int status, String name) {
		assertThat(this.download.statusCode()).isEqualTo(status);
		assertThat(this.download.headers().firstValue("Content-Disposition").orElse(""))
			.startsWith("attachment; filename=\"oea-viewpoint-" + name + "-");
	}

	@Then("the file holds the viewpoint {string} with {int} element types and the type {string}")
	public void holds(String name, int count, String type) throws Exception {
		JsonNode tree = YAMLMapper.shared().readTree(this.fileText);
		assertThat(tree.path("format").asString()).isEqualTo("oea-viewpoint-export");
		assertThat(tree.path("viewpoint").path("name").asString()).isEqualTo(name);
		assertThat(tree.path("viewpoint").path("id").asString()).isEqualTo(this.ids.get(name));
		assertThat(tree.path("viewpoint").path("metatypeIds")).hasSize(count);
		assertThat(tree.path("metatypes")).extracting((each) -> each.path("name").asString()).contains(type);
	}

	@Then("the audit trail holds the export of the viewpoint {string}")
	public void audited(String name) throws Exception {
		assertThat(instance().oidc().audit("viewpoint.exported", "\"name\": \"" + name + "\"")).isPositive();
	}

	@Then("the instance holds the viewpoint {string} with the ID of the file")
	public void sameId(String name) throws Exception {
		assertThat(instance().oidc().single("SELECT id::text FROM viewpoints WHERE name = '" + name + "'"))
			.isEqualTo(this.fileViewpoint.toString());
	}

	@Then("the exchange answer is 409 with the proposed name {string}")
	public void taken(String proposed) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(409);
		assertThat(JsonMapper.shared().readTree(this.response.body()).path("suggestedName").asString()).isEqualTo(proposed);
	}

	@Then("the instance holds the viewpoints {string} and {string}")
	public void holdsBoth(String first, String second) throws Exception {
		assertThat(instance().oidc().single("SELECT count(*)::text FROM viewpoints WHERE name IN ('" + first + "', '"
				+ second + "')")).isEqualTo("2");
	}

	@Then("the viewpoint {string} is user-defined and the architect can change it")
	public void editable(String name) throws Exception {
		JsonNode stored = JsonMapper.shared().readTree(this.response.body());
		assertThat(stored.path("name").asString()).isEqualTo(name);
		assertThat(stored.path("viewpointType").asString()).isEqualTo("user-defined");
		ObjectNode write = JsonMapper.shared().createObjectNode().put("name", name + " edited");
		ArrayNode types = write.putArray("metatypeIds");
		stored.path("allowedMetatypes").forEach((type) -> types.add(type.path("id").asString()));
		ArrayNode relations = write.putArray("connectionTypeIds");
		stored.path("allowedRelations").forEach((type) -> relations.add(type.path("id").asString()));
		write.put("notation", stored.path("notation").asString());
		write.set("mappings", stored.path("mappings"));
		write.set("sizes", stored.path("sizes"));
		HttpResponse<String> edited = instance().send("PUT", VIEWPOINTS + "/" + stored.path("id").asString(),
				write.toString(), instance().architect(),
				Map.of("If-Match", "\"" + stored.path("version").asInt() + "\""));
		assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
	}

	@Then("the exchange answer is 422 naming the missing type {string}")
	public void missing(String type) throws Exception {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(422);
		JsonNode errors = JsonMapper.shared().readTree(this.response.body()).path("errors");
		assertThat(errors).anySatisfy((error) -> {
			assertThat(error.path("code").asString()).isEqualTo("UNKNOWN_TYPE");
			assertThat(error.path("message").asString()).contains("Lost " + type);
		});
	}

	@Then("the instance holds no viewpoint {string}")
	public void holdsNot(String name) throws Exception {
		assertThat(instance().oidc().single("SELECT count(*)::text FROM viewpoints WHERE name = '" + name + "'"))
			.isEqualTo("0");
	}

}
