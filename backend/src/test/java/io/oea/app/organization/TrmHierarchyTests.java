package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.containers.OeaDatabase;
import java.util.ArrayList;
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

/**
 * Spec continuum/trm-categories, requirement "Hierarchy of TRM categories" (us-115-trm-categories D2): the parent of a
 * category is a category, the depth is at most five levels, on setEntityParent, the diagram save, createStructuringAid,
 * createTrmCategory and the restore. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TrmHierarchyTests extends TrmTestBase {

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

	/** a chain of categories of the length, each under the one before; their IDs from the top */
	private List<Integer> chain(String prefix, int length) {
		List<Integer> ids = new ArrayList<>();
		Integer parent = null;
		for (int i = 1; i <= length; i++) {
			parent = this.trm.category(prefix + " L" + i, parent);
			ids.add(parent);
		}
		return ids;
	}

	private void assertRejected(MvcTestResult result, String code) {
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains(code).contains("parentEntityId");
	}

	// the parent of a category is a category

	@Test
	void aCategoryUnderACategoryIsStoredOnEveryPath() {
		String tag = tag();
		int parent = this.trm.category("Parent " + tag, null);
		int viaOperation = this.trm.category("Created " + tag, parent);
		int moved = this.trm.category("Moved " + tag, null);
		this.api.ok(this.trm.setParent(this.anna, moved, parent));
		int saved = this.trm.category("Saved " + tag, null);
		this.api.ok(this.trm.saveParent(saved, parent));
		assertThat(this.trm.parent(viaOperation)).isEqualTo(parent);
		assertThat(this.trm.parent(moved)).isEqualTo(parent);
		assertThat(this.trm.parent(saved)).isEqualTo(parent);
	}

	/** the kind of the child, the kind of the parent and the path */
	@ParameterizedTest
	@CsvSource({ "category, abb, setEntityParent", "abb, category, setEntityParent", "category, aid, setEntityParent",
			"category, abb, saveDiagramView", "abb, category, saveDiagramView" })
	void aParentOfTheWrongKindIsRejectedNamingTheParentAndNothingChanges(String child, String parent, String path) {
		String tag = tag();
		int childId = "category".equals(child) ? this.trm.category("Child " + tag, null) : this.fixture.abb("Child " + tag);
		int parentId = switch (parent) {
			case "category" -> this.trm.category("Parent " + tag, null);
			case "abb" -> this.fixture.abb("Parent " + tag);
			default -> this.api.created(this.trm.structuringAid("Aid " + tag, null)).path("id").asInt();
		};
		MvcTestResult result = "setEntityParent".equals(path) ? this.trm.setParent(this.anna, childId, parentId)
				: this.trm.saveParent(childId, parentId);
		assertRejected(result, "TRM_PARENT_INVALID");
		assertThat(this.trm.parent(childId)).isNull();
	}

	@Test
	void aStructuringAidCreatedUnderACategoryIsRejectedAndOneUnderAnAidIsStored() {
		String tag = tag();
		int category = this.trm.category("Folder parent " + tag, null);
		int aid = this.api.created(this.trm.structuringAid("Aid " + tag, null)).path("id").asInt();
		assertRejected(this.trm.structuringAid("Under category " + tag, category), "TRM_PARENT_INVALID");
		assertThat(Api.status(this.trm.structuringAid("Under aid " + tag, aid))).isEqualTo(201);
	}

	@Test
	void aCategoryCreatedUnderAnElementThatIsNoCategoryIsRejected() {
		int abb = this.fixture.abb("Not a category " + tag());
		assertRejected(this.trm.createCategory("Wrong parent " + tag(), abb), "TRM_PARENT_INVALID");
	}

	@Test
	void aDescendantAsParentIsRejectedByTheExistingRule() {
		List<Integer> chain = chain("Cycle " + tag(), 3);
		MvcTestResult result = this.trm.setParent(this.anna, chain.get(0), chain.get(2));
		assertThat(Api.status(result)).isEqualTo(422);
		assertThat(Api.content(result)).doesNotContain("TRM_");
		assertThat(this.trm.parent(chain.get(0))).isNull();
	}

	@Test
	void withoutTheTrmCategoryPartNoTrmRuleApplies() {
		String tag = tag();
		int category = this.trm.category("Free " + tag, null);
		int abb = this.fixture.abb("Free ABB " + tag);
		String saved = this.jdbc.queryForObject("SELECT trm_category_metatype_id::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET trm_category_metatype_id = NULL");
		try {
			this.api.ok(this.trm.setParent(this.anna, abb, category));
			assertThat(this.trm.parent(abb)).isEqualTo(category);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET trm_category_metatype_id = ?::uuid", saved);
		}
	}

	// the depth

	/** the level of the new category: the last valid level and the first one over it */
	@ParameterizedTest
	@CsvSource({ "4, 201", "5, 422" })
	void aCategoryOnTheFifthLevelIsStoredAndOneOnTheSixthIsRejected(int parentLevel, int status) {
		List<Integer> chain = chain("Depth " + tag(), parentLevel);
		MvcTestResult result = this.trm.createCategory("Deep " + tag(), chain.get(parentLevel - 1));
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
		if (status == 422) {
			assertRejected(result, "TRM_DEPTH_EXCEEDED");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "setEntityParent", "saveDiagramView" })
	void aMovedSubtreeReachingTheSixthLevelIsRejectedAndOneReachingTheFifthIsStored(String path) {
		String tag = tag();
		List<Integer> target = chain("Target " + tag, 3);
		List<Integer> subtree = chain("Subtree " + tag, 3);
		MvcTestResult tooDeep = "setEntityParent".equals(path) ? this.trm.setParent(this.anna, subtree.get(0), target.get(2))
				: this.trm.saveParent(subtree.get(0), target.get(2));
		assertRejected(tooDeep, "TRM_DEPTH_EXCEEDED");
		assertThat(this.trm.parent(subtree.get(0))).isNull();
		MvcTestResult fits = "setEntityParent".equals(path) ? this.trm.setParent(this.anna, subtree.get(0), target.get(1))
				: this.trm.saveParent(subtree.get(0), target.get(1));
		assertThat(Api.status(fits)).as(() -> Api.content(fits)).isEqualTo(200);
		assertThat(this.trm.parent(subtree.get(0))).isEqualTo(target.get(1));
	}

	// the restore

	@Test
	void theRestoreOfAChildWhoseParentStaysDeletedPlacesItAtTheTopLevel() {
		String tag = tag();
		int parent = this.trm.category("Gone parent " + tag, null);
		int child = this.trm.category("Orphan " + tag, parent);
		this.trm.delete(child);
		this.trm.delete(parent);
		JsonNode result = this.api.ok(this.trm.undelete(child));
		assertThat(this.trm.deleted(child)).isFalse();
		assertThat(this.trm.parent(child)).isNull();
		assertThat(result.path("movedToTopLevel").valueStream().map(JsonNode::asInt)).contains(child);
	}

	@Test
	void theRestoreOfADeletedSubtreeThatWouldEndOnTheSeventhLevelGoesToTheTopLevel() {
		String tag = tag();
		List<Integer> upper = chain("Upper " + tag, 2);
		int subtreeTop = this.trm.category("Sub1 " + tag, upper.get(1));
		int sub2 = this.trm.category("Sub2 " + tag, subtreeTop);
		int sub3 = this.trm.category("Sub3 " + tag, sub2);
		this.trm.delete(subtreeTop);
		// the upper part moves below a chain of two: its second category is on the fourth level
		List<Integer> below = chain("Below " + tag, 2);
		this.api.ok(this.trm.setParent(this.anna, upper.get(0), below.get(1)));
		JsonNode result = this.api.ok(this.trm.undelete(subtreeTop));
		assertThat(this.trm.deleted(sub3)).isFalse();
		assertThat(this.trm.parent(subtreeTop)).isNull();
		assertThat(result.path("movedToTopLevel").valueStream().map(JsonNode::asInt)).contains(subtreeTop);
	}

	@Test
	void theRestoreOfADeletedCategoryThatEndsOnTheFifthLevelStaysUnderItsParent() {
		String tag = tag();
		List<Integer> upper = chain("Upper " + tag, 2);
		int leaf = this.trm.category("Leaf " + tag, upper.get(1));
		this.trm.delete(leaf);
		List<Integer> below = chain("Below " + tag, 2);
		this.api.ok(this.trm.setParent(this.anna, upper.get(0), below.get(1)));
		// the parent is on the fourth level, the restored leaf on the fifth
		this.api.ok(this.trm.undelete(leaf));
		assertThat(this.trm.parent(leaf)).isEqualTo(upper.get(1));
	}

}
