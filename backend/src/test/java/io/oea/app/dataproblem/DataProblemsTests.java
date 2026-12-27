package io.oea.app.dataproblem;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.config.security.SessionCookie;
import io.oea.core.metamodel.BuiltInMetatypes;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec platform/message-log (US-172; design D1 to D3 and D8 of us-172-message-log): the data problems with their
 * kinds, severity, order, paging, filters and visibility. Every test works with its own metatype; a read first
 * appends an audit event, as a committed write does, so that the shared list is computed for the current data.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DataProblemsTests {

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

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private AuditWriter audit;

	private TestPrincipals principals;

	private String suffix;

	private UUID type;

	private UUID owner;

	private UUID cost;

	private long creator;

	private final Map<UUID, String> names = new HashMap<>();

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.suffix = UUID.randomUUID().toString().substring(0, 8);
		this.creator = person("Creator");
		this.type = metatype("Application " + this.suffix, false, null, 1);
		this.owner = property("Owner", "public", null);
		this.cost = property("Cost center", "public", null);
		mapping(this.type, this.owner, "mandatory", 0);
		mapping(this.type, this.cost, "warning", 0);
	}

	// Requirement: Read of the data problems

	@Test
	void missingValuesAreErrorsBeforeWarnings() {
		entity("SAP ERP", this.type);
		JsonNode result = ok(read(reader(), "?metatypeId=" + this.type));
		assertThat(descriptions(result)).containsExactly("SAP ERP/Owner/mandatory-missing/error",
				"SAP ERP/Cost center/recommended-missing/warning");
		assertThat(result.path("page").path("totalElements").asInt()).isEqualTo(2);
		JsonNode first = result.path("items").get(0);
		assertThat(first.path("metatypeName").asString()).isEqualTo("Application " + this.suffix);
		assertThat(first.path("field").asString()).isEqualTo(this.owner.toString());
		assertThat(first.path("label").asString()).startsWith("Owner");
		assertThat(first.path("solution").isNull()).isTrue();
		assertThat(first.path("deltaId").isNull()).isTrue();
	}

	@Test
	void aValueRowRemovesTheProblemAndClearingItBringsItBack() {
		int entity = entity("SAP ERP", this.type);
		value(entity, this.owner, "Kurt");
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + this.type))))
			.containsExactly("SAP ERP/Cost center/recommended-missing/warning");
		this.jdbc.update("DELETE FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?", entity, this.owner);
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + this.type))))
			.containsExactly("SAP ERP/Owner/mandatory-missing/error", "SAP ERP/Cost center/recommended-missing/warning");
	}

	@Test
	void anInheritedMappingCountsAndTheTypeFilterIsExact() {
		UUID sub = metatype("Subtype " + this.suffix, false, this.type, 1);
		entity("Child", sub);
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + sub))))
			.containsExactly("Child/Owner/mandatory-missing/error", "Child/Cost center/recommended-missing/warning");
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + this.type)))).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "-1, true", "0, true", "1, false" })
	void aMappingValidFromTomorrowIsNotListed(int daysFromToday, boolean listed) {
		UUID later = property("Later", "public", null);
		UUID typeOfLater = metatype("Dated " + this.suffix + daysFromToday, false, null, 1);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, sort_order, scope)
				VALUES (?, ?, 'mandatory', ?, 0, 'organization')""", typeOfLater, later,
				java.sql.Date.valueOf(LocalDate.now(java.time.ZoneOffset.UTC).plusDays(daysFromToday)));
		entity("Dated", typeOfLater);
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + typeOfLater))).size()).isEqualTo(listed ? 1 : 0);
	}

	@Test
	void aConnectionIsListedLikeAnEntity() {
		UUID connectionType = metatype("Flow " + this.suffix, true, null, 1);
		mapping(connectionType, this.owner, "mandatory", 0);
		int a = entity("A", this.type);
		int b = entity("B", this.type);
		int connection = entity("Flows A to B", connectionType);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				connection, a, b);
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + connectionType))))
			.containsExactly("Flows A to B/Owner/mandatory-missing/error");
	}

	@Test
	void aStructuringAidHasNoProblem() {
		entity("Group", BuiltInMetatypes.STRUCTURING_AID);
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + BuiltInMetatypes.STRUCTURING_AID)))).isEmpty();
	}

	@Test
	void aDeletedEntityAndItsIssueAreNotListed() {
		int entity = entity("SAP ERP", this.type);
		UUID solution = solution("CRM migration", "implemented");
		issue(solution, entity, this.owner, "mandatory-missing", null);
		assertThat(ok(read(reader(), "?metatypeId=" + this.type)).path("page").path("totalElements").asInt())
			.isEqualTo(2);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.creator, entity);
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + this.type)))).isEmpty();
	}

	// Requirement: Read of the data problems (proposals and open issues)

	@ParameterizedTest
	@CsvSource({ "draft, true", "proposed, true", "approved, true", "in-progress, true", "implemented, false",
			"archived, false" })
	void aProposalOfAnOpenSolutionIsListedWithItsSolution(String status, boolean listed) {
		UUID solution = solution("CRM " + status, status);
		UUID delta = proposal(solution, "Salesforce", this.type);
		this.jdbc.update("INSERT INTO entity_delta_property_values (id, delta_id, property_def_id, after_value_text) VALUES (gen_random_uuid(), ?, ?, 'Kurt')",
				delta, this.owner);
		JsonNode result = ok(read(reader(), "?metatypeId=" + this.type));
		if (!listed) {
			assertThat(descriptions(result)).isEmpty();
			return;
		}
		assertThat(descriptions(result)).containsExactly("Salesforce/Cost center/recommended-missing/warning");
		JsonNode row = result.path("items").get(0);
		assertThat(row.path("entityId").isNull()).isTrue();
		assertThat(row.path("deltaId").asString()).isEqualTo(delta.toString());
		assertThat(row.path("solution").path("name").asString()).isEqualTo("CRM " + status + " " + this.suffix);
	}

	@Test
	void aProposalOfAnExtensionMetatypeIsNotChecked() {
		UUID solution = solution("Extension solution", "draft");
		UUID configuration = this.jdbc.queryForObject("""
				INSERT INTO metamodel_configurations (id, scope, parent_id, solution_id, name)
				VALUES (gen_random_uuid(), 'solution', '00000000-0000-0000-0000-000000000001', ?, ?) RETURNING id""",
				UUID.class, solution, "Extension " + this.suffix);
		UUID extension = this.jdbc.queryForObject(
				"INSERT INTO metatypes (config_id, name) VALUES (?, ?) RETURNING id", UUID.class, configuration,
				"Extension " + this.suffix);
		mapping(extension, this.owner, "mandatory", 0);
		proposal(solution, "Proposed", extension);
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + extension)))).isEmpty();
	}

	@Test
	void anOpenIssueThatHoldsIsOneRowWithTheMissingValue() {
		int entity = entity("Salesforce", this.type);
		UUID solution = solution("CRM migration", "implemented");
		UUID issue = issue(solution, entity, this.owner, "mandatory-missing", null);
		JsonNode result = ok(read(reader(), "?metatypeId=" + this.type));
		assertThat(descriptions(result)).containsExactly("Salesforce/Owner/mandatory-missing/error",
				"Salesforce/Cost center/recommended-missing/warning");
		JsonNode row = result.path("items").get(0);
		assertThat(row.path("issueId").asString()).isEqualTo(issue.toString());
		assertThat(row.path("solution").path("name").asString()).isEqualTo("CRM migration " + this.suffix);
		assertThat(result.path("items").get(1).path("issueId").isNull()).isTrue();
	}

	@Test
	void anIssueThatWasResolvedOrNoLongerHoldsIsNotListed() {
		int resolved = entity("Resolved", this.type);
		int solved = entity("Solved", this.type);
		UUID solution = solution("CRM migration", "implemented");
		UUID issue = issue(solution, resolved, this.cost, "mandatory-missing", null);
		this.jdbc.update("UPDATE solution_open_issues SET resolution = 'removed', resolved_at = now(), resolved_by = ? WHERE id = ?",
				this.creator, issue);
		issue(solution, solved, this.cost, "mandatory-missing", null);
		// "Cost center" is only recommended, so the issue no longer holds
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + this.type))).stream().filter((d) -> d.contains("mandatory-missing")
				&& d.contains("Cost center"))).isEmpty();
	}

	@Test
	void anInvalidValueIssueIsAnErrorOfItsKind() {
		int entity = entity("Salesforce", this.type);
		value(entity, this.owner, "x".repeat(300));
		this.jdbc.update("UPDATE property_definitions SET max_length = 255 WHERE id = ?", this.owner);
		UUID solution = solution("CRM migration", "implemented");
		issue(solution, entity, this.owner, "invalid-value", null);
		JsonNode result = ok(read(reader(), "?metatypeId=" + this.type + "&severity=error"));
		assertThat(descriptions(result)).containsExactly("Salesforce/Owner/invalid-value/error");
	}

	@Test
	void anIssueNotInTheMetamodelAlwaysHolds() {
		int entity = entity("Salesforce", this.type);
		UUID gone = property("Gone", "public", null);
		UUID solution = solution("CRM migration", "implemented");
		issue(solution, entity, gone, "not-in-metamodel", "kept");
		assertThat(descriptions(ok(read(reader(), "?metatypeId=" + this.type + "&severity=error"))))
			.contains("Salesforce/Gone/not-in-metamodel/error");
	}

	// Requirement: Read of the data problems (order and paging)

	@Test
	void theOrderIsTotalAndPagesDoNotOverlap() {
		for (int i = 0; i < 7; i++) {
			entity((i % 2 == 0) ? "alpha" : "Alpha", this.type);
		}
		entity("Beta", this.type);
		List<String> all = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		for (int page = 0; page < 20; page++) {
			JsonNode result = ok(read(reader(), "?metatypeId=" + this.type + "&pageSize=3&page=" + page));
			assertThat(result.path("page").path("totalElements").asInt()).isEqualTo(16);
			assertThat(result.path("page").path("totalPages").asInt()).isEqualTo(6);
			for (JsonNode item : result.path("items")) {
				all.add(item.path("severity").asString());
				assertThat(keys.add(item.path("entityId").asInt() + "/" + item.path("field").asString())).isTrue();
			}
		}
		assertThat(all).hasSize(16);
		assertThat(all.subList(0, 8)).containsOnly("error");
		assertThat(all.subList(8, 16)).containsOnly("warning");
	}

	@Test
	void aPageBeyondTheEndIsEmpty() {
		entity("Only", this.type);
		JsonNode result = ok(read(reader(), "?metatypeId=" + this.type + "&page=3"));
		assertThat(result.path("items")).isEmpty();
		assertThat(result.path("page").path("totalElements").asInt()).isEqualTo(2);
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "200, 200", "0, 400", "201, 400" })
	void pageSizeLimits(int pageSize, int status) {
		assertThat(read(reader(), "?pageSize=" + pageSize)).hasStatus(status);
	}

	@ParameterizedTest
	@CsvSource({ "0, 200", "-1, 400" })
	void pageStartsAtZero(int page, int status) {
		assertThat(read(reader(), "?page=" + page)).hasStatus(status);
	}

	@Test
	void withoutPermissionOrSessionTheReadIsRejected() {
		assertThat(read(this.principals.personWithoutRole(), "")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.mvc.get().uri("/api/v1/data-problems").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	// Requirement: Filters of the data problems

	@Test
	void severityAndTypeFilterTheListAndTheNumber() {
		UUID other = metatype("Other " + this.suffix, false, null, 1);
		mapping(other, this.owner, "mandatory", 0);
		entity("SAP ERP", this.type);
		entity("Other one", other);
		JsonNode errors = ok(read(reader(), "?severity=error&metatypeId=" + this.type));
		assertThat(descriptions(errors)).containsExactly("SAP ERP/Owner/mandatory-missing/error");
		assertThat(errors.path("page").path("totalElements").asInt()).isEqualTo(1);
		JsonNode warnings = ok(read(reader(), "?severity=warning&metatypeId=" + this.type));
		assertThat(descriptions(warnings)).containsExactly("SAP ERP/Cost center/recommended-missing/warning");
		assertThat(read(reader(), "?severity=fatal")).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void aDiagramListsTheEntitiesAndConnectionsDrawnOnIt() {
		UUID connectionType = metatype("Flow " + this.suffix, true, null, 1);
		mapping(connectionType, this.owner, "mandatory", 0);
		int drawn = entity("Drawn", this.type);
		int notDrawn = entity("Not drawn", this.type);
		int other = entity("Other end", this.type);
		int connection = entity("Flows", connectionType);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				connection, drawn, other);
		UUID diagram = diagram("Order to Cash");
		UUID shape = shape(diagram, drawn);
		UUID otherShape = shape(diagram, other);
		this.jdbc.update("""
				INSERT INTO diagram_edges (id, diagram_id, connection_id, source_shape_id, target_shape_id, routing)
				VALUES (gen_random_uuid(), ?, ?, ?, ?, 'straight')""", diagram, connection, shape, otherShape);
		assertThat(notDrawn).isPositive();
		JsonNode result = ok(read(reader(), "?severity=error&diagramId=" + diagram));
		assertThat(descriptions(result)).containsExactlyInAnyOrder("Drawn/Owner/mandatory-missing/error",
				"Other end/Owner/mandatory-missing/error", "Flows/Owner/mandatory-missing/error");
		assertThat(result.path("page").path("totalElements").asInt()).isEqualTo(3);
	}

	@Test
	void aSolutionListsItsIssuesProposalsAndEntitiesWithADelta() {
		int issued = entity("Issued", this.type);
		int changed = entity("Changed", this.type);
		entity("Unrelated", this.type);
		UUID solution = solution("CRM migration", "in-progress");
		UUID other = solution("Other migration", "in-progress");
		issue(other, issued, this.owner, "mandatory-missing", null);
		proposal(solution, "Proposed", this.type);
		this.jdbc.update("""
				INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by)
				VALUES (gen_random_uuid(), ?, 'modified', ?, ?)""", solution, changed, this.creator);
		JsonNode result = ok(read(reader(), "?severity=error&solutionId=" + solution));
		assertThat(descriptions(result)).containsExactlyInAnyOrder("Proposed/Owner/mandatory-missing/error",
				"Changed/Owner/mandatory-missing/error");
		// the issue belongs to the other solution, and the entity has no delta of this one
		assertThat(descriptions(ok(read(reader(), "?severity=error&solutionId=" + other))))
			.containsExactly("Issued/Owner/mandatory-missing/error");
	}

	@Test
	void aCatalogListsTheActiveEntitiesOfItsPrimaryMetatypeOnly() {
		UUID sub = metatype("Subtype " + this.suffix, false, this.type, 1);
		entity("Exact", this.type);
		entity("Child", sub);
		UUID catalog = catalog("Application landscape " + this.suffix, this.type, "instance", this.creator);
		JsonNode result = ok(read(reader(), "?severity=error&catalogId=" + catalog));
		assertThat(descriptions(result)).containsExactly("Exact/Owner/mandatory-missing/error");
	}

	@Test
	void aPersonalCatalogOfAnotherPersonAnswers404() {
		UUID catalog = catalog("Anna " + this.suffix, this.type, "personal", this.creator);
		assertThat(read(reader(), "?catalogId=" + catalog)).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void theEntityFilterStartsAtOne() {
		assertThat(read(reader(), "?entityId=0")).hasStatus(HttpStatus.BAD_REQUEST);
		int status = read(reader(), "?entityId=1").getResponse().getStatus();
		assertThat(status).isIn(200, 404);
		assertThat(read(reader(), "?entityId=2147483647")).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void anEntityListsItsOwnProblemsAndADeletedOneIsEmpty() {
		int entity = entity("SAP ERP", this.type);
		entity("Other", this.type);
		assertThat(descriptions(ok(read(reader(), "?severity=error&entityId=" + entity))))
			.containsExactly("SAP ERP/Owner/mandatory-missing/error");
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.creator, entity);
		JsonNode result = ok(read(reader(), "?entityId=" + entity));
		assertThat(result.path("items")).isEmpty();
		assertThat(result.path("page").path("totalElements").asInt()).isZero();
	}

	@Test
	void twoViewsAreRejectedAndUnknownObjectsAnswer404() {
		UUID diagram = diagram("Order");
		UUID solution = solution("S", "draft");
		assertThat(read(reader(), "?diagramId=" + diagram + "&solutionId=" + solution)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(read(reader(), "?entityId=1&catalogId=" + UUID.randomUUID())).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(read(reader(), "?diagramId=" + UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(read(reader(), "?solutionId=" + UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(read(reader(), "?catalogId=" + UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
		this.jdbc.update("UPDATE diagrams SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.creator, diagram);
		assertThat(read(reader(), "?diagramId=" + diagram)).hasStatus(HttpStatus.NOT_FOUND);
	}

	// Requirement: Nothing hidden in the log

	@Test
	void aPropertyTheCallerMayNotReadIsNeitherListedNorCounted() {
		UUID secret = property("Cost", "role-restricted", null);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?, 'enterprise-architect', 'read')",
				secret);
		mapping(this.type, secret, "mandatory", 0);
		entity("SAP ERP", this.type);
		JsonNode franz = ok(read(reader(), "?metatypeId=" + this.type + "&severity=error"));
		assertThat(descriptions(franz)).containsExactly("SAP ERP/Owner/mandatory-missing/error");
		assertThat(franz.path("page").path("totalElements").asInt()).isEqualTo(1);
		JsonNode architect = ok(read(this.principals.personWithIdpRole("enterprise-architect"),
				"?metatypeId=" + this.type + "&severity=error"));
		assertThat(architect.path("page").path("totalElements").asInt()).isEqualTo(2);
	}

	@Test
	void anOverrideRoleDoesNotWidenTheLogAndWritesNoAuditEvent() {
		UUID secret = property("Cost", "role-restricted", null);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?, 'enterprise-architect', 'read')",
				secret);
		mapping(this.type, secret, "mandatory", 0);
		entity("SAP ERP", this.type);
		String role = "override-" + this.suffix;
		this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)", role,
				role);
		TestSession michael = this.principals.personWithIdpRoles("viewer", role);
		bump();
		Long before = this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type LIKE '%override%'", Long.class);
		JsonNode result = ok(read(michael, "?metatypeId=" + this.type + "&severity=error", false));
		assertThat(descriptions(result)).containsExactly("SAP ERP/Owner/mandatory-missing/error");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type LIKE '%override%'", Long.class))
			.isEqualTo(before);
	}

	@Test
	void aConnectionScopedPropertyIsListedInsideTheScopeOnly() {
		UUID assignment = metatype("Assignment " + this.suffix, true, null, 1);
		UUID scoped = property("Scoped cost", "connection-scoped", assignment);
		mapping(this.type, scoped, "mandatory", 0);
		UUID personType = metatype("Person " + this.suffix, false, null, 1);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", personType);
		try {
			TestSession franz = this.principals.personWithIdpRole("viewer");
			int franzElement = entity("Franz", personType);
			this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", franzElement,
					this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, franz.sessionId()));
			int inside = entity("Inside", this.type);
			entity("Outside", this.type);
			int connection = entity("Assigned", assignment);
			this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
					connection, franzElement, inside);
			JsonNode result = ok(read(franz, "?metatypeId=" + this.type + "&severity=error"));
			assertThat(descriptions(result)).containsExactlyInAnyOrder("Inside/Owner/mandatory-missing/error",
					"Inside/Scoped cost/mandatory-missing/error", "Outside/Owner/mandatory-missing/error");
			assertThat(result.path("page").path("totalElements").asInt()).isEqualTo(3);
			// a proposal can lie in no scope
			proposal(solution("Scoped solution", "draft"), "Proposed", this.type);
			assertThat(descriptions(ok(read(franz, "?metatypeId=" + this.type + "&severity=error"))))
				.doesNotContain("Proposed/Scoped cost/mandatory-missing/error")
				.contains("Proposed/Owner/mandatory-missing/error");
		}
		finally {
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = NULL WHERE id = 1");
		}
	}

	@Test
	void anOpenIssueOfAnUnreadablePropertyIsNotListed() {
		UUID secret = property("Cost", "role-restricted", null);
		int entity = entity("SAP ERP", this.type);
		UUID solution = solution("CRM migration", "implemented");
		issue(solution, entity, secret, "not-in-metamodel", "kept");
		assertThat(descriptions(ok(read(reader(), "?entityId=" + entity + "&severity=error"))))
			.containsExactly("SAP ERP/Owner/mandatory-missing/error");
		assertThat(descriptions(ok(read(this.principals.personWithIdpRole("enterprise-architect"),
				"?entityId=" + entity + "&severity=error")))).doesNotContain("SAP ERP/Cost/not-in-metamodel/error");
	}

	// fixtures

	private TestSession reader() {
		return this.principals.personWithIdpRole("viewer");
	}

	/** Appends an audit event, as a committed write does, and reads. */
	private MvcTestResult read(TestSession session, String query) {
		return read(session, query, true);
	}

	private MvcTestResult read(TestSession session, String query, boolean write) {
		if (write) {
			bump();
		}
		return this.mvc.get()
			.uri("/api/v1/data-problems" + query)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	private void bump() {
		this.transactions.executeWithoutResult((status) -> this.audit.append(
				new AuditEvent("entity.updated", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
						AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, AuditEvent.Actor.system(), "entity", "1", Map.of())));
	}

	private long person(String name) {
		return this.jdbc.queryForObject("INSERT INTO persons (name, email) VALUES (?, ?) RETURNING id", Long.class, name,
				"p-" + UUID.randomUUID() + "@example.org");
	}

	private UUID metatype(String name, boolean connection, UUID base, int unused) {
		UUID id = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, ?, ?) RETURNING id""", UUID.class, name, connection, base);
		return id;
	}

	private UUID property(String name, String mode, UUID scopingType) {
		String column = name.toLowerCase().replace(' ', '_') + "_" + UUID.randomUUID().toString().substring(0, 8);
		UUID id = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode, scoping_connection_type_id)
				VALUES (?, ?, 'string', ?, ?) RETURNING id""", UUID.class, name + " " + this.suffix, column, mode, scopingType);
		this.names.put(id, name);
		return id;
	}

	private void mapping(UUID metatype, UUID property, String necessity, int sort) {
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, sort_order, scope)
				VALUES (?, ?, ?, DATE '2026-01-01', ?, 'organization')""", metatype, property, necessity, sort);
	}

	private int entity(String name, UUID metatype) {
		return this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, version, created_by) VALUES (?, ?, 1, ?) RETURNING id", Integer.class,
				metatype, name, this.creator);
	}

	private void value(int entity, UUID property, String text) {
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, ?)", entity,
				property, text);
	}

	private UUID solution(String name, String status) {
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, status, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?, ?)
				RETURNING id""", UUID.class, name + " " + this.suffix, status, this.creator, this.creator);
	}

	private UUID proposal(UUID solution, String name, UUID metatype) {
		return this.jdbc.queryForObject("""
				INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by)
				VALUES (gen_random_uuid(), ?, 'new', ?, ?, ?) RETURNING id""", UUID.class, solution, metatype, name,
				this.creator);
	}

	private UUID issue(UUID solution, int entity, UUID property, String kind, String kept) {
		return this.jdbc.queryForObject("""
				INSERT INTO solution_open_issues (id, solution_id, entity_id, field, property_def_id, kind, kept_value)
				VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?) RETURNING id""", UUID.class, solution, entity, property.toString(),
				property, kind, kept);
	}

	private UUID diagram(String name) {
		UUID viewpoint = this.jdbc.queryForObject("""
				INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), ?, 'bpmn2', ?) RETURNING id""",
				UUID.class, "Viewpoint " + UUID.randomUUID(), this.creator);
		return this.jdbc.queryForObject("""
				INSERT INTO diagrams (id, name, viewpoint_id, created_by, updated_by)
				VALUES (gen_random_uuid(), ?, ?, ?, ?) RETURNING id""", UUID.class, name + " " + this.suffix, viewpoint,
				this.creator, this.creator);
	}

	private UUID shape(UUID diagram, int entity) {
		return this.jdbc.queryForObject("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (gen_random_uuid(), ?, ?, 0, 0, 100, 50, 0) RETURNING id""", UUID.class, diagram, entity);
	}

	private UUID catalog(String name, UUID metatype, String scope, long createdBy) {
		return this.jdbc.queryForObject("""
				INSERT INTO catalogs (name, primary_metatype_id, scope, created_by, last_modified_by)
				VALUES (?, ?, ?, ?, ?) RETURNING id""", UUID.class, name, metatype, scope, createdBy, createdBy);
	}

	/** Each problem as {@code entity/label/kind/severity}, in the order of the answer. */
	private List<String> descriptions(JsonNode result) {
		List<String> rows = new ArrayList<>();
		for (JsonNode item : result.path("items")) {
			String field = item.path("field").asString();
			String label = field;
			try {
				label = this.names.getOrDefault(UUID.fromString(field), field);
			}
			catch (IllegalArgumentException ex) {
				// a system field
			}
			rows.add(item.path("entityName").asString() + "/" + label + "/" + item.path("kind").asString() + "/"
					+ item.path("severity").asString());
		}
		return rows;
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return JsonMapper.shared().readTree(content(result));
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-data-problems").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
