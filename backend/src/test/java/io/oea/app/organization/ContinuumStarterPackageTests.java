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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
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
 * Specs metamodel/starter-packages (requirement "Continuum starter package") and continuum/continuum-model (requirement
 * "Continuum model in a package") at API level (us-107-continuum-building-blocks D1, D3). The imports change the shared
 * metamodel, so the class has a database of its own and relies on the order of its tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ContinuumStarterPackageTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CONTINUUM = ContinuumFixture.CONTINUUM;

	private static final String CONFIG = "00000000-0000-0000-0000-000000000001";

	private static final List<String> PARTS = List.of("abb", "sbb", "refines", "implements", "instanceOf",
			"conformsTo", "continuumLevel", "industryLevel", "industry", "governanceStatus", "prohibitedStatus", "pattern",
			"referenceArchitecture", "composedOf", "relatedTo", "problem", "architectureGovernanceStatus",
			"approvedStatus", "deprecatedStatus", "trmCategory", "classifiedIn", "preferredStandard", "acceptedAlternative", "deprecatedOption",
			"evaluationCriteria", "lastReviewed");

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

	private TestSession franz;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.anna = principals.personWithIdpRole("enterprise-architect");
		this.franz = principals.personWithIdpRole("viewer");
		this.fixture = new ContinuumFixture(this.api, this.jdbc, this.admin, this.anna);
	}

	@Test
	@Order(1)
	void theShippedPackageHasFifteenMetatypesNextToTheOthersAndIsNotImported() {
		JsonNode list = this.api.ok(this.api.get("/api/v1/metamodel/starter-packages", this.admin));
		List<String> ids = list.valueStream().map((p) -> p.path("packageId").asString()).toList();
		assertThat(ids).contains("oea-starter-togaf-classic", "oea-starter-bpmn", "oea-starter-organization", CONTINUUM);
		JsonNode continuum = list.valueStream().filter((p) -> CONTINUUM.equals(p.path("packageId").asString()))
			.findFirst().orElseThrow();
		assertThat(continuum.path("version").asString()).isEqualTo("1.3.0");
		assertThat(continuum.path("metatypeCount").asInt()).isEqualTo(15);
		assertThat(continuum.path("propertyDefinitionCount").asInt()).isEqualTo(15);
		assertThat(continuum.path("metatypeNames").valueStream().map(JsonNode::asString))
			.contains("Architecture Building Block", "Solution Building Block", "Refines", "Implements", "Instance Of",
					"Conforms To", "Architecture Pattern", "Reference Architecture", "Composed Of", "Related To",
					"TRM Category", "Preferred Standard", "Accepted Alternative", "Deprecated Option", "Classified In");
		assertThat(continuum.path("imported").asBoolean()).isFalse();
	}

	@Test
	@Order(2)
	void anOrganizationPropertyWithTheNameOfAPackagePropertyMakesTheImportFailWith409AndStoresNothing()
			throws Exception {
		this.jdbc.update("INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Industry', "
				+ "'org_industry', 'string')");
		int metatypes = count("SELECT count(*) FROM metatypes");
		MvcTestResult result = this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import", null,
				this.admin);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(409);
		assertThat(Api.content(result)).contains("Industry");
		assertThat(count("SELECT count(*) FROM metatypes")).isEqualTo(metatypes);
		assertThat(count("SELECT count(*) FROM property_definitions WHERE name = 'Maturity Level'")).isZero();
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("DELETE FROM property_definitions WHERE name = 'Industry'");
		}
	}

	@Test
	@Order(3)
	void theImportAloneCreatesFifteenImportedMetatypesNoEntityAndFillsTwentySixParts() {
		int entities = count("SELECT count(*) FROM entities");
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import",
				null, this.admin));
		assertThat(outcome.path("created").asInt()).isEqualTo(15);
		assertThat(count("SELECT count(*) FROM metatypes WHERE scope = 'imported' AND source_package_id = '"
				+ CONTINUUM + "'")).isEqualTo(15);
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(outcome.path("continuumModelFilled").valueStream().map(JsonNode::asString)).containsExactlyElementsOf(PARTS);
		JsonNode model = this.api.ok(this.api.get(ContinuumFixture.MODEL, this.franz));
		assertThat(model.path("abb").path("metatypeName").asString()).isEqualTo("Architecture Building Block");
		assertThat(model.path("sbb").path("metatypeName").asString()).isEqualTo("Solution Building Block");
		assertThat(model.path("refines").path("metatypeName").asString()).isEqualTo("Refines");
		assertThat(model.path("continuumLevel").path("propertyName").asString()).isEqualTo("Continuum Level");
		assertThat(model.path("industryLevel").path("value").asString()).isEqualTo("industry");
		assertThat(model.path("industry").path("propertyName").asString()).isEqualTo("Industry");
		assertThat(model.path("governanceStatus").path("propertyName").asString()).isEqualTo("SBB Governance Status");
		assertThat(model.path("prohibitedStatus").path("value").asString()).isEqualTo("prohibited");
		assertThat(model.path("pattern").path("metatypeName").asString()).isEqualTo("Architecture Pattern");
		assertThat(model.path("referenceArchitecture").path("metatypeName").asString())
			.isEqualTo("Reference Architecture");
		assertThat(model.path("composedOf").path("metatypeName").asString()).isEqualTo("Composed Of");
		assertThat(model.path("relatedTo").path("metatypeName").asString()).isEqualTo("Related To");
		assertThat(model.path("problem").path("propertyName").asString()).isEqualTo("Pattern Problem");
		assertThat(model.path("architectureGovernanceStatus").path("propertyName").asString())
			.isEqualTo("ABB Governance Status");
		assertThat(model.path("approvedStatus").path("value").asString()).isEqualTo("approved");
		assertThat(model.path("deprecatedStatus").path("value").asString()).isEqualTo("deprecated");
		JsonNode audit = auditDetails();
		assertThat(audit.path("cause").asString()).isEqualTo("package-import");
		assertThat(audit.path("packageId").asString()).isEqualTo(CONTINUUM);
		assertThat(audit.path("parts").size()).isEqualTo(26);
		assertThat(count("SELECT count(*) FROM viewpoints WHERE name = 'Enterprise Continuum'")).isOne();
	}

	@Test
	@Order(4)
	void aReimportChangesNothingAndAuditsNothing() {
		int version = this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class);
		int audits = audits();
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import",
				null, this.admin));
		assertThat(outcome.path("created").asInt()).isZero();
		assertThat(outcome.path("updated").asInt()).isZero();
		assertThat(outcome.path("continuumModelFilled")).isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class)).isEqualTo(version);
		assertThat(audits()).isEqualTo(audits);
	}

	@Test
	@Order(5)
	void theOtherPackagesImportNextToItAndLeaveItsTypesAlone() {
		for (String id : List.of("oea-starter-togaf-classic", "oea-starter-bpmn", "oea-starter-organization")) {
			this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + id + "/import", null, this.admin));
		}
		assertThat(count("SELECT count(*) FROM metatypes WHERE source_package_id = '" + CONTINUUM + "'")).isEqualTo(15);
		assertThat(count("SELECT count(*) FROM metatypes WHERE source_package_id = 'oea-starter-togaf-classic'"))
			.isEqualTo(10);
	}

	@Test
	@Order(6)
	void aSetPartIsKeptAndAValueOfAnotherPropertyIsNotFilled() {
		this.jdbc.update("""
				UPDATE continuum_model SET abb_metatype_id = NULL, sbb_metatype_id = NULL, refines_metatype_id = NULL,
				implements_metatype_id = NULL, instance_of_metatype_id = NULL, conforms_to_metatype_id = NULL,
				continuum_level_property_id = NULL, industry_level_value_id = NULL, industry_property_id = NULL,
				governance_status_property_id = NULL, prohibited_status_value_id = NULL, pattern_metatype_id = NULL,
				reference_architecture_metatype_id = NULL, composed_of_metatype_id = NULL,
				related_to_metatype_id = NULL, problem_property_id = NULL,
				architecture_governance_status_property_id = NULL, approved_status_value_id = NULL,
				trm_category_metatype_id = NULL, classified_in_metatype_id = NULL, preferred_standard_metatype_id = NULL,
				accepted_alternative_metatype_id = NULL, deprecated_option_metatype_id = NULL,
				evaluation_criteria_property_id = NULL, last_reviewed_property_id = NULL""");
		String own = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Level', 'org_level', 'enum')
				RETURNING id::text""", String.class);
		this.jdbc.update("UPDATE continuum_model SET continuum_level_property_id = ?::uuid", own);
		JsonNode outcome = this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + CONTINUUM + "/import",
				null, this.admin));
		assertThat(outcome.path("continuumModelFilled").valueStream().map(JsonNode::asString))
			.containsExactly("abb", "sbb", "refines", "implements", "instanceOf", "conformsTo", "industry",
					"governanceStatus", "prohibitedStatus", "pattern", "referenceArchitecture", "composedOf",
					"relatedTo", "problem", "architectureGovernanceStatus", "approvedStatus", "trmCategory", "classifiedIn",
					"preferredStandard", "acceptedAlternative", "deprecatedOption", "evaluationCriteria", "lastReviewed");
		JsonNode model = this.api.ok(this.api.get(ContinuumFixture.MODEL, this.franz));
		assertThat(model.path("continuumLevel").path("propertyName").asString()).isEqualTo("Level");
		assertThat(model.path("industryLevel").path("enumValueId").isNull()).isTrue();
		assertThat(model.path("abb").path("metatypeName").asString()).isEqualTo("Architecture Building Block");
		// back to the package for the following tests
		this.jdbc.update("UPDATE continuum_model SET continuum_level_property_id = ?::uuid, industry_level_value_id = ?::uuid",
				this.fixture.property("Continuum Level"), this.fixture.value("Continuum Level", "industry"));
	}

	/** the part and what it names: a metatype or property outside the package, or one of the wrong kind */
	@ParameterizedTest
	@CsvSource({ "abb, other element", "sbb, own connection", "refines, other connection", "implements, own element",
			"instanceOf, own element", "conformsTo, other element", "continuumLevel, own string property",
			"industry, own enum property", "governanceStatus, other enum property", "industryLevel, other value",
			"prohibitedStatus, own value of another property", "pattern, other element",
			"referenceArchitecture, own connection", "composedOf, other element", "relatedTo, own element",
			"problem, own enum property", "architectureGovernanceStatus, own string property",
			"approvedStatus, own value of another property", "trmCategory, other element", "classifiedIn, own element",
			"preferredStandard, other connection", "acceptedAlternative, own element", "deprecatedOption, other element",
			"evaluationCriteria, own enum property", "lastReviewed, own string property" })
	@Order(7)
	void aPackageNamingAnElementOutsideItselfOrOfTheWrongKindIsRejected(String part, String what) {
		int metatypes = count("SELECT count(*) FROM metatypes");
		String packageId = "test-continuum-" + part.toLowerCase(java.util.Locale.ROOT) + what.replace(' ', '-');
		String tag = Integer.toHexString(packageId.hashCode() & 0xffff);
		ObjectNode pkg = Api.object();
		pkg.put("formatVersion", "1.0").put("exportedAt", "2026-12-10T00:00:00Z").put("packageId", packageId)
			.put("packageVersion", "1.0.0").put("publisher", "Test");
		pkg.putArray("propertyCategories");
		String ownEnum = uuid(packageId + "/enum");
		String ownString = uuid(packageId + "/string");
		String ownValue = uuid(packageId + "/value");
		String otherValueOwner = uuid(packageId + "/enum2");
		ArrayNode properties = pkg.putArray("propertyDefinitions");
		properties.add(Api.object().put("id", ownEnum).put("name", "Own Enum " + tag).put("dataType", "enum")
			.<ObjectNode>set("enumValues", JsonMapper.shared().createArrayNode()
				.add(Api.object().put("id", ownValue).put("value", "v").put("sortOrder", 0))));
		properties.add(Api.object().put("id", ownString).put("name", "Own String " + tag).put("dataType", "string"));
		properties.add(Api.object().put("id", otherValueOwner).put("name", "Own Enum Two " + tag).put("dataType", "enum")
			.<ObjectNode>set("enumValues", JsonMapper.shared().createArrayNode()
				.add(Api.object().put("id", uuid(packageId + "/value2")).put("value", "w").put("sortOrder", 0))));
		String own = uuid(packageId + "/element");
		String ownConnection = uuid(packageId + "/connection");
		pkg.putArray("metatypes")
			.add(Api.object().put("id", own).put("name", "Own Element " + tag).put("abbreviation", "TE").put("sortOrder", 1)
				.put("isConnection", false))
			.add(Api.object().put("id", ownConnection).put("name", "Own Connection " + tag).put("abbreviation", "TC")
				.put("sortOrder", 2).put("isConnection", true));
		ObjectNode model = pkg.putObject("continuumModel");
		switch (what) {
			case "other element" -> model.put(part, this.fixture.metatype("Application Component"));
			case "other connection" -> model.put(part, this.fixture.metatype("Data Flow"));
			case "own connection" -> model.put(part, ownConnection);
			case "own element" -> model.put(part, own);
			case "own string property" -> model.put(part, ownString);
			case "own enum property" -> model.put(part, ownEnum);
			case "other enum property" -> model.put(part, this.fixture.property("Maturity Level"));
			case "other value" -> {
				model.put("continuumLevel", ownEnum);
				model.put(part, this.fixture.value("Maturity Level", "established"));
			}
			default -> {
				model.put("approvedStatus".equals(part) ? "architectureGovernanceStatus" : "governanceStatus", ownEnum);
				model.put(part, uuid(packageId + "/value2"));
			}
		}
		MvcTestResult result = this.api.post("/api/v1/metamodel/import", pkg, this.admin);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("/continuumModel/" + part);
		assertThat(count("SELECT count(*) FROM metatypes")).isEqualTo(metatypes);
	}

	// the types of the package

	/** the connection, its source and target type, the status and the code */
	@ParameterizedTest
	@CsvSource({ "Implements, Solution Building Block, Architecture Building Block, 200, -",
			"Refines, Architecture Building Block, Architecture Building Block, 200, -",
			"Refines, Solution Building Block, Solution Building Block, 422, SOURCE_NOT_ALLOWED",
			"Refines, Architecture Building Block, Solution Building Block, 422, TARGET_NOT_ALLOWED",
			"Implements, Architecture Building Block, Architecture Building Block, 422, SOURCE_NOT_ALLOWED",
			"Implements, Solution Building Block, Solution Building Block, 422, TARGET_NOT_ALLOWED",
			"Instance Of, Application Component, Solution Building Block, 200, -",
			"Instance Of, Application Component, Architecture Building Block, 422, TARGET_NOT_ALLOWED",
			"Conforms To, Application Component, Architecture Building Block, 200, -",
			"Conforms To, Application Component, Solution Building Block, 422, TARGET_NOT_ALLOWED",
			"Composed Of, Reference Architecture, Architecture Building Block, 200, -",
			"Composed Of, Reference Architecture, Architecture Pattern, 200, -",
			"Composed Of, Reference Architecture, Solution Building Block, 422, TARGET_NOT_ALLOWED",
			"Composed Of, Architecture Pattern, Architecture Building Block, 422, SOURCE_NOT_ALLOWED",
			"Related To, Architecture Pattern, Architecture Pattern, 200, -",
			"Related To, Architecture Building Block, Architecture Pattern, 422, SOURCE_NOT_ALLOWED",
			"Related To, Architecture Pattern, Architecture Building Block, 422, TARGET_NOT_ALLOWED",
			"Preferred Standard, TRM Category, Solution Building Block, 200, -",
			"Preferred Standard, Application Component, Solution Building Block, 422, SOURCE_NOT_ALLOWED",
			"Preferred Standard, TRM Category, Architecture Building Block, 422, TARGET_NOT_ALLOWED",
			"Accepted Alternative, TRM Category, Solution Building Block, 200, -",
			"Accepted Alternative, Application Component, Solution Building Block, 422, SOURCE_NOT_ALLOWED",
			"Accepted Alternative, TRM Category, Architecture Building Block, 422, TARGET_NOT_ALLOWED",
			"Deprecated Option, TRM Category, Solution Building Block, 200, -",
			"Deprecated Option, Application Component, Solution Building Block, 422, SOURCE_NOT_ALLOWED",
			"Deprecated Option, TRM Category, Architecture Building Block, 422, TARGET_NOT_ALLOWED",
			"Classified In, Application Component, TRM Category, 200, -",
			"Classified In, Architecture Building Block, TRM Category, 200, -",
			"Classified In, Application Component, Architecture Building Block, 422, TARGET_NOT_ALLOWED",
			"Classified In, Application Component, Solution Building Block, 422, TARGET_NOT_ALLOWED" })
	@Order(8)
	void theConnectionTypesAllowTheirEndpointsOnly(String connection, String source, String target, int status,
			String code) {
		int from = entity(source);
		int to = entity(target);
		MvcTestResult result = this.api.writeConnection(this.anna, this.fixture.metatype(connection), from, to);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(Api.content(result)).contains(code);
		}
	}

	@Test
	@Order(9)
	void anSbbWithoutAGovernanceStatusIsRejectedAndAnAbbWithItsMandatoryValuesIsStored() {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(this.fixture.sbbItem("No status " + Api.id(), null));
		MvcTestResult missing = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(missing)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(missing)).containsExactly("MANDATORY_MISSING");
		assertThat(Api.content(missing)).contains("SBB Governance Status");
		assertThat(this.fixture.abb("Enterprise IAM " + Api.id())).isPositive();
		assertThat(this.fixture.sbb("Keycloak " + Api.id(), "approved")).isPositive();
	}

	/** the property, the kind of building block, its limit */
	@ParameterizedTest
	@CsvSource({ "Industry, abb, 100", "Specifications, abb, 10000", "Vendor, sbb, 255", "Product Version, sbb, 100",
			"Evaluation Notes, sbb, 3000", "Pattern Problem, pattern, 3000", "Pattern Solution, pattern, 5000",
			"Pattern Context, pattern, 2000", "Pattern Consequences, pattern, 2000", "Evaluation Criteria, trm, 2000" })
	@Order(10)
	void theTextPropertiesTakeTheirLimitAndRefuseOneMoreCharacter(String property, String kind, int limit) {
		for (int length : new int[] { limit, limit + 1 }) {
			ObjectNode item = "abb".equals(kind) ? this.fixture.abbItem("Limit " + Api.id(), "organization", null)
					: "trm".equals(kind) ? Api.object().put("name", "Limit " + Api.id()).put("metatypeId",
							this.fixture.metatype("TRM Category")).<ObjectNode>set("properties",
									JsonMapper.shared().createArrayNode())
					: "pattern".equals(kind) ? this.fixture.patternItem("Limit " + Api.id(),
							"Pattern Problem".equals(property) ? null : "problem", null)
							: this.fixture.sbbItem("Limit " + Api.id(), "approved");
			((ArrayNode) item.path("properties")).add(this.fixture.property(property, "x".repeat(length)));
			ObjectNode body = Api.object().put("atomic", true);
			body.putArray("entities").add(item);
			MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
			if (length == limit) {
				assertThat(Api.status(result)).as(() -> property + " " + Api.content(result)).isEqualTo(200);
			}
			else {
				assertThat(Api.status(result)).isEqualTo(422);
				assertThat(ContinuumFixture.codes(result)).containsExactly("INVALID_VALUE");
				assertThat(ContinuumFixture.fields(result).get(0)).endsWith(".value");
			}
		}
	}

	@Test
	@Order(11)
	void aDiagramOfTheViewpointPlacesAnAbbAndAnSbbAndConnectsThemByImplements() {
		int abb = this.fixture.abb("Shown ABB " + Api.id());
		int sbb = this.fixture.sbb("Shown SBB " + Api.id(), "approved");
		String viewpoint = this.jdbc.queryForObject("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'",
				String.class);
		String diagram = this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Continuum " + Api.id()).put("viewpointId", viewpoint), this.anna))
			.path("id")
			.asString();
		ObjectNode body = Api.object();
		ArrayNode shapes = body.putArray("shapes");
		String abbShape = Api.id();
		String sbbShape = Api.id();
		shapes.add(Api.object().put("id", abbShape).put("entityId", abb).put("x", BigDecimal.ZERO).put("y", BigDecimal.ZERO)
			.put("width", BigDecimal.valueOf(100)).put("height", BigDecimal.valueOf(60)));
		shapes.add(Api.object().put("id", sbbShape).put("entityId", sbb).put("x", BigDecimal.valueOf(200))
			.put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(100)).put("height", BigDecimal.valueOf(60)));
		String key = Api.id();
		body.putArray("newConnections").add(Api.object().put("key", key).put("metatypeId",
				this.fixture.metatype("Implements")));
		body.putArray("edges").add(Api.object().put("id", Api.id()).put("newConnectionKey", key)
			.put("sourceShapeId", sbbShape).put("targetShapeId", abbShape).put("routing", "straight")
			.<ObjectNode>set("points", JsonMapper.shared().createArrayNode()));
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
		JsonNode view = this.api.ok(this.api.put("/api/v1/views/diagrams/" + diagram, body, this.anna,
				"\"" + version + "\""));
		assertThat(view.path("shapes")).hasSize(2);
		assertThat(view.path("edges")).hasSize(1);
		assertThat(count("SELECT count(*) FROM entity_connections c JOIN entities e ON e.id = c.entity_id "
				+ "JOIN metatypes m ON m.id = e.metatype_id WHERE m.name = 'Implements' AND c.source_entity_id = " + sbb
				+ " AND c.target_entity_id = " + abb)).isOne();
	}

	// helpers

	private int entity(String metatype) {
		return switch (metatype) {
			case "Architecture Building Block" -> this.fixture.abb("ABB " + Api.id());
			case "Solution Building Block" -> this.fixture.sbb("SBB " + Api.id(), "approved");
			case "Architecture Pattern" -> this.fixture.pattern("Pattern " + Api.id());
			case "Reference Architecture" -> this.fixture.reference("Reference " + Api.id(), "proposed");
			default -> this.api.entity(this.anna, this.fixture.metatype(metatype), metatype + " " + Api.id());
		};
	}

	private static String uuid(String seed) {
		return java.util.UUID.nameUUIDFromBytes(seed.getBytes()).toString();
	}

	private int count(String sql) {
		return this.jdbc.queryForObject(sql, Integer.class);
	}

	private int audits() {
		return count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.continuum-model-updated'");
	}

	private JsonNode auditDetails() {
		return JsonMapper.shared().readTree(this.jdbc.queryForObject(
				"SELECT details::text FROM audit.events WHERE event_type = 'metamodel.continuum-model-updated' "
						+ "ORDER BY id DESC LIMIT 1", String.class));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-package").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
