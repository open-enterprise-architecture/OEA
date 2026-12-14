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
 * Spec metamodel/starter-packages (scenario "Update from 1.1.0") and continuum/continuum-model (scenarios "Update from
 * 1.1.0 fills the deprecated value", "A set part is kept") at API level (us-118-abb-coverage D5). The shipped 1.1.0 is
 * a test resource. The imports change the shared metamodel, so the class has a database of its own and relies on the
 * order of its tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ContinuumPackageUpdateFrom110Tests {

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

	@Test
	@Order(1)
	void version110IsInUseWithBuildingBlocksAndADiagramAndHasNoDeprecatedValue() {
		this.api.ok(this.api.post("/api/v1/metamodel/import", oldPackage(), this.admin));
		this.jdbc.queryForList("SELECT id::text FROM metatypes WHERE source_package_id = ?", String.class, CONTINUUM)
			.forEach(oldIds::add);
		this.jdbc.queryForList("SELECT id::text FROM property_definitions WHERE name IN ('Continuum Level', "
				+ "'Industry', 'Maturity Level', 'ABB Governance Status', 'SBB Governance Status')", String.class)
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
		assertThat(model.path("approvedStatus").path("value").asString()).isEqualTo("approved");
		assertThat(model.path("deprecatedStatus").path("enumValueId").isNull()).isTrue();
	}

	@Test
	@Order(2)
	void anOrganizationValueOfTheDeprecatedPartIsKeptAndNotListedByTheUpdate() {
		String keep = this.fixture.value("SBB Governance Status", "approved");
		JsonNode model = this.api.ok(this.api.get(ContinuumFixture.MODEL, this.anna));
		ObjectNode write = Api.object();
		model.properties().forEach((entry) -> {
			if (entry.getValue().isObject()) {
				entry.getValue().properties()
					.stream()
					.filter((field) -> field.getKey().endsWith("Id") && !field.getValue().isNull())
					.forEach((field) -> write.put(entry.getKey(), field.getValue().asString()));
			}
		});
		write.put("deprecatedStatus", keep);
		this.api.ok(this.api.put(ContinuumFixture.MODEL, write, this.admin,
				"\"" + model.path("version").asInt() + "\""));
		int entities = count("SELECT count(*) FROM entities");
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin));
		// the update to 1.3.0 also adds the TRM and fills its seven parts
		assertThat(outcome.path("continuumModelFilled").valueStream().map(JsonNode::asString))
			.containsExactly("trmCategory", "classifiedIn", "preferredStandard", "acceptedAlternative", "deprecatedOption",
			"evaluationCriteria", "lastReviewed");
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		JsonNode after = this.api.ok(this.api.get(ContinuumFixture.MODEL, this.anna));
		assertThat(after.path("deprecatedStatus").path("value").asString()).isEqualTo("approved");
		// the organization takes the value back, so that the update fills it
		ObjectNode cleared = write.deepCopy();
		cleared.putNull("deprecatedStatus");
		this.api.ok(this.api.put(ContinuumFixture.MODEL, cleared, this.admin,
				"\"" + after.path("version").asInt() + "\""));
	}

	@Test
	@Order(3)
	void theUpdateFrom110FillsTheDeprecatedValueAndTheTrmPartsAndKeepsEveryIdEntityAndTheDiagram() {
		int entities = count("SELECT count(*) FROM entities");
		int connections = count("SELECT count(*) FROM entity_connections");
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
		int metatypes = count("SELECT count(*) FROM metatypes WHERE source_package_id = ?", CONTINUUM);
		int properties = count("SELECT count(*) FROM property_definitions");
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin));
		assertThat(outcome.path("created").asInt()).isZero();
		assertThat(outcome.path("continuumModelFilled").valueStream().map(JsonNode::asString))
			.containsExactly("deprecatedStatus", "trmCategory", "classifiedIn", "preferredStandard",
					"acceptedAlternative", "deprecatedOption", "evaluationCriteria", "lastReviewed");
		for (String id : oldIds) {
			assertThat(count("SELECT count(*) FROM metatypes WHERE id = ?::uuid", id)
					+ count("SELECT count(*) FROM property_definitions WHERE id = ?::uuid", id)
					+ count("SELECT count(*) FROM property_enum_values WHERE id = ?::uuid", id)
					+ count("SELECT count(*) FROM viewpoints WHERE id = ?::uuid", id)).as(id).isOne();
		}
		assertThat(count("SELECT count(*) FROM metatypes WHERE source_package_id = ?", CONTINUUM)).isEqualTo(metatypes);
		assertThat(count("SELECT count(*) FROM property_definitions")).isEqualTo(properties);
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(count("SELECT count(*) FROM entity_connections")).isEqualTo(connections);
		assertThat(this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram))
			.isEqualTo(version);
		assertThat(count("SELECT count(*) FROM entities WHERE id IN (?, ?) AND version = 1", abb, sbb)).isEqualTo(2);
		JsonNode model = this.api.ok(this.api.get(ContinuumFixture.MODEL, this.anna));
		assertThat(model.path("deprecatedStatus").path("value").asString()).isEqualTo("deprecated");
		assertThat(model.path("approvedStatus").path("value").asString()).isEqualTo("approved");
		assertThat(this.jdbc.queryForObject("""
				SELECT details->>'cause' FROM audit.events WHERE event_type = 'metamodel.continuum-model-updated'
				ORDER BY id DESC LIMIT 1""", String.class)).isEqualTo("package-import");
	}

	@Test
	@Order(4)
	void aSecondImportOf120FillsNothingAndKeepsTheVersion() {
		int version = this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class);
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin));
		assertThat(outcome.path("continuumModelFilled")).isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class)).isEqualTo(version);
	}

	private ObjectNode oldPackage() {
		try (java.io.InputStream stream = getClass().getResourceAsStream("/package-history/oea-starter-continuum-1.1.0.json")) {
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
