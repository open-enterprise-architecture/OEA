package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.continuum.ContinuumAnalysisStore;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
 * Spec continuum/abb-coverage (requirements "Coverage of approved ABBs", "Coverage filters, sort and paging", "Coverage
 * detail of an ABB", "Scope of the analysis", "Coverage under read restrictions", "Access to the conformance
 * analysis") at API level (us-118-abb-coverage D1 to D3, D6, D7, D11). Own database; every test starts with the ABBs and
 * SBBs of the others soft-deleted, so that its counts are exact.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumCoverageTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String COVERAGE = "/api/v1/continuum/coverage";

	private static final String PLATEAUS = "/api/v1/continuum/analysis/plateaus";

	private static final String STATUS = "ABB Governance Status";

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
	private ContinuumAnalysisStore store;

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

	private ContinuumFixture continuum;

	private TestSession kurt;

	private TestSession viewer;

	private TestSession portal;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession admin = principals.personWithIdpRole("metamodel-admin");
		this.kurt = principals.personWithIdpRole("enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.portal = principals.personWithIdpRole("portal-reader");
		this.continuum = new ContinuumFixture(this.api, this.jdbc, admin, this.kurt);
		this.continuum.importPackages();
		this.data = new AnalysisFixture(this.continuum, this.jdbc);
		this.data.reset();
	}

	// Requirement: Coverage of approved ABBs

	@Test
	void fiveApprovedAbbsTwoWithoutCoverageGiveTheGapRate40() {
		List<Integer> abbs = approved(5);
		int proposed = this.data.abb(AnalysisFixture.unique("Proposed"), "proposed");
		for (int i = 0; i < 3; i++) {
			this.data.connect("Conforms To", this.data.app(AnalysisFixture.unique("App")), abbs.get(i));
		}
		JsonNode result = coverage("");
		assertThat(result.path("approvedAbbCount").asInt()).isEqualTo(5);
		assertThat(result.path("uncoveredAbbCount").asInt()).isEqualTo(2);
		assertThat(result.path("gapRate").asDouble()).isEqualTo(40.0);
		assertThat(result.path("abbCount").asInt()).isEqualTo(6);
		assertThat(result.path("items")).hasSize(5);
		assertThat(result.path("items").valueStream().filter((row) -> !row.path("covered").asBoolean()).count())
			.isEqualTo(2);
		assertThat(result.path("scope").path("kind").asString()).isEqualTo("repository");
		assertThat(result.path("scope").path("id").isNull()).isTrue();
		assertThat(result.path("missingParts")).isEmpty();
		assertThat(names(result)).doesNotContain(this.name(proposed));
	}

	/** uncovered and approved ABBs, and the gap rate: one decimal, half up */
	@ParameterizedTest
	@CsvSource({ "2, 5, 40.0", "14, 52, 26.9", "1, 8, 12.5", "1, 3, 33.3", "2, 3, 66.7", "0, 4, 0.0", "4, 4, 100.0",
			"1, 1, 100.0" })
	void theGapRateIsRoundedHalfUpToOneDecimal(int uncovered, int approved, double rate) {
		List<Integer> abbs = approved(approved);
		for (int i = uncovered; i < approved; i++) {
			this.data.connect("Conforms To", this.data.app(AnalysisFixture.unique("App")), abbs.get(i));
		}
		JsonNode result = coverage("");
		assertThat(result.path("approvedAbbCount").asInt()).isEqualTo(approved);
		assertThat(result.path("uncoveredAbbCount").asInt()).isEqualTo(uncovered);
		assertThat(result.path("gapRate").asDouble()).isEqualTo(rate);
	}

	@Test
	void withoutAnApprovedAbbTheGapRateIsNullAndTheAbbCountCountsTheOthers() {
		this.data.abb(AnalysisFixture.unique("A"), "proposed");
		this.data.abb(AnalysisFixture.unique("B"), "deprecated");
		this.data.abb(AnalysisFixture.unique("C"), null);
		JsonNode result = coverage("");
		assertThat(result.path("abbCount").asInt()).isEqualTo(3);
		assertThat(result.path("approvedAbbCount").asInt()).isZero();
		assertThat(result.path("uncoveredAbbCount").asInt()).isZero();
		assertThat(result.path("gapRate").isNull()).isTrue();
		assertThat(result.path("items")).isEmpty();
	}

	@Test
	void withoutAnyAbbEverythingIsZero() {
		JsonNode result = coverage("");
		assertThat(result.path("abbCount").asInt()).isZero();
		assertThat(result.path("gapRate").isNull()).isTrue();
		assertThat(result.path("nextCursor").isNull()).isTrue();
	}

	@Test
	void directConformanceCoversWithTheCountsKeptApart() {
		int abb = approvedAbb("Identity Provider");
		this.data.connect("Conforms To", this.data.app("HR Portal"), abb);
		this.data.connect("Conforms To", this.data.app("CRM"), abb);
		JsonNode row = row(coverage(""), "Identity Provider");
		assertThat(row.path("covered").asBoolean()).isTrue();
		assertThat(row.path("conformingCount").asInt()).isEqualTo(2);
		assertThat(row.path("viaSbbCount").asInt()).isZero();
		assertThat(row.path("implementingSbbCount").asInt()).isZero();
		assertThat(row.path("level").path("value").asString()).isEqualTo("organization");
		assertThat(row.path("levelRestricted").asBoolean()).isFalse();
		assertThat(row.path("metatype").path("name").asString()).isEqualTo("Architecture Building Block");
	}

	@Test
	void anInstanceOfAnImplementingSbbCovers() {
		int abb = approvedAbb("Enterprise IAM");
		int sbb = this.data.sbb("Keycloak", "approved");
		this.data.connect("Implements", sbb, abb);
		this.data.connect("Instance Of", this.data.app("HR Portal"), sbb);
		JsonNode row = row(coverage(""), "Enterprise IAM");
		assertThat(row.path("covered").asBoolean()).isTrue();
		assertThat(row.path("conformingCount").asInt()).isZero();
		assertThat(row.path("viaSbbCount").asInt()).isOne();
		assertThat(names(row.path("implementingSbbs"))).containsExactly("Keycloak");
	}

	@Test
	void anSbbWithoutInstancesIsAGapWithOneImplementingSbb() {
		int abb = approvedAbb("Message Broker");
		this.data.connect("Implements", this.data.sbb("RabbitMQ", "approved"), abb);
		JsonNode row = row(coverage(""), "Message Broker");
		assertThat(row.path("covered").asBoolean()).isFalse();
		assertThat(row.path("implementingSbbCount").asInt()).isOne();
	}

	@Test
	void anEntityThatConformsAndIsAnInstanceOfTwoSbbsCountsOncePerCount() {
		int abb = approvedAbb("Enterprise IAM");
		int portal = this.data.app("HR Portal");
		this.data.connect("Conforms To", portal, abb);
		for (String sbb : List.of("Keycloak", "Okta")) {
			int product = this.data.sbb(sbb, "approved");
			this.data.connect("Implements", product, abb);
			this.data.connect("Instance Of", portal, product);
		}
		// a second connection of the same type does not count twice
		this.data.connect("Conforms To", portal, abb);
		JsonNode row = row(coverage(""), "Enterprise IAM");
		assertThat(row.path("conformingCount").asInt()).isOne();
		assertThat(row.path("viaSbbCount").asInt()).isOne();
		assertThat(row.path("implementingSbbCount").asInt()).isEqualTo(2);
	}

	@Test
	void anSbbThatConformsDirectlyCountsAsConformingEntityAndTheSbbStatusDoesNotMatter() {
		int abb = approvedAbb("Enterprise IAM");
		int prohibited = this.data.sbb("Old IAM", "prohibited");
		this.data.connect("Implements", prohibited, abb);
		this.data.connect("Instance Of", this.data.app("Legacy"), prohibited);
		int sbb = this.data.sbb("Conformer", "approved");
		this.data.connect("Conforms To", sbb, abb);
		JsonNode row = row(coverage(""), "Enterprise IAM");
		assertThat(row.path("conformingCount").asInt()).isOne();
		assertThat(row.path("viaSbbCount").asInt()).isOne();
	}

	@Test
	void onlyApprovedAbbsAreListed() {
		approvedAbb("Approved ABB");
		int proposed = this.data.abb("Event Mesh", "proposed");
		int deprecated = this.data.abb("Legacy ESB", "deprecated");
		this.data.connect("Conforms To", this.data.app("App"), proposed);
		this.data.connect("Conforms To", this.data.app("App 2"), deprecated);
		JsonNode result = coverage("");
		assertThat(names(result)).containsExactly("Approved ABB");
		assertThat(result.path("approvedAbbCount").asInt()).isOne();
		assertThat(result.path("abbCount").asInt()).isEqualTo(3);
	}

	/** what is deleted: the conforming entity, its connection, the implementing SBB, the instance-of connection, the instance */
	@ParameterizedTest
	@ValueSource(strings = { "conforming entity", "conforms-to connection", "sbb", "instance-of connection",
			"instance" })
	void deletedEntitiesAndConnectionsDoNotCount(String what) {
		int identity = approvedAbb("Identity Provider");
		int iam = approvedAbb("Enterprise IAM");
		int conformer = this.data.app("Conformer");
		int conforms = this.data.connect("Conforms To", conformer, identity);
		int sbb = this.data.sbb("Keycloak", "approved");
		this.data.connect("Implements", sbb, iam);
		int instance = this.data.app("Instance");
		int instanceOf = this.data.connect("Instance Of", instance, sbb);
		switch (what) {
			case "conforming entity" -> this.data.delete(conformer);
			case "conforms-to connection" -> this.data.delete(conforms);
			case "sbb" -> this.data.delete(sbb);
			case "instance-of connection" -> this.data.delete(instanceOf);
			default -> this.data.delete(instance);
		}
		JsonNode result = coverage("");
		boolean identityGap = what.startsWith("conform");
		assertThat(row(result, "Identity Provider").path("covered").asBoolean()).isEqualTo(!identityGap);
		assertThat(row(result, "Enterprise IAM").path("covered").asBoolean()).isEqualTo(identityGap);
		if ("sbb".equals(what)) {
			assertThat(row(result, "Enterprise IAM").path("implementingSbbCount").asInt()).isZero();
		}
	}

	@Test
	void subtypesOfTheAbbAndOfTheThreeConnectionTypesCount() {
		String certified = this.data.subtype("Conforms To", "Certified Conforms To");
		String realizes = this.data.subtype("Implements", "Realizes");
		String uses = this.data.subtype("Instance Of", "Runs As");
		String subAbb = this.data.elementSubtype("Architecture Building Block", "Technical ABB");
		int gateway = this.data.entityOfType(subAbb, "API Gateway");
		this.data.setEnum(gateway, "ABB Governance Status", "approved");
		int crm = this.data.app("CRM");
		this.data.connectAs(certified, crm, gateway);
		int identity = approvedAbb("Identity");
		int sbb = this.data.sbb("Keycloak", "approved");
		this.data.connectAs(realizes, sbb, identity);
		this.data.connectAs(uses, this.data.app("Portal"), sbb);
		JsonNode result = coverage("");
		assertThat(row(result, "API Gateway").path("conformingCount").asInt()).isOne();
		assertThat(row(result, "API Gateway").path("metatype").path("name").asString()).startsWith("Technical ABB");
		assertThat(row(result, "Identity").path("viaSbbCount").asInt()).isOne();
		assertThat(row(result, "Identity").path("implementingSbbCount").asInt()).isOne();
	}

	@Test
	void theConformanceOfARefiningAbbDoesNotCoverTheRefinedAbb() {
		int identity = approvedAbb("Identity Provider");
		int iam = approvedAbb("Enterprise IAM");
		this.data.connect("Refines", iam, identity);
		this.data.connect("Conforms To", this.data.app("HR Portal"), iam);
		JsonNode result = coverage("");
		assertThat(row(result, "Identity Provider").path("covered").asBoolean()).isFalse();
		assertThat(row(result, "Enterprise IAM").path("covered").asBoolean()).isTrue();
	}

	/** the part of the continuum model that is unset, what it empties, and the parts named as missing */
	@ParameterizedTest
	@CsvSource({ "abb_metatype_id, abb", "architecture_governance_status_property_id, architectureGovernanceStatus",
			"approved_status_value_id, approvedStatus" })
	void withoutAPartOfTheApprovalNoAbbIsApprovedAndThePartIsNamed(String column, String part) {
		int abb = approvedAbb("Covered by app");
		this.data.connect("Conforms To", this.data.app("App"), abb);
		String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			JsonNode result = coverage("");
			assertThat(result.path("items")).isEmpty();
			assertThat(result.path("gapRate").isNull()).isTrue();
			assertThat(result.path("approvedAbbCount").asInt()).isZero();
			assertThat(strings(result.path("missingParts"))).contains(part);
			assertThat(result.path("abbCount").asInt()).isEqualTo("abb".equals(part) ? 0 : 1);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
		}
	}

	/** the connection part that is unset and the count that becomes 0 */
	@ParameterizedTest
	@CsvSource({ "conforms_to_metatype_id, conformsTo, conforming", "implements_metatype_id, implements, implementing",
			"instance_of_metatype_id, instanceOf, via" })
	void withoutAConnectionPartItsCountIsZeroAndThePartIsNamed(String column, String part, String count) {
		int abb = approvedAbb("Counted");
		int sbb = this.data.sbb("Keycloak", "approved");
		this.data.connect("Implements", sbb, abb);
		this.data.connect("Instance Of", this.data.app("Instance"), sbb);
		this.data.connect("Conforms To", this.data.app("Conformer"), abb);
		String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			JsonNode result = coverage("");
			JsonNode row = row(result, "Counted");
			assertThat(strings(result.path("missingParts"))).containsExactly(part);
			switch (count) {
				case "conforming" -> assertThat(row.path("conformingCount").asInt()).isZero();
				case "implementing" -> {
					assertThat(row.path("implementingSbbCount").asInt()).isZero();
					assertThat(row.path("viaSbbCount").asInt()).isZero();
				}
				default -> assertThat(row.path("viaSbbCount").asInt()).isZero();
			}
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
		}
	}

	// Requirement: Coverage filters, sort and paging

	@Test
	void theFiltersCoveredAndUncoveredKeepTheSummary() {
		List<Integer> abbs = approved(4);
		this.data.connect("Conforms To", this.data.app("App"), abbs.get(0));
		JsonNode all = coverage("");
		JsonNode gaps = coverage("coverage=uncovered");
		JsonNode covered = coverage("coverage=covered");
		assertThat(gaps.path("items")).hasSize(3);
		assertThat(covered.path("items")).hasSize(1);
		for (JsonNode filtered : List.of(gaps, covered)) {
			assertThat(filtered.path("gapRate").asDouble()).isEqualTo(all.path("gapRate").asDouble()).isEqualTo(75.0);
			assertThat(filtered.path("approvedAbbCount").asInt()).isEqualTo(4);
			assertThat(filtered.path("uncoveredAbbCount").asInt()).isEqualTo(3);
		}
	}

	@Test
	void theNameFilterIgnoresCaseKeepsTheSummaryAndTheGapsFirstSortOrdersGapsCountsAndNames() {
		int low = approvedAbb("Zeta low");
		int high = approvedAbb("alpha high");
		int gapB = approvedAbb("Beta gap");
		int gapA = approvedAbb("alpha gap");
		this.data.connect("Conforms To", this.data.app("A1"), low);
		this.data.connect("Conforms To", this.data.app("A2"), high);
		this.data.connect("Conforms To", this.data.app("A3"), high);
		JsonNode byName = coverage("");
		assertThat(names(byName)).containsExactly("alpha gap", "alpha high", "Beta gap", "Zeta low");
		JsonNode gaps = coverage("sort=gaps");
		assertThat(names(gaps)).containsExactly("alpha gap", "Beta gap", "Zeta low", "alpha high");
		JsonNode filtered = coverage("q=ALPHA");
		assertThat(names(filtered)).containsExactly("alpha gap", "alpha high");
		assertThat(filtered.path("approvedAbbCount").asInt()).isEqualTo(4);
		assertThat(filtered.path("uncoveredAbbCount").asInt()).isEqualTo(2);
		assertThat(gapA + gapB).isPositive();
	}

	/** the length of the name part and the answer: 0 and 100 are valid, 101 is not */
	@ParameterizedTest
	@CsvSource({ "0, 200", "1, 200", "100, 200", "101, 400" })
	void theNameFilterHasAtMost100Characters(int length, int status) {
		MvcTestResult result = this.api.get(COVERAGE + "?q=" + "a".repeat(length), this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	/** the page size and the answer: 1 and 200 are valid, 0 and 201 are not */
	@ParameterizedTest
	@CsvSource({ "1, 200", "200, 200", "50, 200", "0, 400", "201, 400", "-1, 400" })
	void thePageSizeIsBetween1And200(int pageSize, int status) {
		approved(3);
		MvcTestResult result = this.api.get(COVERAGE + "?pageSize=" + pageSize, this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
		if (status == 200) {
			assertThat(Api.body(result).path("items").size()).isEqualTo(Math.min(pageSize, 3));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "coverage=partial", "sort=count", "plateauId=not-a-uuid", "solutionId=1" })
	void anInvalidParameterIsRejectedWith400(String parameter) {
		MvcTestResult result = this.api.get(COVERAGE + "?" + parameter, this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(400);
	}

	@Test
	void fiftyOneApprovedAbbsFillOnePageOf50AndALastPageOfOne() {
		approved(51);
		JsonNode first = coverage("pageSize=50");
		assertThat(first.path("items")).hasSize(50);
		assertThat(first.path("nextCursor").isNull()).isFalse();
		assertThat(first.path("approvedAbbCount").asInt()).isEqualTo(51);
		JsonNode second = coverage("pageSize=50&cursor=" + first.path("nextCursor").asString());
		assertThat(second.path("items")).hasSize(1);
		assertThat(second.path("nextCursor").isNull()).isTrue();
		List<String> all = new ArrayList<>(names(first));
		all.addAll(names(second));
		assertThat(all).doesNotHaveDuplicates().hasSize(51);
	}

	@Test
	void aCursorPagesTheGapsSortToo() {
		List<Integer> abbs = approved(5);
		this.data.connect("Conforms To", this.data.app("A"), abbs.get(0));
		this.data.connect("Conforms To", this.data.app("B"), abbs.get(1));
		List<String> seen = new ArrayList<>();
		String cursor = null;
		do {
			JsonNode page = coverage("sort=gaps&pageSize=2" + ((cursor != null) ? "&cursor=" + cursor : ""));
			seen.addAll(names(page));
			cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asString();
		}
		while (cursor != null);
		assertThat(seen).doesNotHaveDuplicates().hasSize(5);
		assertThat(seen.subList(0, 3)).containsExactlyInAnyOrderElementsOf(
				coverage("coverage=uncovered").path("items").valueStream().map((row) -> row.path("abb").path("name")
					.asString()).toList());
	}

	/** what changes between the query of the cursor and the query it is sent with */
	@ParameterizedTest
	@ValueSource(strings = { "sort=gaps", "q=a", "coverage=uncovered", "plateau" })
	void aCursorOfAnotherQueryIsRejectedWith400(String change) {
		approved(4);
		String cursor = coverage("pageSize=1").path("nextCursor").asString();
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		String other = "plateau".equals(change) ? "plateauId=" + plateau : change;
		MvcTestResult result = this.api.get(COVERAGE + "?pageSize=1&" + other + "&cursor=" + cursor, this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(400);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).contains("cursor");
	}

	/** the length of a cursor that is forged and the answer: 2000 is read and rejected as forged, 2001 is too long */
	@ParameterizedTest
	@CsvSource({ "2000", "2001", "10" })
	void aForgedOrOverlongCursorIsRejectedWith400(int length) {
		MvcTestResult result = this.api.get(COVERAGE + "?cursor=" + "A".repeat(length), this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(400);
	}

	// Requirement: Scope of the analysis

	@Test
	void aSolutionOfATargetPlateauThatRetiresTheOnlyConformingEntityLeavesAGapInThePlateauOnly() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("CRM Replacement"), "approved",
				this.data.baseline(), plateau);
		int platform = approvedAbb("CRM Platform");
		int legacy = this.data.app("Legacy CRM");
		this.data.connect("Conforms To", legacy, platform);
		this.data.retire(solution, legacy);
		assertThat(row(coverage("plateauId=" + plateau), "CRM Platform").path("covered").asBoolean()).isFalse();
		assertThat(row(coverage("solutionId=" + solution), "CRM Platform").path("covered").asBoolean()).isFalse();
		assertThat(row(coverage(""), "CRM Platform").path("covered").asBoolean()).isTrue();
		JsonNode scoped = coverage("plateauId=" + plateau);
		assertThat(scoped.path("scope").path("kind").asString()).isEqualTo("plateau");
		assertThat(scoped.path("scope").path("id").asString()).isEqualTo(plateau.toString());
	}

	@Test
	void aRetiredInstanceOfConnectionDoesNotCountInTheScopeOfItsSolution() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("IAM Cleanup"), "approved", this.data.baseline(),
				plateau);
		int abb = approvedAbb("Enterprise IAM");
		int sbb = this.data.sbb("Keycloak", "approved");
		this.data.connect("Implements", sbb, abb);
		int connection = this.data.connect("Instance Of", this.data.app("HR Portal"), sbb);
		this.data.retire(solution, connection);
		assertThat(row(coverage("solutionId=" + solution), "Enterprise IAM").path("viaSbbCount").asInt()).isZero();
		assertThat(row(coverage(""), "Enterprise IAM").path("viaSbbCount").asInt()).isOne();
	}

	@Test
	void aRetirementOfAPredecessorPlateauAppliesToAPlateauWithTheBasisPredecessor() {
		UUID first = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		UUID second = this.data.plateau(AnalysisFixture.unique("Target 2028"), "target", first, "predecessor");
		UUID solution = this.data.solution(AnalysisFixture.unique("Retire"), "approved", this.data.baseline(), first);
		int abb = approvedAbb("CRM Platform");
		int legacy = this.data.app("Legacy CRM");
		this.data.connect("Conforms To", legacy, abb);
		this.data.retire(solution, legacy);
		assertThat(row(coverage("plateauId=" + second), "CRM Platform").path("covered").asBoolean()).isFalse();
		// a plateau that starts from the catalog does not see the retirement of the other one
		UUID fresh = this.data.plateau(AnalysisFixture.unique("Target fresh"), "target", first, "catalog");
		assertThat(row(coverage("plateauId=" + fresh), "CRM Platform").path("covered").asBoolean()).isTrue();
	}

	@Test
	void anotherSolutionOfThePlateauDoesNotApplyInTheScopeOfASolution() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID replacement = this.data.solution(AnalysisFixture.unique("CRM Replacement"), "approved",
				this.data.baseline(), plateau);
		UUID extension = this.data.solution(AnalysisFixture.unique("ERP Extension"), "approved", this.data.baseline(),
				plateau);
		int abb = approvedAbb("CRM Platform");
		int legacy = this.data.app("Legacy CRM");
		this.data.connect("Conforms To", legacy, abb);
		this.data.retire(extension, legacy);
		assertThat(row(coverage("solutionId=" + replacement), "CRM Platform").path("covered").asBoolean()).isTrue();
		assertThat(row(coverage("solutionId=" + extension), "CRM Platform").path("covered").asBoolean()).isFalse();
		assertThat(row(coverage("plateauId=" + plateau), "CRM Platform").path("covered").asBoolean()).isFalse();
	}

	@Test
	void theBaselineAsScopeGivesTheCountsOfTheRepository() {
		approved(3);
		JsonNode repository = coverage("");
		JsonNode baseline = coverage("plateauId=" + this.data.baseline());
		assertThat(baseline.path("approvedAbbCount")).isEqualTo(repository.path("approvedAbbCount"));
		assertThat(baseline.path("items")).isEqualTo(repository.path("items"));
		assertThat(baseline.path("scope").path("kind").asString()).isEqualTo("plateau");
	}

	@Test
	void aPlannedApprovalCountsInTheScopeOfItsSolutionAndPlateauButNotInTheRepository() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("CRM Replacement"), "approved",
				this.data.baseline(), plateau);
		UUID other = this.data.solution(AnalysisFixture.unique("Other"), "approved", this.data.baseline(), plateau);
		int mesh = this.data.abb("Event Mesh", "proposed");
		int legacy = this.data.abb("Legacy ESB", "approved");
		this.data.modifyEnum(solution, mesh, STATUS, "approved");
		this.data.modifyEnum(solution, legacy, STATUS, "deprecated");
		for (String scope : List.of("solutionId=" + solution, "plateauId=" + plateau)) {
			JsonNode result = coverage(scope);
			assertThat(names(result)).as(scope).containsExactly("Event Mesh");
			assertThat(result.path("abbCount").asInt()).isEqualTo(2);
		}
		assertThat(names(coverage(""))).containsExactly("Legacy ESB");
		// the delta of the other solution of the plateau does not apply to this one
		assertThat(names(coverage("solutionId=" + other))).containsExactly("Legacy ESB");
	}

	@Test
	void aRemovedPlannedStatusCountsAsNone() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Solution"), "approved", this.data.baseline(),
				plateau);
		int abb = this.data.abb("Was approved", "approved");
		this.data.modifyEnum(solution, abb, STATUS, null);
		assertThat(names(coverage("solutionId=" + solution))).isEmpty();
		assertThat(names(coverage(""))).containsExactly("Was approved");
	}

	@Test
	void anAbbRetiredInThePlateauIsNotListedAndItsDetailIs404() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Retirement"), "approved", this.data.baseline(),
				plateau);
		int retired = approvedAbb("Retired ABB");
		approvedAbb("Kept ABB");
		this.data.retire(solution, retired);
		JsonNode result = coverage("plateauId=" + plateau);
		assertThat(names(result)).containsExactly("Kept ABB");
		assertThat(result.path("abbCount").asInt()).isOne();
		assertThat(Api.status(this.api.get(COVERAGE + "/" + retired + "?plateauId=" + plateau, this.kurt)))
			.isEqualTo(404);
		assertThat(Api.status(this.api.get(COVERAGE + "/" + retired, this.kurt))).isEqualTo(200);
	}

	@Test
	void aProposedEntityOfASolutionDoesNotCount() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Proposal"), "approved", this.data.baseline(),
				plateau);
		approvedAbb("Needs a conformer");
		this.jdbc.update("INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by) "
				+ "VALUES (?, ?, 'new', ?::uuid, 'Proposed ABB', ?)", UUID.randomUUID(), solution,
				this.continuum.metatype("Architecture Building Block"), this.data.person());
		JsonNode result = coverage("solutionId=" + solution);
		assertThat(result.path("abbCount").asInt()).isOne();
		assertThat(names(result)).containsExactly("Needs a conformer");
	}

	// Requirement: Coverage under read restrictions

	@Test
	void aStatusReadableThroughAnOverrideRoleOnlyIsNotListedNotCountedAndNotAudited() {
		approvedAbb("Open IAM");
		int secret = approvedAbb("Secret IAM");
		this.data.connect("Conforms To", this.data.app("Reader"), secret);
		this.data.restrict(STATUS);
		this.data.override("enterprise-architect", true);
		try {
			int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'");
			JsonNode result = coverage("");
			assertThat(result.path("items")).isEmpty();
			assertThat(result.path("approvedAbbCount").asInt()).isZero();
			assertThat(result.path("gapRate").isNull()).isTrue();
			assertThat(result.path("abbCount").asInt()).isEqualTo(2);
			assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'"))
				.isEqualTo(events);
		}
		finally {
			this.data.override("enterprise-architect", false);
			this.data.open(STATUS);
		}
	}

	@Test
	void aStatusRestrictedToARoleTheReaderLacksIsNotCounted() {
		approvedAbb("Secret IAM");
		this.data.restrict(STATUS);
		try {
			JsonNode result = coverage("");
			assertThat(result.path("approvedAbbCount").asInt()).isZero();
			assertThat(result.path("abbCount").asInt()).isOne();
		}
		finally {
			this.data.open(STATUS);
		}
	}

	@Test
	void aPlannedApprovalOfAStatusTheReaderMayNotReadIsNotCounted() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("CRM Replacement"), "approved",
				this.data.baseline(), plateau);
		int secret = this.data.abb("Secret IAM", "proposed");
		this.data.modifyEnum(solution, secret, STATUS, "approved");
		this.data.restrict(STATUS);
		try {
			JsonNode result = coverage("solutionId=" + solution);
			assertThat(result.path("items")).isEmpty();
			assertThat(result.path("abbCount").asInt()).isOne();
		}
		finally {
			this.data.open(STATUS);
		}
	}

	@Test
	void aRestrictedLevelIsLeftOutAndMarkedWithoutAudit() {
		approvedAbb("Identity Provider");
		this.data.restrict("Continuum Level");
		this.data.override("enterprise-architect", true);
		try {
			int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'");
			JsonNode row = row(coverage(""), "Identity Provider");
			assertThat(row.path("level").isNull()).isTrue();
			assertThat(row.path("levelRestricted").asBoolean()).isTrue();
			assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'"))
				.isEqualTo(events);
		}
		finally {
			this.data.override("enterprise-architect", false);
			this.data.open("Continuum Level");
		}
	}

	// Requirement: Coverage detail of an ABB

	@Test
	void theDetailListsTheImplementingSbbsTheConformingEntitiesAndTheInstancesWithTheirSbbs() {
		int abb = approvedAbb("Enterprise IAM");
		int keycloak = this.data.sbb("Keycloak", "approved");
		int okta = this.data.sbb("Okta", "prohibited");
		this.data.connect("Implements", keycloak, abb);
		this.data.connect("Implements", okta, abb);
		int hr = this.data.app("HR Portal");
		this.data.connect("Conforms To", hr, abb);
		int crm = this.data.app("CRM");
		this.data.connect("Instance Of", crm, keycloak);
		this.data.connect("Instance Of", this.data.app("ERP"), keycloak);
		JsonNode detail = this.api.ok(this.api.get(COVERAGE + "/" + abb, this.viewer));
		assertThat(detail.path("abb").path("name").asString()).isEqualTo("Enterprise IAM");
		assertThat(detail.path("approval").asString()).isEqualTo("approved");
		assertThat(detail.path("covered").asBoolean()).isTrue();
		assertThat(names(detail.path("implementingSbbs"))).containsExactly("Keycloak", "Okta");
		assertThat(detail.path("implementingSbbs").get(0).path("governanceStatus").asString()).isEqualTo("approved");
		assertThat(detail.path("implementingSbbs").get(0).path("instanceCount").asInt()).isEqualTo(2);
		assertThat(detail.path("implementingSbbs").get(1).path("governanceStatus").asString()).isEqualTo("prohibited");
		assertThat(detail.path("implementingSbbs").get(1).path("instanceCount").asInt()).isZero();
		assertThat(detail.path("implementingSbbCount").asInt()).isEqualTo(2);
		assertThat(names(detail.path("conformingEntities"))).containsExactly("HR Portal");
		assertThat(detail.path("conformingEntities").get(0).path("entityId").asInt()).isEqualTo(hr);
		assertThat(detail.path("conformingEntities").get(0).path("metatype").path("name").asString())
			.isEqualTo("Application Component");
		assertThat(names(detail.path("instances"))).containsExactly("CRM", "ERP");
		assertThat(names(detail.path("instances").get(0).path("via"))).containsExactly("Keycloak");
		assertThat(detail.path("viaSbbCount").asInt()).isEqualTo(2);
		assertThat(detail.path("conformingCount").asInt()).isOne();
	}

	@Test
	void theDetailNamesAtMostFiveSbbsOfAnInstanceAndCountsAllSix() {
		int abb = approvedAbb("Enterprise IAM");
		int instance = this.data.app("Instance");
		for (int i = 1; i <= 6; i++) {
			int sbb = this.data.sbb("SBB " + i, "approved");
			this.data.connect("Implements", sbb, abb);
			this.data.connect("Instance Of", instance, sbb);
		}
		JsonNode detail = this.api.ok(this.api.get(COVERAGE + "/" + abb, this.kurt));
		JsonNode entry = detail.path("instances").get(0);
		assertThat(entry.path("via")).hasSize(5);
		assertThat(entry.path("viaCount").asInt()).isEqualTo(6);
		assertThat(detail.path("implementingSbbCount").asInt()).isEqualTo(6);
		JsonNode row = row(coverage(""), "Enterprise IAM");
		assertThat(row.path("implementingSbbs")).hasSize(5);
		assertThat(row.path("implementingSbbCount").asInt()).isEqualTo(6);
	}

	/** the number of conforming entities, the number listed and the number answered */
	@ParameterizedTest
	@CsvSource({ "199, 199", "200, 200", "201, 200" })
	void aListOfTheDetailHasAtMost200EntriesAndAnswersTheNumber(int conforming, int listed) {
		int abb = approvedAbb("API Gateway");
		for (int i = 0; i < conforming; i++) {
			this.data.connect("Conforms To", this.data.app(String.format("Conformer %04d", i)), abb);
		}
		JsonNode detail = this.api.ok(this.api.get(COVERAGE + "/" + abb, this.kurt));
		assertThat(detail.path("conformingEntities")).hasSize(listed);
		assertThat(detail.path("conformingCount").asInt()).isEqualTo(conforming);
		assertThat(detail.path("conformingEntities").get(0).path("name").asString()).isEqualTo("Conformer 0000");
	}

	@Test
	void theDetailAnswersAnUnapprovedAbbWithItsApprovalAndTheCoverage() {
		int proposed = this.data.abb("Event Mesh", "proposed");
		this.data.connect("Conforms To", this.data.app("Orders"), proposed);
		int unset = this.data.abb("Unset status", null);
		JsonNode detail = this.api.ok(this.api.get(COVERAGE + "/" + proposed, this.kurt));
		assertThat(detail.path("approval").asString()).isEqualTo("not-approved");
		assertThat(detail.path("covered").asBoolean()).isTrue();
		assertThat(this.api.ok(this.api.get(COVERAGE + "/" + unset, this.kurt)).path("approval").asString())
			.isEqualTo("not-approved");
	}

	@Test
	void theApprovalIsUnknownWhileAPartIsUnsetOrTheStatusIsNotReadableAndAnSbbStatusIsMarkedRestricted() {
		int abb = approvedAbb("Secret IAM");
		int sbb = this.data.sbb("Keycloak", "approved");
		this.data.connect("Implements", sbb, abb);
		this.data.restrict(STATUS);
		this.data.restrict("SBB Governance Status");
		try {
			JsonNode detail = this.api.ok(this.api.get(COVERAGE + "/" + abb, this.kurt));
			assertThat(detail.path("approval").asString()).isEqualTo("unknown");
			JsonNode first = detail.path("implementingSbbs").get(0);
			assertThat(first.path("governanceStatus").isNull()).isTrue();
			assertThat(first.path("governanceStatusRestricted").asBoolean()).isTrue();
		}
		finally {
			this.data.open(STATUS);
			this.data.open("SBB Governance Status");
		}
		String saved = this.jdbc.queryForObject("SELECT approved_status_value_id::text FROM continuum_model",
				String.class);
		this.jdbc.update("UPDATE continuum_model SET approved_status_value_id = NULL");
		try {
			JsonNode detail = this.api.ok(this.api.get(COVERAGE + "/" + abb, this.kurt));
			assertThat(detail.path("approval").asString()).isEqualTo("unknown");
			assertThat(strings(detail.path("missingParts"))).containsExactly("approvedStatus");
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET approved_status_value_id = ?::uuid", saved);
		}
	}

	/** what is no active ABB */
	@ParameterizedTest
	@ValueSource(strings = { "sbb", "deleted", "unknown", "pattern" })
	void anEntityThatIsNoActiveAbbIsAnswered404(String what) {
		int id = switch (what) {
			case "sbb" -> this.data.sbb("Keycloak", "approved");
			case "deleted" -> {
				int abb = approvedAbb("Gone");
				this.data.delete(abb);
				yield abb;
			}
			case "pattern" -> this.data.entity("Architecture Pattern", "A pattern");
			default -> 99999999;
		};
		assertThat(Api.status(this.api.get(COVERAGE + "/" + id, this.kurt))).isEqualTo(404);
	}

	@Test
	void theDetailIsAnswered404WhileTheAbbPartIsUnset() {
		int abb = approvedAbb("Needs the part");
		String saved = this.jdbc.queryForObject("SELECT abb_metatype_id::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET abb_metatype_id = NULL");
		try {
			assertThat(Api.status(this.api.get(COVERAGE + "/" + abb, this.kurt))).isEqualTo(404);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET abb_metatype_id = ?::uuid", saved);
		}
	}

	/** the entity ID and the answer: 1 is looked up (404), 0 and -1 are rejected */
	@ParameterizedTest
	@CsvSource({ "1, 404", "0, 400", "-1, 400" })
	void theIdOfTheDetailIsAtLeast1(int id, int status) {
		MvcTestResult result = this.api.get(COVERAGE + "/" + id, this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	// Requirement: Access to the conformance analysis

	@Test
	void aReaderWithEntityReadOnlyReadsTheCoverageTheDetailAndThePlateaus() {
		int abb = approvedAbb("Readable");
		UUID target = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		this.data.plateau(AnalysisFixture.unique("Realized 2020"), "realized", null, null);
		assertThat(Api.status(this.api.get(COVERAGE, this.viewer))).isEqualTo(200);
		assertThat(Api.status(this.api.get(COVERAGE + "/" + abb, this.viewer))).isEqualTo(200);
		assertThat(Api.status(this.api.get(COVERAGE + "?plateauId=" + target, this.viewer))).isEqualTo(200);
		JsonNode plateaus = this.api.ok(this.api.get(PLATEAUS, this.viewer)).path("items");
		assertThat(plateaus.valueStream().map((p) -> p.path("status").asString()).toList())
			.contains("baseline", "target").doesNotContain("realized");
		assertThat(plateaus.valueStream().filter((p) -> p.path("id").asString().equals(target.toString())).count())
			.isOne();
		assertThat(plateaus.valueStream().map((p) -> p.path("name").asString()).toList())
			.noneMatch((name) -> name.startsWith("Realized 2020"));
	}

	@Test
	void aReaderWithoutEntityReadIsRejectedWith403() {
		int abb = approvedAbb("Hidden");
		for (String path : List.of(COVERAGE, COVERAGE + "/" + abb, PLATEAUS, "/api/v1/continuum/drift")) {
			assertThat(Api.status(this.api.get(path, this.portal))).as(path).isEqualTo(403);
		}
	}

	@Test
	void theAnalysisReadsOnlyAndWritesNoAuditEvent() {
		int abb = approvedAbb("Read only");
		this.data.connect("Conforms To", this.data.app("Reader"), abb);
		int entities = count("SELECT count(*) FROM entities");
		int connections = count("SELECT count(*) FROM entity_connections");
		int audits = count("SELECT count(*) FROM audit.events");
		coverage("");
		this.api.ok(this.api.get(COVERAGE + "/" + abb, this.kurt));
		this.api.ok(this.api.get(PLATEAUS, this.kurt));
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(count("SELECT count(*) FROM entity_connections")).isEqualTo(connections);
		assertThat(count("SELECT count(*) FROM audit.events")).isEqualTo(audits);
	}

	// Query budget (design D6)

	/** the number of approved ABBs and the page size */
	@ParameterizedTest
	@CsvSource({ "5, 1", "5, 200", "500, 1", "500, 200" })
	void theNumberOfAnalysisStatementsDoesNotDependOnTheNumberOfAbbsOrThePageSize(int abbs, int pageSize) {
		List<Integer> created = approved(abbs);
		for (int i = 0; i < Math.min(abbs, 20); i++) {
			this.data.connect("Conforms To", this.data.app(AnalysisFixture.unique("App")), created.get(i));
		}
		Mockito.clearInvocations(this.store);
		JsonNode result = coverage("pageSize=" + pageSize);
		assertThat(result.path("items").size()).isEqualTo(Math.min(abbs, pageSize));
		int list = Mockito.mockingDetails(this.store).getInvocations().size();
		assertThat(list).isLessThanOrEqualTo(4);
		Mockito.clearInvocations(this.store);
		this.api.ok(this.api.get(COVERAGE + "/" + created.get(0), this.kurt));
		assertThat(Mockito.mockingDetails(this.store).getInvocations().size()).isLessThanOrEqualTo(5);
	}

	// helpers

	private JsonNode coverage(String query) {
		return this.api.ok(this.api.get(COVERAGE + (query.isEmpty() ? "" : "?" + query), this.kurt));
	}

	private int approvedAbb(String name) {
		return this.data.abb(name, "approved");
	}

	private List<Integer> approved(int count) {
		List<Integer> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			ids.add(approvedAbb(String.format("Approved %03d %s", i, AnalysisFixture.unique("ABB"))));
		}
		return ids;
	}

	private String name(int entity) {
		return this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, entity);
	}

	private static JsonNode row(JsonNode result, String name) {
		return result.path("items")
			.valueStream()
			.filter((row) -> name.equals(row.path("abb").path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no row " + name + " in " + result));
	}

	/** The names of the ABBs of a coverage page, or of a list of references. */
	private static List<String> names(JsonNode node) {
		JsonNode list = node.has("items") ? node.path("items") : node;
		return list.valueStream()
			.map((entry) -> entry.has("abb") ? entry.path("abb").path("name").asString() : entry.path("name").asString())
			.toList();
	}

	private static List<String> strings(JsonNode array) {
		return array.valueStream().map(JsonNode::asString).toList();
	}

	private int count(String sql) {
		return this.jdbc.queryForObject(sql, Integer.class);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-coverage").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
