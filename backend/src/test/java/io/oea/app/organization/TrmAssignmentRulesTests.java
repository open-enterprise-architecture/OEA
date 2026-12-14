package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.SqlRecorder;
import io.oea.testsupport.containers.OeaDatabase;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec continuum/trm-categories, requirement "Assignment rules" (us-115-trm-categories D3): one preferred standard per
 * category, an SBB at most once among the three assignment types per category, on the batch, createConnection, the
 * diagram save, the restore of a connection and the restore of an entity. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(SqlRecorder.class)
class TrmAssignmentRulesTests extends TrmTestBase {

	private static final OeaDatabase postgres = database();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		register(registry, postgres, TOKEN_FILE);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private static String tag() {
		return Api.id().substring(0, 8);
	}

	/** The connection of the type written through the path: batch, createConnection or saveDiagramView. */
	private MvcTestResult via(String path, String type, int category, int sbb) {
		return switch (path) {
			case "batch" -> this.trm.connect(type, category, sbb);
			case "createConnection" -> this.api.post("/api/v1/connections",
					Api.object().put("connectionMetatypeId", this.fixture.metatype(type)).put("sourceId", category)
						.put("targetId", sbb),
					this.anna);
			default -> this.trm.saveConnection(type, category, sbb);
		};
	}

	private int activeAssignments(int category) {
		return this.jdbc.queryForObject("""
				SELECT count(*) FROM entity_connections c JOIN entities e ON e.id = c.entity_id
				WHERE c.source_entity_id = ? AND e.deleted_at IS NULL""", Integer.class, category);
	}

	private void assertRejected(MvcTestResult result, String code) {
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains(code);
	}

	// the preferred standard

	@ParameterizedTest
	@CsvSource({ "batch", "createConnection", "saveDiagramView" })
	void aSecondPreferredStandardIsRejectedAndAFirstOneIsStored(String path) {
		String tag = tag();
		int category = this.trm.category("Preferred " + tag, null);
		int first = this.fixture.sbb("First " + tag, "approved");
		int second = this.fixture.sbb("Second " + tag, "approved");
		MvcTestResult stored = via(path, "Preferred Standard", category, first);
		assertThat(Api.status(stored)).as(() -> Api.content(stored)).isIn(200, 201);
		assertThat(activeAssignments(category)).isOne();
		assertRejected(via(path, "Preferred Standard", category, second), "TRM_PREFERRED_NOT_UNIQUE");
		assertThat(activeAssignments(category)).isOne();
	}

	@Test
	void aPreferredStandardIsAcceptedWhenTheEarlierOneIsDeleted() {
		String tag = tag();
		int category = this.trm.category("Replaced " + tag, null);
		int first = this.fixture.sbb("First " + tag, "approved");
		int second = this.fixture.sbb("Second " + tag, "approved");
		int connection = this.trm.assignment("Preferred Standard", category, first);
		this.trm.delete(connection);
		assertThat(Api.status(this.trm.connect("Preferred Standard", category, second))).isEqualTo(200);
	}

	// the exclusivity of the SBB

	/** the two types by which one SBB is assigned to the category, and the path of the second */
	@ParameterizedTest
	@CsvSource({ "Preferred Standard, Accepted Alternative, batch", "Accepted Alternative, Deprecated Option, createConnection",
			"Deprecated Option, Preferred Standard, saveDiagramView", "Accepted Alternative, Accepted Alternative, batch",
			"Deprecated Option, Deprecated Option, createConnection" })
	void theSameSbbTwiceFromOneCategoryIsRejectedOnEveryPath(String firstType, String secondType, String path) {
		String tag = tag();
		int category = this.trm.category("Exclusive " + tag, null);
		int sbb = this.fixture.sbb("Shared " + tag, "approved");
		this.trm.assignment(firstType, category, sbb);
		assertRejected(via(path, secondType, category, sbb), "TRM_SBB_NOT_EXCLUSIVE");
		assertThat(activeAssignments(category)).isOne();
	}

	@Test
	void theSameSbbFromTwoCategoriesIsStored() {
		String tag = tag();
		int sbb = this.fixture.sbb("Shared " + tag, "approved");
		int first = this.trm.category("First cat " + tag, null);
		int second = this.trm.category("Second cat " + tag, null);
		this.trm.assignment("Preferred Standard", first, sbb);
		assertThat(Api.status(this.trm.connect("Preferred Standard", second, sbb))).isEqualTo(200);
	}

	// the restore

	@Test
	void aConnectionRestoredAloneThatBreaksARuleIsRejectedAndStaysDeleted() {
		String tag = tag();
		int category = this.trm.category("Restore " + tag, null);
		int first = this.fixture.sbb("First " + tag, "approved");
		int second = this.fixture.sbb("Second " + tag, "approved");
		int preferred = this.trm.assignment("Preferred Standard", category, first);
		this.trm.delete(preferred);
		this.trm.assignment("Preferred Standard", category, second);
		MvcTestResult unique = this.trm.undelete(preferred);
		assertRejected(unique, "TRM_PREFERRED_NOT_UNIQUE");
		assertThat(this.trm.deleted(preferred)).isTrue();
		int accepted = this.trm.assignment("Accepted Alternative", category, first);
		this.trm.delete(accepted);
		this.trm.assignment("Deprecated Option", category, first);
		MvcTestResult exclusive = this.trm.undelete(accepted);
		assertRejected(exclusive, "TRM_SBB_NOT_EXCLUSIVE");
		assertThat(this.trm.deleted(accepted)).isTrue();
	}

	@Test
	void aConnectionRestoredAloneThatBreaksNoRuleIsRestored() {
		String tag = tag();
		int category = this.trm.category("Restore ok " + tag, null);
		int sbb = this.fixture.sbb("SBB " + tag, "approved");
		int connection = this.trm.assignment("Preferred Standard", category, sbb);
		this.trm.delete(connection);
		this.api.ok(this.trm.undelete(connection));
		assertThat(this.trm.deleted(connection)).isFalse();
	}

	@Test
	void anEntityRestoreLeavesAPreferredAssignmentDeletedThatWouldBeASecondOne() {
		String tag = tag();
		int category = this.trm.category("Cascade " + tag, null);
		int first = this.fixture.sbb("Gone " + tag, "approved");
		int second = this.fixture.sbb("Kept " + tag, "approved");
		int preferred = this.trm.assignment("Preferred Standard", category, first);
		this.trm.delete(first);
		assertThat(this.trm.deleted(preferred)).isTrue();
		this.trm.assignment("Preferred Standard", category, second);
		JsonNode result = this.api.ok(this.trm.undelete(first));
		assertThat(this.trm.deleted(first)).isFalse();
		assertThat(this.trm.deleted(preferred)).isTrue();
		assertThat(result.path("notRestored").get(0).path("entityId").asInt()).isEqualTo(preferred);
		assertThat(result.path("notRestored").get(0).path("reason").asString()).isEqualTo("trm-preferred-not-unique");
	}

	@Test
	void anEntityRestoreLeavesAnAssignmentDeletedThatWouldRepeatAnSbb() {
		String tag = tag();
		int category = this.trm.category("Cascade SBB " + tag, null);
		int sbb = this.fixture.sbb("Twice " + tag, "approved");
		int accepted = this.trm.assignment("Accepted Alternative", category, sbb);
		this.trm.delete(sbb);
		assertThat(this.trm.deleted(accepted)).isTrue();
		// an active connection to the deleted SBB, which no write path creates
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?::uuid, 'Deprecated Option', created_by FROM entities WHERE id = ?""", this.fixture.metatype("Deprecated Option"),
				category);
		int added = this.jdbc.queryForObject("SELECT max(id) FROM entities", Integer.class);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", added,
				category, sbb);
		JsonNode result = this.api.ok(this.trm.undelete(sbb));
		assertThat(this.trm.deleted(sbb)).isFalse();
		assertThat(this.trm.deleted(accepted)).isTrue();
		assertThat(result.path("notRestored").get(0).path("reason").asString()).isEqualTo("trm-sbb-not-exclusive");
	}

	// the cost

	@Test
	void aConnectionOfAnotherTypeRunsNoTrmStatement() {
		String tag = tag();
		int first = this.fixture.abb("Refined " + tag);
		int second = this.fixture.abb("Refining " + tag);
		SqlRecorder.clear();
		this.api.ok(this.fixture.connect("Refines", second, first));
		assertThat(SqlRecorder.statements()).noneMatch((sql) -> sql.contains("pg_advisory_xact_lock(?, ?)"));
		int category = this.trm.category("Cost " + tag, null);
		int sbb = this.fixture.sbb("Cost SBB " + tag, "approved");
		SqlRecorder.clear();
		this.api.ok(this.trm.connect("Preferred Standard", category, sbb));
		assertThat(SqlRecorder.statements()).anyMatch((sql) -> sql.contains("pg_advisory_xact_lock(?, ?)"));
	}

	/** a body that is no TRM write keeps the ordinary answer */
	@Test
	void aClassificationRunsNoAssignmentRule() {
		String tag = tag();
		int category = this.trm.category("Classes " + tag, null);
		int abb = this.fixture.abb("Class ABB " + tag);
		ObjectNode body = Api.object();
		assertThat(body).isEmpty();
		this.trm.classify(abb, category);
		this.trm.classify(this.fixture.abb("Class ABB 2 " + tag), category);
		assertThat(this.api.ok(this.api.get(TrmFixture.TRM + "/" + category, this.viewer)).path("classifiedEntityCount")
			.asInt()).isEqualTo(2);
		assertThat(List.of(abb)).isNotEmpty();
	}

}
