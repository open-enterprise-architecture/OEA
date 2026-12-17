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
 * Spec continuum/standards-drift (requirements "Entities using prohibited or deprecated products", "Drift filters,
 * scope and paging", "Drift under read restrictions") at API level (us-118-abb-coverage D4, D6, D7, D11). Own database;
 * every test starts with the ABBs and SBBs of the others soft-deleted, so that its counts are exact.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumDriftTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String DRIFT = "/api/v1/continuum/drift";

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
	private ContinuumAnalysisStore store;

	@Autowired
	private io.oea.core.continuum.ContinuumStore continuumStore;

	private ContinuumFixture continuum;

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
		this.data.resetTrm();
	}

	// Requirement: Entities using prohibited or deprecated products

	@Test
	void entitiesThatAreInstancesOfAProhibitedSbbAreListedWithTheProductAndCounted() {
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		for (String name : List.of("HR Portal", "Payroll", "Intranet")) {
			this.data.connect("Instance Of", this.data.app(name), oracle);
		}
		JsonNode drift = drift("status=prohibited");
		assertThat(names(drift)).containsExactly("HR Portal", "Intranet", "Payroll");
		assertThat(drift.path("prohibitedEntityCount").asInt()).isEqualTo(3);
		assertThat(drift.path("deprecatedEntityCount").asInt()).isZero();
		JsonNode entry = drift.path("items").get(0);
		assertThat(entry.path("products")).hasSize(1);
		assertThat(entry.path("products").get(0).path("name").asString()).isEqualTo("Oracle 11g");
		assertThat(entry.path("products").get(0).path("status").asString()).isEqualTo("prohibited");
		assertThat(entry.path("products").get(0).path("entityId").asInt()).isEqualTo(oracle);
		assertThat(entry.path("productCount").asInt()).isOne();
		assertThat(entry.path("metatype").path("name").asString()).isEqualTo("Application Component");
		assertThat(drift.path("scope").path("kind").asString()).isEqualTo("repository");
		assertThat(drift.path("missingParts")).isEmpty();
	}

	@Test
	void anInstanceOfADeprecatedSbbIsListedAndCountedAsDeprecated() {
		this.data.connect("Instance Of", this.data.app("CRM"), this.data.sbb("Java 8", "deprecated"));
		JsonNode drift = drift("");
		assertThat(names(drift)).containsExactly("CRM");
		assertThat(drift.path("deprecatedEntityCount").asInt()).isOne();
		assertThat(drift.path("prohibitedEntityCount").asInt()).isZero();
		assertThat(drift.path("items").get(0).path("products").get(0).path("status").asString())
			.isEqualTo("deprecated");
	}

	@Test
	void anEntityWithBothStatusesIsListedOnceProhibitedFirstAndCountedInBoth() {
		int portal = this.data.app("HR Portal");
		this.data.connect("Instance Of", portal, this.data.sbb("Java 8", "deprecated"));
		this.data.connect("Instance Of", portal, this.data.sbb("Oracle 11g", "prohibited"));
		this.data.connect("Instance Of", portal, this.data.sbb("PostgreSQL", "approved"));
		JsonNode drift = drift("");
		assertThat(drift.path("items")).hasSize(1);
		JsonNode entry = drift.path("items").get(0);
		assertThat(entry.path("products").valueStream().map((p) -> p.path("name").asString()).toList())
			.containsExactly("Oracle 11g", "Java 8");
		assertThat(entry.path("productCount").asInt()).isEqualTo(2);
		assertThat(drift.path("prohibitedEntityCount").asInt()).isOne();
		assertThat(drift.path("deprecatedEntityCount").asInt()).isOne();
		// the status filter lists only the products of the status and keeps both counts
		JsonNode deprecated = drift("status=deprecated");
		assertThat(deprecated.path("items").get(0).path("products")).hasSize(1);
		assertThat(deprecated.path("items").get(0).path("productCount").asInt()).isOne();
		assertThat(deprecated.path("prohibitedEntityCount").asInt()).isOne();
		assertThat(deprecated.path("deprecatedEntityCount").asInt()).isOne();
	}

	@Test
	void anApprovedProductIsNoDriftAndTwoConnectionsToOneProductCountOnce() {
		int postgresql = this.data.sbb("PostgreSQL", "approved");
		this.data.connect("Instance Of", this.data.app("CRM"), postgresql);
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		int payroll = this.data.app("Payroll");
		this.data.connect("Instance Of", payroll, oracle);
		this.data.connect("Instance Of", payroll, oracle);
		JsonNode drift = drift("");
		assertThat(names(drift)).containsExactly("Payroll");
		assertThat(drift.path("items").get(0).path("productCount").asInt()).isOne();
	}

	/** the number of products of an entity, the number listed and the number answered */
	@ParameterizedTest
	@CsvSource({ "19, 19", "20, 20", "21, 20" })
	void anEntityListsAtMost20ProductsAndAnswersTheirNumber(int products, int listed) {
		int entity = this.data.app("Many products");
		for (int i = 0; i < products; i++) {
			this.data.connect("Instance Of", entity, this.data.sbb(String.format("Product %02d", i), "prohibited"));
		}
		JsonNode entry = drift("").path("items").get(0);
		assertThat(entry.path("products")).hasSize(listed);
		assertThat(entry.path("productCount").asInt()).isEqualTo(products);
		assertThat(entry.path("products").get(0).path("name").asString()).isEqualTo("Product 00");
	}

	/** what is deleted: the connection, the product, the entity that uses it */
	@ParameterizedTest
	@ValueSource(strings = { "connection", "product", "entity" })
	void deletedConnectionsProductsAndEntitiesDoNotCount(String what) {
		int product = this.data.sbb("Oracle 11g", "prohibited");
		int entity = this.data.app("Payroll");
		int connection = this.data.connect("Instance Of", entity, product);
		switch (what) {
			case "connection" -> this.data.delete(connection);
			case "product" -> this.data.delete(product);
			default -> this.data.delete(entity);
		}
		JsonNode drift = drift("");
		assertThat(drift.path("items")).isEmpty();
		assertThat(drift.path("prohibitedEntityCount").asInt()).isZero();
	}

	@Test
	void aSubtypeOfInstanceOfCounts() {
		String subtype = this.data.subtype("Instance Of", "Runs On");
		this.data.connectAs(subtype, this.data.app("Runner"), this.data.sbb("Oracle 11g", "prohibited"));
		assertThat(names(drift(""))).containsExactly("Runner");
	}

	@Test
	void withoutTheDeprecatedValueOnlyProhibitedProductsAreListedAndThePartIsNamed() {
		this.data.connect("Instance Of", this.data.app("CRM"), this.data.sbb("Java 8", "deprecated"));
		this.data.connect("Instance Of", this.data.app("Payroll"), this.data.sbb("Oracle 11g", "prohibited"));
		String saved = this.jdbc.queryForObject("SELECT deprecated_status_value_id::text FROM continuum_model",
				String.class);
		this.jdbc.update("UPDATE continuum_model SET deprecated_status_value_id = NULL");
		try {
			JsonNode drift = drift("");
			assertThat(names(drift)).containsExactly("Payroll");
			assertThat(drift.path("deprecatedEntityCount").asInt()).isZero();
			assertThat(drift.path("prohibitedEntityCount").asInt()).isOne();
			assertThat(strings(drift.path("missingParts"))).containsExactly("deprecatedStatus");
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET deprecated_status_value_id = ?::uuid", saved);
		}
	}

	/** the part that is unset and the parts named as missing */
	@ParameterizedTest
	@CsvSource({ "instance_of_metatype_id, instanceOf", "governance_status_property_id, governanceStatus" })
	void withoutAnEssentialPartTheDriftIsEmptyAndThePartIsNamed(String column, String part) {
		this.data.connect("Instance Of", this.data.app("Payroll"), this.data.sbb("Oracle 11g", "prohibited"));
		String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			JsonNode drift = drift("");
			assertThat(drift.path("items")).isEmpty();
			assertThat(drift.path("prohibitedEntityCount").asInt()).isZero();
			assertThat(strings(drift.path("missingParts"))).contains(part);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
		}
	}

	// Requirement: Drift filters, scope and paging

	@Test
	void theStatusFilterListsOnlyItsProductsAndAnUnknownStatusIsRejected() {
		this.data.connect("Instance Of", this.data.app("CRM"), this.data.sbb("Java 8", "deprecated"));
		this.data.connect("Instance Of", this.data.app("Payroll"), this.data.sbb("Oracle 11g", "prohibited"));
		JsonNode deprecated = drift("status=deprecated");
		assertThat(names(deprecated)).containsExactly("CRM");
		assertThat(deprecated.path("prohibitedEntityCount").asInt()).isOne();
		assertThat(names(drift("status=prohibited"))).containsExactly("Payroll");
		MvcTestResult result = this.api.get(DRIFT + "?status=obsolete", this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(400);
	}

	/** the length of the name part and the answer: 0 and 100 are valid, 101 is not */
	@ParameterizedTest
	@CsvSource({ "0, 200", "100, 200", "101, 400" })
	void theNameFilterHasAtMost100Characters(int length, int status) {
		assertThat(Api.status(this.api.get(DRIFT + "?q=" + "a".repeat(length), this.kurt))).isEqualTo(status);
	}

	@Test
	void theNameFilterIgnoresCaseAndKeepsTheCounts() {
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		this.data.connect("Instance Of", this.data.app("HR Portal"), oracle);
		this.data.connect("Instance Of", this.data.app("Payroll"), oracle);
		JsonNode drift = drift("q=PAY");
		assertThat(names(drift)).containsExactly("Payroll");
		assertThat(drift.path("prohibitedEntityCount").asInt()).isEqualTo(2);
	}

	/** the page size and the answer: 1 and 200 are valid, 0 and 201 are not */
	@ParameterizedTest
	@CsvSource({ "1, 200", "200, 200", "0, 400", "201, 400" })
	void thePageSizeIsBetween1And200(int pageSize, int status) {
		MvcTestResult result = this.api.get(DRIFT + "?pageSize=" + pageSize, this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	@Test
	void fiftyOneEntitiesFillOnePageOf50AndALastPageOfOne() {
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		for (int i = 0; i < 51; i++) {
			this.data.connect("Instance Of", this.data.app(String.format("Entity %02d", i)), oracle);
		}
		JsonNode first = drift("pageSize=50");
		assertThat(first.path("items")).hasSize(50);
		assertThat(first.path("prohibitedEntityCount").asInt()).isEqualTo(51);
		JsonNode second = drift("pageSize=50&cursor=" + first.path("nextCursor").asString());
		assertThat(second.path("items")).hasSize(1);
		assertThat(second.path("nextCursor").isNull()).isTrue();
		List<String> all = new ArrayList<>(names(first));
		all.addAll(names(second));
		assertThat(all).doesNotHaveDuplicates().isSorted();
	}

	@ParameterizedTest
	@ValueSource(strings = { "status=deprecated", "q=a" })
	void aCursorOfAnotherQueryIsRejectedWith400(String change) {
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		for (int i = 0; i < 3; i++) {
			this.data.connect("Instance Of", this.data.app("Entity " + i), oracle);
		}
		String cursor = drift("pageSize=1&status=prohibited&q=e").path("nextCursor").asString();
		MvcTestResult result = this.api.get(DRIFT + "?pageSize=1&" + change + "&cursor=" + cursor, this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(400);
		MvcTestResult forged = this.api.get(DRIFT + "?cursor=" + "A".repeat(2001), this.kurt);
		assertThat(Api.status(forged)).isEqualTo(400);
	}

	@Test
	void aConnectionRetiredInATargetPlateauIsNoDriftThereButIsInTheRepository() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Oracle Exit"), "approved", this.data.baseline(),
				plateau);
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		int connection = this.data.connect("Instance Of", this.data.app("HR Portal"), oracle);
		this.data.connect("Instance Of", this.data.app("Payroll"), oracle);
		this.data.retire(solution, connection);
		for (String scope : List.of("plateauId=" + plateau, "solutionId=" + solution)) {
			JsonNode drift = drift(scope);
			assertThat(names(drift)).as(scope).containsExactly("Payroll");
			assertThat(drift.path("prohibitedEntityCount").asInt()).isOne();
		}
		assertThat(names(drift(""))).containsExactly("HR Portal", "Payroll");
	}

	@Test
	void aPlannedProhibitionIsDriftInTheScopeOnly() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("DB Standards"), "approved", this.data.baseline(),
				plateau);
		UUID other = this.data.solution(AnalysisFixture.unique("Other"), "approved", this.data.baseline(), plateau);
		int mysql = this.data.sbb("MySQL 5", "approved");
		this.data.connect("Instance Of", this.data.app("CRM"), mysql);
		this.data.modifyEnum(solution, mysql, STATUS, "prohibited");
		for (String scope : List.of("plateauId=" + plateau, "solutionId=" + solution)) {
			JsonNode drift = drift(scope);
			assertThat(names(drift)).as(scope).containsExactly("CRM");
			assertThat(drift.path("items").get(0).path("products").get(0).path("status").asString())
				.isEqualTo("prohibited");
		}
		assertThat(names(drift(""))).isEmpty();
		assertThat(names(drift("solutionId=" + other))).isEmpty();
	}

	@Test
	void aPlannedApprovalOfAProhibitedProductRemovesTheDriftInTheScope() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Rehabilitate"), "approved", this.data.baseline(),
				plateau);
		int oracle = this.data.sbb("Oracle 11g", "prohibited");
		this.data.connect("Instance Of", this.data.app("Payroll"), oracle);
		this.data.modifyEnum(solution, oracle, STATUS, "approved");
		assertThat(names(drift("solutionId=" + solution))).isEmpty();
		assertThat(drift("plateauId=" + plateau).path("prohibitedEntityCount").asInt()).isZero();
		assertThat(names(drift(""))).containsExactly("Payroll");
	}

	@Test
	void aPlannedStatusTheReaderMayNotReadIsNotCounted() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Hidden"), "approved", this.data.baseline(), plateau);
		int mysql = this.data.sbb("MySQL 5", "approved");
		this.data.connect("Instance Of", this.data.app("CRM"), mysql);
		this.data.modifyEnum(solution, mysql, STATUS, "prohibited");
		this.data.restrict(STATUS);
		try {
			assertThat(names(drift("solutionId=" + solution))).isEmpty();
		}
		finally {
			this.data.open(STATUS);
		}
	}


	// Requirement: TRM deviation and classified entities without product (us-120-technology-diversity D3)

	/** the standing of the SBB of the entity in the category and whether it is a TRM deviation */
	@ParameterizedTest
	@CsvSource({ "unlisted, true", "deprecated, true", "preferred, false", "accepted, false" })
	void anEntityDeviatesWhenItsSbbIsNeitherPreferredNorAccepted(String standing, boolean deviates) {
		int category = this.data.category("Database Management", null);
		int other = this.data.sbb("PostgreSQL 17", "approved");
		int used = "preferred".equals(standing) ? other : this.data.sbb("Used", "approved");
		this.data.connect("Preferred Standard", category, other);
		switch (standing) {
			case "accepted" -> this.data.connect("Accepted Alternative", category, used);
			case "deprecated" -> this.data.connect("Deprecated Option", category, used);
			default -> {
			}
		}
		int app = this.data.app("HR Portal");
		this.data.classify(app, category);
		this.data.connect("Instance Of", app, used);
		JsonNode drift = drift("status=trm-deviation");
		assertThat(names(drift)).isEqualTo(deviates ? List.of("HR Portal") : List.of());
		assertThat(drift.path("trmDeviationEntityCount").asInt()).isEqualTo(deviates ? 1 : 0);
		if (deviates) {
			JsonNode entry = drift.path("items").get(0);
			assertThat(entry.path("trmCategories").get(0).path("name").asString()).isEqualTo("Database Management");
			assertThat(entry.path("trmCategoryCount").asInt()).isOne();
			assertThat(entry.path("products")).isEmpty();
		}
	}

	@Test
	void aCategoryWithoutPreferredStandardAndAcceptedAlternativeProducesNoDeviation() {
		int category = this.data.category("Messaging", null);
		int app = this.data.app("Order Service");
		this.data.classify(app, category);
		this.data.connect("Instance Of", app, this.data.sbb("ActiveMQ 5", "approved"));
		assertThat(names(drift("status=trm-deviation"))).isEmpty();
		this.data.connect("Deprecated Option", category, this.data.sbb("Old", "approved"));
		assertThat(names(drift("status=trm-deviation"))).isEmpty();
		assertThat(drift("").path("trmDeviationEntityCount").asInt()).isZero();
	}

	@Test
	void aClassifiedEntityWithoutProductIsListedWithItsCategoriesAndDeletedThingsDoNotCount() {
		int category = this.data.category("Database Management", null);
		int postgresql = this.data.sbb("PostgreSQL 17", "approved");
		int billing = this.data.app("Billing");
		this.data.classify(billing, category);
		int connection = this.data.connect("Instance Of", billing, postgresql);
		assertThat(names(drift("status=classified-without-product"))).isEmpty();
		this.data.delete(connection);
		int declassified = this.data.app("Declassified");
		int classification = this.data.classify(declassified, category);
		this.data.delete(classification);
		this.data.app("Unclassified");
		JsonNode drift = drift("status=classified-without-product");
		assertThat(names(drift)).containsExactly("Billing");
		assertThat(drift.path("classifiedWithoutProductEntityCount").asInt()).isOne();
		assertThat(drift.path("items").get(0).path("trmCategories").get(0).path("name").asString())
			.isEqualTo("Database Management");
	}

	@Test
	void buildingBlocksAndCategoriesAreNotClassifiedEntitiesWithoutProduct() {
		int category = this.data.category("Messaging", null);
		this.data.classify(this.data.abb("Messaging ABB", "approved"), category);
		this.data.classify(this.data.sbb("RabbitMQ", "approved"), category);
		assertThat(drift("").path("classifiedWithoutProductEntityCount").asInt()).isZero();
	}

	@Test
	void anEntityOfSeveralKindsIsListedOnceWithItsProductsAndCategoriesAndCountedPerKind() {
		int category = this.data.category("Database Management", null);
		this.data.connect("Preferred Standard", category, this.data.sbb("PostgreSQL 17", "approved"));
		int portal = this.data.app("HR Portal");
		this.data.classify(portal, category);
		this.data.connect("Instance Of", portal, this.data.sbb("Oracle 11g", "prohibited"));
		JsonNode drift = drift("");
		assertThat(names(drift)).containsExactly("HR Portal");
		JsonNode entry = drift.path("items").get(0);
		assertThat(entry.path("products").get(0).path("name").asString()).isEqualTo("Oracle 11g");
		assertThat(entry.path("trmCategories").get(0).path("name").asString()).isEqualTo("Database Management");
		assertThat(drift.path("prohibitedEntityCount").asInt()).isOne();
		assertThat(drift.path("trmDeviationEntityCount").asInt()).isOne();
		assertThat(drift.path("classifiedWithoutProductEntityCount").asInt()).isZero();
		// with a deviation status the products are all prohibited and deprecated ones
		assertThat(drift("status=trm-deviation").path("items").get(0).path("products")).hasSize(1);
		assertThat(names(drift("status=deprecated"))).isEmpty();
	}

	/** the categories an entity deviates in, the number listed and the number answered */
	@ParameterizedTest
	@CsvSource({ "20, 20", "21, 20" })
	void anEntityListsAtMost20CategoriesAndAnswersTheirNumber(int categories, int listed) {
		int app = this.data.app("Many categories");
		int used = this.data.sbb("Used", "approved");
		int standard = this.data.sbb("Standard", "approved");
		this.data.connect("Instance Of", app, used);
		for (int i = 0; i < categories; i++) {
			int category = this.data.category(String.format("Category %02d", i), null);
			this.data.connect("Preferred Standard", category, standard);
			this.data.classify(app, category);
		}
		JsonNode entry = drift("status=trm-deviation").path("items").get(0);
		assertThat(entry.path("trmCategories")).hasSize(listed);
		assertThat(entry.path("trmCategoryCount").asInt()).isEqualTo(categories);
		assertThat(entry.path("trmCategories").get(0).path("name").asString()).isEqualTo("Category 00");
	}

	@Test
	void aDeviationWithARetiredInstanceOfConnectionIsNoDeviationInThePlateauButIsInTheRepository() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Mongo Exit"), "approved", this.data.baseline(),
				plateau);
		int category = this.data.category("Database Management", null);
		this.data.connect("Preferred Standard", category, this.data.sbb("PostgreSQL 17", "approved"));
		int portal = this.data.app("HR Portal");
		this.data.classify(portal, category);
		int connection = this.data.connect("Instance Of", portal, this.data.sbb("MongoDB 7", "approved"));
		this.data.retire(solution, connection);
		assertThat(names(drift("status=trm-deviation&plateauId=" + plateau))).isEmpty();
		assertThat(names(drift("status=trm-deviation&solutionId=" + solution))).isEmpty();
		assertThat(names(drift("status=trm-deviation"))).containsExactly("HR Portal");
		// the entity has no product left in the scope
		JsonNode without = drift("status=classified-without-product&plateauId=" + plateau);
		assertThat(names(without)).containsExactly("HR Portal");
	}

	@Test
	void withoutTheTrmPartsTheNewCountsAreZeroAndTheProhibitedEntitiesAreStillListed() {
		int category = this.data.category("Database Management", null);
		this.data.connect("Preferred Standard", category, this.data.sbb("PostgreSQL 17", "approved"));
		int portal = this.data.app("HR Portal");
		this.data.classify(portal, category);
		this.data.connect("Instance Of", portal, this.data.sbb("Oracle 11g", "prohibited"));
		String saved = this.jdbc.queryForObject("SELECT trm_category_metatype_id::text FROM continuum_model",
				String.class);
		this.jdbc.update("UPDATE continuum_model SET trm_category_metatype_id = NULL");
		try {
			JsonNode drift = drift("");
			assertThat(drift.path("trmDeviationEntityCount").asInt()).isZero();
			assertThat(drift.path("classifiedWithoutProductEntityCount").asInt()).isZero();
			assertThat(strings(drift.path("missingParts"))).containsExactly("trmCategory");
			assertThat(names(drift)).containsExactly("HR Portal");
			assertThat(drift.path("prohibitedEntityCount").asInt()).isOne();
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET trm_category_metatype_id = ?::uuid", saved);
		}
	}

	@Test
	void withoutThePreferredAndAcceptedPartsThereIsNoDeviation() {
		int category = this.data.category("Database Management", null);
		this.data.connect("Preferred Standard", category, this.data.sbb("PostgreSQL 17", "approved"));
		int portal = this.data.app("HR Portal");
		this.data.classify(portal, category);
		this.data.connect("Instance Of", portal, this.data.sbb("MongoDB 7", "approved"));
		String preferred = this.jdbc.queryForObject("SELECT preferred_standard_metatype_id::text FROM continuum_model",
				String.class);
		String accepted = this.jdbc.queryForObject("SELECT accepted_alternative_metatype_id::text FROM continuum_model",
				String.class);
		this.jdbc.update("UPDATE continuum_model SET preferred_standard_metatype_id = NULL");
		try {
			// the preferred standard is no standard of the model any more: the category has none
			assertThat(names(drift("status=trm-deviation"))).isEmpty();
			this.jdbc.update("UPDATE continuum_model SET accepted_alternative_metatype_id = NULL");
			JsonNode drift = drift("");
			assertThat(drift.path("trmDeviationEntityCount").asInt()).isZero();
			assertThat(strings(drift.path("missingParts"))).contains("preferredStandard", "acceptedAlternative");
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET preferred_standard_metatype_id = ?::uuid, "
					+ "accepted_alternative_metatype_id = ?::uuid", preferred, accepted);
		}
	}

	@Test
	void withoutTheGovernanceStatusTheTrmKindsAreStillListed() {
		int category = this.data.category("Database Management", null);
		this.data.connect("Preferred Standard", category, this.data.sbb("PostgreSQL 17", "approved"));
		int portal = this.data.app("HR Portal");
		this.data.classify(portal, category);
		this.data.connect("Instance Of", portal, this.data.sbb("Oracle 11g", "prohibited"));
		String saved = this.jdbc.queryForObject("SELECT governance_status_property_id::text FROM continuum_model",
				String.class);
		this.jdbc.update("UPDATE continuum_model SET governance_status_property_id = NULL");
		try {
			JsonNode drift = drift("");
			assertThat(drift.path("prohibitedEntityCount").asInt()).isZero();
			assertThat(drift.path("deprecatedEntityCount").asInt()).isZero();
			assertThat(drift.path("trmDeviationEntityCount").asInt()).isOne();
			assertThat(names(drift)).containsExactly("HR Portal");
			assertThat(strings(drift.path("missingParts"))).contains("governanceStatus");
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET governance_status_property_id = ?::uuid", saved);
		}
	}

	/** the status filter value and the answer */
	@ParameterizedTest
	@CsvSource({ "prohibited, 200", "deprecated, 200", "trm-deviation, 200", "classified-without-product, 200",
			"unclassified-product, 400" })
	void theStatusFilterHasTheFourKinds(String status, int answer) {
		assertThat(Api.status(this.api.get(DRIFT + "?status=" + status, this.kurt))).isEqualTo(answer);
	}

	@Test
	void theDeviationOfTheAnalysisIsTheDeviationOfTheEntityDetailsForTheWholeRepository() {
		UUID classified = UUID.fromString(this.continuum.metatype("Classified In"));
		UUID instanceOf = UUID.fromString(this.continuum.metatype("Instance Of"));
		List<UUID> standards = List.of(UUID.fromString(this.continuum.metatype("Preferred Standard")),
				UUID.fromString(this.continuum.metatype("Accepted Alternative")));
		int database = this.data.category("Database Management", null);
		int messaging = this.data.category("Messaging", null);
		this.data.connect("Preferred Standard", database, this.data.sbb("PostgreSQL 17", "approved"));
		this.data.connect("Accepted Alternative", messaging, this.data.sbb("RabbitMQ", "approved"));
		int mongo = this.data.sbb("MongoDB 7", "approved");
		int deleted = this.data.connect("Instance Of", this.data.app("Deleted use"), mongo);
		List<Integer> entities = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			int app = this.data.app("App " + i);
			entities.add(app);
			this.data.classify(app, (i % 2 == 0) ? database : messaging);
			if (i % 3 != 0) {
				this.data.connect("Instance Of", app, (i % 4 == 0) ? mongo : this.data.sbb("Product " + i, "approved"));
			}
		}
		this.data.delete(deleted);
		List<String> inAnalysis = this.store.trmDeviations(List.of(classified), List.of(instanceOf), standards,
				List.of())
			.stream()
			.map((use) -> use.sourceId() + ":" + use.categoryId() + ":" + use.categoryName())
			.toList();
		List<String> inDetails = this.continuumStore.trmDeviations(entities, List.of(classified), List.of(instanceOf),
				standards)
			.stream()
			.map((use) -> use.sourceId() + ":" + use.targetId() + ":" + use.targetName())
			.toList();
		assertThat(inAnalysis).isNotEmpty().containsExactlyInAnyOrderElementsOf(inDetails);
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 30 })
	void theStatementCountDoesNotDependOnTheNumberOfEntities(int entities) {
		int category = this.data.category("Database Management", null);
		this.data.connect("Preferred Standard", category, this.data.sbb("PostgreSQL 17", "approved"));
		for (int i = 0; i < entities; i++) {
			int app = this.data.app("App " + i);
			this.data.classify(app, category);
			if (i % 2 == 0) {
				this.data.connect("Instance Of", app, this.data.sbb("Other " + i, "prohibited"));
			}
		}
		Mockito.clearInvocations(this.store);
		drift("");
		assertThat(Mockito.mockingDetails(this.store).getInvocations().size()).isEqualTo(4);
	}

	// Requirement: Drift under read restrictions

	@Test
	void aStatusReadableThroughAnOverrideRoleOnlyDoesNotCountAndWritesNoOverrideEvent() {
		this.data.connect("Instance Of", this.data.app("Payroll"), this.data.sbb("Oracle 11g", "prohibited"));
		this.data.restrict(STATUS);
		this.data.override("enterprise-architect", true);
		try {
			int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'");
			JsonNode drift = drift("");
			assertThat(drift.path("items")).isEmpty();
			assertThat(drift.path("prohibitedEntityCount").asInt()).isZero();
			assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'"))
				.isEqualTo(events);
		}
		finally {
			this.data.override("enterprise-architect", false);
			this.data.open(STATUS);
		}
	}

	@Test
	void aStatusRestrictedToARoleTheReaderLacksDoesNotCount() {
		this.data.connect("Instance Of", this.data.app("Payroll"), this.data.sbb("Oracle 11g", "prohibited"));
		this.data.restrict(STATUS);
		try {
			assertThat(drift("").path("prohibitedEntityCount").asInt()).isZero();
		}
		finally {
			this.data.open(STATUS);
		}
	}

	@Test
	void aReaderWithEntityReadOnlyReadsEveryScopeAndOneWithoutIsRejected() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		assertThat(Api.status(this.api.get(DRIFT, this.viewer))).isEqualTo(200);
		assertThat(Api.status(this.api.get(DRIFT + "?plateauId=" + plateau, this.viewer))).isEqualTo(200);
		assertThat(Api.status(this.api.get(DRIFT, this.portal))).isEqualTo(403);
	}

	@Test
	void theDriftReadsOnlyAndWritesNothingAndUsesFourStatements() {
		this.data.connect("Instance Of", this.data.app("Payroll"), this.data.sbb("Oracle 11g", "prohibited"));
		int entities = count("SELECT count(*) FROM entities");
		int audits = count("SELECT count(*) FROM audit.events");
		Mockito.clearInvocations(this.store);
		drift("");
		assertThat(Mockito.mockingDetails(this.store).getInvocations().size()).isLessThanOrEqualTo(4);
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(count("SELECT count(*) FROM audit.events")).isEqualTo(audits);
	}

	// helpers

	private JsonNode drift(String query) {
		return this.api.ok(this.api.get(DRIFT + (query.isEmpty() ? "" : "?" + query), this.kurt));
	}

	private static List<String> names(JsonNode drift) {
		return drift.path("items").valueStream().map((entry) -> entry.path("name").asString()).toList();
	}

	private static List<String> strings(JsonNode array) {
		return array.valueStream().map(JsonNode::asString).toList();
	}

	private int count(String sql) {
		return this.jdbc.queryForObject(sql, Integer.class);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-drift").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
