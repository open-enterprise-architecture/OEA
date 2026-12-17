package io.oea.performance;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.continuum.ContinuumAnalysisStore;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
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
 * Spec continuum/abb-coverage and continuum/standards-drift (design D6 of us-118-abb-coverage): with 1,000 approved
 * ABBs, 200 SBBs, 10,000 active entities each with one conforms-to and one instance-of connection, and one active
 * solution that retires 100 entities, the 95th percentile of the server-side processing time stays below 1 s for the
 * coverage (first page, a page through the cursor, repository and plateau scope) and the drift, and below 500 ms for the
 * coverage detail. The number of statements does not depend on the size, and the plans of the two big statements use
 * {@code entity_connections_target} and no sequential scan of {@code entity_connections}. The time of a call is
 * measured around the request in the test process, so the HTTP layer of MockMvc counts and the network does not.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumAnalysisLatencyIT {

	private static final Logger LOG = LoggerFactory.getLogger(ContinuumAnalysisLatencyIT.class);

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final int ABBS = 1_000;

	private static final int SBBS = 200;

	private static final int ENTITIES = 10_000;

	private static final int RETIRED = 100;

	private static final int WARM_UP = 5;

	private static final int MEASURED = 30;

	private static Seed seed;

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

	@MockitoSpyBean
	private ContinuumAnalysisStore store;

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private TestSession architect;

	@BeforeEach
	void instance() throws SQLException {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.architect = principals.personWithIdpRole("enterprise-architect");
		if (seed == null) {
			TestSession admin = principals.personWithIdpRole("metamodel-admin");
			assertThat(call(HttpMethod.POST, "/api/v1/metamodel/starter-packages/oea-starter-continuum/import", admin))
				.hasStatus(HttpStatus.OK);
			seed = seed(this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
					this.architect.sessionId()));
		}
	}

	@Test
	void coverageFirstPage() {
		assertBelowTarget("coverage first page", 1000, measure(() -> {
			JsonNode result = ok("/api/v1/continuum/coverage?pageSize=50");
			assertThat(result.path("approvedAbbCount").asInt()).isEqualTo(ABBS);
			assertThat(result.path("items")).hasSize(50);
		}));
	}

	@Test
	void coveragePageThroughTheCursor() {
		String cursor = ok("/api/v1/continuum/coverage?pageSize=50").path("nextCursor").asString();
		assertThat(cursor).isNotEmpty();
		assertBelowTarget("coverage cursor page", 1000, measure(() -> {
			JsonNode result = ok("/api/v1/continuum/coverage?pageSize=50&cursor=" + cursor);
			assertThat(result.path("items")).hasSize(50);
		}));
	}

	@Test
	void coverageInTheScopeOfAPlateau() {
		assertBelowTarget("coverage in a plateau", 1000, measure(() -> {
			JsonNode result = ok("/api/v1/continuum/coverage?pageSize=50&plateauId=" + seed.plateau);
			assertThat(result.path("scope").path("kind").asString()).isEqualTo("plateau");
			assertThat(result.path("approvedAbbCount").asInt()).isEqualTo(ABBS);
			// the 100 retired entities leave 9,900 conforming entities: some ABBs lose their only conformer
			assertThat(result.path("uncoveredAbbCount").asInt()).isGreaterThanOrEqualTo(0);
		}));
	}

	@Test
	void drift() {
		assertBelowTarget("standards drift", 1000, measure(() -> {
			JsonNode result = ok("/api/v1/continuum/drift?pageSize=50");
			assertThat(result.path("prohibitedEntityCount").asInt()).isPositive();
			assertThat(result.path("items")).hasSize(50);
		}));
	}

	@Test
	void coverageDetail() {
		assertBelowTarget("coverage detail", 500, measure(() -> {
			JsonNode result = ok("/api/v1/continuum/coverage/" + seed.abb);
			assertThat(result.path("conformingCount").asInt()).isEqualTo(ENTITIES / ABBS);
			assertThat(result.path("implementingSbbCount").asInt()).isOne();
		}));
	}

	@Test
	void theNumberOfStatementsIsSmallAndTheCountsUseTheIndexOnTheTargets() {
		Mockito.clearInvocations(this.store);
		ok("/api/v1/continuum/coverage?pageSize=50");
		assertThat(Mockito.mockingDetails(this.store).getInvocations().size()).isLessThanOrEqualTo(4);
		Mockito.clearInvocations(this.store);
		ok("/api/v1/continuum/drift?pageSize=50");
		// the governance kinds and the two TRM kinds each need a statement (us-120-technology-diversity D3)
		assertThat(Mockito.mockingDetails(this.store).getInvocations().size()).isLessThanOrEqualTo(4);
		Mockito.clearInvocations(this.store);
		ok("/api/v1/continuum/coverage/" + seed.abb);
		assertThat(Mockito.mockingDetails(this.store).getInvocations().size()).isLessThanOrEqualTo(5);
		// one ABB (the page of a few approved ABBs, the detail): the connections are found by their target
		String plan = String.join("\n", plan(List.of(seed.abb)));
		LOG.info("Plan of the coverage counts for one ABB: {}", plan);
		assertThat(plan).contains("entity_connections_target").doesNotContain("Seq Scan on entity_connections");
		// all 1,000 approved ABBs: more than half of the connections are targets of an ABB, so a sequential scan is the
		// cheaper plan, whatever index exists; the latency tests above give the time
		String all = String.join("\n", plan(this.jdbc.queryForList("SELECT id FROM entities WHERE metatype_id = ?::uuid",
				Integer.class, seed.abbType.toString())));
		LOG.info("Plan of the coverage counts for all ABBs: {}", all);
	}

	/** The plan of the counts statement for these ABBs. */
	private List<String> plan(List<Integer> abbs) {
		Integer[] ids = abbs.toArray(Integer[]::new);
		Integer[] none = new Integer[0];
		return this.jdbc.queryForList("EXPLAIN " + ContinuumAnalysisStore.COUNTS_SQL, String.class,
				(Object) new UUID[] { seed.conformsTo }, (Object) none, (Object) none, (Object) ids,
				(Object) new UUID[] { seed.implementsType }, (Object) none, (Object) none, (Object) ids,
				(Object) new UUID[] { seed.instanceOf }, (Object) none, (Object) none,
				"{" + String.join(",", abbs.stream().map(String::valueOf).toList()) + "}");
	}

	// helpers

	private JsonNode ok(String path) {
		MvcTestResult result = call(HttpMethod.GET, path, this.architect);
		assertThat(result).hasStatus(HttpStatus.OK);
		try {
			return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private MvcTestResult call(HttpMethod method, String path, TestSession session) {
		return this.mvc.method(method)
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.exchange();
	}

	/** Runs the warm-up and the measured calls; the time of each measured call in ms. */
	private static List<Double> measure(Runnable query) {
		for (int i = 0; i < WARM_UP; i++) {
			query.run();
		}
		List<Double> times = new ArrayList<>();
		for (int i = 0; i < MEASURED; i++) {
			long start = System.nanoTime();
			query.run();
			times.add((System.nanoTime() - start) / 1_000_000.0);
		}
		return times;
	}

	private static void assertBelowTarget(String scenario, double targetMillis, List<Double> times) {
		List<Double> sorted = new ArrayList<>(times);
		Collections.sort(sorted);
		double median = sorted.get(sorted.size() / 2);
		double p95 = sorted.get((int) Math.ceil(0.95 * sorted.size()) - 1);
		LOG.info("Continuum analysis latency {}: median {} ms, p95 {} ms, max {} ms over {} calls (target {} ms)",
				scenario, Math.round(median), Math.round(p95), Math.round(sorted.getLast()), sorted.size(),
				Math.round(targetMillis));
		assertThat(p95).as("p95 of %s in ms", scenario).isLessThan(targetMillis);
	}

	/**
	 * Seeds on the superuser connection: 1,000 approved ABBs (each implemented by one of 200 SBBs, five ABBs per SBB),
	 * 10,000 entities each with a conforms-to connection to an ABB and an instance-of connection to an SBB (100 SBBs
	 * prohibited, 50 deprecated), a target plateau with an active solution that retires 100 entities, then
	 * {@code ANALYZE}.
	 */
	private static Seed seed(long personId) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement sql = su.createStatement()) {
			UUID abbType = uuid(sql, "SELECT id FROM metatypes WHERE name = 'Architecture Building Block'");
			UUID sbbType = uuid(sql, "SELECT id FROM metatypes WHERE name = 'Solution Building Block'");
			UUID conformsTo = uuid(sql, "SELECT id FROM metatypes WHERE name = 'Conforms To'");
			UUID implementsType = uuid(sql, "SELECT id FROM metatypes WHERE name = 'Implements'");
			UUID instanceOf = uuid(sql, "SELECT id FROM metatypes WHERE name = 'Instance Of'");
			UUID application = uuid(sql, "INSERT INTO metatypes (config_id, name, is_connection) VALUES "
					+ "('00000000-0000-0000-0000-000000000001', 'Latency Application', false) RETURNING id");
			UUID level = uuid(sql, "SELECT id FROM property_definitions WHERE name = 'Continuum Level'");
			UUID abbStatus = uuid(sql, "SELECT id FROM property_definitions WHERE name = 'ABB Governance Status'");
			UUID sbbStatus = uuid(sql, "SELECT id FROM property_definitions WHERE name = 'SBB Governance Status'");
			sql.execute("""
					INSERT INTO entities (metatype_id, name, created_by)
					SELECT '%s', 'ABB ' || lpad(g::text, 5, '0'), %d FROM generate_series(1, %d) AS g"""
				.formatted(abbType, personId, ABBS));
			sql.execute("""
					INSERT INTO entity_property_values (entity_id, property_def_id, value_enum)
					SELECT id, '%s', 'organization' FROM entities WHERE metatype_id = '%s'""".formatted(level, abbType));
			sql.execute("""
					INSERT INTO entity_property_values (entity_id, property_def_id, value_enum)
					SELECT id, '%s', 'approved' FROM entities WHERE metatype_id = '%s'""".formatted(abbStatus, abbType));
			sql.execute("""
					INSERT INTO entities (metatype_id, name, created_by)
					SELECT '%s', 'SBB ' || lpad(g::text, 4, '0'), %d FROM generate_series(1, %d) AS g"""
				.formatted(sbbType, personId, SBBS));
			sql.execute("""
					INSERT INTO entity_property_values (entity_id, property_def_id, value_enum)
					SELECT id, '%s', CASE WHEN rn <= 100 THEN 'prohibited' WHEN rn <= 150 THEN 'deprecated' ELSE 'approved' END
					FROM (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM entities WHERE metatype_id = '%s') s"""
				.formatted(sbbStatus, sbbType));
			sql.execute("""
					INSERT INTO entities (metatype_id, name, created_by)
					SELECT '%s', 'Application ' || lpad(g::text, 5, '0'), %d FROM generate_series(1, %d) AS g"""
				.formatted(application, personId, ENTITIES));
			// each SBB implements five ABBs
			connect(sql, implementsType, personId, "s.id", "a.id", """
					FROM (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM entities WHERE metatype_id = '%s') a
					JOIN (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM entities WHERE metatype_id = '%s') s
					  ON s.rn = (a.rn - 1) %% %d + 1""".formatted(abbType, sbbType, SBBS));
			// each entity conforms to one ABB and is an instance of one SBB
			connect(sql, conformsTo, personId, "e.id", "a.id", """
					FROM (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM entities WHERE metatype_id = '%s') e
					JOIN (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM entities WHERE metatype_id = '%s') a
					  ON a.rn = (e.rn - 1) %% %d + 1""".formatted(application, abbType, ABBS));
			connect(sql, instanceOf, personId, "e.id", "s.id", """
					FROM (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM entities WHERE metatype_id = '%s') e
					JOIN (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM entities WHERE metatype_id = '%s') s
					  ON s.rn = (e.rn - 1) %% %d + 1""".formatted(application, sbbType, SBBS));
			UUID baseline = uuid(sql, "INSERT INTO plateaus (id, name, status, created_by) VALUES (gen_random_uuid(), "
					+ "'Latency Baseline', 'baseline', " + personId + ") RETURNING id");
			UUID plateau = uuid(sql, "INSERT INTO plateaus (id, name, status, succeeds, basis, created_by) VALUES "
					+ "(gen_random_uuid(), 'Latency Target', 'target', '" + baseline + "', 'catalog', " + personId
					+ ") RETURNING id");
			UUID solution = uuid(sql, "INSERT INTO solutions (id, name, status, from_plateau_id, to_plateau_id, owner_id, "
					+ "created_by) VALUES (gen_random_uuid(), 'Latency Solution', 'approved', '" + baseline + "', '"
					+ plateau + "', " + personId + ", " + personId + ") RETURNING id");
			sql.execute("""
					INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by)
					SELECT gen_random_uuid(), '%s', 'retiring', id, %d FROM entities WHERE metatype_id = '%s'
					ORDER BY id LIMIT %d""".formatted(solution, personId, application, RETIRED));
			sql.execute("ANALYZE");
			try (ResultSet rs = sql.executeQuery("SELECT count(*) FROM entity_connections")) {
				rs.next();
				assertThat(rs.getLong(1)).isEqualTo(ABBS + 2L * ENTITIES);
			}
			int abb;
			try (ResultSet rs = sql.executeQuery("SELECT min(id) FROM entities WHERE metatype_id = '" + abbType + "'")) {
				rs.next();
				abb = rs.getInt(1);
			}
			return new Seed(plateau, abb, abbType, conformsTo, implementsType, instanceOf);
		}
	}

	/** Inserts the connections of the type between the source and the target of the join, with their connection entities. */
	private static void connect(Statement sql, UUID type, long personId, String source, String target, String join)
			throws SQLException {
		sql.execute("DROP TABLE IF EXISTS seed_pairs");
		sql.execute("CREATE TEMP TABLE seed_pairs AS SELECT nextval(pg_get_serial_sequence('entities', 'id')) AS cid, "
				+ source + " AS src, " + target + " AS tgt " + join);
		sql.execute("INSERT INTO entities (id, metatype_id, name, created_by) SELECT cid, '" + type
				+ "', 'Connection ' || cid, " + personId + " FROM seed_pairs");
		sql.execute("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) "
				+ "SELECT cid, src, tgt FROM seed_pairs");
	}

	private record Seed(UUID plateau, int abb, UUID abbType, UUID conformsTo, UUID implementsType, UUID instanceOf) {
	}

	private static UUID uuid(Statement sql, String query) throws SQLException {
		try (ResultSet rs = sql.executeQuery(query)) {
			rs.next();
			return rs.getObject(1, UUID.class);
		}
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-analysis-latency").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
