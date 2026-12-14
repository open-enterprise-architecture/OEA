package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.containers.OeaDatabase;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec continuum/trm-categories (us-115-trm-categories D4, D9): the tree, the create and update operations with their
 * limits, the order of the answers and the incomplete model. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TrmCategoriesTests extends TrmTestBase {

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

	private JsonNode node(JsonNode tree, int id) {
		return tree.path("items").valueStream().filter((n) -> n.path("entityId").asInt() == id).findFirst().orElseThrow();
	}

	private JsonNode tree() {
		return this.api.ok(this.api.get(TrmFixture.TRM, this.viewer));
	}

	// the tree

	@Test
	void theTreeListsParentsBeforeChildrenWithLevelsAndCounts() {
		String tag = tag();
		int root = this.trm.category("A root " + tag, null);
		int child = this.trm.category("A child " + tag, root);
		int grandchild = this.trm.category("A grandchild " + tag, child);
		int sbb = this.fixture.sbb("Keycloak " + tag, "approved");
		int other = this.fixture.sbb("Okta " + tag, "approved");
		this.trm.assignOk(root, sbb, List.of(other), List.of());
		int classified = this.fixture.abb("Classified " + tag);
		int deletedOne = this.fixture.abb("Deleted " + tag);
		this.trm.classify(classified, root);
		this.trm.classify(deletedOne, root);
		this.trm.delete(deletedOne);
		JsonNode tree = tree();
		List<Integer> ids = tree.path("items").valueStream().map((n) -> n.path("entityId").asInt()).toList();
		assertThat(ids.indexOf(root)).isLessThan(ids.indexOf(child));
		assertThat(ids.indexOf(child)).isLessThan(ids.indexOf(grandchild));
		assertThat(node(tree, root).path("level").asInt()).isEqualTo(1);
		assertThat(node(tree, grandchild).path("level").asInt()).isEqualTo(3);
		assertThat(node(tree, grandchild).path("parentEntityId").asInt()).isEqualTo(child);
		assertThat(node(tree, root).path("preferredStandard").path("entityId").asInt()).isEqualTo(sbb);
		assertThat(node(tree, root).path("acceptedAlternativeCount").asInt()).isOne();
		assertThat(node(tree, root).path("deprecatedOptionCount").asInt()).isZero();
		assertThat(node(tree, root).path("classifiedEntityCount").asInt()).as("a deleted classified entity is not counted")
			.isOne();
		assertThat(tree.path("truncated").asBoolean()).isFalse();
		assertThat(tree.path("missingParts")).isEmpty();
	}

	@Test
	void theTreeMarksTheReviewDateAtTheBoundaryOfTwelveMonths() {
		String tag = tag();
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		int stale = this.trm.category("Stale " + tag, null);
		int fresh = this.trm.category("Fresh " + tag, null);
		int never = this.trm.category("Never " + tag, null);
		this.jdbc.update("DELETE FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?::uuid", never,
				this.fixture.property("Last Reviewed"));
		this.trm.reviewed(stale, today.minusMonths(12).minusDays(1).toString());
		this.trm.reviewed(fresh, today.minusMonths(12).toString());
		JsonNode tree = tree();
		assertThat(node(tree, stale).path("stale").asBoolean()).isTrue();
		assertThat(node(tree, fresh).path("stale").asBoolean()).isFalse();
		assertThat(node(tree, never).path("stale").asBoolean()).as("never reviewed is stale").isTrue();
		assertThat(node(tree, never).path("lastReviewed").isNull()).isTrue();
		assertThat(node(tree, fresh).path("lastReviewed").asString()).isEqualTo(today.minusMonths(12).toString());
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "12, 200", "120, 200", "0, 400", "121, 400" })
	void theReviewIntervalIsLimitedToOneToOneHundredTwentyMonths(int months, int status) {
		MvcTestResult result = this.api.get(TrmFixture.TRM + "?staleMonths=" + months, this.viewer);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	@Test
	void theIntervalDecidesWhichCategoryIsStale() {
		int id = this.trm.category("Interval " + tag(), null);
		this.trm.reviewed(id, LocalDate.now(ZoneOffset.UTC).minusMonths(7).toString());
		JsonNode sixMonths = this.api.ok(this.api.get(TrmFixture.TRM + "?staleMonths=6", this.viewer));
		JsonNode twelve = this.api.ok(this.api.get(TrmFixture.TRM + "?staleMonths=12", this.viewer));
		assertThat(node(sixMonths, id).path("stale").asBoolean()).isTrue();
		assertThat(node(twelve, id).path("stale").asBoolean()).isFalse();
	}

	@Test
	void aRestrictedReviewDateAndCriteriaAreNullWithTheFlagAndAuditNothing() {
		int id = this.trm.category("Restricted " + tag(), null);
		String reviewed = this.fixture.property("Last Reviewed");
		String criteria = this.fixture.property("Evaluation Criteria");
		long overrides = events("property-override-access");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id IN (?::uuid, ?::uuid)",
				reviewed, criteria);
		try {
			JsonNode asViewer = this.api.ok(this.api.get(TrmFixture.TRM + "/" + id, this.viewer));
			assertThat(asViewer.path("lastReviewed").isNull()).isTrue();
			assertThat(asViewer.path("lastReviewedRestricted").asBoolean()).isTrue();
			assertThat(asViewer.path("evaluationCriteria").isNull()).isTrue();
			assertThat(asViewer.path("evaluationCriteriaRestricted").asBoolean()).isTrue();
			assertThat(node(tree(), id).path("lastReviewedRestricted").asBoolean()).isTrue();
			assertThat(events("property-override-access")).isEqualTo(overrides);
		}
		finally {
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id IN (?::uuid, ?::uuid)",
					reviewed, criteria);
		}
	}

	private long events(String type) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type LIKE ?", Long.class,
				"%" + type + "%");
	}

	/** the number of nodes: the last valid count and the first one over it */
	@ParameterizedTest
	@CsvSource({ "5000, false, 5000", "5001, true, 5000" })
	void aTreeOfMoreThanFiveThousandCategoriesIsTruncated(int total, boolean truncated, int items) {
		String metatype = this.fixture.metatype("TRM Category");
		int active = this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE metatype_id = ?::uuid AND deleted_at IS NULL",
				Integer.class, metatype);
		String tag = tag();
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?::uuid, 'Bulk ' || ? || ' ' || g, (SELECT min(id) FROM persons) FROM generate_series(1, ?) g""",
				metatype, tag, total - active);
		try {
			JsonNode tree = tree();
			assertThat(tree.path("truncated").asBoolean()).isEqualTo(truncated);
			assertThat(tree.path("items")).hasSize(items);
		}
		finally {
			this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE name LIKE ?",
					"Bulk " + tag + " %");
		}
	}

	// create

	@Test
	void aCreatedCategoryIsAnsweredWithLevelDateAndVersion() {
		int parent = this.trm.category("Parent " + tag(), null);
		MvcTestResult result = this.trm.createCategory("Child " + tag(), parent);
		JsonNode body = this.api.created(result);
		assertThat(body.path("level").asInt()).isEqualTo(2);
		assertThat(body.path("parentEntityId").asInt()).isEqualTo(parent);
		assertThat(Api.etag(result)).isEqualTo("\"" + body.path("version").asInt() + "\"");
		assertThat(this.trm.parent(body.path("entityId").asInt())).isEqualTo(parent);
	}

	/** the length of the name: the last valid and the first invalid value of each side */
	@ParameterizedTest
	@CsvSource({ "1, 201", "255, 201", "0, 400", "256, 400" })
	void theNameOfACategoryIsOneToTwoHundredFiftyFiveCharacters(int length, int status) {
		String name = ("N" + tag() + "x".repeat(300)).substring(0, Math.max(length, 0));
		MvcTestResult result = this.trm.createCategory(name, null);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	@Test
	void aCategoryUnderAnUnknownParentIsRejected() {
		MvcTestResult result = this.trm.createCategory("Orphan " + tag(), 999999999);
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("parentEntityId");
	}

	@Test
	void aViewerCannotCreateOrUpdate() {
		int id = this.trm.category("Viewer " + tag(), null);
		ObjectNode body = Api.object().put("name", "Viewer " + tag()).put("description", "");
		assertThat(Api.status(this.api.post(TrmFixture.TRM, body, this.viewer))).isEqualTo(403);
		JsonNode current = this.trm.get(id);
		assertThat(Api.status(this.api.put(TrmFixture.TRM + "/" + id, this.trm.update(current, null, List.of(), List.of()),
				this.viewer, "\"1\""))).isEqualTo(403);
	}

	// update

	@Test
	void anUnchangedSaveChangesOnlyTheReviewDateWithANewVersion() {
		String tag = tag();
		int id = this.trm.category("Review " + tag, null);
		this.trm.reviewed(id, "2020-01-01");
		JsonNode before = this.trm.get(id);
		int connections = connections();
		JsonNode after = this.api.ok(this.trm.assign(id, null, List.of(), List.of()));
		assertThat(after.path("lastReviewed").asString()).isEqualTo(LocalDate.now(ZoneOffset.UTC).toString());
		assertThat(after.path("version").asInt()).isGreaterThan(before.path("version").asInt());
		assertThat(after.path("name").asString()).isEqualTo(before.path("name").asString());
		assertThat(after.path("stale").asBoolean()).isFalse();
		assertThat(connections()).isEqualTo(connections);
	}

	@Test
	void aSaveRenamesAndStoresTheCriteria() {
		int id = this.trm.category("Before " + tag(), null);
		JsonNode current = this.trm.get(id);
		ObjectNode body = this.trm.update(current, null, List.of(), List.of());
		body.put("name", "After " + tag()).put("description", "Why").put("evaluationCriteria", "Cost, support");
		JsonNode saved = this.api.ok(this.api.put(TrmFixture.TRM + "/" + id, body, this.anna, "\"" + current.path("version").asInt() + "\""));
		assertThat(saved.path("name").asString()).startsWith("After");
		assertThat(saved.path("description").asString()).isEqualTo("Why");
		assertThat(saved.path("evaluationCriteria").asString()).isEqualTo("Cost, support");
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "255, 200", "0, 400", "256, 400" })
	void theNameOfAnUpdateIsOneToTwoHundredFiftyFiveCharacters(int length, int status) {
		int id = this.trm.category("Name " + tag(), null);
		JsonNode current = this.trm.get(id);
		ObjectNode body = this.trm.update(current, null, List.of(), List.of());
		body.put("name", ("U" + tag() + "x".repeat(300)).substring(0, length));
		MvcTestResult result = this.api.put(TrmFixture.TRM + "/" + id, body, this.anna, "\"" + current.path("version").asInt() + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	@ParameterizedTest
	@CsvSource({ "0, 200", "2000, 200", "2001, 400" })
	void theCriteriaAreAtMostTwoThousandCharacters(int length, int status) {
		int id = this.trm.category("Criteria " + tag(), null);
		JsonNode current = this.trm.get(id);
		ObjectNode body = this.trm.update(current, null, List.of(), List.of());
		body.put("evaluationCriteria", "c".repeat(length));
		MvcTestResult result = this.api.put(TrmFixture.TRM + "/" + id, body, this.anna, "\"" + current.path("version").asInt() + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	@ParameterizedTest
	@CsvSource({ "accepted, 100, 200", "accepted, 101, 400", "deprecated, 100, 200", "deprecated, 101, 400" })
	void aListHoldsAtMostOneHundredStandards(String list, int size, int status) {
		int id = this.trm.category("List " + tag(), null);
		// 101 IDs are rejected by the request validation, whatever they name
		List<Integer> sbbs = (status == 200) ? this.trm.sbbs("S" + tag() + "-", size)
				: java.util.stream.IntStream.rangeClosed(1, size).boxed().toList();
		MvcTestResult result = "accepted".equals(list) ? this.trm.assign(id, null, sbbs, List.of())
				: this.trm.assign(id, null, List.of(), sbbs);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
	}

	@Test
	void aDuplicateWithinAListIsRejected() {
		int id = this.trm.category("Dup " + tag(), null);
		int sbb = this.fixture.sbb("Dup SBB " + tag(), "approved");
		JsonNode current = this.trm.get(id);
		ObjectNode body = this.trm.update(current, null, List.of(), List.of());
		body.putArray("acceptedAlternativeIds").add(sbb).add(sbb);
		MvcTestResult result = this.api.put(TrmFixture.TRM + "/" + id, body, this.anna, "\"" + current.path("version").asInt() + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(400);
	}

	@Test
	void anElementThatIsNoSbbIsRejectedNamingTheList() {
		int id = this.trm.category("Target " + tag(), null);
		int abb = this.fixture.abb("Not an SBB " + tag());
		MvcTestResult result = this.trm.assign(id, null, List.of(abb), List.of());
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(result)).containsExactly("acceptedAlternativeIds");
		assertThat(ContinuumFixture.codes(result)).containsExactly("TARGET_NOT_ALLOWED");
	}

	@Test
	void theSameSbbInTwoListsIsRejected() {
		int id = this.trm.category("Twice " + tag(), null);
		int sbb = this.fixture.sbb("Twice SBB " + tag(), "approved");
		MvcTestResult result = this.trm.assign(id, null, List.of(sbb), List.of(sbb));
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly("TRM_SBB_NOT_EXCLUSIVE");
	}

	@Test
	void anAssignmentIsReplacedInOneSaveAndTheOldConnectionIsDeleted() {
		String tag = tag();
		int id = this.trm.category("Replace " + tag, null);
		int first = this.fixture.sbb("First " + tag, "approved");
		int second = this.fixture.sbb("Second " + tag, "approved");
		this.trm.assignOk(id, first, List.of(), List.of());
		JsonNode saved = this.api.ok(this.trm.assign(id, second, List.of(), List.of(first)));
		assertThat(saved.path("preferredStandard").path("entityId").asInt()).isEqualTo(second);
		assertThat(saved.path("deprecatedOptions").get(0).path("entityId").asInt()).isEqualTo(first);
		assertThat(saved.path("deprecatedOptionCount").asInt()).isOne();
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM entity_connections c JOIN entities e ON e.id = c.entity_id
				WHERE c.source_entity_id = ? AND e.deleted_at IS NULL""", Integer.class, id)).isEqualTo(2);
	}

	@Test
	void removingAnAssignmentNeedsTheDeletePermission() {
		String tag = tag();
		int id = this.trm.category("Removal " + tag, null);
		int sbb = this.fixture.sbb("Removal SBB " + tag, "approved");
		this.trm.assignOk(id, sbb, List.of(), List.of());
		MvcTestResult denied = this.trm.assign(this.writer, id, null, List.of(), List.of());
		assertThat(Api.status(denied)).isEqualTo(403);
		assertThat(this.trm.get(id).path("preferredStandard").path("entityId").asInt()).isEqualTo(sbb);
	}

	@Test
	void aMissingVersionIs428AndAStaleOneIs412WithNoChange() {
		int id = this.trm.category("Version " + tag(), null);
		JsonNode current = this.trm.get(id);
		ObjectNode body = this.trm.update(current, null, List.of(), List.of());
		assertThat(Api.status(this.api.put(TrmFixture.TRM + "/" + id, body, this.anna, null))).isEqualTo(428);
		MvcTestResult stale = this.api.put(TrmFixture.TRM + "/" + id, body, this.anna,
				"\"" + (current.path("version").asInt() + 5) + "\"");
		assertThat(Api.status(stale)).isEqualTo(412);
		assertThat(this.trm.get(id).path("version").asInt()).isEqualTo(current.path("version").asInt());
	}

	@Test
	void anUnknownIdAndAnElementThatIsNoCategoryAreNotFound() {
		int abb = this.fixture.abb("No category " + tag());
		assertThat(Api.status(this.api.get(TrmFixture.TRM + "/" + abb, this.viewer))).isEqualTo(404);
		assertThat(Api.status(this.api.get(TrmFixture.TRM + "/999999999", this.viewer))).isEqualTo(404);
		ObjectNode body = Api.object().put("name", "x").put("description", "").put("evaluationCriteria", "");
		body.putNull("preferredStandardId");
		body.putArray("acceptedAlternativeIds");
		body.putArray("deprecatedOptionIds");
		assertThat(Api.status(this.api.put(TrmFixture.TRM + "/" + abb, body, this.anna, "\"1\""))).isEqualTo(404);
	}

	@Test
	void aDeletedCategoryIsNotFound() {
		int id = this.trm.category("Gone " + tag(), null);
		this.trm.delete(id);
		assertThat(Api.status(this.api.get(TrmFixture.TRM + "/" + id, this.viewer))).isEqualTo(404);
	}

	@Test
	void aNotFoundIsAnsweredBeforeAMissingPermissionToRemove() {
		int abb = this.fixture.abb("Order " + tag());
		ObjectNode body = Api.object().put("name", "x").put("description", "").put("evaluationCriteria", "");
		body.putNull("preferredStandardId");
		body.putArray("acceptedAlternativeIds");
		body.putArray("deprecatedOptionIds");
		assertThat(Api.status(this.api.put(TrmFixture.TRM + "/" + abb, body, this.writer, "\"1\""))).isEqualTo(404);
	}

	@Test
	void anOpenIssueBlocksTheUpdateWith409() {
		int id = this.trm.category("Blocked " + tag(), null);
		this.trm.block(id);
		MvcTestResult result = this.trm.assign(id, null, List.of(), List.of());
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(409);
	}

	// deletion

	@Test
	void deletingACategoryDeletesItsSubcategoriesAndConnectionsButNotTheClassifiedEntities() {
		String tag = tag();
		int root = this.trm.category("Cascade " + tag, null);
		List<Integer> children = List.of(this.trm.category("C1 " + tag, root), this.trm.category("C2 " + tag, root),
				this.trm.category("C3 " + tag, root));
		int sbb = this.fixture.sbb("Cascade SBB " + tag, "approved");
		this.trm.assignOk(root, sbb, List.of(), List.of());
		int first = this.fixture.abb("Class 1 " + tag);
		int second = this.fixture.abb("Class 2 " + tag);
		this.trm.classify(first, root);
		this.trm.classify(second, root);
		JsonNode preview = this.api.ok(this.api.get("/api/v1/entities/" + root + "/deletion", this.anna));
		assertThat(preview.path("childCount").asInt()).isEqualTo(3);
		assertThat(preview.path("connectionCount").asInt()).isEqualTo(3);
		this.trm.delete(root);
		assertThat(this.trm.deleted(root)).isTrue();
		children.forEach((child) -> assertThat(this.trm.deleted(child)).isTrue());
		assertThat(this.trm.deleted(first)).isFalse();
		assertThat(this.trm.deleted(second)).isFalse();
		assertThat(this.trm.deleted(sbb)).isFalse();
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM entity_connections c JOIN entities e ON e.id = c.entity_id
				WHERE (c.target_entity_id = ? OR c.source_entity_id = ?) AND e.deleted_at IS NULL""", Integer.class, root, root))
			.isZero();
		this.api.ok(this.api.call(org.springframework.http.HttpMethod.POST, "/api/v1/entities/" + root + "/undelete", null,
				this.anna, "\"" + this.trm.version(root) + "\""));
		assertThat(this.trm.deleted(root)).isFalse();
		children.forEach((child) -> assertThat(this.trm.deleted(child)).isFalse());
		assertThat(node(tree(), children.get(0)).path("level").asInt()).isEqualTo(2);
	}

	private int connections() {
		return this.jdbc.queryForObject("SELECT count(*) FROM entity_connections c JOIN entities e ON e.id = c.entity_id "
				+ "WHERE e.deleted_at IS NULL", Integer.class);
	}

	// the incomplete model

	@ParameterizedTest
	@ValueSource(strings = { "trm_category_metatype_id", "last_reviewed_property_id" })
	void anIncompleteModelAnswersTheReadsWithMissingPartsAndRejectsTheWrites(String column) {
		int id = this.trm.category("Incomplete " + tag(), null);
		String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			String part = "trm_category_metatype_id".equals(column) ? "trmCategory" : "lastReviewed";
			JsonNode list = this.api.ok(this.api.get(TrmFixture.TRM, this.viewer));
			assertThat(list.path("missingParts").valueStream().map(JsonNode::asString)).contains(part);
			if ("trmCategory".equals(part)) {
				assertThat(list.path("items")).isEmpty();
				assertThat(Api.status(this.api.get(TrmFixture.TRM + "/" + id, this.viewer))).isEqualTo(404);
				MvcTestResult create = this.trm.createCategory("Incomplete new " + tag(), null);
				assertThat(Api.status(create)).isEqualTo(422);
				assertThat(ContinuumFixture.codes(create)).containsExactly("CONTINUUM_MODEL_INCOMPLETE");
			}
			else {
				MvcTestResult update = this.trm.assign(id, null, List.of(), List.of());
				assertThat(Api.status(update)).isEqualTo(422);
				assertThat(ContinuumFixture.codes(update)).containsExactly("CONTINUUM_MODEL_INCOMPLETE");
				assertThat(Api.content(update)).contains(part);
			}
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
		}
	}

}
