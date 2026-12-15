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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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

/**
 * Spec continuum/continuum-model, requirement "Continuum model setting" (us-107-continuum-building-blocks D2): the
 * eleven parts, their kind, the value parts that belong to a property, the version, the permissions, the lock mode,
 * the audit and the deletion of a metatype. Own database; the tests rely on their order.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ContinuumModelTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String PATH = "/api/v1/metamodel/continuum-model";

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final String[] PARTS = { "abb", "sbb", "refines", "implements", "instanceOf", "conformsTo",
			"continuumLevel", "industryLevel", "industry", "governanceStatus", "prohibitedStatus", "pattern",
			"referenceArchitecture", "composedOf", "relatedTo", "problem", "architectureGovernanceStatus",
			"approvedStatus", "deprecatedStatus", "trmCategory", "classifiedIn", "preferredStandard", "acceptedAlternative",
			"deprecatedOption", "evaluationCriteria", "lastReviewed" };

	private static final AtomicInteger sequence = new AtomicInteger();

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
	}

	@Test
	@Order(1)
	void theSettingStartsEmptyAndAnEntityReaderReadsIt() {
		MvcTestResult result = this.api.get(PATH, this.franz);
		JsonNode model = this.api.ok(result);
		for (String part : PARTS) {
			assertThat(model.path(part).isObject()).as(part).isTrue();
			assertThat(model.path(part).properties().stream().filter((e) -> e.getKey().endsWith("Id")
					|| e.getKey().equals("metatypeId")).allMatch((e) -> e.getValue().isNull())).as(part).isTrue();
		}
		assertThat(model.path("version").asInt()).isEqualTo(1);
		assertThat(Api.etag(result)).isEqualTo("\"1\"");
	}

	@Test
	@Order(2)
	void aMetamodelAdministratorReadsItToo() {
		assertThat(Api.status(this.api.get(PATH, this.admin))).isEqualTo(200);
	}

	@Test
	@Order(3)
	void aPersonWithoutEntityReadOrMetamodelWriteCannotReadIt() {
		TestSession none = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithoutRole();
		assertThat(Api.status(this.api.get(PATH, none))).isEqualTo(403);
	}

	/** part, what the part names (element, connection, enum, text, string, value) */
	@ParameterizedTest
	@CsvSource({ "abb, element", "sbb, element", "refines, connection", "implements, connection",
			"instanceOf, connection", "conformsTo, connection", "continuumLevel, enum", "industry, string",
			"industry, text", "governanceStatus, enum", "pattern, element", "referenceArchitecture, element",
			"composedOf, connection", "relatedTo, connection", "problem, string", "problem, text",
			"architectureGovernanceStatus, enum", "trmCategory, element", "classifiedIn, connection",
			"preferredStandard, connection", "acceptedAlternative, connection", "deprecatedOption, connection",
			"evaluationCriteria, string", "evaluationCriteria, text", "lastReviewed, date" })
	@Order(4)
	void eachPartTakesAnElementOfItsKind(String part, String kind) {
		String id = element(kind, part + " " + kind);
		JsonNode model = this.api.ok(this.api.put(PATH, Api.object().put(part, id), this.admin, "\"" + version() + "\""));
		assertThat(model.path(part).properties().stream().filter((e) -> !e.getKey().endsWith("Name")).findFirst()
			.orElseThrow().getValue().asString()).isEqualTo(id);
		assertThat(auditDetails().path("parts").path(part).path("new").asString()).isEqualTo(id);
		clear();
	}

	/** part, what is set instead (the wrong kind) */
	@ParameterizedTest
	@CsvSource({ "abb, connection", "sbb, connection", "refines, element", "implements, element", "instanceOf, element",
			"conformsTo, element", "continuumLevel, string", "continuumLevel, text", "industry, enum",
			"industry, integer", "governanceStatus, string", "governanceStatus, text", "pattern, connection",
			"referenceArchitecture, connection", "composedOf, element", "relatedTo, element", "problem, enum",
			"problem, integer", "architectureGovernanceStatus, string", "architectureGovernanceStatus, text",
			"trmCategory, connection", "classifiedIn, element", "preferredStandard, element",
			"acceptedAlternative, element", "deprecatedOption, element", "evaluationCriteria, enum",
			"evaluationCriteria, integer", "lastReviewed, string", "lastReviewed, text", "lastReviewed, enum" })
	@Order(5)
	void anElementOfTheWrongKindIsRejectedNamingThePart(String part, String kind) {
		int version = version();
		MvcTestResult result = this.api.put(PATH, Api.object().put(part, element(kind, "wrong " + part + " " + kind)),
				this.admin, "\"" + version + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).contains(part);
		assertThat(version()).isEqualTo(version);
	}

	@ParameterizedTest
	@CsvSource({ "abb", "refines", "continuumLevel", "industry", "industryLevel", "prohibitedStatus", "pattern",
			"referenceArchitecture", "composedOf", "relatedTo", "problem", "architectureGovernanceStatus",
			"approvedStatus", "deprecatedStatus", "trmCategory", "classifiedIn", "preferredStandard",
			"acceptedAlternative", "deprecatedOption", "evaluationCriteria", "lastReviewed" })
	@Order(6)
	void anUnknownIdIsRejectedNamingThePart(String part) {
		int version = version();
		ObjectNodeBuilder body = new ObjectNodeBuilder();
		if (part.equals("industryLevel")) {
			body.put("continuumLevel", element("enum", "known level"));
		}
		if (part.equals("prohibitedStatus") || part.equals("deprecatedStatus")) {
			body.put("governanceStatus", element("enum", "known status"));
		}
		if (part.equals("approvedStatus")) {
			body.put("architectureGovernanceStatus", element("enum", "known architecture status"));
		}
		MvcTestResult result = this.api.put(PATH, body.put(part, Api.id()).node(), this.admin, "\"" + version + "\"");
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).contains(part);
		assertThat(version()).isEqualTo(version);
	}

	@Test
	@Order(7)
	void aValueOfAnotherPropertyIsRejectedAndAValueOfTheLevelIsAccepted() {
		String level = element("enum", "Level A");
		String status = element("enum", "Status A");
		String statusValue = value(status, "prohibited");
		String levelValue = value(level, "industry");
		int version = version();
		MvcTestResult wrong = this.api.put(PATH,
				Api.object().put("continuumLevel", level).put("industryLevel", statusValue), this.admin,
				"\"" + version + "\"");
		assertThat(Api.status(wrong)).isEqualTo(422);
		assertThat(Api.body(wrong).path("invalidFields").valueStream().map(JsonNode::asString))
			.contains("industryLevel");
		assertThat(version()).isEqualTo(version);
		JsonNode right = this.api.ok(this.api.put(PATH,
				Api.object().put("continuumLevel", level).put("industryLevel", levelValue), this.admin,
				"\"" + version + "\""));
		assertThat(right.path("industryLevel").path("value").asString()).isEqualTo("industry");
		assertThat(right.path("continuumLevel").path("propertyName").asString()).startsWith("Level A");
		JsonNode both = this.api.ok(this.api.put(PATH,
				Api.object().put("continuumLevel", level).put("industryLevel", levelValue)
					.put("governanceStatus", status).put("prohibitedStatus", statusValue),
				this.admin, "\"" + version() + "\""));
		assertThat(both.path("prohibitedStatus").path("value").asString()).isEqualTo("prohibited");
		clear();
	}

	/** the value part that is set while its property part is unset */
	@ParameterizedTest
	@CsvSource({ "industryLevel, continuumLevel", "prohibitedStatus, governanceStatus",
			"approvedStatus, architectureGovernanceStatus", "deprecatedStatus, governanceStatus" })
	@Order(8)
	void aValuePartWithoutItsPropertyIsRejectedNamingThePart(String part, String property) {
		String owner = element("enum", "Owner of " + part);
		String value = value(owner, "some");
		int version = version();
		MvcTestResult result = this.api.put(PATH, Api.object().put(part, value), this.admin, "\"" + version + "\"");
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).contains(part);
		assertThat(version()).isEqualTo(version);
	}

	@Test
	@Order(9)
	void theSameMetatypeForAbbAndSbbIsRejectedNamingSbb() {
		String type = element("element", "Building Block");
		int version = version();
		MvcTestResult result = this.api.put(PATH, Api.object().put("abb", type).put("sbb", type), this.admin,
				"\"" + version + "\"");
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).contains("sbb");
		assertThat(version()).isEqualTo(version);
	}

	/** the two parts that name the same metatype, and the part the 422 names (the later one in the order abb, sbb, pattern, referenceArchitecture) */
	@ParameterizedTest
	@CsvSource({ "abb, pattern, pattern", "pattern, referenceArchitecture, referenceArchitecture",
			"sbb, referenceArchitecture, referenceArchitecture", "abb, referenceArchitecture, referenceArchitecture",
			"sbb, pattern, pattern", "abb, sbb, sbb" })
	@Order(9)
	void theSameMetatypeForTwoBuildingBlockKindsIsRejectedNamingTheLaterPart(String first, String second,
			String named) {
		String type = element("element", "Shared " + first + " " + second);
		int version = version();
		MvcTestResult result = this.api.put(PATH, Api.object().put(first, type).put(second, type), this.admin,
				"\"" + version + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).containsExactly(named);
		assertThat(version()).isEqualTo(version);
	}

	/** the part that names the same metatype as another, and the part the 422 names (the later one) */
	@ParameterizedTest
	@CsvSource({ "abb, trmCategory", "sbb, trmCategory", "pattern, trmCategory", "referenceArchitecture, trmCategory",
			"preferredStandard, acceptedAlternative", "preferredStandard, deprecatedOption",
			"acceptedAlternative, deprecatedOption" })
	@Order(9)
	void aTrmPartEqualToAnotherOfItsGroupIsRejectedNamingTheLaterPart(String first, String second) {
		boolean connections = first.endsWith("Standard") || first.endsWith("Alternative");
		String type = element(connections ? "connection" : "element", "Shared " + first + " " + second);
		int version = version();
		MvcTestResult result = this.api.put(PATH, Api.object().put(first, type).put(second, type), this.admin,
				"\"" + version + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).containsExactly(second);
		assertThat(version()).isEqualTo(version);
	}

	@Test
	@Order(9)
	void fourDistinctElementMetatypesAreAccepted() {
		JsonNode model = this.api.ok(this.api.put(PATH,
				Api.object()
					.put("abb", element("element", "Four abb"))
					.put("sbb", element("element", "Four sbb"))
					.put("pattern", element("element", "Four pattern"))
					.put("referenceArchitecture", element("element", "Four reference")),
				this.admin, "\"" + version() + "\""));
		assertThat(model.path("pattern").path("metatypeId").isNull()).isFalse();
		clear();
	}

	@Test
	@Order(9)
	void theApprovedValueOfTheArchitectureStatusIsAcceptedAndOneOfTheSbbStatusIsRejected() {
		String architecture = element("enum", "Architecture status");
		String sbbStatus = element("enum", "Sbb status");
		String approvedOfArchitecture = value(architecture, "approved");
		String approvedOfSbb = value(sbbStatus, "approved");
		int version = version();
		MvcTestResult wrong = this.api.put(PATH,
				Api.object().put("architectureGovernanceStatus", architecture).put("approvedStatus", approvedOfSbb),
				this.admin, "\"" + version + "\"");
		assertThat(Api.status(wrong)).isEqualTo(422);
		assertThat(Api.body(wrong).path("invalidFields").valueStream().map(JsonNode::asString))
			.containsExactly("approvedStatus");
		assertThat(version()).isEqualTo(version);
		JsonNode right = this.api.ok(this.api.put(PATH,
				Api.object().put("architectureGovernanceStatus", architecture).put("approvedStatus",
						approvedOfArchitecture),
				this.admin, "\"" + version + "\""));
		assertThat(right.path("approvedStatus").path("value").asString()).isEqualTo("approved");
		assertThat(right.path("architectureGovernanceStatus").path("propertyName").asString())
			.startsWith("Architecture status");
		clear();
	}

	@Test
	@Order(9)
	void theDeprecatedValueOfTheSbbStatusIsAcceptedAuditedAndOneOfAnotherPropertyIsRejected() {
		String sbbStatus = element("enum", "Deprecated sbb status");
		String otherStatus = element("enum", "Deprecated other status");
		String deprecated = value(sbbStatus, "deprecated");
		String ofOther = value(otherStatus, "deprecated");
		int version = version();
		int audits = audits();
		MvcTestResult wrong = this.api.put(PATH,
				Api.object().put("governanceStatus", sbbStatus).put("deprecatedStatus", ofOther), this.admin,
				"\"" + version + "\"");
		assertThat(Api.status(wrong)).isEqualTo(422);
		assertThat(Api.body(wrong).path("invalidFields").valueStream().map(JsonNode::asString))
			.containsExactly("deprecatedStatus");
		assertThat(version()).isEqualTo(version);
		assertThat(audits()).isEqualTo(audits);
		JsonNode right = this.api.ok(this.api.put(PATH,
				Api.object().put("governanceStatus", sbbStatus).put("deprecatedStatus", deprecated), this.admin,
				"\"" + version + "\""));
		assertThat(right.path("deprecatedStatus").path("value").asString()).isEqualTo("deprecated");
		assertThat(this.api.ok(this.api.get(PATH, this.franz)).path("deprecatedStatus").path("enumValueId")
			.asString()).isEqualTo(deprecated);
		assertThat(audits()).isEqualTo(audits + 1);
		assertThat(auditDetails().path("parts").path("deprecatedStatus").path("new").asString()).isEqualTo(deprecated);
		// an unchanged write keeps the version and audits nothing
		int saved = version();
		JsonNode unchanged = this.api.ok(this.api.put(PATH,
				Api.object().put("governanceStatus", sbbStatus).put("deprecatedStatus", deprecated), this.admin,
				"\"" + saved + "\""));
		assertThat(unchanged.path("version").asInt()).isEqualTo(saved);
		assertThat(audits()).isEqualTo(audits + 1);
		clear();
	}

	@Test
	@Order(9)
	void theDeprecatedValueMustDifferFromTheProhibitedValueAndNothingChanges() {
		String sbbStatus = element("enum", "Same sbb status");
		String prohibited = value(sbbStatus, "prohibited");
		String other = value(sbbStatus, "deprecated");
		int version = version();
		int audits = audits();
		MvcTestResult same = this.api.put(PATH, Api.object().put("governanceStatus", sbbStatus)
			.put("prohibitedStatus", prohibited).put("deprecatedStatus", prohibited), this.admin,
				"\"" + version + "\"");
		assertThat(Api.status(same)).as(() -> Api.content(same)).isEqualTo(422);
		assertThat(Api.body(same).path("invalidFields").valueStream().map(JsonNode::asString))
			.containsExactly("deprecatedStatus");
		assertThat(Api.body(same).path("detail").asString())
			.isEqualTo("The deprecated and the prohibited value must differ.");
		assertThat(version()).isEqualTo(version);
		assertThat(audits()).isEqualTo(audits);
		JsonNode distinct = this.api.ok(this.api.put(PATH, Api.object().put("governanceStatus", sbbStatus)
			.put("prohibitedStatus", prohibited).put("deprecatedStatus", other), this.admin, "\"" + version + "\""));
		assertThat(distinct.path("prohibitedStatus").path("value").asString()).isEqualTo("prohibited");
		assertThat(distinct.path("deprecatedStatus").path("value").asString()).isEqualTo("deprecated");
		clear();
	}

	@Test
	@Order(14)
	void theDeprecatedValueIsUnsetAloneWhenItsValueIsDeletedAndWithItsProperty() throws Exception {
		String status = element("enum", "Doomed sbb status");
		String prohibited = value(status, "prohibited");
		String deprecated = value(status, "deprecated");
		this.api.ok(this.api.put(PATH, Api.object().put("governanceStatus", status).put("prohibitedStatus", prohibited)
			.put("deprecatedStatus", deprecated), this.admin, "\"" + version() + "\""));
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("DELETE FROM property_enum_values WHERE id = '" + deprecated + "'");
			JsonNode afterValue = this.api.ok(this.api.get(PATH, this.franz));
			assertThat(afterValue.path("deprecatedStatus").path("enumValueId").isNull()).isTrue();
			assertThat(afterValue.path("prohibitedStatus").path("enumValueId").asString()).isEqualTo(prohibited);
			String again = value(status, "deprecated");
			this.api.ok(this.api.put(PATH, Api.object().put("governanceStatus", status)
				.put("prohibitedStatus", prohibited).put("deprecatedStatus", again), this.admin,
					"\"" + version() + "\""));
			statement.executeUpdate("DELETE FROM property_enum_values WHERE property_def_id = '" + status + "'");
			statement.executeUpdate("DELETE FROM property_definitions WHERE id = '" + status + "'");
		}
		JsonNode afterProperty = this.api.ok(this.api.get(PATH, this.franz));
		assertThat(afterProperty.path("governanceStatus").path("propertyDefId").isNull()).isTrue();
		assertThat(afterProperty.path("prohibitedStatus").path("enumValueId").isNull()).isTrue();
		assertThat(afterProperty.path("deprecatedStatus").path("enumValueId").isNull()).isTrue();
	}

	@Test
	@Order(10)
	void aWriteThatChangesNothingKeepsTheVersionAndWritesNoAudit() {
		String flow = element("connection", "Refines kept");
		this.api.ok(this.api.put(PATH, Api.object().put("refines", flow), this.admin, "\"" + version() + "\""));
		int version = version();
		int audits = audits();
		JsonNode model = this.api.ok(this.api.put(PATH, Api.object().put("refines", flow), this.admin,
				"\"" + version + "\""));
		assertThat(model.path("version").asInt()).isEqualTo(version);
		assertThat(audits()).isEqualTo(audits);
	}

	@Test
	@Order(11)
	void aStaleVersionIsRejectedWith412AndNoVersionWith428() {
		int version = version();
		MvcTestResult stale = this.api.put(PATH, Api.object(), this.admin, "\"" + (version - 1) + "\"");
		assertThat(Api.status(stale)).isEqualTo(412);
		MvcTestResult missing = this.api.put(PATH, Api.object(), this.admin, null);
		assertThat(Api.status(missing)).isEqualTo(428);
		assertThat(version()).isEqualTo(version);
		assertThat(this.jdbc.queryForObject("SELECT refines_metatype_id IS NOT NULL FROM continuum_model",
				Boolean.class)).isTrue();
	}

	@Test
	@Order(12)
	void aHolderOfEntityWriteOnlyCannotChangeItWritesNoAuditButReadsIt() {
		int version = version();
		int audits = audits();
		MvcTestResult result = this.api.put(PATH, Api.object(), this.anna, "\"" + version + "\"");
		assertThat(Api.status(result)).isEqualTo(403);
		assertThat(version()).isEqualTo(version);
		assertThat(audits()).isEqualTo(audits);
		assertThat(Api.status(this.api.get(PATH, this.anna))).isEqualTo(200);
	}

	@Test
	@Order(13)
	void anImportOnlyInstanceRejectsAChangeWithMetamodelLocked() {
		int version = version();
		this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE id = ?::uuid", INSTANCE);
		try {
			MvcTestResult result = this.api.put(PATH, Api.object(), this.admin, "\"" + version + "\"");
			assertThat(Api.status(result)).isEqualTo(403);
			assertThat(Api.content(result)).contains("metamodel-locked");
			assertThat(version()).isEqualTo(version);
			assertThat(Api.status(this.api.get(PATH, this.franz))).isEqualTo(200);
		}
		finally {
			this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'gui-and-import' WHERE id = ?::uuid",
					INSTANCE);
		}
	}

	@Test
	@Order(14)
	void thePartBecomesUnsetWhenItsMetatypeIsDeleted() {
		String type = element("connection", "Short-lived refines");
		this.api.ok(this.api.put(PATH, Api.object().put("refines", type), this.admin, "\"" + version() + "\""));
		MvcTestResult deleted = this.api.call(org.springframework.http.HttpMethod.DELETE,
				"/api/v1/metamodel/metatypes/" + type, null, this.admin, "\"1\"");
		assertThat(Api.status(deleted)).as(() -> Api.content(deleted)).isEqualTo(204);
		JsonNode model = this.api.ok(this.api.get(PATH, this.franz));
		assertThat(model.path("refines").path("metatypeId").isNull()).isTrue();
	}

	/** the part, what it names (metatype, property) and the part that is unset with it */
	@ParameterizedTest
	@CsvSource({ "pattern, element", "referenceArchitecture, element", "composedOf, connection",
			"relatedTo, connection", "problem, text", "architectureGovernanceStatus, enum", "trmCategory, element",
			"classifiedIn, connection", "preferredStandard, connection", "acceptedAlternative, connection",
			"deprecatedOption, connection", "evaluationCriteria, text", "lastReviewed, date" })
	@Order(14)
	void aNewPartBecomesUnsetWhenWhatItNamesIsDeleted(String part, String kind) throws Exception {
		String id = element(kind, "Doomed " + part);
		this.api.ok(this.api.put(PATH, Api.object().put(part, id), this.admin, "\"" + version() + "\""));
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate(("element".equals(kind) || "connection".equals(kind))
					? "DELETE FROM metatypes WHERE id = '" + id + "'"
					: "DELETE FROM property_definitions WHERE id = '" + id + "'");
		}
		JsonNode model = this.api.ok(this.api.get(PATH, this.franz));
		assertThat(model.path(part).properties().stream().filter((e) -> !e.getKey().endsWith("Name")).findFirst()
			.orElseThrow().getValue().isNull()).isTrue();
	}

	@Test
	@Order(14)
	void theApprovedValueIsUnsetWithItsPropertyAndAloneWhenItsValueIsDeleted() throws Exception {
		String status = element("enum", "Doomed architecture status");
		String approved = value(status, "approved");
		this.api.ok(this.api.put(PATH,
				Api.object().put("architectureGovernanceStatus", status).put("approvedStatus", approved), this.admin,
				"\"" + version() + "\""));
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("DELETE FROM property_enum_values WHERE id = '" + approved + "'");
			JsonNode afterValue = this.api.ok(this.api.get(PATH, this.franz));
			assertThat(afterValue.path("approvedStatus").path("enumValueId").isNull()).isTrue();
			assertThat(afterValue.path("architectureGovernanceStatus").path("propertyDefId").asString())
				.isEqualTo(status);
			String again = value(status, "approved");
			this.api.ok(this.api.put(PATH,
					Api.object().put("architectureGovernanceStatus", status).put("approvedStatus", again), this.admin,
					"\"" + version() + "\""));
			statement.executeUpdate("DELETE FROM property_enum_values WHERE property_def_id = '" + status + "'");
			statement.executeUpdate("DELETE FROM property_definitions WHERE id = '" + status + "'");
		}
		JsonNode afterProperty = this.api.ok(this.api.get(PATH, this.franz));
		assertThat(afterProperty.path("architectureGovernanceStatus").path("propertyDefId").isNull()).isTrue();
		assertThat(afterProperty.path("approvedStatus").path("enumValueId").isNull()).isTrue();
	}

	@Test
	@Order(15)
	void thePartsBecomeUnsetWhenTheirPropertyOrValueIsDeleted() throws Exception {
		String level = element("enum", "Doomed level");
		String levelValue = value(level, "industry");
		String status = element("enum", "Doomed status");
		String prohibited = value(status, "prohibited");
		this.api.ok(this.api.put(PATH, Api.object().put("continuumLevel", level).put("industryLevel", levelValue)
			.put("governanceStatus", status).put("prohibitedStatus", prohibited), this.admin, "\"" + version() + "\""));
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("DELETE FROM property_enum_values WHERE id = '" + prohibited + "'");
			JsonNode afterValue = this.api.ok(this.api.get(PATH, this.franz));
			assertThat(afterValue.path("prohibitedStatus").path("enumValueId").isNull()).isTrue();
			assertThat(afterValue.path("governanceStatus").path("propertyDefId").asString()).isEqualTo(status);
			statement.executeUpdate("DELETE FROM property_enum_values WHERE property_def_id = '" + level + "'");
			statement.executeUpdate("DELETE FROM property_definitions WHERE id = '" + level + "'");
		}
		JsonNode afterProperty = this.api.ok(this.api.get(PATH, this.franz));
		assertThat(afterProperty.path("continuumLevel").path("propertyDefId").isNull()).isTrue();
		assertThat(afterProperty.path("industryLevel").path("enumValueId").isNull()).isTrue();
	}

	// helpers

	/** Small builder for a request body. */
	private static final class ObjectNodeBuilder {

		private final tools.jackson.databind.node.ObjectNode node = Api.object();

		ObjectNodeBuilder put(String name, String value) {
			this.node.put(name, value);
			return this;
		}

		tools.jackson.databind.node.ObjectNode node() {
			return this.node;
		}

	}

	private void clear() {
		this.jdbc.update("""
				UPDATE continuum_model SET abb_metatype_id = NULL, sbb_metatype_id = NULL, refines_metatype_id = NULL,
				implements_metatype_id = NULL, instance_of_metatype_id = NULL, conforms_to_metatype_id = NULL,
				continuum_level_property_id = NULL, industry_level_value_id = NULL, industry_property_id = NULL,
				governance_status_property_id = NULL, prohibited_status_value_id = NULL, pattern_metatype_id = NULL,
				reference_architecture_metatype_id = NULL, composed_of_metatype_id = NULL,
				related_to_metatype_id = NULL, problem_property_id = NULL,
				architecture_governance_status_property_id = NULL, approved_status_value_id = NULL,
				deprecated_status_value_id = NULL, trm_category_metatype_id = NULL, classified_in_metatype_id = NULL,
				preferred_standard_metatype_id = NULL, accepted_alternative_metatype_id = NULL,
				deprecated_option_metatype_id = NULL, evaluation_criteria_property_id = NULL,
				last_reviewed_property_id = NULL""");
	}

	/** A new element or connection metatype, or a property definition of the data type, as an ID. */
	private String element(String kind, String name) {
		String unique = name + " " + sequence.incrementAndGet();
		return switch (kind) {
			case "element", "connection" -> this.jdbc.queryForObject("""
					INSERT INTO metatypes (config_id, name, is_connection) VALUES (?::uuid, ?, ?) RETURNING id::text""",
					String.class, INSTANCE, unique, "connection".equals(kind));
			default -> this.jdbc.queryForObject("""
					INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES (?, ?, ?)
					RETURNING id::text""", String.class, unique, "p_" + sequence.get() + "_" + UUID.randomUUID()
				.toString()
				.replace("-", "")
				.substring(0, 8), kind);
		};
	}

	private String value(String property, String value) {
		return this.jdbc.queryForObject("""
				INSERT INTO property_enum_values (property_def_id, value) VALUES (?::uuid, ?) RETURNING id::text""",
				String.class, property, value);
	}

	private int version() {
		return this.jdbc.queryForObject("SELECT version FROM continuum_model", Integer.class);
	}

	private int audits() {
		return this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.continuum-model-updated'",
				Integer.class);
	}

	private JsonNode auditDetails() {
		return tools.jackson.databind.json.JsonMapper.shared().readTree(this.jdbc.queryForObject(
				"SELECT details::text FROM audit.events WHERE event_type = 'metamodel.continuum-model-updated' "
						+ "ORDER BY id DESC LIMIT 1", String.class));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-model").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
