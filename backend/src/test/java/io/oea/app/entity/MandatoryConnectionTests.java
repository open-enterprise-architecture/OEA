package io.oea.app.entity;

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
import java.nio.file.Files;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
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
 * Specs metamodel/mandatory-connections and repository/mandatory-connections (US-189, REQ-243) at API level on an own
 * database: applications belong to domains by "Belongs To". Kurt defines the rules and writes as enterprise architect,
 * Franz is a viewer. The rules in the metamodel file are in {@code MetamodelFileMandatoryConnectionTests}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MandatoryConnectionTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final String MISSING = "MANDATORY_CONNECTION_MISSING";

	private static final String VIEWS = "/api/v1/views/diagrams/";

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

	private TestSession kurt;

	private TestSession franz;

	private long kurtId;

	private UUID application;

	private UUID domain;

	private UUID belongsTo;

	private int sales;

	private int finance;

	@BeforeEach
	void instance() {
		// every test has its own types, and no rules of the others
		this.jdbc.update("DELETE FROM metatype_mandatory_connections");
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = principals.personWithIdpRoles("metamodel-admin", "enterprise-architect");
		this.franz = principals.personWithIdpRole("viewer");
		this.kurtId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.kurt.sessionId());
		this.application = metatype("Application " + suffix(), false, null);
		this.domain = metatype("Domain " + suffix(), false, null);
		this.belongsTo = metatype("Belongs To " + suffix(), true, null);
		allow(this.belongsTo, "source", this.application);
		allow(this.belongsTo, "target", this.domain);
		this.sales = entity("Sales", this.domain);
		this.finance = entity("Finance", this.domain);
	}

	// ── Define a mandatory connection ─────────────────────────────────────────

	@Test
	void aRuleIsStoredListedWithTheSubtypesAndAudited() {
		int erp = entity("SAP ERP", this.application);
		UUID service = metatype("Service " + suffix(), false, this.application);

		MvcTestResult result = define(this.application, this.belongsTo, "outgoing", this.domain);

		assertThat(status(result)).as(() -> content(result)).isEqualTo(201);
		String rule = body(result).path("id").asString();
		assertThat(body(result).path("connectionMetatype").path("id").asString()).isEqualTo(this.belongsTo.toString());
		assertThat(body(result).path("direction").asString()).isEqualTo("outgoing");
		assertThat(body(result).path("otherMetatype").path("id").asString()).isEqualTo(this.domain.toString());
		assertThat(body(result).path("inheritedFrom").isNull()).isTrue();
		JsonNode own = metatype(this.application);
		assertThat(own.path("version").asInt()).isEqualTo(2);
		assertThat(own.path("mandatoryConnections")).hasSize(1);
		JsonNode inherited = metatype(service).path("mandatoryConnections").get(0);
		assertThat(inherited.path("id").asString()).isEqualTo(rule);
		assertThat(inherited.path("inheritedFrom").path("id").asString()).isEqualTo(this.application.toString());
		JsonNode audit = audit("metamodel.mandatory-connection-created", this.application);
		assertThat(audit.path("ruleId").asString()).isEqualTo(rule);
		assertThat(audit.path("entitiesIncomplete").asInt()).isOne();
		assertThat(version(erp)).isOne();
	}

	@Test
	void theTwentiethRuleIsStoredAndTheTwentyFirstRejected() {
		for (int i = 0; i < 19; i++) {
			this.jdbc.update("""
					INSERT INTO metatype_mandatory_connections (id, metatype_id, connection_metatype_id, direction, other_metatype_id)
					VALUES (gen_random_uuid(), ?, ?, 'outgoing', NULL)""", this.application,
					metatype("Link " + i + " " + suffix(), true, null));
		}
		assertThat(status(define(this.application, this.belongsTo, "outgoing", this.domain))).isEqualTo(201);
		MvcTestResult more = define(this.application, this.belongsTo, "outgoing", null);
		assertThat(status(more)).as(() -> content(more)).isEqualTo(422);
		assertThat(rules(this.application)).isEqualTo(20);
	}

	@Test
	void theSameRuleIsRejectedForTheTypeAndItsSubtypeButAnotherOneIsNot() {
		UUID service = metatype("Service " + suffix(), false, this.application);
		rule(this.application, this.belongsTo, "outgoing", this.domain);

		assertThat(status(define(this.application, this.belongsTo, "outgoing", this.domain))).isEqualTo(409);
		assertThat(status(define(service, this.belongsTo, "outgoing", this.domain))).isEqualTo(409);
		assertThat(rules(service)).isZero();
		assertThat(status(define(service, this.belongsTo, "outgoing", null))).isEqualTo(201);
	}

	@Test
	void withoutPermissionOrInTheLockModeNothingChanges() {
		String rule = rule(this.application, this.belongsTo, "outgoing", this.domain);
		assertThat(status(define(this.franz, this.application, this.belongsTo, "outgoing", null, "\"2\""))).isEqualTo(403);
		assertThat(status(remove(this.franz, this.application, rule, "\"2\""))).isEqualTo(403);
		this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE id = ?::uuid", INSTANCE);
		try {
			assertThat(status(define(this.application, this.belongsTo, "outgoing", null))).isEqualTo(403);
			assertThat(status(remove(this.kurt, this.application, rule, "\"2\""))).isEqualTo(403);
		}
		finally {
			this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'gui-and-import' WHERE id = ?::uuid",
					INSTANCE);
		}
		assertThat(rules(this.application)).isOne();
	}

	@Test
	void anOlderOrMissingVersionIsRejected() {
		String rule = rule(this.application, this.belongsTo, "outgoing", this.domain);
		assertThat(status(define(this.kurt, this.application, this.belongsTo, "outgoing", null, "\"1\""))).isEqualTo(412);
		assertThat(status(define(this.kurt, this.application, this.belongsTo, "outgoing", null, null))).isEqualTo(428);
		assertThat(status(remove(this.kurt, this.application, rule, "\"1\""))).isEqualTo(412);
		assertThat(status(remove(this.kurt, this.application, rule, null))).isEqualTo(428);
		assertThat(rules(this.application)).isOne();
	}

	@Test
	void aRemovedRuleNoLongerAppliesAndOnlyItsOwnTypeRemovesIt() {
		int erp = entity("SAP ERP", this.application);
		UUID service = metatype("Service " + suffix(), false, this.application);
		String rule = rule(this.application, this.belongsTo, "outgoing", this.domain);
		assertThat(status(patch(erp, 1))).isEqualTo(422);

		assertThat(status(remove(this.kurt, service, rule, "\"1\""))).isEqualTo(404);
		assertThat(status(remove(this.kurt, this.application, rule, "\"2\""))).isEqualTo(204);

		assertThat(metatype(this.application).path("mandatoryConnections")).isEmpty();
		assertThat(audit("metamodel.mandatory-connection-deleted", this.application).path("ruleId").asString())
			.isEqualTo(rule);
		assertThat(status(patch(erp, 1))).isEqualTo(200);
	}

	// ── Rules stay fulfillable ────────────────────────────────────────────────

	@Test
	void aRuleThatTheConnectionTypeDoesNotAllowIsRejected() {
		UUID process = metatype("Process " + suffix(), false, null);
		assertInvalid(define(process, this.belongsTo, "outgoing", this.domain), "connectionMetatypeId");
		assertInvalid(define(this.application, this.belongsTo, "incoming", this.domain), "connectionMetatypeId");
		assertInvalid(define(this.application, this.belongsTo, "outgoing", process), "otherMetatypeId");
		assertThat(rules(process) + rules(this.application)).isZero();
		// from the other end the same connection type fits
		assertThat(status(define(this.domain, this.belongsTo, "incoming", this.application))).isEqualTo(201);
	}

	@Test
	void wrongKindsOfTypesAreRejected() {
		UUID aid = io.oea.core.metamodel.BuiltInMetatypes.STRUCTURING_AID;
		assertInvalid(define(this.application, this.domain, "outgoing", null), "connectionMetatypeId");
		assertInvalid(define(this.application, UUID.randomUUID(), "outgoing", null), "connectionMetatypeId");
		assertInvalid(define(this.application, this.belongsTo, "outgoing", aid), "otherMetatypeId");
		assertInvalid(define(this.belongsTo, this.belongsTo, "outgoing", null), "metatypeId");
		UUID solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?) RETURNING id""",
				UUID.class, "Extended " + suffix(), this.kurtId, this.kurtId);
		UUID extension = this.jdbc.queryForObject("""
				INSERT INTO metamodel_configurations (id, scope, parent_id, solution_id, name, edit_mode)
				VALUES (gen_random_uuid(), 'solution', ?::uuid, ?, ?, 'gui-and-import') RETURNING id""", UUID.class, INSTANCE,
				solution, "Extension " + suffix());
		UUID local = this.jdbc.queryForObject(
				"INSERT INTO metatypes (config_id, name, is_connection) VALUES (?, ?, false) RETURNING id", UUID.class,
				extension, "Local " + suffix());
		assertInvalid(define(local, this.belongsTo, "outgoing", null), "metatypeId");
		assertInvalid(define(this.application, this.belongsTo, "outgoing", local), "otherMetatypeId");
	}

	@Test
	void aChangeOfTheConnectionTypeThatRefusesARuleIsRejected() {
		UUID process = metatype("Process " + suffix(), false, null);
		rule(this.application, this.belongsTo, "outgoing", this.domain);

		MvcTestResult refused = ends(1, List.of(process), List.of(this.domain));
		assertThat(status(refused)).as(() -> content(refused)).isEqualTo(409);
		assertThat(content(refused)).contains("Belongs To").contains("Application");
		assertThat(status(ends(1, List.of(this.application), List.of(process)))).isEqualTo(409);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM metatype_connection_constraints WHERE metatype_id = ? AND allowed_metatype_id = ?""",
				Integer.class, this.belongsTo, process)).isZero();

		MvcTestResult wider = ends(1, List.of(this.application, process), List.of(this.domain));
		assertThat(status(wider)).as(() -> content(wider)).isEqualTo(200);
	}

	@Test
	void aTypeThatARuleNamesIsNotDeletedAndTheRulesGoWithTheirOwnType() {
		UUID team = metatype("Team " + suffix(), false, null);
		UUID owns = metatype("Owns " + suffix(), true, null);
		rule(this.application, owns, "incoming", team);

		assertThat(status(deleteMetatype(team))).isEqualTo(409);
		assertThat(status(deleteMetatype(owns))).isEqualTo(409);
		MvcTestResult own = deleteMetatype(this.application, 2);
		// the connection type "Belongs To" still names it as source
		assertThat(status(own)).as(() -> content(own)).isEqualTo(409);
		this.jdbc.update("DELETE FROM metatype_connection_constraints WHERE metatype_id = ?", this.belongsTo);
		assertThat(status(deleteMetatype(this.application, 2))).isEqualTo(204);
		assertThat(status(deleteMetatype(team))).isEqualTo(204);
	}

	// ── Incomplete without a mandatory connection ─────────────────────────────

	@Test
	void existingEntitiesAreMarkedAndListedButNotChanged() {
		int erp = entity("SAP ERP", this.application);
		int crm = entity("CRM", this.application);
		belongs(crm, this.sales);
		String rule = rule(this.application, this.belongsTo, "outgoing", this.domain);

		assertThat(version(erp)).isOne();
		assertThat(missing(erp)).containsExactly(label());
		assertThat(missing(crm)).isEmpty();
		JsonNode problems = problems(erp);
		assertThat(problems).hasSize(1);
		assertThat(problems.get(0).path("kind").asString()).isEqualTo("mandatory-connection-missing");
		assertThat(problems.get(0).path("severity").asString()).isEqualTo("error");
		assertThat(problems.get(0).path("field").asString()).isEqualTo(rule);
		assertThat(problems.get(0).path("label").asString()).isEqualTo(label());
		assertThat(problems(crm)).isEmpty();
	}

	@Test
	void subtypesFulfilARuleAndNeedItToo() {
		UUID service = metatype("Service " + suffix(), false, this.application);
		UUID subdomain = metatype("Subdomain " + suffix(), false, this.domain);
		UUID part = metatype("Part Of " + suffix(), true, this.belongsTo);
		int billing = entity("Billing", service);
		int mail = entity("Mail", service);
		connection(part, billing, entity("Invoicing", subdomain));
		rule(this.application, this.belongsTo, "outgoing", this.domain);

		assertThat(missing(billing)).isEmpty();
		assertThat(missing(mail)).containsExactly(label());
	}

	@Test
	void aConnectionInTheOtherDirectionToAnotherTypeOrDeletedDoesNotFulfilTheRule() {
		int erp = entity("SAP ERP", this.application);
		connection(this.belongsTo, this.sales, erp);
		connection(this.belongsTo, erp, entity("CRM", this.application));
		int deleted = belongs(erp, this.sales);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.kurtId, deleted);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		assertThat(missing(erp)).containsExactly(label());

		JsonNode added = batch(false, request(List.of(), connectionTo(erp, this.sales)));
		assertThat(statuses(added)).containsExactly("created");
		assertThat(missing(erp)).isEmpty();
	}

	// ── Changes require the mandatory connection ──────────────────────────────

	@Test
	void theChangeOfAnIncompleteEntityIsRejectedAndOfACompleteOneAccepted() {
		int erp = entity("SAP ERP", this.application);
		int crm = entity("CRM", this.application);
		belongs(crm, this.sales);
		rule(this.application, this.belongsTo, "outgoing", this.domain);

		MvcTestResult refused = patch(erp, 1);
		assertThat(status(refused)).as(() -> content(refused)).isEqualTo(422);
		assertThat(content(refused)).contains(MISSING).contains(label());
		assertThat(version(erp)).isOne();
		assertThat(status(patch(crm, 1))).isEqualTo(200);
	}

	@Test
	void aDiagramSaveNeedsTheConnectionOfAChangedEntityAndAcceptsItInTheSameSave() {
		int erp = entity("SAP ERP", this.application);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		Diagram diagram = new Diagram(erp, this.sales);

		ObjectNode alone = diagram.layout();
		alone.putArray("entityUpdates").add(update(erp));
		MvcTestResult refused = diagram.save(1, alone);
		assertThat(status(refused)).as(() -> content(refused)).isEqualTo(422);
		assertThat(content(refused)).contains(MISSING).contains("entityUpdates[0]");
		assertThat(version(erp)).isOne();

		ObjectNode together = diagram.layout();
		together.putArray("entityUpdates").add(update(erp));
		diagram.connect(together);
		MvcTestResult saved = diagram.save(1, together);
		assertThat(status(saved)).as(() -> content(saved)).isEqualTo(200);
		assertThat(version(erp)).isEqualTo(2);
		assertThat(missing(erp)).isEmpty();
	}

	@Test
	void aNewEntityOnTheCanvasMayBeIncompleteAndIsMarked() {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		Diagram diagram = new Diagram(entity("SAP ERP", this.application), this.sales);
		ObjectNode body = diagram.layout();
		String shape = UUID.randomUUID().toString();
		String key = UUID.randomUUID().toString();
		body.withArray("shapes")
			.add(geometry(object().put("id", shape).put("newEntityKey", key), 400));
		body.putArray("newEntities")
			.add(object().put("key", key).put("metatypeId", this.application.toString()).put("name", "New App"));

		MvcTestResult saved = diagram.save(1, body);

		assertThat(status(saved)).as(() -> content(saved)).isEqualTo(200);
		for (JsonNode each : body(saved).path("shapes")) {
			if (each.path("id").asString().equals(shape)) {
				assertThat(each.path("missingMandatory").get(0).asString()).isEqualTo(label());
				return;
			}
		}
		throw new AssertionError("the new shape is missing");
	}

	@Test
	void aRestoredVersionAndAnUndeletedEntityMayBeIncomplete() {
		int erp = entity("SAP ERP", this.application);
		assertThat(status(patch(erp, 1))).isEqualTo(200);
		rule(this.application, this.belongsTo, "outgoing", this.domain);

		MvcTestResult restored = call(HttpMethod.POST, "/api/v1/entities/" + erp + "/restore",
				object().put("targetVersion", 1), this.kurt, "\"2\"");
		assertThat(status(restored)).as(() -> content(restored)).isEqualTo(200);
		assertThat(status(deleteEntity(erp))).isEqualTo(200);
		MvcTestResult undeleted = call(HttpMethod.POST, "/api/v1/entities/" + erp + "/undelete", null, this.kurt,
				"\"" + version(erp) + "\"");
		assertThat(status(undeleted)).as(() -> content(undeleted)).isEqualTo(200);
		assertThat(missing(erp)).containsExactly(label());
	}

	// ── Mandatory connections in the batch ────────────────────────────────────

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void theBatchWritesTheEntityWithItsConnectionAndRejectsTheOneWithout(boolean dryRun) {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		String erp = "erp-" + suffix();
		String crm = "crm-" + suffix();
		ObjectNode request = request(List.of(write(erp), write(crm)), link(erp, externalId(this.sales)));

		JsonNode result = batch(dryRun, request);

		assertThat(statuses(result)).containsExactly("created", "error", "created");
		JsonNode error = result.path("items").get(1).path("errors").get(0);
		assertThat(error.path("code").asString()).isEqualTo(MISSING);
		assertThat(error.path("message").asString()).contains(label());
		assertThat(stored(erp)).isEqualTo(dryRun ? 0 : 1);
		assertThat(stored(crm)).isZero();
		assertThat(connections()).isEqualTo(dryRun ? 0 : 1);
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aFaultyConnectionFailsWithItsEntity(boolean dryRun) {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		String erp = "erp-" + suffix();

		JsonNode result = batch(dryRun, request(List.of(write(erp)), link(erp, "unknown-" + suffix())));

		assertThat(statuses(result)).containsExactly("error", "error");
		assertThat(result.path("items").get(0).path("errors").get(0).path("code").asString()).isEqualTo(MISSING);
		assertThat(stored(erp)).isZero();
		assertThat(connections()).isZero();
	}

	@Test
	void aConnectionToAnotherTypeDoesNotHelpTheEntity() {
		UUID process = metatype("Process " + suffix(), false, null);
		allow(this.belongsTo, "target", process);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		String erp = "erp-" + suffix();

		JsonNode result = batch(false,
				request(List.of(write(erp)), link(erp, externalId(entity("Order to Cash", process)))));

		// the connection matches the rule by type, so it is tried, and goes with its entity
		assertThat(statuses(result)).containsExactly("error", "error");
		assertThat(stored(erp)).isZero();
		assertThat(connections()).isZero();
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void entitiesThatNeedEachOtherAreCreatedTogether(boolean atomic) {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		rule(this.domain, this.belongsTo, "incoming", this.application);
		String erp = "erp-" + suffix();
		String logistics = "log-" + suffix();
		ObjectNode request = request(List.of(write(erp), write(logistics).put("metatypeId", this.domain.toString())),
				link(erp, logistics));
		request.put("atomic", atomic);

		assertThat(statuses(batch(false, request))).containsExactly("created", "created", "created");
	}

	@Test
	void aChainBreaksWithItsFaultyEndAndLeavesTheOthers() {
		// each application needs the next one, the last one names nothing that exists
		UUID next = metatype("Next " + suffix(), true, null);
		rule(this.application, next, "outgoing", this.application);
		String a = "a-" + suffix();
		String b = "b-" + suffix();
		String c = "c-" + suffix();
		String d = "d-" + suffix();
		String e = "e-" + suffix();
		ObjectNode request = request(List.of(write(a), write(b), write(c), write(d), write(e)), link(a, b), link(b, c),
				link(c, "unknown-" + suffix()), link(d, e), link(e, d));
		request.path("connections").forEach((link) -> ((ObjectNode) link).put("connectionMetatypeId", next.toString()));

		JsonNode result = batch(false, request);

		assertThat(statuses(result)).containsExactly("error", "error", "error", "created", "created", "error", "error",
				"error", "created", "created");
		assertThat(stored(a) + stored(b) + stored(c)).isZero();
		assertThat(stored(d) + stored(e)).isEqualTo(2);
	}

	@Test
	void anAtomicBatchIsRejectedAsAWholeAndNamesTheEntity() {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		String erp = "erp-" + suffix();
		ObjectNode request = request(List.of(write(erp), write("crm-" + suffix())), link(erp, externalId(this.sales)));
		request.put("atomic", true);

		MvcTestResult result = call(HttpMethod.POST, "/api/v1/entities/batch", request, this.kurt, null);

		assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
		assertThat(content(result)).contains("entities[1]").doesNotContain("entities[0]").contains(MISSING);
		assertThat(stored(erp)).isZero();
	}

	@Test
	void anExistingEntityIsUpdatedOnlyWithItsConnectionAndSkippedWithout() {
		int erp = entity("SAP ERP", this.application);
		String external = externalId(erp);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		ObjectNode change = write(external).put("description", "Changed");

		assertThat(statuses(batch(false, request(List.of(change))))).containsExactly("error");
		assertThat(version(erp)).isOne();
		ObjectNode skipping = request(List.of(change.deepCopy()));
		skipping.put("strategy", "skip-existing");
		assertThat(statuses(batch(false, skipping))).containsExactly("skipped");
		assertThat(statuses(batch(false, request(List.of(change.deepCopy()), connectionTo(erp, this.sales)))))
			.containsExactly("updated", "created");
		assertThat(missing(erp)).isEmpty();
		// complete now, so a later change needs no connection in the batch
		assertThat(statuses(batch(false, request(List.of(change.deepCopy().put("description", "Again"))))))
			.containsExactly("updated");
	}

	// ── The last mandatory connection stays ───────────────────────────────────

	@Test
	void theFirstOfTwoConnectionsIsDeletedAndTheLastOneStays() {
		int erp = entity("SAP ERP", this.application);
		int first = belongs(erp, this.sales);
		int last = belongs(erp, this.finance);
		rule(this.application, this.belongsTo, "outgoing", this.domain);

		MvcTestResult deleted = deleteEntity(first);
		assertThat(status(deleted)).as(() -> content(deleted)).isEqualTo(200);
		MvcTestResult refused = deleteEntity(last);
		assertThat(status(refused)).as(() -> content(refused)).isEqualTo(422);
		assertThat(content(refused)).contains(MISSING).contains("SAP ERP").contains(label());
		assertThat(deleted(last)).isFalse();
	}

	@Test
	void aDomainIsDeletedOnlyWhenNoApplicationNeedsIt() {
		int erp = entity("SAP ERP", this.application);
		int crm = entity("CRM", this.application);
		belongs(erp, this.sales);
		belongs(erp, this.finance);
		belongs(crm, this.finance);
		rule(this.application, this.belongsTo, "outgoing", this.domain);

		MvcTestResult preview = call(HttpMethod.GET, "/api/v1/entities/" + this.finance + "/deletion", null, this.kurt,
				null);
		assertThat(status(preview)).as(() -> content(preview)).isEqualTo(422);
		assertThat(content(preview)).contains(MISSING).contains("CRM").doesNotContain("SAP ERP");
		assertThat(status(deleteEntity(this.finance))).isEqualTo(422);
		assertThat(deleted(this.finance)).isFalse();
		assertThat(status(deleteEntity(this.sales))).isEqualTo(200);
	}

	@Test
	void theApplicationItselfIsDeletedWithItsConnections() {
		int erp = entity("SAP ERP", this.application);
		int link = belongs(erp, this.sales);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		assertThat(status(deleteEntity(erp))).isEqualTo(200);
		assertThat(deleted(link)).isTrue();
	}

	@Test
	void anIncompleteEntityDoesNotHoldBackADeletion() {
		UUID uses = metatype("Uses " + suffix(), true, null);
		int erp = entity("SAP ERP", this.application);
		int link = connection(uses, erp, this.sales);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		assertThat(status(deleteEntity(link))).isEqualTo(200);
	}

	@Test
	void aConnectionIsReplacedInOneSaveButNotRemovedAlone() {
		int erp = entity("SAP ERP", this.application);
		int old = belongs(erp, this.finance);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		// a diagram save removes the connections of the assignments only
		this.jdbc.update("UPDATE organization_model SET belongs_to_metatype_id = ?", this.belongsTo);
		Diagram diagram = new Diagram(erp, this.sales);
		ObjectNode removed = object().put("connectionId", old).put("expectedVersion", 1);

		ObjectNode alone = diagram.layout();
		alone.putArray("removedConnections").add(removed);
		MvcTestResult refused = diagram.save(1, alone);
		assertThat(status(refused)).as(() -> content(refused)).isEqualTo(422);
		assertThat(content(refused)).contains(MISSING).contains("removedConnections");
		assertThat(deleted(old)).isFalse();

		ObjectNode replaced = diagram.layout();
		replaced.putArray("removedConnections").add(removed.deepCopy());
		diagram.connect(replaced);
		MvcTestResult saved = diagram.save(1, replaced);
		assertThat(status(saved)).as(() -> content(saved)).isEqualTo(200);
		assertThat(deleted(old)).isTrue();
		assertThat(missing(erp)).isEmpty();
	}

	@Test
	void aParentWhoseCompositionIsMandatoryIsReplacedButNotCleared() {
		UUID composition = metatype("Composition " + suffix(), true, null);
		this.jdbc.update("UPDATE metatypes SET is_composition = false WHERE is_composition");
		this.jdbc.update("UPDATE metatypes SET is_composition = true WHERE id = ?", composition);
		int suite = entity("Suite", this.application);
		int other = entity("Other Suite", this.application);
		UUID module = metatype("Module " + suffix(), false, null);
		int ledger = entity("Ledger", module);
		assertThat(status(parent(ledger, suite, 1))).isEqualTo(200);
		String direction = this.jdbc.queryForObject("SELECT source_entity_id FROM entity_connections c JOIN entities e "
				+ "ON e.id = c.entity_id WHERE e.metatype_id = ?", Integer.class, composition) == suite ? "incoming"
						: "outgoing";
		rule(module, composition, direction, this.application);

		MvcTestResult cleared = parent(ledger, null, version(ledger));
		assertThat(status(cleared)).as(() -> content(cleared)).isEqualTo(422);
		assertThat(content(cleared)).contains(MISSING);
		MvcTestResult moved = parent(ledger, other, version(ledger));
		assertThat(status(moved)).as(() -> content(moved)).isEqualTo(200);
	}

	@Test
	void aGoLiveRetiresTheLastDomainAndTheApplicationIsMarked() {
		int erp = entity("SAP ERP", this.application);
		belongs(erp, this.finance);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		String solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by, status) VALUES (gen_random_uuid(), ?, ?, ?, 'in-progress')
				RETURNING id::text""", String.class, "Retire Finance " + suffix(), this.kurtId, this.kurtId);
		this.jdbc.update("""
				INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by)
				VALUES (gen_random_uuid(), ?::uuid, 'retiring', ?, ?)""", solution, this.finance, this.kurtId);

		MvcTestResult live = call(HttpMethod.POST, "/api/v1/solutions/" + solution + "/go-live", null, this.kurt, null);

		assertThat(status(live)).as(() -> content(live)).isEqualTo(200);
		assertThat(deleted(this.finance)).isTrue();
		assertThat(missing(erp)).containsExactly(label());
	}

	// ── helpers ───────────────────────────────────────────────────────────────

	// ── Create one entity with its connections (US-069) ───────────────────────

	@Test
	void anEntityIsCreatedWithItsValueAndConnectionInOneBatch() {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		UUID owner = mandatoryProperty("string");
		ObjectNode body = create("SAP ERP", to("outgoing", this.sales)).put("description", "Ledger");
		body.putArray("properties").addObject().put("propertyDefId", owner.toString()).put("value", "Maria");

		MvcTestResult result = create(body);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(201);
		assertThat(body(result).path("version").asInt()).isOne();
		int erp = body(result).path("id").asInt();
		JsonNode details = details(erp);
		assertThat(details.path("description").asString()).isEqualTo("Ledger");
		assertThat(details.path("properties").get(0).path("valueText").asString()).isEqualTo("Maria");
		assertThat(details.path("missingMandatory")).isEmpty();
		assertThat(details.path("missingConnections")).isEmpty();
		int link = this.jdbc.queryForObject(
				"SELECT entity_id FROM entity_connections WHERE source_entity_id = ? AND target_entity_id = ?",
				Integer.class, erp, this.sales);
		assertThat(this.jdbc.queryForList("""
				SELECT DISTINCT details ->> 'batchId' FROM audit.events
				WHERE event_type = 'entity.created' AND target_id IN (?, ?)""", String.class, Integer.toString(erp),
				Integer.toString(link)))
			.hasSize(1)
			.doesNotContainNull();
	}

	@Test
	void aNewEntityCanBeTheTargetOfItsConnection() {
		int erp = entity("SAP ERP", this.application);
		rule(this.domain, this.belongsTo, "incoming", this.application);
		ObjectNode body = create("Logistics", to("incoming", erp)).put("metatypeId", this.domain.toString());
		MvcTestResult result = create(body);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(201);
		assertThat(missing(body(result).path("id").asInt())).isEmpty();
	}

	@Test
	void withoutItsMandatoryValueOrConnectionNothingIsCreated() {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		int before = entities();
		assertIssue(create(create("SAP ERP")), "connections", MISSING);
		mandatoryProperty("string");
		assertIssue(create(create("SAP ERP", to("outgoing", this.sales))), "properties", "MANDATORY_MISSING");
		assertThat(entities()).isEqualTo(before);
	}

	@Test
	void aFaultyConnectionLeavesNoEntity() {
		int crm = entity("CRM", this.application);
		int gone = entity("Gone", this.domain);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.kurtId, gone);
		int before = entities();
		assertIssue(create(create("SAP ERP", to("outgoing", crm))), "connections[0].entityId", "TARGET_NOT_ALLOWED");
		assertIssue(create(create("SAP ERP", to("outgoing", this.sales), to("outgoing", gone))),
				"connections[1].entityId", "TARGET_NOT_FOUND");
		assertIssue(create(create("SAP ERP", to("incoming", this.sales))), "connections[0].entityId",
				"SOURCE_NOT_ALLOWED");
		ObjectNode noConnection = create("SAP ERP", to("outgoing", this.sales).put("connectionMetatypeId",
				this.domain.toString()));
		assertIssue(create(noConnection), "connections[0].connectionMetatypeId", "METATYPE_NOT_CONNECTION");
		assertThat(entities()).isEqualTo(before);
	}

	@Test
	void theLimitsOfTheNewEntity() {
		assertThat(status(create(create("n".repeat(255))))).isEqualTo(201);
		assertThat(status(create(create("n".repeat(256))))).isEqualTo(422);
		assertIssue(create(create("   ")), "name", "REQUIRED");
		assertThat(status(create(create("Text").put("description", "d".repeat(2000))))).isEqualTo(201);
		assertThat(status(create(create("Text").put("description", "d".repeat(2001))))).isEqualTo(422);
		ObjectNode[] links = new ObjectNode[20];
		for (int i = 0; i < links.length; i++) {
			links[i] = to("outgoing", entity("Domain " + i, this.domain));
		}
		assertThat(status(create(create("Twenty", links)))).isEqualTo(201);
		ObjectNode[] more = java.util.Arrays.copyOf(links, 21);
		more[20] = to("outgoing", this.sales);
		assertThat(status(create(create("Twenty-one", more)))).isEqualTo(422);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name = 'Twenty-one'", Integer.class))
			.isZero();
	}

	@Test
	void onlyWritersCreateAndOnlyElementTypes() {
		int before = entities();
		assertThat(status(call(HttpMethod.POST, "/api/v1/entities", create("SAP ERP"), this.franz, null))).isEqualTo(403);
		assertIssue(create(create("Link").put("metatypeId", this.belongsTo.toString())), "metatypeId",
				"METATYPE_IS_CONNECTION");
		assertIssue(create(create("Aid").put("metatypeId", io.oea.core.metamodel.BuiltInMetatypes.STRUCTURING_AID.toString())),
				"metatypeId", "METATYPE_NOT_ALLOWED");
		assertIssue(create(create("Unknown").put("metatypeId", UUID.randomUUID().toString())), "metatypeId",
				"METATYPE_NOT_FOUND");
		assertThat(entities()).isEqualTo(before);
	}

	// ── Candidates and missing rules (US-069) ─────────────────────────────────

	@Test
	void theDetailsNameTheRulesThatAreNotFulfilled() {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		String id = this.jdbc.queryForObject("SELECT id::text FROM metatype_mandatory_connections", String.class);
		int erp = entity("SAP ERP", this.application);
		Diagram diagram = new Diagram(erp, this.sales);
		ok(diagram.save(1, diagram.layout()));
		for (JsonNode details : List.of(details(erp), diagramDetails(diagram, erp))) {
			assertThat(details.path("missingConnections")).hasSize(1).first()
				.satisfies((rule) -> assertThat(rule.asString()).isEqualTo(id));
		}
		belongs(erp, this.sales);
		assertThat(diagramDetails(diagram, erp).path("missingConnections")).isEmpty();
		assertThat(details(erp).path("missingConnections")).isEmpty();
	}

	@Test
	void theCandidatesAreOfTheTypeOfTheRuleAndItsSubtypes() {
		String word = suffix();
		UUID subdomain = metatype("Subdomain " + suffix(), false, this.domain);
		int parent = entity(word, this.domain);
		int child = entity(word + " Europe", subdomain);
		entity(word + " App", this.application);
		int deleted = entity(word + " Old", this.domain);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.kurtId, deleted);
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		String rule = this.jdbc.queryForObject("SELECT id::text FROM metatype_mandatory_connections", String.class);

		assertThat(found("q=" + word + "&mandatoryConnectionId=" + rule)).containsExactly(parent, child);
		assertThat(found("q=" + word.toUpperCase(java.util.Locale.ROOT) + "&match=exact&mandatoryConnectionId=" + rule))
			.containsExactly(parent);
		assertThat(found("q=" + word + "&metatypeId=" + this.domain)).containsExactly(parent);
	}

	@Test
	void aRuleForAnyTypeOffersWhatTheConnectionTypeAllows() {
		String word = suffix();
		int domain = entity(word, this.domain);
		int app = entity(word + " App", this.application);
		rule(this.application, this.belongsTo, "outgoing", null);
		String allowed = this.jdbc.queryForObject("SELECT id::text FROM metatype_mandatory_connections", String.class);
		assertThat(found("q=" + word + "&mandatoryConnectionId=" + allowed)).containsExactly(domain);

		UUID free = metatype("Linked To " + suffix(), true, null);
		rule(this.application, free, "incoming", null);
		String any = this.jdbc.queryForObject(
				"SELECT id::text FROM metatype_mandatory_connections WHERE connection_metatype_id = ?", String.class, free);
		assertThat(found("q=" + word + "&mandatoryConnectionId=" + any)).containsExactly(domain, app);
	}

	@Test
	void anUnknownRuleOrOneTogetherWithATypeIsRejected() {
		rule(this.application, this.belongsTo, "outgoing", this.domain);
		String rule = this.jdbc.queryForObject("SELECT id::text FROM metatype_mandatory_connections", String.class);
		assertInvalid(call(HttpMethod.GET, "/api/v1/views/entities?mandatoryConnectionId=" + UUID.randomUUID(), null,
				this.kurt, null), "mandatoryConnectionId");
		assertInvalid(call(HttpMethod.GET, "/api/v1/views/entities?mandatoryConnectionId=" + rule + "&metatypeId="
				+ this.domain, null, this.kurt, null), "mandatoryConnectionId");
	}

	private MvcTestResult create(ObjectNode body) {
		return call(HttpMethod.POST, "/api/v1/entities", body, this.kurt, null);
	}

	private ObjectNode create(String name, ObjectNode... connections) {
		ObjectNode body = object().put("metatypeId", this.application.toString()).put("name", name);
		ArrayNode links = body.putArray("connections");
		for (ObjectNode connection : connections) {
			links.add(connection);
		}
		return body;
	}

	private ObjectNode to(String direction, int entity) {
		return object().put("connectionMetatypeId", this.belongsTo.toString())
			.put("direction", direction)
			.put("entityId", entity);
	}

	private UUID mandatoryProperty(String type) {
		String name = "Owner " + suffix();
		UUID property = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), ?) RETURNING id""", UUID.class, name, name, type);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'mandatory', DATE '2026-01-01', 'organization')""", this.application, property);
		return property;
	}

	private JsonNode details(int entity) {
		return ok(call(HttpMethod.GET, "/api/v1/entities/" + entity + "/details", null, this.kurt, null));
	}

	private JsonNode diagramDetails(Diagram diagram, int entity) {
		return ok(call(HttpMethod.GET, VIEWS + diagram.id + "/entities/" + entity, null, this.kurt, null));
	}

	private List<Integer> found(String query) {
		List<Integer> ids = new ArrayList<>();
		ok(call(HttpMethod.GET, "/api/v1/views/entities?" + query, null, this.kurt, null)).path("items")
			.forEach((item) -> ids.add(item.path("id").asInt()));
		return ids;
	}

	private int entities() {
		return this.jdbc.queryForObject("SELECT count(*) FROM entities", Integer.class);
	}

	private static void assertIssue(MvcTestResult result, String field, String code) {
		assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
		JsonNode issue = body(result).path("errors").get(0);
		assertThat(issue.path("field").asString()).as(() -> content(result)).isEqualTo(field);
		assertThat(issue.path("code").asString()).isEqualTo(code);
	}

	/** A diagram that shows an application and a domain. */
	private final class Diagram {

		private final String id;

		private final int left;

		private final int right;

		private final String leftShape = UUID.randomUUID().toString();

		private final String rightShape = UUID.randomUUID().toString();

		Diagram(int left, int right) {
			this.left = left;
			this.right = right;
			UUID viewpoint = jdbc().queryForObject(
					"INSERT INTO viewpoints (id, name, created_by) VALUES (gen_random_uuid(), ?, ?) RETURNING id", UUID.class,
					"Domains " + suffix(), MandatoryConnectionTests.this.kurtId);
			for (UUID type : List.of(MandatoryConnectionTests.this.application, MandatoryConnectionTests.this.domain)) {
				jdbc().update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", viewpoint, type);
			}
			jdbc().update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES (?, ?)", viewpoint,
					MandatoryConnectionTests.this.belongsTo);
			MvcTestResult created = call(HttpMethod.POST, "/api/v1/diagrams",
					object().put("name", "Domains " + suffix()).put("viewpointId", viewpoint.toString()),
					MandatoryConnectionTests.this.kurt, null);
			assertThat(status(created)).as(() -> content(created)).isEqualTo(201);
			this.id = body(created).path("id").asString();
		}

		ObjectNode layout() {
			ObjectNode body = object();
			body.putArray("shapes")
				.add(geometry(object().put("id", this.leftShape).put("entityId", this.left), 0))
				.add(geometry(object().put("id", this.rightShape).put("entityId", this.right), 200));
			return body;
		}

		void connect(ObjectNode body) {
			String key = UUID.randomUUID().toString();
			body.putArray("newConnections")
				.add(object().put("key", key).put("metatypeId", MandatoryConnectionTests.this.belongsTo.toString()));
			ObjectNode edge = object().put("id", UUID.randomUUID().toString())
				.put("newConnectionKey", key)
				.put("sourceShapeId", this.leftShape)
				.put("targetShapeId", this.rightShape)
				.put("routing", "straight");
			edge.putArray("points");
			body.putArray("edges").add(edge);
		}

		MvcTestResult save(int version, ObjectNode body) {
			return call(HttpMethod.PUT, VIEWS + this.id, body, MandatoryConnectionTests.this.kurt, "\"" + version + "\"");
		}

	}

	private JdbcTemplate jdbc() {
		return this.jdbc;
	}

	private static ObjectNode geometry(ObjectNode shape, int x) {
		return shape.put("x", x).put("y", 0).put("width", 90).put("height", 30);
	}

	private static ObjectNode object() {
		return JsonMapper.shared().createObjectNode();
	}

	private static ObjectNode update(int entity) {
		return object().put("entityId", entity).put("expectedVersion", 1).put("description", "Changed");
	}

	private String rule(UUID type, UUID connection, String direction, UUID other) {
		MvcTestResult result = define(type, connection, direction, other);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(201);
		return body(result).path("id").asString();
	}

	private MvcTestResult define(UUID type, UUID connection, String direction, UUID other) {
		return define(this.kurt, type, connection, direction, other, "\"" + metatypeVersion(type) + "\"");
	}

	private MvcTestResult define(TestSession session, UUID type, UUID connection, String direction, UUID other,
			String ifMatch) {
		ObjectNode body = object().put("connectionMetatypeId", connection.toString()).put("direction", direction);
		if (other != null) {
			body.put("otherMetatypeId", other.toString());
		}
		return call(HttpMethod.POST, "/api/v1/metamodel/metatypes/" + type + "/mandatory-connections", body, session,
				ifMatch);
	}

	private MvcTestResult remove(TestSession session, UUID type, String rule, String ifMatch) {
		return call(HttpMethod.DELETE, "/api/v1/metamodel/metatypes/" + type + "/mandatory-connections/" + rule, null,
				session, ifMatch);
	}

	private MvcTestResult ends(int version, List<UUID> sources, List<UUID> targets) {
		ObjectNode body = object()
			.put("name", this.jdbc.queryForObject("SELECT name FROM metatypes WHERE id = ?", String.class, this.belongsTo))
			.put("configId", INSTANCE)
			.put("isConnection", true);
		sources.forEach((id) -> body.withArray("allowedSourceMetatypeIds").add(id.toString()));
		targets.forEach((id) -> body.withArray("allowedTargetMetatypeIds").add(id.toString()));
		return call(HttpMethod.PUT, "/api/v1/metamodel/metatypes/" + this.belongsTo, body, this.kurt,
				"\"" + version + "\"");
	}

	private MvcTestResult deleteMetatype(UUID type) {
		return deleteMetatype(type, 1);
	}

	private MvcTestResult deleteMetatype(UUID type, int version) {
		return call(HttpMethod.DELETE, "/api/v1/metamodel/metatypes/" + type, null, this.kurt, "\"" + version + "\"");
	}

	private JsonNode metatype(UUID type) {
		return ok(call(HttpMethod.GET, "/api/v1/metamodel/metatypes/" + type, null, this.kurt, null));
	}

	private int metatypeVersion(UUID type) {
		return this.jdbc.queryForObject("SELECT version FROM metatypes WHERE id = ?", Integer.class, type);
	}

	private int rules(UUID type) {
		return this.jdbc.queryForObject("SELECT count(*) FROM metatype_mandatory_connections WHERE metatype_id = ?",
				Integer.class, type);
	}

	private String label() {
		return this.jdbc.queryForObject(
				"SELECT c.name || ' → ' || d.name FROM metatypes c, metatypes d WHERE c.id = ? AND d.id = ?", String.class,
				this.belongsTo, this.domain);
	}

	private MvcTestResult patch(int entity, int version) {
		return call(HttpMethod.PATCH, "/api/v1/entities/" + entity, object().put("description", "Text " + suffix()),
				this.kurt, "\"" + version + "\"");
	}

	private MvcTestResult parent(int entity, Integer parent, int version) {
		ObjectNode body = object();
		if (parent == null) {
			body.putNull("parentEntityId");
		}
		else {
			body.put("parentEntityId", parent);
		}
		return call(HttpMethod.PUT, "/api/v1/entities/" + entity + "/parent", body, this.kurt, "\"" + version + "\"");
	}

	private MvcTestResult deleteEntity(int id) {
		return call(HttpMethod.DELETE, "/api/v1/entities/" + id, null, this.kurt, "\"" + version(id) + "\"");
	}

	private List<String> missing(int entity) {
		List<String> missing = new ArrayList<>();
		ok(call(HttpMethod.GET, "/api/v1/entities/" + entity + "/details", null, this.kurt, null)).path("missingMandatory")
			.forEach((label) -> missing.add(label.asString()));
		return missing;
	}

	private JsonNode problems(int entity) {
		return ok(call(HttpMethod.GET, "/api/v1/data-problems?entityId=" + entity, null, this.kurt, null)).path("items");
	}

	private ObjectNode write(String externalId) {
		return object().put("metatypeId", this.application.toString()).put("externalId", externalId).put("name", externalId);
	}

	private ObjectNode link(String source, String target) {
		return object().put("connectionMetatypeId", this.belongsTo.toString())
			.put("sourceExternalId", source)
			.put("targetExternalId", target);
	}

	private ObjectNode connectionTo(int source, int target) {
		return object().put("connectionMetatypeId", this.belongsTo.toString()).put("sourceId", source).put("targetId", target);
	}

	private static ObjectNode request(List<ObjectNode> entities, ObjectNode... connections) {
		ObjectNode request = object();
		ArrayNode items = request.putArray("entities");
		entities.forEach(items::add);
		ArrayNode links = request.putArray("connections");
		for (ObjectNode connection : connections) {
			links.add(connection);
		}
		return request;
	}

	private JsonNode batch(boolean dryRun, ObjectNode request) {
		return ok(call(HttpMethod.POST, "/api/v1/entities/batch" + (dryRun ? "?dryRun=true" : ""), request, this.kurt,
				null));
	}

	private static List<String> statuses(JsonNode result) {
		List<String> statuses = new ArrayList<>();
		result.path("items").forEach((item) -> statuses.add(item.path("status").asString()));
		return statuses;
	}

	private UUID metatype(String name, boolean connection, UUID base) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id) VALUES (?::uuid, ?, ?, ?)
				RETURNING id""", UUID.class, INSTANCE, name, connection, base);
	}

	private void allow(UUID connection, String direction, UUID type) {
		this.jdbc.update("INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id) "
				+ "VALUES (?, ?, ?)", connection, direction, type);
	}

	private int entity(String name, UUID metatype) {
		Integer id = this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, created_by, external_id) VALUES (?, ?, ?, ?) RETURNING id",
				Integer.class, metatype, name, this.kurtId, "x-" + UUID.randomUUID());
		this.jdbc.update(
				"INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at) VALUES (?, 1, ?, ?)", id,
				this.kurtId, Timestamp.from(Instant.now()));
		return id;
	}

	private int belongs(int source, int target) {
		return connection(this.belongsTo, source, target);
	}

	private int connection(UUID type, int source, int target) {
		int id = entity("Link " + source + " " + target, type);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
		return id;
	}

	private String externalId(int entity) {
		return this.jdbc.queryForObject("SELECT external_id FROM entities WHERE id = ?", String.class, entity);
	}

	private int stored(String externalId) {
		return this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE external_id = ?", Integer.class, externalId);
	}

	private int connections() {
		return this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE metatype_id = ?", Integer.class,
				this.belongsTo);
	}

	private int version(int entity) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
	}

	private boolean deleted(int entity) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?",
				Boolean.class, entity));
	}

	private JsonNode audit(String type, UUID target) {
		return JsonMapper.shared()
			.readTree(this.jdbc.queryForObject(
					"SELECT details::text FROM audit.events WHERE event_type = ? AND target_id = ?", String.class, type,
					target.toString()));
	}

	private MvcTestResult call(HttpMethod method, String path, JsonNode body, TestSession session, String ifMatch) {
		var request = this.mvc.method(method)
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken());
		if (ifMatch != null) {
			request = request.header("If-Match", ifMatch);
		}
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	private static void assertInvalid(MvcTestResult result, String field) {
		assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
		assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo(field);
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		return body(result);
	}

	private static int status(MvcTestResult result) {
		return result.getResponse().getStatus();
	}

	private static String content(MvcTestResult result) {
		return new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
	}

	private static JsonNode body(MvcTestResult result) {
		return JsonMapper.shared().readTree(content(result));
	}

	private static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-mandatory-connections").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
