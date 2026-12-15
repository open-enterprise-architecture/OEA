package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/starter-packages (requirement "Continuum starter package", scenarios "Update from 1.0.0", "Name
 * taken", "Labels of the new types") and continuum/continuum-model (scenario "Update from 1.0.0 fills the new parts") at
 * API level (us-109-patterns-reference-architectures D1, D3). The shipped 1.0.0 is a test resource. The imports change
 * the shared metamodel, so the class has a database of its own and relies on the order of its tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ContinuumPackageUpdateTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CONTINUUM = ContinuumFixture.CONTINUUM;

	private static final List<String> NEW_PARTS = List.of("pattern", "referenceArchitecture", "composedOf", "relatedTo",
			"problem", "architectureGovernanceStatus", "approvedStatus", "deprecatedStatus", "trmCategory", "classifiedIn", "preferredStandard", "acceptedAlternative", "deprecatedOption",
			"evaluationCriteria", "lastReviewed");

	private static final Set<String> oldIds = new HashSet<>();

	private static int abb;

	private static int sbb;

	private static String diagram;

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

	private Api api;

	private ContinuumFixture fixture;

	private TestSession admin;

	private TestSession anna;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.anna = principals.personWithIdpRole("enterprise-architect");
		this.fixture = new ContinuumFixture(this.api, this.jdbc, this.admin, this.anna);
	}

	@Test
	@Order(1)
	void anOrganizationPropertyWithTheShortNameOfAPatternPropertyDoesNotConflictButOneWithItsNameDoes() {
		this.jdbc.update("INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Context', "
				+ "'org_context', 'text'), ('Problem', 'org_problem', 'text'), ('Solution', 'org_solution', 'text')");
		this.api.ok(this.api.post("/api/v1/metamodel/import", oldPackage(), this.admin));
		this.jdbc.update("INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES "
				+ "('Pattern Problem', 'org_pattern_problem', 'text')");
		MvcTestResult conflict = this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin);
		assertThat(Api.status(conflict)).as(() -> Api.content(conflict)).isEqualTo(409);
		assertThat(Api.content(conflict)).contains("Pattern Problem");
		assertThat(count("SELECT count(*) FROM metatypes WHERE name = 'Architecture Pattern'")).isZero();
		this.jdbc.update("DELETE FROM property_definitions WHERE name = 'Pattern Problem'");
		this.jdbc.update("DELETE FROM property_definitions WHERE name IN ('Context', 'Problem', 'Solution')");
	}

	@Test
	@Order(2)
	void version100IsInUseWithBuildingBlocksAndADiagram() {
		this.jdbc.queryForList("SELECT id::text FROM metatypes WHERE source_package_id = ?", String.class, CONTINUUM)
			.forEach(oldIds::add);
		this.jdbc.queryForList("SELECT id::text FROM property_definitions WHERE name IN ('Continuum Level', "
				+ "'Industry', 'Maturity Level', 'ABB Governance Status', 'SBB Governance Status')", String.class)
			.forEach(oldIds::add);
		this.jdbc.queryForList("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'", String.class)
			.forEach(oldIds::add);
		assertThat(oldIds).hasSize(6 + 5 + 1);
		abb = this.fixture.abb("Enterprise IAM " + Api.id(), "organization", null);
		sbb = this.fixture.sbb("Keycloak " + Api.id(), "approved");
		this.fixture.connection("Implements", sbb, abb);
		String viewpoint = this.jdbc.queryForObject("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'",
				String.class);
		diagram = this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Continuum " + Api.id()).put("viewpointId", viewpoint), this.anna))
			.path("id")
			.asString();
		assertThat(this.api.ok(this.api.get(ContinuumFixture.MODEL, this.anna)).path("pattern").path("metatypeId")
			.isNull()).isTrue();
	}

	@Test
	@Order(3)
	void anOrganizationLabelOnTheRenamedStatusSurvivesTheUpdate() {
		String status = this.fixture.property("ABB Governance Status");
		this.jdbc.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
				VALUES ('property_def', ?::uuid, 'en', 'label', 'Our governance status', 'organization')""", status);
	}

	@Test
	@Order(4)
	void theUpdateFrom100To120AddsTheNewElementsAndKeepsEveryIdEntityAndTheDiagram() {
		int entities = count("SELECT count(*) FROM entities");
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin));
		assertThat(outcome.path("created").asInt()).isEqualTo(9);
		assertThat(outcome.path("continuumModelFilled").valueStream().map(JsonNode::asString))
			.containsExactlyElementsOf(NEW_PARTS);
		for (String id : oldIds) {
			assertThat(count("SELECT count(*) FROM metatypes WHERE id = ?::uuid", id)
					+ count("SELECT count(*) FROM property_definitions WHERE id = ?::uuid", id)
					+ count("SELECT count(*) FROM viewpoints WHERE id = ?::uuid", id)).as(id).isOne();
		}
		assertThat(count("SELECT count(*) FROM metatypes WHERE source_package_id = ?", CONTINUUM)).isEqualTo(15);
		assertThat(count("SELECT count(*) FROM property_definitions WHERE name LIKE 'Pattern %'")).isEqualTo(4);
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram))
			.isEqualTo(version);
		assertThat(count("SELECT count(*) FROM entities WHERE id IN (?, ?) AND version = 1", abb, sbb)).isEqualTo(2);
		JsonNode model = this.api.ok(this.api.get(ContinuumFixture.MODEL, this.anna));
		assertThat(model.path("abb").path("metatypeName").asString()).isEqualTo("Architecture Building Block");
		assertThat(model.path("pattern").path("metatypeName").asString()).isEqualTo("Architecture Pattern");
		assertThat(model.path("approvedStatus").path("value").asString()).isEqualTo("approved");
		assertThat(model.path("deprecatedStatus").path("value").asString()).isEqualTo("deprecated");
		assertThat(count("SELECT count(*) FROM viewpoint_metatypes vm JOIN viewpoints v ON v.id = vm.viewpoint_id "
				+ "WHERE v.name = 'Enterprise Continuum'")).isEqualTo(5);
		assertThat(count("SELECT count(*) FROM viewpoint_connection_types vc JOIN viewpoints v ON v.id = vc.viewpoint_id "
				+ "WHERE v.name = 'Enterprise Continuum'")).isEqualTo(7);
	}

	@Test
	@Order(5)
	void aSecondImportOf120ChangesNothingAndFillsNothing() {
		int version = this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class);
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin));
		assertThat(outcome.path("created").asInt()).isZero();
		assertThat(outcome.path("updated").asInt()).isZero();
		assertThat(outcome.path("continuumModelFilled")).isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class)).isEqualTo(version);
	}

	/** the element, its locale and its label: the package labels of the new types and the renamed status */
	@ParameterizedTest
	@CsvSource({ "metatype, Architecture Pattern, de, Architekturmuster", "metatype, Reference Architecture, de, Referenzarchitektur",
			"metatype, Composed Of, de, Besteht aus", "metatype, Related To, de, Verwandt mit",
			"property_def, Pattern Problem, de, Problem", "property_def, Pattern Problem, en, Problem",
			"property_def, Pattern Solution, de, Lösung", "property_def, Pattern Context, de, Kontext",
			"property_def, Pattern Consequences, de, Konsequenzen",
			"property_def, ABB Governance Status, de, Architektur-Governance-Status" })
	@Order(6)
	void thePackageLabelsOfTheNewTypesAndTheRenamedStatusAreServed(String type, String name, String locale,
			String label) {
		String table = "metatype".equals(type) ? "metatypes" : "property_definitions";
		String field = "metatype".equals(type) ? "name" : "label";
		assertThat(this.jdbc.queryForObject("SELECT value FROM i18n_entries WHERE entity_type = ? AND locale = ? AND "
				+ "field = ? AND scope = 'imported' AND entity_id = (SELECT id FROM " + table + " WHERE name = ?)",
				String.class, type, locale, field, name)).isEqualTo(label);
	}

	@Test
	@Order(7)
	void theOrganizationLabelOfTheRenamedStatusStaysAndTheEnglishPackageLabelIsTheNewName() {
		String status = this.fixture.property("ABB Governance Status");
		assertThat(this.jdbc.queryForObject("""
				SELECT value FROM i18n_entries WHERE entity_id = ?::uuid AND locale = 'en' AND field = 'label'
				AND scope = 'organization'""", String.class, status)).isEqualTo("Our governance status");
		assertThat(this.jdbc.queryForObject("""
				SELECT value FROM i18n_entries WHERE entity_id = ?::uuid AND locale = 'en' AND field = 'label'
				AND scope = 'imported'""", String.class, status)).isEqualTo("Architecture Governance Status");
	}

	private ObjectNode oldPackage() {
		try (java.io.InputStream stream = getClass().getResourceAsStream("/package-history/oea-starter-continuum-1.0.0.json")) {
			return (ObjectNode) JsonMapper.shared().readTree(stream);
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private int count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Integer.class, args);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-update").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
