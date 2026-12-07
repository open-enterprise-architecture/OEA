package io.oea.app.solution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;

import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.config.security.SessionCookie;
import io.oea.core.catalog.ScopeStore;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.util.Collection;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The number of scope queries of a diff page and the delta list (design D3 of
 * sec-scope-lookup-batch, issue #263 T-2): a caller with an account link and two
 * connection-scoped properties of different scoping types.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ScopeLookupBatchTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final int ENTITIES = 50;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> tempDirectory() + "/setup-token");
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

	@MockitoSpyBean
	private ScopeStore scopes;

	@MockitoSpyBean
	private PropertyAccess access;

	private TestSession michael;

	private long michaelId;

	private UUID application;

	private UUID salary;

	private UUID grade;

	private String catalogSolution;

	private String basisSolution;

	@BeforeEach
	void instance() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.michael = principals.personWithIdpRole("solution-architect");
		this.michaelId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.michael.sessionId());
		// the properties of an earlier test must not add scoping types to this one
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public', scoping_connection_type_id = NULL");
		this.application = metatype("Application", false);
		UUID assignment = metatype("Domain Assignment", true);
		UUID staffing = metatype("Staffing", true);
		this.salary = property("Salary Band", assignment);
		this.grade = property("Grade", staffing);
		UUID actor = metatype("Actor", false);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ?", actor);
		int self = entity(actor, "Michael");
		this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", self, this.michaelId);
		this.jdbc.update("""
				INSERT INTO plateaus (id, name, status, created_by) VALUES (gen_random_uuid(), 'Baseline', 'baseline', ?)
				ON CONFLICT DO NOTHING""", this.michaelId);
		String baseline = this.jdbc.queryForObject("SELECT id::text FROM plateaus WHERE status = 'baseline'",
				String.class);
		String target2027 = plateau("Target 2027", "target", baseline, "catalog");
		String target2028 = plateau("Target 2028", "target", target2027, "predecessor");
		this.catalogSolution = solution("Catalog", null, null);
		this.basisSolution = solution("Basis", target2027, target2028);
		for (int i = 0; i < ENTITIES; i++) {
			int element = entity(this.application, "Element " + i);
			// the first half in the scope of "Salary Band", the second half of "Grade"; some in neither
			if (i < ENTITIES / 2) {
				connect(assignment, element, self);
			}
			else if (i < ENTITIES - 5) {
				connect(staffing, self, element);
			}
			for (UUID property : new UUID[] { this.salary, this.grade }) {
				this.jdbc.update(
						"INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, 'v')",
						element, property);
			}
			for (String solution : new String[] { this.catalogSolution, this.basisSolution }) {
				String delta = this.jdbc.queryForObject("""
						INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by)
						VALUES (gen_random_uuid(), ?::uuid, 'modified', ?, ?) RETURNING id::text""", String.class,
						solution, element, this.michaelId);
				for (UUID property : new UUID[] { this.salary, this.grade }) {
					this.jdbc.update("""
							INSERT INTO entity_delta_property_values (id, delta_id, property_def_id, after_value_text, before_value_text)
							VALUES (gen_random_uuid(), ?::uuid, ?, 'w', 'v')""", delta, property);
				}
			}
		}
		clearInvocations(this.scopes, this.access);
	}

	@Test
	void diffPageInTheCatalogBranch() {
		JsonNode diff = get("/api/v1/solutions/" + this.catalogSolution + "/diff?pageSize=" + ENTITIES);
		assertThat(diff.path("entries")).hasSize(ENTITIES);
		assertBatched(2);
		redactionUnchanged(diff.path("entries"));
	}

	@Test
	void diffPageInTheBaselineBranch() {
		JsonNode diff = get("/api/v1/solutions/" + this.basisSolution + "/diff?pageSize=" + ENTITIES);
		assertThat(diff.path("entries")).hasSize(ENTITIES);
		assertBatched(2);
		org.mockito.Mockito.verify(this.access, org.mockito.Mockito.times(1)).of(any(OeaPrincipal.class));
		redactionUnchanged(diff.path("entries"));
	}

	@Test
	void deltaList() {
		JsonNode page = get("/api/v1/solutions/" + this.catalogSolution + "/deltas?pageSize=" + ENTITIES);
		assertThat(page.path("items")).hasSize(ENTITIES);
		assertBatched(2);
	}

	/** Every entity is in the scope of at most one of the two types: a changed property is redacted iff outside. */
	private void redactionUnchanged(JsonNode entries) {
		int redacted = 0;
		int shown = 0;
		for (JsonNode entry : entries) {
			for (JsonNode field : entry.path("fields")) {
				if (this.salary.toString().equals(field.path("propertyDefId").asString())
						|| this.grade.toString().equals(field.path("propertyDefId").asString())) {
					if (field.path("redacted").asBoolean()) {
						redacted++;
					}
					else {
						shown++;
					}
				}
			}
		}
		// 25 entities in "Salary Band", 20 in "Grade", 5 in neither: 45 shown and 55 redacted of 100 values
		assertThat(shown).isEqualTo(ENTITIES - 5);
		assertThat(redacted).isEqualTo(2 * ENTITIES - (ENTITIES - 5));
	}

	private void assertBatched(int batched) {
		long single = mockingDetails(this.scopes).getInvocations()
			.stream()
			.filter((call) -> call.getMethod().getName().equals("inScope") && call.getArguments().length == 3
					&& call.getArgument(2) instanceof Integer)
			.count();
		long many = mockingDetails(this.scopes).getInvocations()
			.stream()
			.filter((call) -> call.getMethod().getName().equals("inScope") && call.getArguments().length == 3
					&& call.getArgument(2) instanceof Collection)
			.count();
		assertThat(single).as("single-entity scope queries").isZero();
		assertThat(many).as("batched scope queries").isEqualTo(batched);
	}

	private JsonNode get(String uri) {
		MvcTestResult result = this.mvc.get()
			.uri(uri)
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.exchange();
		assertThat(result).hasStatus(HttpStatus.OK);
		try {
			return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private UUID metatype(String name, boolean connection) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, ?) RETURNING id""", UUID.class,
				name + " " + suffix(), connection);
	}

	private UUID property(String name, UUID scopingType) {
		UUID property = this.jdbc.queryForObject("""
				INSERT INTO property_definitions
				    (name, sql_column_name, data_type, visibility_mode, scoping_connection_type_id)
				VALUES (?, ?, 'string', 'connection-scoped', ?) RETURNING id""", UUID.class, name + " " + suffix(),
				"p_" + suffix() + suffix(), scopingType);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization')""", this.application, property);
		return property;
	}

	private int entity(UUID type, String name) {
		return this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id", Integer.class, type,
				name, this.michaelId);
	}

	private void connect(UUID type, int source, int target) {
		int id = entity(type, "Connection " + suffix());
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
	}

	private String plateau(String name, String status, String succeeds, String basis) {
		return this.jdbc.queryForObject("""
				INSERT INTO plateaus (id, name, status, succeeds, basis, created_by)
				VALUES (gen_random_uuid(), ?, ?, ?::uuid, ?, ?) RETURNING id::text""", String.class, name + " " + suffix(),
				status, succeeds, basis, this.michaelId);
	}

	private String solution(String name, String from, String to) {
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by, from_plateau_id, to_plateau_id)
				VALUES (gen_random_uuid(), ?, ?, ?, ?::uuid, ?::uuid) RETURNING id::text""", String.class,
				name + " " + suffix(), this.michaelId, this.michaelId, from, to);
	}

	private static String suffix() {
		return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-scope-lookup").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
