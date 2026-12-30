package io.oea.steps.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.steps.portal.PortalSteps;
import io.oea.testsupport.repository.RepositoryInstance;
import io.oea.testsupport.repository.RepositoryInstance.Session;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/catalog/catalog-export.feature (us-181-catalog-csv-export) on the instance of
 * {@link CatalogSteps}. Every scenario has a metatype, applications and a catalog of its own and reads only them.
 */
public class CatalogExportSteps {

	private static final String CONFIG = "00000000-0000-0000-0000-000000000001";

	private final String suffix = UUID.randomUUID().toString().substring(0, 8);

	private String metatype;

	private String catalog;

	private String catalogName;

	private HttpResponse<byte[]> response;

	// Given

	@Given("an export catalog {string} with the applications {string}, {string}, {string}, {string}")
	public void catalog(String name, String first, String second, String third, String fourth) throws Exception {
		this.metatype = instance().oidc()
			.single("INSERT INTO metatypes (config_id, name) VALUES ('%s', 'Export Application %s') RETURNING id::text"
				.formatted(CONFIG, this.suffix));
		for (String application : List.of(first, second, third, fourth)) {
			entity(application);
		}
		this.catalogName = name + " " + this.suffix;
		this.catalog = createCatalog(this.catalogName, this.metatype, "instance");
	}

	@Given("the export application {string} exists")
	public void application(String name) throws Exception {
		entity(name);
	}

	@Given("the export application {string} is deleted")
	public void deleted(String name) throws Exception {
		instance().oidc()
			.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE metatype_id = '%s' AND name = '%s'"
				.formatted(this.metatype, name.replace("'", "''")));
	}

	// When

	@When("the {role} exports the export catalog with {string}")
	public void export(Session session, String parameters) throws Exception {
		this.response = get("/api/v1/catalogs/" + this.catalog + "/export", parameters, session);
	}

	@When("the portal reader exports the export catalog through the portal with {string}")
	public void exportPortal(String parameters) throws Exception {
		this.response = get("/api/v1/portal/catalogs/" + this.catalog + "/export", parameters, PortalSteps.portalReader());
	}

	@When("the portal reader exports the catalog {string} through the portal")
	public void exportPrivate(String name) throws Exception {
		String id = instance().oidc()
			.single("SELECT id::text FROM catalogs WHERE name = '%s'".formatted(name.replace("'", "''")));
		this.response = get("/api/v1/portal/catalogs/" + id + "/export", "", PortalSteps.portalReader());
	}

	@When("the portal reader exports the export catalog with {string}")
	public void exportAsPortalReader(String parameters) throws Exception {
		export(PortalSteps.portalReader(), parameters);
	}

	// Then

	@Then("the export file has the header {string} and the rows {string} in this order")
	public void rows(String header, String first) throws Exception {
		assertRows(header, List.of(first));
	}

	@Then("the export file has the header {string} and the rows {string}, {string} in this order")
	public void rows(String header, String first, String second) throws Exception {
		assertRows(header, List.of(first, second));
	}

	@Then("the export file has the header {string} and the rows {string}, {string}, {string} in this order")
	public void rows(String header, String first, String second, String third) throws Exception {
		assertRows(header, List.of(first, second, third));
	}

	@Then("the export file has the header {string} and the rows {string}, {string}, {string}, {string} in this order")
	public void rows(String header, String first, String second, String third, String fourth) throws Exception {
		assertRows(header, List.of(first, second, third, fourth));
	}

	@Then("the export file has the header {string} and no row")
	public void noRow(String header) throws Exception {
		assertRows(header, List.of());
	}

	@Then("the export file is UTF-8 with a byte order mark, CRLF line ends and the name of the catalog in its file name")
	public void format() {
		assertThat(this.response.body()).startsWith(0xEF, 0xBB, 0xBF);
		assertThat(text()).contains("\r\n").doesNotContain("\n\n").startsWith("\uFEFF");
		assertThat(this.response.headers().firstValue("Content-Type").orElse("")).startsWith("text/csv");
		String disposition = this.response.headers().firstValue("Content-Disposition").orElse("");
		assertThat(disposition).startsWith("attachment; filename=\"data-flow-overview-");
		assertThat(disposition).endsWith(".csv\"");
	}

	@Then("the export file has the header {string} and a deleted row {string}")
	public void deletedRow(String header, String name) throws Exception {
		List<String> lines = lines();
		assertThat(lines.get(0)).isEqualTo(header);
		assertThat(lines.stream().filter((line) -> line.startsWith(name + ",")).toList()).hasSize(1)
			.allSatisfy((line) -> assertThat(line).matches(".+,\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z"));
	}

	@Then("the export is answered with {int}")
	public void answer(int status) {
		assertThat(this.response.statusCode()).as(text()).isEqualTo(status);
	}

	@Then("the export is answered with {int} naming {string}")
	public void answerNaming(int status, String field) throws Exception {
		answer(status);
		assertThat(JsonMapper.shared().readTree(text()).path("invalidFields").get(0).asString()).isEqualTo(field);
	}

	@Then("no {string} event names the export catalog")
	public void noEvent(String type) throws Exception {
		assertThat(events(type, null, -1)).isZero();
	}

	@Then("one {string} audit event names the export catalog with channel {string} and {int} rows")
	public void event(String type, String channel, int rows) throws Exception {
		assertThat(events(type, channel, rows)).isEqualTo(1);
	}

	// helpers

	private int events(String type, String channel, int rows) throws Exception {
		String sql = "SELECT count(*)::text FROM audit.events WHERE event_type = '%s' AND target_id = '%s'"
			.formatted(type, this.catalog);
		if (channel != null) {
			sql += " AND details ->> 'channel' = '%s' AND (details ->> 'rows')::int = %d".formatted(channel, rows);
		}
		return Integer.parseInt(instance().oidc().single(sql));
	}

	private void assertRows(String header, List<String> names) {
		List<String> lines = lines();
		assertThat(lines.get(0)).isEqualTo(header);
		assertThat(lines.subList(1, lines.size())).isEqualTo(names);
	}

	/** The lines of the file without the byte order mark; the fixtures have no cell with a comma or a line break. */
	private List<String> lines() {
		assertThat(this.response.statusCode()).as(text()).isEqualTo(200);
		String content = text();
		List<String> lines = new ArrayList<>(List.of(content.substring(1).split("\r\n", -1)));
		assertThat(lines.remove(lines.size() - 1)).as("the file ends with CRLF").isEmpty();
		return lines;
	}

	private String text() {
		return new String(this.response.body(), StandardCharsets.UTF_8);
	}

	private HttpResponse<byte[]> get(String path, String parameters, Session session) throws Exception {
		return instance().getBytes(path + (parameters.isEmpty() ? "" : "?" + encode(parameters)), session, Map.of());
	}

	/** Encodes the values of a query string such as {@code filter=name:eq:=1+1}, leaving the parameter structure. */
	private static String encode(String parameters) {
		List<String> encoded = new ArrayList<>();
		for (String parameter : parameters.split("&")) {
			int at = parameter.indexOf('=');
			encoded.add(parameter.substring(0, at + 1)
					+ java.net.URLEncoder.encode(parameter.substring(at + 1), StandardCharsets.UTF_8));
		}
		return String.join("&", encoded);
	}

	private void entity(String name) throws Exception {
		ObjectNode request = JsonMapper.shared().createObjectNode();
		request.putArray("entities")
			.addObject()
			.put("name", name)
			.put("externalId", "export:" + name + ":" + this.suffix)
			.put("metatypeId", this.metatype);
		HttpResponse<String> written = instance().post("/api/v1/entities/batch", request.toString(),
				instance().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
	}

	private String createCatalog(String name, String primary, String scope) throws Exception {
		ObjectNode body = JsonMapper.shared()
			.createObjectNode()
			.put("name", name)
			.put("primaryMetatypeId", primary)
			.put("scope", scope);
		HttpResponse<String> created = instance().post("/api/v1/catalogs", body.toString(), instance().architect(),
				Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		return JsonMapper.shared().readTree(created.body()).path("id").asString();
	}

	private static RepositoryInstance instance() {
		return CatalogSteps.shared();
	}

}
