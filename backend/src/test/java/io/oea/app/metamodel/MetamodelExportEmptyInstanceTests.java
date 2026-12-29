package io.oea.app.metamodel;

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
import java.util.List;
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
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Spec metamodel/metamodel-export "Own content only" / "No own content": an instance without own content and without
 * packages exports a valid file with empty lists (us-078-metamodel-export). Own database, no import.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MetamodelExportEmptyInstanceTests {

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

	private TestSession admin;

	@BeforeEach
	void instance() {
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
		this.admin = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("metamodel-admin");
	}

	@Test
	void anInstanceWithoutOwnContentAndWithoutPackagesExportsAValidFileWithEmptyLists() {
		JsonNode file = export("content=organization");

		for (String list : List.of("packages", "architectureLayers", "propertyCategories", "propertyDefinitions",
				"metatypes", "viewpoints", "packageAdditions", "documentCollections")) {
			assertThat(file.path(list).isArray()).as(list).isTrue();
			assertThat(file.path(list)).as(list).isEmpty();
		}
		assertThat(file.path("organizationI18nBundles").isObject()).isTrue();
		assertThat(file.path("organizationI18nBundles")).isEmpty();
		assertThat(file.path("organizationModel")).isEmpty();
		assertThat(file.path("lineageModel")).isEmpty();
		assertThat(file.path("continuumModel")).isEmpty();
		assertThat(file.has("i18nBundles")).isFalse();
		assertThat(file.path("content").asString()).isEqualTo("organization");
	}

	@Test
	void theWholeMetamodelOfSuchAnInstanceHoldsOnlyTheBuiltInTypes() {
		JsonNode file = export("");

		assertThat(file.path("packages")).isEmpty();
		assertThat(file.path("metatypes")).isNotEmpty();
		assertThat(file.path("metatypes")).extracting((type) -> type.path("scope").asString()).containsOnly("built-in");
		assertThat(file.path("metatypes")).extracting((type) -> type.path("name").asString())
			.contains("Structuring aid");
		assertThat(file.path("i18nBundles").isObject()).isTrue();
	}

	private JsonNode export(String query) {
		MvcTestResult result = this.mvc.get()
			.uri(java.net.URI.create("/api/v1/metamodel/export" + (query.isEmpty() ? "" : "?" + query)))
			.cookie(new Cookie(SessionCookie.NAME, this.admin.token()))
			.exchange();
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		return YAMLMapper.shared().readTree(result.getResponse().getContentAsByteArray());
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-metamodel-export-empty").toString();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
