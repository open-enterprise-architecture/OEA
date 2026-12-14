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
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/starter-packages (scenario "Update from 1.2.0") and continuum/continuum-model (scenarios "Update from
 * 1.2.0 fills the TRM parts", "A set part is kept") at API level (us-115-trm-categories D1). The shipped 1.2.0 is
 * a test resource. The imports change the shared metamodel, so the class has a database of its own and relies on the
 * order of its tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ContinuumPackageUpdateFrom120Tests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CONTINUUM = ContinuumFixture.CONTINUUM;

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

	private static final java.util.List<String> TRM_PARTS = java.util.List.of("trmCategory", "classifiedIn",
			"preferredStandard", "acceptedAlternative", "deprecatedOption", "evaluationCriteria", "lastReviewed");

	@Test
	@Order(1)
	void version120IsInUseWithBuildingBlocksAndADiagramAndHasNoTrm() {
		this.api.ok(this.api.post("/api/v1/metamodel/import", oldPackage(), this.admin));
		this.jdbc.queryForList("SELECT id::text FROM metatypes WHERE source_package_id = ?", String.class, CONTINUUM)
			.forEach(oldIds::add);
		this.jdbc.queryForList("SELECT id::text FROM property_definitions WHERE source_package_id = ? OR name IN ("
				+ "'Continuum Level', 'Industry', 'Maturity Level', 'ABB Governance Status', 'SBB Governance Status')",
				String.class, CONTINUUM)
			.forEach(oldIds::add);
		this.jdbc.queryForList("SELECT id::text FROM property_enum_values", String.class).forEach(oldIds::add);
		this.jdbc.queryForList("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'", String.class)
			.forEach(oldIds::add);
		abb = this.fixture.abb("Enterprise IAM " + Api.id(), "organization", null);
		sbb = this.fixture.sbb("Keycloak " + Api.id(), "approved");
		this.fixture.connection("Implements", sbb, abb);
		String viewpoint = this.jdbc.queryForObject("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'",
				String.class);
		diagram = this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Continuum " + Api.id()).put("viewpointId", viewpoint), this.anna))
			.path("id")
			.asString();
		JsonNode model = this.api.ok(this.api.get(ContinuumFixture.MODEL, this.anna));
		assertThat(model.path("deprecatedStatus").path("value").asString()).isEqualTo("deprecated");
		for (String part : TRM_PARTS) {
			assertThat(model.path(part).properties().stream().filter((e) -> !e.getKey().endsWith("Name")).findFirst()
				.orElseThrow().getValue().isNull()).as(part).isTrue();
		}
	}

	@Test
	@Order(2)
	void anOrganizationPartIsKeptAndNotListedByTheUpdate() {
		String own = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Our criteria', 'org_criteria', 'text')
				RETURNING id::text""", String.class);
		this.jdbc.update("UPDATE continuum_model SET evaluation_criteria_property_id = ?::uuid", own);
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin));
		assertThat(outcome.path("continuumModelFilled").valueStream().map(JsonNode::asString))
			.containsExactly("trmCategory", "classifiedIn", "preferredStandard", "acceptedAlternative", "deprecatedOption",
					"lastReviewed");
		assertThat(this.api.ok(this.api.get(ContinuumFixture.MODEL, this.anna)).path("evaluationCriteria")
			.path("propertyName").asString()).isEqualTo("Our criteria");
		// the organization takes its choice back, so that the update fills all seven
		this.jdbc.update("UPDATE continuum_model SET trm_category_metatype_id = NULL, classified_in_metatype_id = NULL, "
				+ "preferred_standard_metatype_id = NULL, accepted_alternative_metatype_id = NULL, "
				+ "deprecated_option_metatype_id = NULL, evaluation_criteria_property_id = NULL, "
				+ "last_reviewed_property_id = NULL");
		this.jdbc.update("DELETE FROM property_definitions WHERE id = ?::uuid", own);
	}

	@Test
	@Order(3)
	void theUpdateFrom120AddsTheSevenElementsAndKeepsEveryIdEntityAndTheDiagram() {
		int entities = count("SELECT count(*) FROM entities");
		int connections = count("SELECT count(*) FROM entity_connections");
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin));
		assertThat(outcome.path("created").asInt()).isZero();
		assertThat(outcome.path("continuumModelFilled").valueStream().map(JsonNode::asString))
			.containsExactlyElementsOf(TRM_PARTS);
		for (String id : oldIds) {
			assertThat(count("SELECT count(*) FROM metatypes WHERE id = ?::uuid", id)
					+ count("SELECT count(*) FROM property_definitions WHERE id = ?::uuid", id)
					+ count("SELECT count(*) FROM property_enum_values WHERE id = ?::uuid", id)
					+ count("SELECT count(*) FROM viewpoints WHERE id = ?::uuid", id)).as(id).isOne();
		}
		assertThat(count("SELECT count(*) FROM metatypes WHERE source_package_id = ?", CONTINUUM)).isEqualTo(15);
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(count("SELECT count(*) FROM entity_connections")).isEqualTo(connections);
		assertThat(this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram))
			.isEqualTo(version);
		assertThat(count("SELECT count(*) FROM entities WHERE id IN (?, ?) AND version = 1", abb, sbb)).isEqualTo(2);
		JsonNode model = this.api.ok(this.api.get(ContinuumFixture.MODEL, this.anna));
		assertThat(model.path("trmCategory").path("metatypeName").asString()).isEqualTo("TRM Category");
		assertThat(model.path("preferredStandard").path("metatypeName").asString()).isEqualTo("Preferred Standard");
		assertThat(model.path("evaluationCriteria").path("propertyName").asString()).isEqualTo("Evaluation Criteria");
		assertThat(model.path("lastReviewed").path("propertyName").asString()).isEqualTo("Last Reviewed");
		assertThat(model.path("deprecatedStatus").path("value").asString()).isEqualTo("deprecated");
		assertThat(count("SELECT count(*) FROM viewpoint_metatypes vm JOIN viewpoints v ON v.id = vm.viewpoint_id "
				+ "WHERE v.name = 'Enterprise Continuum'")).isEqualTo(5);
		assertThat(this.jdbc.queryForObject("""
				SELECT details->>'cause' FROM audit.events WHERE event_type = 'metamodel.continuum-model-updated'
				ORDER BY id DESC LIMIT 1""", String.class)).isEqualTo("package-import");
	}

	@Test
	@Order(4)
	void aSecondImportOf130FillsNothingAndKeepsTheVersion() {
		int version = this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class);
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin));
		assertThat(outcome.path("created").asInt()).isZero();
		assertThat(outcome.path("continuumModelFilled")).isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class)).isEqualTo(version);
	}

	/** the element, its locale and its label: the package labels of the new types */
	@ParameterizedTest
	@CsvSource({ "metatype, TRM Category, de, TRM-Kategorie", "metatype, TRM Category, en, TRM Category",
			"metatype, Preferred Standard, de, Bevorzugter Standard",
			"metatype, Accepted Alternative, de, Akzeptierte Alternative",
			"metatype, Deprecated Option, de, Auslaufende Option", "metatype, Classified In, de, Klassifiziert in",
			"property_def, Evaluation Criteria, de, Bewertungskriterien", "property_def, Last Reviewed, de, Zuletzt geprüft",
			"property_def, Last Reviewed, en, Last Reviewed" })
	@Order(5)
	void thePackageLabelsOfTheNewTypesAreServed(String type, String name, String locale, String label) {
		String table = "metatype".equals(type) ? "metatypes" : "property_definitions";
		String field = "metatype".equals(type) ? "name" : "label";
		assertThat(this.jdbc.queryForObject("SELECT value FROM i18n_entries WHERE entity_type = ? AND locale = ? AND "
				+ "field = ? AND scope = 'imported' AND entity_id = (SELECT id FROM " + table + " WHERE name = ?)",
				String.class, type, locale, field, name)).isEqualTo(label);
	}

	private ObjectNode oldPackage() {
		try (java.io.InputStream stream = getClass().getResourceAsStream("/package-history/oea-starter-continuum-1.2.0.json")) {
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
			return Files.createTempDirectory("oea-continuum-update-110").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
