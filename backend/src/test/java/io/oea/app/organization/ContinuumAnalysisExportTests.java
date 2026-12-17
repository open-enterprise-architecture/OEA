package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * Spec continuum/conformance-export (requirements "CSV export per section", "PDF report with executive summary",
 * "Language of the export", "Configurable PDF font" default, "Export under the rules of the analysis") at API level
 * (us-120-technology-diversity D4, D5, D7). The CSV is parsed with a parser, the PDF with PDFBox. Own database; the
 * export limit is raised, the limit itself is tested with the other rate limits.
 */
@SpringBootTest(properties = "oea.web.rate-limit.analysis-export-per-minute=100000")
@AutoConfigureMockMvc
class ContinuumAnalysisExportTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String EXPORT = "/api/v1/continuum/analysis/export";

	private static final String STATUS = "SBB Governance Status";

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

	@MockitoSpyBean
	private AuditWriter audit;

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private Api api;

	private AnalysisFixture data;

	private TestSession kurt;

	private TestSession portal;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession admin = principals.personWithIdpRole("metamodel-admin");
		this.kurt = principals.personWithIdpRole("enterprise-architect");
		this.portal = principals.personWithIdpRole("portal-reader");
		ContinuumFixture continuum = new ContinuumFixture(this.api, this.jdbc, admin, this.kurt);
		continuum.importPackages();
		this.data = new AnalysisFixture(continuum, this.jdbc);
		this.data.reset();
		this.data.resetTrm();
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE deleted_at IS NULL "
				+ "AND metatype_id = ?::uuid", this.data.person(), continuum.metatype("Application Component"));
	}

	// Requirement: CSV export per section

	@Test
	void theCoverageSectionHasItsColumnsAndOneRowPerApprovedAbb() {
		int covered = this.data.abb("Identity", "approved");
		this.data.abb("Messaging", "approved");
		this.data.abb("Draft", "proposed");
		this.data.connect("Conforms To", this.data.app("Login"), covered);
		int sbb = this.data.sbb("Keycloak", "approved");
		this.data.connect("Implements", sbb, covered);
		List<List<String>> csv = csv("format=csv&section=coverage");
		assertThat(csv.get(0)).containsExactly("ABB", "Entity type", "Continuum level", "Conforming entities",
				"Entities via SBB", "Implementing SBBs", "Covered");
		assertThat(csv).hasSize(3);
		assertThat(csv.get(1)).containsExactly("Identity", "Architecture Building Block", "organization", "1", "0",
				"Keycloak", "yes");
		assertThat(csv.get(2).get(0)).isEqualTo("Messaging");
		assertThat(csv.get(2).get(6)).isEqualTo("no");
	}

	@Test
	void theDriftSectionHasItsColumnsAndAllKindsUnfilteredByTheScreenFilters() {
		int category = this.data.category("Database Management", null);
		this.data.connect("Preferred Standard", category, this.data.sbb("PostgreSQL 17", "approved"));
		int portal = this.data.app("HR Portal");
		this.data.classify(portal, category);
		this.data.connect("Instance Of", portal, this.data.sbb("Oracle 11g", "prohibited"));
		this.data.classify(this.data.app("Billing"), category);
		List<List<String>> csv = csv("format=csv&section=drift");
		assertThat(csv.get(0)).containsExactly("Entity", "Entity type", "Prohibited", "Deprecated", "TRM deviation",
				"Classified without product", "Products", "TRM categories");
		assertThat(csv).hasSize(3);
		assertThat(csv.get(1)).containsExactly("Billing", "Application Component", "no", "no", "no", "yes", "",
				"Database Management");
		assertThat(csv.get(2)).containsExactly("HR Portal", "Application Component", "yes", "no", "yes", "no",
				"Oracle 11g (Prohibited)", "Database Management");
	}

	@Test
	void theDiversitySectionHasItsColumnsOneRowPerCategoryAndTheParentName() {
		int parent = this.data.category("Data Management", null);
		int child = this.data.category("Relational", parent);
		this.data.connect("Preferred Standard", child, this.data.sbb("PostgreSQL", "approved"));
		this.data.classify(this.data.app("Billing"), child);
		int document = this.data.category("Document", parent);
		this.data.classify(this.data.app("Catalog"), document);
		this.data.connect("Instance Of", this.data.app("Other"), this.data.sbb("MongoDB", "approved"));
		List<List<String>> csv = csv("format=csv&section=diversity");
		assertThat(csv.get(0)).containsExactly("Category", "Level", "Parent", "SBBs in use", "Preferred standard",
				"Classified entities", "Standardization potential", "Missing standard");
		assertThat(csv).hasSize(4);
		assertThat(csv.get(1)).containsExactly("Data Management", "1", "", "0", "", "2", "no", "yes");
		assertThat(csv.get(2)).containsExactly("Document", "2", "Data Management", "0", "", "1", "no", "yes");
		assertThat(csv.get(3)).containsExactly("Relational", "2", "Data Management", "0", "PostgreSQL", "1", "no",
				"no");
	}

	@Test
	void theCsvHasAByteOrderMarkCrLfLineEndsAndQuotesTextWithCommasAndQuotes() {
		this.data.connect("Instance Of", this.data.app("Comma, \"Quote\""), this.data.sbb("Oracle 11g", "prohibited"));
		MvcTestResult result = get("format=csv&section=drift", this.kurt, null);
		byte[] body = bytes(result);
		assertThat(body).startsWith(0xEF, 0xBB, 0xBF);
		String text = new String(body, StandardCharsets.UTF_8);
		assertThat(text).endsWith("\r\n").doesNotContain("\n\n");
		assertThat(text.replace("\r\n", "")).doesNotContain("\n");
		assertThat(text).contains("\"Comma, \"\"Quote\"\"\",");
		assertThat(csv("format=csv&section=drift").get(1).get(0)).isEqualTo("Comma, \"Quote\"");
	}

	/** a name that starts with a formula character is prefixed, a plain one is not */
	@ParameterizedTest
	@CsvSource(textBlock = """
			=HYPERLINK("http://x"), true
			+1+1, true
			-2+3, true
			@SUM(A1), true
			CRM, false
			Not=formula, false
			1+1, false
			""")
	void aValueStartingWithAFormulaCharacterIsPrefixedWithAnApostrophe(String name, boolean prefixed) {
		this.data.connect("Instance Of", this.data.app(name), this.data.sbb(AnalysisFixture.unique("Oracle"),
				"prohibited"));
		List<List<String>> csv = csv("format=csv&section=drift");
		assertThat(csv.get(1).get(0)).isEqualTo(prefixed ? "'" + name : name);
	}

	/** a leading tab or carriage return is a formula character as well */
	@ParameterizedTest
	@ValueSource(strings = { "\t", "\r" })
	void aValueStartingWithATabOrCarriageReturnIsPrefixedWithAnApostrophe(String lead) {
		this.data.connect("Instance Of", this.data.app(lead + "Sneaky"), this.data.sbb("Oracle 11g", "prohibited"));
		assertThat(csv("format=csv&section=drift").get(1).get(0)).isEqualTo("'" + lead + "Sneaky");
	}

	/** the drift entities and whether the line "Truncated after 10000 rows" follows the 10000 rows */
	@ParameterizedTest
	@CsvSource({ "10000, false", "10001, true" })
	void aCsvHoldsAtMost10000RowsFollowedByATruncationLine(int entities, boolean truncated) {
		this.data.bulkUses("Bulk", entities, this.data.sbb("Oracle 11g", "prohibited"));
		List<List<String>> csv = csv("format=csv&section=drift");
		assertThat(csv).hasSize(1 + 10000 + (truncated ? 1 : 0));
		if (truncated) {
			assertThat(csv.get(10001)).containsExactly("Truncated after 10000 rows");
		}
		else {
			assertThat(csv.get(10000).get(0)).isEqualTo("Bulk 010000");
		}
		assertThat(csv.get(1).get(0)).isEqualTo("Bulk 000001");
	}

	/** the query and why it is rejected; every answer is a problem, whatever the Accept header says */
	@ParameterizedTest
	@CsvSource({ "format=csv, ''", "format=csv, text/csv", "format=csv&section=summary, ''",
			"format=csv&section=summary, text/csv", "format=pdf&section=drift, application/pdf",
			"format=pdf&section=drift, ''", "format=xlsx, text/csv", "'', text/csv", "'', application/pdf",
			"format=csv&section=drift&locale=es, text/csv" })
	void anInvalidRequestAnswers400WithAProblemBody(String query, String accept) {
		MvcTestResult result = get(query, this.kurt, accept);
		assertThat(result.getResponse().getStatus()).as(() -> Api.content(result)).isEqualTo(400);
		assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
		assertThat(Api.content(result)).contains("urn:oea:problem:validation-failed");
	}

	@Test
	void bothScopesAnswer400AndAnUnknownScopeAnswers422WithAProblemBody() {
		MvcTestResult both = get("format=csv&section=drift&plateauId=" + UUID.randomUUID() + "&solutionId="
				+ UUID.randomUUID(), this.kurt, "text/csv");
		assertThat(both.getResponse().getStatus()).isEqualTo(400);
		MvcTestResult unknown = get("format=csv&section=drift&plateauId=" + UUID.randomUUID(), this.kurt, "text/csv");
		assertThat(unknown.getResponse().getStatus()).isEqualTo(422);
		assertThat(unknown.getResponse().getContentType()).startsWith("application/problem+json");
	}

	// Requirement: Language of the export

	/** the locale and the answer: de, en, fr and it are valid, es is not */
	@ParameterizedTest
	@CsvSource({ "de, 200", "en, 200", "fr, 200", "it, 200", "es, 400" })
	void theLocaleHasItsValues(String locale, int status) {
		assertThat(get("format=csv&section=drift&locale=" + locale, this.kurt, null).getResponse().getStatus())
			.isEqualTo(status);
		assertThat(get("format=pdf&locale=" + locale, this.kurt, null).getResponse().getStatus()).isEqualTo(status);
	}

	@Test
	void theCsvHeaderAndValuesAreGermanWithLocaleDeAndEnglishWithFrAndWithoutLocale() {
		this.data.connect("Instance Of", this.data.app("HR Portal"), this.data.sbb("Oracle 11g", "prohibited"));
		List<List<String>> german = csv("format=csv&section=drift&locale=de");
		assertThat(german.get(0)).containsExactly("Entität", "Entitätstyp", "Verboten", "Veraltet",
				"TRM-Abweichung", "Klassifiziert ohne Produkt", "Produkte", "TRM-Kategorien");
		assertThat(german.get(1).get(2)).isEqualTo("ja");
		assertThat(german.get(1).get(6)).isEqualTo("Oracle 11g (Verboten)");
		for (String english : List.of("&locale=fr", "&locale=it", "&locale=en", "")) {
			assertThat(csv("format=csv&section=drift" + english).get(0).get(0)).as(english).isEqualTo("Entity");
		}
	}

	@Test
	void aRestrictedLevelIsWrittenAsRestrictedInTheReadersLanguage() {
		this.data.abb("Identity", "approved");
		String level = "Continuum Level";
		this.data.restrict(level);
		try {
			assertThat(csv("format=csv&section=coverage").get(1).get(2)).isEqualTo("Restricted");
			assertThat(csv("format=csv&section=coverage&locale=de").get(1).get(2)).isEqualTo("Eingeschränkt");
		}
		finally {
			this.data.open(level);
		}
	}

	// Requirement: PDF report with executive summary

	@Test
	void theExecutiveSummaryNamesTheProhibitedEntitiesTheGapRateAndTheDiversityHotspots() {
		for (int i = 0; i < 11; i++) {
			int abb = this.data.abb(String.format("Capability %02d", i), "approved");
			if (i >= 3) {
				this.data.connect("Conforms To", this.data.app("Conformer " + i), abb);
			}
		}
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		for (String name : List.of("HR Portal", "Payroll", "Intranet")) {
			this.data.connect("Instance Of", this.data.app(name), oracle);
		}
		int orchestration = this.data.category("Container Orchestration", null);
		for (String sbb : List.of("EKS", "AKS", "On-prem Kubernetes")) {
			int app = this.data.app("Cluster on " + sbb);
			this.data.classify(app, orchestration);
			this.data.connect("Instance Of", app, this.data.sbb(sbb, "approved"));
		}
		MvcTestResult result = get("format=pdf", this.kurt, "application/pdf");
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		assertThat(result.getResponse().getContentType()).isEqualTo("application/pdf");
		String text = pdfText(bytes(result));
		assertThat(text).contains("Conformance analysis", "Whole repository", "Exported:", "Executive summary",
				"Gap rate: 27.3 %", "(3 of 11 approved ABBs without coverage)", "Top 3 risks");
		assertThat(text).contains("1. Entities with prohibited products: 3 - HR Portal, Intranet, Payroll");
		assertThat(text).contains("2. Gap rate: 27.3 %");
		assertThat(text).contains("Capability 00, Capability 01, Capability 02");
		assertThat(text).contains("3. Diversity hotspots: Container Orchestration (3 SBBs)");
		assertThat(text).contains("ABB coverage", "Standards drift", "Technology diversity");
		assertThat(text).contains("Prohibited 3");
		assertThat(text).contains("Categories with standardization potential 1");
	}

	@Test
	void theHotspotsAreTheThreeLeafCategoriesWithTheMostSbbsAndAParentIsNoHotspot() {
		int parent = this.data.category("Platform", null);
		int first = this.data.category("Leaf A", parent);
		int second = this.data.category("Leaf B", parent);
		sbbs(first, 2);
		sbbs(second, 3);
		for (String name : List.of("Leaf C", "Leaf D")) {
			sbbs(this.data.category(name, null), 2);
		}
		String text = pdfText(bytes(get("format=pdf", this.kurt, null)));
		assertThat(text).contains("3. Diversity hotspots: Leaf B (3 SBBs), Leaf A (2 SBBs), Leaf C (2 SBBs)");
		assertThat(text).doesNotContain("Platform (");
	}

	@Test
	void withoutApprovedAbbsTheGapRateIsNotAvailableAndARiskWithoutFindingsReadsNone() {
		String text = pdfText(bytes(get("format=pdf", this.kurt, null)));
		assertThat(text).contains("Gap rate: n/a");
		assertThat(text).contains("1. Entities with prohibited products: 0 - None");
		assertThat(text).contains("3. Diversity hotspots: None");
		assertThat(text).contains("No rows.");
	}

	/** the drift entities and whether the PDF table ends with "1 more - see the CSV export" */
	@ParameterizedTest
	@CsvSource({ "500, false", "501, true" })
	void theDriftTableOfThePdfHolds500RowsAndNamesTheRest(int entities, boolean more) {
		this.data.bulkUses("Row", entities, this.data.sbb("Oracle 11g", "prohibited"));
		String text = pdfText(bytes(get("format=pdf", this.kurt, null)));
		assertThat(text).contains("Row 000500");
		assertThat(text.contains("Row 000501")).isFalse();
		assertThat(text.contains("1 more – see the CSV export")).isEqualTo(more);
		assertThat(text).doesNotContain("0 more");
	}

	@Test
	void theGermanReportHasGermanHeadingsAndKeepsAnUmlautName() {
		this.data.connect("Instance Of", this.data.app("Größenrechner"),
				this.data.sbb("Oracle 11g", "prohibited"));
		String text = pdfText(bytes(get("format=pdf&locale=de", this.kurt, null)));
		assertThat(text).contains("Konformitätsanalyse", "Gesamtes Repository", "Zusammenfassung für die Leitung",
				"Lückenquote: k. A.", "Größenrechner", "Entitäten mit verbotenen Produkten: 1");
		assertThat(text).doesNotContain("Executive summary");
		this.data.abb("Capability", "approved");
		assertThat(pdfText(bytes(get("format=pdf&locale=de", this.kurt, null)))).contains("Lückenquote: 100,0 %");
	}

	@Test
	void aNameWithACharacterOutsideTheFontIsStillProduced() {
		this.data.connect("Instance Of", this.data.app("数据平台"),
				this.data.sbb("Oracle 11g", "prohibited"));
		MvcTestResult result = get("format=pdf", this.kurt, null);
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		assertThat(pdfText(bytes(result))).contains("????").contains("Oracle 11g");
	}

	@Test
	void aLongNameIsCutWithAnEllipsisInTheTableAndTheCsvHoldsItInFull() {
		String name = "N" + "x".repeat(200);
		this.data.connect("Instance Of", this.data.app(name), this.data.sbb("Oracle 11g", "prohibited"));
		assertThat(pdfText(bytes(get("format=pdf", this.kurt, null)))).contains("…").doesNotContain(name);
		assertThat(csv("format=csv&section=drift").get(1).get(0)).isEqualTo(name);
	}

	@Test
	void theDefaultFontIsTheBundledUbuntuFontInRegularAndBold() throws IOException {
		this.data.connect("Instance Of", this.data.app("HR Portal"), this.data.sbb("Oracle 11g", "prohibited"));
		Set<String> fonts = fontNames(bytes(get("format=pdf", this.kurt, null)));
		assertThat(fonts).anyMatch((name) -> name.endsWith("Ubuntu"));
		assertThat(fonts).anyMatch((name) -> name.endsWith("Ubuntu-Bold"));
	}

	@Test
	void theTablesBreakOverPagesAndRepeatTheirHeader() throws IOException {
		this.data.bulkUses("Paged", 120, this.data.sbb("Oracle 11g", "prohibited"));
		byte[] pdf = bytes(get("format=pdf", this.kurt, null));
		try (PDDocument document = Loader.loadPDF(pdf)) {
			assertThat(document.getNumberOfPages()).isGreaterThan(2);
			PDFTextStripper stripper = new PDFTextStripper();
			int pagesWithHeader = 0;
			for (int page = 1; page <= document.getNumberOfPages(); page++) {
				stripper.setStartPage(page);
				stripper.setEndPage(page);
				String text = stripper.getText(document);
				pagesWithHeader += text.contains("Entity type") && text.contains("Products") ? 1 : 0;
			}
			assertThat(pagesWithHeader).isGreaterThanOrEqualTo(2);
		}
	}

	// Requirement: Export under the rules of the analysis

	@Test
	void aRestrictedStatusIsNotListedAndNoOverrideEventIsWritten() {
		this.data.connect("Instance Of", this.data.app("Legacy"), this.data.sbb("Oracle 11g", "prohibited"));
		this.data.restrict(STATUS);
		this.data.override("enterprise-architect", true);
		try {
			int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'");
			assertThat(csv("format=csv&section=drift")).hasSize(1);
			assertThat(pdfText(bytes(get("format=pdf", this.kurt, null)))).doesNotContain("Legacy");
			assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'"))
				.isEqualTo(events);
		}
		finally {
			this.data.override("enterprise-architect", false);
			this.data.open(STATUS);
		}
	}

	@Test
	void theScopeOfTheRequestApplies() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Oracle Exit"), "approved", this.data.baseline(),
				plateau);
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		int connection = this.data.connect("Instance Of", this.data.app("HR Portal"), oracle);
		this.data.connect("Instance Of", this.data.app("Payroll"), oracle);
		this.data.retire(solution, connection);
		assertThat(csv("format=csv&section=drift")).hasSize(3);
		assertThat(csv("format=csv&section=drift&plateauId=" + plateau)).hasSize(2);
		assertThat(csv("format=csv&section=drift&solutionId=" + solution).get(1).get(0)).isEqualTo("Payroll");
		String text = pdfText(bytes(get("format=pdf&plateauId=" + plateau, this.kurt, null)));
		assertThat(text).contains("Plateau: ").contains("Payroll").doesNotContain("HR Portal");
	}

	@Test
	void theFileHasTheNameTheDispositionAndNoCacheHeader() {
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		for (String section : List.of("coverage", "drift", "diversity")) {
			MvcTestResult csv = get("format=csv&section=" + section, this.kurt, null);
			assertThat(csv.getResponse().getHeader("Content-Disposition"))
				.matches("attachment; filename=\"conformance-" + section + "-\\d{4}-\\d{2}-\\d{2}\\.csv\"");
			assertThat(csv.getResponse().getContentType()).startsWith("text/csv");
			assertThat(csv.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		}
		MvcTestResult pdf = get("format=pdf", this.kurt, null);
		assertThat(pdf.getResponse().getHeader("Content-Disposition"))
			.matches("attachment; filename=\"conformance-report-\\d{4}-\\d{2}-\\d{2}\\.pdf\"");
		assertThat(pdf.getResponse().getHeader("Content-Disposition"))
			.isIn("attachment; filename=\"conformance-report-" + today + ".pdf\"",
					"attachment; filename=\"conformance-report-" + today.plusDays(1) + ".pdf\"",
					"attachment; filename=\"conformance-report-" + today.minusDays(1) + ".pdf\"");
		assertThat(pdf.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
	}

	@Test
	void anExportIsAuditedWithFormatSectionScopeAndRows() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		this.data.connect("Instance Of", this.data.app("HR Portal"), this.data.sbb("Oracle 11g", "prohibited"));
		int before = exportEvents();
		get("format=pdf&plateauId=" + plateau + "&locale=de", this.kurt, null);
		JsonNode pdf = lastExport();
		assertThat(exportEvents()).isEqualTo(before + 1);
		assertThat(pdf.path("category").asString()).isEqualTo("access");
		assertThat(pdf.path("severity").asString()).isEqualTo("info");
		assertThat(pdf.path("outcome").asString()).isEqualTo("success");
		assertThat(pdf.path("target_type").asString()).isEqualTo("continuum-analysis");
		assertThat(pdf.path("target_id").asString()).isEqualTo(plateau.toString());
		JsonNode details = pdf.path("details");
		assertThat(details.path("format").asString()).isEqualTo("pdf");
		assertThat(details.has("section")).isFalse();
		assertThat(details.path("scopeKind").asString()).isEqualTo("plateau");
		assertThat(details.path("scopeId").asString()).isEqualTo(plateau.toString());
		assertThat(details.path("locale").asString()).isEqualTo("de");
		assertThat(details.path("rows").path("drift").asInt()).isOne();
		assertThat(details.path("truncated").asBoolean()).isFalse();
		get("format=csv&section=drift", this.kurt, null);
		JsonNode csv = lastExport();
		assertThat(csv.path("target_id").asString()).isEqualTo("repository");
		assertThat(csv.path("details").path("section").asString()).isEqualTo("drift");
		assertThat(csv.path("details").path("scopeKind").asString()).isEqualTo("repository");
		assertThat(csv.path("details").path("rows").path("drift").asInt()).isOne();
	}

	@Test
	void aRejectedExportWritesNoExportEvent() {
		int before = exportEvents();
		get("format=csv", this.kurt, null);
		get("format=pdf&section=drift", this.kurt, null);
		get("format=csv&section=drift&locale=es", this.kurt, null);
		get("format=csv&section=drift&plateauId=" + UUID.randomUUID(), this.kurt, null);
		assertThat(get("format=csv&section=drift", this.portal, null).getResponse().getStatus()).isEqualTo(403);
		assertThat(exportEvents()).isEqualTo(before);
	}

	@Test
	void whenTheEventCannotBeWrittenTheAnswerIs500AndNoFileIsSent() {
		Mockito.doThrow(new IllegalStateException("audit down"))
			.when(this.audit)
			.appendIndependently(ArgumentMatchers.argThat((AuditEvent event) -> event != null
					&& "continuum.analysis-exported".equals(event.eventType())));
		try {
			MvcTestResult result = get("format=csv&section=drift", this.kurt, null);
			// the failure is not handled as a rejection: the container answers 500, and no file is sent
			assertThat(result.getUnresolvedException()).hasStackTraceContaining("audit down");
		}
		finally {
			Mockito.reset(this.audit);
		}
	}

	@Test
	void aReaderWithoutEntityReadIsRejectedAndAnonymousToo() {
		assertThat(get("format=csv&section=drift", this.portal, null).getResponse().getStatus()).isEqualTo(403);
		assertThat(this.mvc.get().uri(EXPORT + "?format=csv&section=drift").exchange().getResponse().getStatus())
			.isEqualTo(401);
	}

	@Test
	void theExportReadsOnlyAndNothingIsCached() {
		int entities = count("SELECT count(*) FROM entities");
		get("format=pdf", this.kurt, null);
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		this.data.connect("Instance Of", this.data.app("Fresh"), this.data.sbb("Oracle 11g", "prohibited"));
		assertThat(csv("format=csv&section=drift")).hasSize(2);
	}

	// helpers

	private void sbbs(int category, int count) {
		for (int i = 0; i < count; i++) {
			int app = this.data.app(AnalysisFixture.unique("Hotspot app"));
			this.data.classify(app, category);
			this.data.connect("Instance Of", app, this.data.sbb(AnalysisFixture.unique("Hotspot SBB"), "approved"));
		}
	}

	private MvcTestResult get(String query, TestSession session, String accept) {
		var request = this.mvc.get()
			.uri(java.net.URI.create(EXPORT + (query.isEmpty() ? "" : "?" + query.replace(" ", "%20"))))
			.cookie(new Cookie(SessionCookie.NAME, session.token()));
		if (accept != null && !accept.isEmpty()) {
			request = request.header("Accept", accept);
		}
		return request.exchange();
	}

	private static byte[] bytes(MvcTestResult result) {
		assertThat(result.getResponse().getStatus()).as(() -> Api.content(result)).isEqualTo(200);
		return result.getResponse().getContentAsByteArray();
	}

	/** The CSV of the query as the reader gets it, parsed as RFC 4180 without the byte order mark. */
	private List<List<String>> csv(String query) {
		String text = new String(bytes(get(query, this.kurt, "text/csv")), StandardCharsets.UTF_8);
		assertThat(text).startsWith("﻿");
		return parse(text.substring(1));
	}

	static List<List<String>> parse(String text) {
		List<List<String>> rows = new ArrayList<>();
		List<String> row = new ArrayList<>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (quoted) {
				if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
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
			else if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
				row.add(cell.toString());
				cell.setLength(0);
				rows.add(row);
				row = new ArrayList<>();
				i++;
			}
			else {
				cell.append(c);
			}
		}
		if (cell.length() > 0 || !row.isEmpty()) {
			row.add(cell.toString());
			rows.add(row);
		}
		return rows;
	}

	private static String pdfText(byte[] pdf) {
		try (PDDocument document = Loader.loadPDF(pdf)) {
			return new PDFTextStripper().getText(document).replace("\r\n", "\n");
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The names of the embedded fonts of all pages. */
	static Set<String> fontNames(byte[] pdf) throws IOException {
		Set<String> names = new TreeSet<>();
		try (PDDocument document = Loader.loadPDF(pdf)) {
			for (PDPage page : document.getPages()) {
				for (var name : page.getResources().getFontNames()) {
					names.add(page.getResources().getFont(name).getName());
				}
			}
		}
		return names;
	}

	private int exportEvents() {
		return count("SELECT count(*) FROM audit.events WHERE event_type = 'continuum.analysis-exported'");
	}

	/** The latest export event as a JSON object of its columns. */
	private JsonNode lastExport() {
		String json = this.jdbc.queryForObject("""
				SELECT jsonb_build_object('category', event_category, 'severity', severity, 'outcome', outcome,
				       'target_type', target_type, 'target_id', target_id, 'details', details)::text
				FROM audit.events WHERE event_type = 'continuum.analysis-exported' ORDER BY id DESC LIMIT 1""",
				String.class);
		return tools.jackson.databind.json.JsonMapper.builder().build().readTree(json);
	}

	private int count(String sql) {
		return this.jdbc.queryForObject(sql, Integer.class);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-export").toString();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
