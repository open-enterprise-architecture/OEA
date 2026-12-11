package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.oea.app.security.Sessions;
import io.oea.core.continuum.ContinuumStore;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Specs continuum/sbb-governance (us-108-sbb-governance-protection D1 to D3): the prohibited notice in the entity
 * details of the work area and the web portal, its marker in the catalogs, the read rule of the notice and the warning
 * for an SBB without ABB reference. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumNoticesTests {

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

	@MockitoSpyBean
	private ContinuumStore store;

	private Api api;

	private ContinuumFixture fixture;

	private TestSession admin;

	private TestSession anna;

	private TestSession viewer;

	private TestSession portalReader;

	private String applicationComponent;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.anna = principals.personWithIdpRole("enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.portalReader = principals.personWithIdpRole("portal-reader");
		this.fixture = new ContinuumFixture(this.api, this.jdbc, this.admin, this.anna);
		this.fixture.importPackages();
		this.applicationComponent = this.fixture.metatype("Application Component");
	}

	// Requirement: Prohibited notice in the entity details

	@Test
	void anEntityThatUsesAProhibitedProductShowsTheNoticeWhileAnApprovedOneDoesNot() {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int postgresql = this.fixture.sbb("PostgreSQL " + tag, "approved");
		int hr = component("HR Portal " + tag);
		int crm = component("CRM " + tag);
		this.fixture.connection("Instance Of", hr, oracle);
		this.fixture.connection("Instance Of", crm, postgresql);
		for (JsonNode details : List.of(workArea(hr, this.anna), portal(hr, this.portalReader))) {
			assertThat(names(details.path("prohibitedProducts"))).containsExactly("Oracle 11g " + tag);
			assertThat(details.path("prohibitedProductCount").asInt()).isOne();
			assertThat(details.path("prohibitedProducts").get(0).path("id").asInt()).isEqualTo(oracle);
		}
		for (JsonNode details : List.of(workArea(crm, this.anna), portal(crm, this.portalReader))) {
			assertThat(details.path("prohibitedProducts")).isEmpty();
			assertThat(details.path("prohibitedProductCount").asInt()).isZero();
		}
	}

	/** what changes the answer back: the status, the connection, the product and each part of the model */
	@ParameterizedTest
	@ValueSource(strings = { "deprecated", "connection-deleted", "product-deleted", "instanceOf-unset",
			"governanceStatus-unset", "prohibitedStatus-unset" })
	void theNoticeAndTheMarkerDisappearWhenTheProductIsNoLongerProhibitedInUse(String change) {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = component("HR Portal " + tag);
		int connection = this.fixture.connection("Instance Of", hr, oracle);
		assertThat(names(workArea(hr, this.anna).path("prohibitedProducts"))).hasSize(1);
		String column = switch (change) {
			case "instanceOf-unset" -> "instance_of_metatype_id";
			case "governanceStatus-unset" -> "governance_status_property_id";
			case "prohibitedStatus-unset" -> "prohibited_status_value_id";
			default -> null;
		};
		Object saved = (column != null) ? this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model",
				String.class) : null;
		try {
			switch (change) {
				case "deprecated" -> this.jdbc.update("""
						UPDATE entity_property_values SET value_enum = 'deprecated'
						WHERE entity_id = ? AND property_def_id = ?::uuid""", oracle,
						this.fixture.property("SBB Governance Status"));
				case "connection-deleted" -> delete(connection);
				case "product-deleted" -> delete(oracle);
				default -> this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
			}
			JsonNode details = workArea(hr, this.anna);
			assertThat(details.path("prohibitedProducts")).isEmpty();
			assertThat(details.path("prohibitedProductCount").asInt()).isZero();
			assertThat(row(catalog(), hr, this.anna).path("prohibitedProductInUse").asBoolean()).isFalse();
		}
		finally {
			if (column != null) {
				this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
			}
		}
	}

	@Test
	void aSubtypeOfInstanceOfCountsAndAConnectionAndADeletedEntityAnswerNothing() {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = component("HR Portal " + tag);
		String subtype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, true, ?::uuid) RETURNING id::text""", String.class,
				"Runs On " + tag, this.fixture.metatype("Instance Of"));
		int connection = this.api.connection(this.anna, subtype, hr, oracle);
		assertThat(workArea(hr, this.anna).path("prohibitedProductCount").asInt()).isOne();
		JsonNode connectionDetails = workArea(connection, this.anna);
		assertThat(connectionDetails.path("prohibitedProducts")).isEmpty();
		assertThat(connectionDetails.path("prohibitedProductCount").asInt()).isZero();
		delete(hr);
		JsonNode deleted = workArea(hr, this.anna);
		assertThat(deleted.path("deleted").asBoolean()).isTrue();
		assertThat(deleted.path("prohibitedProducts")).isEmpty();
		assertThat(deleted.path("prohibitedProductCount").asInt()).isZero();
	}

	/** how many prohibited SBBs an entity uses and how many are named: 20 are named, beyond that only counted */
	@ParameterizedTest
	@CsvSource({ "19, 19", "20, 20", "21, 20" })
	void atMostTwentyProductsAreNamedByNameAndTheNumberCountsAll(int products, int named) {
		String tag = Api.id().substring(0, 6);
		ObjectNode body = Api.object().put("atomic", true);
		ArrayNode sbbs = body.putArray("entities");
		for (int i = products; i >= 1; i--) {
			sbbs.add(this.fixture.sbbItem("Product " + tag + " " + String.format("%02d", i), "prohibited"));
		}
		List<Integer> ids = new ArrayList<>();
		this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna)).path("items")
			.forEach((item) -> ids.add(item.path("id").asInt()));
		int user = component("Many products " + tag);
		ObjectNode links = Api.object().put("atomic", true);
		ArrayNode connections = links.putArray("connections");
		ids.forEach((id) -> connections.add(Api.object()
			.put("connectionMetatypeId", this.fixture.metatype("Instance Of"))
			.put("sourceId", user)
			.put("targetId", id)));
		this.api.ok(this.api.post("/api/v1/entities/batch", links, this.anna));
		JsonNode details = workArea(user, this.anna);
		assertThat(details.path("prohibitedProducts")).hasSize(named);
		assertThat(details.path("prohibitedProductCount").asInt()).isEqualTo(products);
		List<String> listed = names(details.path("prohibitedProducts"));
		assertThat(listed).isSorted();
		assertThat(listed.get(0)).isEqualTo("Product " + tag + " 01");
	}

	@Test
	void theDiagramViewAndTheSolutionDetailsCarryNoNotice() {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = this.fixture.abb("HR Portal " + tag);
		this.fixture.connection("Instance Of", hr, oracle);
		String viewpoint = this.jdbc.queryForObject("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'",
				String.class);
		String diagram = this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Notice " + tag).put("viewpointId", viewpoint), this.anna)).path("id").asString();
		ObjectNode layout = Api.object();
		layout.putArray("shapes").add(Api.object().put("id", Api.id()).put("entityId", hr).put("x", 0).put("y", 0)
			.put("width", 100).put("height", 60));
		this.api.ok(this.api.put("/api/v1/views/diagrams/" + diagram, layout, this.anna, "\"1\""));
		String view = Api.content(this.api.get("/api/v1/views/diagrams/" + diagram, this.anna));
		assertThat(view).doesNotContain("prohibited");
		String details = Api.content(this.api.get("/api/v1/views/diagrams/" + diagram + "/entities/" + hr, this.anna));
		assertThat(details).doesNotContain("prohibitedProduct");
	}

	@Test
	void aWriteIsNotBlockedByTheNotice() {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = component("HR Portal " + tag);
		this.fixture.connection("Instance Of", hr, oracle);
		ObjectNode item = Api.object().put("externalId", "hr:" + tag).put("name", "HR Portal " + tag)
			.put("metatypeId", this.applicationComponent);
		this.jdbc.update("UPDATE entities SET external_id = ? WHERE id = ?", "hr:" + tag, hr);
		item.put("name", "HR Portal renamed " + tag);
		ObjectNode body = Api.object().put("atomic", true).put("strategy", "upsert");
		body.putArray("entities").add(item);
		this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna));
		assertThat(this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, hr))
			.isEqualTo("HR Portal renamed " + tag);
	}

	// Requirement: Prohibited marker in catalogs

	@Test
	void theCatalogAndThePortalCatalogMarkTheRowThatUsesAProhibitedProduct() {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int postgresql = this.fixture.sbb("PostgreSQL " + tag, "approved");
		int hr = component("HR Portal " + tag);
		int crm = component("CRM " + tag);
		this.fixture.connection("Instance Of", hr, oracle);
		this.fixture.connection("Instance Of", crm, postgresql);
		String catalog = catalog();
		assertThat(row(catalog, hr, this.anna).path("prohibitedProductInUse").asBoolean()).isTrue();
		assertThat(row(catalog, crm, this.anna).path("prohibitedProductInUse").asBoolean()).isFalse();
		JsonNode portalRow = portalRow(catalog, hr, this.portalReader);
		assertThat(portalRow.path("prohibitedProductInUse").asBoolean()).isTrue();
		assertThat(portalRow(catalog, crm, this.portalReader).path("prohibitedProductInUse").asBoolean()).isFalse();
	}

	@Test
	void aCatalogPageOfTwoHundredRowsAsksTheStoreOnceForTheMarker() {
		String tag = Api.id().substring(0, 6);
		ObjectNode body = Api.object().put("atomic", true);
		ArrayNode items = body.putArray("entities");
		for (int i = 0; i < 200; i++) {
			items.add(Api.object().put("name", "Bulk " + tag + " " + String.format("%03d", i)).put("metatypeId",
					this.applicationComponent));
		}
		this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna));
		String catalog = catalog();
		clearInvocations(this.store);
		JsonNode page = this.api.ok(this.api.get("/api/v1/catalogs/" + catalog + "/query?pageSize=200", this.anna));
		assertThat(page.path("rows").size()).isEqualTo(200);
		verify(this.store, times(1)).prohibitedUses(anyCollection(), anyCollection(), any(UUID.class), any(String.class));
	}

	// Requirement: Notice under read restrictions

	@Test
	void aRestrictedStatusShowsNoNoticeWithoutTheReadRoleAndTheNoticeWithIt() {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = component("HR Portal " + tag);
		this.fixture.connection("Instance Of", hr, oracle);
		String catalog = catalog();
		String status = this.fixture.property("SBB Governance Status");
		restrict(status, "enterprise-architect");
		try {
			JsonNode hidden = workArea(hr, this.viewer);
			assertThat(hidden.path("prohibitedProducts")).isEmpty();
			assertThat(hidden.path("prohibitedProductCount").asInt()).isZero();
			assertThat(row(catalog, hr, this.viewer).path("prohibitedProductInUse").asBoolean()).isFalse();
			assertThat(workArea(hr, this.anna).path("prohibitedProductCount").asInt()).isOne();
			assertThat(row(catalog, hr, this.anna).path("prohibitedProductInUse").asBoolean()).isTrue();
		}
		finally {
			unrestrict(status);
		}
	}

	@Test
	void aStatusReadOnlyThroughAnOverrideRoleCountsNothingAndIsNotAudited() {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = component("HR Portal " + tag);
		this.fixture.connection("Instance Of", hr, oracle);
		String status = this.fixture.property("SBB Governance Status");
		restrict(status, "enterprise-architect");
		this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = true WHERE id = 'viewer'");
		try {
			int events = overrideEvents();
			JsonNode details = workArea(hr, this.viewer);
			assertThat(details.path("prohibitedProducts")).isEmpty();
			assertThat(details.path("prohibitedProductCount").asInt()).isZero();
			assertThat(row(catalog(), hr, this.viewer).path("prohibitedProductInUse").asBoolean()).isFalse();
			assertThat(overrideEvents()).isEqualTo(events);
		}
		finally {
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = false WHERE id = 'viewer'");
			unrestrict(status);
		}
	}

	@Test
	void onlyTheProductsInTheReadersScopeAreNamedAndCountedWhenTheStatusIsConnectionScoped() {
		String tag = Api.id().substring(0, 8);
		int inScope = this.fixture.sbb("Sybase 15 " + tag, "prohibited");
		int outside = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = component("HR Portal " + tag);
		this.fixture.connection("Instance Of", hr, inScope);
		this.fixture.connection("Instance Of", hr, outside);
		String status = this.fixture.property("SBB Governance Status");
		// the reader's account is linked to an element that the scoping connection joins to one of the two products
		String actorType = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id::text""",
				String.class, "Scope Actor " + tag);
		String assignment = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection) VALUES ('00000000-0000-0000-0000-000000000001', ?, true)
				RETURNING id::text""", String.class, "Scope Assignment " + tag);
		long person = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.anna.sessionId());
		int actor = this.jdbc.queryForObject("INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, ?) "
				+ "RETURNING id", Integer.class, actorType, "Scope Anna " + tag, person);
		int link = this.jdbc.queryForObject("INSERT INTO entities (metatype_id, name, created_by) VALUES (?::uuid, ?, ?) "
				+ "RETURNING id", Integer.class, assignment, "Scope link " + tag, person);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				link, actor, inScope);
		String previousType = this.jdbc.queryForObject("SELECT person_metatype_id::text FROM visibility_settings",
				String.class);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ?::uuid", actorType);
		this.jdbc.update("UPDATE persons SET entity_id = ? WHERE id = ?", actor, person);
		this.jdbc.update("""
				UPDATE property_definitions SET visibility_mode = 'connection-scoped', scoping_connection_type_id = ?::uuid
				WHERE id = ?::uuid""", assignment, status);
		try {
			JsonNode details = workArea(hr, this.anna);
			assertThat(names(details.path("prohibitedProducts"))).containsExactly("Sybase 15 " + tag);
			assertThat(details.path("prohibitedProductCount").asInt()).isOne();
		}
		finally {
			unrestrict(status);
			this.jdbc.update("UPDATE persons SET entity_id = NULL WHERE id = ?", person);
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ?::uuid", previousType);
		}
	}

	@Test
	void aConnectionScopedStatusOutsideTheReadersScopeIsNotCounted() {
		String tag = Api.id().substring(0, 8);
		int oracle = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = component("HR Portal " + tag);
		this.fixture.connection("Instance Of", hr, oracle);
		String status = this.fixture.property("SBB Governance Status");
		this.jdbc.update("""
				UPDATE property_definitions SET visibility_mode = 'connection-scoped', scoping_connection_type_id = ?::uuid
				WHERE id = ?::uuid""", this.fixture.metatype("Instance Of"), status);
		try {
			assertThat(workArea(hr, this.viewer).path("prohibitedProductCount").asInt()).isZero();
		}
		finally {
			unrestrict(status);
		}
	}

	@Test
	void aStatusRestrictedToTheViewerRoleNamesAllProductsForTheViewerAndNoneForAReaderWithoutTheRole() {
		String tag = Api.id().substring(0, 8);
		int visible = this.fixture.sbb("Sybase 15 " + tag, "prohibited");
		int hidden = this.fixture.sbb("Oracle 11g " + tag, "prohibited");
		int hr = component("HR Portal " + tag);
		this.fixture.connection("Instance Of", hr, visible);
		this.fixture.connection("Instance Of", hr, hidden);
		String status = this.fixture.property("SBB Governance Status");
		restrict(status, "viewer");
		try {
			JsonNode details = workArea(hr, this.viewer);
			assertThat(names(details.path("prohibitedProducts"))).containsExactly("Oracle 11g " + tag,
					"Sybase 15 " + tag);
			assertThat(details.path("prohibitedProductCount").asInt()).isEqualTo(2);
			assertThat(portal(hr, this.portalReader).path("prohibitedProductCount").asInt()).isZero();
		}
		finally {
			unrestrict(status);
		}
	}

	// Requirement: Warning for an SBB without ABB reference

	@Test
	void anSbbWithoutAnAbbShowsTheWarningUntilItImplementsAnActiveAbb() {
		String tag = Api.id().substring(0, 8);
		int sbb = this.fixture.sbb("Legacy FTP Server " + tag, "approved");
		int abb = this.fixture.abb("File Transfer " + tag);
		assertThat(workArea(sbb, this.anna).path("withoutAbbReference").asBoolean()).isTrue();
		assertThat(workArea(abb, this.anna).path("withoutAbbReference").asBoolean()).isFalse();
		this.fixture.connection("Implements", sbb, abb);
		assertThat(workArea(sbb, this.anna).path("withoutAbbReference").asBoolean()).isFalse();
		delete(abb);
		assertThat(workArea(sbb, this.anna).path("withoutAbbReference").asBoolean()).isTrue();
		// the portal never shows it
		assertThat(portal(sbb, this.portalReader).path("withoutAbbReference").asBoolean()).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "sbb_metatype_id", "implements_metatype_id" })
	void withoutTheSbbOrImplementsPartTheWarningIsNotShown(String column) {
		String tag = Api.id().substring(0, 8);
		int sbb = this.fixture.sbb("Part unset " + tag, "approved");
		String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			assertThat(workArea(sbb, this.anna).path("withoutAbbReference").asBoolean()).isFalse();
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
		}
	}

	@Test
	void anImplementsSubtypeConnectionCountsAsAnAbbReference() {
		String tag = Api.id().substring(0, 8);
		int sbb = this.fixture.sbb("Subtype " + tag, "approved");
		int abb = this.fixture.abb("Target ABB " + tag);
		String subtype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, true, ?::uuid) RETURNING id::text""", String.class,
				"Realizes " + tag, this.fixture.metatype("Implements"));
		this.api.connection(this.anna, subtype, sbb, abb);
		assertThat(workArea(sbb, this.anna).path("withoutAbbReference").asBoolean()).isFalse();
	}

	// Requirement: Warning for an empty composition

	@Test
	void aReferenceArchitectureWithoutCompositionShowsTheWarningUntilItIsComposedOfAnActiveAbbOrPattern() {
		String tag = Api.id().substring(0, 8);
		int draft = this.fixture.reference("Draft Platform " + tag, "proposed");
		int abb = this.fixture.abb("API Gateway " + tag);
		int pattern = this.fixture.pattern("Sidecar " + tag);
		assertThat(workArea(draft, this.anna).path("withoutComposition").asBoolean()).isTrue();
		// an ABB, an SBB and a pattern never show it
		assertThat(workArea(abb, this.anna).path("withoutComposition").asBoolean()).isFalse();
		assertThat(workArea(pattern, this.anna).path("withoutComposition").asBoolean()).isFalse();
		assertThat(workArea(this.fixture.sbb("Keycloak " + tag, "approved"), this.anna).path("withoutComposition")
			.asBoolean()).isFalse();
		this.fixture.connection("Composed Of", draft, abb);
		assertThat(workArea(draft, this.anna).path("withoutComposition").asBoolean()).isFalse();
		delete(abb);
		assertThat(workArea(draft, this.anna).path("withoutComposition").asBoolean()).isTrue();
		this.fixture.connection("Composed Of", draft, pattern);
		assertThat(workArea(draft, this.anna).path("withoutComposition").asBoolean()).isFalse();
		delete(pattern);
		assertThat(workArea(draft, this.anna).path("withoutComposition").asBoolean()).isTrue();
		// the portal never shows it
		assertThat(portal(draft, this.portalReader).path("withoutComposition").asBoolean()).isFalse();
	}

	@Test
	void aCompositionOfAnotherKindOnlyDoesNotCountAndASubtypeOfComposedOfDoes() {
		String tag = Api.id().substring(0, 8);
		int reference = this.fixture.reference("Widened " + tag, "proposed");
		int sbb = this.fixture.sbb("Product " + tag, "approved");
		// an organization widened the targets of "Composed Of" to SBBs
		this.jdbc.update("""
				INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id)
				VALUES (?::uuid, 'target', ?::uuid)""", this.fixture.metatype("Composed Of"),
				this.fixture.metatype("Solution Building Block"));
		this.fixture.connection("Composed Of", reference, sbb);
		assertThat(workArea(reference, this.anna).path("withoutComposition").asBoolean()).isTrue();
		String subtype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, true, ?::uuid) RETURNING id::text""", String.class,
				"Consists Of " + tag, this.fixture.metatype("Composed Of"));
		this.jdbc.update("""
				INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id)
				VALUES (?::uuid, 'source', ?::uuid), (?::uuid, 'target', ?::uuid)""", subtype,
				this.fixture.metatype("Reference Architecture"), subtype,
				this.fixture.metatype("Architecture Building Block"));
		this.api.connection(this.anna, subtype, reference, this.fixture.abb("Part " + tag));
		assertThat(workArea(reference, this.anna).path("withoutComposition").asBoolean()).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "reference_architecture_metatype_id", "composed_of_metatype_id" })
	void withoutTheReferenceArchitectureOrComposedOfPartTheWarningIsNotShown(String column) {
		String tag = Api.id().substring(0, 8);
		int reference = this.fixture.reference("Part unset " + tag, "proposed");
		String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			assertThat(workArea(reference, this.anna).path("withoutComposition").asBoolean()).isFalse();
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
		}
	}

	@Test
	void aDeletedReferenceArchitectureAnswersFalse() {
		String tag = Api.id().substring(0, 8);
		int reference = this.fixture.reference("Deleted " + tag, "proposed");
		assertThat(workArea(reference, this.anna).path("withoutComposition").asBoolean()).isTrue();
		delete(reference);
		TestSession restorer = new TestPrincipals(this.sessions, this.accounts, this.jdbc)
			.personWithIdpRole("enterprise-architect");
		assertThat(this.api.ok(this.api.get("/api/v1/entities/" + reference + "/details", restorer))
			.path("withoutComposition")
			.asBoolean()).isFalse();
	}

	// helpers

	private int component(String name) {
		return this.api.entity(this.anna, this.applicationComponent, name);
	}

	private JsonNode workArea(int id, TestSession session) {
		return this.api.ok(this.api.get("/api/v1/entities/" + id + "/details", session));
	}

	private JsonNode portal(int id, TestSession session) {
		return this.api.ok(this.api.get("/api/v1/portal/entities/" + id, session));
	}

	private static List<String> names(JsonNode products) {
		return products.valueStream().map((product) -> product.path("name").asString()).toList();
	}

	private String catalog() {
		return this.api.created(this.api.post("/api/v1/catalogs", Api.object()
			.put("name", "Notice catalog " + Api.id())
			.put("primaryMetatypeId", this.applicationComponent)
			.put("scope", "instance"), this.anna)).path("id").asString();
	}

	private JsonNode row(String catalog, int entityId, TestSession session) {
		return findRow(this.api.ok(this.api.get("/api/v1/catalogs/" + catalog + "/query?pageSize=200", session)),
				entityId);
	}

	private JsonNode portalRow(String catalog, int entityId, TestSession session) {
		return findRow(this.api.ok(this.api.get("/api/v1/portal/catalogs/" + catalog + "/query?pageSize=200", session)),
				entityId);
	}

	private static JsonNode findRow(JsonNode page, int entityId) {
		for (JsonNode row : page.path("rows")) {
			if (row.path("entityId").asInt() == entityId) {
				return row;
			}
		}
		throw new AssertionError("no row of " + entityId + " in " + page.path("rows"));
	}

	private void delete(int entity) {
		int version = this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
		MvcTestResult result = this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + entity, null, this.anna,
				"\"" + version + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
	}

	private void restrict(String property, String readRole) {
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", property);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, ?, 'read')",
				property, readRole);
	}

	private void unrestrict(String property) {
		this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", property);
		this.jdbc.update("""
				UPDATE property_definitions SET visibility_mode = 'public', scoping_connection_type_id = NULL
				WHERE id = ?::uuid""", property);
	}

	private int overrideEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'",
				Integer.class);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-notices").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
