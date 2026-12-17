package io.oea.app.access;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.nio.file.Path;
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

/**
 * The second factor of the setup phase (ADR-042) keeps its answer while four-eyes approval is on (design D2 of
 * us-150-four-eyes-approval): the check runs before a request is stored. The setup phase cannot be reopened, so the
 * test has an own database that never ended it.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApprovalSetupPhaseTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) throws Exception {
		Path tokenFile = Files.createTempDirectory("oea-approval-setup").resolve("setup-token");
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", tokenFile::toString);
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
	void privilegedAssignmentInTheSetupPhaseNeedsASecondFactor() {
		this.jdbc.update("INSERT INTO system_settings (id, instance_slug, privileged_assignment_approval) "
				+ "VALUES (1, 'acme-corp', true)");
		ApprovalFixture fixture = new ApprovalFixture(this.mvc, this.jdbc, new TestPrincipals(this.sessions, this.accounts, this.jdbc));
		TestSession admin = fixture.principals.systemAdmin();
		long erika = fixture.personId(fixture.person());
		MvcTestResult result = fixture.assign(admin, erika, "{\"roleId\":\"system-admin\"}");
		assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(ApprovalFixture.body(result).path("type").asString()).isEqualTo("urn:oea:problem:second-factor-required");
		assertThat(fixture.count("SELECT count(*) FROM approval_requests")).isZero();
		assertThat(fixture.count("SELECT count(*) FROM role_assignments WHERE person_id = " + erika)).isZero();
	}

}
