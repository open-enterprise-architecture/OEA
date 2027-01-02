package io.oea.app.portal;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.OeaPrincipal;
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
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The navigation tree and the entities of a shared catalog for the web portal (us-175-portal-frame,
 * portal/portal-main-window) on an own database. Petra holds only {@code portal-reader}, Kurt is an
 * enterprise architect with {@code portal:read} and {@code entity:read}. The tests read the raw answers.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PortalTreeTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String TREE = "/api/v1/portal/tree";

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
	private PortalTree portalTree;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private TestPrincipals principals;

	private TestSession kurt;

	private TestSession petra;

	private long kurtId;

	private UUID root;

	private UUID type;

	private UUID otherType;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = this.principals.personWithIdpRole("enterprise-architect");
		this.petra = this.principals.personWithIdpRole("portal-reader");
		this.kurtId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.kurt.sessionId());
		this.jdbc.update("DELETE FROM tree_node_items");
		this.jdbc.update("DELETE FROM tree_nodes WHERE parent_id IS NOT NULL");
		this.root = this.jdbc.queryForObject("SELECT id FROM tree_nodes WHERE parent_id IS NULL", UUID.class);
		this.type = metatype("Portal Tree Type ");
		this.otherType = metatype("Portal Tree Other ");
	}

	// Requirement: Navigation tree of the portal

	@Test
	void folderWithoutVisibleContentIsMissingWithItsName() {
		String hidden = "Project Falcon " + suffix();
		UUID falcon = folder(hidden, this.root);
		String solution = solution("Falcon Solution " + suffix());
		this.jdbc.update("""
				INSERT INTO tree_node_items (tree_node_id, item_type, reference_id, created_by)
				VALUES (?, 'solution', ?::uuid, ?)""", falcon, solution, this.kurtId);
		placeCatalog(falcon, catalog("Kurt Candidates " + suffix(), "personal"));
		UUID shared = catalog("Visible Inventory " + suffix(), "instance");
		placeCatalog(this.root, shared);
		MvcTestResult result = get(TREE, this.petra);
		String raw = content(result);
		assertThat(raw).doesNotContain(hidden).doesNotContain(solution).doesNotContain("Falcon Solution");
		assertThat(body(result).path("root").path("folders")).isEmpty();
		assertThat(body(result).path("root").path("items")).hasSize(1);
	}

	@Test
	void folderKeptByItsSubfolder() {
		UUID landscape = folder("IT Landscape", this.root);
		UUID applications = folder("Applications", landscape);
		UUID shared = catalog("Application Inventory " + suffix(), "instance");
		placeCatalog(applications, shared);
		JsonNode root = ok(get(TREE, this.petra)).path("root");
		assertThat(root.path("folders")).hasSize(1);
		JsonNode top = root.path("folders").get(0);
		assertThat(top.path("name").asString()).isEqualTo("IT Landscape");
		assertThat(top.path("items")).isEmpty();
		JsonNode inner = top.path("folders").get(0);
		assertThat(inner.path("name").asString()).isEqualTo("Applications");
		assertThat(inner.path("items").get(0).path("catalogId").asString()).isEqualTo(shared.toString());
		assertThat(inner.path("items").get(0).path("type").asString()).isEqualTo("catalog");
	}

	@Test
	void entityOfASharedCatalogOnly() {
		catalog("Typed Inventory " + suffix(), "instance");
		int listed = entity("SAP ERP " + suffix(), this.type);
		int unlisted = entity("Server 12 " + suffix(), this.otherType);
		placeEntity(this.root, listed, null);
		placeEntity(this.root, unlisted, null);
		JsonNode items = ok(get(TREE, this.petra)).path("root").path("items");
		assertThat(items).hasSize(1);
		assertThat(items.get(0).path("type").asString()).isEqualTo("entity");
		assertThat(items.get(0).path("entityId").asInt()).isEqualTo(listed);
		assertThat(content(get(TREE, this.petra))).doesNotContain("Server 12");
	}

	@Test
	void deletedEntityIsMissing() {
		catalog("Deleted Inventory " + suffix(), "instance");
		int entity = entity("SAP ERP " + suffix(), this.type);
		placeEntity(this.root, entity, null);
		assertThat(ok(get(TREE, this.petra)).path("root").path("items")).hasSize(1);
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE id = ?", entity);
		assertThat(ok(get(TREE, this.petra)).path("root").isNull()).isTrue();
	}

	@Test
	void personalCatalogIsMissingAlsoForItsCreator() {
		String name = "Kurt Personal " + suffix();
		UUID personal = catalog(name, "personal");
		placeCatalog(this.root, personal);
		placeCatalog(folder("Kurt Folder", this.root), personal);
		for (TestSession session : List.of(this.kurt, this.petra)) {
			MvcTestResult result = get(TREE, session);
			assertThat(content(result)).doesNotContain(name).doesNotContain("Kurt Folder");
			assertThat(body(result).path("root").isNull()).isTrue();
		}
	}

	@Test
	void aSolutionIsMissingAndADiagramIsShownUntilItIsDeleted() {
		UUID folder = folder("Target State " + suffix(), this.root);
		String solution = solution("Hidden Solution " + suffix());
		this.jdbc.update("""
				INSERT INTO tree_node_items (tree_node_id, item_type, reference_id, created_by)
				VALUES (?, 'solution', ?::uuid, ?)""", folder, solution, this.kurtId);
		String viewpoint = this.jdbc.queryForObject("""
				INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), ?, 'bpmn2', ?)
				RETURNING id::text""", String.class, "Portal Viewpoint " + suffix(), this.kurtId);
		String diagram = this.jdbc.queryForObject("""
				INSERT INTO diagrams (id, name, viewpoint_id, created_by, updated_by)
				VALUES (gen_random_uuid(), ?, ?::uuid, ?, ?) RETURNING id::text""", String.class,
				"Context View " + suffix(), viewpoint, this.kurtId, this.kurtId);
		this.jdbc.update("""
				INSERT INTO tree_node_items (tree_node_id, item_type, reference_id, created_by)
				VALUES (?, 'diagram', ?::uuid, ?)""", folder, diagram, this.kurtId);
		MvcTestResult result = get(TREE, this.petra);
		assertThat(content(result)).doesNotContain("Hidden Solution");
		JsonNode items = ok(result).path("root").path("folders").path(0).path("items");
		assertThat(items).hasSize(1);
		assertThat(items.path(0).path("type").asString()).isEqualTo("diagram");
		assertThat(items.path(0).path("diagramId").asString()).isEqualTo(diagram);
		assertThat(items.path(0).path("name").asString()).startsWith("Context View");
		this.jdbc.update("UPDATE diagrams SET deleted_at = now(), deleted_by = ? WHERE id = ?::uuid", this.kurtId,
				diagram);
		assertThat(ok(get(TREE, this.petra)).path("root").isNull()).isTrue();
	}

	@Test
	void nothingVisibleHasNoRootAndNoFolderName() {
		folder("Empty Folder " + suffix(), this.root);
		MvcTestResult result = get(TREE, this.petra);
		JsonNode body = ok(result);
		assertThat(body.has("root")).isTrue();
		assertThat(body.path("root").isNull()).isTrue();
		assertThat(content(result)).doesNotContain("Empty Folder").doesNotContain("Repository");
	}

	@Test
	void manualOrderAndDisplayLabel() {
		UUID first = catalog("Zulu Inventory " + suffix(), "instance");
		UUID second = catalog("Alpha Inventory " + suffix(), "instance");
		UUID third = catalog("Mid Inventory " + suffix(), "instance");
		placeCatalog(this.root, first);
		placeCatalog(this.root, second);
		UUID thirdItem = placeCatalog(this.root, third);
		this.jdbc.update("UPDATE tree_node_items SET display_label = 'Label of Mid' WHERE id = ?", thirdItem);
		UUID z = folder("Zebra Folder", this.root);
		UUID a = folder("Apple Folder", this.root);
		this.jdbc.update("UPDATE tree_nodes SET sort_order = 0 WHERE id = ?", z);
		this.jdbc.update("UPDATE tree_nodes SET sort_order = 1 WHERE id = ?", a);
		placeCatalog(z, first);
		placeCatalog(a, first);
		JsonNode root = ok(get(TREE, this.petra)).path("root");
		List<String> ids = new ArrayList<>();
		root.path("items").forEach((item) -> ids.add(item.path("catalogId").asString()));
		assertThat(ids).containsExactly(first.toString(), second.toString(), third.toString());
		assertThat(root.path("items").get(2).path("name").asString()).isEqualTo("Label of Mid");
		assertThat(root.path("items").get(0).path("name").asString()).startsWith("Zulu Inventory");
		assertThat(root.path("folders").get(0).path("name").asString()).isEqualTo("Zebra Folder");
		assertThat(root.path("folders").get(1).path("name").asString()).isEqualTo("Apple Folder");
	}

	@Test
	void rawAnswerHoldsNoPositionVersionOrCount() {
		UUID folder = folder("Counted", this.root);
		placeCatalog(folder, catalog("Counted Inventory " + suffix(), "instance"));
		String raw = content(get(TREE, this.petra));
		assertThat(raw).doesNotContain("sortOrder")
			.doesNotContain("version")
			.doesNotContain("count")
			.doesNotContain("parentId")
			.doesNotContain("scope")
			.doesNotContain("deleted");
	}

	@Test
	void catalogThatBecomesPersonalOrIsDeletedTakesItsFolderAlong() {
		UUID becomes = catalog("Becomes Personal " + suffix(), "instance");
		// an entry whose catalog does not exist (anymore)
		UUID gone = UUID.randomUUID();
		catalog("Typed By Gone " + suffix(), "instance");
		UUID personalFolder = folder("Personal Folder", this.root);
		UUID goneFolder = folder("Gone Folder", this.root);
		placeCatalog(personalFolder, becomes);
		placeCatalog(goneFolder, gone);
		int entity = entity("Listed Entity " + suffix(), this.type);
		placeEntity(goneFolder, entity, null);
		assertThat(ok(get(TREE, this.petra)).path("root").path("folders")).hasSize(2);
		this.jdbc.update("UPDATE catalogs SET scope = 'personal' WHERE id = ?", becomes);
		this.jdbc.update("UPDATE catalogs SET scope = 'personal' WHERE primary_metatype_id = ?", this.type);
		MvcTestResult result = get(TREE, this.petra);
		assertThat(content(result)).doesNotContain("Personal Folder").doesNotContain("Gone Folder");
		assertThat(body(result).path("root").isNull()).isTrue();
	}

	@Test
	void readerWithBothPermissionsGetsTheSameAnswer() {
		UUID folder = folder("Shared Folder", this.root);
		placeCatalog(folder, catalog("Same Inventory " + suffix(), "instance"));
		placeCatalog(this.root, catalog("Kurt Own " + suffix(), "personal"));
		assertThat(content(get(TREE, this.kurt))).isEqualTo(content(get(TREE, this.petra)));
	}

	@Test
	void withoutPermissionOrSession() {
		TestSession nobody = this.principals.personWithoutRole();
		assertThat(get(TREE, nobody)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.mvc.get().uri(TREE).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	// Requirement: Entities of a shared catalog

	@Test
	void entitiesOfASharedCatalogByNameIgnoringCase() {
		UUID inventory = catalog("Entities Inventory " + suffix(), "instance");
		String tag = suffix();
		int b = entity("bravo " + tag, this.type);
		int a = entity("Alpha " + tag, this.type);
		int c = entity("Charlie " + tag, this.type);
		int twin1 = entity("Delta " + tag, this.type);
		int twin2 = entity("Delta " + tag, this.type);
		int deleted = entity("Deleted " + tag, this.type);
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE id = ?", deleted);
		int other = entity("Other Type " + tag, this.otherType);
		JsonNode page = ok(get(entitiesPath(inventory, ""), this.petra));
		List<Integer> ids = new ArrayList<>();
		page.path("items").forEach((item) -> ids.add(item.path("id").asInt()));
		assertThat(ids).containsExactly(a, b, c, Math.min(twin1, twin2), Math.max(twin1, twin2));
		assertThat(ids).doesNotContain(deleted, other);
		assertThat(page.path("page").path("totalElements").asInt()).isEqualTo(5);
		assertThat(page.path("page").path("totalPages").asInt()).isEqualTo(1);
		assertThat(content(get(entitiesPath(inventory, ""), this.petra))).doesNotContain("Deleted " + tag)
			.doesNotContain("Other Type " + tag);
		List<String> names = new ArrayList<>();
		page.path("items").forEach((item) -> names.add(item.path("name").asString()));
		assertThat(names).isSortedAccordingTo(Comparator.comparing((String n) -> n.toLowerCase(Locale.ROOT)));
	}

	@Test
	void sameEntitiesAsTheRowsOfTheCatalogQuery() {
		UUID inventory = catalog("Rows Inventory " + suffix(), "instance");
		for (int i = 0; i < 5; i++) {
			entity("Row " + i + " " + suffix(), this.type);
		}
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE name LIKE 'Row 0 %'");
		JsonNode rows = ok(get("/api/v1/portal/catalogs/" + inventory + "/query?pageSize=200", this.petra));
		List<String> fromRows = new ArrayList<>();
		rows.path("rows").forEach((row) -> fromRows.add(row.path("entityId").asString()));
		List<String> fromList = new ArrayList<>();
		ok(get(entitiesPath(inventory, ""), this.petra)).path("items").forEach((item) -> fromList.add(item.path("id").asString()));
		assertThat(fromList).containsExactlyInAnyOrderElementsOf(fromRows).hasSize(4);
	}

	@Test
	void pagesOf50WithTheTotal() {
		UUID inventory = catalog("Paged Inventory " + suffix(), "instance");
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?, 'Entity ' || lpad(n::text, 3, '0'), ? FROM generate_series(1, 120) n""", this.type,
				this.kurtId);
		JsonNode first = ok(get(entitiesPath(inventory, ""), this.petra));
		assertThat(first.path("items")).hasSize(50);
		assertThat(first.path("items").get(0).path("name").asString()).isEqualTo("Entity 001");
		assertThat(first.path("page").path("totalElements").asInt()).isEqualTo(120);
		assertThat(first.path("page").path("totalPages").asInt()).isEqualTo(3);
		assertThat(first.path("page").path("pageSize").asInt()).isEqualTo(50);
		JsonNode last = ok(get(entitiesPath(inventory, "?page=2"), this.petra));
		assertThat(last.path("items")).hasSize(20);
		assertThat(last.path("items").get(19).path("name").asString()).isEqualTo("Entity 120");
		assertThat(ok(get(entitiesPath(inventory, "?page=3"), this.petra)).path("items")).isEmpty();
		assertThat(content(get(entitiesPath(inventory, ""), this.petra))).doesNotContain("value");
	}

	@ParameterizedTest
	@CsvSource({ "pageSize=0,400", "pageSize=1,200", "pageSize=200,200", "pageSize=201,400", "page=-1,400",
			"page=0,200" })
	void pageBoundaries(String query, int status) {
		UUID inventory = catalog("Boundary Inventory " + suffix(), "instance");
		entity("Boundary " + suffix(), this.type);
		assertThat(get(entitiesPath(inventory, "?" + query), this.petra)).hasStatus(HttpStatus.valueOf(status));
	}

	@Test
	void personalAndUnknownCatalogAndBadIdentifier() {
		UUID personal = catalog("Kurt Personal Entities " + suffix(), "personal");
		entity("Hidden Entity " + suffix(), this.type);
		for (TestSession session : List.of(this.petra, this.kurt)) {
			MvcTestResult result = get(entitiesPath(personal, ""), session);
			assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(content(result)).doesNotContain("Hidden Entity");
		}
		assertThat(get(entitiesPath(UUID.randomUUID(), ""), this.petra)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get("/api/v1/portal/catalogs/not-a-uuid/entities", this.petra)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void entitiesNeedPortalReadAndWriteNoAuditEvent() {
		UUID inventory = catalog("Audit Inventory " + suffix(), "instance");
		entity("Audited " + suffix(), this.type);
		TestSession nobody = this.principals.personWithoutRole();
		long before = this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Long.class);
		ok(get(entitiesPath(inventory, ""), this.petra));
		ok(get(TREE, this.petra));
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Long.class)).isEqualTo(before);
		assertThat(get(entitiesPath(inventory, ""), nobody)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.mvc.get().uri(entitiesPath(inventory, "")).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	// Dashboards (us-176-dashboards-in-explorer, D5)

	@Test
	void dashboardsOfTheTreeFollowWhatTheReaderSees() {
		TestSession michael = this.principals.personWithIdpRole("portal-reader");
		TestSession sandra = this.principals.personWithIdpRoles("portal-reader", "system-admin");
		long michaelId = person(michael);
		String sharedName = "IT Costs " + suffix();
		String personalName = "Cloud Spending " + suffix();
		UUID finance = folder("Finance " + suffix(), this.root);
		UUID drafts = folder("Drafts " + suffix(), this.root);
		UUID shared = dashboard(sharedName, "instance", michaelId);
		UUID personal = dashboard(personalName, "personal", michaelId);
		placeDashboard(finance, shared, null);
		placeDashboard(drafts, personal, null);
		for (TestSession reader : List.of(this.petra, sandra, this.kurt)) {
			MvcTestResult result = get(TREE, reader);
			JsonNode folders = ok(result).path("root").path("folders");
			assertThat(folders).hasSize(1);
			assertThat(folders.get(0).path("name").asString()).startsWith("Finance");
			assertThat(folders.get(0).path("items").get(0).path("name").asString()).isEqualTo(sharedName);
			assertThat(content(result)).doesNotContain(personalName);
			assertThat(content(result)).doesNotContain(personal.toString());
		}
		MvcTestResult own = get(TREE, michael);
		JsonNode folders = ok(own).path("root").path("folders");
		assertThat(folders).hasSize(2);
		assertThat(content(own)).contains(personalName).contains(sharedName);
	}

	@Test
	void aDashboardItemCarriesOnlyItsIdAndTypeAndName() {
		UUID dashboard = dashboard("Item Shape " + suffix(), "instance", this.kurtId);
		placeDashboard(this.root, dashboard, null);
		JsonNode item = ok(get(TREE, this.petra)).path("root").path("items").get(0);
		assertThat(item.path("type").asString()).isEqualTo("dashboard");
		assertThat(item.path("dashboardId").asString()).isEqualTo(dashboard.toString());
		for (String field : List.of("catalogId", "entityId", "scope", "sortOrder", "version", "position",
				"deleted")) {
			assertThat(item.path(field).isNull() || item.path(field).isMissingNode()).as(field).isTrue();
		}
	}

	@Test
	void theDisplayLabelOfADashboardEntryIsTheNameOfTheItem() {
		placeDashboard(this.root, dashboard("Original " + suffix(), "instance", this.kurtId), "Shown Label");
		assertThat(ok(get(TREE, this.petra)).path("root").path("items").get(0).path("name").asString())
			.isEqualTo("Shown Label");
	}

	@Test
	void aFolderHoldingOnlyAHiddenOrDeletedDashboardIsMissingWithItsName() {
		String hiddenFolder = "Only Foreign " + suffix();
		String deletedFolder = "Only Deleted " + suffix();
		String visibleFolder = "Only Visible " + suffix();
		UUID foreign = dashboard("Foreign " + suffix(), "personal", this.kurtId);
		UUID gone = dashboard("Gone " + suffix(), "instance", this.kurtId);
		UUID visible = dashboard("Visible " + suffix(), "instance", this.kurtId);
		placeDashboard(folder(hiddenFolder, this.root), foreign, null);
		placeDashboard(folder(deletedFolder, this.root), gone, null);
		placeDashboard(folder(visibleFolder, this.root), visible, null);
		this.jdbc.update("DELETE FROM dashboards WHERE id = ?", gone);
		MvcTestResult result = get(TREE, this.petra);
		assertThat(content(result)).contains(visibleFolder).doesNotContain(hiddenFolder).doesNotContain(deletedFolder);
		assertThat(ok(result).path("root").path("folders")).hasSize(1);
		// a tree with nothing visible has no root
		this.jdbc.update("DELETE FROM dashboards WHERE id = ?", visible);
		assertThat(ok(get(TREE, this.petra)).path("root").isNull()).isTrue();
	}

	@Test
	void aCallerThatIsNoPersonGetsSharedDashboardsOnly() {
		UUID shared = dashboard("Robot Shared " + suffix(), "instance", this.kurtId);
		UUID personal = dashboard("Robot Personal " + suffix(), "personal", this.kurtId);
		placeDashboard(this.root, shared, null);
		placeDashboard(this.root, personal, null);
		OeaPrincipal account = OeaPrincipal.serviceAccount(this.kurtId, UUID.randomUUID(), "robot", Instant.now());
		PortalTree.Folder root = this.portalTree.read(account).orElseThrow();
		assertThat(root.items()).hasSize(1);
		assertThat(root.items().get(0).dashboardId()).isEqualTo(shared);
	}

	@Test
	void theTreeOfThePortalStillNeedsPortalRead() {
		placeDashboard(this.root, dashboard("Needs Portal " + suffix(), "instance", this.kurtId), null);
		assertThat(get(TREE, this.principals.personWithoutRole())).hasStatus(HttpStatus.FORBIDDEN);
	}

	// helpers

	private long person(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				session.sessionId());
	}

	private UUID dashboard(String name, String scope, long ownerId) {
		return this.jdbc.queryForObject("""
				INSERT INTO dashboards (name, scope, owner_id, created_by, updated_by)
				VALUES (?, ?, ?, ?, ?) RETURNING id""", UUID.class, name, scope, ownerId, ownerId, ownerId);
	}

	private void placeDashboard(UUID folder, UUID dashboard, String label) {
		this.jdbc.update("""
				INSERT INTO tree_node_items (tree_node_id, item_type, reference_id, display_label, sort_order,
				                             created_by)
				VALUES (?, 'dashboard', ?, ?, (SELECT count(*) FROM tree_node_items WHERE tree_node_id = ?), ?)""",
				folder, dashboard, label, folder, this.kurtId);
	}

	private static String entitiesPath(UUID catalog, String query) {
		return "/api/v1/portal/catalogs/" + catalog + "/entities" + query;
	}

	private UUID metatype(String prefix) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, prefix + suffix());
	}

	private UUID folder(String name, UUID parent) {
		return this.jdbc.queryForObject("""
				INSERT INTO tree_nodes (name, parent_id, sort_order, created_by)
				VALUES (?, ?, (SELECT count(*) FROM tree_nodes WHERE parent_id = ?), ?) RETURNING id""", UUID.class,
				name, parent, parent, this.kurtId);
	}

	private UUID placeCatalog(UUID folder, UUID catalog) {
		return this.jdbc.queryForObject("""
				INSERT INTO tree_node_items (tree_node_id, item_type, reference_id, sort_order, created_by)
				VALUES (?, 'catalog', ?, (SELECT count(*) FROM tree_node_items WHERE tree_node_id = ?), ?)
				RETURNING id""", UUID.class, folder, catalog, folder, this.kurtId);
	}

	private void placeEntity(UUID folder, int entity, String label) {
		this.jdbc.update("""
				INSERT INTO tree_node_items (tree_node_id, item_type, entity_id, display_label, sort_order, created_by)
				VALUES (?, 'entity', ?, ?, (SELECT count(*) FROM tree_node_items WHERE tree_node_id = ?), ?)""", folder,
				entity, label, folder, this.kurtId);
	}

	private int entity(String name, UUID metatype) {
		return this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id", Integer.class,
				metatype, name, this.kurtId);
	}

	private String solution(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?)
				RETURNING id::text""", String.class, name, this.kurtId, this.kurtId);
	}

	private UUID catalog(String name, String scope) {
		MvcTestResult created = this.mvc.post()
			.uri("/api/v1/catalogs")
			.cookie(new Cookie(SessionCookie.NAME, this.kurt.token()))
			.header(CsrfOriginFilter.HEADER, this.kurt.csrfToken())
			.contentType("application/json")
			.content(JsonMapper.shared()
				.createObjectNode()
				.put("name", name)
				.put("primaryMetatypeId", this.type.toString())
				.put("scope", scope)
				.toString())
			.exchange();
		assertThat(created).as(() -> content(created)).hasStatus(HttpStatus.CREATED);
		return UUID.fromString(body(created).path("id").asString());
	}

	private MvcTestResult get(String path, TestSession session) {
		return this.mvc.get().uri(path).cookie(new Cookie(SessionCookie.NAME, session.token())).exchange();
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static JsonNode body(MvcTestResult result) {
		return JsonMapper.shared().readTree(content(result));
	}

	private static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-portal-tree").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
