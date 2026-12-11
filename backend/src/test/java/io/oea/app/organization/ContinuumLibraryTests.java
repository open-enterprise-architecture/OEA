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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec continuum/continuum-library (us-107-continuum-building-blocks D5, D9): the list of the building blocks with its
 * filters, limits and restricted values, and the creation of a building block with its connections. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumLibraryTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String LIST = "/api/v1/continuum/building-blocks";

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

	private ContinuumFixture fixture;

	private TestSession admin;

	private TestSession anna;

	private TestSession franz;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.anna = principals.personWithIdpRole("enterprise-architect");
		this.franz = principals.personWithIdpRole("viewer");
		this.fixture = new ContinuumFixture(this.api, this.jdbc, this.admin, this.anna);
		this.fixture.importPackages();
	}

	// Requirement: Building blocks of the library

	@Test
	void anAbbIsListedUnderItsLevelWithItsRefinedAbbAndAnSbbWithItsImplementedAbbs() {
		String tag = Api.id().substring(0, 8);
		int idp = this.fixture.abb("Identity Provider " + tag, "common-systems", null);
		int iam = this.fixture.abb("Enterprise IAM " + tag, "organization", null);
		this.fixture.connection("Refines", iam, idp);
		int keycloak = this.fixture.sbb("Keycloak " + tag, "approved");
		this.fixture.connection("Implements", keycloak, iam);
		this.fixture.connection("Implements", keycloak, idp);
		JsonNode organization = items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&level="
				+ this.fixture.value("Continuum Level", "organization"), this.franz)));
		assertThat(names(organization)).containsExactly("Enterprise IAM " + tag);
		JsonNode abb = organization.get(0);
		assertThat(abb.path("kind").asString()).isEqualTo("abb");
		assertThat(abb.path("level").path("value").asString()).isEqualTo("organization");
		assertThat(names(abb.path("refines"))).containsExactly("Identity Provider " + tag);
		assertThat(abb.path("refinesCount").asInt()).isEqualTo(1);
		assertThat(abb.path("sourcePackage").isNull()).isTrue();
		assertThat(abb.path("withoutAbbReference").asBoolean()).isFalse();
		assertThat(abb.path("levelRestricted").asBoolean()).isFalse();
		JsonNode sbbs = items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&kind=sbb", this.franz)));
		assertThat(names(sbbs)).containsExactly("Keycloak " + tag);
		JsonNode sbb = sbbs.get(0);
		assertThat(sbb.path("governanceStatus").asString()).isEqualTo("approved");
		assertThat(sbb.path("implementsCount").asInt()).isEqualTo(2);
		assertThat(names(sbb.path("implements"))).containsExactly("Enterprise IAM " + tag, "Identity Provider " + tag);
		assertThat(sbb.path("refines")).isEmpty();
		assertThat(sbb.path("refinesCount").asInt()).isZero();
		assertThat(sbb.path("withoutAbbReference").asBoolean()).isFalse();
	}

	@Test
	void theFiltersKindLevelNoneAndNameAndTheSortOrderApply() {
		String tag = Api.id().substring(0, 8);
		int zeta = this.fixture.abb("Zeta " + tag, "foundation", null);
		int alpha = this.fixture.abb("alpha " + tag, "organization", null);
		int sbb = this.fixture.sbb("Mid " + tag, "acceptable");
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?q=" + tag.toUpperCase(), this.franz)))))
			.containsExactly("alpha " + tag, "Mid " + tag, "Zeta " + tag);
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&kind=abb", this.franz)))))
			.containsExactly("alpha " + tag, "Zeta " + tag);
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&level="
				+ this.fixture.value("Continuum Level", "foundation"), this.franz))))).containsExactly("Zeta " + tag);
		// the SBB has no continuum level
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&level=none", this.franz)))))
			.containsExactly("Mid " + tag);
		assertThat(alpha + zeta + sbb).isPositive();
	}

	@Test
	void aSubtypeIsListedAndADeletedBuildingBlockAndADeletedConnectionAreLeftOut() {
		String tag = Api.id().substring(0, 8);
		String subtype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, is_connection, base_metatype_id)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, false, ?::uuid) RETURNING id::text""", String.class,
				"Pattern ABB " + tag, this.fixture.metatype("Architecture Building Block"));
		String level = this.fixture.property("Continuum Level");
		ObjectNode body = Api.object().put("atomic", true);
		ObjectNode item = Api.object().put("name", "Special " + tag).put("metatypeId", subtype);
		item.putArray("properties").add(this.fixture.property("Continuum Level", "organization"))
			.add(this.fixture.property("Maturity Level", "emerging"))
			.add(this.fixture.property("ABB Governance Status", "approved"));
		body.putArray("entities").add(item);
		int special = this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna)).path("items").get(0)
			.path("id").asInt();
		int abb = this.fixture.abb("Gone " + tag);
		int sbb = this.fixture.sbb("Keeps " + tag, "approved");
		int connection = this.fixture.connection("Implements", sbb, abb);
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&kind=abb", this.franz)))))
			.containsExactly("Gone " + tag, "Special " + tag);
		assertThat(level).isNotNull();
		delete(connection);
		assertThat(items(this.api.ok(this.api.get(LIST + "?q=Keeps " + tag, this.franz))).get(0)
			.path("implementsCount").asInt()).isZero();
		delete(abb);
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&kind=abb", this.franz)))))
			.containsExactly("Special " + tag);
		assertThat(special).isPositive();
	}

	/** the number of implemented ABBs, the listed ones, the number */
	@ParameterizedTest
	@CsvSource({ "20, 20, 20", "21, 20, 21" })
	void atMostTwentyImplementedAbbsAreListedWithTheirNumber(int implemented, int listed, int count) {
		String tag = Api.id().substring(0, 8);
		int sbb = this.fixture.sbb("Wide " + tag, "approved");
		ObjectNode entities = Api.object().put("atomic", true);
		ArrayNode abbs = entities.putArray("entities");
		for (int i = 0; i < implemented; i++) {
			abbs.add(this.fixture.abbItem("Impl " + tag + " " + String.format("%02d", i), "organization", null));
		}
		List<Integer> ids = new ArrayList<>();
		this.api.ok(this.api.post("/api/v1/entities/batch", entities, this.anna)).path("items")
			.forEach((entity) -> ids.add(entity.path("id").asInt()));
		ObjectNode connections = Api.object().put("atomic", true);
		ArrayNode links = connections.putArray("connections");
		ids.forEach((id) -> links.add(Api.object().put("connectionMetatypeId", this.fixture.metatype("Implements"))
			.put("sourceId", sbb).put("targetId", id)));
		this.api.ok(this.api.post("/api/v1/entities/batch", connections, this.anna));
		JsonNode item = items(this.api.ok(this.api.get(LIST + "?q=Wide " + tag, this.franz))).get(0);
		assertThat(item.path("implements")).hasSize(listed);
		assertThat(item.path("implementsCount").asInt()).isEqualTo(count);
	}

	/** the query and the expected status */
	@ParameterizedTest
	@CsvSource({ "pageSize=1, 200", "pageSize=200, 200", "pageSize=0, 400", "pageSize=201, 400", "kind=xyz, 400", "kind=pattern, 200", "kind=referenceArchitecture, 200",
			"level=none, 200", "level=not-an-id, 422" })
	void theParametersHaveTheirLimits(String query, int status) {
		MvcTestResult result = this.api.get(LIST + "?" + query, this.franz);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	@Test
	void theNameFilterTakesOneHundredCharactersAndRefusesOneMore() {
		assertThat(Api.status(this.api.get(LIST + "?q=" + "x".repeat(100), this.franz))).isEqualTo(200);
		assertThat(Api.status(this.api.get(LIST + "?q=" + "x".repeat(101), this.franz))).isEqualTo(400);
	}

	@Test
	void aLevelOfAnotherPropertyGives422NamingTheLevel() {
		MvcTestResult result = this.api.get(LIST + "?level=" + this.fixture.value("SBB Governance Status", "approved"),
				this.franz);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString)).contains("level");
	}

	@Test
	void pagesFollowEachOtherByTheCursorWithoutRepeatingAndAForeignCursorGives400() {
		String tag = Api.id().substring(0, 8);
		for (int i = 0; i < 5; i++) {
			this.fixture.abb("Paged " + tag + " " + i);
		}
		JsonNode first = this.api.ok(this.api.get(LIST + "?q=Paged " + tag + "&pageSize=2", this.franz));
		assertThat(first.path("items")).hasSize(2);
		String cursor = first.path("nextCursor").asString();
		JsonNode second = this.api.ok(this.api.get(LIST + "?q=Paged " + tag + "&pageSize=2&cursor=" + cursor, this.franz));
		JsonNode third = this.api.ok(this.api.get(LIST + "?q=Paged " + tag + "&pageSize=2&cursor="
				+ second.path("nextCursor").asString(), this.franz));
		List<String> all = new ArrayList<>();
		List.of(first, second, third).forEach((page) -> all.addAll(names(page.path("items"))));
		assertThat(all).containsExactly("Paged " + tag + " 0", "Paged " + tag + " 1", "Paged " + tag + " 2",
				"Paged " + tag + " 3", "Paged " + tag + " 4");
		assertThat(third.path("nextCursor").isNull()).isTrue();
		assertThat(Api.status(this.api.get(LIST + "?q=Other&pageSize=2&cursor=" + cursor, this.franz))).isEqualTo(400);
		assertThat(Api.status(this.api.get(LIST + "?cursor=garbage", this.franz))).isEqualTo(400);
	}

	@Test
	void withoutTheBuildingBlockPartsThePageIsEmpty() {
		String abb = this.jdbc.queryForObject("SELECT abb_metatype_id::text FROM continuum_model", String.class);
		String sbb = this.jdbc.queryForObject("SELECT sbb_metatype_id::text FROM continuum_model", String.class);
		this.fixture.abb("Present " + Api.id());
		this.jdbc.update("UPDATE continuum_model SET abb_metatype_id = NULL, sbb_metatype_id = NULL");
		try {
			assertThat(items(this.api.ok(this.api.get(LIST, this.franz)))).isEmpty();
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET abb_metatype_id = ?::uuid, sbb_metatype_id = ?::uuid", abb, sbb);
		}
	}

	@Test
	void aPersonWithoutEntityReadCannotListAndAWriterOnlyCannotEither() {
		TestSession none = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithoutRole();
		assertThat(Api.status(this.api.get(LIST, none))).isEqualTo(403);
		assertThat(Api.status(this.api.get(LIST, this.anna))).isEqualTo(200);
	}

	// Requirement: Restricted values in the library

	@Test
	void aRestrictedLevelIsLeftOutMarkedRestrictedAndCountsAsEmptyForTheFilter() {
		String tag = Api.id().substring(0, 8);
		this.fixture.abb("Hidden " + tag, "organization", null);
		String level = this.fixture.property("Continuum Level");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", level);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, "
				+ "'enterprise-architect', 'read')", level);
		try {
			String organization = this.fixture.value("Continuum Level", "organization");
			assertThat(items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&level=" + organization, this.franz))))
				.isEmpty();
			JsonNode none = items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&level=none", this.franz)));
			assertThat(none).hasSize(1);
			assertThat(none.get(0).path("level").isNull()).isTrue();
			assertThat(none.get(0).path("levelRestricted").asBoolean()).isTrue();
			assertThat(items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&level=" + organization, this.anna))))
				.hasSize(1);
		}
		finally {
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", level);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", level);
		}
	}

	@Test
	void aRestrictedGovernanceStatusIsMarkedRestricted() {
		String tag = Api.id().substring(0, 8);
		this.fixture.sbb("Quiet " + tag, "approved");
		String status = this.fixture.property("SBB Governance Status");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", status);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, "
				+ "'enterprise-architect', 'read')", status);
		try {
			JsonNode item = items(this.api.ok(this.api.get(LIST + "?q=" + tag, this.franz))).get(0);
			assertThat(item.path("governanceStatus").isNull()).isTrue();
			assertThat(item.path("governanceStatusRestricted").asBoolean()).isTrue();
			assertThat(items(this.api.ok(this.api.get(LIST + "?q=" + tag, this.anna))).get(0)
				.path("governanceStatus").asString()).isEqualTo("approved");
		}
		finally {
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", status);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", status);
		}
	}

	@Test
	void aReadThroughAnOverrideRoleWritesOneOverrideEventAndOtherReadsWriteNone() {
		String tag = Api.id().substring(0, 8);
		this.fixture.abb("Override " + tag, "organization", null);
		String level = this.fixture.property("Continuum Level");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", level);
		this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = true WHERE id = 'viewer'");
		try {
			int events = overrideEvents();
			JsonNode item = items(this.api.ok(this.api.get(LIST + "?q=" + tag, this.franz))).get(0);
			assertThat(item.path("level").path("value").asString()).isEqualTo("organization");
			assertThat(overrideEvents()).isEqualTo(events + 1);
			assertThat(this.jdbc.queryForObject("""
					SELECT details ->> 'channel' FROM audit.events WHERE event_type = 'property-override-access'
					ORDER BY id DESC LIMIT 1""", String.class)).isEqualTo("continuum-library");
			this.api.ok(this.api.get(LIST + "?q=nothing-" + tag, this.franz));
			assertThat(overrideEvents()).isEqualTo(events + 1);
		}
		finally {
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = false WHERE id = 'viewer'");
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", level);
		}
	}

	// Requirement: Create a building block

	@Test
	void anAbbIsCreatedWithItsRefinedAbbAndBothAreAuditedWithOneBatchId() {
		String tag = Api.id().substring(0, 8);
		int idp = this.fixture.abb("Identity Provider " + tag, "common-systems", null);
		ObjectNode body = abbBody("Enterprise IAM " + tag, "organization", null);
		body.putArray("refinesIds").add(idp);
		JsonNode created = this.api.created(this.api.post(LIST, body, this.anna));
		int id = created.path("entityId").asInt();
		assertThat(created.path("version").asInt()).isEqualTo(1);
		assertThat(created.path("connectionIds")).hasSize(1);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM entity_connections WHERE source_entity_id = ? AND target_entity_id = ?
				AND entity_id = ?""", Integer.class, id, idp, created.path("connectionIds").get(0).asInt())).isOne();
		List<String> batches = this.jdbc.queryForList("""
				SELECT details ->> 'batchId' FROM audit.events WHERE event_type = 'entity.created'
				AND target_id IN (?, ?)""", String.class, Integer.toString(id),
				created.path("connectionIds").get(0).asString());
		assertThat(batches).hasSize(2).doesNotContainNull();
		assertThat(batches.get(0)).isEqualTo(batches.get(1));
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?q=" + tag + "&level="
				+ this.fixture.value("Continuum Level", "organization"), this.franz))))).containsExactly("Enterprise IAM " + tag);
	}

	@Test
	void anSbbIsCreatedWithTwoNoneAndManyImplementedAbbs() {
		String tag = Api.id().substring(0, 8);
		int iam = this.fixture.abb("IAM " + tag);
		int idp = this.fixture.abb("IdP " + tag);
		ObjectNode body = sbbBody("Keycloak " + tag, "approved");
		body.putArray("implementsIds").add(iam).add(idp);
		addProperty(body, "Vendor", "Red Hat");
		addProperty(body, "Product Version", "23.x");
		JsonNode created = this.api.created(this.api.post(LIST, body, this.anna));
		assertThat(created.path("connectionIds")).hasSize(2);
		assertThat(this.api.created(this.api.post(LIST, sbbBody("Alone " + tag, "approved"), this.anna))
			.path("connectionIds")).isEmpty();
	}

	@Test
	void anAbbWithTheNameOfAnAbbOfAnotherLevelIsCreated() {
		String tag = Api.id().substring(0, 8);
		this.fixture.abb("Identity Provider " + tag, "common-systems", null);
		this.api.created(this.api.post(LIST, abbBody("Identity Provider " + tag, "organization", null), this.anna));
		assertThat(items(this.api.ok(this.api.get(LIST + "?q=Identity Provider " + tag, this.franz)))).hasSize(2);
	}

	@Test
	void theIndustryOfAnIndustryLevelAbbIsRequiredAtItsField() {
		String name = "Banking Core " + Api.id();
		int entities = count("SELECT count(*) FROM entities");
		MvcTestResult rejected = this.api.post(LIST, abbBody(name, "industry", null), this.anna);
		assertThat(Api.status(rejected)).as(() -> Api.content(rejected)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(rejected)).containsExactly("INDUSTRY_REQUIRED");
		assertThat(ContinuumFixture.fields(rejected)).containsExactly("properties[" + this.fixture.property("Industry") + "]");
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(Api.status(this.api.post(LIST, abbBody(name, "industry", "Banking"), this.anna))).isEqualTo(201);
	}

	@Test
	void aMissingMandatoryPropertyIsReportedAtItsField() {
		ObjectNode body = Api.object().put("kind", "sbb").put("name", "No status " + Api.id());
		MvcTestResult result = this.api.post(LIST, body, this.anna);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("MANDATORY_MISSING");
		assertThat(ContinuumFixture.fields(result))
			.containsExactly("properties[" + this.fixture.property("SBB Governance Status") + "]");
	}

	/** the length of the name, the length of the description, the expected status and the field */
	@ParameterizedTest
	@CsvSource({ "255, 2000, 201, -", "256, 10, 422, name", "10, 2001, 422, description", "0, 10, 422, name" })
	void theNameAndTheDescriptionHaveTheirLimits(int name, int description, int status, String field) {
		ObjectNode body = abbBody(name == 0 ? "   " : "n".repeat(name - 6) + Api.id().substring(0, 6), "organization", null);
		body.put("description", "d".repeat(description));
		int entities = count("SELECT count(*) FROM entities");
		MvcTestResult result = this.api.post(LIST, body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(ContinuumFixture.fields(result)).contains(field);
			assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		}
	}

	@Test
	void fiftyImplementedAbbsAreTakenAndFiftyOneAreRefused() {
		ObjectNode entities = Api.object().put("atomic", true);
		ArrayNode items = entities.putArray("entities");
		String tag = Api.id().substring(0, 8);
		for (int i = 0; i < 51; i++) {
			items.add(this.fixture.abbItem("Many " + tag + " " + i, "organization", null));
		}
		List<Integer> ids = new ArrayList<>();
		this.api.ok(this.api.post("/api/v1/entities/batch", entities, this.anna)).path("items")
			.forEach((entity) -> ids.add(entity.path("id").asInt()));
		ObjectNode fifty = sbbBody("Fifty " + tag, "approved");
		ids.subList(0, 50).forEach(fifty.putArray("implementsIds")::add);
		assertThat(this.api.created(this.api.post(LIST, fifty, this.anna)).path("connectionIds")).hasSize(50);
		ObjectNode fiftyOne = sbbBody("Fifty one " + tag, "approved");
		ids.forEach(fiftyOne.putArray("implementsIds")::add);
		assertThat(Api.status(this.api.post(LIST, fiftyOne, this.anna))).isEqualTo(400);
		assertThat(count("SELECT count(*) FROM entities WHERE name = ?", "Fifty one " + tag)).isZero();
	}

	@Test
	void fiftyPropertyValuesAreTakenAndFiftyOneAreRefused() {
		ObjectNode fifty = abbBody("Props " + Api.id(), "organization", null);
		ArrayNode properties = (ArrayNode) fifty.path("properties");
		while (properties.size() < 50) {
			properties.add(Api.object().put("propertyDefId", UUID.randomUUID().toString()).put("value", "x"));
		}
		assertThat(Api.status(this.api.post(LIST, fifty, this.anna))).isEqualTo(201);
		ObjectNode fiftyOne = abbBody("Props one " + Api.id(), "organization", null);
		ArrayNode more = (ArrayNode) fiftyOne.path("properties");
		while (more.size() < 51) {
			more.add(Api.object().put("propertyDefId", UUID.randomUUID().toString()).put("value", "x"));
		}
		assertThat(Api.status(this.api.post(LIST, fiftyOne, this.anna))).isEqualTo(400);
	}

	@Test
	void aDuplicateImplementedAbbGives400() {
		int iam = this.fixture.abb("Twice " + Api.id());
		ObjectNode body = sbbBody("Dup " + Api.id(), "approved");
		body.putArray("implementsIds").add(iam).add(iam);
		MvcTestResult result = this.api.post(LIST, body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(400);
	}

	@Test
	void aTargetThatIsNoActiveAbbIsRejectedAtItsField() {
		String tag = Api.id().substring(0, 8);
		int sbb = this.fixture.sbb("Not an ABB " + tag, "approved");
		int gone = this.fixture.abb("Gone ABB " + tag);
		delete(gone);
		int entities = count("SELECT count(*) FROM entities");
		for (int target : new int[] { sbb, gone, 999999 }) {
			ObjectNode refines = abbBody("Refiner " + tag + target, "organization", null);
			refines.putArray("refinesIds").add(target);
			MvcTestResult result = this.api.post(LIST, refines, this.anna);
			assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
			assertThat(ContinuumFixture.fields(result)).containsExactly("refinesIds[0]");
		}
		ObjectNode implementing = sbbBody("Implementer " + tag, "approved");
		implementing.putArray("implementsIds").add(this.fixture.abb("Fine " + tag)).add(sbb);
		int afterFine = count("SELECT count(*) FROM entities");
		MvcTestResult result = this.api.post(LIST, implementing, this.anna);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(result)).containsExactly("implementsIds[1]");
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(afterFine);
		assertThat(afterFine).isEqualTo(entities + 1);
	}

	@Test
	void aRefinedAbbForAnSbbAndImplementedAbbsForAnAbbAreRejectedAtTheirFields() {
		int iam = this.fixture.abb("Misplaced " + Api.id());
		ObjectNode sbb = sbbBody("Refiner SBB " + Api.id(), "approved");
		sbb.putArray("refinesIds").add(iam);
		MvcTestResult first = this.api.post(LIST, sbb, this.anna);
		assertThat(Api.status(first)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(first)).containsExactly("refinesIds");
		ObjectNode abb = abbBody("Implementer ABB " + Api.id(), "organization", null);
		abb.putArray("implementsIds").add(iam);
		MvcTestResult second = this.api.post(LIST, abb, this.anna);
		assertThat(Api.status(second)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(second)).containsExactly("implementsIds");
	}

	@Test
	void aKindWhosePartIsUnsetAndAConnectionWhosePartIsUnsetAreRejected() {
		String sbb = this.jdbc.queryForObject("SELECT sbb_metatype_id::text FROM continuum_model", String.class);
		String refines = this.jdbc.queryForObject("SELECT refines_metatype_id::text FROM continuum_model", String.class);
		int iam = this.fixture.abb("Unset parts " + Api.id());
		try {
			this.jdbc.update("UPDATE continuum_model SET sbb_metatype_id = NULL");
			MvcTestResult kind = this.api.post(LIST, sbbBody("No kind " + Api.id(), "approved"), this.anna);
			assertThat(Api.status(kind)).isEqualTo(422);
			assertThat(ContinuumFixture.fields(kind)).containsExactly("kind");
			this.jdbc.update("UPDATE continuum_model SET refines_metatype_id = NULL");
			ObjectNode body = abbBody("No refines " + Api.id(), "organization", null);
			body.putArray("refinesIds").add(iam);
			MvcTestResult connection = this.api.post(LIST, body, this.anna);
			assertThat(Api.status(connection)).isEqualTo(422);
			assertThat(ContinuumFixture.fields(connection)).containsExactly("refinesIds");
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET sbb_metatype_id = ?::uuid, refines_metatype_id = ?::uuid", sbb,
					refines);
		}
	}

	/** the number of refined ABBs, and whether it is accepted: 0, 1, 2 and 50 are, 51 is not */
	@ParameterizedTest
	@CsvSource({ "0, 201", "1, 201", "2, 201", "50, 201", "51, 400" })
	void anAbbRefinesZeroToFiftyAbbsInTheOrderOfTheRequest(int count, int status) {
		String tag = Api.id().substring(0, 8);
		List<Integer> ids = abbs(tag, count);
		ObjectNode body = abbBody("Refiner " + tag, "organization", null);
		ArrayNode refines = body.putArray("refinesIds");
		List<Integer> reversed = new ArrayList<>(ids);
		java.util.Collections.reverse(reversed);
		reversed.forEach(refines::add);
		int entities = count("SELECT count(*) FROM entities WHERE name = ?", "Refiner " + tag);
		MvcTestResult result = this.api.post(LIST, body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
		if (status == 201) {
			JsonNode created = Api.body(result);
			assertThat(created.path("connectionIds")).hasSize(count);
			List<Integer> targets = created.path("connectionIds")
				.valueStream()
				.map((connection) -> this.jdbc.queryForObject(
						"SELECT target_entity_id FROM entity_connections WHERE entity_id = ?", Integer.class,
						connection.asInt()))
				.toList();
			assertThat(targets).isEqualTo(reversed);
		}
		else {
			assertThat(count("SELECT count(*) FROM entities WHERE name = ?", "Refiner " + tag)).isEqualTo(entities);
		}
	}

	@Test
	void aDuplicateRefinedAbbGives400AndStoresNothing() {
		String tag = Api.id().substring(0, 8);
		int iam = this.fixture.abb("Twice refined " + tag);
		ObjectNode body = abbBody("Dup refiner " + tag, "organization", null);
		body.putArray("refinesIds").add(iam).add(iam);
		MvcTestResult result = this.api.post(LIST, body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(400);
		assertThat(count("SELECT count(*) FROM entities WHERE name = ?", "Dup refiner " + tag)).isZero();
	}

	@Test
	void aRefinedTargetThatIsNoActiveAbbIsRejectedAtItsPosition() {
		String tag = Api.id().substring(0, 8);
		int fine = this.fixture.abb("Fine target " + tag);
		int sbb = this.fixture.sbb("SBB target " + tag, "approved");
		ObjectNode body = abbBody("Refiner of two " + tag, "organization", null);
		body.putArray("refinesIds").add(fine).add(sbb);
		MvcTestResult result = this.api.post(LIST, body, this.anna);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(result)).containsExactly("refinesIds[1]");
		assertThat(count("SELECT count(*) FROM entities WHERE name = ?", "Refiner of two " + tag)).isZero();
	}

	/** the number of refined ABBs of the listed ABB, and the number of ABBs named: 20 are named, beyond that only counted */
	@ParameterizedTest
	@CsvSource({ "0, 0", "1, 1", "20, 20", "21, 20" })
	void theLibraryNamesAtMostTwentyRefinedAbbsAndCountsAllOfThem(int refined, int named) {
		String tag = Api.id().substring(0, 8);
		List<Integer> ids = abbs(tag, refined);
		int refiner = this.fixture.abb("Listed refiner " + tag);
		if (!ids.isEmpty()) {
			ObjectNode links = Api.object().put("atomic", true);
			ArrayNode connections = links.putArray("connections");
			ids.forEach((id) -> connections.add(Api.object()
				.put("connectionMetatypeId", this.fixture.metatype("Refines"))
				.put("sourceId", refiner)
				.put("targetId", id)));
			this.api.ok(this.api.post("/api/v1/entities/batch", links, this.anna));
		}
		JsonNode abb = items(this.api.ok(this.api.get(LIST + "?q=Listed refiner " + tag, this.franz))).get(0);
		assertThat(abb.path("refines")).hasSize(named);
		assertThat(abb.path("refinesCount").asInt()).isEqualTo(refined);
	}

	@Test
	void anSbbWithoutAnAbbIsMarkedAndTheMarkFollowsItsImplementsConnections() {
		String tag = Api.id().substring(0, 8);
		int sbb = this.fixture.sbb("Legacy FTP " + tag, "approved");
		int abb = this.fixture.abb("File Transfer " + tag);
		assertThat(withoutAbb("Legacy FTP " + tag)).isTrue();
		assertThat(withoutAbb("File Transfer " + tag)).isFalse();
		int implementsConnection = this.fixture.connection("Implements", sbb, abb);
		assertThat(withoutAbb("Legacy FTP " + tag)).isFalse();
		delete(abb);
		assertThat(withoutAbb("Legacy FTP " + tag)).isTrue();
		assertThat(implementsConnection).isPositive();
	}

	@Test
	void anImportedBuildingBlockCarriesItsPackageAndAnOwnOneDoesNot() {
		String tag = Api.id().substring(0, 8);
		int imported = this.fixture.abb("Imported IdP " + tag, "common-systems", null);
		int own = this.fixture.abb("Own IAM " + tag);
		this.jdbc.update("""
				UPDATE entities SET source_package_id = 'togaf-10-trm', source_package_version = '10.0.0',
				source_package_name = 'TOGAF 10 TRM' WHERE id = ?""", imported);
		JsonNode items = items(this.api.ok(this.api.get(LIST + "?q=" + tag, this.franz)));
		for (JsonNode item : items) {
			if (item.path("entityId").asInt() == imported) {
				assertThat(item.path("sourcePackage").path("packageId").asString()).isEqualTo("togaf-10-trm");
				assertThat(item.path("sourcePackage").path("version").asString()).isEqualTo("10.0.0");
				assertThat(item.path("sourcePackage").path("name").asString()).isEqualTo("TOGAF 10 TRM");
			}
			else {
				assertThat(item.path("entityId").asInt()).isEqualTo(own);
				assertThat(item.path("sourcePackage").isNull()).isTrue();
			}
		}
	}

	@Test
	void aReaderCannotCreateAndNothingIsStored() {
		int entities = count("SELECT count(*) FROM entities");
		MvcTestResult result = this.api.post(LIST, abbBody("Denied " + Api.id(), "organization", null), this.franz);
		assertThat(Api.status(result)).isEqualTo(403);
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
	}

	@Test
	void aValueOfARestrictedPropertyNeedsItsWriteRoleOtherwise403AndNothingIsStored() {
		String property = this.fixture.property("Specifications");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", property);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, "
				+ "'auditor', 'write')", property);
		try {
			int entities = count("SELECT count(*) FROM entities");
			ObjectNode body = abbBody("Restricted " + Api.id(), "organization", null);
			addProperty(body, "Specifications", "secret");
			MvcTestResult result = this.api.post(LIST, body, this.anna);
			assertThat(Api.status(result)).isEqualTo(403);
			assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		}
		finally {
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", property);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", property);
		}
	}

	// helpers

	private ObjectNode abbBody(String name, String level, String industry) {
		ObjectNode body = Api.object().put("kind", "abb").put("name", name);
		ArrayNode properties = body.putArray("properties");
		properties.add(this.fixture.property("Continuum Level", level));
		properties.add(this.fixture.property("Maturity Level", "established"));
		properties.add(this.fixture.property("ABB Governance Status", "proposed"));
		if (industry != null) {
			properties.add(this.fixture.property("Industry", industry));
		}
		return body;
	}

	private ObjectNode sbbBody(String name, String status) {
		ObjectNode body = Api.object().put("kind", "sbb").put("name", name);
		body.putArray("properties").add(this.fixture.property("SBB Governance Status", status));
		return body;
	}

	private void addProperty(ObjectNode body, String property, String value) {
		((ArrayNode) body.path("properties")).add(this.fixture.property(property, value));
	}

	/** creates {@code count} ABBs named after the tag and returns their IDs */
	private List<Integer> abbs(String tag, int count) {
		List<Integer> ids = new ArrayList<>();
		if (count == 0) {
			return ids;
		}
		ObjectNode entities = Api.object().put("atomic", true);
		ArrayNode batch = entities.putArray("entities");
		for (int i = 0; i < count; i++) {
			batch.add(this.fixture.abbItem("Target " + tag + " " + String.format("%02d", i), "organization", null));
		}
		this.api.ok(this.api.post("/api/v1/entities/batch", entities, this.anna)).path("items")
			.forEach((entity) -> ids.add(entity.path("id").asInt()));
		return ids;
	}

	private boolean withoutAbb(String name) {
		return items(this.api.ok(this.api.get(LIST + "?q=" + name, this.franz))).get(0).path("withoutAbbReference")
			.asBoolean();
	}

	private static JsonNode items(JsonNode page) {
		return page.path("items");
	}

	private static List<String> names(JsonNode items) {
		return items.valueStream().map((item) -> item.path("name").asString()).toList();
	}

	private int count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Integer.class, args);
	}

	private int overrideEvents() {
		return count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'");
	}

	private void delete(int entity) {
		int version = this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
		MvcTestResult result = this.api.call(org.springframework.http.HttpMethod.DELETE, "/api/v1/entities/" + entity,
				null, this.anna, "\"" + version + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-library").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
