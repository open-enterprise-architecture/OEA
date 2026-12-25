package io.oea.app.metamodel;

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
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
 * Spec metamodel/labels (issue #475; design D9 of us-172-message-log): the bundle holds the label of an enumeration
 * value also under its property and stored value, a key that the maintenance of labels neither lists nor accepts.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EnumValueLabelBundleTests {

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
	private MetamodelLabels labels;

	private TestPrincipals principals;

	private UUID property;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		this.property = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES (?, ?, 'enum') RETURNING id""",
				UUID.class, "Status " + suffix, "status_" + suffix);
	}

	@Test
	void theKeyHoldsTheOrganizationLabelThenThePackageLabelThenTheStoredValue() {
		UUID organization = enumValue("active");
		UUID packaged = enumValue("planned");
		enumValue("retired");
		label("enum_value", packaged, "de", "Geplant", "imported");
		// the organization label wins over the package label
		label("enum_value", organization, "de", "Überschrieben", "imported");
		label("enum_value", organization, "de", "Aktiv", "organization");
		var bundle = this.labels.bundle("de").labels();
		String prefix = "property-def." + this.property + ".value.";
		assertThat(bundle).containsEntry(prefix + "active", "Aktiv")
			.containsEntry(prefix + "planned", "Geplant")
			.containsEntry(prefix + "retired", "retired");
		// the key of the value itself stays
		assertThat(bundle).containsEntry("enum-value." + organization + ".label", "Aktiv");
	}

	@ParameterizedTest
	@ValueSource(strings = { "in progress", "v1.2.3", "Überprüfung", "a.label", "x" })
	void aValueWithSpacesDotsAndUmlautsIsKeptAsItIs(String value) {
		UUID id = enumValue(value);
		label("enum_value", id, "de", "Text of " + value, "organization");
		assertThat(this.labels.bundle("de").labels()).containsEntry("property-def." + this.property + ".value." + value,
				"Text of " + value);
	}

	@ParameterizedTest
	@ValueSource(ints = { 99, 100 })
	void aValueOfTheLongestLengthIsKept(int length) {
		String value = "v".repeat(length);
		enumValue(value);
		assertThat(this.labels.bundle("de").labels())
			.containsKey("property-def." + this.property + ".value." + value);
	}

	@Test
	void theETagFollowsTheContent() {
		String before = this.labels.bundle("de").etag();
		UUID id = enumValue("fresh");
		String added = this.labels.bundle("de").etag();
		assertThat(added).isNotEqualTo(before);
		label("enum_value", id, "de", "Frisch", "organization");
		String labelled = this.labels.bundle("de").etag();
		assertThat(labelled).isNotEqualTo(added);
		assertThat(this.labels.bundle("de").etag()).isEqualTo(labelled);
	}

	@Test
	void theMaintenanceNeitherListsNorAcceptsTheKey() {
		UUID id = enumValue("active");
		label("enum_value", id, "de", "Aktiv", "organization");
		TestSession admin = this.principals.personWithIdpRole("metamodel-admin");
		MvcTestResult listing = this.mvc.get()
			.uri("/api/v1/metamodel/labels/de")
			.cookie(new Cookie(SessionCookie.NAME, admin.token()))
			.exchange();
		assertThat(listing).hasStatus(HttpStatus.OK);
		assertThat(content(listing)).doesNotContain(".value.active").contains(id.toString());
		String etag = listing.getResponse().getHeader("ETag");
		MvcTestResult refused = this.mvc.put()
			.uri("/api/v1/metamodel/labels/de")
			.cookie(new Cookie(SessionCookie.NAME, admin.token()))
			.header(CsrfOriginFilter.HEADER, admin.csrfToken())
			.header("If-Match", etag)
			.contentType("application/json")
			.content("{\"labels\":{\"property-def." + this.property + ".value.active\":\"Kaputt\"}}")
			.exchange();
		assertThat(refused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(this.labels.bundle("de").labels()).containsEntry("property-def." + this.property + ".value.active",
				"Aktiv");
	}

	private UUID enumValue(String value) {
		return this.jdbc.queryForObject("""
				INSERT INTO property_enum_values (property_def_id, value) VALUES (?, ?) RETURNING id""", UUID.class,
				this.property, value);
	}

	private void label(String type, UUID id, String locale, String text, String scope) {
		this.jdbc.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope, package_id)
				VALUES (?, ?, ?, 'label', ?, ?, ?)
				ON CONFLICT (entity_type, entity_id, locale, field, scope) DO UPDATE SET value = EXCLUDED.value""", type, id,
				locale, text, scope, "imported".equals(scope) ? "test-package" : null);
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
			return Files.createTempDirectory("oea-enum-labels").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
