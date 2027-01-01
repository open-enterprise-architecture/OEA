package io.oea.app.personaldata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.app.catalog.CatalogQueryTimeoutException;
import io.oea.app.metamodel.OverrideAccessAudit;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.SessionCookie;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditWriter;
import io.oea.core.personaldata.PersonalDataStore;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.audit.AuditEvents;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec identity/personal-data-export (change us-185-export-personal-data): content, secrets, names of others,
 * restricted values, persons without an account, the own export, audit and limits.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PersonalDataExportTests {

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
	private PersonalDataStore store;

	@Autowired
	private PropertyAccess access;

	@Autowired
	private OverrideAccessAudit overrideAudit;

	@Autowired
	private AuditWriter audit;

	@Autowired
	private PlatformTransactionManager transactions;

	private TestPrincipals principals;

	private TestSession max;

	private String suffix;

	private long erika;

	private long kurt;

	private String kurtName;

	@BeforeEach
	void persons() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.max = this.principals.personWithIdpRoles("security-admin", "auditor");
		this.suffix = UUID.randomUUID().toString().substring(0, 8);
		this.erika = person("Erika " + this.suffix);
		this.kurtName = "Kurtzugeheim " + this.suffix;
		this.kurt = person(this.kurtName);
	}

	// Requirement: Export the data of a person

	@ParameterizedTest
	@ValueSource(strings = { "active", "invited", "inactive", "offboarded" })
	void theAccountIsExportedWhateverItsStatus(String status) {
		this.jdbc.update("UPDATE persons SET status = ?, employee_id = 'E-17', status_changed_by_person_id = ? WHERE id = ?",
				status, this.kurt, this.erika);
		MvcTestResult result = export(this.max, this.erika);
		JsonNode file = ok(result);
		assertThat(result.getResponse().getHeader("Content-Disposition"))
			.matches("attachment; filename=\"personal-data-" + this.erika + "-\\d{4}-\\d{2}-\\d{2}\\.json\"");
		assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");
		assertThat(file.path("format").asString()).isEqualTo("oea-personal-data");
		JsonNode account = file.path("account");
		assertThat(account.path("name").asString()).isEqualTo("Erika " + this.suffix);
		assertThat(account.path("status").asString()).isEqualTo(status);
		assertThat(account.path("employeeId").asString()).isEqualTo("E-17");
		assertThat(account.path("statusChangedBy").asString()).isEqualTo("person-" + this.kurt);
		assertThat(file.propertyNames()).contains("identities", "credentials", "roleAssignments", "approvalRequests",
				"sessions", "notifications", "texts", "references", "auditEvents", "auditEventsAboutPerson")
			.doesNotContain("architecture");
	}

	@ParameterizedTest
	@ValueSource(strings = { "security-admin", "auditor", "system-admin", "enterprise-architect" })
	void onePermissionIsNotEnough(String role) {
		int before = exported();
		TestSession session = this.principals.personWithIdpRole(role);
		assertThat(export(session, this.erika)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(call(session, "/api/v1/admin/person-elements/1/personal-data")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(call(session, "/api/v1/admin/person-elements?q=ab")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(exported()).isEqualTo(before);
	}

	@Test
	void anUnknownPersonAndAServiceAccountAnswer404() {
		int before = exported();
		long service = this.jdbc.queryForObject("""
				INSERT INTO persons (person_type, name, status) VALUES ('service-account', ?, 'active') RETURNING id""",
				Long.class, "Service " + this.suffix);
		assertThat(export(this.max, service)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(export(this.max, 987_654_321L)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(exported()).isEqualTo(before);
	}

	// Requirement: Complete content / No secrets and no names of others

	@Test
	void credentialsRolesAndSessionsHaveTimesButNoSecretAndNoNameOfOthers() {
		UUID password = credential("password");
		this.jdbc.update("INSERT INTO password_credentials (credential_id, password_hash) VALUES (?, '$argon2id$GEHEIM1')",
				password);
		UUID app = credential("totp");
		this.jdbc.update("""
				INSERT INTO totp_credentials (credential_id, secret_encrypted, key_id, label)
				VALUES (?, 'GEHEIM2', 'GEHEIM3', 'My phone')""", app);
		UUID key = credential("passkey");
		this.jdbc.update("""
				INSERT INTO passkey_credentials (credential_id, webauthn_credential_id, attested_credential_data,
				    backup_eligible, backed_up, label) VALUES (?, convert_to(?, 'UTF8'), 'GEHEIM4'::bytea, true, true, 'My key')""",
				key, "GEHEIM5" + this.suffix);
		this.jdbc.update("UPDATE persons SET webauthn_user_handle = decode(repeat('ab', 64), 'hex') WHERE id = ?",
				this.erika);
		this.jdbc.update("""
				INSERT INTO sessions (token_hash, person_id, client_type, auth_method, authenticated_at, last_activity_at,
				    absolute_expires_at, client_ip, user_agent)
				VALUES (sha256(convert_to(?, 'UTF8')), ?, 'web-portal', 'password', now(), now(), now() + interval '1 hour',
				    '192.0.2.7', 'Browser 1')""", this.suffix, this.erika);
		String hash = this.jdbc.queryForObject("SELECT encode(token_hash, 'hex') FROM sessions WHERE person_id = ?",
				String.class, this.erika);
		this.jdbc.update("""
				INSERT INTO role_assignments (person_id, role_id, granted_by_person_id, reason)
				VALUES (?, 'viewer', ?, 'New colleague')""", this.erika, this.kurt);
		this.jdbc.update("""
				INSERT INTO notifications (person_id, kind, payload) VALUES (?, 'privileged-change', ?::jsonb)""", this.erika,
				"{\"actor\": \"" + this.kurtName + "\", \"assignee\": \"" + this.kurtName + "\", \"roleId\": \"viewer\"}");

		MvcTestResult result = export(this.max, this.erika);
		JsonNode file = ok(result);
		assertThat(texts(file.path("credentials"), "type")).containsExactlyInAnyOrder("password", "totp", "passkey");
		assertThat(texts(file.path("credentials"), "label")).contains("My phone", "My key");
		assertThat(file.path("credentials").get(0).path("createdAt").isString()).isTrue();
		JsonNode role = file.path("roleAssignments").get(0);
		assertThat(role.path("roleId").asString()).isEqualTo("viewer");
		assertThat(role.path("reason").asString()).isEqualTo("New colleague");
		assertThat(role.path("grantedBy").asString()).isEqualTo("person-" + this.kurt);
		JsonNode session = file.path("sessions").get(0);
		assertThat(session.path("ipAddress").asString()).isEqualTo("192.0.2.7");
		assertThat(session.path("userAgent").asString()).isEqualTo("Browser 1");
		assertThat(file.path("notifications").get(0).path("roleId").asString()).isEqualTo("viewer");
		assertThat(text(result)).doesNotContain("GEHEIM", "R0VIRUlN", hash, "abababab", "argon2", this.kurtName);
	}

	@Test
	void referencesNameTheObjectTheRelationAndTheTime() {
		UUID type = metatype("Application", false, null);
		int entity = entity(type, "CRM " + this.suffix, this.erika);
		this.jdbc.update("INSERT INTO entity_version_headers (entity_id, version, changed_by) VALUES (?, 1, ?)", entity,
				this.erika);
		this.jdbc.update("""
				INSERT INTO catalogs (name, primary_metatype_id, scope, created_by, last_modified_by)
				VALUES (?, ?, 'instance', ?, ?)""", "Inventory " + this.suffix, type, this.erika, this.kurt);
		UUID collection = this.jdbc.queryForObject("""
				INSERT INTO document_collections (name, base_locale, created_by, updated_by) VALUES (?, 'en', ?, ?) RETURNING id""", UUID.class,
				"Description " + this.suffix, this.kurt, this.kurt);
		UUID document = this.jdbc.queryForObject("""
				INSERT INTO entity_documents (entity_id, collection_id, created_by) VALUES (?, ?, ?) RETURNING id""",
				UUID.class, entity, collection, this.kurt);
		this.jdbc.update("""
				INSERT INTO entity_document_chapters (document_id, title, content, position, updated_by)
				VALUES (?, 'Purpose', '"CHAPTERTEXT"', 0, ?)""", document, this.erika);
		MvcTestResult result = export(this.max, this.erika);
		assertThat(text(result)).doesNotContain("CHAPTERTEXT");
		JsonNode references = ok(result).path("references");
		assertThat(rows(references)).contains("catalog|Inventory " + this.suffix + "|created",
				"entity|CRM " + this.suffix + "|created", "entity-version|CRM " + this.suffix + "|changed",
				"entity-chapter|CRM " + this.suffix + "|edited")
			.doesNotContain("catalog|Inventory " + this.suffix + "|changed");
		assertThat(references).allSatisfy((row) -> assertThat(row.path("at").isString()).isTrue());
		assertThat(rows(ok(export(this.max, this.kurt)).path("references")))
			.contains("catalog|Inventory " + this.suffix + "|changed")
			.doesNotContain("catalog|Inventory " + this.suffix + "|created", "entity|CRM " + this.suffix + "|created");
	}

	@Test
	void ownNotesAndCommentsHaveTheirTextAndMentionsDoNot() {
		UUID diagram = diagram();
		this.jdbc.update("""
				INSERT INTO diagram_notes (id, diagram_id, text, x_pt, y_pt, width_pt, height_pt, z_order, created_by,
				    created_at, updated_by, updated_at)
				VALUES (gen_random_uuid(), ?, 'My note', 0, 0, 10, 10, 0, ?, now(), ?, now())""", diagram, this.erika,
				this.kurt);
		UUID thread = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO comment_threads (id, diagram_id, anchor_kind, x_pt, y_pt, created_by, created_at, updated_at)
				VALUES (?, ?, 'position', 0, 0, ?, now(), now())""", thread, diagram, this.kurt);
		comment(thread, this.erika, "My comment");
		comment(thread, this.erika, null);
		UUID other = comment(thread, this.kurt, "Text of the other");
		this.jdbc.update("INSERT INTO thread_comment_mentions (comment_id, person_id) VALUES (?, ?)", other, this.erika);

		MvcTestResult result = export(this.max, this.erika);
		JsonNode texts = ok(result).path("texts");
		assertThat(texts(texts.path("notes"), "text")).containsExactly("My note");
		assertThat(texts.path("notes").get(0).path("updatedBy").asString()).isEqualTo("person-" + this.kurt);
		assertThat(texts(texts.path("comments"), "text")).containsExactly("My comment");
		assertThat(texts.path("comments")).hasSize(2);
		assertThat(texts(texts.path("comments"), "deletedAt")).hasSize(1);
		assertThat(texts(texts.path("mentions"), "author")).containsExactly("person-" + this.kurt);
		assertThat(text(result)).doesNotContain("Text of the other", this.kurtName);
	}

	@Test
	void everyAuditEventIsInTheFileAndThoseOfOthersWithoutTheirAddress() {
		for (int i = 0; i < 2001; i++) {
			AuditEvents.event(this.jdbc, "entity.updated").person(this.erika).sourceIp("192.0.2.9")
				.at(Instant.parse("2026-03-01T10:00:00Z").plusSeconds(i)).details("{\"number\": " + i + "}").insert();
		}
		AuditEvents.event(this.jdbc, "person.status-changed").person(this.kurt).sourceIp("198.51.100.4")
			.target("person", Long.toString(this.erika)).insert();
		MvcTestResult result = export(this.max, this.erika);
		JsonNode file = ok(result);
		assertThat(file.path("auditEvents")).hasSize(2001);
		assertThat(file.path("auditEvents").get(2000).path("details").path("number").asInt()).isEqualTo(2000);
		assertThat(file.path("auditEvents").get(0).path("ipAddress").asString()).isEqualTo("192.0.2.9");
		assertThat(file.path("auditEventsAboutPerson")).hasSize(1);
		assertThat(file.path("auditEventsAboutPerson").get(0).path("actor").asString()).isEqualTo("person-" + this.kurt);
		assertThat(text(result)).doesNotContain("198.51.100.4");
	}

	// Requirement: Restricted values stay restricted

	@Test
	void theElementHasItsValuesHistoryAndConnectionsAndOtherPersonsArePseudonyms() {
		Model model = model();
		this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", model.erika(), this.erika);
		MvcTestResult result = export(this.max, this.erika);
		JsonNode architecture = ok(result).path("architecture");
		assertThat(architecture.path("element").path("name").asString()).isEqualTo("Erika element " + this.suffix);
		assertThat(rows(architecture.path("values"), "property", "value")).contains("Room " + this.suffix + "|B 12",
				"Manager " + this.suffix + "|person-element-" + model.kurt());
		assertThat(rows(architecture.path("connections"), "otherName", "direction")).containsExactlyInAnyOrder(
				"Architect role " + this.suffix + "|outgoing", "person-element-" + model.kurt() + "|incoming");
		assertThat(rows(architecture.path("valueHistory"), "property", "value")).contains("Room " + this.suffix + "|A 1");
		assertThat(rows(architecture.path("solutionValues"), "property", "after")).contains("Room " + this.suffix + "|C 3");
		assertThat(text(result)).doesNotContain("Kurtelement", "Knows Kurt");
	}

	@Test
	void aRestrictedValueIsMarkedAndNeitherItNorItsHistoryIsInTheFile() {
		Model model = model();
		this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", model.erika(), this.erika);
		MvcTestResult result = export(this.max, this.erika);
		JsonNode architecture = ok(result).path("architecture");
		for (String section : List.of("values", "valueHistory", "solutionValues")) {
			List<JsonNode> restricted = new ArrayList<>();
			architecture.path(section).forEach((row) -> {
				if (row.path("property").asString().equals("Salary " + this.suffix)) {
					restricted.add(row);
				}
			});
			assertThat(restricted).as(section).hasSize(1);
			assertThat(restricted.get(0).path("restricted").asBoolean()).isTrue();
			assertThat(restricted.get(0).propertyNames()).doesNotContain("value", "before", "after");
		}
		assertThat(text(result)).doesNotContain("SECRETSALARY");
		assertThat(overrideEvents()).isZero();
	}

	@Test
	void anOverrideRoleReadsTheValueAndThatIsAudited() {
		Model model = model();
		this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", model.erika(), this.erika);
		String role = "override-" + this.suffix;
		this.jdbc.update("""
				INSERT INTO authorization_roles (id, name, is_builtin, overrides_property_visibility) VALUES (?, ?, false, true)""",
				role, role);
		TestSession reader = this.principals.personWithIdpRoles("security-admin", "auditor", role);
		assertThat(text(export(reader, this.erika))).contains("SECRETSALARY1");
		assertThat(overrideEvents()).isOne();
	}

	private int overrideEvents() {
		return this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access' AND target_id = ?
				AND details ->> 'channel' = 'personal-data'""", Integer.class, Long.toString(this.erika));
	}

	// Requirement: Persons without an account

	@Test
	void aPersonOfTheArchitectureIsFoundAndExportedAndAnApplicationIsNot() {
		Model model = model();
		JsonNode found = ok(call(this.max, "/api/v1/admin/person-elements?q=erika element " + this.suffix));
		assertThat(found.path("items")).hasSize(1);
		assertThat(found.path("items").get(0).path("entityId").asInt()).isEqualTo(model.erika());
		assertThat(found.path("items").get(0).path("deleted").asBoolean()).isFalse();
		MvcTestResult result = call(this.max, "/api/v1/admin/person-elements/" + model.erika() + "/personal-data");
		JsonNode file = ok(result);
		assertThat(file.propertyNames()).contains("architecture").doesNotContain("account", "auditEvents", "references");
		assertThat(file.path("architecture").path("connections")).hasSize(2);
		assertThat(result.getResponse().getHeader("Content-Disposition"))
			.contains("personal-data-element-" + model.erika() + "-");
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type = 'person.data-exported' AND target_type = 'entity'
				AND target_id = ? AND entity_name IS NULL""", Integer.class, Integer.toString(model.erika()))).isOne();
		assertThat(call(this.max, "/api/v1/admin/person-elements/" + model.role() + "/personal-data"))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(call(this.max, "/api/v1/admin/person-elements/987654321/personal-data"))
			.hasStatus(HttpStatus.NOT_FOUND);

		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.kurt, model.erika());
		assertThat(ok(call(this.max, "/api/v1/admin/person-elements?q=erika element " + this.suffix)).path("items")
			.get(0)
			.path("deleted")
			.asBoolean()).isTrue();
		this.jdbc.update("UPDATE persons SET mapped_entity_id = ? WHERE id = ?", model.erika(), this.erika);
		assertThat(ok(call(this.max, "/api/v1/admin/person-elements?q=erika element " + this.suffix)).path("items"))
			.as("an element with an account is exported with the account")
			.isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "1, 400", "2, 200", "100, 200", "101, 400" })
	void theSearchTextHas2To100Characters(int length, int status) {
		MvcTestResult result = call(this.max, "/api/v1/admin/person-elements?q=" + "x".repeat(length));
		assertThat(result).hasStatus(status);
		if (status == 400) {
			assertThat(JsonMapper.shared().readTree(text(result)).path("invalidFields").get(0).asString()).isEqualTo("q");
		}
	}

	@Test
	void theSearchReturnsAtMost50PersonsAndTakesWildcardsLiterally() {
		UUID type = personType();
		for (int i = 0; i < 50; i++) {
			entity(type, "Team_%s %02d".formatted(this.suffix, i), this.kurt);
		}
		String path = "/api/v1/admin/person-elements?q=team_" + this.suffix;
		JsonNode exact = ok(call(this.max, path));
		assertThat(exact.path("items")).hasSize(50);
		assertThat(exact.path("more").asBoolean()).isFalse();
		entity(type, "Team_" + this.suffix + " 50", this.kurt);
		JsonNode cut = ok(call(this.max, path));
		assertThat(cut.path("items")).hasSize(50);
		assertThat(cut.path("more").asBoolean()).isTrue();
		assertThat(ok(call(this.max, "/api/v1/admin/person-elements?q=am%25" + this.suffix)).path("items")).isEmpty();
	}

	// Requirement: Own export

	@Test
	void everyPersonExportsTheOwnDataWithoutARole() {
		TestSession session = this.principals.personWithoutRole();
		long person = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				session.sessionId());
		AuditEvents.event(this.jdbc, "auth.login").person(person).insert();
		JsonNode file = ok(call(session, "/api/v1/me/personal-data"));
		assertThat(file.path("account").path("id").asLong()).isEqualTo(person);
		assertThat(file.path("auditEvents")).isNotEmpty();
		assertThat(this.jdbc.queryForObject("""
				SELECT details ->> 'own' FROM audit.events WHERE event_type = 'person.data-exported' AND target_id = ?""",
				String.class, Long.toString(person))).isEqualTo("true");
		assertThat(export(session, this.erika)).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void theLocalSystemAdminAccountIsNoPerson() {
		int before = exported();
		assertThat(call(this.principals.systemAdmin(), "/api/v1/me/personal-data")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.mvc.get().uri("/api/v1/me/personal-data")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(exported()).isEqualTo(before);
	}

	// Requirement: Audit and limits of the export

	@Test
	void theExportIsAuditedWithoutContentAndTheEleventhInAMinuteIsRejected() {
		for (int i = 1; i <= 10; i++) {
			assertThat((i % 2 == 0) ? call(this.max, "/api/v1/me/personal-data") : export(this.max, this.erika))
				.as("export " + i)
				.hasStatus(HttpStatus.OK);
		}
		List<String> details = this.jdbc.queryForList("""
				SELECT details::text || actor_person_id FROM audit.events
				WHERE event_type = 'person.data-exported' AND target_type = 'person' AND target_id = ?""", String.class,
				Long.toString(this.erika));
		long actor = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.max.sessionId());
		assertThat(details).hasSize(5).containsOnly("{\"own\": false}" + actor);
		int before = exported();
		MvcTestResult rejected = export(this.max, this.erika);
		assertThat(rejected).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(rejected.getResponse().getHeader("Retry-After")).isNotBlank();
		assertThat(call(this.max, "/api/v1/admin/person-elements/1/personal-data"))
			.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(call(this.max, "/api/v1/admin/person-elements?q=ab")).as("the search is not counted")
			.hasStatus(HttpStatus.OK);
		assertThat(exported()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource({ "49999, true", "50000, false" })
	void anExportAbove50SecondsSendsNoFile(long elapsed, boolean complete) {
		int before = exported();
		Instant start = Instant.now();
		boolean[] first = { true };
		Clock clock = new Clock() {

			@Override
			public java.time.ZoneId getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(java.time.ZoneId zone) {
				return this;
			}

			@Override
			public Instant instant() {
				Instant now = first[0] ? start : start.plusMillis(elapsed);
				first[0] = false;
				return now;
			}

		};
		// 1 ms is left for each statement just below the limit, so the boundary is checked with a store that takes none
		PersonalDataExports exports = exports(withoutStatementLimit(), clock);
		if (complete) {
			assertThat(exports.ofAccount(principal(), this.erika).compressed()).isNotEmpty();
			assertThat(exported()).isEqualTo(before + 1);
		}
		else {
			assertThatExceptionOfType(CatalogQueryTimeoutException.class)
				.isThrownBy(() -> exports.ofAccount(principal(), this.erika));
			assertThat(exported()).isEqualTo(before);
		}
	}

	@Test
	void aThirdExportAtTheSameTimeIsRejected() throws Exception {
		CountDownLatch entered = new CountDownLatch(2);
		CountDownLatch release = new CountDownLatch(1);
		PersonalDataStore waiting = new PersonalDataStore(this.jdbc.getDataSource()) {

			@Override
			public java.util.Optional<Subject> account(long personId) {
				entered.countDown();
				try {
					release.await(30, TimeUnit.SECONDS);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
				return super.account(personId);
			}

		};
		PersonalDataExports exports = exports(waiting, Clock.systemUTC());
		var one = CompletableFuture.supplyAsync(() -> exports.ofAccount(principal(), this.erika));
		var two = CompletableFuture.supplyAsync(() -> exports.ofAccount(principal(), this.erika));
		try {
			assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
			assertThatExceptionOfType(PersonalDataExportBusyException.class)
				.isThrownBy(() -> exports.ofAccount(principal(), this.erika));
		}
		finally {
			release.countDown();
		}
		assertThat(one.get(60, TimeUnit.SECONDS).compressed()).isNotEmpty();
		assertThat(two.get(60, TimeUnit.SECONDS).compressed()).isNotEmpty();
		assertThat(exports.ofAccount(principal(), this.erika).compressed()).as("the slots are free again").isNotEmpty();
	}

	private PersonalDataStore withoutStatementLimit() {
		return new PersonalDataStore(this.jdbc.getDataSource()) {

			@Override
			public void limitStatements(long milliseconds) {
				assertThat(milliseconds).isPositive();
			}

		};
	}

	private PersonalDataExports exports(PersonalDataStore exportStore, Clock clock) {
		return new PersonalDataExports(exportStore, this.access, this.overrideAudit, this.audit, this.transactions, clock,
				Duration.ofSeconds(50), 2);
	}

	private OeaPrincipal principal() {
		return new OeaPrincipal(OeaPrincipal.Type.PERSON, null, this.kurt, "Kurt", UUID.randomUUID(), true,
				Instant.now());
	}

	// ---- data -------------------------------------------------------------------------------------------------------

	/** Two person elements, connected with each other and one with a role, with public and restricted values. */
	private record Model(int erika, int kurt, int role) {
	}

	private Model model() {
		UUID type = personType();
		UUID roleType = metatype("Business role", false, null);
		UUID connection = metatype("Performs", true, null);
		int erikaElement = entity(type, "Erika element " + this.suffix, this.kurt);
		int kurtElement = entity(type, "Kurtelement " + this.suffix, this.kurt);
		int role = entity(roleType, "Architect role " + this.suffix, this.kurt);
		connect(connection, "Performs", erikaElement, role);
		connect(connection, "Knows Kurt", kurtElement, erikaElement);
		UUID room = property("Room", "public");
		UUID salary = property("Salary", "role-restricted");
		UUID manager = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, ref_metatype_id)
				VALUES (?, ?, 'reference', ?) RETURNING id""", UUID.class, "Manager " + this.suffix,
				"manager_" + this.suffix, type);
		value(erikaElement, room, "B 12");
		value(erikaElement, salary, "SECRETSALARY1");
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_ref) VALUES (?, ?, ?)",
				erikaElement, manager, kurtElement);
		history(erikaElement, room, "A 1");
		history(erikaElement, salary, "SECRETSALARY0");
		UUID solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?) RETURNING id""",
				UUID.class, "Solution " + this.suffix, this.kurt, this.kurt);
		UUID delta = this.jdbc.queryForObject("""
				INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by)
				VALUES (gen_random_uuid(), ?, 'modified', ?, ?) RETURNING id""", UUID.class, solution, erikaElement,
				this.kurt);
		proposed(delta, room, "B 12", "C 3");
		proposed(delta, salary, "SECRETSALARY1", "SECRETSALARY2");
		return new Model(erikaElement, kurtElement, role);
	}

	private UUID personType() {
		UUID base = this.jdbc.queryForObject("SELECT person_metatype_id FROM visibility_settings WHERE id = 1", UUID.class);
		if (base == null) {
			base = metatype("Human", false, null);
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", base);
		}
		// a subtype counts as well
		return metatype("Employee", false, base);
	}

	private UUID metatype(String name, boolean connection, UUID base) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, ?, ?) RETURNING id""", UUID.class,
				name + " " + UUID.randomUUID(), connection, base);
	}

	private int entity(UUID type, String name, long creator) {
		return this.jdbc.queryForObject("INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id",
				Integer.class, type, name, creator);
	}

	private void connect(UUID type, String name, int source, int target) {
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				entity(type, name, this.kurt), source, target);
	}

	private UUID property(String name, String mode) {
		return this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				VALUES (?, ?, 'string', ?) RETURNING id""", UUID.class, name + " " + this.suffix,
				(name + "_" + this.suffix).toLowerCase(java.util.Locale.ROOT), mode);
	}

	private void value(int entity, UUID property, String value) {
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, ?)",
				entity, property, value);
	}

	private void history(int entity, UUID property, String value) {
		this.jdbc.update("""
				INSERT INTO entity_property_value_history (entity_id, property_def_id, entity_version, value_text, changed_by)
				VALUES (?, ?, 1, ?, ?)""", entity, property, value, this.kurt);
	}

	private void proposed(UUID delta, UUID property, String before, String after) {
		this.jdbc.update("""
				INSERT INTO entity_delta_property_values (id, delta_id, property_def_id, before_value_text, after_value_text)
				VALUES (gen_random_uuid(), ?, ?, ?, ?)""", delta, property, before, after);
	}

	private UUID diagram() {
		UUID viewpoint = this.jdbc.queryForObject("""
				INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), ?, 'bpmn2', ?)
				RETURNING id""", UUID.class, "Viewpoint " + this.suffix, this.kurt);
		return this.jdbc.queryForObject("""
				INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES (?, ?, ?, ?) RETURNING id""",
				UUID.class, "Diagram " + this.suffix, viewpoint, this.kurt, this.kurt);
	}

	private UUID comment(UUID thread, long author, String text) {
		return this.jdbc.queryForObject("""
				INSERT INTO thread_comments (id, thread_id, author_id, text, created_at, deleted_at)
				VALUES (gen_random_uuid(), ?, ?, ?, now(), CASE WHEN ?::text IS NULL THEN now() END) RETURNING id""",
				UUID.class, thread, author, text, text);
	}

	private UUID credential(String type) {
		return this.jdbc.queryForObject("INSERT INTO local_credentials (person_id, type) VALUES (?, ?) RETURNING id",
				UUID.class, this.erika, type);
	}

	private long person(String name) {
		return this.jdbc.queryForObject("INSERT INTO persons (name, email, status) VALUES (?, ?, 'active') RETURNING id",
				Long.class, name, "p-" + UUID.randomUUID() + "@example.org");
	}

	private int exported() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'person.data-exported'",
				Integer.class);
	}

	// ---- requests ---------------------------------------------------------------------------------------------------

	private MvcTestResult export(TestSession session, long personId) {
		return call(session, "/api/v1/admin/persons/" + personId + "/personal-data");
	}

	private MvcTestResult call(TestSession session, String path) {
		return this.mvc.get()
			.uri(java.net.URI.create(path.replace(" ", "%20")))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result.getResponse().getStatus()).as(() -> text(result)).isEqualTo(200);
		return JsonMapper.shared().readTree(text(result));
	}

	private static String text(MvcTestResult result) {
		return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private static List<String> texts(JsonNode rows, String member) {
		List<String> texts = new ArrayList<>();
		rows.forEach((row) -> {
			if (row.has(member)) {
				texts.add(row.path(member).asString());
			}
		});
		return texts;
	}

	private static List<String> rows(JsonNode rows) {
		return rows(rows, "kind", "name", "relation");
	}

	private static List<String> rows(JsonNode rows, String... members) {
		List<String> texts = new ArrayList<>();
		rows.forEach((row) -> {
			List<String> parts = new ArrayList<>();
			for (String member : members) {
				parts.add(row.path(member).asString(""));
			}
			texts.add(String.join("|", parts));
		});
		return texts;
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-personal-data").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
