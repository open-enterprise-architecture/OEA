package io.oea.app.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec catalog/catalog-export (change us-181-catalog-csv-export): content, format, language, joins, views, deleted
 * rows, permissions, audit and the portal. Each test uses its own metatypes, so that the rows of one test do not
 * appear in another. The limits are in {@code CatalogExportLimitsTests}, the visibility in {@code OverrideReadTests}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CatalogExportTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CATALOGS = "/api/v1/catalogs";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@MockitoSpyBean
	private AuditWriter audit;

	private TestPrincipals principals;

	private TestSession architect;

	private TestSession viewer;

	private TestSession portalReader;

	private long architectId;

	@AfterEach
	void restoreAudit() {
		reset(this.audit);
	}

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.architect = this.principals.personWithIdpRole("enterprise-architect");
		this.viewer = this.principals.personWithIdpRole("viewer");
		this.portalReader = this.principals.personWithIdpRole("portal-reader");
		this.architectId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.architect.sessionId());
	}

	// Scenario: Filtered data flows; Columns of a view; Empty result

	@Test
	void filteredAndSortedRowsWithTheShownColumnsAndNoIdColumn() {
		UUID type = metatype("Data Flow");
		UUID status = property("Status " + suffix(), "enum", "planned", "active", "retired");
		map(type, status);
		String[][] flows = { { "Orders", "active" }, { "Billing", "active" }, { "Archive", "retired" },
				{ "Customers", "active" }, { "Draft", "planned" } };
		for (String[] flow : flows) {
			value(entity(type, flow[0]), status, "value_enum", flow[1]);
		}
		String catalog = catalog(type, "Data Flow Overview");
		ok(columns(catalog, field("name"), property(status)));

		MvcTestResult result = export(catalog, "filter=" + key(status) + ":eq:active&sort=name:desc");

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(ExportCsv.text(bytes(result))).isEqualTo(
				"Name," + name(status) + "\r\nOrders,active\r\nCustomers,active\r\nBilling,active\r\n");
	}

	@Test
	void everyRowOfAllPagesIsInTheFileOnce() {
		UUID type = metatype("Application");
		for (int i = 1; i <= 120; i++) {
			entity(type, "Application %03d".formatted(i));
		}
		String catalog = catalog(type, "Applications");

		List<List<String>> records = ExportCsv.parse(bytes(export(catalog, "sort=name:asc")));

		assertThat(records).hasSize(121);
		assertThat(records.get(0)).containsExactly("Name");
		assertThat(records.subList(1, 121).stream().map((record) -> record.get(0)).toList())
			.containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, 120)
				.mapToObj((i) -> "Application %03d".formatted(i))
				.toList());
	}

	@Test
	void anEmptyResultHasTheHeaderRowOnly() {
		UUID type = metatype("Empty");
		String catalog = catalog(type, "Nothing");

		MvcTestResult result = export(catalog, "filter=name:eq:nobody");

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(ExportCsv.text(bytes(result))).isEqualTo("Name\r\n");
		assertThat(result.getResponse().getHeader("X-OEA-Truncated")).isNull();
		assertThat(ExportCsv.text(bytes(export(catalog, "")))).isEqualTo("Name\r\n");
	}

	@Test
	void aViewShowsItsColumnsOnly() {
		UUID type = metatype("Application");
		UUID categories = property("Personal data categories " + suffix(), "string");
		UUID owner = property("Owner " + suffix(), "string");
		map(type, categories);
		map(type, owner);
		int crm = entity(type, "CRM");
		value(crm, categories, "value_text", "contact");
		value(crm, owner, "value_text", "Sales");
		String catalog = catalog(type, "Applications");
		ok(columns(catalog, field("name"), property(owner), property(categories)));
		ObjectNode view = JsonMapper.shared().createObjectNode().put("name", "GDPR").put("isDefault", false);
		view.putArray("columnOrder").add("name").add(key(categories));
		String viewId = created(call(HttpMethod.POST, CATALOGS + "/" + catalog + "/views", view, this.architect))
			.path("savedViews").get(0).path("id").asString();

		assertThat(ExportCsv.text(bytes(export(catalog, "view=" + viewId))))
			.isEqualTo("Name," + name(categories) + "\r\nCRM,contact\r\n");
		assertThat(ExportCsv.text(bytes(export(catalog, ""))))
			.isEqualTo("Name," + name(owner) + "," + name(categories) + "\r\nCRM,Sales,contact\r\n");
	}

	// Scenario: Invalid request

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "filter=nothing:eq:x|filter", "filter=name:bogus:x|filter", "sort=nothing:asc|sort",
			"sort=name:up|sort", "sort=name:asc,name:desc|sort", "filterMode=xor|filterMode",
			"joinMode[00000000-0000-0000-0000-000000000000]=rows|joinMode",
			"view=00000000-0000-0000-0000-000000000000|view", "locale=es|locale", "locale=|locale", "locale=EN|locale",
			"locale=de-CH|locale" })
	void anInvalidParameterIsRejectedNamingIt(String parameters, String invalid) {
		String catalog = catalog(metatype("Application"), "Applications");
		int events = events("catalog.exported");

		MvcTestResult result = exportAs(catalog, parameters, this.architect, "text/csv");

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
		JsonNode problem = body(result);
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:validation-failed");
		assertThat(strings(problem.path("invalidFields"))).containsExactly(invalid);
		assertThat(events("catalog.exported")).isEqualTo(events);
	}

	@Test
	void everyUnsupportedParameterIsNamedTogether() {
		String catalog = catalog(metatype("Application"), "Applications");

		JsonNode problem = body(exportAs(catalog, "locale=es&sort=nothing:asc&filterMode=xor", this.architect, null));

		assertThat(strings(problem.path("invalidFields"))).containsExactlyInAnyOrder("locale", "sort", "filterMode");
	}

	@ParameterizedTest
	@ValueSource(strings = { "de", "en", "fr", "it" })
	void everySupportedLocaleIsAccepted(String locale) {
		String catalog = catalog(metatype("Application"), "Applications");

		assertThat(export(catalog, "locale=" + locale)).hasStatus(HttpStatus.OK);
	}

	@Test
	void aCatalogThatIsNotVisibleOrNotAnIdIsRejected() {
		String mine = catalog(metatype("Application"), "Mine", "personal", this.architect);
		int events = events("catalog.exported");

		assertThat(exportAs(mine, "", this.viewer, null)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(exportAs(UUID.randomUUID().toString(), "", this.architect, null)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(exportAs("not-an-id", "", this.architect, null)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(exportAs(mine, "", this.architect, null)).hasStatus(HttpStatus.OK);
		assertThat(events("catalog.exported")).isEqualTo(events + 1);
	}

	// Requirement: Joins in the file

	@Test
	void aggregateJoinWritesAllResultsInOneCellAndRowsJoinOneRowPerResult() {
		Joins fixture = joins();

		List<List<String>> aggregate = ExportCsv.parse(bytes(export(fixture.catalog, "sort=name:asc")));
		assertThat(aggregate).containsExactly(List.of("Name", "Interfaces: Name", "Interfaces: " + fixture.protocol),
				List.of("CRM System", "REST API; SFTP Export", "https; sftp"),
				List.of("Data Warehouse", "", ""),
				List.of("ERP", "Batch; Export; Zeta", "; ; xml"));

		List<List<String>> rows = ExportCsv.parse(bytes(export(fixture.catalog,
				"sort=name:asc&joinMode[" + fixture.join + "]=rows")));
		assertThat(rows).containsExactly(List.of("Name", "Interfaces: Name", "Interfaces: " + fixture.protocol),
				List.of("CRM System", "REST API", "https"), List.of("CRM System", "SFTP Export", "sftp"),
				List.of("Data Warehouse", "", ""), List.of("ERP", "Batch", ""), List.of("ERP", "Export", ""),
				List.of("ERP", "Zeta", "xml"));
	}

	@Test
	void aSortOnAColumnOfARowsJoinIsKept() {
		Joins fixture = joins();

		List<List<String>> rows = ExportCsv.parse(bytes(export(fixture.catalog,
				"joinMode[" + fixture.join + "]=rows&sort=" + fixture.join + ".name:desc")));

		assertThat(rows.stream().skip(1).map((row) -> row.get(1)).toList()).containsExactly("Zeta", "SFTP Export",
				"REST API", "Export", "Batch", "");
	}

	private Joins joins() {
		UUID app = metatype("Application");
		UUID iface = metatype("Interface");
		UUID flow = metatype("Provides");
		this.jdbc.update("UPDATE metatypes SET is_connection = true WHERE id = ?", flow);
		UUID protocol = property("Protocol " + suffix(), "string");
		map(iface, protocol);
		int crm = entity(app, "CRM System");
		int dwh = entity(app, "Data Warehouse");
		int erp = entity(app, "ERP");
		int rest = entity(iface, "REST API");
		int sftp = entity(iface, "SFTP Export");
		int batch = entity(iface, "Batch");
		int export = entity(iface, "Export");
		int zeta = entity(iface, "Zeta");
		value(rest, protocol, "value_text", "https");
		value(sftp, protocol, "value_text", "sftp");
		value(zeta, protocol, "value_text", "xml");
		connect(flow, crm, rest);
		connect(flow, crm, sftp);
		connect(flow, erp, batch);
		connect(flow, erp, export);
		connect(flow, erp, zeta);
		String catalog = catalog(app, "Systems");
		ObjectNode join = JsonMapper.shared()
			.createObjectNode()
			.put("name", "Interfaces")
			.put("connectionMetatypeId", flow.toString())
			.put("joinDirection", "outbound")
			.put("targetMetatypeId", iface.toString());
		join.putArray("targetColumns").add(field("name")).add(property(protocol));
		String id = created(call(HttpMethod.POST, CATALOGS + "/" + catalog + "/joins", join, this.architect))
			.path("joinDefinitions").get(0).path("id").asString();
		return new Joins(catalog, id, name(protocol));
	}

	private record Joins(String catalog, String join, String protocol) {
	}

	// Equal to the query: the same rows as all pages of the query, in the same order

	@ParameterizedTest
	@ValueSource(strings = { "", "sort=name:desc", "sort={status}:asc", "sort={status}:desc", "sort={users}:asc",
			"sort={users}:desc", "sort=createdAt:asc", "sort=description:desc",
			"filter={users}:gte:3&filterMode=or&filter={status}:isNull",
			"filter={status}:neq:retired&sort={status}:desc" })
	void theFileHoldsTheRowsOfTheQueryInItsOrder(String parameters) {
		Equivalence fixture = equivalence();
		String expanded = fixture.expand(parameters);

		assertSameAsQuery(fixture, expanded);
		assertSameAsQuery(fixture, expanded + "&joinMode[" + fixture.interfaces + "]=rows");
		assertSameAsQuery(fixture, expanded + "&joinMode[" + fixture.interfaces + "]=rows&joinMode[" + fixture.hosts
				+ "]=rows");
	}

	@Test
	void theFileHoldsTheRowsOfTheQueryWhenSortedByTheColumnOfARowsJoin() {
		Equivalence fixture = equivalence();
		String rows = "joinMode[" + fixture.interfaces + "]=rows&joinMode[" + fixture.hosts + "]=rows";

		assertSameAsQuery(fixture, rows + "&sort=" + fixture.interfaces + ".name:desc");
		assertSameAsQuery(fixture, rows + "&sort=" + fixture.hosts + ".name:asc");
	}

	private void assertSameAsQuery(Equivalence fixture, String parameters) {
		List<List<String>> expected = new ArrayList<>();
		JsonNode first = ok(call(HttpMethod.GET, CATALOGS + "/" + fixture.catalog + "/query?pageSize=7&" + parameters,
				null, this.architect));
		int pages = first.path("page").path("totalPages").asInt();
		for (int page = 0; page < pages; page++) {
			JsonNode result = (page == 0) ? first : ok(call(HttpMethod.GET,
					CATALOGS + "/" + fixture.catalog + "/query?pageSize=7&page=" + page + "&" + parameters, null,
					this.architect));
			result.path("rows").forEach((row) -> expected.add(cells(result, row)));
		}
		List<List<String>> records = ExportCsv.parse(bytes(export(fixture.catalog, parameters)));
		assertThat(records.subList(1, records.size())).as(parameters).hasSize(expected.size()).isEqualTo(expected);
		assertThat(records.size() - 1).as(parameters).isGreaterThan(10);
	}

	/** The cells of a row of the query as the file writes them: the values, then per join the results. */
	private static List<String> cells(JsonNode result, JsonNode row) {
		List<String> cells = new ArrayList<>();
		for (JsonNode column : result.path("columns")) {
			cells.add(text(row.path("values").path(column.path("key").asString())));
		}
		for (JsonNode join : result.path("joins")) {
			JsonNode results = row.path("joinResults").path(join.path("id").asString());
			for (JsonNode column : join.path("columns")) {
				List<String> values = new ArrayList<>();
				results.forEach((entry) -> values.add(text(entry.path("values").path(column.path("key").asString()))));
				cells.add(values.stream().allMatch(String::isEmpty) ? "" : String.join("; ", values));
			}
		}
		return cells;
	}

	private static String text(JsonNode value) {
		return (value.isMissingNode() || value.isNull()) ? "" : value.asString();
	}

	/**
	 * 30 applications with equal names, names differing in case, empty statuses and user counts, and two joins
	 * (interfaces and hosting nodes) with zero to three results each.
	 */
	private Equivalence equivalence() {
		UUID type = metatype("Application");
		UUID iface = metatype("Interface");
		UUID node = metatype("Node");
		UUID dataFlow = metatype("Data Flow");
		this.jdbc.update("UPDATE metatypes SET is_connection = true WHERE id = ?", dataFlow);
		UUID hosting = metatype("Hosting");
		this.jdbc.update("UPDATE metatypes SET is_connection = true WHERE id = ?", hosting);
		UUID status = property("Status " + suffix(), "enum", "planned", "active", "retired");
		UUID users = property("Users " + suffix(), "integer");
		map(type, status);
		map(type, users);
		Random random = new Random(7);
		List<Integer> interfaces = new ArrayList<>();
		List<Integer> nodes = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			interfaces.add(entity(iface, (i % 2 == 0) ? "API" : "Export " + i));
			nodes.add(entity(node, "Node " + (char) ('a' + i)));
		}
		String[] names = { "Alpha", "alpha", "Alpha", "Beta", "Gamma", "gamma", "Delta" };
		String[] statuses = { "planned", "active", "retired", null };
		for (int i = 0; i < 30; i++) {
			int app = entity(type, names[i % names.length] + ((i < 14) ? "" : " " + (i % 5)));
			if (i % 3 == 0) {
				this.jdbc.update("UPDATE entities SET description = ? WHERE id = ?", "Note " + (i % 4), app);
			}
			String value = statuses[random.nextInt(statuses.length)];
			if (value != null) {
				value(app, status, "value_enum", value);
			}
			if (random.nextInt(4) > 0) {
				value(app, users, "value_int", (long) random.nextInt(5));
			}
			for (int c = random.nextInt(4); c > 0; c--) {
				connect(dataFlow, app, interfaces.get(random.nextInt(interfaces.size())));
			}
			for (int c = random.nextInt(3); c > 0; c--) {
				connect(hosting, app, nodes.get(random.nextInt(nodes.size())));
			}
		}
		String catalog = catalog(type, "Equivalence");
		ok(columns(catalog, field("name"), property(status), property(users), field("description"),
				field("createdAt")));
		String interfacesJoin = created(call(HttpMethod.POST, CATALOGS + "/" + catalog + "/joins",
				join("Interfaces", dataFlow, iface), this.architect)).path("joinDefinitions").get(0).path("id").asString();
		String hostsJoin = created(call(HttpMethod.POST, CATALOGS + "/" + catalog + "/joins",
				join("Hosts", hosting, node), this.architect)).path("joinDefinitions").get(1).path("id").asString();
		return new Equivalence(catalog, key(status), key(users), interfacesJoin, hostsJoin);
	}

	private record Equivalence(String catalog, String statusKey, String usersKey, String interfaces, String hosts) {

		String expand(String parameters) {
			return parameters.replace("{status}", this.statusKey).replace("{users}", this.usersKey);
		}

	}

	private static ObjectNode join(String name, UUID connection, UUID target) {
		ObjectNode body = JsonMapper.shared()
			.createObjectNode()
			.put("name", name)
			.put("connectionMetatypeId", connection.toString())
			.put("joinDirection", "outbound")
			.put("targetMetatypeId", target.toString());
		body.putArray("targetColumns").add(field("name"));
		return body;
	}

	// Requirement: Format of the file

	@Test
	void formulasAreNeutralizedAndOtherTextsStayUnchanged() {
		UUID type = metatype("Application");
		for (String name : new String[] { "=1+1", "+1", "-1", "@SUM(A1)", "CRM" }) {
			entity(type, name);
		}
		String catalog = catalog(type, "Formulas");

		List<List<String>> records = ExportCsv.parse(bytes(export(catalog, "sort=name:asc")));

		assertThat(records.stream().skip(1).map((record) -> record.get(0)).toList()).containsExactly("'+1", "'-1",
				"'=1+1", "'@SUM(A1)", "CRM");
	}

	@Test
	void aConfiguredHeaderIsNeutralizedToo() {
		UUID type = metatype("Application");
		entity(type, "CRM");
		String catalog = catalog(type, "Headers");
		ObjectNode name = field("name").put("displayLabel", "=HYPERLINK(\"x\")");
		ok(columns(catalog, name));

		assertThat(ExportCsv.text(bytes(export(catalog, "")))).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"\r\nCRM\r\n");
	}

	@Test
	void aNumberStaysANumberAndTheSameTextIsNeutralized() {
		UUID type = metatype("Application");
		UUID change = property("Change " + suffix(), "integer");
		UUID note = property("Note " + suffix(), "string");
		map(type, change);
		map(type, note);
		int crm = entity(type, "CRM");
		value(crm, change, "value_int", -5L);
		value(crm, note, "value_text", "-5");
		String catalog = catalog(type, "Numbers");
		ok(columns(catalog, field("name"), property(change), property(note)));

		assertThat(ExportCsv.parse(bytes(export(catalog, "")))).containsExactly(
				List.of("Name", name(change), name(note)), List.of("CRM", "-5", "'-5"));
	}

	@Test
	void commaQuoteAndLineBreakAreReadBackUnchanged() {
		UUID type = metatype("Application");
		int crm = entity(type, "CRM, \"Sales\"");
		String description = "First, line\r\nsecond \"quoted\" line\nthird";
		this.jdbc.update("UPDATE entities SET description = ? WHERE id = ?", description, crm);
		String catalog = catalog(type, "Quoting");
		ok(columns(catalog, field("name"), field("description")));

		MvcTestResult result = export(catalog, "");

		assertThat(ExportCsv.text(bytes(result))).contains("\"CRM, \"\"Sales\"\"\",\"First, line\r\nsecond");
		assertThat(ExportCsv.parse(bytes(result)).get(1)).containsExactly("CRM, \"Sales\"", description);
	}

	@Test
	void theFileIsAnAttachmentNamedAfterTheCatalogAndTheDateAndIsNotCached() {
		String catalog = exactCatalog(metatype("Application"), "Data Flow Überblick (2026)");

		MvcTestResult result = export(catalog, "");

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result.getResponse().getContentType()).isEqualTo("text/csv;charset=UTF-8");
		assertThat(result.getResponse().getHeader("Content-Disposition"))
			.isEqualTo("attachment; filename=\"data-flow-uberblick-2026-" + today() + ".csv\"");
		assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(result.getResponse().getContentLength()).isEqualTo(bytes(result).length);
	}

	@ParameterizedTest
	@CsvSource({ "!!!", "日本語" })
	void aCatalogNameWithoutLettersAndDigitsGivesTheFileNameCatalog(String name) {
		String catalog = exactCatalog(metatype("Application"), name);

		assertThat(export(catalog, "").getResponse().getHeader("Content-Disposition"))
			.isEqualTo("attachment; filename=\"catalog-" + today() + ".csv\"");
	}

	@Test
	void theFileNameIsAtMostSixtyCharactersOfTheName() {
		assertThat(export(exactCatalog(metatype("Application"), "a".repeat(60)), "").getResponse()
			.getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"" + "a".repeat(60) + "-" + today() + ".csv\"");
		assertThat(export(exactCatalog(metatype("Application"), "b".repeat(61)), "").getResponse()
			.getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"" + "b".repeat(60) + "-" + today() + ".csv\"");
	}

	// Requirement: Language of the file

	@Test
	void theGermanFileHasTheGermanHeadersAndEnumerationValues() {
		UUID type = metatype("Application");
		UUID status = property("Status " + suffix(), "enum", "active", "retired");
		UUID created = property("Plain " + suffix(), "string");
		map(type, status);
		map(type, created);
		int crm = entity(type, "CRM");
		value(crm, status, "value_enum", "active");
		int erp = entity(type, "ERP");
		value(erp, status, "value_enum", "retired");
		label("property_def", status, "label", "de", "Zustand");
		label("property_def", status, "label", "fr", "Statut");
		label("enum_value", enumValue(status, "active"), "label", "de", "aktiv");
		String catalog = catalog(type, "Anwendungen");
		ok(columns(catalog, field("name"), property(status), property(created), field("description"), field("createdAt"),
				field("externalId"), field("updatedAt"), field("entityVersion")));

		assertThat(ExportCsv.parse(bytes(export(catalog, "locale=de&sort=name:asc")))).containsExactly(
				List.of("Name", "Zustand", name(created), "Beschreibung", "Angelegt", "Externe ID", "Geändert", "Version"),
				List.of("CRM", "aktiv", "", "", createdOf(crm), "", java.util.Objects.toString(updatedOf(crm), ""), "1"),
				List.of("ERP", "retired", "", "", createdOf(erp), "", java.util.Objects.toString(updatedOf(erp), ""), "1"));
		assertThat(ExportCsv.parse(bytes(export(catalog, "locale=en&sort=name:asc"))).get(0)).containsExactly("Name",
				name(status), name(created), "Description", "Created", "External ID", "Updated", "Version");
		assertThat(ExportCsv.parse(bytes(export(catalog, "locale=fr&sort=name:asc"))).get(0)).containsExactly("Name",
				"Statut", name(created), "Description", "Created", "External ID", "Updated", "Version");
		assertThat(ExportCsv.parse(bytes(export(catalog, "locale=it&sort=name:asc"))).get(0)).containsExactly("Name",
				name(status), name(created), "Description", "Created", "External ID", "Updated", "Version");
		assertThat(ExportCsv.parse(bytes(export(catalog, "sort=name:asc"))).get(1).get(1)).as("English without locale")
			.isEqualTo("active");
	}

	@Test
	void aConfiguredHeaderIsNotTranslated() {
		UUID type = metatype("Application");
		UUID status = property("Status " + suffix(), "enum", "active");
		map(type, status);
		label("property_def", status, "label", "de", "Zustand");
		String catalog = catalog(type, "Anwendungen");
		ok(columns(catalog, field("name").put("displayLabel", "Anwendung"), property(status).put("displayLabel", "State")));

		assertThat(ExportCsv.parse(bytes(export(catalog, "locale=de"))).get(0)).containsExactly("Anwendung", "State");
	}

	@Test
	void aJoinColumnIsHeadedByTheJoinNameAndTheTranslatedColumn() {
		Joins fixture = joins();

		assertThat(ExportCsv.parse(bytes(export(fixture.catalog, "locale=de"))).get(0)).containsExactly("Name",
				"Interfaces: Name", "Interfaces: " + fixture.protocol);
	}

	// Requirement: Deleted rows in the export

	@Test
	void showDeletedAddsTheDeletedRowsAndTheColumnDeleted() {
		UUID type = metatype("Application");
		entity(type, "CRM");
		int legacy = entity(type, "Legacy CRM");
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE id = ?", legacy);
		String deletedAt = this.jdbc.queryForObject(
				"SELECT to_char(deleted_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') FROM entities WHERE id = ?",
				String.class, legacy);
		String catalog = catalog(type, "Applications");

		assertThat(ExportCsv.parse(bytes(exportAs(catalog, "includeDeleted=true&sort=name:asc", this.architect, null))))
			.containsExactly(List.of("Name", "Deleted"), List.of("CRM", ""), List.of("Legacy CRM", deletedAt));
		assertThat(ExportCsv.parse(bytes(exportAs(catalog, "includeDeleted=true&locale=de&sort=name:asc",
				this.architect, null))).get(0)).containsExactly("Name", "Gelöscht");
		assertThat(ExportCsv.parse(bytes(export(catalog, "sort=name:asc")))).containsExactly(List.of("Name"),
				List.of("CRM"));
		assertThat(ExportCsv.parse(bytes(export(catalog, "includeDeleted=false")))).containsExactly(List.of("Name"),
				List.of("CRM"));
	}

	@Test
	void showDeletedNeedsEntityRestoreAlsoForACatalogThatDoesNotExist() {
		String catalog = catalog(metatype("Application"), "Applications");
		int events = events("catalog.exported");

		assertThat(exportAs(catalog, "includeDeleted=true", this.viewer, null)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(exportAs(UUID.randomUUID().toString(), "includeDeleted=true", this.viewer, null))
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(exportAs(catalog, "includeDeleted=false", this.viewer, null)).hasStatus(HttpStatus.OK);
		assertThat(events("catalog.exported")).isEqualTo(events + 1);
	}

	// Requirement: Export in the portal; permissions

	@Test
	void aPortalReaderExportsASharedCatalogWithItsConfiguredColumnsOnAllPages() {
		UUID type = metatype("Application");
		UUID status = property("Status " + suffix(), "enum", "active");
		map(type, status);
		for (int i = 1; i <= 120; i++) {
			int app = entity(type, "Application %03d".formatted(i));
			value(app, status, "value_enum", "active");
		}
		int deleted = entity(type, "Application deleted");
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE id = ?", deleted);
		String catalog = exactCatalog(type, "Application Inventory");
		ok(columns(catalog, field("name"), property(status)));
		int events = events("catalog.exported");

		MvcTestResult result = this.mvc.get()
			.uri("/api/v1/portal/catalogs/" + catalog + "/export?sort=name:desc&locale=en")
			.cookie(new Cookie(SessionCookie.NAME, this.portalReader.token()))
			.exchange();

		assertThat(result).hasStatus(HttpStatus.OK);
		List<List<String>> records = ExportCsv.parse(bytes(result));
		assertThat(records).hasSize(121);
		assertThat(records.get(0)).containsExactly("Name", name(status));
		assertThat(records.get(1)).containsExactly("Application 120", "active");
		assertThat(records.get(120)).containsExactly("Application 001", "active");
		assertThat(result.getResponse().getHeader("Content-Disposition"))
			.isEqualTo("attachment; filename=\"application-inventory-" + today() + ".csv\"");
		assertThat(events("catalog.exported")).isEqualTo(events + 1);
		assertThat(lastExported(catalog).path("channel").asString()).isEqualTo("portal");
	}

	@Test
	void aPersonalCatalogIsNotFoundInThePortalAlsoForItsCreator() {
		String personal = catalog(metatype("Application"), "Mine", "personal", this.architect);
		TestSession both = this.principals.personWithIdpRoles("viewer", "portal-reader");
		int events = events("catalog.exported");

		assertThat(portalExport(personal, "", this.portalReader)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(portalExport(personal, "", both)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(portalExport(UUID.randomUUID().toString(), "", this.portalReader)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(portalExport("not-an-id", "", this.portalReader)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(events("catalog.exported")).isEqualTo(events);
	}

	@Test
	void thePortalExportRejectsInvalidSortAndLocaleAndIgnoresOtherParameters() {
		String catalog = catalog(metatype("Application"), "Applications");

		assertThat(strings(body(portalExport(catalog, "sort=nothing:asc&locale=es", this.portalReader))
			.path("invalidFields"))).containsExactlyInAnyOrder("sort", "locale");
		assertThat(portalExport(catalog, "locale=de", this.portalReader)).hasStatus(HttpStatus.OK);
	}

	@Test
	void theExportOfTheClientNeedsEntityReadAndThePortalExportNeedsPortalRead() {
		String catalog = catalog(metatype("Application"), "Applications");
		TestSession nobody = this.principals.personWithoutRole();
		int events = events("catalog.exported");

		assertThat(exportAs(catalog, "", this.portalReader, null)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(exportAs(catalog, "", nobody, null)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(portalExport(catalog, "", nobody)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.mvc.get().uri(CATALOGS + "/" + catalog + "/export").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(exportAs(catalog, "", this.viewer, null)).hasStatus(HttpStatus.OK);
		assertThat(portalExport(catalog, "", this.portalReader)).hasStatus(HttpStatus.OK);
		assertThat(events("catalog.exported")).isEqualTo(events + 2);
	}

	// Requirement: Audit of the export

	@Test
	void everyExportIsAuditedWithoutFilterValues() {
		UUID type = metatype("Application");
		UUID status = property("Status " + suffix(), "enum", "active");
		map(type, status);
		for (String name : new String[] { "Orders", "Billing", "Archive" }) {
			value(entity(type, name), status, "value_enum", "active");
		}
		String catalog = catalog(type, "Data Flow Overview");
		ok(columns(catalog, field("name"), property(status)));
		int events = events("catalog.exported");

		assertThat(export(catalog, "filter=name:contains:SECRET-FILTER-VALUE&filter=" + key(status)
				+ ":eq:active&filterMode=or&locale=de")).hasStatus(HttpStatus.OK);

		assertThat(events("catalog.exported")).isEqualTo(events + 1);
		JsonNode details = lastExported(catalog);
		assertThat(details.path("channel").asString()).isEqualTo("catalog");
		assertThat(details.path("locale").asString()).isEqualTo("de");
		assertThat(details.path("rows").asInt()).isEqualTo(3);
		assertThat(details.path("truncated").asBoolean()).isFalse();
		assertThat(details.path("filters").asInt()).isEqualTo(2);
		assertThat(details.path("includeDeleted").asBoolean()).isFalse();
		assertThat(details.has("view")).isFalse();
		assertThat(details.toString()).doesNotContain("SECRET-FILTER-VALUE");
		assertThat(this.jdbc.queryForMap("""
				SELECT event_category, severity, outcome, target_type, actor_person_id FROM audit.events
				WHERE event_type = 'catalog.exported' AND target_id = ? ORDER BY chain_seq DESC LIMIT 1""", catalog))
			.containsEntry("event_category", "access")
			.containsEntry("severity", "info")
			.containsEntry("outcome", "success")
			.containsEntry("target_type", "catalog")
			.containsEntry("actor_person_id", this.architectId);
	}

	@Test
	void theAuditEventNamesTheViewAndIncludeDeleted() {
		UUID type = metatype("Application");
		entity(type, "CRM");
		String catalog = catalog(type, "Applications");
		ObjectNode view = JsonMapper.shared().createObjectNode().put("name", "Short").put("isDefault", false);
		view.putArray("columnOrder").add("name");
		String viewId = created(call(HttpMethod.POST, CATALOGS + "/" + catalog + "/views", view, this.architect))
			.path("savedViews").get(0).path("id").asString();

		assertThat(exportAs(catalog, "view=" + viewId + "&includeDeleted=true", this.architect, null)).hasStatus(HttpStatus.OK);

		JsonNode details = lastExported(catalog);
		assertThat(details.path("view").asString()).isEqualTo(viewId);
		assertThat(details.path("includeDeleted").asBoolean()).isTrue();
		assertThat(details.path("filters").asInt()).isZero();
	}

	@Test
	void noFileIsSentWhenTheExportEventCannotBeWritten() {
		UUID type = metatype("Application");
		entity(type, "CRM System");
		String catalog = catalog(type, "Applications");
		doThrow(new IllegalStateException("audit down")).when(this.audit)
			.appendIndependently(argThat((AuditEvent event) -> event != null && "catalog.exported".equals(event.eventType())));
		int events = events("catalog.exported");

		MvcTestResult result = export(catalog, "");

		assertThat(result).failure().hasRootCauseMessage("audit down");
		assertThat(events("catalog.exported")).isEqualTo(events);
	}

	// helpers

	private MvcTestResult export(String catalog, String parameters) {
		return exportAs(catalog, parameters, this.architect, null);
	}

	private MvcTestResult exportAs(String catalog, String parameters, TestSession session, String accept) {
		var request = this.mvc.get()
			.uri(java.net.URI.create(CATALOGS + "/" + catalog + "/export" + query(parameters)))
			.cookie(new Cookie(SessionCookie.NAME, session.token()));
		if (accept != null) {
			request = request.accept(accept);
		}
		return request.exchange();
	}

	private MvcTestResult portalExport(String catalog, String parameters, TestSession session) {
		return this.mvc.get()
			.uri(java.net.URI.create("/api/v1/portal/catalogs/" + catalog + "/export" + query(parameters)))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	/** The parameters as the request line carries them: brackets and the like percent-encoded. */
	private static String query(String parameters) {
		if (parameters.isEmpty()) {
			return "";
		}
		StringBuilder encoded = new StringBuilder("?");
		for (String parameter : parameters.split("&")) {
			if (parameter.isEmpty()) {
				continue;
			}
			int equals = parameter.indexOf('=');
			if (encoded.length() > 1) {
				encoded.append('&');
			}
			encoded.append(URLEncoder.encode(parameter.substring(0, equals), StandardCharsets.UTF_8))
				.append('=')
				.append(URLEncoder.encode(parameter.substring(equals + 1), StandardCharsets.UTF_8));
		}
		return encoded.toString();
	}

	private static byte[] bytes(MvcTestResult result) {
		return result.getResponse().getContentAsByteArray();
	}

	private int events(String type) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ?", Integer.class, type);
	}

	private JsonNode lastExported(String catalog) {
		return JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'catalog.exported' AND target_id = ?
				ORDER BY chain_seq DESC LIMIT 1""", String.class, catalog));
	}

	private static String today() {
		return LocalDate.now(ZoneOffset.UTC).toString();
	}

	private String createdOf(int entity) {
		return this.jdbc.queryForObject("""
				SELECT to_char(created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') FROM entities WHERE id = ?""",
				String.class, entity);
	}

	private String updatedOf(int entity) {
		return this.jdbc.queryForObject("""
				SELECT to_char(updated_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') FROM entities WHERE id = ?""",
				String.class, entity);
	}

	private void label(String entityType, UUID id, String field, String locale, String text) {
		this.jdbc.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope, updated_at)
				VALUES (?, ?, ?, ?, ?, 'organization', now())""", entityType, id, locale, field, text);
	}

	private UUID enumValue(UUID property, String value) {
		return this.jdbc.queryForObject("SELECT id FROM property_enum_values WHERE property_def_id = ? AND value = ?",
				UUID.class, property, value);
	}

	private String key(UUID property) {
		return this.jdbc.queryForObject("SELECT sql_column_name FROM property_definitions WHERE id = ?", String.class,
				property);
	}

	private String name(UUID property) {
		return this.jdbc.queryForObject("SELECT name FROM property_definitions WHERE id = ?", String.class, property);
	}

	private MvcTestResult columns(String catalog, ObjectNode... columns) {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		ArrayNode list = body.putArray("columns");
		for (ObjectNode column : columns) {
			list.add(column);
		}
		return call(HttpMethod.PUT, CATALOGS + "/" + catalog + "/columns", body, this.architect);
	}

	private static ObjectNode field(String field) {
		return JsonMapper.shared().createObjectNode().put("field", field);
	}

	private static ObjectNode property(UUID id) {
		return JsonMapper.shared().createObjectNode().put("propertyDefId", id.toString());
	}

	private UUID metatype(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, name + " " + suffix());
	}

	private UUID property(String name, String dataType, String... enumValues) {
		UUID id = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES (?, ?, ?) RETURNING id""",
				UUID.class, name, "p_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12), dataType);
		for (int i = 0; i < enumValues.length; i++) {
			this.jdbc.update("INSERT INTO property_enum_values (property_def_id, value, sort_order) VALUES (?, ?, ?)", id,
					enumValues[i], i);
		}
		return id;
	}

	private void map(UUID type, UUID property) {
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization')""", type, property);
	}

	private int entity(UUID type, String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id""", Integer.class, type,
				name, this.architectId);
	}

	private void value(int entity, UUID property, String column, Object value) {
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, " + column
				+ ") VALUES (?, ?, ?)", entity, property, value);
	}

	private void connect(UUID type, int source, int target) {
		int id = entity(type, "Connection " + suffix());
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
	}

	/** A shared catalog; the name gets a suffix, so that tests can use the same name. */
	private String catalog(UUID type, String name) {
		return exactCatalog(type, name + " " + suffix(), "instance", this.architect);
	}

	private String catalog(UUID type, String name, String scope, TestSession session) {
		return exactCatalog(type, name + " " + suffix(), scope, session);
	}

	private String exactCatalog(UUID type, String name) {
		return exactCatalog(type, name, "instance", this.architect);
	}

	private String exactCatalog(UUID type, String name, String scope, TestSession session) {
		JsonNode created = created(call(HttpMethod.POST, CATALOGS, JsonMapper.shared()
			.createObjectNode()
			.put("name", name)
			.put("primaryMetatypeId", type.toString())
			.put("scope", scope), session));
		return created.path("id").asString();
	}

	private MvcTestResult call(HttpMethod method, String path, ObjectNode body, TestSession session) {
		var request = this.mvc.method(method)
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken());
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	private static JsonNode created(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private static JsonNode body(MvcTestResult result) {
		return JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
	}

	private static List<String> strings(JsonNode array) {
		List<String> values = new ArrayList<>();
		array.forEach((value) -> values.add(value.asString()));
		return values;
	}

	private static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static String content(MvcTestResult result) {
		return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-catalog-export").toString();
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

}
