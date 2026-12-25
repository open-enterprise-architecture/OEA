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
import java.time.Instant;
import java.util.ArrayList;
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
 * Spec platform/message-log (US-172 AC5, AC6; design D2 and D4 of us-172-message-log): the recent changes with their
 * order, creation, restore, deleted entities, the rule of the history for restricted and hidden fields, and the paging
 * by cursor. The newest rows of the list are those of the running test.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RecentChangesTests {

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

	private TestPrincipals principals;

	private UUID type;

	private UUID owner;

	private UUID cost;

	private long michael;

	private long kurt;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		this.michael = person("Michael");
		this.kurt = person("Kurt");
		this.type = metatype("Application " + suffix, false);
		this.owner = property("Owner " + suffix, "public", null);
		this.cost = property("Cost " + suffix, "role-restricted", null);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?, 'enterprise-architect', 'read')",
				this.cost);
	}

	// Requirement: Recent changes

	@Test
	void newestVersionFirstWithTheChangedFieldsAndThePerson() {
		int sap = entity("SAP ERP", this.type);
		version(sap, 1, this.kurt);
		version(sap, 2, this.michael);
		propertyChange(sap, 2, this.owner);
		int billing = entity("Billing", this.type);
		version(billing, 1, this.michael);
		JsonNode items = ok(read(reader(), "?pageSize=3")).path("items");
		assertThat(items).hasSize(3);
		assertThat(items.get(0).path("entityName").asString()).isEqualTo("Billing");
		assertThat(items.get(0).path("version").asInt()).isEqualTo(1);
		assertThat(items.get(0).path("changes")).isEmpty();
		JsonNode change = items.get(1);
		assertThat(change.path("entityName").asString()).isEqualTo("SAP ERP");
		assertThat(change.path("version").asInt()).isEqualTo(2);
		assertThat(change.path("changedBy").path("name").asString()).isEqualTo("Michael");
		assertThat(change.path("metatypeName").asString()).startsWith("Application ");
		assertThat(change.path("deleted").asBoolean()).isFalse();
		assertThat(change.path("changes").get(0).path("field").asString()).isEqualTo(this.owner.toString());
		assertThat(change.path("changes").get(0).path("label").asString()).startsWith("Owner ");
		assertThat(items.get(2).path("version").asInt()).isEqualTo(1);
		assertThat(items.get(2).path("changedBy").path("name").asString()).isEqualTo("Kurt");
	}

	@Test
	void aRestoreNamesTheVersionItRestoredFrom() {
		int sap = entity("SAP ERP", this.type);
		version(sap, 1, this.kurt);
		version(sap, 2, this.kurt);
		this.jdbc.update("INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at, restored_from_version) VALUES (?, 3, ?, ?, 1)",
				sap, this.michael, Timestamp.from(Instant.now()));
		JsonNode items = ok(read(reader(), "?pageSize=2")).path("items");
		assertThat(items.get(0).path("restoredFromVersion").asInt()).isEqualTo(1);
		assertThat(items.get(1).path("restoredFromVersion").isNull()).isTrue();
	}

	@Test
	void aConnectionIsListed() {
		UUID flow = metatype("Flow " + UUID.randomUUID().toString().substring(0, 8), true);
		int a = entity("A", this.type);
		int b = entity("B", this.type);
		int connection = entity("Flows", flow);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				connection, a, b);
		version(connection, 1, this.kurt);
		assertThat(ok(read(reader(), "?pageSize=1")).path("items").get(0).path("entityName").asString()).isEqualTo("Flows");
	}

	// owner decision of 2026-12-25: a deletion and a restore of a deleted entity are rows of their own

	@Test
	void aDeletionIsARowOfItsOwnAndTheRowsOfTheDeletedEntityShowItAsDeleted() {
		int billing = entity("Billing", this.type);
		version(billing, 1, this.kurt);
		version(billing, 2, this.michael);
		Instant at = Instant.now();
		this.jdbc.update("UPDATE entities SET deleted_at = ?, deleted_by = ? WHERE id = ?", Timestamp.from(at), this.michael, billing);
		lifecycle(billing, "deleted", this.michael, at, 7);
		JsonNode items = ok(read(reader(), "?pageSize=3")).path("items");
		JsonNode row = items.get(0);
		assertThat(row.path("kind").asString()).isEqualTo("deleted");
		assertThat(row.path("entityName").asString()).isEqualTo("Billing");
		assertThat(row.path("version").isNull()).isTrue();
		assertThat(row.path("cascadedCount").asInt()).isEqualTo(7);
		assertThat(row.path("changedBy").path("name").asString()).isEqualTo("Michael");
		assertThat(row.path("deleted").asBoolean()).isTrue();
		assertThat(row.path("restoredFromVersion").isNull()).isTrue();
		assertThat(row.path("changes")).isEmpty();
		assertThat(row.has("reason") || row.has("deletionReason")).as("the reason is not returned").isFalse();
		assertThat(items.get(1).path("deleted").asBoolean()).isTrue();
		assertThat(items.get(1).path("kind").asString()).isEqualTo("updated");
		assertThat(items.get(1).path("cascadedCount").asInt()).isZero();
		assertThat(items.get(2).path("kind").asString()).isEqualTo("created");
	}

	@Test
	void aRestoreOfADeletedEntityIsARowAndTheEntityIsActiveAgain() {
		int billing = entity("Billing", this.type);
		version(billing, 1, this.kurt);
		Instant at = Instant.now();
		lifecycle(billing, "deleted", this.kurt, at, 2);
		lifecycle(billing, "undeleted", this.michael, at, 2);
		JsonNode items = ok(read(reader(), "?pageSize=3")).path("items");
		assertThat(items.get(0).path("kind").asString()).isEqualTo("undeleted");
		assertThat(items.get(0).path("deleted").asBoolean()).isFalse();
		assertThat(items.get(0).path("cascadedCount").asInt()).isEqualTo(2);
		assertThat(items.get(1).path("kind").asString()).isEqualTo("deleted");
		assertThat(items.get(1).path("changedBy").path("name").asString()).isEqualTo("Kurt");
	}

	@Test
	void theKindOfAVersionIsCreatedUpdatedOrRestored() {
		int sap = entity("SAP ERP", this.type);
		version(sap, 1, this.kurt);
		version(sap, 2, this.kurt);
		this.jdbc.update("INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at, restored_from_version) VALUES (?, 3, ?, ?, 1)",
				sap, this.kurt, Timestamp.from(Instant.now()));
		JsonNode items = ok(read(reader(), "?pageSize=3")).path("items");
		assertThat(items.get(0).path("kind").asString()).isEqualTo("restored-version");
		assertThat(items.get(1).path("kind").asString()).isEqualTo("updated");
		assertThat(items.get(2).path("kind").asString()).isEqualTo("created");
	}

	/**
	 * Versions and deletions with the same time stamp come in one stable order: time, then versions before deletions and
	 * restores, then the newer ID first; every page size walks the same rows without a gap or a repeat.
	 */
	@ParameterizedTest
	@ValueSource(ints = { 1, 2, 3, 5, 100 })
	void versionsAndDeletionsWithEqualTimeStampsKeepOneOrderAtEveryPageSize(int pageSize) {
		Timestamp same = Timestamp.from(Instant.now());
		int sap = entity("SAP ERP", this.type);
		int billing = entity("Billing", this.type);
		this.jdbc.update("INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at) VALUES (?, 1, ?, ?), (?, 1, ?, ?), (?, 2, ?, ?)",
				sap, this.kurt, same, billing, this.kurt, same, sap, this.kurt, same);
		lifecycle(billing, "deleted", this.kurt, same.toInstant(), 0);
		lifecycle(sap, "deleted", this.kurt, same.toInstant(), 1);
		lifecycle(sap, "undeleted", this.kurt, same.toInstant(), 1);
		List<String> walked = new ArrayList<>();
		String cursor = null;
		do {
			JsonNode page = ok(read(reader(), "?pageSize=" + pageSize + ((cursor != null) ? "&cursor=" + cursor : "")));
			page.path("items").forEach((item) -> walked.add(item.path("kind").asString() + ":" + item.path("entityName").asString()));
			cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asString();
		}
		while (cursor != null && walked.size() < 6);
		assertThat(walked.subList(0, 6)).containsExactly("updated:SAP ERP", "created:Billing", "created:SAP ERP", "undeleted:SAP ERP",
				"deleted:SAP ERP", "deleted:Billing");
	}

	@Test
	void theCursorHoldsTimeSourceAndIdAndNothingIsLostWhileADeletionIsWritten() {
		int sap = entity("SAP ERP", this.type);
		Instant base = Instant.now();
		for (int i = 0; i < 4; i++) {
			lifecycle(sap, (i % 2 == 0) ? "deleted" : "undeleted", this.kurt, base.minusMillis(3 - i), i);
		}
		JsonNode first = ok(read(reader(), "?pageSize=2"));
		assertThat(first.path("items").get(0).path("cascadedCount").asInt()).isEqualTo(3);
		assertThat(first.path("items").get(1).path("cascadedCount").asInt()).isEqualTo(2);
		lifecycle(sap, "deleted", this.michael, base, 9);
		JsonNode second = ok(read(reader(), "?pageSize=2&cursor=" + first.path("nextCursor").asString()));
		assertThat(second.path("items").get(0).path("cascadedCount").asInt()).isEqualTo(1);
		assertThat(second.path("items").get(1).path("cascadedCount").asInt()).isZero();
	}

	@Test
	void aDeletionWithoutScopeOrPermissionOfTheEntityIsStillOnlyRowsWithoutValues() {
		int sap = entity("SAP ERP", this.type);
		lifecycle(sap, "deleted", this.kurt, Instant.now(), 0);
		JsonNode row = ok(read(reader(), "?pageSize=1")).path("items").get(0);
		assertThat(row.toString()).doesNotContain("value");
	}

	/** Design D4: each source is read by its index up to the page, so a page never scans the headers of all versions. */
	@Test
	void aPageReadsTheRecentIndexesAndNeverScansTheVersionHeaders() throws Exception {
		int sap = entity("SAP ERP", this.type);
		this.jdbc.update("""
				INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at)
				SELECT ?, v, ?, now() - (v || ' seconds')::interval FROM generate_series(1, 20000) v""", sap, this.kurt);
		this.jdbc.execute("ANALYZE entity_version_headers");
		this.jdbc.execute("ANALYZE entity_lifecycle_events");
		long scansBefore = this.jdbc.queryForObject("SELECT seq_scan FROM pg_stat_user_tables WHERE relname = 'entity_version_headers'", Long.class);
		long indexBefore = this.jdbc.queryForObject("SELECT idx_scan FROM pg_stat_user_indexes WHERE indexrelname = 'entity_version_headers_recent'", Long.class);
		JsonNode page = ok(read(reader(), "?pageSize=50"));
		assertThat(page.path("items")).hasSize(50);
		long deadline = System.currentTimeMillis() + 5_000;
		long indexAfter = indexBefore;
		while (indexAfter == indexBefore && System.currentTimeMillis() < deadline) {
			Thread.sleep(200);
			indexAfter = this.jdbc.queryForObject("SELECT idx_scan FROM pg_stat_user_indexes WHERE indexrelname = 'entity_version_headers_recent'", Long.class);
		}
		assertThat(indexAfter).as("the page used the index of the version headers").isGreaterThan(indexBefore);
		assertThat((long) this.jdbc.queryForObject("SELECT seq_scan FROM pg_stat_user_tables WHERE relname = 'entity_version_headers'", Long.class))
			.as("no scan of the version headers").isEqualTo(scansBefore);
	}

	@Test
	void theAnswerCarriesNoValue() {
		int sap = entity("SAP ERP", this.type);
		version(sap, 1, this.kurt);
		version(sap, 2, this.kurt);
		propertyChange(sap, 2, this.owner);
		JsonNode change = ok(read(reader(), "?pageSize=1")).path("items").get(0).path("changes").get(0);
		assertThat(change.propertyNames()).containsExactlyInAnyOrder("field", "label", "isSystemField", "restricted");
	}

	// Requirement: Nothing hidden in the log

	@Test
	void aRestrictedFieldIsNamedWithoutValueAndAHiddenOneIsLeftOutPerMetatype() {
		UUID other = metatype("Other " + UUID.randomUUID().toString().substring(0, 8), false);
		int sap = entity("SAP ERP", this.type);
		version(sap, 1, this.kurt);
		version(sap, 2, this.michael);
		propertyChange(sap, 2, this.cost);
		int note = entity("Note", other);
		version(note, 1, this.kurt);
		version(note, 2, this.michael);
		propertyChange(note, 2, this.cost);
		// newest first: version 2 and 1 of "Note", then version 2 and 1 of "SAP ERP"
		JsonNode both = ok(read(reader(), "?pageSize=4")).path("items");
		assertThat(both.get(0).path("changes").get(0).path("restricted").asBoolean()).isTrue();
		assertThat(both.get(2).path("changes").get(0).path("restricted").asBoolean()).isTrue();
		// the viewer role hides the field of one metatype only; the version stays listed
		this.jdbc.update("INSERT INTO history_visibility_settings (role_id, metatype_id, mode) VALUES ('viewer', ?, 'hide')", other);
		JsonNode hidden = ok(read(reader(), "?pageSize=4")).path("items");
		assertThat(hidden.get(0).path("entityName").asString()).isEqualTo("Note");
		assertThat(hidden.get(0).path("version").asInt()).isEqualTo(2);
		assertThat(hidden.get(0).path("changes")).isEmpty();
		assertThat(hidden.get(2).path("changes").get(0).path("restricted").asBoolean()).isTrue();
		JsonNode architect = ok(read(this.principals.personWithIdpRole("enterprise-architect"), "?pageSize=4")).path("items");
		assertThat(architect.get(0).path("changes").get(0).path("restricted").asBoolean()).isFalse();
	}

	@Test
	void aConnectionScopedFieldIsReadableInsideTheScopeOnly() {
		UUID assignment = metatype("Assignment " + UUID.randomUUID().toString().substring(0, 8), true);
		UUID scoped = property("Scoped " + UUID.randomUUID().toString().substring(0, 8), "connection-scoped", assignment);
		UUID personType = metatype("Person " + UUID.randomUUID().toString().substring(0, 8), false);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", personType);
		try {
			TestSession inside = this.principals.personWithIdpRole("viewer");
			TestSession outside = this.principals.personWithIdpRole("viewer");
			int insideElement = entity("Inside Person", personType);
			int outsideElement = entity("Outside Person", personType);
			this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", insideElement, personOf(inside));
			this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", outsideElement, personOf(outside));
			int sap = entity("SAP ERP", this.type);
			version(sap, 1, this.kurt);
			version(sap, 2, this.kurt);
			propertyChange(sap, 2, scoped);
			int connection = entity("Assigned", assignment);
			this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
					connection, insideElement, sap);
			assertThat(ok(read(inside, "?pageSize=1")).path("items").get(0).path("changes").get(0).path("restricted").asBoolean())
				.isFalse();
			assertThat(ok(read(outside, "?pageSize=1")).path("items").get(0).path("changes").get(0).path("restricted").asBoolean())
				.isTrue();
		}
		finally {
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = NULL WHERE id = 1");
		}
	}

	// Requirement: Recent changes (paging)

	@Test
	void theCursorContinuesAfterTheLastRowWhileOthersWrite() {
		int sap = entity("SAP ERP", this.type);
		for (int version = 1; version <= 5; version++) {
			version(sap, version, this.kurt);
		}
		JsonNode first = ok(read(reader(), "?pageSize=2"));
		assertThat(versions(first)).containsExactly(5, 4);
		String cursor = first.path("nextCursor").asString();
		int other = entity("Other", this.type);
		version(other, 1, this.michael);
		version(other, 2, this.michael);
		JsonNode second = ok(read(reader(), "?pageSize=2&cursor=" + cursor));
		assertThat(versions(second)).containsExactly(3, 2);
		JsonNode third = ok(read(reader(), "?pageSize=2&cursor=" + second.path("nextCursor").asString()));
		assertThat(versions(third).get(0)).isEqualTo(1);
	}

	@Test
	void theLastPageHasNoCursor() {
		int sap = entity("SAP ERP", this.type);
		version(sap, 1, this.kurt);
		assertThat(ok(read(reader(), "?pageSize=100")).path("nextCursor").isNull()).isTrue();
	}

	@Test
	void aCursorOfAnotherQueryOrADamagedOneAnswers400() {
		int sap = entity("SAP ERP", this.type);
		for (int version = 1; version <= 3; version++) {
			version(sap, version, this.kurt);
		}
		String cursor = ok(read(reader(), "?pageSize=1")).path("nextCursor").asString();
		MvcTestResult foreign = read(reader(), "?pageSize=2&cursor=" + cursor);
		assertThat(foreign).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(content(foreign)).contains("cursor");
		assertThat(read(reader(), "?pageSize=1&cursor=damaged")).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@ParameterizedTest
	@CsvSource({ "2000, cursor", "2001, " })
	void aCursorOfMoreThan2000CharactersIsRejectedByTheContractAndALongDamagedOneByTheRule(int length, String named) {
		// 2,000 characters pass the contract and fail as a damaged cursor naming `cursor`; 2,001 fail the contract
		MvcTestResult result = read(reader(), "?cursor=" + "A".repeat(length));
		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		if (named != null) {
			assertThat(content(result)).contains(named);
		}
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "100, 200", "0, 400", "101, 400" })
	void pageSizeLimits(int pageSize, int status) {
		assertThat(read(reader(), "?pageSize=" + pageSize)).hasStatus(status);
	}

	@Test
	void withoutPermissionOrSessionTheReadIsRejected() {
		assertThat(read(this.principals.personWithoutRole(), "")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.mvc.get().uri("/api/v1/recent-changes").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	// fixtures

	private TestSession reader() {
		return this.principals.personWithIdpRole("viewer");
	}

	private MvcTestResult read(TestSession session, String query) {
		return this.mvc.get()
			.uri("/api/v1/recent-changes" + query)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	private long personOf(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, session.sessionId());
	}

	private long person(String name) {
		return this.jdbc.queryForObject("INSERT INTO persons (name, email) VALUES (?, ?) RETURNING id", Long.class, name,
				"p-" + UUID.randomUUID() + "@example.org");
	}

	private UUID metatype(String name, boolean connection) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, ?) RETURNING id""", UUID.class, name, connection);
	}

	private UUID property(String name, String mode, UUID scopingType) {
		return this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode, scoping_connection_type_id)
				VALUES (?, ?, 'string', ?, ?) RETURNING id""", UUID.class, name,
				name.toLowerCase().replace(' ', '_'), mode, scopingType);
	}

	private int entity(String name, UUID metatype) {
		return this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, version, created_by) VALUES (?, ?, 1, ?) RETURNING id", Integer.class,
				metatype, name, this.kurt);
	}

	private void version(int entity, int version, long person) {
		this.jdbc.update("INSERT INTO entity_version_headers (entity_id, version, changed_by, changed_at) VALUES (?, ?, ?, ?)",
				entity, version, person, Timestamp.from(Instant.now()));
	}

	private void lifecycle(int entity, String kind, long person, Instant at, int cascaded) {
		this.jdbc.update("INSERT INTO entity_lifecycle_events (entity_id, kind, changed_by, changed_at, cascaded_count) VALUES (?, ?, ?, ?, ?)",
				entity, kind, person, Timestamp.from(at), cascaded);
	}

	private void propertyChange(int entity, int version, UUID property) {
		this.jdbc.update("""
				INSERT INTO entity_property_value_history (entity_id, property_def_id, entity_version, value_text, changed_by)
				VALUES (?, ?, ?, 'before', ?)""", entity, property, version, this.kurt);
	}

	private static List<Integer> versions(JsonNode page) {
		List<Integer> versions = new ArrayList<>();
		page.path("items").forEach((item) -> versions.add(item.path("version").asInt()));
		return versions;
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
			return Files.createTempDirectory("oea-recent-changes").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
