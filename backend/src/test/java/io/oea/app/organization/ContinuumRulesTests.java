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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec continuum/building-block-rules (us-107-continuum-building-blocks D4, us-108-sbb-governance-protection D8): acyclic
 * refinement, multiple refinement, the rules on restore and the industry of an industry-level ABB, on the batch, createConnection, the diagram
 * save, the restore of a deleted entity, the version restore and the solution deltas. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumRulesTests {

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

	private Api api;

	private ContinuumFixture fixture;

	private TestSession admin;

	private TestSession anna;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.anna = principals.personWithIdpRole("enterprise-architect");
		this.fixture = new ContinuumFixture(this.api, this.jdbc, this.admin, this.anna);
		this.fixture.importPackages();
	}

	// Requirement: Acyclic refinement

	@Test
	void aRefinementThatClosesACycleIsRejectedNamingTheCycleAndStoresNothing() {
		int a = this.fixture.abb("Alpha " + Api.id());
		int b = this.fixture.abb("Beta " + Api.id());
		this.fixture.connection("Refines", b, a);
		int connections = connections();
		MvcTestResult result = this.fixture.connect("Refines", a, b);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("REFINEMENT_CYCLE");
		assertThat(ContinuumFixture.messages(result).get(0)).isEqualTo("Cycle detected: " + name(a) + " → " + name(b)
				+ " → " + name(a));
		assertThat(connections()).isEqualTo(connections);
	}

	@Test
	void anEntityThatRefinesItselfNamesTheEntityTwice() {
		int a = this.fixture.abb("Solo " + Api.id());
		MvcTestResult result = this.fixture.connect("Refines", a, a);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.messages(result).get(0)).isEqualTo("Cycle detected: " + name(a) + " → " + name(a));
	}

	@Test
	void aChainWithoutACycleAndARefinementOfADeletedConnectionAreStored() {
		int a = this.fixture.abb("Root " + Api.id());
		int b = this.fixture.abb("Middle " + Api.id());
		int c = this.fixture.abb("Leaf " + Api.id());
		int deleted = this.fixture.connection("Refines", b, a);
		this.fixture.connection("Refines", c, b);
		assertThat(Api.status(this.fixture.connect("Refines", a, c))).isEqualTo(422);
		// the deleted refinement does not count: the chain breaks at b
		delete(deleted);
		int connection = this.fixture.connection("Refines", a, c);
		assertThat(connection).isPositive();
	}

	/** the number of ABBs of the cycle, and whether the message ends with the ellipsis */
	@ParameterizedTest
	@CsvSource({ "20, false", "21, true" })
	void aLongCycleNamesAtMostTwentyEntities(int size, boolean ellipsis) {
		String prefix = "Link" + Api.id().substring(0, 6) + "-";
		ObjectNode entities = Api.object().put("atomic", true);
		ArrayNode items = entities.putArray("entities");
		for (int i = 0; i < size; i++) {
			items.add(this.fixture.abbItem(prefix + String.format("%02d", i), "organization", null));
		}
		List<Integer> chain = new ArrayList<>();
		this.api.ok(this.api.post("/api/v1/entities/batch", entities, this.anna))
			.path("items")
			.forEach((item) -> chain.add(item.path("id").asInt()));
		ObjectNode links = Api.object().put("atomic", true);
		ArrayNode connections = links.putArray("connections");
		for (int i = 1; i < size; i++) {
			connections.add(connectionItem("Refines", chain.get(i), chain.get(i - 1)));
		}
		this.api.ok(this.api.post("/api/v1/entities/batch", links, this.anna));
		MvcTestResult result = this.fixture.connect("Refines", chain.get(0), chain.get(size - 1));
		assertThat(Api.status(result)).isEqualTo(422);
		String message = ContinuumFixture.messages(result).get(0);
		assertThat(message.startsWith("Cycle detected: ")).isTrue();
		String[] names = message.substring("Cycle detected: ".length()).split(" → ");
		if (ellipsis) {
			assertThat(names).hasSize(21);
			assertThat(names[20]).isEqualTo("…");
		}
		else {
			assertThat(names).hasSize(21);
			assertThat(names[20]).isEqualTo(names[0]);
		}
		assertThat(java.util.Arrays.stream(names).filter((n) -> n.startsWith("Link")).distinct().count())
			.isEqualTo(20);
	}

	@Test
	void anAtomicBatchWithBothHalvesOfACycleNamesTheSecondConnectionAndStoresNothing() {
		int a = this.fixture.abb("Atom A " + Api.id());
		int b = this.fixture.abb("Atom B " + Api.id());
		int connections = connections();
		ObjectNode body = Api.object().put("atomic", true);
		ArrayNode items = body.putArray("connections");
		items.add(connectionItem("Refines", b, a));
		items.add(connectionItem("Refines", a, b));
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("REFINEMENT_CYCLE");
		assertThat(ContinuumFixture.fields(result).get(0)).startsWith("connections[1]");
		assertThat(connections()).isEqualTo(connections);
	}

	@Test
	void aNonAtomicBatchStoresTheFirstHalfAndFailsTheSecond() {
		int a = this.fixture.abb("Part A " + Api.id());
		int b = this.fixture.abb("Part B " + Api.id());
		int connections = connections();
		ObjectNode body = Api.object().put("atomic", false);
		ArrayNode items = body.putArray("connections");
		items.add(connectionItem("Refines", b, a));
		items.add(connectionItem("Refines", a, b));
		JsonNode result = this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna));
		assertThat(result.path("items").get(0).path("status").asString()).isEqualTo("created");
		assertThat(result.path("items").get(1).path("status").asString()).isEqualTo("error");
		assertThat(result.path("items").get(1).path("errors").get(0).path("code").asString())
			.isEqualTo("REFINEMENT_CYCLE");
		assertThat(connections()).isEqualTo(connections + 1);
	}

	@Test
	void theConnectionOperationRejectsACycleOnTheTarget() {
		int a = this.fixture.abb("Op A " + Api.id());
		int b = this.fixture.abb("Op B " + Api.id());
		this.fixture.connection("Refines", b, a);
		ObjectNode body = Api.object().put("connectionMetatypeId", this.fixture.metatype("Refines"))
			.put("sourceId", a).put("targetId", b);
		MvcTestResult result = this.api.post("/api/v1/connections", body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("REFINEMENT_CYCLE");
		assertThat(ContinuumFixture.fields(result)).contains("targetId");
	}

	@Test
	void theDiagramSaveRejectsACycleNamingTheNewConnectionAndStoresNothing() {
		int a = this.fixture.abb("Canvas A " + Api.id());
		int b = this.fixture.abb("Canvas B " + Api.id());
		this.fixture.connection("Refines", b, a);
		String diagram = diagram();
		ObjectNode body = layout();
		String shapeA = shape(body, a, 0, 0);
		String shapeB = shape(body, b, 200, 0);
		newConnection(body, "Refines", shapeA, shapeB);
		MvcTestResult result = save(diagram, body);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("REFINEMENT_CYCLE");
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
			.anyMatch((field) -> field.startsWith("newConnections[0]"));
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE diagram_id = ?::uuid",
				Integer.class, diagram)).isZero();
	}

	@Test
	void twoNewConnectionsOfOneSaveThatCloseACycleTogetherAreRejectedAtTheSecond() {
		int a = this.fixture.abb("Twin A " + Api.id());
		int b = this.fixture.abb("Twin B " + Api.id());
		String diagram = diagram();
		ObjectNode body = layout();
		String shapeA = shape(body, a, 0, 0);
		String shapeB = shape(body, b, 200, 0);
		newConnection(body, "Refines", shapeB, shapeA);
		newConnection(body, "Refines", shapeA, shapeB);
		MvcTestResult result = save(diagram, body);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("REFINEMENT_CYCLE");
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
			.anyMatch((field) -> field.startsWith("newConnections[1]"));
	}

	@Test
	void withoutTheRefinesPartACycleIsStored() {
		int a = this.fixture.abb("Free A " + Api.id());
		int b = this.fixture.abb("Free B " + Api.id());
		this.fixture.connection("Refines", b, a);
		String refines = this.jdbc.queryForObject("SELECT refines_metatype_id::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET refines_metatype_id = NULL");
		try {
			assertThat(this.fixture.connection("Refines", a, b)).isPositive();
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET refines_metatype_id = ?::uuid", refines);
		}
	}

	@Test
	void twoRefinementsRunningInParallelThatCloseACycleLeaveExactlyOne() throws Exception {
		int a = this.fixture.abb("Race A " + Api.id());
		int b = this.fixture.abb("Race B " + Api.id());
		int connections = connections();
		ExecutorService pool = Executors.newFixedThreadPool(2);
		CountDownLatch start = new CountDownLatch(1);
		try {
			Future<Integer> first = pool.submit(() -> {
				start.await();
				return Api.status(this.fixture.connect("Refines", a, b));
			});
			Future<Integer> second = pool.submit(() -> {
				start.await();
				return Api.status(this.fixture.connect("Refines", b, a));
			});
			start.countDown();
			List<Integer> statuses = List.of(first.get(), second.get());
			assertThat(statuses).containsExactlyInAnyOrder(200, 422);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(connections()).isEqualTo(connections + 1);
	}

	// Requirement: Multiple refinement (us-108-sbb-governance-protection D8)

	@Test
	void anEntityRefinesAnyNumberOfEntities() {
		int idp = this.fixture.abb("Identity Provider " + Api.id());
		int auth = this.fixture.abb("Authentication Service " + Api.id());
		int mfa = this.fixture.abb("MFA Identity Provider " + Api.id());
		this.fixture.connection("Refines", mfa, idp);
		assertThat(this.fixture.connection("Refines", mfa, auth)).isPositive();
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM entity_connections c JOIN entities e ON e.id = c.entity_id
				WHERE c.source_entity_id = ? AND e.deleted_at IS NULL AND e.metatype_id = ?::uuid""", Integer.class, mfa,
				this.fixture.metatype("Refines"))).isEqualTo(2);
	}

	/** the paths of the rule: a batch, the operation createConnection and the diagram save */
	@ParameterizedTest
	@ValueSource(strings = { "batch", "createConnection", "diagramSave" })
	void aCycleThroughASecondRefinementIsRejectedNamingTheShortestCycle(String via) {
		int c = this.fixture.abb("Mid C " + Api.id());
		int a = this.fixture.abb("Top A " + Api.id());
		int b = this.fixture.abb("Mid B " + Api.id());
		int d = this.fixture.abb("Low D " + Api.id());
		this.fixture.connection("Refines", c, a);
		this.fixture.connection("Refines", c, b);
		this.fixture.connection("Refines", b, d);
		int connections = connections();
		MvcTestResult result = refine(via, d, c);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("REFINEMENT_CYCLE");
		assertThat(Api.content(result))
			.contains("Cycle detected: " + name(d) + " → " + name(c) + " → " + name(b) + " → " + name(d));
		assertThat(connections()).isEqualTo(connections);
	}

	@ParameterizedTest
	@ValueSource(strings = { "batch", "createConnection", "diagramSave" })
	void aSharedAncestorWithoutACycleIsStored(String via) {
		int a = this.fixture.abb("Shared A " + Api.id());
		int b = this.fixture.abb("Shared B " + Api.id());
		int c = this.fixture.abb("Shared C " + Api.id());
		int d = this.fixture.abb("Shared D " + Api.id());
		this.fixture.connection("Refines", b, a);
		this.fixture.connection("Refines", c, a);
		assertThat(Api.status(refine(via, d, b))).isIn(200, 201);
		assertThat(Api.status(refine(via, d, c))).isIn(200, 201);
	}

	@Test
	void aSecondRefinementIsStoredAtBothSidesOfTheCycleBoundary() {
		// a refines b: the reverse closes a cycle, the same direction through a third entity does not
		int a = this.fixture.abb("Edge A " + Api.id());
		int b = this.fixture.abb("Edge B " + Api.id());
		int c = this.fixture.abb("Edge C " + Api.id());
		this.fixture.connection("Refines", a, b);
		assertThat(Api.status(this.fixture.connect("Refines", b, a))).isEqualTo(422);
		assertThat(this.fixture.connection("Refines", a, c)).isPositive();
		assertThat(this.fixture.connection("Refines", c, b)).isPositive();
	}

	// Requirement: Refinement rules on restore

	@Test
	void theRestoreOfADeletedEntityLeavesTheRefinementThatWouldCloseACycleDeleted() {
		int a = this.fixture.abb("Cascade A " + Api.id());
		int b = this.fixture.abb("Cascade B " + Api.id());
		int c = this.fixture.abb("Cascade C " + Api.id());
		int first = this.fixture.connection("Refines", b, a);
		int second = this.fixture.connection("Refines", c, b);
		delete(b);
		assertThat(deleted(first)).isTrue();
		assertThat(deleted(second)).isTrue();
		this.fixture.connection("Refines", a, c);
		MvcTestResult result = this.api.call(HttpMethod.POST, "/api/v1/entities/" + b + "/undelete", null, this.anna,
				"\"" + version(b) + "\"");
		JsonNode body = this.api.ok(result);
		assertThat(deleted(b)).isFalse();
		assertThat(deleted(first)).isFalse();
		assertThat(deleted(second)).isTrue();
		assertThat(body.path("notRestored").get(0).path("entityId").asInt()).isEqualTo(second);
		assertThat(body.path("notRestored").get(0).path("reason").asString()).isEqualTo("refinement-cycle");
	}

	@Test
	void aSecondRefinementOfACascadeIsRestoredWhenItClosesNoCycle() {
		int b = this.fixture.abb("Second B " + Api.id());
		int c = this.fixture.abb("Second C " + Api.id());
		int z = this.fixture.abb("Second Z " + Api.id());
		int refinesB = this.fixture.connection("Refines", c, b);
		delete(b);
		assertThat(deleted(refinesB)).isTrue();
		// c refines z meanwhile: it may refine b as well
		this.fixture.connection("Refines", c, z);
		JsonNode body = this.api.ok(this.api.call(HttpMethod.POST, "/api/v1/entities/" + b + "/undelete", null,
				this.anna, "\"" + version(b) + "\""));
		assertThat(deleted(b)).isFalse();
		assertThat(deleted(refinesB)).isFalse();
		assertThat(body.path("notRestored")).isEmpty();
	}

	@Test
	void aRefinementRestoredAloneIsRestoredAsASecondOneAndRejectedWhenItClosesACycle() {
		int idp = this.fixture.abb("Alone IdP " + Api.id());
		int auth = this.fixture.abb("Alone Auth " + Api.id());
		int mfa = this.fixture.abb("Alone MFA " + Api.id());
		int deletedRefinement = this.fixture.connection("Refines", mfa, idp);
		delete(deletedRefinement);
		this.fixture.connection("Refines", mfa, auth);
		MvcTestResult second = this.api.call(HttpMethod.POST, "/api/v1/entities/" + deletedRefinement + "/undelete",
				null, this.anna, "\"" + version(deletedRefinement) + "\"");
		assertThat(Api.status(second)).as(() -> Api.content(second)).isEqualTo(200);
		assertThat(deleted(deletedRefinement)).isFalse();
		// a cycle: idp refines other now, so other refining idp would close it
		int other = this.fixture.abb("Alone Other " + Api.id());
		int deletedAgain = this.fixture.connection("Refines", other, idp);
		delete(deletedAgain);
		this.fixture.connection("Refines", idp, other);
		MvcTestResult cycle = this.api.call(HttpMethod.POST, "/api/v1/entities/" + deletedAgain + "/undelete", null,
				this.anna, "\"" + version(deletedAgain) + "\"");
		assertThat(Api.status(cycle)).isEqualTo(422);
		assertThat(Api.content(cycle)).contains("REFINEMENT_CYCLE");
		assertThat(deleted(deletedAgain)).isTrue();
	}

	// Requirement: Industry of an industry-level ABB

	@Test
	void anAbbOnTheIndustryLevelNeedsAnIndustryOnTheBatchAndKeepsItOnUpdate() {
		String name = "Core Banking " + Api.id();
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(this.fixture.abbItem(name, "industry", null));
		MvcTestResult rejected = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(rejected)).as(() -> Api.content(rejected)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(rejected)).containsExactly("INDUSTRY_REQUIRED");
		assertThat(ContinuumFixture.fields(rejected).get(0)).contains("properties[Industry]");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name = ?", Integer.class, name))
			.isZero();
		int id = this.fixture.abb(name, "industry", "Banking");
		// removing the industry is rejected and the value stays
		ObjectNode update = Api.object().put("atomic", true).put("strategy", "upsert");
		ObjectNode item = this.fixture.abbItem(name, "industry", null);
		item.put("externalId", "continuum:" + id);
		this.jdbc.update("UPDATE entities SET external_id = ? WHERE id = ?", "continuum:" + id, id);
		((ArrayNode) item.path("properties")).removeAll();
		((ArrayNode) item.path("properties")).add(this.fixture.property("Industry", ""));
		update.putArray("entities").add(item);
		MvcTestResult removal = this.api.post("/api/v1/entities/batch", update, this.anna);
		assertThat(Api.status(removal)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(removal)).containsExactly("INDUSTRY_REQUIRED");
		assertThat(this.jdbc.queryForObject("""
				SELECT value_text FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?::uuid""",
				String.class, id, this.fixture.property("Industry"))).isEqualTo("Banking");
	}

	@Test
	void editingAProposedAbbOnTheIndustryLevelCannotRemoveTheIndustry() {
		String solution = this.api.created(this.api.post("/api/v1/solutions", Api.object().put("name", "ABB edit " + Api.id()),
				this.anna)).path("id").asString();
		JsonNode delta = this.api.created(this.api.post("/api/v1/solutions/" + solution + "/deltas",
				this.fixture.abbItem("Core Banking " + Api.id(), "industry", "Banking").put("deltaType", "new"), this.anna));
		String path = "/api/v1/solutions/" + solution + "/deltas/" + delta.path("id").asString();
		ObjectNode removal = Api.object().put("name", delta.path("name").asString());
		ArrayNode properties = removal.putArray("properties");
		properties.add(this.fixture.property("Continuum Level", "industry"));
		properties.add(this.fixture.property("Maturity Level", "established"));
		properties.add(this.fixture.property("ABB Governance Status", "proposed"));
		MvcTestResult rejected = this.api.put(path, removal, this.anna, "\"1\"");
		assertThat(Api.status(rejected)).as(() -> Api.content(rejected)).isEqualTo(422);
		assertThat(Api.content(rejected)).contains("INDUSTRY_REQUIRED");
		properties.add(this.fixture.property("Industry", "Banking"));
		assertThat(Api.status(this.api.put(path, removal, this.anna, "\"1\""))).isEqualTo(200);
	}

	/** the level of an ABB without an industry, and whether it is stored */
	@ParameterizedTest
	@CsvSource({ "organization, true", "foundation, true", "common-systems, true", "industry, false" })
	void onlyTheIndustryLevelNeedsAnIndustry(String level, boolean stored) {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(this.fixture.abbItem("Level " + level + " " + Api.id(), level, null));
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).isEqualTo(stored ? 200 : 422);
	}

	@Test
	void anSbbOnTheIndustryLevelNeedsNoIndustry() {
		ObjectNode item = this.fixture.sbbItem("Industry SBB " + Api.id(), "approved");
		((ArrayNode) item.path("properties")).add(this.fixture.property("Continuum Level", "industry"));
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(item);
		assertThat(Api.status(this.api.post("/api/v1/entities/batch", body, this.anna))).isEqualTo(200);
	}

	@Test
	void withoutTheIndustryLevelPartTheRuleDoesNotApply() {
		String value = this.jdbc.queryForObject("SELECT industry_level_value_id::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET industry_level_value_id = NULL");
		try {
			ObjectNode body = Api.object().put("atomic", true);
			body.putArray("entities").add(this.fixture.abbItem("No rule " + Api.id(), "industry", null));
			assertThat(Api.status(this.api.post("/api/v1/entities/batch", body, this.anna))).isEqualTo(200);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET industry_level_value_id = ?::uuid", value);
		}
	}

	@Test
	void aNewAbbOnTheCanvasWithoutIndustryIsRejectedNamingTheNewEntity() {
		String diagram = diagram();
		ObjectNode body = layout();
		String key = Api.id();
		ObjectNode entity = this.fixture.abbItem("Canvas Banking " + Api.id(), "industry", null);
		entity.put("key", key);
		body.putArray("newEntities").add(entity);
		ObjectNode shape = Api.object().put("id", Api.id()).put("newEntityKey", key).put("x", BigDecimal.ZERO)
			.put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(100)).put("height", BigDecimal.valueOf(60));
		((ArrayNode) body.path("shapes")).add(shape);
		MvcTestResult result = save(diagram, body);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("INDUSTRY_REQUIRED");
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
			.anyMatch((field) -> field.startsWith("newEntities[0]"));
	}

	@Test
	void aDeltaOfAnAbbOnTheIndustryLevelWithoutIndustryIsRejectedAndNoDeltaIsStored() {
		String solution = this.api.created(this.api.post("/api/v1/solutions",
				Api.object().put("name", "Industry delta " + Api.id()), this.anna)).path("id").asString();
		ObjectNode delta = Api.object().put("deltaType", "new")
			.put("metatypeId", this.fixture.metatype("Architecture Building Block"))
			.put("name", "Delta Banking " + Api.id());
		ArrayNode properties = delta.putArray("properties");
		properties.add(this.fixture.property("Continuum Level", "industry"));
		properties.add(this.fixture.property("Maturity Level", "established"));
		properties.add(this.fixture.property("ABB Governance Status", "proposed"));
		MvcTestResult rejected = this.api.post("/api/v1/solutions/" + solution + "/deltas", delta, this.anna);
		assertThat(Api.status(rejected)).as(() -> Api.content(rejected)).isEqualTo(422);
		assertThat(Api.content(rejected)).contains("Industry");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_deltas WHERE solution_id = ?::uuid",
				Integer.class, solution)).isZero();
		properties.add(this.fixture.property("Industry", "Banking"));
		assertThat(Api.status(this.api.post("/api/v1/solutions/" + solution + "/deltas", delta, this.anna)))
			.isEqualTo(201);
	}

	@Test
	void aVersionRestoreThatWouldLeaveTheIndustryOutIsRejected() {
		String name = "Restore Banking " + Api.id();
		int id = this.fixture.abb(name, "organization", "Banking");
		// version 2: the level becomes "industry" with the industry kept; version 3: the industry is removed by SQL-free
		// means is impossible, so the history is built with the level first and the industry removed in the target
		ObjectNode level = Api.object().put("atomic", true).put("strategy", "upsert");
		this.jdbc.update("UPDATE entities SET external_id = ? WHERE id = ?", "restore:" + id, id);
		ObjectNode item = Api.object().put("name", name).put("externalId", "restore:" + id)
			.put("metatypeId", this.fixture.metatype("Architecture Building Block"));
		item.putArray("properties").add(this.fixture.property("Continuum Level", "industry"));
		level.putArray("entities").add(item);
		this.api.ok(this.api.post("/api/v1/entities/batch", level, this.anna));
		assertThat(version(id)).isEqualTo(2);
		// version 1 had the level "organization" and the industry; restore to it is fine, so first drop the industry
		// from the history by writing version 3 with level organization and no industry
		ObjectNode back = Api.object().put("atomic", true).put("strategy", "upsert");
		ObjectNode backItem = Api.object().put("name", name).put("externalId", "restore:" + id)
			.put("metatypeId", this.fixture.metatype("Architecture Building Block"));
		backItem.putArray("properties")
			.add(this.fixture.property("Continuum Level", "organization"))
			.add(this.fixture.property("Industry", ""));
		back.putArray("entities").add(backItem);
		this.api.ok(this.api.post("/api/v1/entities/batch", back, this.anna));
		assertThat(version(id)).isEqualTo(3);
		// version 2 has the level "industry" and the industry "Banking": restorable. The state of version 3 lacks the
		// industry, and a restore of the level alone to "industry" would leave the industry out: select the field.
		ObjectNode partial = Api.object().put("targetVersion", 2);
		partial.putArray("fields").add(this.fixture.property("Continuum Level"));
		MvcTestResult result = this.api.call(HttpMethod.POST, "/api/v1/entities/" + id + "/restore", partial, this.anna,
				"\"3\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("INDUSTRY_REQUIRED");
		assertThat(version(id)).isEqualTo(3);
	}

	// helpers

	/** A refinement written through the batch, the operation createConnection or the diagram save. */
	private MvcTestResult refine(String via, int source, int target) {
		switch (via) {
			case "batch" -> {
				ObjectNode body = Api.object().put("atomic", true);
				body.putArray("connections").add(connectionItem("Refines", source, target));
				return this.api.post("/api/v1/entities/batch", body, this.anna);
			}
			case "createConnection" -> {
				ObjectNode body = Api.object().put("connectionMetatypeId", this.fixture.metatype("Refines"))
					.put("sourceId", source)
					.put("targetId", target);
				MvcTestResult result = this.api.post("/api/v1/connections", body, this.anna);
				return result;
			}
			default -> {
				String diagram = diagram();
				ObjectNode body = layout();
				String shapeSource = shape(body, source, 0, 0);
				String shapeTarget = shape(body, target, 200, 0);
				newConnection(body, "Refines", shapeSource, shapeTarget);
				return save(diagram, body);
			}
		}
	}

	private ObjectNode connectionItem(String type, int source, int target) {
		return Api.object().put("connectionMetatypeId", this.fixture.metatype(type)).put("sourceId", source)
			.put("targetId", target);
	}

	private int connections() {
		return this.jdbc.queryForObject("SELECT count(*) FROM entity_connections c JOIN entities e ON e.id = c.entity_id "
				+ "WHERE e.deleted_at IS NULL", Integer.class);
	}

	private String name(int entity) {
		return this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, entity);
	}

	private int version(int entity) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
	}

	private boolean deleted(int entity) {
		return this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class,
				entity);
	}

	private void delete(int entity) {
		MvcTestResult result = this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + entity, null, this.anna,
				"\"" + version(entity) + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
	}

	private String diagram() {
		String viewpoint = this.jdbc.queryForObject("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'",
				String.class);
		return this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Continuum " + Api.id()).put("viewpointId", viewpoint), this.anna))
			.path("id")
			.asString();
	}

	private MvcTestResult save(String diagram, ObjectNode body) {
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
		return this.api.put("/api/v1/views/diagrams/" + diagram, body, this.anna, "\"" + version + "\"");
	}

	private ObjectNode layout() {
		ObjectNode body = Api.object();
		body.putArray("shapes");
		return body;
	}

	private String shape(ObjectNode body, int entityId, double x, double y) {
		String id = Api.id();
		((ArrayNode) body.path("shapes")).add(Api.object().put("id", id).put("entityId", entityId)
			.put("x", BigDecimal.valueOf(x)).put("y", BigDecimal.valueOf(y)).put("width", BigDecimal.valueOf(100))
			.put("height", BigDecimal.valueOf(60)));
		return id;
	}

	private void newConnection(ObjectNode body, String type, String sourceShape, String targetShape) {
		String key = Api.id();
		if (!body.has("newConnections")) {
			body.putArray("newConnections");
			body.putArray("edges");
		}
		((ArrayNode) body.path("newConnections"))
			.add(Api.object().put("key", key).put("metatypeId", this.fixture.metatype(type)));
		((ArrayNode) body.path("edges")).add(Api.object().put("id", Api.id()).put("newConnectionKey", key)
			.put("sourceShapeId", sourceShape).put("targetShapeId", targetShape).put("routing", "straight")
			.<ObjectNode>set("points", JsonMapper.shared().createArrayNode()));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-rules").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
