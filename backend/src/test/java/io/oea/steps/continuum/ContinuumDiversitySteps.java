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
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps for features/continuum/continuum-technology-diversity.feature and continuum-conformance-export.feature, and the
 * TRM scenarios of the drift (us-120-technology-diversity). The features share the instance of the continuum features
 * (see {@link ContinuumSteps}); entities are addressed by their names, and every scenario builds entities of names of
 * its own, so that the scenarios look at named rows and not at absolute counts.
 */
public class ContinuumDiversitySteps {

	private static final String DIVERSITY = "/api/v1/continuum/diversity";

	private static final String DRIFT = "/api/v1/continuum/drift";

	private static final String EXPORT = "/api/v1/continuum/analysis/export";

	private static final String BATCH = "/api/v1/entities/batch";

	private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

	private HttpResponse<String> response;

	private HttpResponse<byte[]> download;

	private String savedPart;

	private String savedColumn;

	private static RepositoryInstance shared() {
		return ContinuumSteps.shared();
	}

	/** Restores the part of the continuum model a scenario unset. */
	@After
	public void restore() throws Exception {
		if (shared() != null && this.savedColumn != null) {
			shared().oidc().update("UPDATE continuum_model SET " + this.savedColumn + " = '" + this.savedPart + "'");
		}
		this.savedColumn = null;
		this.savedPart = null;
	}

	// ---- Given

	@Given("{string} is classified in {string}")
	public void classifiedIn(String entity, String category) throws Exception {
		connect("Classified In", entity, category);
	}

	@Given("the instance-of connection of {string} to {string} is deleted")
	public void instanceOfDeleted(String source, String target) throws Exception {
		deleteConnection("Instance Of", source, target);
	}

	@Given("the classification of {string} in {string} is deleted")
	public void classificationDeleted(String source, String category) throws Exception {
		deleteConnection("Classified In", source, category);
	}

	@Given("the {string} part of the continuum model is unset")
	public void partUnset(String part) throws Exception {
		this.savedColumn = switch (part) {
			case "trmCategory" -> "trm_category_metatype_id";
			case "classifiedIn" -> "classified_in_metatype_id";
			default -> throw new IllegalArgumentException(part);
		};
		this.savedPart = shared().oidc().single("SELECT " + this.savedColumn + "::text FROM continuum_model");
		shared().oidc().update("UPDATE continuum_model SET " + this.savedColumn + " = NULL");
	}

	@Given("{int} TRM categories named {string}")
	public void bulkCategories(int count, String prefix) throws Exception {
		shared().oidc().update("INSERT INTO entities (metatype_id, name, created_by) SELECT m.id, '" + prefix
				+ " ' || lpad(g::text, 5, '0'), (SELECT min(id) FROM persons) FROM generate_series(1, " + count
				+ ") g, metatypes m WHERE m.name = 'TRM Category'");
	}

	@Given("{int} application components named {string} in the TRM category {string} that are instances of {string}")
	public void bulkUses(int count, String prefix, String category, String sbb) throws Exception {
		shared().oidc().update("INSERT INTO entities (metatype_id, name, created_by) SELECT m.id, '" + prefix
				+ " ' || lpad(g::text, 4, '0'), (SELECT min(id) FROM persons) FROM generate_series(1, " + count
				+ ") g, metatypes m WHERE m.name = 'Application Component'");
		link("Classified In", prefix, ContinuumSteps.entity(category));
		link("Instance Of", prefix, ContinuumSteps.entity(sbb));
	}

	@Given("{int} SBBs named {string} each used by an application component in the TRM category {string}")
	public void bulkSbbs(int count, String prefix, String category) throws Exception {
		for (int i = 0; i < count; i++) {
			String name = String.format("%s %02d", prefix, i);
			ContinuumSteps.remember(name, createEntity("Solution Building Block", name));
			String app = name + " app";
			ContinuumSteps.remember(app, createEntity("Application Component", app));
			connect("Classified In", app, category);
			connect("Instance Of", app, name);
		}
	}

	@Given("{int} application components named {string} that are instances of {string}")
	public void bulkDriftEntities(int count, String prefix, String sbb) throws Exception {
		shared().oidc().update("INSERT INTO entities (metatype_id, name, created_by) SELECT m.id, '" + prefix
				+ " ' || lpad(g::text, 6, '0'), (SELECT min(id) FROM persons) FROM generate_series(1, " + count
				+ ") g, metatypes m WHERE m.name = 'Application Component'");
		link("Instance Of", prefix, ContinuumSteps.entity(sbb));
	}

	@Given("the application component {string} is classified in {int} TRM categories named {string} with the preferred standard {string}")
	public void deviatesIn(String entity, int count, String prefix, String standard) throws Exception {
		for (int i = 0; i < count; i++) {
			String name = String.format("%s %02d", prefix, i);
			ContinuumSteps.remember(name, createEntity("TRM Category", name));
			connect("Preferred Standard", name, standard);
			connect("Classified In", entity, name);
		}
	}

	// ---- When

	@When("Kurt opens the technology diversity")
	public void opens() throws Exception {
		this.response = shared().send("GET", DIVERSITY, null, shared().architect());
	}

	@When("Kurt opens the technology diversity with {string}")
	public void opensWith(String query) throws Exception {
		this.response = shared().send("GET", DIVERSITY + "?" + query, null, shared().architect());
	}

	@When("Kurt filters the diversity by the plateau {string}")
	public void opensForPlateau(String name) throws Exception {
		this.response = shared().send("GET", DIVERSITY + "?plateauId=" + plateau(name), null, shared().architect());
	}

	@When("Kurt lists the TRM drift with the status {string}")
	public void listsTrmDrift(String status) throws Exception {
		this.response = shared().send("GET", DRIFT + "?pageSize=200&status=" + status, null, shared().architect());
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(200);
	}

	@When("Kurt opens the diversity detail of {string}")
	public void opensDetail(String name) throws Exception {
		this.response = shared().send("GET", DIVERSITY + "/" + ContinuumSteps.entity(name), null,
				shared().architect());
	}

	@When("a portal reader opens the technology diversity")
	public void portalOpens() throws Exception {
		this.response = shared().send("GET", DIVERSITY, null, shared().sharedLogin("dev-portal-reader"));
	}

	@When("a portal reader requests the export {string}")
	public void portalExports(String query) throws Exception {
		this.download = shared().getBytes(EXPORT + "?" + query, shared().sharedLogin("dev-portal-reader"), Map.of());
	}

	@When("Kurt requests the export {string}")
	public void requestsExport(String query) throws Exception {
		this.download = shared().getBytes(EXPORT + "?" + query, shared().architect(), Map.of());
	}

	@When("Kurt requests the export {string} accepting {string}")
	public void requestsExportAccepting(String query, String accept) throws Exception {
		this.download = shared().getBytes(EXPORT + "?" + query, shared().architect(), Map.of("Accept", accept));
	}

	@When("Kurt exports the {string} as CSV")
	public void exportsCsv(String section) throws Exception {
		requestsExport("format=csv&section=" + section);
	}

	@When("Kurt exports the drift as CSV for the plateau {string}")
	public void exportsDriftForPlateau(String plateau) throws Exception {
		requestsExport("format=csv&section=drift&plateauId=" + plateau(plateau));
	}

	@When("Kurt exports the PDF report")
	public void exportsPdf() throws Exception {
		requestsExport("format=pdf");
	}

	@When("Kurt exports the PDF report for the plateau {string}")
	public void exportsPdfForPlateau(String plateau) throws Exception {
		requestsExport("format=pdf&plateauId=" + plateau(plateau));
	}

	// ---- Then: diversity

	@Then("the diversity answers {int}")
	public void diversityAnswers(int status) {
		assertThat(this.response.statusCode()).as(this.response.body()).isEqualTo(status);
	}

	@Then("the diversity shows {string} with {int} SBBs in use and {int} classified entities")
	public void shows(String name, int sbbs, int entities) throws Exception {
		JsonNode category = category(name);
		assertThat(category.path("sbbCount").asInt()).as(name + " SBBs").isEqualTo(sbbs);
		assertThat(category.path("classifiedEntityCount").asInt()).as(name + " entities").isEqualTo(entities);
	}

	@Then("the diversity shows {string} with {int} SBBs in use")
	public void showsSbbs(String name, int sbbs) throws Exception {
		assertThat(category(name).path("sbbCount").asInt()).isEqualTo(sbbs);
	}

	@Then("{string} shows standardization potential")
	public void potential(String name) throws Exception {
		assertThat(category(name).path("standardizationPotential").asBoolean()).isTrue();
	}

	@Then("{string} shows no standardization potential")
	public void noPotential(String name) throws Exception {
		assertThat(category(name).path("standardizationPotential").asBoolean()).isFalse();
	}

	@Then("the diversity lists {string}")
	public void lists(String name) throws Exception {
		assertThat(categoryNames()).contains(name);
	}

	@Then("the diversity lists {string} and {string}")
	public void listsTwo(String first, String second) throws Exception {
		assertThat(categoryNames()).contains(first, second);
	}

	@Then("the diversity does not list {string}")
	public void notListed(String name) throws Exception {
		assertThat(categoryNames()).doesNotContain(name);
	}

	@Then("the diversity names the missing part {string}")
	public void missingPart(String part) throws Exception {
		assertThat(body().path("missingParts").valueStream().map(JsonNode::asString)).contains(part);
	}

	@Then("the diversity lists {int} categories and truncated is {word}")
	public void categoryLimit(int listed, String truncated) throws Exception {
		assertThat(body().path("categories")).hasSize(listed);
		assertThat(body().path("truncated").asBoolean()).isEqualTo(Boolean.parseBoolean(truncated));
	}

	@Then("the summary counts at least {int} categories")
	public void summaryAtLeast(int count) throws Exception {
		assertThat(body().path("categoryCount").asInt()).isGreaterThanOrEqualTo(count);
		assertThat(body().path("potentialCount").asInt()).isGreaterThanOrEqualTo(1);
	}

	// ---- Then: detail

	@Then("the detail lists {string} as {string} with {int} entities")
	public void detailSbb(String sbb, String role, int entities) throws Exception {
		JsonNode item = sbb(sbb);
		assertThat(item.path("role").asString()).isEqualTo(role);
		assertThat(item.path("entityCount").asInt()).isEqualTo(entities);
	}

	@Then("the detail lists {string} before {string}")
	public void detailOrder(String first, String second) throws Exception {
		List<String> names = body().path("sbbs").valueStream().map((s) -> s.path("name").asString()).toList();
		assertThat(names.indexOf(first)).isNotNegative().isLessThan(names.indexOf(second));
	}

	@Then("the detail lists {int} entities of {string} and counts {int}")
	public void detailEntityLimit(int listed, String sbb, int count) throws Exception {
		JsonNode item = sbb(sbb);
		assertThat(item.path("entities")).hasSize(listed);
		assertThat(item.path("entityCount").asInt()).isEqualTo(count);
	}

	@Then("the detail lists {int} SBBs and counts {int}")
	public void detailSbbLimit(int listed, int count) throws Exception {
		assertThat(body().path("sbbs")).hasSize(listed);
		assertThat(body().path("sbbCount").asInt()).isEqualTo(count);
	}

	// ---- Then: drift

	@Then("the drift lists {string} with the TRM category {string}")
	public void driftCategory(String entity, String category) throws Exception {
		JsonNode entry = driftEntry(entity);
		assertThat(entry.path("trmCategories").valueStream().map((c) -> c.path("name").asString())).contains(category);
	}

	@Then("the drift lists {string} once with {string} and the TRM category {string}")
	public void driftOnce(String entity, String product, String category) throws Exception {
		assertThat(body().path("items").valueStream().filter((e) -> entity.equals(e.path("name").asString())).count())
			.isOne();
		JsonNode entry = driftEntry(entity);
		assertThat(entry.path("products").valueStream().map((p) -> p.path("name").asString())).contains(product);
		assertThat(entry.path("trmCategories").valueStream().map((c) -> c.path("name").asString())).contains(category);
	}

	@Then("the drift lists {int} TRM categories for {string} and counts {int}")
	public void driftCategoryLimit(int listed, String entity, int count) throws Exception {
		JsonNode entry = driftEntry(entity);
		assertThat(entry.path("trmCategories")).hasSize(listed);
		assertThat(entry.path("trmCategoryCount").asInt()).isEqualTo(count);
	}

	@Then("both TRM counts of the drift are {int}")
	public void driftCounts(int count) throws Exception {
		assertThat(body().path("trmDeviationEntityCount").asInt()).isEqualTo(count);
		assertThat(body().path("classifiedWithoutProductEntityCount").asInt()).isEqualTo(count);
	}

	@Then("the drift lists the prohibited {string} and the prohibited count is at least {int}")
	public void driftProhibited(String entity, int count) throws Exception {
		driftEntry(entity);
		assertThat(body().path("prohibitedEntityCount").asInt()).isGreaterThanOrEqualTo(count);
	}

	@Then("the TRM deviation count of the drift is at least {int}")
	public void deviationCount(int count) throws Exception {
		assertThat(body().path("trmDeviationEntityCount").asInt()).isGreaterThanOrEqualTo(count);
	}

	// ---- Then: export

	@Then("the export answers {int}")
	public void exportAnswers(int status) {
		assertThat(this.download.statusCode()).as(text()).isEqualTo(status);
	}

	@Then("the export answers {int} with a problem body")
	public void exportProblem(int status) {
		assertThat(this.download.statusCode()).as(text()).isEqualTo(status);
		assertThat(this.download.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
	}

	@Then("the download is named {string}")
	public void named(String pattern) {
		String disposition = this.download.headers().firstValue("Content-Disposition").orElseThrow();
		String expected = "attachment; filename=\"" + pattern.replace("<date>", "@@") + "\"";
		String regex = Pattern.quote(expected).replace("@@", "\\E" + DATE.pattern() + "\\Q");
		assertThat(disposition).matches(regex);
		assertThat(this.download.headers().firstValue("Cache-Control")).hasValue("no-store");
	}

	@Then("the CSV has the columns {string}")
	public void csvColumns(String columns) {
		assertThat(csv().get(0)).isEqualTo(List.of(columns.split(", ")));
	}

	@Then("the CSV row of {string} is {string}")
	public void csvRow(String name, String row) {
		assertThat(csv().stream().filter((cells) -> name.equals(cells.get(0))).findFirst().orElseThrow())
			.isEqualTo(List.of(row.split(", ", -1)));
	}

	@Then("the first cell of the CSV row {int} starts with {string}")
	public void csvCellStart(int index, String start) {
		assertThat(csv().get(index).get(0)).startsWith(start);
	}

	@Then("the CSV lists the cell {string} unchanged")
	public void csvCellUnchanged(String cell) {
		assertThat(csv().stream().map((cells) -> cells.get(0))).contains(cell);
	}

	@Then("the CSV has {int} data rows and the truncation line {string}")
	public void csvRows(int rows, String line) {
		List<List<String>> csv = csv();
		boolean truncated = !line.isEmpty();
		assertThat(csv).hasSize(1 + rows + (truncated ? 1 : 0));
		if (truncated) {
			assertThat(csv.get(csv.size() - 1)).containsExactly(line);
		}
		else {
			assertThat(csv.get(csv.size() - 1)).hasSizeGreaterThan(1);
		}
	}

	@Then("the PDF starts with the PDF signature")
	public void pdf() {
		assertThat(this.download.statusCode()).isEqualTo(200);
		assertThat(this.download.headers().firstValue("Content-Type")).hasValue("application/pdf");
		assertThat(new String(this.download.body(), 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
	}

	@Then("the audit trail holds {string} with the format {string} and the scope {string}")
	public void audit(String type, String format, String scope) throws Exception {
		String kind = shared().oidc()
			.single("SELECT details ->> 'scopeKind' FROM audit.events WHERE event_type = '" + type
					+ "' AND details ->> 'format' = '" + format + "' ORDER BY id DESC LIMIT 1");
		assertThat(kind).isEqualTo(scope);
	}

	@Then("no export event is written for the rejected request")
	public void noEvent() throws Exception {
		assertThat(this.exportEvents).isEqualTo(Integer.parseInt(shared().oidc()
			.single("SELECT count(*) FROM audit.events WHERE event_type = 'continuum.analysis-exported'")));
	}

	private int exportEvents;

	@Given("the export events are counted")
	public void countEvents() throws Exception {
		this.exportEvents = Integer.parseInt(shared().oidc()
			.single("SELECT count(*) FROM audit.events WHERE event_type = 'continuum.analysis-exported'"));
	}

	// ---- helpers

	private JsonNode body() throws Exception {
		return JsonMapper.shared().readTree(this.response.body());
	}

	private JsonNode category(String name) throws Exception {
		return body().path("categories")
			.valueStream()
			.filter((category) -> name.equals(category.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(name + " is not in the diversity: " + this.response.body()));
	}

	private List<String> categoryNames() throws Exception {
		return body().path("categories").valueStream().map((c) -> c.path("name").asString()).toList();
	}

	private JsonNode sbb(String name) throws Exception {
		return body().path("sbbs")
			.valueStream()
			.filter((sbb) -> name.equals(sbb.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(name + " is not in the detail: " + this.response.body()));
	}

	private JsonNode driftEntry(String name) throws Exception {
		return body().path("items")
			.valueStream()
			.filter((entry) -> name.equals(entry.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(name + " is not in the drift: " + this.response.body()));
	}

	private String text() {
		return new String(this.download.body(), StandardCharsets.UTF_8);
	}

	/** The CSV of the last export, parsed as RFC 4180 without the byte order mark. */
	private List<List<String>> csv() {
		assertThat(this.download.statusCode()).as(text()).isEqualTo(200);
		String text = text();
		assertThat(text).startsWith("﻿");
		java.util.ArrayList<List<String>> rows = new java.util.ArrayList<>();
		java.util.ArrayList<String> row = new java.util.ArrayList<>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;
		String data = text.substring(1);
		for (int i = 0; i < data.length(); i++) {
			char c = data.charAt(i);
			if (quoted) {
				if (c == '"' && i + 1 < data.length() && data.charAt(i + 1) == '"') {
					cell.append('"');
					i++;
				}
				else if (c == '"') {
					quoted = false;
				}
				else {
					cell.append(c);
				}
			}
			else if (c == '"') {
				quoted = true;
			}
			else if (c == ',') {
				row.add(cell.toString());
				cell.setLength(0);
			}
			else if (c == '\r' && i + 1 < data.length() && data.charAt(i + 1) == '\n') {
				row.add(cell.toString());
				cell.setLength(0);
				rows.add(row);
				row = new java.util.ArrayList<>();
				i++;
			}
			else {
				cell.append(c);
			}
		}
		return rows;
	}

	private void connect(String type, String source, String target) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("connections")
			.addObject()
			.put("connectionMetatypeId", shared().oidc().single("SELECT id::text FROM metatypes WHERE name = '" + type + "'"))
			.put("sourceId", ContinuumSteps.entity(source))
			.put("targetId", ContinuumSteps.entity(target));
		HttpResponse<String> written = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(written.statusCode()).as(written.body()).isEqualTo(200);
	}

	/** An entity written through the batch; its ID. */
	private int createEntity(String metatype, String name) throws Exception {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("atomic", true);
		body.putArray("entities")
			.addObject()
			.put("name", name)
			.put("metatypeId", shared().oidc().single("SELECT id::text FROM metatypes WHERE name = '" + metatype + "'"));
		HttpResponse<String> created = shared().post(BATCH, body.toString(), shared().architect(), Map.of());
		assertThat(created.statusCode()).as(created.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(created.body()).path("items").get(0).path("id").asInt();
	}

	/** A connection of the type from every active entity named "prefix ..." to the target, by SQL. */
	private void link(String type, String prefix, int target) throws Exception {
		shared().oidc().update("INSERT INTO entities (metatype_id, name, created_by) SELECT m.id, 'Link ' || e.id || ' " + type
				+ "', (SELECT min(id) FROM persons) FROM entities e, metatypes m WHERE e.name LIKE '" + prefix
				+ " %' AND e.deleted_at IS NULL AND m.name = '" + type + "' AND NOT EXISTS (SELECT 1 FROM entities x "
				+ "WHERE x.name = 'Link ' || e.id || ' " + type + "')");
		shared().oidc().update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) "
				+ "SELECT l.id, e.id, " + target + " FROM entities e JOIN entities l ON l.name = 'Link ' || e.id || ' "
				+ type + "' WHERE e.name LIKE '" + prefix + " %' AND e.deleted_at IS NULL AND NOT EXISTS "
				+ "(SELECT 1 FROM entity_connections c WHERE c.entity_id = l.id)");
	}

	private void deleteConnection(String type, String source, String target) throws Exception {
		shared().oidc().update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) "
				+ "WHERE id IN (SELECT c.entity_id FROM entity_connections c JOIN entities ce ON ce.id = c.entity_id "
				+ "JOIN metatypes m ON m.id = ce.metatype_id WHERE m.name = '" + type + "' AND c.source_entity_id = "
				+ ContinuumSteps.entity(source) + " AND c.target_entity_id = " + ContinuumSteps.entity(target) + ")");
	}

	private String plateau(String name) throws Exception {
		return shared().oidc().single("SELECT id::text FROM plateaus WHERE name = '" + name + "'");
	}

	static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

}
