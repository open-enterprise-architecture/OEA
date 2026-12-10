package io.oea.app.history;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec portal/portal-entity-lineage-history (us-071-portal-entity-lineage-history D1, D2; requirements "History in the
 * portal" and "Versions in the portal"): the history, the version states and the diffs for readers of the web portal.
 * The entity "CRM System" has three versions: 1 by Kurt (creation), 2 by Michael (the description "Core CRM"), 3 by Kurt
 * (the role-restricted {@code investmentCost} from 50 to 100, a restoration from version 1 with a reason).
 */
@SpringBootTest
@AutoConfigureMockMvc
class PortalEntityHistoryTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final Instant START = Instant.parse("2026-11-02T08:00:00Z");

	private static final String PORTAL = "/api/v1/portal/entities/";

	private static final String WORK = "/api/v1/entities/";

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

	private TestSession petra;

	private UUID metatype;

	private UUID investmentCost;

	private int entity;

	private long kurt;

	private long michael;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.petra = this.principals.personWithIdpRole("portal-reader");
		this.metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, "Application Component " + suffix());
		this.investmentCost = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES (?, ?, 'string', 'role-restricted') RETURNING id""", UUID.class, "Annual cost " + suffix(),
				"annual_cost_" + suffix());
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?, 'enterprise-architect', 'read')",
				this.investmentCost);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope, sort_order)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization', 1)""", this.metatype, this.investmentCost);
		this.kurt = person("Kurt");
		this.michael = person("Michael");
		this.entity = this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, description, version, created_by) VALUES (?, 'CRM System', 'Core CRM', 3, ?) RETURNING id",
				Integer.class, this.metatype, this.kurt);
		header(this.entity, 1, this.kurt, null, null);
		header(this.entity, 2, this.michael, null, null);
		header(this.entity, 3, this.kurt, 1, "Rollback of the cost");
		this.jdbc.update("""
				INSERT INTO entity_system_field_history (entity_id, entity_version, field_name, old_value, new_value, changed_by)
				VALUES (?, 2, 'description', '', 'Core CRM', ?)""", this.entity, this.michael);
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, '100')",
				this.entity, this.investmentCost);
		this.jdbc.update("""
				INSERT INTO entity_property_value_history (entity_id, property_def_id, entity_version, value_text, changed_by)
				VALUES (?, ?, 3, '50', ?)""", this.entity, this.investmentCost, this.kurt);
	}

	// Requirement: History in the portal

	@Test
	void theHistoryListsTheVersionsNewestFirstWithPersonsAndTheRestoreMarker() {
		JsonNode history = ok(get(PORTAL + this.entity + "/history", this.petra));
		assertThat(history.path("entityName").asString()).isEqualTo("CRM System");
		assertThat(history.path("currentVersion").asInt()).isEqualTo(3);
		assertThat(history.path("versions").valueStream().map((version) -> version.path("version").asInt()).toList())
			.containsExactly(3, 2, 1);
		assertThat(history.path("actors").valueStream().map((actor) -> actor.path("name").asString()).toList())
			.containsExactlyInAnyOrder("Kurt", "Michael");
		JsonNode restored = history.path("versions").get(0);
		assertThat(restored.path("restoredFromVersion").asInt()).isEqualTo(1);
		assertThat(restored.path("reason").asString()).isEqualTo("Rollback of the cost");
		assertThat(history.path("versions").get(1).path("changedBy").path("name").asString()).isEqualTo("Michael");
		// the same answer as the work area, apart from the open issues
		TestSession viewer = this.principals.personWithIdpRole("viewer");
		assertThat(ok(get(WORK + this.entity + "/history", viewer))).isEqualTo(history);
	}

	@Test
	void openIssuesOfSolutionsAreNotRevealed() {
		String solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by, status) VALUES (gen_random_uuid(), 'CRM Renewal', ?, ?, 'implemented')
				RETURNING id::text""", String.class, this.kurt, this.kurt);
		this.jdbc.update("""
				INSERT INTO solution_open_issues (id, solution_id, entity_id, field, property_def_id, kind, kept_value)
				VALUES (gen_random_uuid(), ?::uuid, ?, ?, ?, 'not-in-metamodel', 'kept')""", solution, this.entity,
				this.investmentCost.toString(), this.investmentCost);
		TestSession architect = this.principals.personWithIdpRole("enterprise-architect");
		assertThat(ok(get(WORK + this.entity + "/history", architect)).path("openIssues")).hasSize(1);
		MvcTestResult result = get(PORTAL + this.entity + "/history", this.petra);
		JsonNode history = ok(result);
		assertThat(history.path("openIssues")).isEmpty();
		assertThat(content(result)).doesNotContain("CRM Renewal");
	}

	@Test
	void aRestrictedFieldIsRestrictedAndLeftOutWhenTheRoleHidesIt() {
		JsonNode change = ok(get(PORTAL + this.entity + "/history", this.petra)).path("versions").get(0).path("changes").get(0);
		assertThat(change.path("field").asString()).isEqualTo(this.investmentCost.toString());
		assertThat(change.path("restricted").asBoolean()).isTrue();
		TestSession architect = this.principals.personWithIdpRole("enterprise-architect");
		assertThat(ok(get(PORTAL + this.entity + "/history", architect)).path("versions").get(0).path("changes").get(0)
			.path("restricted").asBoolean()).isFalse();
		this.jdbc.update("INSERT INTO history_visibility_settings (role_id, metatype_id, mode) VALUES ('portal-reader', ?, 'hide')",
				this.metatype);
		assertThat(ok(get(PORTAL + this.entity + "/history", this.petra)).path("versions").get(0).path("changes")).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "200, 200", "0, 400", "201, 400" })
	void thePageSizeBoundariesAreEnforced(int pageSize, int status) {
		assertThat(get(PORTAL + this.entity + "/history?pageSize=" + pageSize, this.petra)).hasStatus(status);
	}

	@ParameterizedTest
	@CsvSource({ "2026-11-02T10:00:00Z, 2026-11-02T10:00:00Z, 200", "2026-11-02T10:00:00Z, 2026-11-02T09:59:59Z, 400" })
	void theFilterPeriodBoundariesAreEnforced(String from, String to, int status) {
		MvcTestResult result = get(PORTAL + this.entity + "/history?from=" + from + "&to=" + to, this.petra);
		assertThat(result).hasStatus(status);
		if (status == 400) {
			assertThat(body(result).path("invalidFields").toString()).isEqualTo("[\"from\"]");
		}
		else {
			// from equal to to lists the version made exactly then (version 2 at START + 2 h)
			assertThat(body(result).path("versions")).hasSize(1);
		}
	}

	@Test
	void theActorFilterAcceptsOneAndAnActorWithoutVersionsGivesAnEmptyList() {
		assertThat(get(PORTAL + this.entity + "/history?actorId=1", this.petra)).hasStatus(HttpStatus.OK);
		assertThat(get(PORTAL + this.entity + "/history?actorId=0", this.petra)).hasStatus(HttpStatus.BAD_REQUEST);
		long nobody = person("Nobody");
		assertThat(ok(get(PORTAL + this.entity + "/history?actorId=" + nobody, this.petra)).path("versions")).isEmpty();
		assertThat(ok(get(PORTAL + this.entity + "/history?actorId=" + this.michael, this.petra)).path("versions"))
			.hasSize(1);
	}

	@Test
	void aCursorOfAnotherQueryIsRejectedNamingCursor() {
		JsonNode first = ok(get(PORTAL + this.entity + "/history?pageSize=1", this.petra));
		String cursor = first.path("nextCursor").asString();
		assertThat(cursor).isNotBlank();
		assertThat(get(PORTAL + this.entity + "/history?pageSize=1&page=1&cursor=" + cursor, this.petra))
			.hasStatus(HttpStatus.OK);
		MvcTestResult foreign = get(PORTAL + this.entity + "/history?pageSize=2&page=1&cursor=" + cursor, this.petra);
		assertThat(foreign).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(body(foreign).path("invalidFields").toString()).contains("cursor");
	}

	@Test
	void anUnknownAndADeletedEntityAreNotFoundAlsoForAHolderOfEntityRestoreAndAuditNothing() {
		TestSession restorer = this.principals.personWithIdpRoles("portal-reader", "enterprise-architect");
		int events = overrideEvents();
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.kurt, this.entity);
		for (TestSession session : List.of(this.petra, restorer)) {
			assertThat(get(PORTAL + this.entity + "/history", session)).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(get(PORTAL + this.entity + "/versions/1", session)).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(get(PORTAL + this.entity + "/diff?from=1&to=2", session)).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(get(PORTAL + Integer.MAX_VALUE + "/history", session)).hasStatus(HttpStatus.NOT_FOUND);
		}
		// the work area still shows it to the holder of entity:restore
		assertThat(get(WORK + this.entity + "/history", restorer)).hasStatus(HttpStatus.OK);
		assertThat(overrideEvents()).isEqualTo(events);
	}

	@Test
	void withoutPortalReadTheAnswerIs403AlsoForAPersonWithEntityRead() {
		TestSession nobody = this.principals.personWithoutRole();
		String id = Integer.toString(this.entity);
		assertThat(get(PORTAL + id + "/history", nobody)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(PORTAL + id + "/versions/1", nobody)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(PORTAL + id + "/diff?from=1&to=2", nobody)).hasStatus(HttpStatus.FORBIDDEN);
		// a role with entity:read only reads the work area, not the portal
		String role = "work-only-" + suffix();
		this.jdbc.update("INSERT INTO authorization_roles (id, name) VALUES (?, ?)", role, role);
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, 'entity:read')", role);
		TestSession readOnly = this.principals.personWithIdpRole(role);
		assertThat(get(WORK + id + "/history", readOnly)).hasStatus(HttpStatus.OK);
		assertThat(get(PORTAL + id + "/history", readOnly)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(PORTAL + id + "/versions/1", readOnly)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(PORTAL + id + "/diff?from=1&to=2", readOnly)).hasStatus(HttpStatus.FORBIDDEN);
	}

	@ParameterizedTest
	@CsvSource({ "history", "versions/1", "diff?from=1&to=2" })
	void theEntityIdZeroIsRejectedAndTheIdOneIsAnswered(String tail) {
		assertThat(get(PORTAL + "0/" + tail, this.petra)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(get(PORTAL + "1/" + tail, this.petra).getResponse().getStatus()).isIn(200, 404);
	}

	// Requirement: Versions in the portal

	@Test
	void aVersionAnswersItsStateAndItsDiffAgainstThePredecessor() {
		JsonNode state = ok(get(PORTAL + this.entity + "/versions/2", this.petra));
		assertThat(state.path("version").asInt()).isEqualTo(2);
		assertThat(state.path("changedBy").path("name").asString()).isEqualTo("Michael");
		JsonNode diff = ok(get(PORTAL + this.entity + "/diff?from=1&to=2", this.petra));
		JsonNode change = diff.path("changes").get(0);
		assertThat(change.path("field").asString()).isEqualTo("description");
		assertThat(change.path("oldValue").isNull()).isTrue();
		assertThat(change.path("newValue").asString()).isEqualTo("Core CRM");
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "3, 200", "4, 404", "0, 400" })
	void versionBoundaries(int version, int status) {
		assertThat(get(PORTAL + this.entity + "/versions/" + version, this.petra)).hasStatus(status);
	}

	@ParameterizedTest
	@CsvSource({ "1, 3, 200", "2, 3, 200", "3, 3, 400", "0, 3, 400", "1, 4, 404" })
	void compareBoundaries(int from, int to, int status) {
		MvcTestResult result = get(PORTAL + this.entity + "/diff?from=" + from + "&to=" + to, this.petra);
		assertThat(result).hasStatus(status);
		if (status == 400) {
			assertThat(body(result).path("invalidFields").toString()).isEqualTo("[\"from\"]");
		}
	}

	@Test
	void aRestrictedValueIsNotReturnedInAStateOrADiff() {
		JsonNode field = ok(get(PORTAL + this.entity + "/versions/3", this.petra)).path("fields")
			.valueStream()
			.filter((candidate) -> candidate.path("field").asString().equals(this.investmentCost.toString()))
			.findFirst()
			.orElseThrow();
		assertThat(field.path("restricted").asBoolean()).isTrue();
		assertThat(field.path("value").isNull()).isTrue();
		JsonNode change = ok(get(PORTAL + this.entity + "/diff?from=2&to=3", this.petra)).path("changes").get(0);
		assertThat(change.path("redacted").asBoolean()).isTrue();
		assertThat(change.path("oldValue").isNull()).isTrue();
		assertThat(change.path("newValue").isNull()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "versions/3", "diff?from=2&to=3" })
	void anOverrideReadIsAuditedWithThePortalChannelAndTheWorkAreaStillWritesHistory(String tail) {
		String role = "portal-history-override-" + suffix();
		this.jdbc.update("INSERT INTO authorization_roles (id, name, overrides_property_visibility) VALUES (?, ?, true)",
				role, role);
		TestSession overrider = this.principals.personWithIdpRoles("portal-reader", role);
		int before = overrideEvents();
		ok(get(PORTAL + this.entity + "/" + tail, overrider));
		assertThat(overrideEvents()).isEqualTo(before + 1);
		JsonNode details = lastEvent();
		assertThat(details.path("channel").asString()).isEqualTo("portal-history");
		assertThat(details.path("properties").get(0).path("propertyDefId").asString())
			.isEqualTo(this.investmentCost.toString());
		assertThat(details.path("properties").get(0).path("entityIds").get(0).asInt()).isEqualTo(this.entity);
		// the timeline reads no value and audits nothing; a reader without override and one with a read role audit nothing
		ok(get(PORTAL + this.entity + "/history", overrider));
		ok(get(PORTAL + this.entity + "/" + tail, this.petra));
		ok(get(PORTAL + this.entity + "/" + tail,
				this.principals.personWithIdpRoles("portal-reader", "enterprise-architect")));
		assertThat(overrideEvents()).isEqualTo(before + 1);
		// the work area keeps its channel
		ok(get(WORK + this.entity + "/" + tail, this.principals.personWithIdpRoles("viewer", role)));
		assertThat(overrideEvents()).isEqualTo(before + 2);
		assertThat(lastEvent().path("channel").asString()).isEqualTo("history");
	}

	// ── helpers ──────────────────────────────────────────────────────────────

	private JsonNode lastEvent() {
		return JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'property-override-access'
				AND target_type = 'entity' AND target_id = ? ORDER BY chain_seq DESC LIMIT 1""", String.class,
				Integer.toString(this.entity)));
	}

	private int overrideEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'",
				Integer.class);
	}

	private long person(String name) {
		return this.jdbc.queryForObject("INSERT INTO persons (name, email) VALUES (?, ?) RETURNING id", Long.class, name,
				name.toLowerCase() + "-" + UUID.randomUUID() + "@example.org");
	}

	private void header(int entityId, int version, long changedBy, Integer restoredFrom, String reason) {
		this.jdbc.update("""
				INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at, restored_from_version, change_reason)
				VALUES (?, ?, ?, ?, ?, ?)""", entityId, version, changedBy,
				Timestamp.from(START.plus(Duration.ofHours(version))), restoredFrom, reason);
	}

	private MvcTestResult get(String uri, TestSession session) {
		return this.mvc.get().uri(uri).cookie(new Cookie(SessionCookie.NAME, session.token())).exchange();
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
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
			return Files.createTempDirectory("oea-portal-history").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
