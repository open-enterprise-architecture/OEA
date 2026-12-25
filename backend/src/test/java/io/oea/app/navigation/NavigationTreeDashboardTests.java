package io.oea.app.navigation;

import static org.assertj.core.api.Assertions.assertThat;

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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Dashboards as entries of the navigation tree (us-176-dashboards-in-explorer, D2 and D3;
 * navigation/navigation-tree) on an own database. Kurt is an enterprise architect with
 * {@code viewpoint:manage} and {@code entity:read}, Michael an enterprise architect with a personal
 * dashboard, Sandra holds {@code settings:manage} besides, Franz is a viewer. The tests read the raw
 * answers.
 */
@SpringBootTest
@AutoConfigureMockMvc
class NavigationTreeDashboardTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String TREE = "/api/v1/views/explorer";

	private static final String NODES = "/api/v1/tree-nodes";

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

	private TestPrincipals principals;

	private TestSession kurt;

	private TestSession michael;

	private TestSession sandra;

	private TestSession franz;

	private long kurtId;

	private long michaelId;

	private String root;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = this.principals.personWithIdpRole("enterprise-architect");
		this.michael = this.principals.personWithIdpRole("enterprise-architect");
		this.sandra = this.principals.personWithIdpRoles("enterprise-architect", "system-admin");
		this.franz = this.principals.personWithIdpRole("viewer");
		this.kurtId = person(this.kurt);
		this.michaelId = person(this.michael);
		this.root = this.jdbc.queryForObject("SELECT id::text FROM tree_nodes WHERE parent_id IS NULL", String.class);
	}

	// Read the tree

	@Test
	void aPlacedSharedDashboardIsTheLastEntryWithNameAndScope() {
		String finance = newFolder("Finance");
		String name = "IT Costs " + suffix();
		String dashboard = dashboard(name, "instance", this.michaelId);
		String sap = entity("SAP ERP " + suffix());
		created(placeEntity(finance, sap));
		int before = auditCount();
		JsonNode tree = created(place(finance, dashboard, null, this.kurt));
		JsonNode items = folder(tree, finance).path("items");
		assertThat(items).hasSize(2);
		JsonNode item = items.get(1);
		assertThat(item.path("itemType").asString()).isEqualTo("dashboard");
		assertThat(item.path("referenceId").asString()).isEqualTo(dashboard);
		assertThat(item.path("entityId").isNull()).isTrue();
		assertThat(item.path("name").asString()).isEqualTo(name);
		assertThat(item.path("scope").asString()).isEqualTo("instance");
		assertThat(item.path("deleted").asBoolean()).isFalse();
		assertThat(auditCount()).isEqualTo(before + 1);
		JsonNode details = JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'tree-node.item-added' AND target_id = ?
				  AND details ->> 'itemType' = 'dashboard'""", String.class, finance));
		assertThat(details.path("itemType").asString()).isEqualTo("dashboard");
		assertThat(details.path("referenceId").asString()).isEqualTo(dashboard);
		assertThat(details.toString()).doesNotContain(name);
	}

	@Test
	void theDisplayLabelShowsInsteadOfTheName() {
		String finance = newFolder("Finance");
		String dashboard = dashboard("Costs " + suffix(), "instance", this.kurtId);
		JsonNode tree = created(place(finance, dashboard, "Money", this.kurt));
		assertThat(folder(tree, finance).path("items").get(0).path("displayLabel").asString()).isEqualTo("Money");
	}

	@ParameterizedTest
	@CsvSource({ "255, 201", "256, 422" })
	void aDisplayLabelOf255IsAcceptedAnd256Rejected(int length, int expected) {
		String finance = newFolder("Finance");
		String dashboard = dashboard("Label " + suffix(), "instance", this.kurtId);
		MvcTestResult result = place(finance, dashboard, "x".repeat(length), this.kurt);
		assertThat(result.getResponse().getStatus()).as(content(result)).isEqualTo(expected);
		if (expected == 422) {
			assertThat(folder(ok(get(TREE, this.kurt)), finance).path("items")).isEmpty();
		}
	}

	@Test
	void anOwnPersonalDashboardCanBePlacedAndOnlyItsOwnerSeesTheEntry() {
		String drafts = newFolder("Drafts");
		String name = "Cloud Spending " + suffix();
		String dashboard = dashboard(name, "personal", this.michaelId);
		JsonNode tree = created(place(drafts, dashboard, null, this.michael));
		assertThat(folder(tree, drafts).path("items").get(0).path("scope").asString()).isEqualTo("personal");
		MvcTestResult kurts = get(TREE, this.kurt);
		assertThat(folder(ok(kurts), drafts).path("items")).isEmpty();
		assertThat(content(kurts)).doesNotContain(name);
		MvcTestResult sandras = get(TREE, this.sandra);
		assertThat(folder(ok(sandras), drafts).path("items")).isEmpty();
		assertThat(content(sandras)).doesNotContain(name);
		assertThat(folder(ok(get(TREE, this.michael)), drafts).path("items")).hasSize(1);
	}

	@Test
	void aPersonalDashboardThatBecomesSharedShowsToOthers() {
		String drafts = newFolder("Drafts");
		String name = "Cloud Spending " + suffix();
		String dashboard = dashboard(name, "personal", this.michaelId);
		created(place(drafts, dashboard, null, this.michael));
		assertThat(folder(ok(get(TREE, this.kurt)), drafts).path("items")).isEmpty();
		this.jdbc.update("UPDATE dashboards SET scope = 'instance' WHERE id = ?::uuid", dashboard);
		JsonNode item = folder(ok(get(TREE, this.kurt)), drafts).path("items").get(0);
		assertThat(item.path("name").asString()).isEqualTo(name);
		assertThat(item.path("scope").asString()).isEqualTo("instance");
	}

	@Test
	void theEntryOfADeletedDashboardIsLeftOutAndItsRowStays() {
		String finance = newFolder("Finance");
		String dashboard = dashboard("IT Costs " + suffix(), "instance", this.kurtId);
		JsonNode tree = created(place(finance, dashboard, null, this.kurt));
		String item = itemId(tree, finance, 0);
		this.jdbc.update("DELETE FROM dashboards WHERE id = ?::uuid", dashboard);
		assertThat(folder(ok(get(TREE, this.franz)), finance).path("items")).isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM tree_node_items WHERE id = ?::uuid", Integer.class,
				item)).isEqualTo(1);
		assertThat(call(HttpMethod.DELETE, NODES + "/" + finance + "/items/" + item, null, this.kurt))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(moveItem(finance, item, finance, 0)).hasStatus(HttpStatus.NOT_FOUND);
	}

	// Place a dashboard

	@Test
	void aSecondEntryInTheSameFolderIsRejectedAnotherFolderAccepted() {
		String finance = newFolder("Finance");
		String management = newFolder("Management");
		String dashboard = dashboard("IT Costs " + suffix(), "instance", this.kurtId);
		created(place(finance, dashboard, null, this.kurt));
		assertInvalid(place(finance, dashboard, "Again", this.kurt), "referenceId");
		created(place(management, dashboard, null, this.kurt));
	}

	@Test
	void aForeignPersonalDashboardAndAnUnknownOneGiveTheSame422WithoutAudit() {
		String finance = newFolder("Finance");
		String foreign = dashboard("Cloud Spending " + suffix(), "personal", this.michaelId);
		int before = auditCount();
		for (TestSession caller : List.of(this.kurt, this.sandra)) {
			MvcTestResult hidden = place(finance, foreign, null, caller);
			MvcTestResult unknown = place(finance, UUID.randomUUID().toString(), null, caller);
			assertInvalid(hidden, "referenceId");
			assertInvalid(unknown, "referenceId");
			assertThat(body(hidden).path("detail").asString()).isEqualTo("The dashboard does not exist.");
			assertThat(body(hidden).path("detail").asString()).isEqualTo(body(unknown).path("detail").asString());
			assertThat(body(hidden).path("invalidFields")).isEqualTo(body(unknown).path("invalidFields"));
		}
		assertThat(auditCount()).isEqualTo(before);
		assertThat(folder(ok(get(TREE, this.kurt)), finance).path("items")).isEmpty();
	}

	@Test
	void aForeignPersonalDashboardInAFullFolderIsAnswered422LikeAnUnknownOne() {
		String full = newFolder("Full");
		for (int i = 0; i < NavigationTree.MAX_ITEMS_PER_FOLDER; i++) {
			junkItem(full);
		}
		String foreign = dashboard("Cloud Spending " + suffix(), "personal", this.michaelId);
		MvcTestResult hidden = place(full, foreign, null, this.kurt);
		MvcTestResult unknown = place(full, UUID.randomUUID().toString(), null, this.kurt);
		assertInvalid(hidden, "referenceId");
		assertThat(body(hidden).path("detail").asString()).isEqualTo(body(unknown).path("detail").asString());
		// a dashboard the caller sees gets the message of the limit
		MvcTestResult shared = place(full, dashboard("Shared " + suffix(), "instance", this.kurtId), null, this.kurt);
		assertInvalid(shared, "referenceId");
		assertThat(body(shared).path("detail").asString()).contains(String.valueOf(NavigationTree.MAX_ITEMS_PER_FOLDER));
	}

	@Test
	void aFolderWith199EntriesTakesOneMoreAndWith200RejectsTheNext() {
		String folder = newFolder("Limit");
		for (int i = 0; i < NavigationTree.MAX_ITEMS_PER_FOLDER - 1; i++) {
			junkItem(folder);
		}
		created(place(folder, dashboard("Last " + suffix(), "instance", this.kurtId), null, this.kurt));
		MvcTestResult tooMany = place(folder, dashboard("Too Many " + suffix(), "instance", this.kurtId), null,
				this.kurt);
		assertInvalid(tooMany, "referenceId");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM tree_node_items WHERE tree_node_id = ?::uuid",
				Integer.class, folder)).isEqualTo(NavigationTree.MAX_ITEMS_PER_FOLDER);
	}

	@Test
	void withoutViewpointManageOrEntityReadTheTreeStaysUnchanged() {
		String finance = newFolder("Finance");
		String dashboard = dashboard("IT Costs " + suffix(), "instance", this.kurtId);
		String role = "manage-only-" + suffix();
		this.jdbc.update("INSERT INTO authorization_roles (id, name, is_builtin) VALUES (?, ?, false)", role, role);
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, 'viewpoint:manage')", role);
		TestSession eva = this.principals.personWithIdpRole(role);
		String dashboardManager = "dashboards-only-" + suffix();
		this.jdbc.update("INSERT INTO authorization_roles (id, name, is_builtin) VALUES (?, ?, false)",
				dashboardManager, dashboardManager);
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, 'dashboard:manage')",
				dashboardManager);
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, 'entity:read')",
				dashboardManager);
		TestSession anna = this.principals.personWithIdpRole(dashboardManager);
		int events = auditCount();
		assertThat(place(finance, dashboard, null, eva)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(place(finance, dashboard, null, anna)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(place(finance, dashboard, null, this.franz)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(auditCount()).isEqualTo(events);
		assertThat(folder(ok(get(TREE, this.kurt)), finance).path("items")).isEmpty();
	}

	@Test
	void theItemTypeAndTheReferenceMustFit() {
		String finance = newFolder("Finance");
		assertInvalid(call(HttpMethod.POST, NODES + "/" + finance + "/items",
				JsonMapper.shared().createObjectNode().put("itemType", "dashboard"), this.kurt), "referenceId");
		assertInvalid(call(HttpMethod.POST, NODES + "/" + finance + "/items",
				JsonMapper.shared()
					.createObjectNode()
					.put("itemType", "dashboard")
					.put("referenceId", UUID.randomUUID().toString())
					.put("entityId", 1), this.kurt),
				"entityId");
		assertThat(call(HttpMethod.POST, NODES + "/" + finance + "/items", JsonMapper.shared()
			.createObjectNode()
			.put("itemType", "plateau")
			.put("referenceId", UUID.randomUUID().toString()), this.kurt).getResponse().getStatus())
			.isIn(400, 422);
	}

	// Moves and removal

	@Test
	void aDashboardEntryMovesWithinAndBetweenFoldersAndIsRemovedWithAnAuditEvent() {
		String finance = newFolder("Finance");
		String management = newFolder("Management");
		String first = dashboard("First " + suffix(), "instance", this.kurtId);
		String second = dashboard("Second " + suffix(), "instance", this.kurtId);
		created(place(finance, first, null, this.kurt));
		String secondItem = itemId(created(place(finance, second, null, this.kurt)), finance, 1);
		JsonNode within = ok(moveItem(finance, secondItem, finance, 0));
		assertThat(texts(folder(within, finance).path("items"), "referenceId")).containsExactly(second, first);
		JsonNode between = ok(moveItem(finance, secondItem, management, 0));
		assertThat(texts(folder(between, management).path("items"), "referenceId")).containsExactly(second);
		assertThat(texts(folder(between, finance).path("items"), "referenceId")).containsExactly(first);
		created(place(finance, second, null, this.kurt));
		// the target is already in the folder
		String again = itemId(ok(get(TREE, this.kurt)), finance, 1);
		assertInvalid(moveItem(finance, again, management, 0), "nodeId");
		ok(call(HttpMethod.DELETE, NODES + "/" + management + "/items/" + secondItem, null, this.kurt));
		JsonNode details = JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'tree-node.item-removed' AND target_id = ?""",
				String.class, management));
		assertThat(details.path("itemType").asString()).isEqualTo("dashboard");
		assertThat(details.path("referenceId").asString()).isEqualTo(second);
		assertThat(details.toString()).doesNotContain("Second");
		assertThat(details.has("name")).isFalse();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM dashboards WHERE id = ?::uuid", Integer.class,
				second)).isEqualTo(1);
	}

	@Test
	void anEntryOfAForeignPersonalDashboardCannotBeMovedOrRemovedAndPositionsCountVisibleEntries() {
		String finance = newFolder("Finance");
		String foreign = dashboard("Cloud Spending " + suffix(), "personal", this.michaelId);
		String shared = dashboard("Shared " + suffix(), "instance", this.kurtId);
		String other = dashboard("Other " + suffix(), "instance", this.kurtId);
		String hidden = itemId(created(place(finance, foreign, null, this.michael)), finance, 0);
		created(place(finance, shared, null, this.kurt));
		String last = itemId(created(place(finance, other, null, this.kurt)), finance, 1);
		assertThat(call(HttpMethod.DELETE, NODES + "/" + finance + "/items/" + hidden, null, this.kurt))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(call(HttpMethod.DELETE, NODES + "/" + finance + "/items/" + hidden, null, this.sandra))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(moveItem(finance, hidden, finance, 0)).hasStatus(HttpStatus.NOT_FOUND);
		// Kurt sees two entries: position 0 puts "other" before "shared"
		JsonNode tree = ok(moveItem(finance, last, finance, 0));
		assertThat(texts(folder(tree, finance).path("items"), "referenceId")).containsExactly(other, shared);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM tree_node_items WHERE id = ?::uuid", Integer.class,
				hidden)).isEqualTo(1);
	}

	@ParameterizedTest
	@CsvSource({ "0, 0", "1, 1" })
	void aMovedEntryKeepsTheOrderOfTheOtherEntries(int position, int expectedIndex) {
		String finance = newFolder("Finance");
		String first = dashboard("A " + suffix(), "instance", this.kurtId);
		String second = dashboard("B " + suffix(), "instance", this.kurtId);
		String item = itemId(created(place(finance, first, null, this.kurt)), finance, 0);
		created(place(finance, second, null, this.kurt));
		JsonNode tree = ok(moveItem(finance, item, finance, position));
		assertThat(folder(tree, finance).path("items").get(expectedIndex).path("referenceId").asString())
			.isEqualTo(first);
	}

	// helpers

	private long person(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				session.sessionId());
	}

	private String dashboard(String name, String scope, long ownerId) {
		return this.jdbc.queryForObject("""
				INSERT INTO dashboards (name, scope, owner_id, created_by, updated_by)
				VALUES (?, ?, ?, ?, ?) RETURNING id::text""", String.class, name, scope, ownerId, ownerId, ownerId);
	}

	private String entity(String name) {
		UUID metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, "Application " + suffix());
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id::text""",
				String.class, metatype, name, this.kurtId);
	}

	/** An entry no caller sees (a catalog that does not exist); it counts towards the limit of a folder. */
	private void junkItem(String folder) {
		this.jdbc.update("""
				INSERT INTO tree_node_items (tree_node_id, item_type, reference_id, sort_order, created_by)
				VALUES (?::uuid, 'catalog', ?, (SELECT count(*) FROM tree_node_items WHERE tree_node_id = ?::uuid), ?)""",
				folder, UUID.randomUUID(), folder, this.kurtId);
	}

	private int auditCount() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type LIKE 'tree-node.%'",
				Integer.class);
	}

	private MvcTestResult place(String nodeId, String dashboardId, String label, TestSession session) {
		ObjectNode body = JsonMapper.shared()
			.createObjectNode()
			.put("itemType", "dashboard")
			.put("referenceId", dashboardId);
		if (label != null) {
			body.put("displayLabel", label);
		}
		return call(HttpMethod.POST, NODES + "/" + nodeId + "/items", body, session);
	}

	private MvcTestResult placeEntity(String nodeId, String entityId) {
		return call(HttpMethod.POST, NODES + "/" + nodeId + "/items", JsonMapper.shared()
			.createObjectNode()
			.put("itemType", "entity")
			.put("entityId", Integer.parseInt(entityId)), this.kurt);
	}

	private MvcTestResult moveItem(String nodeId, String itemId, String targetNodeId, int position) {
		return call(HttpMethod.PUT, NODES + "/" + nodeId + "/items/" + itemId + "/position",
				JsonMapper.shared().createObjectNode().put("nodeId", targetNodeId).put("position", position),
				this.kurt);
	}

	/** Creates the folder "prefix suffix" under the root and returns its ID. */
	private String newFolder(String prefix) {
		String name = prefix + " " + suffix();
		MvcTestResult result = call(HttpMethod.POST, NODES,
				JsonMapper.shared().createObjectNode().put("name", name).put("parentId", this.root), this.kurt);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		List<JsonNode> matches = new ArrayList<>();
		collect(body(result), name, matches);
		assertThat(matches).hasSize(1);
		return matches.get(0).path("id").asString();
	}

	private static void collect(JsonNode node, String name, List<JsonNode> matches) {
		if (node.path("name").asString().equals(name)) {
			matches.add(node);
		}
		node.path("children").forEach((child) -> collect(child, name, matches));
	}

	private static String itemId(JsonNode tree, String folderId, int index) {
		return folder(tree, folderId).path("items").get(index).path("id").asString();
	}

	private static JsonNode folder(JsonNode tree, String id) {
		JsonNode found = find(tree, id);
		assertThat(found).as("folder " + id).isNotNull();
		return found;
	}

	private static JsonNode find(JsonNode node, String id) {
		if (node.path("id").asString().equals(id)) {
			return node;
		}
		for (JsonNode child : node.path("children")) {
			JsonNode found = find(child, id);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static List<String> texts(JsonNode array, String field) {
		List<String> texts = new ArrayList<>();
		array.forEach((node) -> texts.add(node.path(field).asString()));
		return texts;
	}

	private MvcTestResult get(String path, TestSession session) {
		return call(HttpMethod.GET, path, null, session);
	}

	private MvcTestResult call(HttpMethod method, String path, ObjectNode body, TestSession session) {
		var request = this.mvc.method(method)
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken());
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	private static void assertInvalid(MvcTestResult result, String field) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		List<String> fields = new ArrayList<>();
		body(result).path("invalidFields").forEach((node) -> fields.add(node.asString()));
		assertThat(fields).containsExactly(field);
	}

	private static JsonNode created(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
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
			return Files.createTempDirectory("oea-navigation-dashboards").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
