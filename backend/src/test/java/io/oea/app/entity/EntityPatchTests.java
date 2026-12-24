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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec repository/entity-write "Change one entity by its ID" (US-174 AC1, AC4; REQ-162, ADR-052; design D1 of
 * us-174-edit-in-properties-panel): {@code patchEntity} with the order of its answers, the version, history and audit of
 * a write, and the limits of the request, on an own database. Kurt holds {@code entity:write} and the write role of
 * the restricted property, Anna {@code entity:write} and its read role, Franz only {@code entity:read}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EntityPatchTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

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

	private TestSession anna;

	private TestSession franz;

	private long kurtId;

	private UUID component;

	private UUID process;

	/** Optional public "Status" and "Owner", a restricted "Investment", and a "Cost Center" of an imported package. */
	private UUID status;

	private UUID ownerOptional;

	private UUID investment;

	private UUID packaged;

	/** Mandatory "Process Owner" of the process. */
	private UUID processOwner;

	@BeforeEach
	void instance() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = principals.personWithIdpRole("enterprise-architect");
		this.anna = principals.personWithIdpRole("solution-architect");
		this.franz = principals.personWithIdpRole("viewer");
		this.kurtId = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		this.component = metatype("Application Component " + suffix(), false);
		this.process = metatype("Business Process " + suffix(), false);
		this.status = property("Status", "string", "public");
		this.ownerOptional = property("Owner", "string", "public");
		this.investment = property("Investment", "integer", "role-restricted");
		this.packaged = property("Cost Center", "string", "public");
		this.jdbc.update("""
				INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES
				    (?, 'enterprise-architect', 'read'), (?, 'enterprise-architect', 'write'),
				    (?, 'solution-architect', 'read')""", this.investment, this.investment, this.investment);
		map(this.component, this.status, "optional", "organization");
		map(this.component, this.ownerOptional, "optional", "organization");
		map(this.component, this.investment, "optional", "organization");
		map(this.component, this.packaged, "optional", "imported");
		this.processOwner = property("Process Owner", "string", "public");
		map(this.process, this.processOwner, "mandatory", "organization");
	}

	// Requirement: Change one entity by its ID

	@Test
	void changesTwoFieldsAsOneVersionWithOneEventAndTheAgentFields() {
		int erp = entity("SAP ERP", this.component);
		value(erp, this.status, "Draft");
		value(erp, this.ownerOptional, "IT");
		MvcTestResult result = patch(erp, "\"1\"", body("description", "New description")
			.set("properties", properties(prop(this.ownerOptional, "Finance"))), this.kurt,
				Map.of("X-Agent-Id", "panel", "X-Agent-Run", "run-7"));
		JsonNode answer = ok(result);
		assertThat(answer.path("version").asInt()).isEqualTo(2);
		assertThat(answer.path("changed").asBoolean()).isTrue();
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		assertThat(text(erp, this.ownerOptional)).isEqualTo("Finance");
		assertThat(text(erp, this.status)).isEqualTo("Draft");
		assertThat(this.jdbc.queryForObject("SELECT description FROM entities WHERE id = ?", String.class, erp))
			.isEqualTo("New description");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_version_headers WHERE entity_id = ? AND version = 2",
				Integer.class, erp)).isOne();
		assertThat(auditCount("entity.updated", erp)).isOne();
		assertThat(this.jdbc.queryForObject("""
				SELECT agent_label || '|' || agent_run FROM audit.events WHERE event_type = 'entity.updated'
				AND entity_id = ?""", String.class, erp)).isEqualTo("panel|run-7");
	}

	@Test
	void changesTheNameAndRemovesAValueByAnEmptyOne() {
		int erp = entity("SAP ERP", this.component);
		value(erp, this.status, "Draft");
		JsonNode answer = ok(patch(erp, "\"1\"", body("name", "SAP S/4HANA")
			.set("properties", properties(prop(this.status, ""))), this.kurt, Map.of()));
		assertThat(answer.path("version").asInt()).isEqualTo(2);
		assertThat(this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, erp))
			.isEqualTo("SAP S/4HANA");
		assertThat(text(erp, this.status)).isNull();
	}

	@Test
	void changesAConnectionLikeAnEntity() {
		UUID link = metatype("Link " + suffix(), true);
		int source = entity("Source", this.component);
		int target = entity("Target", this.component);
		int connection = entity("Source to Target", link);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				connection, source, target);
		ok(patch(connection, "\"1\"", body("description", "Carries orders"), this.kurt, Map.of()));
		assertThat(version(connection)).isEqualTo(2);
		assertThat(this.jdbc.queryForObject("SELECT description FROM entities WHERE id = ?", String.class, connection))
			.isEqualTo("Carries orders");
	}

	@Test
	void aChangeWithoutADifferenceKeepsTheVersionAndWritesNoHistoryAndNoEvent() {
		int erp = entity("SAP ERP", this.component);
		value(erp, this.status, "Draft");
		JsonNode answer = ok(patch(erp, "\"1\"", body("name", "SAP ERP")
			.set("properties", properties(prop(this.status, "Draft"))), this.kurt, Map.of()));
		assertThat(answer.path("changed").asBoolean()).isFalse();
		assertThat(answer.path("version").asInt()).isEqualTo(1);
		assertThat(version(erp)).isOne();
		assertThat(auditCount("entity.updated", erp)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_version_headers WHERE entity_id = ? AND version > 1",
				Integer.class, erp)).isZero();
	}

	@Test
	void aValueThatIsNotMappedIsAWarningAndNotAnError() {
		int erp = entity("SAP ERP", this.component);
		UUID unknown = UUID.randomUUID();
		JsonNode answer = ok(patch(erp, "\"1\"", body("description", "x")
			.set("properties", properties(prop(unknown, "a"))), this.kurt, Map.of()));
		assertThat(answer.path("warnings")).hasSize(1);
		assertThat(answer.path("warnings").get(0).path("code").asString()).isEqualTo("PROPERTY_NOT_MAPPED");
		assertThat(answer.path("warnings").get(0).path("field").asString()).isEqualTo("properties[0].propertyDefId");
	}

	// the order of the answers

	@Test
	void theWriteRoleIsCheckedBefore404AndBefore412() {
		int erp = entity("SAP ERP", this.component);
		// a stale version and an unknown entity: 403 first, whatever the value is
		ObjectNode request = body("description", "x").set("properties", properties(prop(this.investment, "42")));
		assertThat(status(patch(erp, "\"7\"", request, this.anna, Map.of()))).isEqualTo(403);
		assertThat(status(patch(2_000_000_000, "\"7\"", request, this.anna, Map.of()))).isEqualTo(403);
		assertThat(status(patch(erp, "bogus", request, this.anna, Map.of()))).isEqualTo(403);
		assertThat(version(erp)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_property_values WHERE entity_id = ?",
				Integer.class, erp)).isZero();
	}

	@Test
	void theRoleCheckAlsoAppliesToRemovingARestrictedValue() {
		int erp = entity("SAP ERP", this.component);
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_int) VALUES (?, ?, 5)", erp,
				this.investment);
		assertThat(status(patch(erp, "\"1\"", body("description", "x").set("properties",
				properties(prop(this.investment, ""))), this.anna, Map.of()))).isEqualTo(403);
		assertThat(this.jdbc.queryForObject("SELECT value_int FROM entity_property_values WHERE entity_id = ?",
				Integer.class, erp)).isEqualTo(5);
	}

	@Test
	void anUnknownAndADeletedEntityAnswer404WithTheSameBodyAndNoVersion() {
		int gone = entity("Gone", this.component);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.kurtId, gone);
		MvcTestResult unknown = patch(2_000_000_000, "\"1\"", body("description", "x"), this.kurt, Map.of());
		MvcTestResult deleted = patch(gone, "\"1\"", body("description", "x"), this.kurt, Map.of());
		assertThat(status(unknown)).isEqualTo(404);
		assertThat(status(deleted)).isEqualTo(404);
		assertThat(content(deleted)).isEqualTo(content(unknown));
		// a stale and a malformed version of a deleted entity name no version either
		for (String ifMatch : List.of("\"9\"", "bogus", "*", "\"0\"")) {
			MvcTestResult other = patch(gone, ifMatch, body("description", "x"), this.kurt, Map.of());
			assertThat(status(other)).isEqualTo(404);
			assertThat(body(other).has("currentVersion")).isFalse();
		}
	}

	@Test
	void aStaleVersionAnswers412WithTheCurrentVersionAndChangesNothing() {
		int erp = entity("SAP ERP", this.component);
		this.jdbc.update("UPDATE entities SET version = 4 WHERE id = ?", erp);
		MvcTestResult stale = patch(erp, "\"3\"", body("description", "x"), this.kurt, Map.of());
		assertThat(status(stale)).isEqualTo(412);
		assertThat(body(stale).path("type").asString()).isEqualTo("urn:oea:problem:stale-version");
		assertThat(body(stale).path("currentVersion").asInt()).isEqualTo(4);
		// the current version is accepted, the first version above it is not
		assertThat(status(patch(erp, "\"5\"", body("description", "x"), this.kurt, Map.of()))).isEqualTo(412);
		ok(patch(erp, "\"4\"", body("description", "x"), this.kurt, Map.of()));
		assertThat(version(erp)).isEqualTo(5);
	}

	@Test
	void aMalformedVersionOfAnExistingEntityAnswers412AndAMissingOneAnswers428() {
		int erp = entity("SAP ERP", this.component);
		for (String ifMatch : List.of("bogus", "*", "W/\"1\"", "\"0\"", "\"01\"", "\"2147483648\"")) {
			assertThat(status(patch(erp, ifMatch, body("description", "x"), this.kurt, Map.of()))).as(ifMatch)
				.isEqualTo(412);
		}
		assertThat(status(patch(erp, null, body("description", "x"), this.kurt, Map.of()))).isEqualTo(428);
		assertThat(version(erp)).isOne();
	}

	@Test
	void anOpenIssueAnswers409NamingTheSolutionAfterTheVersionAndBeforeTheValues() {
		int erp = entity("SAP ERP", this.component);
		block(erp);
		MvcTestResult blocked = patch(erp, "\"1\"", body("description", "x"), this.kurt, Map.of());
		assertThat(status(blocked)).isEqualTo(409);
		assertThat(body(blocked).path("type").asString()).isEqualTo("urn:oea:problem:entity-blocked");
		assertThat(body(blocked).path("entities").get(0).path("issues").get(0).path("solutionName").asString())
			.startsWith("Blocking");
		// a stale version is answered first, an invalid value only after the block
		assertThat(status(patch(erp, "\"2\"", body("description", "x"), this.kurt, Map.of()))).isEqualTo(412);
		assertThat(status(patch(erp, "\"1\"", body("name", "x".repeat(256)), this.kurt, Map.of()))).isEqualTo(422);
		assertThat(version(erp)).isOne();
	}

	@Test
	void anImportedEntityIsLockedExceptForTheValuesOfTheOrganizationAndTheAnswerComesBefore412() {
		int imported = entity("Imported", this.component);
		this.jdbc.update("""
				UPDATE entities SET source_package_id = 'pkg', source_package_version = '1', source_package_name = 'Package'
				WHERE id = ?""", imported);
		MvcTestResult renamed = patch(imported, "\"9\"", body("name", "Renamed"), this.kurt, Map.of());
		assertThat(status(renamed)).isEqualTo(422);
		assertThat(body(renamed).path("errors").get(0).path("code").asString()).isEqualTo("IMPORTED_READ_ONLY");
		assertThat(status(patch(imported, "\"1\"", body("properties", properties(prop(this.packaged, "CC-1"))), this.kurt,
				Map.of()))).isEqualTo(422);
		ok(patch(imported, "\"1\"", body("properties", properties(prop(this.status, "Live"))), this.kurt, Map.of()));
		assertThat(text(imported, this.status)).isEqualTo("Live");
		assertThat(this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, imported))
			.isEqualTo("Imported");
	}

	@Test
	void aWrongValueANameOfAStructuringAidAndABlankNameAnswer422AtTheirFields() {
		int erp = entity("SAP ERP", this.component);
		MvcTestResult wrong = patch(erp, "\"1\"", body("properties", properties(prop(this.investment, "many"))), this.kurt,
				Map.of());
		assertThat(status(wrong)).isEqualTo(422);
		assertThat(body(wrong).path("errors").get(0).path("field").asString()).isEqualTo("properties[0].value");
		MvcTestResult blank = patch(erp, "\"1\"", body("name", "   "), this.kurt, Map.of());
		assertThat(status(blank)).isEqualTo(422);
		assertThat(body(blank).path("errors").get(0).path("field").asString()).isEqualTo("name");
		int aid = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES ('c3f523b8-f07f-5475-9ab0-6f2ea39b537e', 'Aid', ?)
				RETURNING id""", Integer.class, this.kurtId);
		MvcTestResult structuring = patch(aid, "\"1\"", body("name", "Renamed"), this.kurt, Map.of());
		assertThat(status(structuring)).isEqualTo(422);
		assertThat(body(structuring).path("errors").get(0).path("field").asString()).isEqualTo("metatypeId");
		assertThat(version(erp)).isOne();
	}

	@Test
	void aClearedMandatoryValueNamesItsIndexAndOneThatWasMissingBeforeNamesProperties() {
		int process = entity("Order to Cash", this.process);
		value(process, this.processOwner, "Anna");
		MvcTestResult cleared = patch(process, "\"1\"", body("description", "x").set("properties",
				properties(prop(this.processOwner, ""))), this.kurt, Map.of());
		assertThat(status(cleared)).isEqualTo(422);
		assertThat(body(cleared).path("errors").get(0).path("field").asString()).isEqualTo("properties[0]");
		assertThat(body(cleared).path("errors").get(0).path("code").asString()).isEqualTo("MANDATORY_MISSING");
		assertThat(text(process, this.processOwner)).isEqualTo("Anna");
		// the index is the one in the request
		MvcTestResult second = patch(process, "\"1\"", body("description", "x").set("properties",
				properties(prop(this.status, "x"), prop(this.processOwner, ""))), this.kurt, Map.of());
		assertThat(body(second).path("errors").get(0).path("field").asString()).isEqualTo("properties[1]");
		// a mandatory value that was missing and is not sent
		int incomplete = entity("Incomplete", this.process);
		MvcTestResult missing = patch(incomplete, "\"1\"", body("description", "x"), this.kurt, Map.of());
		assertThat(status(missing)).isEqualTo(422);
		assertThat(body(missing).path("errors").get(0).path("field").asString()).isEqualTo("properties");
		assertThat(body(missing).path("errors").get(0).path("message").asString()).contains("Process Owner");
		// completing it is accepted
		ok(patch(incomplete, "\"1\"", body("properties", properties(prop(this.processOwner, "Kurt"))), this.kurt, Map.of()));
	}

	@Test
	void aReaderAnAnonymousCallerAndAMalformedBodyAreRejected() {
		int erp = entity("SAP ERP", this.component);
		assertThat(status(patch(erp, "\"1\"", body("description", "x"), this.franz, Map.of()))).isEqualTo(403);
		MvcTestResult broken = this.mvc.method(HttpMethod.PATCH)
			.uri("/api/v1/entities/" + erp)
			.cookie(new Cookie(SessionCookie.NAME, this.kurt.token()))
			.header(CsrfOriginFilter.HEADER, this.kurt.csrfToken())
			.header("If-Match", "\"1\"")
			.contentType("application/json")
			.content("{\"name\": ")
			.exchange();
		assertThat(status(broken)).isEqualTo(400);
		assertThat(version(erp)).isOne();
	}

	// the limits

	@ParameterizedTest
	@CsvSource({ "name,1,200", "name,255,200", "name,256,422", "description,0,200", "description,2000,200",
			"description,2001,422" })
	void nameAndDescriptionLimits(String field, int length, int expected) {
		int erp = entity("SAP ERP", this.component);
		MvcTestResult result = patch(erp, "\"1\"", body(field, "a".repeat(length)), this.kurt, Map.of());
		assertThat(status(result)).as(() -> content(result)).isEqualTo(expected);
		if (expected == 422) {
			assertThat(body(result).path("errors").get(0).path("field").asString()).isEqualTo(field);
			assertThat(version(erp)).isOne();
		}
	}

	@Test
	void anEmptyNameAnswers422NamingTheName() {
		int erp = entity("SAP ERP", this.component);
		MvcTestResult empty = patch(erp, "\"1\"", body("name", ""), this.kurt, Map.of());
		assertThat(status(empty)).isEqualTo(422);
		assertThat(body(empty).path("errors").get(0).path("field").asString()).isEqualTo("name");
	}

	@ParameterizedTest
	@CsvSource({ "500,200", "501,422" })
	void propertyCountLimit(int count, int expected) {
		int erp = entity("SAP ERP", this.component);
		ObjectNode request = JsonMapper.shared().createObjectNode();
		for (int i = 0; i < count; i++) {
			request.withArray("properties").add(prop(UUID.randomUUID(), "v"));
		}
		MvcTestResult result = patch(erp, "\"1\"", request, this.kurt, Map.of());
		assertThat(status(result)).as(() -> content(result).substring(0, Math.min(300, content(result).length())))
			.isEqualTo(expected);
		if (expected == 422) {
			assertThat(body(result).path("errors").get(0).path("field").asString()).isEqualTo("properties");
		}
	}

	// concurrency

	@Test
	void twoChangesOfTheSameVersionLetOneSucceedAndAnswerTheOtherWith412() throws Exception {
		int erp = entity("SAP ERP", this.component);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> first = () -> status(patch(erp, "\"1\"", body("description", "A"), this.kurt, Map.of()));
			Callable<Integer> second = () -> status(patch(erp, "\"1\"", body("description", "B"), this.kurt, Map.of()));
			Future<Integer> one = executor.submit(first);
			Future<Integer> two = executor.submit(second);
			assertThat(List.of(one.get(), two.get())).containsExactlyInAnyOrder(200, 412);
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(version(erp)).isEqualTo(2);
		assertThat(auditCount("entity.updated", erp)).isOne();
	}

	// Requirement: A change does not block the writes that only refer to the entity (design D10)

	/**
	 * A running write (a diagram save, a connection, a hierarchy change) holds the head of the audit chain and then refers
	 * to the entity: its row lock FOR KEY SHARE. The change of the entity takes its row FOR NO KEY UPDATE and waits for the
	 * chain head. With FOR UPDATE it would conflict with the reference: a deadlock (40P01) of the two writes.
	 */
	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = { "shape", "connection-source", "connection-target",
			"parent" })
	void aChangeDoesNotDeadlockWithAWriteThatRefersToTheEntityAfterTakingTheAuditChain(String kind) throws Exception {
		int erp = entity("SAP ERP", this.component);
		int other = entity("Other", this.component);
		UUID link = metatype("Link " + suffix(), true);
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try (java.sql.Connection writer = OeaDatabases.asSuperuser(postgres);
				java.sql.Statement statement = writer.createStatement()) {
			writer.setAutoCommit(false);
			statement.execute("SET LOCAL lock_timeout = '20s'");
			statement.execute("SELECT 1 FROM audit.chain_head WHERE id = 1 FOR UPDATE");
			Future<MvcTestResult> change = pool.submit(() -> patch(erp, "\"1\"", body("description", "Changed " + kind),
					this.kurt, Map.of()));
			Thread.sleep(1_500);
			assertThat(change.isDone()).as("the change waits for the audit chain").isFalse();
			switch (kind) {
				case "shape" -> {
					statement.execute("INSERT INTO viewpoints (id, name, created_by) VALUES ('00000000-0000-0000-0000-0000000000a1', 'Barrier', %d)"
						.formatted(this.kurtId));
					statement.execute("""
							INSERT INTO diagrams (id, name, viewpoint_id, created_by, updated_by)
							VALUES ('00000000-0000-0000-0000-0000000000d1', 'Barrier ' || gen_random_uuid(),
							        '00000000-0000-0000-0000-0000000000a1', %d, %d)"""
						.formatted(this.kurtId, this.kurtId));
					statement.execute("""
							INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
							VALUES (gen_random_uuid(), '00000000-0000-0000-0000-0000000000d1', %d, 0, 0, 100, 50, 0)"""
						.formatted(erp));
				}
				case "connection-source", "connection-target" -> {
					boolean source = "connection-source".equals(kind);
					statement.execute("""
							WITH link AS (INSERT INTO entities (metatype_id, name, created_by)
							              VALUES ('%s', 'Barrier link', %d) RETURNING id)
							INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id)
							SELECT id, %d, %d FROM link""".formatted(link, this.kurtId, source ? erp : other,
							source ? other : erp));
				}
				default -> statement.execute("UPDATE entities SET parent_entity_id = %d WHERE id = %d".formatted(erp, other));
			}
			writer.commit();
			MvcTestResult result = change.get(30, java.util.concurrent.TimeUnit.SECONDS);
			assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(version(erp)).isEqualTo(2);
	}

	/**
	 * The deletion keeps FOR UPDATE: it waits for a reference that is created and not committed, then sees it and deletes
	 * the connection with the entity. With FOR NO KEY UPDATE it would not wait and the connection would survive.
	 */
	@Test
	void aDeletionWaitsForAConnectionToTheEntityThatIsNotCommittedAndDeletesItToo() throws Exception {
		int erp = entity("SAP ERP", this.component);
		int other = entity("Other", this.component);
		UUID link = metatype("Link " + suffix(), true);
		ExecutorService pool = Executors.newSingleThreadExecutor();
		int connection = entity("Pending link", link);
		try (java.sql.Connection writer = OeaDatabases.asSuperuser(postgres);
				java.sql.Statement statement = writer.createStatement()) {
			writer.setAutoCommit(false);
			statement.execute("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (%d, %d, %d)"
				.formatted(connection, erp, other));
			Future<MvcTestResult> deletion = pool.submit(() -> this.mvc.method(HttpMethod.DELETE)
				.uri("/api/v1/entities/" + erp)
				.cookie(new Cookie(SessionCookie.NAME, this.kurt.token()))
				.header(CsrfOriginFilter.HEADER, this.kurt.csrfToken())
				.header("If-Match", "\"1\"")
				.exchange());
			Thread.sleep(1_500);
			assertThat(deletion.isDone()).as("the deletion waits for the reference").isFalse();
			writer.commit();
			MvcTestResult result = deletion.get(30, java.util.concurrent.TimeUnit.SECONDS);
			assertThat(status(result)).as(() -> content(result)).isLessThan(300);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class, erp))
			.isTrue();
		assertThat(this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class,
				connection)).as("the connection is deleted with its end").isTrue();
	}

	// helpers

	private MvcTestResult patch(int id, String ifMatch, ObjectNode body, TestSession session, Map<String, String> headers) {
		var request = this.mvc.method(HttpMethod.PATCH)
			.uri("/api/v1/entities/" + id)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json")
			.content(body.toString());
		if (ifMatch != null) {
			request = request.header("If-Match", ifMatch);
		}
		for (Map.Entry<String, String> header : headers.entrySet()) {
			request = request.header(header.getKey(), header.getValue());
		}
		return request.exchange();
	}

	private static ObjectNode body(String field, String value) {
		return JsonMapper.shared().createObjectNode().put(field, value);
	}

	private static ObjectNode body(String field, JsonNode value) {
		return JsonMapper.shared().createObjectNode().set(field, value);
	}

	private static JsonNode properties(ObjectNode... properties) {
		var array = JsonMapper.shared().createArrayNode();
		for (ObjectNode property : properties) {
			array.add(property);
		}
		return array;
	}

	private static ObjectNode prop(UUID property, String value) {
		return JsonMapper.shared().createObjectNode().put("propertyDefId", property.toString()).put("value", value);
	}

	private UUID metatype(String name, boolean connection) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES (?::uuid, ?, ?) RETURNING id""", UUID.class,
				INSTANCE, name, connection);
	}

	private UUID property(String name, String dataType, String mode) {
		String unique = name + " " + suffix();
		return this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), ?, ?) RETURNING id""", UUID.class, unique, unique, dataType, mode);
	}

	private void map(UUID metatype, UUID property, String necessity, String scope) {
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, ?, DATE '2026-01-01', ?)""", metatype, property, necessity, scope);
	}

	private int entity(String name, UUID metatype) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id""", Integer.class,
				metatype, name, this.kurtId);
	}

	private void value(int entity, UUID property, String text) {
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, ?)",
				entity, property, text);
	}

	private String text(int entity, UUID property) {
		return this.jdbc
			.query("SELECT value_text FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?",
					(rs, n) -> rs.getString(1), entity, property)
			.stream()
			.findFirst()
			.orElse(null);
	}

	private int version(int entity) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
	}

	private int auditCount(String type, int entity) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ? AND entity_id = ?",
				Integer.class, type, entity);
	}

	/** An unresolved open issue of a solution blocks the entity (US-153). */
	private void block(int entity) {
		UUID solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by, status) VALUES (gen_random_uuid(), ?, ?, ?, 'draft')
				RETURNING id""", UUID.class, "Blocking " + suffix(), this.kurtId, this.kurtId);
		UUID gone = property("Gone", "string", "public");
		this.jdbc.update("""
				INSERT INTO solution_open_issues (id, solution_id, entity_id, field, property_def_id, kind, kept_value)
				VALUES (gen_random_uuid(), ?, ?, ?, ?, 'not-in-metamodel', 'kept')""", solution, entity, gone.toString(),
				gone);
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		return body(result);
	}

	private static int status(MvcTestResult result) {
		return result.getResponse().getStatus();
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static JsonNode body(MvcTestResult result) {
		return JsonMapper.shared().readTree(content(result));
	}

	private static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-entity-patch").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
