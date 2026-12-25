package io.oea.app.solution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import io.oea.app.security.OeaPrincipal;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import io.oea.core.solution.DeltaValueStore;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Spec solution/solution-deltas, edit of a proposed entity (US-177, REQ-217; design D1–D5 of us-177-edit-proposed-entity). */
@SpringBootTest
@AutoConfigureMockMvc
class ProposedEntityEditTests {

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
	private SolutionDeltas deltas;

	@Autowired
	private PlatformTransactionManager transactions;

	@MockitoSpyBean
	private DeltaValueStore deltaValues;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private TestPrincipals principals;

	private TestSession michael;

	private long michaelId;

	private String solution;

	private UUID application;

	private UUID component;

	private UUID dataFlow;

	private UUID owner;

	private UUID users;

	private UUID live;

	private UUID goLive;

	private UUID tier;

	private UUID hosting;

	private UUID cost;

	private UUID scoped;

	private UUID release;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.michael = this.principals.personWithIdpRole("solution-architect");
		this.michaelId = personOf(this.michael);
		this.application = metatype("Application", false);
		this.component = metatype("Component", false);
		this.dataFlow = metatype("Data Flow", true);
		this.owner = property("Owner", "string", "public", null, null);
		this.users = property("Users", "integer", "public", null, null);
		this.live = property("Live", "boolean", "public", null, null);
		this.goLive = property("Go-live", "date", "public", null, null);
		this.tier = property("Tier", "enum", "public", null, null);
		this.jdbc.update("INSERT INTO property_enum_values (property_def_id, value) VALUES (?, 'gold'), (?, 'silver')",
				this.tier, this.tier);
		this.hosting = property("Hosted on", "reference", "public", null, this.component);
		this.cost = property("Cost", "integer", "role-restricted", null, null);
		this.jdbc.update("""
				INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES
				    (?, 'enterprise-architect', 'read'), (?, 'enterprise-architect', 'write')""", this.cost, this.cost);
		UUID scoping = metatype("Domain Assignment", true);
		this.scoped = property("Salary Band", "string", "connection-scoped", scoping, null);
		this.release = property("Release", "string", "public", null, null);
		map(this.owner, "mandatory");
		for (UUID property : List.of(this.release, this.users, this.live, this.goLive, this.tier, this.hosting, this.cost,
				this.scoped)) {
			map(property, "optional");
		}
		this.solution = solution("CRM Replacement");
	}

	// Requirement: Edit a proposed entity

	private String proposed(TestSession session, String name, String description, ObjectNode... values) {
		return deltaOf(session, newEntity(name, description, values));
	}

	/** The body of an edit of a delta {@code new}: the whole content. */
	private static ObjectNode whole(String name, String description, ObjectNode... values) {
		return modification(name, description, values);
	}

	private JsonNode read(String delta) {
		MvcTestResult result = getDelta(this.michael, this.solution, delta);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return json(result);
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return json(result);
	}

	private String text(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, String.class, args);
	}

	private UUID withStage() {
		UUID stage = property("Stage", "string", "public", null, null);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope, default_value_text)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization', 'planned')""", this.application, stage);
		return stage;
	}

	/** A property that Michael may read but not write and that the enterprise architects write. */
	private UUID budget() {
		UUID budget = property("Budget", "string", "role-restricted", null, null);
		map(budget, "optional");
		this.jdbc.update("""
				INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES
				    (?, 'solution-architect', 'read'), (?, 'enterprise-architect', 'read'), (?, 'enterprise-architect', 'write')""",
				budget, budget, budget);
		return budget;
	}

	@Test
	void theNameIsCorrectedAndNoEntityIsCreated() {
		String delta = proposed(this.michael, "CRM Clowd", "A typo", value(this.owner, "Sales"));
		assertThat(read(delta).path("version").asInt()).isEqualTo(1);
		assertThat(read(delta).path("updatedAt").isNull()).isTrue();
		JsonNode edited = ok(put(this.michael, this.solution, delta, whole("CRM Cloud", "A typo", value(this.owner, "Sales"))));
		assertThat(edited.path("name").asString()).isEqualTo("CRM Cloud");
		assertThat(edited.path("version").asInt()).isEqualTo(2);
		assertThat(edited.path("updatedAt").isNull()).isFalse();
		assertThat(edited.path("entityId").isNull()).isTrue();
		assertThat(edited.path("metatypeId").asString()).isEqualTo(this.application.toString());
		assertThat(edited.path("description").asString()).isEqualTo("A typo");
		assertThat(count("SELECT count(*) FROM entities WHERE name IN ('CRM Clowd', 'CRM Cloud')")).isZero();
		assertThat(list(this.michael, this.solution).path("items").get(0).path("name").asString()).isEqualTo("CRM Cloud");
		// the delta row is updated, not replaced
		assertThat(text("SELECT id::text FROM entity_deltas WHERE name = 'CRM Cloud' AND solution_id = ?::uuid", this.solution))
			.isEqualTo(delta);
	}

	@Test
	void valuesOfEveryDataTypeAreChangedAddedAndRemoved() {
		int server = entity(this.component, "Server 1");
		int other = entity(this.component, "Server 2");
		String delta = proposed(this.michael, "CRM Cloud", "x", value(this.owner, "Sales"), value(this.users, "250"),
				value(this.tier, "gold"), value(this.hosting, Integer.toString(server)));
		JsonNode edited = ok(put(this.michael, this.solution, delta,
				whole("CRM Cloud", "y", value(this.owner, "IT"), value(this.users, ""), value(this.live, "true"),
						value(this.goLive, "2027-03-01"), value(this.hosting, Integer.toString(other)))));
		Map<String, JsonNode> values = byName(edited.path("properties"));
		assertThat(values.keySet()).containsExactlyInAnyOrder("Owner", "Live", "Go-live", "Hosted on");
		assertThat(values.get("Owner").path("valueText").asString()).isEqualTo("IT");
		assertThat(values.get("Live").path("valueBool").asBoolean()).isTrue();
		assertThat(values.get("Go-live").path("valueDate").asString()).isEqualTo("2027-03-01");
		assertThat(values.get("Hosted on").path("valueRef").path("id").asInt()).isEqualTo(other);
		assertThat(edited.path("description").asString()).isEqualTo("y");
		// a value not sent is removed: the tier
		assertThat(count("SELECT count(*) FROM entity_delta_property_values WHERE delta_id = '" + delta + "'::uuid AND property_def_id = '"
				+ this.tier + "'")).isZero();
		assertThat(count("SELECT count(*) FROM entity_delta_property_values WHERE delta_id = '" + delta + "'::uuid")).isEqualTo(4);
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 255 })
	void aNameOfTheLimitsIsAccepted(int length) {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		String name = "n".repeat(length);
		assertThat(ok(put(this.michael, this.solution, delta, whole(name, null, value(this.owner, "x")))).path("name").asString())
			.isEqualTo(name);
	}

	@ParameterizedTest
	@ValueSource(ints = { 256, 1000 })
	void aNameOverTheLimitIsRejected(int length) {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		assertInvalid(put(this.michael, this.solution, delta, whole("n".repeat(length), null, value(this.owner, "x"))), "name");
		assertThat(read(delta).path("name").asString()).isEqualTo("CRM Clowd");
		assertThat(read(delta).path("version").asInt()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "   \t" })
	void aBlankNameIsRejected(String name) {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		MvcTestResult result = put(this.michael, this.solution, delta, whole(name, null, value(this.owner, "x")));
		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(read(delta).path("name").asString()).isEqualTo("CRM Clowd");
	}

	@Test
	void aMissingNameIsRejected() {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		assertInvalid(put(this.michael, this.solution, delta, whole(null, "d", value(this.owner, "x"))), "name");
		assertThat(read(delta).path("description").asString()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 1, 2000 })
	void aDescriptionUpToTheLimitIsAccepted(int length) {
		String delta = proposed(this.michael, "CRM Clowd", "old", value(this.owner, "x"));
		String description = "d".repeat(length);
		assertThat(ok(put(this.michael, this.solution, delta, whole("CRM Clowd", description, value(this.owner, "x"))))
			.path("description").asString()).isEqualTo(description);
	}

	@Test
	void aDescriptionOverTheLimitIsRejected() {
		String delta = proposed(this.michael, "CRM Clowd", "old", value(this.owner, "x"));
		assertInvalid(put(this.michael, this.solution, delta, whole("CRM Clowd", "d".repeat(2001), value(this.owner, "x"))),
				"description");
		assertThat(read(delta).path("description").asString()).isEqualTo("old");
	}

	@Test
	void aDescriptionNotSentIsRemoved() {
		String delta = proposed(this.michael, "CRM Clowd", "old", value(this.owner, "x"));
		assertThat(ok(put(this.michael, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"))))
			.path("description").asString()).isEmpty();
	}

	@Test
	void aMandatoryValueThatIsClearedOrNotSentIsRejectedAndNothingIsStored() {
		String delta = proposed(this.michael, "CRM Clowd", "d", value(this.owner, "Sales"));
		JsonNode cleared = assertInvalid(put(this.michael, this.solution, delta, whole("CRM Cloud", "d", value(this.owner, ""))),
				"properties");
		assertThat(cleared.toString()).contains("Owner");
		assertInvalid(put(this.michael, this.solution, delta, whole("CRM Cloud", "d")), "properties");
		JsonNode unchanged = read(delta);
		assertThat(unchanged.path("name").asString()).isEqualTo("CRM Clowd");
		assertThat(unchanged.path("version").asInt()).isEqualTo(1);
		assertThat(byName(unchanged.path("properties")).get("Owner").path("valueText").asString()).isEqualTo("Sales");
	}

	@Test
	void aDefaultValueIsNotAppliedAgainAndAClearedOneStaysEmpty() {
		UUID stage = withStage();
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		assertThat(byName(read(delta).path("properties")).get("Stage").path("valueText").asString()).isEqualTo("planned");
		// cleared, then edited again without it
		JsonNode cleared = ok(put(this.michael, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"), value(stage, ""))));
		assertThat(byName(cleared.path("properties"))).doesNotContainKey("Stage");
		JsonNode again = ok(put(this.michael, this.solution, delta, whole("CRM Cloud", null, value(this.owner, "x"))));
		assertThat(byName(again.path("properties"))).doesNotContainKey("Stage");
		// a value not sent is removed, not defaulted again
		String second = proposed(this.michael, "Other", null, value(this.owner, "x"));
		assertThat(byName(ok(put(this.michael, this.solution, second, whole("Other", null, value(this.owner, "x"))))
			.path("properties"))).doesNotContainKey("Stage");
	}

	@Test
	void aValueThatIsSentIsStoredEvenIfItEqualsTheDefault() {
		UUID stage = withStage();
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"), value(stage, "live"));
		JsonNode edited = ok(put(this.michael, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"), value(stage, "planned"))));
		assertThat(byName(edited.path("properties")).get("Stage").path("valueText").asString()).isEqualTo("planned");
	}

	@Test
	void anInvalidValueNamesTheIndexOfTheRequest() {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		JsonNode problem = assertInvalid(put(this.michael, this.solution, delta,
				whole("CRM Clowd", null, value(this.owner, "x"), value(this.users, "many"))), "properties[1].value");
		assertThat(problem.toString()).doesNotContain("properties[0]");
		assertThat(read(delta).path("version").asInt()).isEqualTo(1);
	}

	@Test
	void anInvalidValueAfterAnUnchangedValueTheEditorMayNotWriteNamesTheIndexOfTheRequest() {
		UUID budget = budget();
		TestSession finance = this.principals.personWithIdpRoles("solution-architect", "enterprise-architect");
		String delta = proposed(finance, "CRM Clowd", null, value(this.owner, "x"), value(budget, "100"));
		// Michael sends the budget unchanged first (index 0): the check numbers the rest from 0, the error names 2
		JsonNode problem = assertInvalid(put(this.michael, this.solution, delta,
				whole("CRM Clowd", null, value(budget, "100"), value(this.owner, "x"), value(this.users, "many"))),
				"properties[2].value");
		assertThat(problem.toString()).doesNotContain("properties[1]");
		assertThat(read(delta).path("version").asInt()).isEqualTo(1);
	}

	@Test
	void anInvalidValueAfterAnUnchangedValueTheEditorMayNotWriteNamesTheIndexOfTheRequestForAModification() {
		UUID budget = budget();
		TestSession finance = this.principals.personWithIdpRoles("solution-architect", "enterprise-architect");
		String delta = deltaOf(finance, modified(erp(), null, null, value(this.release, "v5"), value(budget, "100")));
		JsonNode problem = assertInvalid(put(this.michael, this.solution, delta,
				modification(null, null, value(budget, "100"), value(this.users, "many"))), "properties[1].value");
		assertThat(problem.toString()).doesNotContain("properties[0]");
	}

	@Test
	void aValueOfAnUnmappedPropertyStaysAndASnapshotPropertyIsEditable() {
		UUID legacy = property("Legacy", "string", "public", null, null);
		map(legacy, "optional");
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"), value(legacy, "old"));
		this.jdbc.update("DELETE FROM metatype_property_mappings WHERE property_def_id = ?", legacy);
		// not sent, or sent with another value: ignored as in the capture, the value stays
		assertThat(byName(ok(put(this.michael, this.solution, delta, whole("CRM Cloud", null, value(this.owner, "x"))))
			.path("properties")).get("Legacy").path("valueText").asString()).isEqualTo("old");
		assertThat(byName(ok(put(this.michael, this.solution, delta, whole("CRM Cloud", null, value(this.owner, "x"), value(legacy, "new"))))
			.path("properties")).get("Legacy").path("valueText").asString()).isEqualTo("old");
		// a snapshot of the solution keeps the property writable
		this.jdbc.update("""
				INSERT INTO solution_metamodel_snapshots (id, solution_id, metatype_id, property_def_id, created_at, created_by)
				VALUES (gen_random_uuid(), ?::uuid, ?, ?, now(), ?)""", this.solution, this.application, legacy, this.michaelId);
		assertThat(byName(ok(put(this.michael, this.solution, delta, whole("CRM Cloud", null, value(this.owner, "x"), value(legacy, "new"))))
			.path("properties")).get("Legacy").path("valueText").asString()).isEqualTo("new");
	}

	@Test
	void aValueTheEditorMayNotReadStaysWhenTheDescriptionChanges() {
		TestSession finance = this.principals.personWithIdpRoles("solution-architect", "enterprise-architect");
		String delta = proposed(finance, "CRM Clowd", "old", value(this.owner, "x"), value(this.cost, "120"));
		JsonNode edited = ok(put(this.michael, this.solution, delta, whole("CRM Clowd", "new", value(this.owner, "x"))));
		assertThat(byName(edited.path("properties")).get("Cost").path("redacted").asBoolean()).isTrue();
		assertThat(edited.toString()).doesNotContain("\"valueInt\":120");
		assertThat(count("SELECT after_value_int FROM entity_delta_property_values WHERE delta_id = '" + delta + "'::uuid AND property_def_id = '"
				+ this.cost + "'")).isEqualTo(120);
		// the editor of the hidden value stays the finance person and is not told to Michael
		assertThat(edited.path("fieldEditors").toString()).doesNotContain(this.cost.toString());
		assertThat(ok(getDelta(finance, this.solution, delta)).path("fieldEditors").toString()).contains(this.cost.toString());
	}

	@Test
	void aValueTheEditorMayReadButNotWriteStaysWhenSentUnchangedOrNotSentAndAnotherValueOrItsRemovalIsRefused() {
		UUID budget = budget();
		TestSession finance = this.principals.personWithIdpRoles("solution-architect", "enterprise-architect");
		String delta = proposed(finance, "CRM Clowd", null, value(this.owner, "x"), value(budget, "100"));
		long version = read(delta).path("version").asLong();
		// unchanged, then not sent: stays
		ok(put(this.michael, this.solution, delta, whole("CRM Cloud", null, value(this.owner, "x"), value(budget, "100"))));
		ok(put(this.michael, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"))));
		assertThat(byName(read(delta).path("properties")).get("Budget").path("valueText").asString()).isEqualTo("100");
		long current = read(delta).path("version").asLong();
		assertThat(current).isGreaterThan(version);
		// another value, or the removal: 403 and nothing stored
		for (ObjectNode other : List.of(value(budget, "200"), value(budget, ""))) {
			assertThat(put(this.michael, this.solution, delta, whole("Changed", "d", value(this.owner, "y"), other)))
				.hasStatus(HttpStatus.FORBIDDEN);
		}
		JsonNode after = read(delta);
		assertThat(after.path("version").asLong()).isEqualTo(current);
		assertThat(after.path("name").asString()).isEqualTo("CRM Clowd");
		assertThat(byName(after.path("properties")).get("Budget").path("valueText").asString()).isEqualTo("100");
	}

	@ParameterizedTest
	@ValueSource(strings = { "120", "121" })
	void aGuessOfAValueTheEditorMayNotReadIsRefusedWhetherItIsRightOrNot(String guess) {
		TestSession finance = this.principals.personWithIdpRoles("solution-architect", "enterprise-architect");
		String proposal = proposed(finance, "CRM Clowd", null, value(this.owner, "x"), value(this.cost, "120"));
		assertThat(put(this.michael, this.solution, proposal, whole("CRM Clowd", null, value(this.owner, "x"), value(this.cost, guess))))
			.hasStatus(HttpStatus.FORBIDDEN);
		String modification = deltaOf(finance, modified(erp(), null, null, value(this.release, "v5"), value(this.cost, "120")));
		assertThat(put(this.michael, this.solution, modification,
				modification(null, null, value(this.release, "v5"), value(this.cost, guess))))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void aValueThatIsOnlyReadableThroughAnOverrideIsNeverWritable() {
		// connection-scoped: not writable for a delta without an entity
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		assertThat(put(this.michael, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"), value(this.scoped, "B1"))))
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(read(delta).path("version").asInt()).isEqualTo(1);
	}

	@Test
	void theNameOfAnotherProposedEntityOfTheSameTypeIsRefusedWithItsId() {
		String clowd = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		String cloud = proposed(this.michael, "CRM Cloud", null, value(this.owner, "x"));
		JsonNode problem = assertInvalid(put(this.michael, this.solution, clowd, whole("crm cloud", null, value(this.owner, "x"))), "name");
		assertThat(problem.path("errors").get(0).path("code").asString()).isEqualTo("DELTA_EXISTS");
		assertThat(problem.path("deltaId").asString()).isEqualTo(cloud);
		assertThat(read(clowd).path("name").asString()).isEqualTo("CRM Clowd");
		// the case of its own name changes, and the same name of another metatype is accepted
		assertThat(ok(put(this.michael, this.solution, clowd, whole("CRM CLOWD", null, value(this.owner, "x")))).path("name").asString())
			.isEqualTo("CRM CLOWD");
		UUID otherType = metatype("Other", false);
		this.jdbc.update("INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by) VALUES (gen_random_uuid(), ?::uuid, 'new', ?, 'Taken', ?)",
				this.solution, otherType, this.michaelId);
		assertThat(ok(put(this.michael, this.solution, clowd, whole("Taken", null, value(this.owner, "x")))).path("name").asString())
			.isEqualTo("Taken");
	}

	@Test
	void aRetiringDeltaStillAnswers422NamingTheType() {
		String retiring = deltaOf(this.michael, retiring(entity(this.application, "CRM-Legacy")));
		assertInvalid(put(this.michael, this.solution, retiring, whole("X", null)), "deltaType");
	}

	@Test
	void unknownSolutionUnknownDeltaAndDeltaOfAnotherSolutionAnswer404() {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		assertThat(put(this.michael, UUID.randomUUID().toString(), delta, whole("X", null, value(this.owner, "x"))))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(put(this.michael, this.solution, UUID.randomUUID().toString(), whole("X", null, value(this.owner, "x"))))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(put(this.michael, solution("Other"), delta, whole("X", null, value(this.owner, "x"))))
			.hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void aRequestWithoutSolutionWriteIsRefusedAndAStaleOrMissingVersionIsNot200() {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		TestSession franz = this.principals.personWithIdpRole("viewer");
		assertThat(put(franz, this.solution, delta, whole("X", null, value(this.owner, "x")))).hasStatus(HttpStatus.FORBIDDEN);
		ObjectNode body = whole("CRM Cloud", null, value(this.owner, "x"));
		assertThat(this.mvc.put().uri("/api/v1/solutions/" + this.solution + "/deltas/" + delta)
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.header(CsrfOriginFilter.HEADER, this.michael.csrfToken())
			.header(io.oea.testsupport.ifmatch.CurrentVersionFilter.WITHOUT_FILTER, "true")
			.contentType("application/json").content(body.toString()).exchange()).hasStatus(428);
		assertThat(this.mvc.put().uri("/api/v1/solutions/" + this.solution + "/deltas/" + delta)
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.header(CsrfOriginFilter.HEADER, this.michael.csrfToken())
			.header("If-Match", "\"7\"")
			.contentType("application/json").content(body.toString()).exchange()).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(read(delta).path("name").asString()).isEqualTo("CRM Clowd");
	}

	@Test
	void anAccountThatIsNoPersonIsRefused() {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		assertThat(put(this.principals.systemAdmin(), this.solution, delta, whole("X", null, value(this.owner, "x"))))
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(read(delta).path("name").asString()).isEqualTo("CRM Clowd");
	}

	@Test
	void aRequestWithoutADifferenceChangesNothing() {
		TestSession anna = this.principals.personWithIdpRole("solution-architect");
		UUID stage = withStage();
		String delta = proposed(this.michael, "CRM Clowd", "d", value(this.owner, "x"), value(this.users, "250"));
		JsonNode before = read(delta);
		int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'solution.delta-updated'");
		ObjectNode same = whole("CRM Clowd", "d", value(this.owner, "x"), value(this.users, "250"), value(stage, "planned"));
		JsonNode answer = ok(put(anna, this.solution, delta, same));
		assertThat(answer.path("version").asInt()).isEqualTo(before.path("version").asInt());
		assertThat(answer.path("updatedAt").isNull()).isTrue();
		assertThat(answer.path("lastEditedBy").path("id").asLong()).isEqualTo(this.michaelId);
		assertThat(editorIds(answer).values()).containsOnly(this.michaelId);
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'solution.delta-updated'")).isEqualTo(events);
	}

	@ParameterizedTest
	@CsvSource({ "250, 0250", "true, true", "2027-03-01, 2027-03-01" })
	void typedValuesAreComparedAsValuesNotAsText(String stored, String sent) {
		UUID property = stored.equals("250") ? this.users : stored.equals("true") ? this.live : this.goLive;
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"), value(property, stored));
		JsonNode answer = ok(put(this.michael, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"), value(property, sent))));
		assertThat(answer.path("version").asInt()).isEqualTo(1);
	}

	@Test
	void aReferenceAndAnEmptyAgainstAMissingDescriptionAreNoDifference() {
		int server = entity(this.component, "Server 1");
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"), value(this.hosting, Integer.toString(server)));
		// the description was never sent and is sent empty now
		assertThat(ok(put(this.michael, this.solution, delta, whole("CRM Clowd", "", value(this.owner, "x"),
				value(this.hosting, Integer.toString(server))))).path("version").asInt()).isEqualTo(1);
		assertThat(ok(put(this.michael, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"),
				value(this.hosting, Integer.toString(server))))).path("version").asInt()).isEqualTo(1);
	}

	@Test
	void aSolutionThatIsCompletedAnswers409AndStoresNothing() throws SQLException {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		for (String status : List.of("implemented", "archived")) {
			setStatus(this.solution, status);
			MvcTestResult result = put(this.michael, this.solution, delta, whole("CRM Cloud", null, value(this.owner, "x")));
			assertThat(result).hasStatus(HttpStatus.CONFLICT);
			assertThat(json(result).path("type").asString()).isEqualTo("urn:oea:problem:solution-completed");
			assertThat(read(delta).path("name").asString()).isEqualTo("CRM Clowd");
		}
	}

	// Requirement: Proposer and editors of a delta

	@Test
	void theCapturingPersonAndTheEditorsAreNamed() {
		TestSession kurt = this.principals.personWithIdpRole("solution-architect");
		long kurtId = personOf(kurt);
		String delta = proposed(kurt, "CRM Clowd", "A description", value(this.owner, "Sales"), value(this.users, "250"));
		JsonNode created = read(delta);
		assertThat(created.path("createdBy").path("id").asLong()).isEqualTo(kurtId);
		assertThat(editorIds(created)).containsOnly(Map.entry("name", kurtId), Map.entry("description", kurtId),
				Map.entry(this.owner.toString(), kurtId), Map.entry(this.users.toString(), kurtId));
		// Michael changes the name and the users and sends the rest unchanged
		JsonNode edited = ok(put(this.michael, this.solution, delta,
				whole("CRM Cloud", "A description", value(this.owner, "Sales"), value(this.users, "300"), value(this.live, "true"))));
		assertThat(edited.path("createdBy").path("id").asLong()).isEqualTo(kurtId);
		assertThat(edited.path("lastEditedBy").path("id").asLong()).isEqualTo(this.michaelId);
		assertThat(editorIds(edited)).containsOnly(Map.entry("name", this.michaelId), Map.entry("description", kurtId),
				Map.entry(this.owner.toString(), kurtId), Map.entry(this.users.toString(), this.michaelId),
				Map.entry(this.live.toString(), this.michaelId));
		// a value taken out has no editor any more
		JsonNode taken = ok(put(this.michael, this.solution, delta, whole("CRM Cloud", "A description", value(this.owner, "Sales"))));
		assertThat(editorIds(taken)).containsOnly(Map.entry("name", this.michaelId), Map.entry("description", kurtId),
				Map.entry(this.owner.toString(), kurtId));
		assertThat(taken.path("createdBy").path("id").asLong()).isEqualTo(kurtId);
	}

	@Test
	void everyTypeNamesTheCapturingPerson() {
		TestSession kurt = this.principals.personWithIdpRole("solution-architect");
		long kurtId = personOf(kurt);
		for (ObjectNode body : List.of(modified(erp(), null, null, value(this.release, "v5")),
				retiring(entity(this.application, "CRM-Legacy")))) {
			String delta = deltaOf(kurt, body);
			JsonNode created = read(delta);
			assertThat(created.path("createdBy").path("id").asLong()).isEqualTo(kurtId);
			assertThat(created.path("fieldEditors")).isEmpty();
			if (!"retiring".equals(body.path("deltaType").asString())) {
				ok(put(this.michael, this.solution, delta, modification(null, null, value(this.release, "v6"))));
				JsonNode edited = read(delta);
				assertThat(edited.path("createdBy").path("id").asLong()).isEqualTo(kurtId);
				assertThat(edited.path("lastEditedBy").path("id").asLong()).isEqualTo(this.michaelId);
			}
		}
	}

	@Test
	void aDefaultAValueFromBeforeAndAnEmptyDescriptionNameNobody() {
		withStage();
		TestSession kurt = this.principals.personWithIdpRole("solution-architect");
		String delta = proposed(kurt, "CRM Clowd", null, value(this.owner, "x"));
		JsonNode created = read(delta);
		assertThat(editorIds(created)).containsOnlyKeys("name", this.owner.toString());
		// rows from before the migration have no person
		this.jdbc.update("UPDATE entity_deltas SET name_edited_by = NULL WHERE id = ?::uuid", delta);
		execute("UPDATE entity_delta_property_values SET edited_by = NULL WHERE delta_id = '" + delta + "'");
		JsonNode old = read(delta);
		assertThat(old.path("fieldEditors")).isEmpty();
		assertThat(old.path("createdBy").path("id").asLong()).isEqualTo(personOf(kurt));
	}

	@Test
	void aDescriptionThatIsClearedNamesTheEditorAndAnUnchangedOneKeepsThePerson() {
		TestSession kurt = this.principals.personWithIdpRole("solution-architect");
		long kurtId = personOf(kurt);
		String delta = proposed(kurt, "CRM Clowd", "text", value(this.owner, "x"));
		ok(put(this.michael, this.solution, delta, whole("CRM Clowd", "", value(this.owner, "x"))));
		assertThat(editorIds(read(delta))).containsEntry("description", this.michaelId).containsEntry("name", kurtId);
	}

	@Test
	void theEditorsOfAPageOfDeltasAreReadWithOneQueryWhateverTheirNumber() {
		for (int i = 0; i < 30; i++) {
			proposed(this.michael, "P" + i, null, value(this.owner, "x"), value(this.users, Integer.toString(i)));
		}
		clearInvocations(this.deltaValues);
		assertThat(list(this.michael, this.solution).path("items")).hasSize(30);
		verify(this.deltaValues, times(1)).newValueEditors(any());
		verify(this.deltaValues, times(1)).newValues(any());
	}

	private static Map<String, Long> editorIds(JsonNode delta) {
		Map<String, Long> editors = new java.util.HashMap<>();
		for (JsonNode editor : delta.path("fieldEditors")) {
			String field = editor.path("field").asString();
			editors.put("property".equals(field) ? editor.path("propertyDefId").asString() : field,
					editor.path("lastEditedBy").path("id").asLong());
		}
		return editors;
	}

	// Requirement: Audit of an edited proposal

	@Test
	void theAuditHoldsExactlyTheChangedFieldsWithOldAndNewValue() {
		UUID budget = budget();
		String delta = proposed(this.michael, "CRM Clowd", "d", value(this.owner, "Sales"), value(this.tier, "gold"));
		int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'solution.delta-updated'");
		ok(put(this.michael, this.solution, delta, whole("CRM Cloud", "d", value(this.owner, "Sales"), value(this.users, "300"))));
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'solution.delta-updated'")).isEqualTo(events + 1);
		assertThat(pairs(changesOf("solution.delta-updated"))).containsOnly(Map.entry("name", "CRM Clowd>CRM Cloud"),
				Map.entry("Users", "null>300"), Map.entry("Tier", "gold>null"));
		Map<String, Object> event = event("solution.delta-updated");
		assertThat(event.get("type")).isEqualTo("new");
		assertThat(event.get("name")).isEqualTo("CRM Cloud");
		assertThat(event.get("delta")).isEqualTo(delta);
		assertThat((String) event.get("details")).contains("fields").contains("Users").contains("Tier")
			// quoted: the names of the test properties end with random hex digits, which can contain 300
			.doesNotContain("\"300\"").doesNotContain("gold").doesNotContain("Sales");
		assertThat(changesOf("solution.delta-updated")).allSatisfy((change) -> {
			assertThat(change.get("entity_id")).isNull();
			assertThat(((Number) change.get("actor_person_id")).longValue()).isEqualTo(this.michaelId);
		});
		assertThat(budget).isNotNull();
	}

	@Test
	void aRestrictedValueIsAuditedOnlyEncryptedAndNeverInTheDetails() {
		TestSession finance = this.principals.personWithIdpRoles("solution-architect", "enterprise-architect");
		String delta = proposed(finance, "CRM Clowd", null, value(this.owner, "x"), value(this.cost, "120"));
		ok(put(finance, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"), value(this.cost, "130"))));
		Map<String, Object> cost = changesOf("solution.delta-updated").stream()
			.filter((change) -> "Cost".equals(plain((String) change.get("property_name"))))
			.findFirst()
			.orElseThrow();
		assertThat(cost.get("value_protection")).isEqualTo("encrypted");
		assertThat(cost.get("old_value")).isNull();
		assertThat(cost.get("new_value")).isNull();
		assertThat((Boolean) cost.get("enc")).isTrue();
		assertThat((String) event("solution.delta-updated").get("details")).doesNotContain("\"120\"").doesNotContain("\"130\"");
	}

	@Test
	void aRejectedAndAnUnchangedRequestWriteNoEvent() {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		int events = count("SELECT count(*) FROM audit.events WHERE event_type LIKE 'solution.delta-%'");
		int changes = count("SELECT count(*) FROM audit.event_changes");
		assertInvalid(put(this.michael, this.solution, delta, whole("", null, value(this.owner, "x"))), "name");
		assertThat(put(this.principals.personWithIdpRole("viewer"), this.solution, delta, whole("Z", null, value(this.owner, "x"))))
			.hasStatus(HttpStatus.FORBIDDEN);
		ok(put(this.michael, this.solution, delta, whole("CRM Clowd", null, value(this.owner, "x"))));
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type LIKE 'solution.delta-%'")).isEqualTo(events);
		assertThat(count("SELECT count(*) FROM audit.event_changes")).isEqualTo(changes);
	}

	@Test
	void theHashChainVerifiesAfterTheEdit() {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		ok(put(this.michael, this.solution, delta, whole("CRM Cloud", null, value(this.owner, "x"))));
		try (Connection connection = OeaDatabases.asSuperuser(postgres)) {
			assertThat(new io.oea.audit.verify.ChainVerifier().verify(connection, List.of()).problems()).isEmpty();
		}
		catch (SQLException ex) {
			throw new IllegalStateException(ex);
		}
	}

	// Requirement: What follows a changed proposal

	@Test
	void theNewNameIsReadWhereverTheProposalShows() {
		String delta = proposed(this.michael, "CRM Clowd", "d", value(this.owner, "x"));
		ok(put(this.michael, this.solution, delta, whole("CRM Cloud", "d", value(this.owner, "x"))));
		for (String uri : List.of("/entity-details?deltaId=" + delta, "/diff")) {
			MvcTestResult result = this.mvc.get().uri("/api/v1/solutions/" + this.solution + uri)
				.cookie(new Cookie(SessionCookie.NAME, this.michael.token())).exchange();
			assertThat(result).as(uri).hasStatus(HttpStatus.OK);
			assertThat(content(result)).as(uri).contains("CRM Cloud").doesNotContain("CRM Clowd");
		}
		assertThat(list(this.michael, this.solution).path("items").get(0).path("name").asString()).isEqualTo("CRM Cloud");
	}

	@Test
	void theEventStreamNamesTheSolutionWithoutAnEntity() {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		ok(put(this.michael, this.solution, delta, whole("CRM Cloud", null, value(this.owner, "x"))));
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'solution.delta-updated' AND target_type = 'solution' AND target_id = '"
				+ this.solution + "' AND entity_id IS NULL")).isOne();
	}


	// Requirement: No delta write at the moment of the go-live

	private final ExecutorService pool = Executors.newCachedThreadPool();

	@AfterEach
	void stopThreads() {
		this.pool.shutdownNow();
	}

	/** A running go-live: it holds the solution row {@code FOR UPDATE} until it commits. */
	private final class RunningGoLive implements AutoCloseable {

		private final Connection connection;

		RunningGoLive() throws SQLException {
			this.connection = OeaDatabases.asSuperuser(postgres);
			this.connection.setAutoCommit(false);
			try (Statement statement = this.connection.createStatement()) {
				statement.execute("SELECT 1 FROM solutions WHERE id = '" + ProposedEntityEditTests.this.solution + "' FOR UPDATE");
			}
		}

		/** The go-live commits what it did: the status and, for a delta {@code new}, the raised version. */
		void commit(String delta) throws SQLException {
			try (Statement statement = this.connection.createStatement()) {
				statement.execute("UPDATE solutions SET status = 'implemented' WHERE id = '" + ProposedEntityEditTests.this.solution + "'");
				if (delta != null) {
					statement.execute("UPDATE entity_deltas SET version = version + 1 WHERE id = '" + delta + "'");
				}
			}
			this.connection.commit();
		}

		@Override
		public void close() throws SQLException {
			this.connection.rollback();
			this.connection.close();
		}

	}

	private void stillWaiting(Future<?> request) throws InterruptedException {
		Thread.sleep(800);
		assertThat(request.isDone()).as("the write waits for the running go-live").isFalse();
	}

	@Test
	void anEditDuringAGoLiveWaitsAndAnswers412ForANewDeltaWhoseVersionTheGoLiveRaised() throws Exception {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		try (RunningGoLive goLive = new RunningGoLive()) {
			Future<MvcTestResult> edit = this.pool.submit(() -> put(this.michael, this.solution, delta,
					whole("CRM Cloud", null, value(this.owner, "x"))));
			stillWaiting(edit);
			goLive.commit(delta);
			assertThat(edit.get(30, TimeUnit.SECONDS)).hasStatus(HttpStatus.PRECONDITION_FAILED);
		}
		assertThat(text("SELECT name FROM entity_deltas WHERE id = ?::uuid", delta)).isEqualTo("CRM Clowd");
	}

	@Test
	void anEditOfAModificationDuringAGoLiveWaitsAndAnswers409() throws Exception {
		String delta = deltaOf(this.michael, modified(erp(), null, null, value(this.release, "v5")));
		try (RunningGoLive goLive = new RunningGoLive()) {
			Future<MvcTestResult> edit = this.pool.submit(() -> put(this.michael, this.solution, delta,
					modification(null, null, value(this.release, "v6"))));
			stillWaiting(edit);
			goLive.commit(null);
			assertThat(edit.get(30, TimeUnit.SECONDS)).hasStatus(HttpStatus.CONFLICT);
		}
		assertThat(text("SELECT after_value_text FROM entity_delta_property_values WHERE delta_id = ?::uuid", delta)).isEqualTo("v5");
	}

	@Test
	void aCaptureDuringAGoLiveWaitsAndAnswers409AndLeavesNoDelta() throws Exception {
		try (RunningGoLive goLive = new RunningGoLive()) {
			Future<MvcTestResult> capture = this.pool.submit(() -> create(this.michael, this.solution,
					newEntity("Salesforce", null, value(this.owner, "x"))));
			stillWaiting(capture);
			goLive.commit(null);
			assertThat(capture.get(30, TimeUnit.SECONDS)).hasStatus(HttpStatus.CONFLICT);
		}
		assertThat(deltas()).isZero();
	}

	@Test
	void aRemovalDuringAGoLiveWaitsAndIsRefused() throws Exception {
		String delta = proposed(this.michael, "CRM Cloud", null, value(this.owner, "x"));
		try (RunningGoLive goLive = new RunningGoLive()) {
			Future<MvcTestResult> removal = this.pool.submit(() -> delete(this.michael, this.solution, delta));
			stillWaiting(removal);
			goLive.commit(null);
			assertThat(removal.get(30, TimeUnit.SECONDS)).hasStatus(HttpStatus.CONFLICT);
		}
		assertThat(deltas()).isOne();
	}

	/** A write of a delta that has not committed yet: it holds its locks until {@code release}. */
	private Future<?> uncommitted(Runnable write, CountDownLatch written, CountDownLatch release) {
		return this.pool.submit(() -> new TransactionTemplate(this.transactions).executeWithoutResult((status) -> {
			write.run();
			written.countDown();
			try {
				release.await(60, TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}));
	}

	private OeaPrincipal michaelPrincipal() {
		return new OeaPrincipal(OeaPrincipal.Type.PERSON, null, this.michaelId, "Michael", this.michael.sessionId(), true,
				Instant.now());
	}

	private Future<MvcTestResult> goLiveRequest() {
		return this.pool.submit(() -> this.mvc.post()
			.uri("/api/v1/solutions/" + this.solution + "/go-live")
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.header(CsrfOriginFilter.HEADER, this.michael.csrfToken())
			.exchange());
	}

	@Test
	void aGoLiveDuringAnEditWaitsAndCreatesTheEntityWithTheNewName() throws Exception {
		String tag = suffix();
		String delta = proposed(this.michael, "Clowd " + tag, null, value(this.owner, "x"));
		CountDownLatch written = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<?> edit = uncommitted(() -> this.deltas.update(michaelPrincipal(), UUID.fromString(this.solution),
				UUID.fromString(delta), 1L, new SolutionDeltas.Modification("Cloud " + tag, null,
						List.of(new io.oea.app.entity.EntityInput.PropertyInput(this.owner, "x")))), written, release);
		assertThat(written.await(30, TimeUnit.SECONDS)).isTrue();
		Future<MvcTestResult> goLive = goLiveRequest();
		stillWaiting(goLive);
		release.countDown();
		edit.get(30, TimeUnit.SECONDS);
		assertThat(goLive.get(60, TimeUnit.SECONDS)).hasStatus(HttpStatus.OK);
		assertThat(count("SELECT count(*) FROM entities WHERE name = 'Cloud " + tag + "'")).isOne();
		assertThat(count("SELECT count(*) FROM entities WHERE name = 'Clowd " + tag + "'")).isZero();
	}

	@Test
	void aGoLiveDuringACaptureWaitsAndGoesLiveWithIt() throws Exception {
		String tag = suffix();
		CountDownLatch written = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<?> capture = uncommitted(() -> this.deltas.create(michaelPrincipal(), UUID.fromString(this.solution),
				new SolutionDeltas.NewDelta(SolutionDeltas.Type.NEW, null, this.application, "Force " + tag, null,
						List.of(new io.oea.app.entity.EntityInput.PropertyInput(this.owner, "x")))), written, release);
		assertThat(written.await(30, TimeUnit.SECONDS)).isTrue();
		Future<MvcTestResult> goLive = goLiveRequest();
		stillWaiting(goLive);
		release.countDown();
		capture.get(30, TimeUnit.SECONDS);
		assertThat(goLive.get(60, TimeUnit.SECONDS)).hasStatus(HttpStatus.OK);
		assertThat(count("SELECT count(*) FROM entities WHERE name = 'Force " + tag + "'")).isOne();
	}

	@Test
	void aGoLiveDuringARemovalWaitsAndCreatesNoEntityForTheRemovedDelta() throws Exception {
		String tag = suffix();
		String delta = proposed(this.michael, "Cloud " + tag, null, value(this.owner, "x"));
		proposed(this.michael, "Other " + tag, null, value(this.owner, "x"));
		CountDownLatch written = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<?> removal = uncommitted(() -> this.deltas.delete(michaelPrincipal(), UUID.fromString(this.solution),
				UUID.fromString(delta), 1L), written, release);
		assertThat(written.await(30, TimeUnit.SECONDS)).isTrue();
		Future<MvcTestResult> goLive = goLiveRequest();
		stillWaiting(goLive);
		release.countDown();
		removal.get(30, TimeUnit.SECONDS);
		assertThat(goLive.get(60, TimeUnit.SECONDS)).hasStatus(HttpStatus.OK);
		assertThat(count("SELECT count(*) FROM entities WHERE name = 'Cloud " + tag + "'")).isZero();
		assertThat(count("SELECT count(*) FROM entities WHERE name = 'Other " + tag + "'")).isOne();
	}

	@Test
	void anEditDoesNotWaitForAnotherWriteThatHoldsTheSharedLockOfTheSolution() throws Exception {
		String delta = proposed(this.michael, "First", null, value(this.owner, "x"));
		// another write of a delta of the solution is running: it holds the solution FOR SHARE until it commits
		try (Connection other = OeaDatabases.asSuperuser(postgres)) {
			other.setAutoCommit(false);
			try (Statement statement = other.createStatement()) {
				statement.execute("SELECT 1 FROM solutions WHERE id = '" + this.solution + "' FOR SHARE");
			}
			Future<MvcTestResult> edit = this.pool.submit(() -> put(this.michael, this.solution, delta,
					whole("First 2", null, value(this.owner, "x"))));
			assertThat(edit.get(20, TimeUnit.SECONDS)).hasStatus(HttpStatus.OK);
			other.rollback();
		}
		assertThat(text("SELECT name FROM entity_deltas WHERE id = ?::uuid", delta)).isEqualTo("First 2");
	}

	@Test
	void anEditOfACompletedSolutionAnswers409AlsoWithTheCurrentVersion() throws Exception {
		String delta = proposed(this.michael, "CRM Clowd", null, value(this.owner, "x"));
		try (RunningGoLive goLive = new RunningGoLive()) {
			goLive.commit(delta);
		}
		long current = read(delta).path("version").asLong();
		MvcTestResult result = this.mvc.put().uri("/api/v1/solutions/" + this.solution + "/deltas/" + delta)
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.header(CsrfOriginFilter.HEADER, this.michael.csrfToken())
			.header("If-Match", "\"" + current + "\"")
			.contentType("application/json").content(whole("X", null, value(this.owner, "x")).toString()).exchange();
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
	}


	private MvcTestResult getDelta(TestSession session, String solutionId, String deltaId) {
		return this.mvc.get()
			.uri("/api/v1/solutions/" + solutionId + "/deltas/" + deltaId)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	private String deltaOf(TestSession session, ObjectNode body) {
		return created(create(session, this.solution, body)).path("id").asString();
	}

	private JsonNode changeOf(JsonNode delta, UUID property) {
		for (JsonNode change : delta.path("changes")) {
			if (property.toString().equals(change.path("propertyDefId").asString())) {
				return change;
			}
		}
		throw new AssertionError("no change of " + property);
	}

	private List<Map<String, Object>> changesOf(String type) {
		return this.jdbc.queryForList("""
				SELECT c.property_name, c.old_value, c.new_value, c.value_protection, c.new_value_enc IS NOT NULL AS enc,
				       c.system_field, e.entity_id, e.actor_person_id
				FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.event_type = ? AND e.target_id = ? AND e.id = (
				    SELECT max(id) FROM audit.events WHERE event_type = ? AND target_id = ?)
				ORDER BY c.property_name""", type, this.solution, type, this.solution);
	}

	/** The name of a test property without the suffix that keeps the names of the tests apart. */
	private static String plain(String name) {
		return name.replaceFirst(" [0-9a-f]{8}$", "");
	}

	private static Map<String, String> pairs(List<Map<String, Object>> changes) {
		Map<String, String> result = new java.util.TreeMap<>();
		changes.forEach((change) -> result.put(plain((String) change.get("property_name")),
				change.get("old_value") + ">" + change.get("new_value")));
		return result;
	}

	private int erp() {
		int erp = entity(this.application, "ERP-Core");
		this.jdbc.update("""
				INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, 'IT'), (?, ?, 'v4')""",
				erp, this.owner, erp, this.release);
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_int) VALUES (?, ?, 250)",
				erp, this.users);
		return erp;
	}

	private String catalogText(int entity, UUID property) {
		return this.jdbc.queryForObject(
				"SELECT value_text FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?", String.class,
				entity, property);
	}

	private static ObjectNode modified(int entityId, String name, String description, ObjectNode... values) {
		ObjectNode body = modification(name, description, values);
		body.put("deltaType", "modified").put("entityId", entityId);
		return body;
	}

	private static ObjectNode modification(String name, String description, ObjectNode... values) {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		if (name != null) {
			body.put("name", name);
		}
		if (description != null) {
			body.put("description", description);
		}
		ArrayNode properties = body.putArray("properties");
		for (ObjectNode value : values) {
			properties.add(value);
		}
		return body;
	}

	private MvcTestResult put(TestSession session, String solutionId, String deltaId, ObjectNode body) {
		return this.mvc.put()
			.uri("/api/v1/solutions/" + solutionId + "/deltas/" + deltaId)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json")
			.content(body.toString())
			.exchange();
	}

	private Map<String, Object> event(String type) {
		return this.jdbc.queryForMap("""
				SELECT details->>'deltaType' AS type, details->>'name' AS name, details->>'metatypeId' AS metatype,
				       details->>'entityId' AS entity, details->>'deltaId' AS delta, details::text AS details
				FROM audit.events WHERE event_type = ? AND target_id = ? ORDER BY id DESC LIMIT 1""", type,
				this.solution);
	}

	private MvcTestResult create(TestSession session, String solutionId, ObjectNode body) {
		return this.mvc.post()
			.uri("/api/v1/solutions/" + solutionId + "/deltas")
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json")
			.content(body.toString())
			.exchange();
	}

	private MvcTestResult delete(TestSession session, String solutionId, String deltaId) {
		return this.mvc.delete()
			.uri("/api/v1/solutions/" + solutionId + "/deltas/" + deltaId)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.exchange();
	}

	private MvcTestResult get(TestSession session, String solutionId) {
		return this.mvc.get()
			.uri("/api/v1/solutions/" + solutionId + "/deltas")
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	private void fillers(String solutionId, int count) {
		this.jdbc.update("""
				INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by)
				SELECT gen_random_uuid(), ?::uuid, 'new', ?, 'Filler ' || n, ? FROM generate_series(1, ?) n""",
				solutionId, this.component, this.michaelId, count);
	}

	private MvcTestResult getQuery(TestSession session, String solutionId, String query) {
		return this.mvc.get()
			.uri("/api/v1/solutions/" + solutionId + "/deltas?" + query)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	private JsonNode page(TestSession session, String solutionId, String query) {
		MvcTestResult result = getQuery(session, solutionId, query);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return json(result);
	}

	private JsonNode list(TestSession session, String solutionId) {
		MvcTestResult result = get(session, solutionId);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return json(result);
	}

	private ObjectNode newEntity(String name, String description, ObjectNode... values) {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("deltaType", "new");
		body.put("metatypeId", this.application.toString()).put("name", name);
		if (description != null) {
			body.put("description", description);
		}
		ArrayNode properties = body.putArray("properties");
		for (ObjectNode value : values) {
			properties.add(value);
		}
		return body;
	}

	private static ObjectNode retiring(int entityId) {
		return JsonMapper.shared().createObjectNode().put("deltaType", "retiring").put("entityId", entityId);
	}

	private static ObjectNode value(UUID property, String value) {
		return JsonMapper.shared().createObjectNode().put("propertyDefId", property.toString()).put("value", value);
	}

	private static JsonNode created(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return json(result);
	}

	private static JsonNode assertInvalid(MvcTestResult result, String field) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		JsonNode problem = json(result);
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:validation-failed");
		List<String> fields = new ArrayList<>();
		problem.path("invalidFields").forEach((node) -> fields.add(node.asString()));
		assertThat(fields).contains(field);
		return problem;
	}

	private static Map<String, JsonNode> byName(JsonNode properties) {
		Map<String, JsonNode> byName = new java.util.HashMap<>();
		properties.forEach((property) -> byName.put(property.path("propertyName").asString().replaceAll(" [0-9a-f]{8}$", ""),
				property));
		return byName;
	}

	private int deltas() {
		return count("SELECT count(*) FROM entity_deltas WHERE solution_id = '" + this.solution + "'");
	}

	private String solution(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?)
				RETURNING id::text""", String.class, name + " " + suffix(), this.michaelId, this.michaelId);
	}

	private static void execute(String sql) {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			statement.execute(sql);
		}
		catch (SQLException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static void setStatus(String solutionId, String status) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			statement.execute("UPDATE solutions SET status = '" + status + "' WHERE id = '" + solutionId + "'");
		}
	}

	private UUID metatype(String name, boolean connection) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, ?) RETURNING id""", UUID.class,
				name + " " + suffix(), connection);
	}

	private UUID property(String name, String dataType, String mode, UUID scopingType, UUID refMetatype) {
		return this.jdbc.queryForObject("""
				INSERT INTO property_definitions
				    (name, sql_column_name, data_type, visibility_mode, scoping_connection_type_id, ref_metatype_id)
				VALUES (?, ?, ?, ?, ?, ?) RETURNING id""", UUID.class, name + " " + suffix(),
				"p_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12), dataType, mode, scopingType,
				refMetatype);
	}

	private void map(UUID property, String necessity) {
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, ?, DATE '2026-01-01', 'organization')""", this.application, property, necessity);
	}

	private int entity(UUID type, String name) {
		return this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id", Integer.class, type,
				name, this.michaelId);
	}

	private long personOf(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, session.sessionId());
	}

	private int count(String sql) {
		Integer count = this.jdbc.queryForObject(sql, Integer.class);
		return (count != null) ? count : 0;
	}

	private static JsonNode json(MvcTestResult result) {
		try {
			return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-solution-deltas").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
