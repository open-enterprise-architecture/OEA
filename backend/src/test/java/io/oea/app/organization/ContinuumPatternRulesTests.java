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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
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
 * Specs continuum/architecture-patterns (requirement "Problem of a pattern") and continuum/reference-architectures
 * (requirement "Industry of an industry-level reference architecture") on every write path
 * (us-109-patterns-reference-architectures D4, D5): the batch, the diagram save, the restoring upsert, the version
 * restore, the partial restore and the solution deltas. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumPatternRulesTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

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
		this.fixture.importPackages();
	}

	// Requirement: Problem of a pattern

	/** the path of a write of a new pattern without a problem */
	@ParameterizedTest
	@ValueSource(strings = { "batch", "canvas", "delta" })
	void aNewPatternWithoutAProblemIsRejectedOnEveryPathAndNothingIsStored(String via) {
		String name = "Pattern " + via + " " + Api.id();
		MvcTestResult result = switch (via) {
			case "batch" -> {
				ObjectNode body = Api.object().put("atomic", true);
				body.putArray("entities").add(this.fixture.patternItem(name, null, "a solution"));
				yield this.api.post("/api/v1/entities/batch", body, this.anna);
			}
			case "canvas" -> {
				ObjectNode body = layout();
				String key = Api.id();
				ObjectNode entity = this.fixture.patternItem(name, null, null);
				entity.put("key", key);
				body.putArray("newEntities").add(entity);
				((ArrayNode) body.path("shapes")).add(Api.object().put("id", Api.id()).put("newEntityKey", key)
					.put("x", BigDecimal.ZERO).put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(100))
					.put("height", BigDecimal.valueOf(60)));
				yield save(diagram(), body);
			}
			default -> {
				String solution = this.api.created(this.api.post("/api/v1/solutions",
						Api.object().put("name", "Pattern delta " + Api.id()), this.anna)).path("id").asString();
				ObjectNode delta = Api.object().put("deltaType", "new")
					.put("metatypeId", this.fixture.metatype("Architecture Pattern"))
					.put("name", name);
				delta.putArray("properties").add(this.fixture.property("Pattern Solution", "a solution"));
				MvcTestResult rejected = this.api.post("/api/v1/solutions/" + solution + "/deltas", delta, this.anna);
				assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_deltas WHERE solution_id = ?::uuid",
						Integer.class, solution)).isZero();
				yield rejected;
			}
		};
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("PROBLEM_REQUIRED").contains("Pattern Problem");
		assertThat(Api.content(result)).doesNotContain("MANDATORY_MISSING");
		assertThat(count("SELECT count(*) FROM entities WHERE name = ?", name)).isZero();
	}

	@Test
	void theBatchNamesTheProblemAloneWithItsFieldAndMessage() {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(this.fixture.patternItem("API Gateway " + Api.id(), null, null));
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("PROBLEM_REQUIRED");
		assertThat(ContinuumFixture.fields(result)).containsExactly("entities[0].properties[Pattern Problem]");
		assertThat(ContinuumFixture.messages(result)).containsExactly("Pattern Problem is a mandatory field.");
	}

	/** the problem of a pattern: one character is stored, an empty one is not */
	@ParameterizedTest
	@CsvSource({ "x, true", "'', false" })
	void aProblemOfOneCharacterIsStoredAndAnEmptyOneIsNot(String problem, boolean stored) {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(this.fixture.patternItem("Sidecar " + Api.id(), problem, null));
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(stored ? 200 : 422);
	}

	@Test
	void solutionContextAndConsequencesStayOptional() {
		ObjectNode item = this.fixture.patternItem("Strangler Fig " + Api.id(), "a problem", "a solution");
		((ArrayNode) item.path("properties")).add(this.fixture.property("Pattern Context", "a context"))
			.add(this.fixture.property("Pattern Consequences", "consequences"));
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(item);
		assertThat(Api.status(this.api.post("/api/v1/entities/batch", body, this.anna))).isEqualTo(200);
		ObjectNode only = Api.object().put("atomic", true);
		only.putArray("entities").add(this.fixture.patternItem("Sidecar " + Api.id(), "a problem", null));
		assertThat(Api.status(this.api.post("/api/v1/entities/batch", only, this.anna))).isEqualTo(200);
	}

	/** the path that removes the problem of an existing pattern */
	@ParameterizedTest
	@ValueSource(strings = { "batch", "canvas", "delta" })
	void removingTheProblemIsRejectedAndTheValueStays(String via) {
		String name = "Removal " + via + " " + Api.id();
		int id = this.fixture.pattern(name);
		this.jdbc.update("UPDATE entities SET external_id = ? WHERE id = ?", "pattern:" + id, id);
		MvcTestResult result = switch (via) {
			case "batch" -> {
				ObjectNode item = Api.object().put("name", name).put("externalId", "pattern:" + id)
					.put("metatypeId", this.fixture.metatype("Architecture Pattern"));
				item.putArray("properties").add(this.fixture.property("Pattern Problem", ""));
				ObjectNode body = Api.object().put("atomic", true).put("strategy", "upsert");
				body.putArray("entities").add(item);
				yield this.api.post("/api/v1/entities/batch", body, this.anna);
			}
			case "canvas" -> {
				ObjectNode body = layout();
				shape(body, id, 0, 0);
				ObjectNode update = Api.object().put("entityId", id).put("expectedVersion", version(id));
				update.putArray("properties").add(this.fixture.property("Pattern Problem", ""));
				body.putArray("entityUpdates").add(update);
				yield save(diagram(), body);
			}
			default -> {
				String solution = this.api.created(this.api.post("/api/v1/solutions",
						Api.object().put("name", "Removal delta " + Api.id()), this.anna)).path("id").asString();
				ObjectNode delta = Api.object().put("deltaType", "modified").put("entityId", id);
				delta.putArray("properties").add(this.fixture.property("Pattern Problem", ""));
				yield this.api.post("/api/v1/solutions/" + solution + "/deltas", delta, this.anna);
			}
		};
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("PROBLEM_REQUIRED");
		assertThat(this.jdbc.queryForObject("""
				SELECT value_text FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?::uuid""",
				String.class, id, this.fixture.property("Pattern Problem"))).isEqualTo("A problem to solve");
		assertThat(version(id)).isEqualTo(1);
	}

	@Test
	void editingAProposedPatternCannotRemoveTheProblemAndKeepsItWhenSent() {
		String solution = this.api.created(this.api.post("/api/v1/solutions", Api.object().put("name", "Pattern edit " + Api.id()),
				this.anna)).path("id").asString();
		ObjectNode capture = Api.object().put("deltaType", "new").put("metatypeId", this.fixture.metatype("Architecture Pattern"))
			.put("name", "Edited " + Api.id());
		capture.putArray("properties").add(this.fixture.property("Pattern Problem", "A problem"));
		JsonNode delta = this.api.created(this.api.post("/api/v1/solutions/" + solution + "/deltas", capture, this.anna));
		String path = "/api/v1/solutions/" + solution + "/deltas/" + delta.path("id").asString();
		ObjectNode removal = Api.object().put("name", delta.path("name").asString());
		removal.putArray("properties").add(this.fixture.property("Pattern Problem", ""));
		MvcTestResult rejected = this.api.put(path, removal, this.anna, "\"1\"");
		assertThat(Api.status(rejected)).as(() -> Api.content(rejected)).isEqualTo(422);
		assertThat(Api.content(rejected)).contains("PROBLEM_REQUIRED").contains("Pattern Problem");
		ObjectNode kept = Api.object().put("name", "Renamed " + Api.id());
		kept.putArray("properties").add(this.fixture.property("Pattern Problem", "Another problem"));
		MvcTestResult accepted = this.api.put(path, kept, this.anna, "\"1\"");
		assertThat(Api.status(accepted)).as(() -> Api.content(accepted)).isEqualTo(200);
	}

	@Test
	void theRestoringUpsertOfAPatternWithoutAProblemIsRejected() {
		int id = incompletePattern("Restoring " + Api.id());
		this.jdbc.update("UPDATE entities SET external_id = ? WHERE id = ?", "pattern:" + id, id);
		delete(id);
		ObjectNode item = Api.object().put("name", name(id)).put("externalId", "pattern:" + id)
			.put("metatypeId", this.fixture.metatype("Architecture Pattern"));
		item.putArray("properties");
		ObjectNode body = Api.object().put("atomic", true).put("strategy", "upsert");
		body.putArray("entities").add(item);
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("PROBLEM_REQUIRED");
		assertThat(deleted(id)).isTrue();
	}

	@Test
	void aVersionRestoreAndAPartialRestoreToAStateWithoutAProblemAreRejected() {
		int id = incompletePattern("Versions " + Api.id());
		this.jdbc.update("UPDATE entities SET external_id = ? WHERE id = ?", "pattern:" + id, id);
		ObjectNode item = Api.object().put("name", name(id)).put("externalId", "pattern:" + id)
			.put("metatypeId", this.fixture.metatype("Architecture Pattern"));
		item.putArray("properties").add(this.fixture.property("Pattern Problem", "now there is one"));
		ObjectNode body = Api.object().put("atomic", true).put("strategy", "upsert");
		body.putArray("entities").add(item);
		this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna));
		assertThat(version(id)).isEqualTo(2);
		MvcTestResult full = this.api.call(HttpMethod.POST, "/api/v1/entities/" + id + "/restore",
				Api.object().put("targetVersion", 1), this.anna, "\"2\"");
		assertThat(Api.status(full)).as(() -> Api.content(full)).isEqualTo(422);
		assertThat(Api.content(full)).contains("PROBLEM_REQUIRED");
		ObjectNode partial = Api.object().put("targetVersion", 1);
		partial.putArray("fields").add(this.fixture.property("Pattern Problem"));
		MvcTestResult selected = this.api.call(HttpMethod.POST, "/api/v1/entities/" + id + "/restore", partial,
				this.anna, "\"2\"");
		assertThat(Api.status(selected)).as(() -> Api.content(selected)).isEqualTo(422);
		assertThat(Api.content(selected)).contains("PROBLEM_REQUIRED");
		assertThat(version(id)).isEqualTo(2);
	}

	@Test
	void aPatternSubtypeIsCoveredByTheRule() {
		String subtype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, base_metatype_id)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, ?::uuid) RETURNING id::text""", String.class,
				"Special pattern " + Api.id(), this.fixture.metatype("Architecture Pattern"));
		ObjectNode item = Api.object().put("name", "Subtype " + Api.id()).put("metatypeId", subtype);
		item.putArray("properties");
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(item);
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("PROBLEM_REQUIRED");
	}

	/** the part that is unset: the rule does not apply, so a missing problem is the ordinary mandatory warning */
	@ParameterizedTest
	@ValueSource(strings = { "problem_property_id", "pattern_metatype_id" })
	void withoutAPartTheBatchAnswersMandatoryMissingAndTheCanvasStoresThePatternIncomplete(String column) {
		String value = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			ObjectNode body = Api.object().put("atomic", true);
			body.putArray("entities").add(this.fixture.patternItem("No rule batch " + Api.id(), null, null));
			MvcTestResult rejected = this.api.post("/api/v1/entities/batch", body, this.anna);
			assertThat(Api.status(rejected)).isEqualTo(422);
			assertThat(ContinuumFixture.codes(rejected)).containsExactly("MANDATORY_MISSING");
			String name = "No rule canvas " + Api.id();
			ObjectNode layout = layout();
			String key = Api.id();
			ObjectNode entity = this.fixture.patternItem(name, null, null);
			entity.put("key", key);
			layout.putArray("newEntities").add(entity);
			((ArrayNode) layout.path("shapes")).add(Api.object().put("id", Api.id()).put("newEntityKey", key)
				.put("x", BigDecimal.ZERO).put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(100))
				.put("height", BigDecimal.valueOf(60)));
			assertThat(Api.status(save(diagram(), layout))).isEqualTo(200);
			assertThat(count("SELECT count(*) FROM entities WHERE name = ?", name)).isOne();
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", value);
		}
	}

	// Requirement: Industry of an industry-level reference architecture

	/** the level, the industry and whether the reference architecture is stored */
	@ParameterizedTest
	@CsvSource({ "industry, , false", "industry, Banking, true", "common-systems, , true", "organization, , true",
			"foundation, , true" })
	void onlyAReferenceArchitectureOnTheIndustryLevelNeedsAnIndustry(String level, String industry, boolean stored) {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(this.fixture.referenceItem("Level " + level + " " + Api.id(), level, "proposed",
				(industry == null || industry.isBlank()) ? null : industry));
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(stored ? 200 : 422);
		if (!stored) {
			assertThat(ContinuumFixture.codes(result)).containsExactly("INDUSTRY_REQUIRED");
			assertThat(ContinuumFixture.messages(result))
				.containsExactly("A reference architecture on the industry level needs a value of Industry.");
		}
	}

	@Test
	void removingTheIndustryOfAReferenceArchitectureIsRejectedAndTheValueStays() {
		String name = "Banking Platform " + Api.id();
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(this.fixture.referenceItem(name, "industry", "proposed", "Banking"));
		int id = this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna)).path("items").get(0).path("id")
			.asInt();
		this.jdbc.update("UPDATE entities SET external_id = ? WHERE id = ?", "reference:" + id, id);
		ObjectNode item = Api.object().put("name", name).put("externalId", "reference:" + id)
			.put("metatypeId", this.fixture.metatype("Reference Architecture"));
		item.putArray("properties").add(this.fixture.property("Industry", ""));
		ObjectNode update = Api.object().put("atomic", true).put("strategy", "upsert");
		update.putArray("entities").add(item);
		MvcTestResult result = this.api.post("/api/v1/entities/batch", update, this.anna);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("INDUSTRY_REQUIRED");
		assertThat(this.jdbc.queryForObject("""
				SELECT value_text FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?::uuid""",
				String.class, id, this.fixture.property("Industry"))).isEqualTo("Banking");
	}

	/** the path of a write of a new industry-level reference architecture without an industry */
	@ParameterizedTest
	@ValueSource(strings = { "canvas", "delta" })
	void aNewIndustryReferenceArchitectureWithoutAnIndustryIsRejectedOnTheCanvasAndInADelta(String via) {
		String name = "Industry " + via + " " + Api.id();
		MvcTestResult result;
		if ("canvas".equals(via)) {
			ObjectNode body = layout();
			String key = Api.id();
			ObjectNode entity = this.fixture.referenceItem(name, "industry", "proposed", null);
			entity.put("key", key);
			body.putArray("newEntities").add(entity);
			((ArrayNode) body.path("shapes")).add(Api.object().put("id", Api.id()).put("newEntityKey", key)
				.put("x", BigDecimal.ZERO).put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(100))
				.put("height", BigDecimal.valueOf(60)));
			result = save(diagram(), body);
		}
		else {
			String solution = this.api.created(this.api.post("/api/v1/solutions",
					Api.object().put("name", "Reference delta " + Api.id()), this.anna)).path("id").asString();
			ObjectNode delta = Api.object().put("deltaType", "new")
				.put("metatypeId", this.fixture.metatype("Reference Architecture"))
				.put("name", name);
			ArrayNode properties = delta.putArray("properties");
			properties.add(this.fixture.property("Continuum Level", "industry"));
			properties.add(this.fixture.property("Maturity Level", "established"));
			properties.add(this.fixture.property("ABB Governance Status", "proposed"));
			result = this.api.post("/api/v1/solutions/" + solution + "/deltas", delta, this.anna);
		}
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("INDUSTRY_REQUIRED");
		assertThat(count("SELECT count(*) FROM entities WHERE name = ?", name)).isZero();
	}

	@Test
	void withoutTheReferenceArchitecturePartTheIndustryRuleDoesNotApplyToItsEntities() {
		String value = this.jdbc.queryForObject("SELECT reference_architecture_metatype_id::text FROM continuum_model",
				String.class);
		this.jdbc.update("UPDATE continuum_model SET reference_architecture_metatype_id = NULL");
		try {
			ObjectNode body = Api.object().put("atomic", true);
			body.putArray("entities")
				.add(this.fixture.referenceItem("No industry rule " + Api.id(), "industry", "proposed", null));
			MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
			assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET reference_architecture_metatype_id = ?::uuid", value);
		}
	}

	@Test
	void theIndustryRuleOfAbbsStaysInForce() {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(this.fixture.abbItem("Industry ABB " + Api.id(), "industry", null));
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.messages(result))
			.containsExactly("An ABB on the industry level needs a value of Industry.");
	}

	// helpers

	/** A pattern stored without a problem: the canvas creates it while the problem part is unset. */
	private int incompletePattern(String name) {
		String problem = this.jdbc.queryForObject("SELECT problem_property_id::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET problem_property_id = NULL");
		try {
			ObjectNode body = layout();
			String key = Api.id();
			ObjectNode entity = this.fixture.patternItem(name, null, null);
			entity.put("key", key);
			body.putArray("newEntities").add(entity);
			((ArrayNode) body.path("shapes")).add(Api.object().put("id", Api.id()).put("newEntityKey", key)
				.put("x", BigDecimal.ZERO).put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(100))
				.put("height", BigDecimal.valueOf(60)));
			this.api.ok(save(diagram(), body));
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET problem_property_id = ?::uuid", problem);
		}
		return this.jdbc.queryForObject("SELECT id FROM entities WHERE name = ?", Integer.class, name);
	}

	private int count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Integer.class, args);
	}

	private String name(int entity) {
		return this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, entity);
	}

	private int version(int entity) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
	}

	private boolean deleted(int entity) {
		return this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class,
				entity);
	}

	private void delete(int entity) {
		MvcTestResult result = this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + entity, null, this.anna,
				"\"" + version(entity) + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
	}

	private String diagram() {
		String viewpoint = this.jdbc.queryForObject("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'",
				String.class);
		return this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Patterns " + Api.id()).put("viewpointId", viewpoint), this.anna))
			.path("id")
			.asString();
	}

	private MvcTestResult save(String diagram, ObjectNode body) {
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
		return this.api.put("/api/v1/views/diagrams/" + diagram, body, this.anna, "\"" + version + "\"");
	}

	private ObjectNode layout() {
		ObjectNode body = Api.object();
		body.putArray("shapes");
		return body;
	}

	private String shape(ObjectNode body, int entityId, double x, double y) {
		String id = Api.id();
		((ArrayNode) body.path("shapes")).add(Api.object().put("id", id).put("entityId", entityId)
			.put("x", BigDecimal.valueOf(x)).put("y", BigDecimal.valueOf(y)).put("width", BigDecimal.valueOf(100))
			.put("height", BigDecimal.valueOf(60)));
		return id;
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-pattern-rules").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
