package io.oea.app.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.dashboard.DashboardTestSupport.Reply;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Spec catalog/catalog-definition "Delete a catalog" and "A dashboard keeps a catalog" (US-184, REQ-239; design D1 to
 * D3 of us-184-delete-catalog) on an own database. Kurt holds {@code catalog:manage} and {@code dashboard:manage},
 * Franz and Michael are viewers, Sandra also holds {@code settings:manage}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CatalogDeletionTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = DashboardTestSupport.tempDirectory("oea-catalog-deletion") + "/setup-token";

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

	@Autowired
	private PlatformTransactionManager transactions;

	private DashboardTestSupport support;

	private TestPrincipals principals;

	private TestSession kurt;

	private TestSession franz;

	private TestSession michael;

	@BeforeEach
	void instance() {
		this.support = new DashboardTestSupport(this.mvc, this.jdbc);
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = this.principals.personWithIdpRole("enterprise-architect");
		this.franz = this.principals.personWithIdpRole("viewer");
		this.michael = this.principals.personWithIdpRole("viewer");
	}

	// AC1, AC2, AC6

	@Test
	void aSharedCatalogIsGoneFromListExplorerTreeAndPortalAndItsEntitiesStay() {
		String name = unique("Outdated");
		String catalog = this.support.catalog(this.kurt, name, "instance");
		this.support.entities("Stays", 2, personId(this.kurt));
		String root = this.support.get("/api/v1/views/explorer", this.kurt).id();
		Reply placed = this.support.call(HttpMethod.POST, "/api/v1/tree-nodes/" + root + "/items", this.kurt,
				"{\"itemType\":\"catalog\",\"referenceId\":\"" + catalog + "\"}", null);
		assertThat(placed.status()).as(placed.raw()).isLessThan(300);
		assertThat(placed.raw()).contains(name);

		Reply deleted = delete(catalog, this.kurt);

		assertThat(deleted.status()).as(deleted.raw()).isEqualTo(204);
		assertThat(read(catalog, this.kurt)).isEqualTo(404);
		assertThat(this.support.get(DashboardTestSupport.CATALOGS, this.kurt).raw()).doesNotContain(catalog);
		assertThat(this.support.get("/api/v1/views/browser/items?category=catalogs", this.kurt).raw()).doesNotContain(catalog);
		assertThat(this.support.get("/api/v1/views/explorer", this.kurt).raw()).doesNotContain(name);
		assertThat(this.support.get("/api/v1/portal/catalogs", this.franz).raw()).doesNotContain(catalog);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE metatype_id = ? AND deleted_at IS NULL",
				Integer.class, this.support.metatype())).isEqualTo(2);
		JsonNode details = details(catalog);
		assertThat(details.path("name").asString()).isEqualTo(name);
		assertThat(details.path("scope").asString()).isEqualTo("instance");
		// gone for good: the name is free again, a second deletion finds nothing
		assertThat(this.support.catalog(this.kurt, name, "instance")).isNotEqualTo(catalog);
		assertThat(delete(catalog, this.kurt).status()).isEqualTo(404);
	}

	@Test
	void thePersonalCatalogIsDeletedByItsCreatorWithoutCatalogManage() {
		String catalog = this.support.catalog(this.franz, unique("Own"), "personal");
		assertThat(delete(catalog, this.franz).status()).isEqualTo(204);
		assertThat(read(catalog, this.franz)).isEqualTo(404);
		assertThat(details(catalog).path("scope").asString()).isEqualTo("personal");
	}

	// AC3

	@Test
	void withoutTheRightNothingIsDeleted() {
		String shared = this.support.catalog(this.kurt, unique("Shared"), "instance");
		assertThat(delete(shared, this.franz).status()).isEqualTo(403);
		String personal = this.support.catalog(this.franz, unique("Private"), "personal");
		for (TestSession other : List.of(this.kurt, this.michael)) {
			assertThat(delete(personal, other).status()).isEqualTo(404);
			assertThat(delete(UUID.randomUUID().toString(), other).status()).isEqualTo(404);
		}
		assertThat(exists(shared)).isTrue();
		assertThat(exists(personal)).isTrue();
		assertThat(this.support.audited("catalog.deleted", shared)).isZero();
	}

	@Test
	void theVersionReadIsNeeded() {
		String catalog = this.support.catalog(this.kurt, unique("Versions"), "instance");
		String path = DashboardTestSupport.CATALOGS + "/" + catalog;
		Reply stale = this.support.call(HttpMethod.DELETE, path, this.kurt, null, "\"2\"");
		assertThat(stale.status()).isEqualTo(412);
		assertThat(stale.json().path("currentVersion").asInt()).isOne();
		assertThat(this.mvc.delete()
			.uri(path)
			.cookie(new jakarta.servlet.http.Cookie(io.oea.config.security.SessionCookie.NAME, this.kurt.token()))
			.header(io.oea.config.security.CsrfOriginFilter.HEADER, this.kurt.csrfToken())
			.header("X-Test-Without-Version-Filter", "1")
			.exchange()).hasStatus(428);
		assertThat(exists(catalog)).isTrue();
	}

	// AC4

	@Test
	void dashboardsKeepTheCatalogAndAreNamed() {
		String catalog = this.support.catalog(this.kurt, unique("Shown"), "instance");
		String beta = showing(this.kurt, unique("Beta"), "instance", catalog);
		String alpha = showing(this.kurt, unique("Alpha"), "personal", catalog);
		// a dashboard without the catalog is not affected
		showing(this.kurt, unique("Other"), "instance", this.support.catalog(this.kurt, unique("Another"), "instance"));

		Reply rejected = delete(catalog, this.kurt);

		assertThat(rejected.status()).as(rejected.raw()).isEqualTo(409);
		assertThat(rejected.json().path("type").asString()).isEqualTo("urn:oea:problem:catalog-in-use");
		JsonNode shownBy = rejected.json().path("shownBy");
		assertThat(ids(shownBy)).containsExactly(alpha, beta);
		assertThat(shownBy.path("dashboardCount").asInt()).isEqualTo(2);
		assertThat(shownBy.path("otherPersonalDashboards").asInt()).isZero();
		JsonNode first = shownBy.path("dashboards").get(0);
		assertThat(first.path("name").asString()).startsWith("Alpha");
		assertThat(first.path("scope").asString()).isEqualTo("personal");
		assertThat(first.path("canDelete").asBoolean()).isTrue();
		assertThat(first.path("owner").path("id").asLong()).isEqualTo(personId(this.kurt));
		assertThat(exists(catalog)).isTrue();
	}

	@Test
	void theNamedDashboardsAreDeletedWithTheCatalog() {
		String catalog = this.support.catalog(this.kurt, unique("Together"), "instance");
		String shared = showing(this.kurt, unique("Shared board"), "instance", catalog);
		String own = showing(this.kurt, unique("Own board"), "personal", catalog);
		String unaffected = this.support.created(this.kurt, unique("Unaffected"), "instance").id();
		// one missing: nothing is deleted
		assertThat(delete(catalog, this.kurt, shared).status()).isEqualTo(409);
		assertThat(List.of(dashboard(shared), dashboard(own))).containsOnly(true);

		// a named dashboard that does not show the catalog, and an unknown one, change nothing
		Reply deleted = delete(catalog, this.kurt, shared, own, unaffected, UUID.randomUUID().toString());

		assertThat(deleted.status()).as(deleted.raw()).isEqualTo(204);
		assertThat(List.of(exists(catalog), dashboard(shared), dashboard(own))).containsOnly(false);
		assertThat(dashboard(unaffected)).isTrue();
		assertThat(details(catalog).path("dashboards").asInt()).isEqualTo(2);
		assertThat(this.support.audited("dashboard.deleted", shared)).isOne();
		assertThat(this.support.audited("dashboard.deleted", own)).isOne();
	}

	@Test
	void aDashboardTheCallerMayNotDeleteKeepsEverything() {
		TestSession manager = withPermissions("catalog:manage");
		String catalog = this.support.catalog(this.kurt, unique("Manager"), "instance");
		String shared = showing(this.kurt, unique("Shared board"), "instance", catalog);
		String own = showing(manager, unique("Own board"), "personal", catalog);
		JsonNode shownBy = delete(catalog, manager).json().path("shownBy");
		assertThat(shownBy.path("dashboards")).extracting((entry) -> entry.path("canDelete").asBoolean())
			.containsExactly(true, false);

		assertThat(delete(catalog, manager, shared, own).status()).isEqualTo(403);

		assertThat(List.of(exists(catalog), dashboard(shared), dashboard(own))).containsOnly(true);
	}

	/** Owner decision of 2027-01-01: the personal dashboard of another person keeps the catalog, only the number is told. */
	@Test
	void personalDashboardsOfOthersKeepTheCatalogAndOnlyTheirNumberIsTold() {
		String catalog = this.support.catalog(this.kurt, unique("Watched"), "instance");
		String secret = unique("Secret");
		String hidden = showing(this.franz, secret, "personal", catalog);
		showing(this.michael, unique("Hidden"), "personal", catalog);
		for (Reply rejected : List.of(delete(catalog, this.kurt), delete(catalog, this.kurt, hidden))) {
			assertThat(rejected.status()).as(rejected.raw()).isEqualTo(409);
			assertThat(rejected.raw()).doesNotContain(secret, hidden);
			assertThat(rejected.json().path("shownBy").path("dashboards")).isEmpty();
			assertThat(rejected.json().path("shownBy").path("otherPersonalDashboards").asInt()).isEqualTo(2);
		}
		assertThat(List.of(exists(catalog), dashboard(hidden))).containsOnly(true);
	}

	@Test
	void anAdministratorSeesThePersonalDashboardsOfOthersButDoesNotDeleteThem() {
		TestSession sandra = withPermissions("catalog:manage", "settings:manage");
		String catalog = this.support.catalog(this.kurt, unique("Administered"), "instance");
		String board = showing(this.franz, unique("Board of Franz"), "personal", catalog);
		JsonNode shownBy = delete(catalog, sandra).json().path("shownBy");
		assertThat(ids(shownBy)).containsExactly(board);
		assertThat(shownBy.path("dashboards").get(0).path("canDelete").asBoolean()).isFalse();
		assertThat(shownBy.path("otherPersonalDashboards").asInt()).isZero();
		assertThat(delete(catalog, sandra, board).status()).isEqualTo(403);
		assertThat(List.of(exists(catalog), dashboard(board))).containsOnly(true);
	}

	@Test
	void aRemovedWidgetNoLongerKeepsTheCatalog() {
		String catalog = this.support.catalog(this.kurt, unique("Released"), "instance");
		Reply board = this.support.addWidget(this.kurt, this.support.created(this.kurt, unique("Board"), "instance"),
				DashboardTestSupport.tableWidget("Table", catalog, null, null, DashboardTestSupport.position(1, 1, 12, 3)));
		assertThat(delete(catalog, this.kurt).status()).isEqualTo(409);
		this.support.write(HttpMethod.DELETE, DashboardTestSupport.DASHBOARDS + "/" + board.id() + "/widgets/"
				+ DashboardTestSupport.widgetId(board, "Table"), this.kurt, null, board.version());
		// the dashboard was named before its widget was removed: it stays
		assertThat(delete(catalog, this.kurt, board.id()).status()).isEqualTo(204);
		assertThat(dashboard(board.id())).isTrue();
	}

	@ParameterizedTest
	@CsvSource({ "100, 100, 204", "101, 100, 409" })
	void atMost100DashboardsAreListedAndDeletedWithTheCatalog(int count, int listed, int expected) {
		String catalog = this.support.catalog(this.kurt, unique("Many"), "instance");
		this.jdbc.update("""
				WITH boards AS (
				    INSERT INTO dashboards (name, scope, owner_id, created_by, updated_by)
				    SELECT 'Many ' || ? || ' ' || n, 'instance', ?, ?, ? FROM generate_series(1, ?) n RETURNING id)
				INSERT INTO dashboard_widgets (dashboard_id, type, title, col, width, grid_row, height, config, created_by)
				SELECT id, 'table', 'Table', 1, 12, 1, 3, jsonb_build_object('catalogId', ?::text, 'pageSize', 10), ?
				FROM boards""", catalog, personId(this.kurt), personId(this.kurt), personId(this.kurt), count, catalog,
				personId(this.kurt));
		JsonNode shownBy = delete(catalog, this.kurt).json().path("shownBy");
		assertThat(shownBy.path("dashboardCount").asInt()).isEqualTo(count);
		List<String> ids = ids(shownBy);
		assertThat(ids).hasSize(listed);
		assertThat(delete(catalog, this.kurt, ids.toArray(String[]::new)).status()).isEqualTo(expected);
		assertThat(exists(catalog)).isEqualTo(expected != 204);
	}

	@Test
	void moreThan100NamedDashboardsAreRejected() {
		String catalog = this.support.catalog(this.kurt, unique("Too many"), "instance");
		List<String> ids = new ArrayList<>();
		for (int i = 0; i < 101; i++) {
			ids.add(UUID.randomUUID().toString());
		}
		assertThat(delete(catalog, this.kurt, ids.toArray(String[]::new)).status()).isEqualTo(400);
		assertThat(delete(catalog, this.kurt, ids.subList(0, 100).toArray(String[]::new)).status()).isEqualTo(204);
	}

	/** Design D3: a widget that is being added when the catalog is deleted keeps the catalog. */
	@Test
	void aWidgetAddedMeanwhileKeepsTheCatalog() throws Exception {
		String catalog = this.support.catalog(this.kurt, unique("Race"), "instance");
		Reply board = this.support.created(this.franz, unique("Race board"), "personal");
		TransactionTemplate adding = new TransactionTemplate(this.transactions);
		CompletableFuture<Reply> deletion = adding.execute((status) -> {
			Reply added = this.support.addWidget(this.franz, board, DashboardTestSupport.tableWidget("Table", catalog, null,
					null, DashboardTestSupport.position(1, 1, 12, 3)));
			assertThat(added.status()).isEqualTo(200);
			CompletableFuture<Reply> started = CompletableFuture.supplyAsync(() -> delete(catalog, this.kurt));
			waitUntilBlocked();
			assertThat(started).isNotDone();
			return started;
		});
		assertThat(deletion.get(20, TimeUnit.SECONDS).status()).isEqualTo(409);
		assertThat(exists(catalog)).isTrue();
	}

	// helpers

	private long personId(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, session.sessionId());
	}

	private void waitUntilBlocked() {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (this.jdbc.queryForObject("""
				SELECT count(*) FROM pg_stat_activity
				WHERE datname = current_database() AND cardinality(pg_blocking_pids(pid)) > 0""", Integer.class) == 0) {
			if (System.nanoTime() > end) {
				throw new AssertionError("the deletion does not wait for the widget");
			}
			Thread.onSpinWait();
		}
	}

	/** A person with a custom role of {@code entity:read} and the permissions. */
	private TestSession withPermissions(String... permissions) {
		String role = "deletion-" + UUID.randomUUID().toString().substring(0, 8);
		this.jdbc.update("INSERT INTO authorization_roles (id, name, is_builtin) VALUES (?, ?, false)", role, role);
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, 'entity:read')", role);
		for (String permission : permissions) {
			this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?)", role, permission);
		}
		return this.principals.personWithIdpRole(role);
	}

	/** Creates a dashboard with a table widget on the catalog and returns its ID. */
	private String showing(TestSession session, String name, String scope, String catalog) {
		return this.support.addWidget(session, this.support.created(session, name, scope), DashboardTestSupport
			.tableWidget("Table", catalog, null, null, DashboardTestSupport.position(1, 1, 12, 3))).id();
	}

	private Reply delete(String catalog, TestSession session, String... dashboards) {
		String query = List.of(dashboards)
			.stream()
			.map((id) -> "deleteDashboard=" + id)
			.collect(Collectors.joining("&", (dashboards.length > 0) ? "?" : "", ""));
		return this.support.call(HttpMethod.DELETE, DashboardTestSupport.CATALOGS + "/" + catalog + query, session, null,
				null);
	}

	private static List<String> ids(JsonNode shownBy) {
		List<String> ids = new ArrayList<>();
		shownBy.path("dashboards").forEach((entry) -> ids.add(entry.path("id").asString()));
		return ids;
	}

	private int read(String catalog, TestSession session) {
		return this.support.get(DashboardTestSupport.CATALOGS + "/" + catalog, session).status();
	}

	private boolean exists(String catalog) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM catalogs WHERE id = ?::uuid)",
				Boolean.class, catalog));
	}

	private boolean dashboard(String id) {
		return Boolean.TRUE.equals(this.jdbc
			.queryForObject("SELECT EXISTS (SELECT 1 FROM dashboards WHERE id = ?::uuid)", Boolean.class, id));
	}

	private JsonNode details(String catalog) {
		return tools.jackson.databind.json.JsonMapper.shared()
			.readTree(this.jdbc.queryForObject("SELECT details::text FROM audit.events WHERE event_type = 'catalog.deleted' "
					+ "AND target_id = ?", String.class, catalog));
	}

	private static String unique(String name) {
		return name + " " + UUID.randomUUID().toString().substring(0, 8);
	}

}
