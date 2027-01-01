package io.oea.config.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Spec platform/request-limits: Rate limit of batch writes (REQ-186, issue #74), default limits. */
@SpringBootTest
@AutoConfigureMockMvc
class BatchRateLimitTests {

	// own database: the IdP providers of the test principals must not reach the shared database
	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", BatchRateLimitTests::tokenFile);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private static String tokenFile() {
		try {
			return Files.createTempDirectory("oea-test").resolve("setup-token").toString();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void eleventhBatchWithinAMinuteIsRejectedWithoutWriting() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession architect = principals.personWithIdpRole("enterprise-architect");
		if (this.jdbc.queryForObject("SELECT count(*) FROM metatypes WHERE name = 'Application Component'", Integer.class) == 0) {
			TestSession metamodelAdmin = principals.personWithIdpRole("metamodel-admin");
			assertThat(this.mvc.post()
				.uri("/api/v1/metamodel/starter-packages/oea-starter-togaf-classic/import")
				.cookie(new Cookie(SessionCookie.NAME, metamodelAdmin.token()))
				.header(CsrfOriginFilter.HEADER, metamodelAdmin.csrfToken())
				.exchange()).hasStatus(HttpStatus.OK);
		}
		UUID component = this.jdbc.queryForObject("SELECT id FROM metatypes WHERE name = 'Application Component'",
				UUID.class);
		String marker = "Rate limited " + UUID.randomUUID();
		for (int i = 1; i <= 10; i++) {
			assertThat(batch(architect, marker + " " + i, component)).hasStatus(HttpStatus.OK);
		}
		MvcTestResult rejected = batch(architect, marker + " 11", component);
		assertThat(rejected).hasStatus(HttpStatus.TOO_MANY_REQUESTS)
			.bodyJson()
			.extractingPath("$.type")
			.isEqualTo("urn:oea:problem:too-many-requests");
		assertThat(rejected.getResponse().getHeader("Retry-After")).isNotBlank();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name = ?", Integer.class,
				marker + " 11")).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name LIKE ?", Integer.class,
				marker + " %")).isEqualTo(10);
		assertThat(this.mvc.get().uri("/api/v1/catalogs").cookie(new Cookie(SessionCookie.NAME, architect.token())))
			.as("other operations stay within the request limit")
			.hasStatus(HttpStatus.OK);
	}

	/**
	 * Security audit 2026-11 T-1 (issue #263; design D2 of s13-issue-fixes): a percent-encoded
	 * batch path counts against the batch limit like the plain one.
	 */
	@Test
	void percentEncodedBatchPathCountsAsBatch() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession architect = principals.personWithIdpRole("enterprise-architect");
		UUID component = component(principals);
		String marker = "Encoded " + UUID.randomUUID();
		for (int i = 1; i <= 10; i++) {
			assertThat(batch(architect, marker + " " + i, component, "/api/v1/entities/b%61tch"))
				.hasStatus(HttpStatus.OK);
		}
		assertThat(batch(architect, marker + " 11", component, "/api/v1/entities/b%61tch"))
			.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(batch(architect, marker + " 12", component, "/api/v1/entities/batch"))
			.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name LIKE ?", Integer.class,
				marker + " %")).isEqualTo(10);
	}

	/** Spec platform/request-limits: Rate limit of conformance exports (us-120-technology-diversity). */
	@Test
	void eleventhExportWithinAMinuteIsRejectedAndAuditedAsThrottledWithoutAnExportEvent() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession reader = principals.personWithIdpRole("viewer");
		int before = exportEvents();
		for (int i = 1; i <= 10; i++) {
			assertThat(export(reader, "/api/v1/continuum/analysis/export?format=csv&section=drift"))
				.as("export " + i)
				.hasStatus(HttpStatus.OK);
		}
		assertThat(exportEvents()).isEqualTo(before + 10);
		MvcTestResult rejected = export(reader, "/api/v1/continuum/analysis/export?format=csv&section=drift");
		assertThat(rejected).hasStatus(HttpStatus.TOO_MANY_REQUESTS)
			.bodyJson()
			.extractingPath("$.type")
			.isEqualTo("urn:oea:problem:too-many-requests");
		assertThat(rejected.getResponse().getHeader("Retry-After")).isNotBlank();
		assertThat(exportEvents()).isEqualTo(before + 10);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events e JOIN sessions s ON s.person_id = e.actor_person_id
				WHERE e.event_type = 'auth.throttled' AND e.details ->> 'limit' = 'analysis-export' AND s.id = ?""",
				Integer.class, reader.sessionId())).isOne();
		assertThat(export(reader, "/api/v1/continuum/drift")).as("other operations stay within the request limit")
			.hasStatus(HttpStatus.OK);
		assertThat(export(reader, "/api/v1/continuum/analysis/export?format=pdf"))
			.as("the percent-encoded and the plain path share the limit")
			.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(export(reader, "/api/v1/continuum/analysis/expo%72t?format=pdf"))
			.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
	}

	private int exportEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'continuum.analysis-exported'",
				Integer.class);
	}

	private MvcTestResult export(TestSession session, String path) {
		return this.mvc.get()
			.uri(java.net.URI.create(path))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	/** the export limits and whether the application starts: 1 is the least, 0 is no limit */
	@ParameterizedTest
	@CsvSource({ "1, 10, 10, true", "10, 10, 10, true", "0, 10, 10, false", "-1, 10, 10, false", "10, 1, 10, true",
			"10, 0, 10, false", "10, -1, 10, false", "10, 10, 1, true", "10, 10, 0, false" })
	void theExportLimitsAreAtLeast1OrTheStartFails(int analysis, int catalog, int personalData, boolean starts) {
		RateLimitConfiguration configuration = new RateLimitConfiguration();
		if (starts) {
			assertThat(configuration.rateLimitFilter(new RateLimiter(java.time.Clock.systemUTC()), null, 600, 10,
					analysis, catalog, personalData))
				.isNotNull();
		}
		else {
			assertThatThrownBy(() -> configuration.rateLimitFilter(new RateLimiter(java.time.Clock.systemUTC()), null,
					600, 10, analysis, catalog, personalData))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("oea.web.rate-limit.analysis-export-per-minute")
				.hasMessageContaining("oea.web.rate-limit.catalog-export-per-minute")
				.hasMessageContaining("oea.web.rate-limit.personal-data-export-per-minute");
		}
	}

	/** Spec platform/request-limits: Rate limit of catalog exports (us-181-catalog-csv-export, task 2.8). */
	@Test
	void eleventhCatalogExportWithinAMinuteIsRejectedAcrossBothOperationsWithoutAnExportEvent() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession reader = principals.personWithIdpRoles("viewer", "portal-reader");
		String catalog = sharedCatalog(principals);
		int before = catalogExportEvents();
		for (int i = 1; i <= 10; i++) {
			String path = (i % 2 == 0) ? "/api/v1/portal/catalogs/" + catalog + "/export"
					: "/api/v1/catalogs/" + catalog + "/export";
			assertThat(export(reader, path)).as("export " + i).hasStatus(HttpStatus.OK);
		}
		assertThat(catalogExportEvents()).isEqualTo(before + 10);
		MvcTestResult rejected = export(reader, "/api/v1/catalogs/" + catalog + "/export");
		assertThat(rejected).hasStatus(HttpStatus.TOO_MANY_REQUESTS)
			.bodyJson()
			.extractingPath("$.type")
			.isEqualTo("urn:oea:problem:too-many-requests");
		assertThat(rejected.getResponse().getHeader("Retry-After")).isNotBlank();
		assertThat(rejected).bodyText().doesNotContain("Name");
		assertThat(catalogExportEvents()).isEqualTo(before + 10);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events e JOIN sessions s ON s.person_id = e.actor_person_id
				WHERE e.event_type = 'auth.throttled' AND e.details ->> 'limit' = 'catalog-export' AND s.id = ?""",
				Integer.class, reader.sessionId())).isOne();
		assertThat(export(reader, "/api/v1/portal/catalogs/" + catalog + "/export"))
			.as("the portal operation shares the limit")
			.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(export(reader, "/api/v1/catalogs/" + catalog + "/expo%72t"))
			.as("the percent-encoded path counts")
			.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(export(reader, "/api/v1/catalogs/" + catalog + "/query"))
			.as("the query and the other reads of the catalog are not counted")
			.hasStatus(HttpStatus.OK);
		assertThat(export(reader, "/api/v1/catalogs/" + catalog)).hasStatus(HttpStatus.OK);
		TestSession other = principals.personWithIdpRoles("viewer");
		assertThat(export(other, "/api/v1/catalogs/" + catalog + "/export")).as("the limit is per principal")
			.hasStatus(HttpStatus.OK);
	}

	private int catalogExportEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'catalog.exported'",
				Integer.class);
	}

	private String sharedCatalog(TestPrincipals principals) {
		TestSession architect = principals.personWithIdpRole("enterprise-architect");
		UUID type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, "Export Type " + UUID.randomUUID().toString().substring(0, 8));
		Long personId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				architect.sessionId());
		this.jdbc.update("INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'CRM System', ?)", type,
				personId);
		MvcTestResult created = this.mvc.post()
			.uri("/api/v1/catalogs")
			.cookie(new Cookie(SessionCookie.NAME, architect.token()))
			.header(CsrfOriginFilter.HEADER, architect.csrfToken())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"name": "Export %s", "primaryMetatypeId": "%s", "scope": "instance"}""".formatted(UUID.randomUUID(),
					type))
			.exchange();
		assertThat(created).hasStatus(HttpStatus.CREATED);
		return tools.jackson.databind.json.JsonMapper.shared().readTree(created.getResponse().getContentAsByteArray())
			.path("id")
			.asString();
	}

	private UUID component(TestPrincipals principals) {
		if (this.jdbc.queryForObject("SELECT count(*) FROM metatypes WHERE name = 'Application Component'", Integer.class) == 0) {
			TestSession metamodelAdmin = principals.personWithIdpRole("metamodel-admin");
			assertThat(this.mvc.post()
				.uri("/api/v1/metamodel/starter-packages/oea-starter-togaf-classic/import")
				.cookie(new Cookie(SessionCookie.NAME, metamodelAdmin.token()))
				.header(CsrfOriginFilter.HEADER, metamodelAdmin.csrfToken())
				.exchange()).hasStatus(HttpStatus.OK);
		}
		return this.jdbc.queryForObject("SELECT id FROM metatypes WHERE name = 'Application Component'", UUID.class);
	}

	private MvcTestResult batch(TestSession session, String name, UUID metatype) {
		return batch(session, name, metatype, "/api/v1/entities/batch");
	}

	private MvcTestResult batch(TestSession session, String name, UUID metatype, String path) {
		return this.mvc.post()
			.uri(java.net.URI.create(path))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"entities": [{"name": "%s", "metatypeId": "%s"}]}""".formatted(name, metatype))
			.exchange();
	}

}
