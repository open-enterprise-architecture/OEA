package io.oea.app.entitydetails;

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
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec repository/entity-details "The details name what the caller may change" (US-174 AC3; REQ-160; design D2 of
 * us-174-edit-in-properties-panel), on an own database. Kurt holds {@code entity:write} and {@code entity:restore} and
 * the write role of the restricted property, Anna {@code entity:write} and its read role, Franz only
 * {@code entity:read}; Petra reads in the portal.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EntityFieldAccessTests {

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

	private TestSession ingrid;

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
		this.ingrid = principals.personWithIdpRole("integration-writer");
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

	@Test
	void aWriterMayChangeNameAndTheValuesOfPropertiesWithoutAWriteRoleOrWithOne() {
		int erp = entity("SAP ERP", this.component);
		JsonNode details = details(erp, this.kurt);
		assertThat(details.path("nameWritable").asBoolean()).isTrue();
		assertThat(field(details, this.status).path("writable").asBoolean()).isTrue();
		assertThat(field(details, this.investment).path("writable").asBoolean()).isTrue();
		// Anna reads the restricted property but has no write role for it
		JsonNode annas = details(erp, this.anna);
		assertThat(annas.path("nameWritable").asBoolean()).isTrue();
		assertThat(field(annas, this.investment).path("readable").asBoolean()).isTrue();
		assertThat(field(annas, this.investment).path("writable").asBoolean()).isFalse();
		assertThat(field(annas, this.status).path("writable").asBoolean()).isTrue();
	}

	@Test
	void aReaderWithoutEntityWriteMayChangeNothing() {
		int erp = entity("SAP ERP", this.component);
		JsonNode details = details(erp, this.franz);
		assertThat(details.path("nameWritable").asBoolean()).isFalse();
		details.path("fields").forEach((field) -> assertThat(field.path("writable").asBoolean()).isFalse());
		assertThat(field(details, this.status).path("readable").asBoolean()).isTrue();
	}

	@Test
	void anUnreadablePropertyIsNotReadableWithAndWithoutAValueAndNeverWritable() {
		int erp = entity("SAP ERP", this.component);
		// the integration writer writes the public properties, and reads nothing of the restricted one
		JsonNode without = details(erp, this.ingrid);
		assertThat(field(without, this.investment).path("readable").asBoolean()).isFalse();
		assertThat(field(without, this.investment).path("writable").asBoolean()).isFalse();
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_int) VALUES (?, ?, 5)", erp,
				this.investment);
		JsonNode with = details(erp, this.ingrid);
		assertThat(field(with, this.investment).path("readable").asBoolean()).isFalse();
		assertThat(field(with, this.investment).path("writable").asBoolean()).isFalse();
		assertThat(with.path("properties").toString()).doesNotContain("\"valueInt\":5");
		assertThat(field(with, this.status).path("writable").asBoolean()).isTrue();
		// whatever the caller, a property is never writable without being readable
		for (TestSession session : List.of(this.kurt, this.anna, this.franz, this.ingrid)) {
			details(erp, session).path("fields").forEach((field) -> assertThat(
					field.path("writable").asBoolean() && !field.path("readable").asBoolean()).isFalse());
		}
	}

	@Test
	void anImportedEntityIsLockedExceptForThePropertiesOfTheOrganization() {
		int imported = entity("Imported", this.component);
		this.jdbc.update("""
				UPDATE entities SET source_package_id = 'pkg', source_package_version = '1', source_package_name = 'Package'
				WHERE id = ?""", imported);
		JsonNode details = details(imported, this.kurt);
		assertThat(details.path("nameWritable").asBoolean()).isFalse();
		assertThat(field(details, this.packaged).path("writable").asBoolean()).isFalse();
		assertThat(field(details, this.packaged).path("readable").asBoolean()).isTrue();
		assertThat(field(details, this.status).path("writable").asBoolean()).isTrue();
	}

	@Test
	void aDeletedEntityAndAStructuringAidAreReadOnly() {
		int gone = entity("Gone", this.component);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = ? WHERE id = ?", this.kurtId, gone);
		JsonNode deleted = details(gone, this.kurt);
		assertThat(deleted.path("deleted").asBoolean()).isTrue();
		assertThat(deleted.path("nameWritable").asBoolean()).isFalse();
		deleted.path("fields").forEach((field) -> assertThat(field.path("writable").asBoolean()).isFalse());
		int aid = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES ('c3f523b8-f07f-5475-9ab0-6f2ea39b537e', 'Aid', ?)
				RETURNING id""", Integer.class, this.kurtId);
		assertThat(details(aid, this.kurt).path("nameWritable").asBoolean()).isFalse();
	}

	@Test
	void aConnectionScopedPropertyIsWritableOnlyInTheScopeOfTheCaller() {
		UUID scoping = metatype("Assignment " + suffix(), true);
		UUID scoped = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode, scoping_connection_type_id)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), 'string', 'connection-scoped', ?) RETURNING id""", UUID.class,
				"Salary Band " + suffix(), suffix(), scoping);
		map(this.component, scoped, "optional", "organization");
		UUID personType = metatype("Person " + suffix(), false);
		int self = entity("Anna", personType);
		int inScope = entity("In Scope", this.component);
		int outOfScope = entity("Out of Scope", this.component);
		int link = entity("Assignment", scoping);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				link, self, inScope);
		String before = this.jdbc.queryForObject("SELECT person_metatype_id::text FROM visibility_settings WHERE id = 1",
				String.class);
		long annaId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.anna.sessionId());
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", personType);
		this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", self, annaId);
		try {
			JsonNode inside = field(details(inScope, this.anna), scoped);
			JsonNode outside = field(details(outOfScope, this.anna), scoped);
			assertThat(inside.path("readable").asBoolean()).isTrue();
			assertThat(inside.path("writable").asBoolean()).isTrue();
			assertThat(outside.path("readable").asBoolean()).isFalse();
			assertThat(outside.path("writable").asBoolean()).isFalse();
		}
		finally {
			this.jdbc.update("UPDATE persons SET entity_id = NULL WHERE id = ?", annaId);
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ?::uuid WHERE id = 1", before);
		}
	}

	@Test
	void theWebPortalMarksNothingAsChangeableEvenForAWriter() {
		int erp = entity("SAP ERP", this.component);
		MvcTestResult portal = get("/api/v1/portal/entities/" + erp, this.kurt);
		assertThat(status(portal)).as(() -> content(portal)).isEqualTo(200);
		JsonNode details = body(portal);
		assertThat(details.path("nameWritable").asBoolean()).isFalse();
		assertThat(details.path("fields")).isNotEmpty();
		details.path("fields").forEach((field) -> assertThat(field.path("writable").asBoolean()).isFalse());
		assertThat(field(details, this.status).path("readable").asBoolean()).isTrue();
		// the work area of the same person marks it as changeable
		assertThat(details(erp, this.kurt).path("nameWritable").asBoolean()).isTrue();
	}

	// helpers

	private JsonNode details(int id, TestSession session) {
		MvcTestResult result = get("/api/v1/entities/" + id + "/details", session);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		return body(result);
	}

	private static JsonNode field(JsonNode details, UUID property) {
		return details.path("fields")
			.valueStream()
			.filter((field) -> property.toString().equals(field.path("propertyDefId").asString()))
			.findFirst()
			.orElseThrow();
	}

	private MvcTestResult get(String path, TestSession session) {
		return this.mvc.get()
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.exchange();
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
			return Files.createTempDirectory("oea-field-access").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
