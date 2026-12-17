package io.oea.app.organization;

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
import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Spec continuum/conformance-export, requirement "Configurable PDF font", scenario "Configured font"
 * (us-120-technology-diversity D5): the operator configures the bold Ubuntu file as regular face and leaves bold
 * unset, so the report embeds that face only. Own database, because the context has its own settings.
 */
@SpringBootTest(properties = { "oea.export.font.regular=src/main/resources/fonts/Ubuntu-B.ttf",
		"oea.web.rate-limit.analysis-export-per-minute=100000" })
@AutoConfigureMockMvc
class ContinuumAnalysisExportFontTests {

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

	@Test
	void theConfiguredFontIsEmbeddedForRegularAndBold() throws IOException {
		TestSession kurt = new TestPrincipals(this.sessions, this.accounts, this.jdbc)
			.personWithIdpRole("enterprise-architect");
		MvcTestResult result = this.mvc.get()
			.uri("/api/v1/continuum/analysis/export?format=pdf")
			.cookie(new Cookie(SessionCookie.NAME, kurt.token()))
			.exchange();
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		Set<String> fonts = ContinuumAnalysisExportTests.fontNames(result.getResponse().getContentAsByteArray());
		assertThat(fonts).isNotEmpty().allMatch((name) -> name.endsWith("Ubuntu-Bold"));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-export-font").toString();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
