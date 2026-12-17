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
 * Spec continuum/technology-diversity (requirements "Diversity per TRM category", "Missing standards", "Category
 * detail grouped by SBB", "Diversity filters, limits and access") at API level (us-120-technology-diversity D1, D2).
 * Own database; every test starts without ABBs, SBBs and TRM categories, so that its counts are exact.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumDiversityTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String DIVERSITY = "/api/v1/continuum/diversity";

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
		this.data.resetTrm();
	}

	// Requirement: Diversity per TRM category

	@Test
	void subcategoriesCountAndTheSameSbbCountsOnce() {
		int management = this.data.category("Data Management", null);
		int relational = this.data.category("Relational", management);
		int document = this.data.category("Document", management);
		int postgresql = this.data.sbb("PostgreSQL", "approved");
		int mongo = this.data.sbb("MongoDB", "approved");
		use("Billing", relational, postgresql);
		use("Payroll", relational, postgresql);
		use("Catalog", document, mongo);
		JsonNode diversity = diversity("");
		assertThat(category(diversity, "Data Management").path("sbbCount").asInt()).isEqualTo(2);
		assertThat(category(diversity, "Data Management").path("classifiedEntityCount").asInt()).isEqualTo(3);
		assertThat(category(diversity, "Relational").path("sbbCount").asInt()).isOne();
		assertThat(category(diversity, "Relational").path("classifiedEntityCount").asInt()).isEqualTo(2);
		assertThat(category(diversity, "Document").path("sbbCount").asInt()).isOne();
		assertThat(category(diversity, "Document").path("level").asInt()).isEqualTo(2);
		assertThat(category(diversity, "Document").path("parentEntityId").asInt()).isEqualTo(management);
		assertThat(names(diversity)).containsExactly("Data Management", "Document", "Relational");
	}

	/** the distinct SBBs of a leaf category and whether it has standardization potential: 1 has none, 2 has */
	@ParameterizedTest
	@CsvSource({ "0, false", "1, false", "2, true", "3, true" })
	void aLeafCategoryHasPotentialFromTwoSbbs(int sbbs, boolean potential) {
		int category = this.data.category("Messaging", null);
		for (int i = 0; i < Math.max(sbbs, 1); i++) {
			use("App " + i, category, this.data.sbb("Product " + i, "approved"), i < sbbs);
		}
		JsonNode messaging = category(diversity(""), "Messaging");
		assertThat(messaging.path("sbbCount").asInt()).isEqualTo(sbbs);
		assertThat(messaging.path("leaf").asBoolean()).isTrue();
		assertThat(messaging.path("standardizationPotential").asBoolean()).isEqualTo(potential);
		assertThat(diversity("").path("potentialCount").asInt()).isEqualTo(potential ? 1 : 0);
	}

	@Test
	void aParentWithTwoSbbsBelowItShowsNoPotentialIsNotCountedAndNotInTheView() {
		int management = this.data.category("Data Management", null);
		use("Billing", this.data.category("Relational", management), this.data.sbb("PostgreSQL", "approved"));
		use("Catalog", this.data.category("Document", management), this.data.sbb("MongoDB", "approved"));
		JsonNode diversity = diversity("");
		JsonNode parent = category(diversity, "Data Management");
		assertThat(parent.path("sbbCount").asInt()).isEqualTo(2);
		assertThat(parent.path("leaf").asBoolean()).isFalse();
		assertThat(parent.path("standardizationPotential").asBoolean()).isFalse();
		assertThat(diversity.path("potentialCount").asInt()).isZero();
		assertThat(names(diversity("view=potential"))).isEmpty();
	}

	@Test
	void aParentWhoseOnlySubcategoryIsRetiredInTheScopeIsALeaf() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Merge"), "approved", this.data.baseline(),
				plateau);
		int parent = this.data.category("Security", null);
		int child = this.data.category("Keys", parent);
		use("Vault", parent, this.data.sbb("Vault 1", "approved"));
		use("Wallet", parent, this.data.sbb("Wallet 1", "approved"));
		this.data.retire(solution, child);
		JsonNode repository = category(diversity(""), "Security");
		assertThat(repository.path("leaf").asBoolean()).isFalse();
		assertThat(repository.path("standardizationPotential").asBoolean()).isFalse();
		for (String scope : List.of("plateauId=" + plateau, "solutionId=" + solution)) {
			JsonNode security = category(diversity(scope), "Security");
			assertThat(security.path("leaf").asBoolean()).as(scope).isTrue();
			assertThat(security.path("standardizationPotential").asBoolean()).as(scope).isTrue();
			assertThat(names(diversity(scope))).as(scope).containsExactly("Security");
		}
	}

	/** what is deleted: the connection, the SBB, the entity, the classification */
	@ParameterizedTest
	@ValueSource(strings = { "connection", "sbb", "entity", "classification" })
	void deletedThingsDoNotCount(String what) {
		int category = this.data.category("Document", null);
		int mongo = this.data.sbb("MongoDB", "approved");
		int app = this.data.app("Catalog");
		int classification = this.data.classify(app, category);
		int connection = this.data.connect("Instance Of", app, mongo);
		assertThat(category(diversity(""), "Document").path("sbbCount").asInt()).isOne();
		switch (what) {
			case "connection" -> this.data.delete(connection);
			case "sbb" -> this.data.delete(mongo);
			case "entity" -> this.data.delete(app);
			default -> this.data.delete(classification);
		}
		JsonNode document = category(diversity(""), "Document");
		assertThat(document.path("sbbCount").asInt()).isZero();
		assertThat(document.path("classifiedEntityCount").asInt()).isEqualTo("sbb".equals(what) || "connection".equals(what) ? 1 : 0);
	}

	@Test
	void anEntityRetiredInAPlateauAndInASolutionScopeDoesNotCount() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target 2027"), "target", this.data.baseline(),
				"catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Mongo Exit"), "approved", this.data.baseline(),
				plateau);
		int document = this.data.category("Document", null);
		int user = use("Catalog", document, this.data.sbb("MongoDB", "approved"));
		use("Archive", document, this.data.sbb("CouchDB", "approved"));
		this.data.retire(solution, user);
		for (String scope : List.of("plateauId=" + plateau, "solutionId=" + solution)) {
			assertThat(category(diversity(scope), "Document").path("sbbCount").asInt()).as(scope).isOne();
			assertThat(category(diversity(scope), "Document").path("classifiedEntityCount").asInt()).as(scope).isOne();
		}
		assertThat(category(diversity(""), "Document").path("sbbCount").asInt()).isEqualTo(2);
	}

	@Test
	void aRetiredPreferredStandardConnectionIsNoStandardInTheScope() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Drop"), "approved", this.data.baseline(), plateau);
		int category = this.data.category("Messaging", null);
		int assignment = this.data.connect("Preferred Standard", category, this.data.sbb("RabbitMQ", "approved"));
		this.data.retire(solution, assignment);
		assertThat(category(diversity(""), "Messaging").path("missingStandard").asBoolean()).isFalse();
		assertThat(category(diversity("solutionId=" + solution), "Messaging").path("missingStandard").asBoolean())
			.isTrue();
	}

	@Test
	void aProposedEntityOfASolutionDoesNotCount() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Proposal"), "approved", this.data.baseline(),
				plateau);
		int category = this.data.category("Messaging", null);
		use("Orders", category, this.data.sbb("RabbitMQ", "approved"));
		this.jdbc.update("INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by) "
				+ "VALUES (?, ?, 'new', ?::uuid, 'Proposed app', ?)", UUID.randomUUID(), solution,
				this.continuum.metatype("Application Component"), this.data.person());
		JsonNode messaging = category(diversity("solutionId=" + solution), "Messaging");
		assertThat(messaging.path("classifiedEntityCount").asInt()).isOne();
		assertThat(messaging.path("sbbCount").asInt()).isOne();
	}

	@Test
	void buildingBlocksAndCategoriesAreNotClassifiedEntities() {
		int category = this.data.category("Messaging", null);
		this.data.classify(this.data.abb("Messaging ABB", "approved"), category);
		this.data.classify(this.data.sbb("RabbitMQ", "approved"), category);
		this.data.classify(this.data.category("Sub", null), category);
		assertThat(category(diversity(""), "Messaging").path("classifiedEntityCount").asInt()).isZero();
		assertThat(diversity("").path("missingStandardInUseCount").asInt()).isZero();
	}

	// Requirement: Missing standards

	@Test
	void missingStandardsListTheCategoriesInUseByDefaultAndAllOnRequest() {
		int messaging = this.data.category("Messaging", null);
		this.data.category("Graphics", null);
		int database = this.data.category("Databases", null);
		this.data.classify(this.data.app("Orders"), messaging);
		this.data.classify(this.data.app("Billing"), messaging);
		this.data.connect("Preferred Standard", database, this.data.sbb("PostgreSQL", "approved"));
		JsonNode inUse = diversity("view=missing-standards");
		assertThat(names(inUse)).containsExactly("Messaging");
		assertThat(inUse.path("missingStandardInUseCount").asInt()).isOne();
		assertThat(inUse.path("missingStandardCount").asInt()).isEqualTo(2);
		assertThat(names(diversity("view=missing-standards&missingStandards=in-use"))).containsExactly("Messaging");
		assertThat(names(diversity("view=missing-standards&missingStandards=all"))).containsExactly("Graphics",
				"Messaging");
		// the filter applies to the view only
		assertThat(names(diversity("missingStandards=all"))).containsExactly("Databases", "Graphics", "Messaging");
	}

	@Test
	void aStandardSetMakesTheCategoryNoMissingStandard() {
		int messaging = this.data.category("Messaging", null);
		this.data.classify(this.data.app("Orders"), messaging);
		assertThat(diversity("view=missing-standards").path("missingStandardInUseCount").asInt()).isOne();
		this.data.connect("Preferred Standard", messaging, this.data.sbb("RabbitMQ", "approved"));
		JsonNode after = diversity("view=missing-standards");
		assertThat(names(after)).isEmpty();
		assertThat(after.path("missingStandardInUseCount").asInt()).isZero();
		assertThat(category(diversity(""), "Messaging").path("preferredStandard").path("name").asString())
			.isEqualTo("RabbitMQ");
	}

	@Test
	void aCategoryInUseOnlyThroughASubcategoryIsInUse() {
		int parent = this.data.category("Platform", null);
		this.data.classify(this.data.app("Orders"), this.data.category("Queues", parent));
		this.data.connect("Preferred Standard", this.data.category("Other", null), this.data.sbb("X", "approved"));
		assertThat(names(diversity("view=missing-standards"))).containsExactly("Platform", "Queues");
	}

	// Requirement: Diversity filters, limits and access

	@Test
	void theViewPotentialListsOnlyLeafCategoriesWithPotential() {
		int a = this.data.category("A potential", null);
		use("One", a, this.data.sbb("S1", "approved"));
		use("Two", a, this.data.sbb("S2", "approved"));
		int b = this.data.category("B single", null);
		use("Three", b, this.data.sbb("S3", "approved"));
		assertThat(names(diversity("view=potential"))).containsExactly("A potential");
		assertThat(names(diversity("view=all"))).containsExactly("A potential", "B single");
	}

	@Test
	void theNameFilterIgnoresCaseAndTheSummaryStaysTheSameForEveryViewAndName() {
		int data = this.data.category("Data", null);
		use("One", data, this.data.sbb("S1", "approved"));
		use("Two", data, this.data.sbb("S2", "approved"));
		this.data.category("Messaging", null);
		JsonNode all = diversity("");
		JsonNode filtered = diversity("view=potential&q=DAT");
		assertThat(names(filtered)).containsExactly("Data");
		assertThat(filtered.path("categoryCount").asInt()).isEqualTo(all.path("categoryCount").asInt()).isEqualTo(2);
		assertThat(filtered.path("potentialCount").asInt()).isOne();
		assertThat(filtered.path("missingStandardCount").asInt()).isEqualTo(2);
		assertThat(names(diversity("q=zzz"))).isEmpty();
		assertThat(diversity("q=zzz").path("categoryCount").asInt()).isEqualTo(2);
	}

	/** the length of the name part and the answer: 0 and 100 are valid, 101 is not */
	@ParameterizedTest
	@CsvSource({ "0, 200", "100, 200", "101, 400" })
	void theNameFilterHasAtMost100Characters(int length, int status) {
		assertThat(Api.status(this.api.get(DIVERSITY + "?q=" + "a".repeat(length), this.kurt))).isEqualTo(status);
	}

	/** the view or the missing standards filter and the answer */
	@ParameterizedTest
	@CsvSource({ "view=all, 200", "view=potential, 200", "view=missing-standards, 200", "view=hotspots, 400",
			"missingStandards=in-use, 200", "missingStandards=all, 200", "missingStandards=some, 400" })
	void viewAndMissingStandardsHaveTheirValues(String query, int status) {
		MvcTestResult result = this.api.get(DIVERSITY + "?" + query, this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	/** the number of categories and whether the view is truncated at 5000 */
	@ParameterizedTest
	@CsvSource({ "5000, false", "5001, true" })
	void theViewHoldsAtMost5000Categories(int count, boolean truncated) {
		this.jdbc.update("INSERT INTO entities (metatype_id, name, created_by) SELECT ?::uuid, 'Bulk ' || lpad(g::text, 5, '0'), ? "
				+ "FROM generate_series(1, ?) g", this.continuum.metatype("TRM Category"), this.data.person(), count);
		JsonNode diversity = diversity("");
		assertThat(diversity.path("categories")).hasSize(5000);
		assertThat(diversity.path("truncated").asBoolean()).isEqualTo(truncated);
		assertThat(diversity.path("categoryCount").asInt()).isEqualTo(count);
	}

	/** the part that is unset, and the parts named as missing */
	@ParameterizedTest
	@CsvSource({ "trm_category_metatype_id, trmCategory", "classified_in_metatype_id, classifiedIn" })
	void withoutAnEssentialPartNoCategoryIsListedAndThePartIsNamed(String column, String part) {
		int category = this.data.category("Messaging", null);
		use("Orders", category, this.data.sbb("RabbitMQ", "approved"));
		String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			JsonNode diversity = diversity("");
			assertThat(diversity.path("categories")).isEmpty();
			assertThat(diversity.path("categoryCount").asInt()).isZero();
			assertThat(strings(diversity.path("missingParts"))).contains(part);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
		}
	}

	@Test
	void withoutTheInstanceOfPartNoSbbIsInUseAndWithoutThePreferredPartEveryCategoryIsAMissingStandard() {
		int category = this.data.category("Messaging", null);
		use("Orders", category, this.data.sbb("RabbitMQ", "approved"));
		this.data.connect("Preferred Standard", category, this.data.sbb("Kafka", "approved"));
		for (String column : List.of("instance_of_metatype_id", "preferred_standard_metatype_id")) {
			String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
			this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
			try {
				JsonNode messaging = category(diversity(""), "Messaging");
				if (column.startsWith("instance")) {
					assertThat(messaging.path("sbbCount").asInt()).isZero();
					assertThat(strings(diversity("").path("missingParts"))).contains("instanceOf");
				}
				else {
					assertThat(messaging.path("missingStandard").asBoolean()).isTrue();
					assertThat(strings(diversity("").path("missingParts"))).contains("preferredStandard");
				}
			}
			finally {
				this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
			}
		}
	}

	@Test
	void aReaderWithEntityReadOnlyReadsEveryScopeAndOneWithoutIsRejected() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		assertThat(Api.status(this.api.get(DIVERSITY, this.viewer))).isEqualTo(200);
		assertThat(Api.status(this.api.get(DIVERSITY + "?plateauId=" + plateau, this.viewer))).isEqualTo(200);
		assertThat(Api.status(this.api.get(DIVERSITY, this.portal))).isEqualTo(403);
		int category = this.data.category("Messaging", null);
		assertThat(Api.status(this.api.get(DIVERSITY + "/" + category, this.portal))).isEqualTo(403);
	}

	@Test
	void anUnknownScopeAnswers422AndBothScopesAnswer400() {
		assertThat(Api.status(this.api.get(DIVERSITY + "?plateauId=" + UUID.randomUUID(), this.kurt))).isEqualTo(422);
		assertThat(Api.status(this.api.get(
				DIVERSITY + "?plateauId=" + UUID.randomUUID() + "&solutionId=" + UUID.randomUUID(), this.kurt)))
			.isEqualTo(400);
	}

	@Test
	void theDiversityReadsOnlyWritesNothingAndUsesOneStatementWhateverTheNumberOfCategories() {
		this.data.category("Alpha", null);
		int before = invocations();
		diversity("");
		int one = invocations() - before;
		for (int i = 0; i < 30; i++) {
			int top = this.data.category("Top " + i, null);
			int category = this.data.category("Category " + i, (i % 3 == 0) ? null : top);
			use("App " + i, category, this.data.sbb("Product " + i, "approved"));
		}
		int entities = count("SELECT count(*) FROM entities");
		int audits = count("SELECT count(*) FROM audit.events");
		before = invocations();
		diversity("");
		assertThat(invocations() - before).isEqualTo(one).isEqualTo(1);
		this.api.ok(this.api.get(DIVERSITY + "/" + this.data.category("Detail", null), this.kurt));
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities + 1);
		assertThat(count("SELECT count(*) FROM audit.events")).isEqualTo(audits);
	}

	// Requirement: Category detail grouped by SBB

	@Test
	void theDetailGroupsTheEntitiesBySbbWithTheirRoleAndOrdersByEntityCount() {
		int category = this.data.category("Container Orchestration", null);
		int eks = this.data.sbb("EKS", "approved");
		int onPrem = this.data.sbb("On-prem Kubernetes", "approved");
		int accepted = this.data.sbb("AKS", "approved");
		int deprecated = this.data.sbb("Swarm", "deprecated");
		this.data.connect("Preferred Standard", category, eks);
		this.data.connect("Accepted Alternative", category, accepted);
		this.data.connect("Deprecated Option", category, deprecated);
		use("Cluster A", category, onPrem);
		use("Cluster B", category, onPrem);
		use("Cluster C", category, eks);
		use("Cluster D", category, accepted);
		use("Cluster E", category, deprecated);
		JsonNode detail = detail(category, "");
		assertThat(detail.path("category").path("name").asString()).isEqualTo("Container Orchestration");
		List<String> sbbs = detail.path("sbbs").valueStream().map((s) -> s.path("name").asString()).toList();
		assertThat(sbbs).containsExactly("On-prem Kubernetes", "AKS", "EKS", "Swarm");
		JsonNode first = detail.path("sbbs").get(0);
		assertThat(first.path("role").asString()).isEqualTo("not-listed");
		assertThat(first.path("entityCount").asInt()).isEqualTo(2);
		assertThat(first.path("entities").valueStream().map((e) -> e.path("name").asString()).toList())
			.containsExactly("Cluster A", "Cluster B");
		assertThat(first.path("governanceStatus").asString()).isEqualTo("approved");
		assertThat(detail.path("sbbs").valueStream().map((s) -> s.path("role").asString()).toList())
			.containsExactly("not-listed", "accepted", "preferred", "deprecated");
		assertThat(first.path("entities").get(0).path("categories").get(0).path("name").asString())
			.isEqualTo("Container Orchestration");
		assertThat(detail.path("sbbCount").asInt()).isEqualTo(4);
	}

	@Test
	void theDetailListsTheSubtreeAndTheClassifiedEntitiesWithoutProduct() {
		int parent = this.data.category("Data Management", null);
		int child = this.data.category("Relational", parent);
		use("Billing", child, this.data.sbb("PostgreSQL", "approved"));
		this.data.classify(this.data.app("Legacy"), child);
		this.data.classify(this.data.app("Orphan"), parent);
		JsonNode detail = detail(parent, "");
		assertThat(detail.path("sbbCount").asInt()).isOne();
		assertThat(detail.path("withoutProductCount").asInt()).isEqualTo(2);
		assertThat(detail.path("withoutProduct").valueStream().map((e) -> e.path("name").asString()).toList())
			.containsExactly("Legacy", "Orphan");
		assertThat(detail.path("withoutProduct").get(0).path("categories").get(0).path("name").asString())
			.isEqualTo("Relational");
		assertThat(detail(child, "").path("withoutProductCount").asInt()).isOne();
	}

	/** the entities of one SBB, the number listed and the number answered: 200 and 201 */
	@ParameterizedTest
	@CsvSource({ "200, 200, 200", "201, 200, 201" })
	void theDetailListsAtMost200EntitiesPerSbbAndAnswersTheirNumber(int entities, int listed, int count) {
		int category = this.data.category("Messaging", null);
		int sbb = this.data.sbb("RabbitMQ", "approved");
		bulkUse(category, "Entity", entities, sbb);
		JsonNode rabbit = detail(category, "").path("sbbs").get(0);
		assertThat(rabbit.path("entities")).hasSize(listed);
		assertThat(rabbit.path("entityCount").asInt()).isEqualTo(count);
	}

	/** the SBBs in use, the number listed and the number answered: 50 and 51 */
	@ParameterizedTest
	@CsvSource({ "50, 50, 50", "51, 50, 51" })
	void theDetailListsAtMost50SbbsAndAnswersTheirNumber(int sbbs, int listed, int count) {
		int category = this.data.category("Messaging", null);
		for (int i = 0; i < sbbs; i++) {
			use("App " + i, category, this.data.sbb(String.format("Product %02d", i), "approved"));
		}
		JsonNode detail = detail(category, "");
		assertThat(detail.path("sbbs")).hasSize(listed);
		assertThat(detail.path("sbbCount").asInt()).isEqualTo(count);
	}

	@Test
	void aStatusTheReaderMayNotReadWithoutAnOverrideRoleIsRestrictedAndNoOverrideEventIsWritten() {
		int category = this.data.category("Messaging", null);
		use("Orders", category, this.data.sbb("RabbitMQ", "approved"));
		this.data.restrict(STATUS);
		this.data.override("enterprise-architect", true);
		try {
			int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'");
			JsonNode sbb = detail(category, "").path("sbbs").get(0);
			assertThat(sbb.path("governanceStatus").isNull()).isTrue();
			assertThat(sbb.path("governanceStatusRestricted").asBoolean()).isTrue();
			assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'"))
				.isEqualTo(events);
		}
		finally {
			this.data.override("enterprise-architect", false);
			this.data.open(STATUS);
		}
	}

	@Test
	void thePlannedStatusOfTheScopeIsShown() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Phase out"), "approved", this.data.baseline(),
				plateau);
		int category = this.data.category("Messaging", null);
		int sbb = this.data.sbb("ActiveMQ", "approved");
		use("Orders", category, sbb);
		this.data.modifyEnum(solution, sbb, STATUS, "deprecated");
		assertThat(detail(category, "solutionId=" + solution).path("sbbs").get(0).path("governanceStatus").asString())
			.isEqualTo("deprecated");
		assertThat(detail(category, "").path("sbbs").get(0).path("governanceStatus").asString()).isEqualTo("approved");
	}

	@Test
	void theDetailAnswers404ForAnUnknownNonCategoryAndRetiredIdAnd400ForIdBelow1() {
		UUID plateau = this.data.plateau(AnalysisFixture.unique("Target"), "target", this.data.baseline(), "catalog");
		UUID solution = this.data.solution(AnalysisFixture.unique("Retire"), "approved", this.data.baseline(), plateau);
		int category = this.data.category("Retired", null);
		this.data.retire(solution, category);
		int app = this.data.app("CRM");
		MvcTestResult unknown = this.api.get(DIVERSITY + "/2000000999", this.kurt);
		assertThat(Api.status(unknown)).isEqualTo(404);
		assertThat(Api.status(this.api.get(DIVERSITY + "/" + app, this.kurt))).isEqualTo(404);
		assertThat(Api.status(this.api.get(DIVERSITY + "/" + category + "?solutionId=" + solution, this.kurt)))
			.isEqualTo(404);
		assertThat(Api.status(this.api.get(DIVERSITY + "/" + category + "?plateauId=" + plateau, this.kurt)))
			.isEqualTo(404);
		assertThat(Api.status(this.api.get(DIVERSITY + "/" + category, this.kurt))).isEqualTo(200);
		assertThat(Api.status(this.api.get(DIVERSITY + "/0", this.kurt))).isEqualTo(400);
		this.data.delete(category);
		assertThat(Api.status(this.api.get(DIVERSITY + "/" + category, this.kurt))).isEqualTo(404);
	}

	@Test
	void withoutTheTrmCategoryPartTheDetailAnswers404() {
		int category = this.data.category("Messaging", null);
		String saved = this.jdbc.queryForObject("SELECT trm_category_metatype_id::text FROM continuum_model",
				String.class);
		this.jdbc.update("UPDATE continuum_model SET trm_category_metatype_id = NULL");
		try {
			assertThat(Api.status(this.api.get(DIVERSITY + "/" + category, this.kurt))).isEqualTo(404);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET trm_category_metatype_id = ?::uuid", saved);
		}
	}

	// helpers

	/** An entity classified in the category and, when {@code instance}, an instance of the SBB; its ID. */
	private int use(String name, int category, int sbb, boolean instance) {
		int app = this.data.app(name);
		this.data.classify(app, category);
		if (instance) {
			this.data.connect("Instance Of", app, sbb);
		}
		return app;
	}

	private int use(String name, int category, int sbb) {
		return use(name, category, sbb, true);
	}

	/** {@code count} entities classified in the category, all instances of the SBB, by SQL. */
	private void bulkUse(int category, String prefix, int count, int sbb) {
		for (int i = 0; i < count; i++) {
			use(String.format("%s %04d", prefix, i), category, sbb);
		}
	}

	private JsonNode diversity(String query) {
		return this.api.ok(this.api.get(DIVERSITY + (query.isEmpty() ? "" : "?" + query), this.kurt));
	}

	private JsonNode detail(int id, String query) {
		return this.api.ok(this.api.get(DIVERSITY + "/" + id + (query.isEmpty() ? "" : "?" + query), this.kurt));
	}

	private static JsonNode category(JsonNode diversity, String name) {
		return diversity.path("categories")
			.valueStream()
			.filter((category) -> name.equals(category.path("name").asString()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no category " + name + " in " + names(diversity)));
	}

	private static List<String> names(JsonNode diversity) {
		return diversity.path("categories").valueStream().map((c) -> c.path("name").asString()).toList();
	}

	private static List<String> strings(JsonNode array) {
		return array.valueStream().map(JsonNode::asString).toList();
	}

	private int invocations() {
		return Mockito.mockingDetails(this.store).getInvocations().size();
	}

	private int count(String sql) {
		return this.jdbc.queryForObject(sql, Integer.class);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-diversity").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
