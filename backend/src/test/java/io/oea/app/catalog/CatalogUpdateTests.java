package io.oea.app.catalog;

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
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec catalog/catalog-definition "Change name and description of a catalog" (US-174 AC7, REQ-043; design D3 of
 * us-174-edit-in-properties-panel): {@code updateCatalog} for an instance and a personal catalog, the rights of the
 * columns, the version, the name rules and the limits, on an own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CatalogUpdateTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CATALOGS = "/api/v1/catalogs";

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

	private UUID type;

	@BeforeEach
	void instance() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = principals.personWithIdpRole("enterprise-architect");
		this.franz = principals.personWithIdpRole("viewer");
		this.type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, "Update Type " + suffix());
	}

	@Test
	void renamesAnInstanceCatalogWithANewVersionAnEventAndKeepsItsConfiguration() {
		String catalog = catalog("Applications " + suffix(), "instance", this.kurt);
		this.jdbc.update("""
				UPDATE catalogs SET config = jsonb_set(config, '{savedViews}', '[]'::jsonb) WHERE id = ?::uuid""",
				catalog);
		MvcTestResult result = update(catalog, "\"1\"", "  Application Inventory " + suffix() + " ", "Everything", this.kurt);
		JsonNode updated = ok(result);
		assertThat(updated.path("name").asString()).startsWith("Application Inventory ").doesNotEndWith(" ");
		assertThat(updated.path("description").asString()).isEqualTo("Everything");
		assertThat(updated.path("version").asInt()).isEqualTo(2);
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		assertThat(this.jdbc.queryForObject("SELECT config::text FROM catalogs WHERE id = ?::uuid", String.class, catalog))
			.contains("savedViews", "joinDefinitions", "savedFilters");
		assertThat(events(catalog)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT details::text FROM audit.events WHERE event_type = 'catalog.updated' "
				+ "AND target_id = ?", String.class, catalog)).contains("\"name\"", "\"description\"");
	}

	@Test
	void aWriteWithoutADifferenceKeepsTheVersionAndWritesNoEvent() {
		String name = "Same " + suffix();
		String catalog = catalog(name, "instance", this.kurt);
		JsonNode same = ok(update(catalog, "\"1\"", name, "", this.kurt));
		assertThat(same.path("version").asInt()).isOne();
		assertThat(events(catalog)).isZero();
	}

	@Test
	void theNameOfAnotherCatalogInAnotherCaseIsTakenAndTheOwnNameInAnotherCaseIsAccepted() {
		String other = "Landscape " + suffix();
		catalog(other, "instance", this.kurt);
		String mine = catalog("Mine " + suffix(), "instance", this.kurt);
		MvcTestResult taken = update(mine, "\"1\"", other.toUpperCase(), "", this.kurt);
		assertThat(taken).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(body(taken).path("type").asString()).isEqualTo("urn:oea:problem:catalog-name-taken");
		assertThat(body(taken).path("invalidFields").get(0).asString()).isEqualTo("name");
		// a personal catalog of another person counts too: the name is unique across both scopes
		String personal = "Private " + suffix();
		catalog(personal, "personal", this.franz);
		assertThat(update(mine, "\"1\"", personal, "", this.kurt)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(version(mine)).isOne();
		// the own name in another case
		String own = this.jdbc.queryForObject("SELECT name FROM catalogs WHERE id = ?::uuid", String.class, mine);
		JsonNode changed = ok(update(mine, "\"1\"", own.toUpperCase(), "", this.kurt));
		assertThat(changed.path("name").asString()).isEqualTo(own.toUpperCase());
		assertThat(changed.path("version").asInt()).isEqualTo(2);
	}

	@Test
	void aStaleVersionAnswers412AndAMissingOneAnswers428() {
		String catalog = catalog("Versions " + suffix(), "instance", this.kurt);
		MvcTestResult stale = update(catalog, "\"2\"", "New " + suffix(), "", this.kurt);
		assertThat(stale).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(body(stale).path("currentVersion").asInt()).isOne();
		assertThat(update(catalog, null, "New " + suffix(), "", this.kurt)).hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		assertThat(version(catalog)).isOne();
	}

	@Test
	void aReaderMayNotChangeAnInstanceCatalogButItsOwnPersonalOne() {
		String instance = catalog("Shared " + suffix(), "instance", this.kurt);
		assertThat(update(instance, "\"1\"", "Other " + suffix(), "", this.franz)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(version(instance)).isOne();
		String own = catalog("Own " + suffix(), "personal", this.franz);
		assertThat(update(own, "\"1\"", "Own renamed " + suffix(), "x", this.franz)).hasStatus(HttpStatus.OK);
		// the personal catalog of another person: 403 without catalog:manage, 404 with it
		String foreign = catalog("Foreign " + suffix(), "personal", this.franz);
		assertThat(update(foreign, "\"1\"", "x " + suffix(), "", this.kurt)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(update(UUID.randomUUID().toString(), "\"1\"", "x " + suffix(), "", this.kurt))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(update(UUID.randomUUID().toString(), "\"1\"", "x", "", this.franz)).hasStatus(HttpStatus.FORBIDDEN);
	}

	@ParameterizedTest
	@CsvSource({ "name,1,200", "name,255,200", "name,256,422", "description,0,200", "description,1000,200",
			"description,1001,422" })
	void nameAndDescriptionLimits(String field, int length, int expected) {
		String catalog = catalog("Limits " + suffix(), "instance", this.kurt);
		String value = "a".repeat(length);
		String name = "name".equals(field) ? value : "Limits " + suffix();
		String description = "description".equals(field) ? value : "";
		MvcTestResult result = update(catalog, "\"1\"", name, description, this.kurt);
		assertThat(result.getResponse().getStatus()).isEqualTo(expected);
		if (expected == 422) {
			assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo(field);
			assertThat(version(catalog)).isOne();
		}
	}

	@Test
	void anEmptyOrBlankNameAnswers422NamingTheName() {
		String catalog = catalog("Blank " + suffix(), "instance", this.kurt);
		for (String name : new String[] { "", "   " }) {
			MvcTestResult result = update(catalog, "\"1\"", name, "", this.kurt);
			assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
			assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("name");
		}
		assertThat(version(catalog)).isOne();
	}

	// US-184 AC7: a personal catalog becomes shared

	@Test
	void thePersonalCatalogOfAHolderOfCatalogManageBecomesShared() {
		String name = "Shared later " + suffix();
		String catalog = catalog(name, "personal", this.kurt);
		assertThat(read(catalog, this.franz)).hasStatus(HttpStatus.NOT_FOUND);
		JsonNode shared = ok(update(catalog, "\"1\"", name, "", "instance", this.kurt));
		assertThat(shared.path("scope").asString()).isEqualTo("instance");
		assertThat(shared.path("version").asInt()).isEqualTo(2);
		assertThat(read(catalog, this.franz)).hasStatus(HttpStatus.OK);
		assertThat(this.jdbc.queryForObject("SELECT details::text FROM audit.events WHERE event_type = 'catalog.updated' "
				+ "AND target_id = ?", String.class, catalog)).contains("\"scope\": \"instance\"", "[\"scope\"]");
	}

	@Test
	void withoutCatalogManageAPersonalCatalogStaysPersonal() {
		String name = "Stays personal " + suffix();
		String catalog = catalog(name, "personal", this.franz);
		assertThat(update(catalog, "\"1\"", name, "", "instance", this.franz)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(version(catalog)).isOne();
		assertThat(read(catalog, this.kurt)).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void aSharedCatalogDoesNotBecomePersonal() {
		String name = "Stays shared " + suffix();
		String catalog = catalog(name, "instance", this.kurt);
		MvcTestResult result = update(catalog, "\"1\"", name, "", "personal", this.kurt);
		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("scope");
		assertThat(version(catalog)).isOne();
	}

	// helpers

	private MvcTestResult read(String catalog, TestSession session) {
		return this.mvc.get()
			.uri(CATALOGS + "/" + catalog)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	private MvcTestResult update(String catalog, String ifMatch, String name, String description, TestSession session) {
		String scope = this.jdbc.queryForList("SELECT scope FROM catalogs WHERE id = ?::uuid", String.class, catalog)
			.stream()
			.findFirst()
			.orElse("instance");
		return update(catalog, ifMatch, name, description, scope, session);
	}

	private MvcTestResult update(String catalog, String ifMatch, String name, String description, String scope,
			TestSession session) {
		ObjectNode body = JsonMapper.shared()
			.createObjectNode()
			.put("name", name)
			.put("description", description)
			.put("scope", scope);
		var request = this.mvc.method(HttpMethod.PUT)
			.uri(CATALOGS + "/" + catalog)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json")
			.content(body.toString());
		if (ifMatch != null) {
			request = request.header("If-Match", ifMatch);
		}
		return request.exchange();
	}

	private String catalog(String name, String scope, TestSession session) {
		MvcTestResult created = this.mvc.post()
			.uri(CATALOGS)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json")
			.content(JsonMapper.shared()
				.createObjectNode()
				.put("name", name)
				.put("primaryMetatypeId", this.type.toString())
				.put("scope", scope)
				.toString())
			.exchange();
		assertThat(created).hasStatus(HttpStatus.CREATED);
		return body(created).path("id").asString();
	}

	private int version(String catalog) {
		return this.jdbc.queryForObject("SELECT version FROM catalogs WHERE id = ?::uuid", Integer.class, catalog);
	}

	private int events(String catalog) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'catalog.updated' AND target_id = ?",
				Integer.class, catalog);
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private static JsonNode body(MvcTestResult result) {
		try {
			return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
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
			return Files.createTempDirectory("oea-catalog-update").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
