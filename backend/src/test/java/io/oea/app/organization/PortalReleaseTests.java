package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The release of the repository for the web portal (us-186-portal-release, portal/portal-release) through the API on an own
 * database: the setting, its effect on the operations of the portal, and the sticky notes. Petra holds only
 * {@code portal-reader}, Kurt reads the client and the portal, Max holds {@code settings:manage}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PortalReleaseTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String SETTING = "/api/v1/admin/settings/portal-release";

	private static final String PORTAL = "/api/v1/portal/";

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

	private Api api;

	private TestSession petra;

	private TestSession kurt;

	private TestSession max;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.petra = principals.personWithIdpRole("portal-reader");
		this.kurt = principals.personWithIdpRole("enterprise-architect");
		this.max = principals.personWithIdpRole("system-admin");
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug) VALUES (1, 'release-test') ON CONFLICT (id) DO NOTHING""");
	}

	@AfterEach
	void reset() {
		this.jdbc.update("""
				UPDATE system_settings SET portal_repository_released = true, portal_notes_released = false,
				    portal_release_version = 1""");
	}

	// Requirement: Release of the repository

	@Test
	void aNewInstanceReleasesTheRepositoryAndNotTheNotes() {
		MvcTestResult result = this.api.get(SETTING, this.max);
		JsonNode body = this.api.ok(result);
		assertThat(body.path("repositoryReleased").asBoolean()).isTrue();
		assertThat(body.path("notesReleased").asBoolean()).isFalse();
		assertThat(Api.etag(result)).isEqualTo("\"1\"");
	}

	@Test
	void aChangeRaisesTheVersionAndIsAuditedWithOldAndNewValues() {
		MvcTestResult result = set(false, true, "\"1\"", this.max);
		JsonNode body = this.api.ok(result);
		assertThat(body.path("repositoryReleased").asBoolean()).isFalse();
		assertThat(body.path("notesReleased").asBoolean()).isTrue();
		assertThat(Api.etag(result)).isEqualTo("\"2\"");
		String details = this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'settings.portal-release-changed'
				ORDER BY id DESC LIMIT 1""", String.class);
		JsonNode audited = tools.jackson.databind.json.JsonMapper.shared().readTree(details);
		assertThat(audited.path("old").path("repositoryReleased").asBoolean()).isTrue();
		assertThat(audited.path("new").path("repositoryReleased").asBoolean(true)).isFalse();
		assertThat(audited.path("new").path("notesReleased").asBoolean()).isTrue();
	}

	@Test
	void aWriteWithoutAChangeKeepsTheVersionAndAuditsNothing() {
		int events = changes();
		assertThat(Api.etag(set(true, false, "\"1\"", this.max))).isEqualTo("\"1\"");
		assertThat(changes()).isEqualTo(events);
	}

	@ParameterizedTest
	@CsvSource(nullValues = "none", value = { "'\"2\"', 412", "none, 428" })
	void aStaleOrMissingVersionChangesNothing(String ifMatch, int status) {
		assertThat(Api.status(set(false, false, ifMatch, this.max))).isEqualTo(status);
		assertThat(this.api.ok(this.api.get(SETTING, this.max)).path("repositoryReleased").asBoolean()).isTrue();
	}

	@Test
	void aBodyWithoutOneOfTheSwitchesIsRejected() {
		assertThat(Api.status(this.api.put(SETTING, Api.object().put("repositoryReleased", false), this.max, "\"1\"")))
			.isEqualTo(400);
		assertThat(this.api.ok(this.api.get(SETTING, this.max)).path("repositoryReleased").asBoolean()).isTrue();
	}

	@Test
	void withoutSettingsManageTheSettingIsNeitherReadNorChanged() {
		for (TestSession session : new TestSession[] { this.petra, this.kurt }) {
			assertThat(Api.status(this.api.get(SETTING, session))).isEqualTo(403);
			assertThat(Api.status(set(false, false, "\"1\"", session))).isEqualTo(403);
		}
		assertThat(this.api.ok(this.api.get(SETTING, this.max)).path("repositoryReleased").asBoolean()).isTrue();
	}

	// Requirement: Portal without the release

	@Test
	void withoutTheReleaseThePortalIsEmptyAndItsObjectsDoNotExistAlsoForAReaderOfTheClient() {
		String type = type();
		int entity = this.api.entity(this.kurt, type, "SAP ERP " + Api.id());
		String catalog = this.api.created(this.api.post("/api/v1/catalogs",
				Api.object().put("name", "Inventory " + Api.id()).put("primaryMetatypeId", type).put("scope", "instance"),
				this.kurt)).path("id").asString();
		String diagram = diagram();
		String[] objects = { "catalogs/" + catalog + "/query", "catalogs/" + catalog + "/entities", "entities/" + entity,
				"entities/" + entity + "/history", "diagrams/" + diagram };
		for (String object : objects) {
			this.api.ok(this.api.get(PORTAL + object, this.petra));
		}
		assertThat(this.api.ok(this.api.get(PORTAL + "catalogs", this.petra))).isNotEmpty();

		this.api.ok(set(false, true, "\"1\"", this.max));
		for (TestSession session : new TestSession[] { this.petra, this.kurt }) {
			for (String object : objects) {
				assertThat(Api.status(this.api.get(PORTAL + object, session))).as(object).isEqualTo(404);
			}
			assertThat(this.api.ok(this.api.get(PORTAL + "catalogs", session))).isEmpty();
			assertThat(this.api.ok(this.api.get(PORTAL + "dashboards", session))).isEmpty();
			assertThat(this.api.ok(this.api.get(PORTAL + "diagrams", session)).path("items")).isEmpty();
			assertThat(this.api.ok(this.api.get(PORTAL + "tree", session)).path("root").isNull()).isTrue();
		}
		// the client is not concerned
		this.api.ok(this.api.get("/api/v1/catalogs/" + catalog, this.kurt));

		this.api.ok(set(true, true, "\"2\"", this.max));
		for (String object : objects) {
			this.api.ok(this.api.get(PORTAL + object, this.petra));
		}
	}

	// Requirement: Release of the sticky notes

	@Test
	void notesArePartOfADiagramOfThePortalOnlyWhileTheyAreReleased() {
		String diagram = diagram();
		this.jdbc.update("""
				INSERT INTO diagram_notes (id, diagram_id, text, x_pt, y_pt, width_pt, height_pt, z_order, created_by,
				    created_at, updated_by, updated_at)
				SELECT gen_random_uuid(), ?::uuid, 'Internal remark', 0, 0, 10, 10, 0, min(id), now(), min(id), now()
				FROM persons""", diagram);
		MvcTestResult hidden = this.api.get(PORTAL + "diagrams/" + diagram, this.petra);
		assertThat(this.api.ok(hidden).path("notes")).isEmpty();
		assertThat(Api.content(hidden)).doesNotContain("Internal remark");
		// the client shows them to Kurt, the portal does not
		assertThat(this.api.ok(this.api.get("/api/v1/views/diagrams/" + diagram, this.kurt)).path("notes")).hasSize(1);
		assertThat(this.api.ok(this.api.get(PORTAL + "diagrams/" + diagram, this.kurt)).path("notes")).isEmpty();

		this.api.ok(set(true, true, "\"1\"", this.max));
		assertThat(this.api.ok(this.api.get(PORTAL + "diagrams/" + diagram, this.petra)).path("notes").get(0).path("text")
			.asString()).isEqualTo("Internal remark");
	}

	// helpers

	private MvcTestResult set(boolean repository, boolean notes, String ifMatch, TestSession session) {
		return this.api.put(SETTING, Api.object().put("repositoryReleased", repository).put("notesReleased", notes),
				session, ifMatch);
	}

	private String type() {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id::text""", String.class, "Release Type " + Api.id());
	}

	private String diagram() {
		return this.jdbc.queryForObject("""
				WITH v AS (INSERT INTO viewpoints (id, name, notation, created_by)
				    VALUES (gen_random_uuid(), ?, 'bpmn2', (SELECT min(id) FROM persons)) RETURNING id, name)
				INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by)
				SELECT v.name, v.id, p.id, p.id FROM v, (SELECT min(id) AS id FROM persons) p
				RETURNING id::text""", String.class, "Release " + Api.id());
	}

	private int changes() {
		return this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'settings.portal-release-changed'", Integer.class);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-portal-release").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
