package io.oea.app.solution;

import static org.assertj.core.api.Assertions.assertThat;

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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Specs repository/entity-details, the requirements "Details in the state of a solution" and "Connections in the
 * state of a solution" (design D5 of us-066-lineage-view): an entity as the solution sees it, the proposed entity by
 * its delta, and the connections with the other ends' names and lifecycles in the solution.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SolutionEntityDetailsTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = PlateausTests.tempDirectory() + "/setup-token";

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

	private TestPrincipals principals;

	private TestSession michael;

	private long michaelId;

	private UUID application;

	private UUID flowType;

	private UUID cost;

	private UUID release;

	private String baseline;

	private String target2027;

	private String target2028;

	private String crm;

	private String analytics;

	private String website;

	private int legacy;

	private int erp;

	private int dwh;

	private long clock;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.michael = this.principals.personWithIdpRole("solution-architect");
		this.michaelId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.michael.sessionId());
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE deleted_at IS NULL",
				this.michaelId);
		this.jdbc.update("""
				INSERT INTO plateaus (id, name, status, created_by) VALUES (gen_random_uuid(), 'Baseline', 'baseline', ?)
				ON CONFLICT DO NOTHING""", this.michaelId);
		this.baseline = this.jdbc.queryForObject("SELECT id::text FROM plateaus WHERE status = 'baseline'", String.class);
		this.target2027 = plateau("Target 2027", this.baseline, "catalog");
		this.target2028 = plateau("Target 2028", this.target2027, "predecessor");
		this.application = metatype("Application", false);
		this.flowType = metatype("Flow", true);
		this.cost = property("Cost", "role-restricted");
		this.release = property("Release", "public");
		this.jdbc.update("""
				INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES
				    (?, 'enterprise-architect', 'read')""", this.cost);
		this.crm = solution("CRM Replacement", this.baseline, this.target2027);
		this.analytics = solution("Analytics Platform", this.target2027, this.target2028);
		this.website = solution("Website Relaunch", null, null);
		this.legacy = entity(this.application, "CRM-Legacy");
		this.erp = entity(this.application, "ERP-Core");
		this.dwh = entity(this.application, "DWH");
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, 'CC-1')",
				this.erp, this.release);
		this.clock = 0;
	}

	// ── the state of an entity ───────────────────────────────────────────────

	@Test
	void anEntityWithoutADeltaIsTheEntryOfTheBaseline() {
		JsonNode details = ok(this.crm, "entityId=" + this.erp);
		JsonNode entry = ok("/api/v1/solutions/" + this.crm + "/landscape/" + this.erp);
		assertThat(details.path("name").asString()).isEqualTo(entry.path("name").asString());
		assertThat(details.path("version").asInt()).isEqualTo(entry.path("version").asInt());
		assertThat(details.path("lifecycle").asString()).isEqualTo("active");
		assertThat(details.path("properties")).isEqualTo(entry.path("properties"));
		assertThat(details.path("description").asString()).isEqualTo(entry.path("description").asString());
		assertThat(details.path("solution").path("name").asString()).startsWith("CRM Replacement");
		assertThat(details.path("deltaId").isNull()).isTrue();
		assertThat(details.path("id").asInt()).isEqualTo(this.erp);
	}

	@Test
	void aModifiedDeltaShowsTheTargetStateOfTheDiff() {
		modified(this.crm, this.erp, "name", "ERP-Core 2");
		modifiedProperty(this.crm, this.erp, this.release, "R2");
		JsonNode details = ok(this.crm, "entityId=" + this.erp);
		assertThat(details.path("lifecycle").asString()).isEqualTo("modified");
		assertThat(details.path("name").asString()).isEqualTo("ERP-Core 2");
		JsonNode diff = ok("/api/v1/solutions/" + this.crm + "/diff");
		JsonNode entry = diff.path("entries").get(0);
		assertThat(entry.path("entityId").asInt()).isEqualTo(this.erp);
		for (JsonNode field : entry.path("fields")) {
			if (this.release.toString().equals(field.path("propertyDefId").asString())) {
				JsonNode shown = details.path("properties").get(0);
				assertThat(shown.path("propertyDefId").asString()).isEqualTo(this.release.toString());
				assertThat(shown.path("valueText").asString()).isEqualTo(field.path("target").path("valueText").asString());
				assertThat(shown.path("valueText").asString()).isEqualTo("R2");
			}
			if ("name".equals(field.path("field").asString())) {
				assertThat(details.path("name").asString()).isEqualTo(field.path("target").path("valueText").asString());
			}
		}
		// the repository keeps the old state
		assertThat(this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, this.erp))
			.isEqualTo("ERP-Core");
	}

	@Test
	void aRetiringDeltaMarksTheEntity() {
		retiring(this.crm, this.legacy);
		assertThat(ok(this.crm, "entityId=" + this.legacy).path("lifecycle").asString()).isEqualTo("retiring");
	}

	@Test
	void aProposedEntityIsShownByItsDeltaWithItsValuesAndNoCounts() {
		String delta = proposed(this.crm, "CRM Cloud", this.release, "v1");
		JsonNode details = ok(this.crm, "deltaId=" + delta);
		assertThat(details.path("id").isNull()).isTrue();
		assertThat(details.path("name").asString()).isEqualTo("CRM Cloud");
		assertThat(details.path("lifecycle").asString()).isEqualTo("proposed");
		assertThat(details.path("deltaId").asString()).isEqualTo(delta);
		assertThat(details.path("version").asInt()).isZero();
		assertThat(details.path("metatype").path("id").asString()).isEqualTo(this.application.toString());
		assertThat(details.path("properties").get(0).path("valueText").asString()).isEqualTo("v1");
		assertThat(details.path("connectionCounts")).isEmpty();
		assertThat(details.path("diagramCount").asInt()).isZero();
		assertThat(details.path("changedBy").isNull()).isTrue();
		// a proposal of the layer below is seen by the solution above it, with the solution that proposes it
		JsonNode above = ok(this.analytics, "deltaId=" + delta);
		assertThat(above.path("lifecycle").asString()).isEqualTo("proposed");
		assertThat(above.path("changedBy").path("name").asString()).startsWith("CRM Replacement");
	}

	@Test
	void theBasisPredecessorAppliesTheNamesAndValuesOfTheLayers() {
		modified(this.crm, this.erp, "name", "ERP-Core 2");
		JsonNode details = ok(this.analytics, "entityId=" + this.erp);
		assertThat(details.path("name").asString()).isEqualTo("ERP-Core 2");
		assertThat(details.path("lifecycle").asString()).isEqualTo("active");
		assertThat(details.path("changedBy").path("name").asString()).startsWith("CRM Replacement");
		assertThat(ok(this.crm, "entityId=" + this.erp).path("name").asString()).isEqualTo("ERP-Core 2");
	}

	// ── visibility and audit ─────────────────────────────────────────────────

	@Test
	void aConnectionScopedValueOfAProposedEntityIsRedactedWithoutTheOverrideRole() {
		String delta = proposed(this.crm, "CRM Cloud", this.release, "secret");
		UUID scoping = metatype("Team Assignment", true);
		this.jdbc.update("""
				UPDATE property_definitions SET visibility_mode = 'connection-scoped', scoping_connection_type_id = ?
				WHERE id = ?""", scoping, this.release);
		UUID personType = metatype("Person", false);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", personType);
		try {
			this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", entity(personType, "Michael"), this.michaelId);
			JsonNode hidden = ok(this.crm, "deltaId=" + delta).path("properties").get(0);
			assertThat(hidden.path("redacted").asBoolean()).isTrue();
			assertThat(hidden.path("valueText").isNull()).isTrue();
			String role = "details-override-" + suffix();
			this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)",
					role, role);
			TestSession overrider = this.principals.personWithIdpRoles("solution-architect", role);
			JsonNode shown = json(call(overrider, "/api/v1/solutions/" + this.crm + "/entity-details?deltaId=" + delta))
				.path("properties")
				.get(0);
			assertThat(shown.path("redacted").asBoolean()).isFalse();
			assertThat(shown.path("valueText").asString()).isEqualTo("secret");
		}
		finally {
			this.jdbc.update("UPDATE persons SET entity_id = NULL WHERE id = ?", this.michaelId);
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = NULL WHERE id = 1");
		}
	}

	@Test
	void anOverrideReadOfAnExistingEntityIsAuditedOnceWithTheChannelSolutionEntityDetails() {
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, '500')",
				this.erp, this.cost);
		String role = "details-override-" + suffix();
		this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)", role,
				role);
		TestSession overrider = this.principals.personWithIdpRoles("solution-architect", role);
		int before = overrideEvents();
		// the architect without the read role: redacted, nothing audited
		JsonNode hidden = ok(this.crm, "entityId=" + this.erp);
		assertThat(byName(hidden, "Cost").path("redacted").asBoolean()).isTrue();
		assertThat(overrideEvents()).isEqualTo(before);
		JsonNode shown = json(call(overrider, "/api/v1/solutions/" + this.crm + "/entity-details?entityId=" + this.erp));
		assertThat(byName(shown, "Cost").path("valueText").asString()).isEqualTo("500");
		assertThat(overrideEvents()).isEqualTo(before + 1);
		JsonNode event = JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'property-override-access'
				ORDER BY id DESC LIMIT 1""", String.class));
		assertThat(event.path("channel").asString()).isEqualTo("solution-entity-details");
		assertThat(event.path("properties").get(0).path("entityIds").valueStream().map(JsonNode::asInt))
			.containsExactly(this.erp);
	}

	// ── what may be changed (US-174, design D2 of us-174-edit-in-properties-panel) ─────────────────────

	@Test
	void aWriterOfSolutionsMayChangeNameAndTheWritablePropertiesAndSeesNoDeltaYet() {
		JsonNode details = ok(this.crm, "entityId=" + this.erp);
		assertThat(details.path("nameWritable").asBoolean()).isTrue();
		assertThat(details.path("ownDelta").isNull()).isTrue();
		assertThat(details.path("solution").path("completed").asBoolean()).isFalse();
		JsonNode release = field(details, this.release);
		assertThat(release.path("readable").asBoolean()).isTrue();
		assertThat(release.path("writable").asBoolean()).isTrue();
		// a restricted property the writer may not read is listed as not readable, with or without a value
		JsonNode cost = field(details, this.cost);
		assertThat(cost.path("readable").asBoolean()).isFalse();
		assertThat(cost.path("writable").asBoolean()).isFalse();
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, '42')",
				this.erp, this.cost);
		JsonNode withValue = field(ok(this.crm, "entityId=" + this.erp), this.cost);
		assertThat(withValue.path("readable").asBoolean()).isFalse();
		assertThat(withValue.path("writable").asBoolean()).isFalse();
	}

	@Test
	void theDeltaOfTheSolutionIsNamedWithItsVersionAndTypeAndNeverTheOneOfAnotherSolution() {
		modified(this.crm, this.erp, "name", "ERP-Core 2");
		String delta = this.jdbc.queryForObject("SELECT id::text FROM entity_deltas WHERE solution_id = ?::uuid AND entity_id = ?",
				String.class, this.crm, this.erp);
		JsonNode own = ok(this.crm, "entityId=" + this.erp).path("ownDelta");
		assertThat(own.path("id").asString()).isEqualTo(delta);
		assertThat(own.path("deltaType").asString()).isEqualTo("modified");
		assertThat(own.path("version").asInt()).isEqualTo(this.jdbc.queryForObject(
				"SELECT version FROM entity_deltas WHERE id = ?::uuid", Integer.class, delta));
		// another solution changes the same entity: it holds no delta of its own for it
		assertThat(ok(this.website, "entityId=" + this.erp).path("ownDelta").isNull()).isTrue();
		retiring(this.website, this.legacy);
		JsonNode retired = ok(this.website, "entityId=" + this.legacy);
		assertThat(retired.path("ownDelta").path("deltaType").asString()).isEqualTo("retiring");
	}

	@Test
	void aRetiringEntityIsReadOnlyAlsoWhenAnEarlierSolutionRetiresIt() {
		retiring(this.crm, this.legacy);
		for (String solution : new String[] { this.crm, this.analytics }) {
			JsonNode details = ok(solution, "entityId=" + this.legacy);
			assertThat(details.path("lifecycle").asString()).isEqualTo("retiring");
			assertThat(details.path("nameWritable").asBoolean()).isFalse();
			details.path("fields").forEach((field) -> assertThat(field.path("writable").asBoolean()).isFalse());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "implemented", "archived" })
	void aCompletedSolutionChangesNothing(String status) {
		this.jdbc.update("UPDATE solutions SET status = ? WHERE id = ?::uuid", status, this.crm);
		JsonNode details = ok(this.crm, "entityId=" + this.erp);
		assertThat(details.path("solution").path("completed").asBoolean()).isTrue();
		assertThat(details.path("nameWritable").asBoolean()).isFalse();
		details.path("fields").forEach((field) -> assertThat(field.path("writable").asBoolean()).isFalse());
		// the open solutions around it stay writable
		assertThat(ok(this.website, "entityId=" + this.erp).path("nameWritable").asBoolean()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "draft", "proposed", "approved", "in-progress" })
	void anOpenSolutionIsWritableInEveryStatusBeforeItIsCompleted(String status) {
		this.jdbc.update("UPDATE solutions SET status = ? WHERE id = ?::uuid", status, this.crm);
		assertThat(ok(this.crm, "entityId=" + this.erp).path("nameWritable").asBoolean()).isTrue();
	}

	@Test
	void aProposalIsWritableOnlyInTheSolutionThatMadeIt() {
		String delta = proposed(this.crm, "CRM Cloud", this.release, "v1");
		JsonNode own = ok(this.crm, "deltaId=" + delta);
		assertThat(own.path("nameWritable").asBoolean()).isTrue();
		assertThat(own.path("ownDelta").path("id").asString()).isEqualTo(delta);
		assertThat(own.path("ownDelta").path("deltaType").asString()).isEqualTo("new");
		assertThat(field(own, this.release).path("writable").asBoolean()).isTrue();
		assertThat(field(own, this.cost).path("readable").asBoolean()).isFalse();
		JsonNode other = ok(this.analytics, "deltaId=" + delta);
		assertThat(other.path("nameWritable").asBoolean()).isFalse();
		assertThat(other.path("ownDelta").isNull()).isTrue();
		other.path("fields").forEach((field) -> assertThat(field.path("writable").asBoolean()).isFalse());
	}

	@Test
	void aConnectionAndAnImportedEntityAreNotChangedInASolutionExceptTheValuesOfTheOrganization() {
		int flow = flow(this.erp, this.legacy);
		JsonNode connection = ok(this.crm, "entityId=" + flow);
		assertThat(connection.path("nameWritable").asBoolean()).isFalse();
		connection.path("fields").forEach((field) -> assertThat(field.path("writable").asBoolean()).isFalse());
		this.jdbc.update("UPDATE entities SET source_package_id = 'pkg', source_package_version = '1', source_package_name = 'Pkg' WHERE id = ?",
				this.dwh);
		JsonNode imported = ok(this.crm, "entityId=" + this.dwh);
		assertThat(imported.path("nameWritable").asBoolean()).isFalse();
		assertThat(field(imported, this.release).path("writable").asBoolean()).isTrue();
	}

	@Test
	void aReaderWithoutSolutionWriteMayChangeNothing() {
		TestSession franz = this.principals.personWithIdpRole("viewer");
		JsonNode details = PlateausTests.body(call(franz, "/api/v1/solutions/" + this.crm + "/entity-details?entityId=" + this.erp));
		assertThat(details.path("nameWritable").asBoolean()).isFalse();
		details.path("fields").forEach((field) -> assertThat(field.path("writable").asBoolean()).isFalse());
		assertThat(field(details, this.release).path("readable").asBoolean()).isTrue();
	}

	private static JsonNode field(JsonNode details, UUID property) {
		return details.path("fields")
			.valueStream()
			.filter((field) -> property.toString().equals(field.path("propertyDefId").asString()))
			.findFirst()
			.orElseThrow();
	}

	// ── connections ──────────────────────────────────────────────────────────

	@Test
	void aConnectionKeepsItsRepositoryValuesAndRetiresWithAnEndpoint() {
		int flow = flow(this.erp, this.legacy);
		retiring(this.crm, this.legacy);
		JsonNode details = ok(this.crm, "entityId=" + flow);
		assertThat(details.path("connection").asBoolean()).isTrue();
		assertThat(details.path("lifecycle").asString()).isEqualTo("retiring");
		assertThat(details.path("source").path("name").asString()).isEqualTo("ERP-Core");
		assertThat(details.path("target").path("name").asString()).isEqualTo("CRM-Legacy");
		assertThat(ok(this.website, "entityId=" + flow).path("lifecycle").asString()).isEqualTo("active");
	}

	@Test
	void aRetiringEndMarksTheConnectionAndARenamedEndHasItsNewNameAndSortsByIt() {
		int toLegacy = flow(this.erp, this.legacy);
		int toDwh = flow(this.erp, this.dwh);
		int toOther = flow(this.erp, entity(this.application, "Billing"));
		retiring(this.crm, this.legacy);
		modified(this.crm, this.dwh, "name", "Zeta Platform");
		JsonNode page = connections(this.crm, this.erp, "outgoing", "");
		List<JsonNode> items = page.path("items").valueStream().toList();
		assertThat(items.stream().map((item) -> item.path("otherEnd").path("name").asString()))
			.containsExactly("Billing", "CRM-Legacy", "Zeta Platform");
		assertThat(items.get(1).path("id").asInt()).isEqualTo(toLegacy);
		assertThat(items.get(1).path("lifecycle").asString()).isEqualTo("retiring");
		assertThat(items.get(1).path("otherEnd").path("lifecycle").asString()).isEqualTo("retiring");
		assertThat(items.get(2).path("id").asInt()).isEqualTo(toDwh);
		assertThat(items.get(2).path("lifecycle").asString()).isEqualTo("active");
		assertThat(items.get(0).path("id").asInt()).isEqualTo(toOther);
		// from the other end: the connection retires with the entity itself
		JsonNode incoming = connections(this.crm, this.legacy, "incoming", "");
		assertThat(incoming.path("items").get(0).path("lifecycle").asString()).isEqualTo("retiring");
		// the repository (no solution) is unchanged
		assertThat(ok("/api/v1/entities/" + this.erp + "/connections?metatypeId=" + this.flowType
				+ "&direction=outgoing").path("items").get(2).path("otherEnd").path("name").asString()).isEqualTo("DWH");
	}

	@Test
	void theCursorOfTheConnectionsOfASolutionLeadsToTheNextPage() {
		for (String name : List.of("A", "B", "C")) {
			flow(this.erp, entity(this.application, name));
		}
		JsonNode first = connections(this.crm, this.erp, "outgoing", "&pageSize=2");
		assertThat(first.path("items")).hasSize(2);
		JsonNode second = connections(this.crm, this.erp, "outgoing",
				"&pageSize=2&page=1&cursor=" + first.path("nextCursor").asString());
		assertThat(second.path("items").get(0).path("otherEnd").path("name").asString()).isEqualTo("C");
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 200 })
	void theLastValidPageSizesOfTheConnectionsAreAccepted(int pageSize) {
		assertThat(status(this.michael, connectionsPath(this.crm, this.erp, "outgoing", "&pageSize=" + pageSize)))
			.isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 201 })
	void theFirstInvalidPageSizesOfTheConnectionsAreRejected(int pageSize) {
		assertThat(status(this.michael, connectionsPath(this.crm, this.erp, "outgoing", "&pageSize=" + pageSize)))
			.isEqualTo(400);
	}

	// ── the answers ──────────────────────────────────────────────────────────

	@Test
	void neitherOrBothKeysAreRejectedNamingTheEntity() {
		String delta = proposed(this.crm, "CRM Cloud", this.release, "v1");
		for (String query : List.of("", "entityId=" + this.erp + "&deltaId=" + delta)) {
			MvcTestResult result = call(this.michael, "/api/v1/solutions/" + this.crm + "/entity-details?" + query);
			assertThat(PlateausTests.content(result)).as(query).isNotBlank();
			assertThat(result.getResponse().getStatus()).as(query).isEqualTo(422);
			assertThat(PlateausTests.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("entityId");
		}
	}

	@Test
	void theEntityIdLimitsAreChecked() {
		assertThat(status(this.michael, "/api/v1/solutions/" + this.crm + "/entity-details?entityId=0")).isEqualTo(400);
		// 1 is a valid ID: no such entity is a 404, not a 400
		assertThat(status(this.michael, "/api/v1/solutions/" + this.crm + "/entity-details?entityId=1")).isIn(200, 404);
	}

	@Test
	void unknownThingsAndEntitiesOutsideTheContentAreNotFound() {
		String delta = proposed(this.crm, "CRM Cloud", this.release, "v1");
		String ownProposal = proposed(this.website, "Website", this.release, "x");
		String path = "/api/v1/solutions/" + this.crm + "/entity-details?";
		assertThat(status(this.michael, "/api/v1/solutions/" + UUID.randomUUID() + "/entity-details?entityId=" + this.erp))
			.isEqualTo(404);
		assertThat(status(this.michael, path + "deltaId=" + UUID.randomUUID())).isEqualTo(404);
		// a delta of a solution that is no layer of this one
		assertThat(status(this.michael, path + "deltaId=" + ownProposal)).isEqualTo(404);
		assertThat(status(this.michael, "/api/v1/solutions/" + this.analytics + "/entity-details?deltaId=" + ownProposal))
			.isEqualTo(404);
		assertThat(status(this.michael, "/api/v1/solutions/" + this.analytics + "/entity-details?deltaId=" + delta))
			.isEqualTo(200);
		assertThat(status(this.michael, path + "entityId=" + 2_000_000_000)).isEqualTo(404);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.michaelId, this.dwh);
		assertThat(status(this.michael, path + "entityId=" + this.dwh)).isEqualTo(404);
		assertThat(status(this.michael, connectionsPath(UUID.randomUUID().toString(), this.erp, "outgoing", "")))
			.isEqualTo(404);
		assertThat(status(this.principals.personWithoutRole(), path + "entityId=" + this.erp)).isEqualTo(403);
	}

	// ── helpers ──────────────────────────────────────────────────────────────

	private String connectionsPath(String solution, int entity, String direction, String more) {
		return "/api/v1/entities/" + entity + "/connections?metatypeId=" + this.flowType + "&direction=" + direction
				+ "&solutionId=" + solution + more;
	}

	private JsonNode connections(String solution, int entity, String direction, String more) {
		return ok(connectionsPath(solution, entity, direction, more));
	}

	private JsonNode ok(String solution, String query) {
		return ok("/api/v1/solutions/" + solution + "/entity-details?" + query);
	}

	private JsonNode ok(String path) {
		MvcTestResult result = call(this.michael, path);
		assertThat(result.getResponse().getStatus()).as(() -> PlateausTests.content(result)).isEqualTo(200);
		return PlateausTests.body(result);
	}

	private int status(TestSession session, String path) {
		return call(session, path).getResponse().getStatus();
	}

	private MvcTestResult call(TestSession session, String path) {
		return this.mvc.get()
			.uri(UriComponentsBuilder.fromUriString(path).build(true).toUri())
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.exchange();
	}

	private JsonNode json(MvcTestResult result) {
		assertThat(result.getResponse().getStatus()).as(() -> PlateausTests.content(result)).isEqualTo(200);
		return PlateausTests.body(result);
	}

	private static JsonNode byName(JsonNode details, String name) {
		return details.path("properties")
			.valueStream()
			.filter((value) -> value.path("propertyName").asString().startsWith(name + " "))
			.findFirst()
			.orElseThrow();
	}

	private int overrideEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'",
				Integer.class);
	}

	private String plateau(String name, String succeeds, String basis) {
		return this.jdbc.queryForObject("""
				INSERT INTO plateaus (id, name, status, succeeds, basis, created_by)
				VALUES (gen_random_uuid(), ?, 'target', ?::uuid, ?, ?) RETURNING id::text""", String.class,
				name + " " + suffix(), succeeds, basis, this.michaelId);
	}

	private String solution(String name, String from, String to) {
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by, from_plateau_id, to_plateau_id)
				VALUES (gen_random_uuid(), ?, ?, ?, ?::uuid, ?::uuid) RETURNING id::text""", String.class,
				name + " " + suffix(), this.michaelId, this.michaelId, from, to);
	}

	private UUID metatype(String name, boolean connection) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, ?) RETURNING id""", UUID.class, name + " " + suffix(),
				connection);
	}

	private UUID property(String name, String visibility) {
		UUID id = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES (?, ?, 'string', ?) RETURNING id""", UUID.class, name + " " + suffix(), "p_" + suffix() + suffix(),
				visibility);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization')""", this.application, id);
		return id;
	}

	private int entity(UUID type, String name) {
		return this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id", Integer.class, type,
				name, this.michaelId);
	}

	private int flow(int source, int target) {
		int id = entity(this.flowType, "Flow " + source + "-" + target);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
		return id;
	}

	private String delta(String solutionId, String type, Integer entityId, UUID metatype, String name) {
		this.clock++;
		return this.jdbc.queryForObject("""
				INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, metatype_id, name, created_by, created_at)
				VALUES (gen_random_uuid(), ?::uuid, ?, ?, ?, ?, ?, TIMESTAMPTZ '2026-11-01 00:00:00Z' + ? * interval '1 minute')
				RETURNING id::text""", String.class, solutionId, type, entityId, metatype, name, this.michaelId,
				this.clock);
	}

	private void retiring(String solutionId, int entityId) {
		delta(solutionId, "retiring", entityId, null, null);
	}

	/** A delta new through the API, with one value, so that its values are stored as the service stores them. */
	private String proposed(String solutionId, String name, UUID property, String value) {
		ObjectNode body = JsonMapper.shared()
			.createObjectNode()
			.put("deltaType", "new")
			.put("metatypeId", this.application.toString())
			.put("name", name);
		ArrayNode properties = body.putArray("properties");
		properties.add(JsonMapper.shared().createObjectNode().put("propertyDefId", property.toString()).put("value", value));
		MvcTestResult result = this.mvc.post()
			.uri("/api/v1/solutions/" + solutionId + "/deltas")
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.header(CsrfOriginFilter.HEADER, this.michael.csrfToken())
			.contentType("application/json")
			.content(body.toString())
			.exchange();
		assertThat(result.getResponse().getStatus()).as(() -> PlateausTests.content(result)).isEqualTo(201);
		return PlateausTests.body(result).path("id").asString();
	}

	private void modified(String solutionId, int entityId, String field, String value) {
		String delta = delta(solutionId, "modified", entityId, null, null);
		this.jdbc.update("""
				INSERT INTO entity_delta_property_values (id, delta_id, system_field, after_value_text)
				VALUES (gen_random_uuid(), ?::uuid, ?, ?)""", delta, field, value);
	}

	private void modifiedProperty(String solutionId, int entityId, UUID property, String value) {
		String delta = this.jdbc.queryForList("SELECT id::text FROM entity_deltas WHERE solution_id = ?::uuid AND entity_id = ?",
				String.class, solutionId, entityId).stream().findFirst().orElseGet(() -> delta(solutionId, "modified", entityId, null, null));
		this.jdbc.update("""
				INSERT INTO entity_delta_property_values (id, delta_id, property_def_id, after_value_text, before_value_text)
				VALUES (gen_random_uuid(), ?::uuid, ?, ?, 'CC-1')""", delta, property, value);
	}

	private static String suffix() {
		return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
	}

}
