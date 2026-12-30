package io.oea.app.catalog;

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
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec catalog/catalog-export, requirement "Export button" (change us-181-catalog-csv-export, design D7): for an
 * allowed origin the response of an export exposes the file name and the cut, which are no CORS-safelisted headers.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CatalogExportCorsTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
		registry.add("oea.security.cors.allowed-origins", () -> "https://app.example.org");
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

	@Test
	void anAllowedOriginReadsTheFileNameAndTheCut() {
		TestSession architect = new TestPrincipals(this.sessions, this.accounts, this.jdbc)
			.personWithIdpRole("enterprise-architect");
		UUID type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, "Cors Type " + UUID.randomUUID().toString().substring(0, 8));
		MvcTestResult created = this.mvc.post()
			.uri("/api/v1/catalogs")
			.cookie(new Cookie(SessionCookie.NAME, architect.token()))
			.header("Origin", "https://app.example.org")
			.header(io.oea.config.security.CsrfOriginFilter.HEADER, architect.csrfToken())
			.contentType("application/json")
			.content(JsonMapper.shared()
				.createObjectNode()
				.put("name", "Catalog " + UUID.randomUUID())
				.put("primaryMetatypeId", type.toString())
				.put("scope", "instance")
				.toString())
			.exchange();
		assertThat(created).hasStatus(HttpStatus.CREATED);
		String catalog = JsonMapper.shared().readTree(created.getResponse().getContentAsByteArray()).path("id").asString();

		MvcTestResult allowed = export(catalog, architect, "https://app.example.org");
		MvcTestResult foreign = export(catalog, architect, "https://evil.example.org");

		assertThat(allowed).hasStatus(HttpStatus.OK);
		assertThat(allowed.getResponse().getHeader("Access-Control-Allow-Origin")).isEqualTo("https://app.example.org");
		assertThat(allowed.getResponse().getHeader("Access-Control-Expose-Headers")).contains("Content-Disposition",
				"X-OEA-Truncated");
		assertThat(foreign.getResponse().getHeader("Access-Control-Expose-Headers")).isNull();
		assertThat(foreign.getResponse().getHeader("Access-Control-Allow-Origin")).isNull();
	}

	private MvcTestResult export(String catalog, TestSession session, String origin) {
		return this.mvc.get()
			.uri("/api/v1/catalogs/" + catalog + "/export")
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header("Origin", origin)
			.exchange();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-catalog-export-cors").toString();
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

}
