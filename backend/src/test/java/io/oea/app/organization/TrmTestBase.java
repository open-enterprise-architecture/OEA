package io.oea.app.organization;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * The common setup of the integration tests of the TRM categories (us-115-trm-categories): the continuum and the TOGAF
 * package imported, the principals and the fixtures. Each subclass has the own database that the static parts below
 * provide through {@link #database(String)}.
 */
abstract class TrmTestBase {

	@Autowired
	protected MockMvcTester mvc;

	@Autowired
	protected JdbcTemplate jdbc;

	@Autowired
	protected Sessions sessions;

	@Autowired
	protected SystemAdminAccountRepository accounts;

	protected Api api;

	protected ContinuumFixture fixture;

	protected TrmFixture trm;

	protected TestSession admin;

	protected TestSession anna;

	protected TestSession viewer;

	/** a writer without the permissions to delete and to assign a scope */
	protected TestSession writer;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.anna = principals.personWithIdpRole("enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.writer = principals.personWithIdpRole("integration-writer");
		this.fixture = new ContinuumFixture(this.api, this.jdbc, this.admin, this.anna);
		this.fixture.importPackages();
		this.trm = new TrmFixture(this.api, this.jdbc, this.fixture, this.anna);
	}

	/** An own migrated database for the test class. */
	static OeaDatabase database() {
		return OeaDatabases.freshMigrated();
	}

	static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-trm").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	static void register(org.springframework.test.context.DynamicPropertyRegistry registry, OeaDatabase postgres,
			String tokenFile) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> tokenFile);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

}
