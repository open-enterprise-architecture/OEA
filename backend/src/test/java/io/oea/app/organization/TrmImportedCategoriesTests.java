package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.containers.OeaDatabase;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec continuum/trm-categories, requirement "Imported TRM categories" (us-115-trm-categories D4; US-111 AC3): the
 * evaluation criteria, the review date and the assignments stay writable on a category of a package, name,
 * description, parent and deletion are locked. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TrmImportedCategoriesTests extends TrmTestBase {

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

	private void markImported(int id) {
		this.jdbc.update("""
				UPDATE entities SET source_package_id = 'togaf-10-trm', source_package_version = '10.0.0',
				source_package_name = 'TOGAF 10 TRM' WHERE id = ?""", id);
	}

	private int imported(String name) {
		int id = this.trm.category(name, null);
		markImported(id);
		return id;
	}

	private void assertLocked(MvcTestResult result) {
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains("IMPORTED_READ_ONLY");
	}

	@Test
	void anOwnPreferredStandardAndCriteriaAreStoredOnAnImportedCategoryWithTheReviewDate() {
		String tag = tag();
		int category = imported("Imported " + tag);
		int sbb = this.fixture.sbb("Own SBB " + tag, "approved");
		JsonNode current = this.trm.get(category);
		ObjectNode body = this.trm.update(current, sbb, List.of(), List.of());
		body.put("evaluationCriteria", "Own criteria");
		JsonNode saved = this.api.ok(this.api.put(TrmFixture.TRM + "/" + category, body, this.anna,
				"\"" + current.path("version").asInt() + "\""));
		assertThat(saved.path("preferredStandard").path("entityId").asInt()).isEqualTo(sbb);
		assertThat(saved.path("evaluationCriteria").asString()).isEqualTo("Own criteria");
		assertThat(saved.path("lastReviewed").asString()).isEqualTo(LocalDate.now(ZoneOffset.UTC).toString());
		assertThat(saved.path("sourcePackage").path("packageId").asString()).isEqualTo("togaf-10-trm");
	}

	/** the locked field changed by the update */
	@ParameterizedTest
	@ValueSource(strings = { "name", "description" })
	void aRenameOrANewDescriptionOfAnImportedCategoryIsRejectedAndChangesNothing(String field) {
		int category = imported("Locked " + tag());
		JsonNode current = this.trm.get(category);
		ObjectNode body = this.trm.update(current, null, List.of(), List.of());
		body.put(field, "changed");
		MvcTestResult result = this.api.put(TrmFixture.TRM + "/" + category, body, this.anna,
				"\"" + current.path("version").asInt() + "\"");
		assertLocked(result);
		assertThat(this.trm.get(category).path("version").asInt()).isEqualTo(current.path("version").asInt());
	}

	@Test
	void aMoveAndTheDeletionOfAnImportedCategoryAreRejected() {
		String tag = tag();
		int category = imported("Fixed " + tag);
		int target = this.trm.category("Target " + tag, null);
		assertLocked(this.trm.setParent(this.anna, category, target));
		MvcTestResult delete = this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + category, null, this.anna,
				"\"" + this.trm.version(category) + "\"");
		assertLocked(delete);
		assertThat(this.trm.deleted(category)).isFalse();
	}

	@Test
	void removingAnImportedAssignmentIsRejectedAndRemovingAnOwnOneIsStored() {
		String tag = tag();
		int category = imported("Assigned " + tag);
		int packageSbb = this.fixture.sbb("Package SBB " + tag, "approved");
		int ownSbb = this.fixture.sbb("Own SBB " + tag, "approved");
		int packageConnection = this.trm.assignment("Accepted Alternative", category, packageSbb);
		markImported(packageConnection);
		this.trm.assignment("Accepted Alternative", category, ownSbb);
		MvcTestResult rejected = this.trm.assign(category, null, List.of(ownSbb), List.of());
		assertLocked(rejected);
		assertThat(this.trm.deleted(packageConnection)).isFalse();
		this.api.ok(this.trm.assign(category, null, List.of(packageSbb), List.of()));
		assertThat(this.trm.deleted(packageConnection)).isFalse();
		assertThat(this.trm.get(category).path("acceptedAlternativeCount").asInt()).isOne();
	}

	@Test
	void theCriteriaAndTheReviewDateOfAnImportedCategoryAreWritableThroughTheBatchButAnotherPackagePropertyIsNot() {
		String tag = tag();
		int category = imported("Batch " + tag);
		String externalId = "trm:" + tag;
		this.jdbc.update("UPDATE entities SET external_id = ? WHERE id = ?", externalId, category);
		ObjectNode own = Api.object().put("atomic", true);
		own.putArray("entities").add(Api.object().put("externalId", externalId).put("name", "Batch " + tag)
			.put("metatypeId", this.fixture.metatype("TRM Category"))
			.<ObjectNode>set("properties", Api.object().arrayNode()
				.add(this.fixture.property("Evaluation Criteria", "Via the batch"))
				.add(this.fixture.property("Last Reviewed", "2026-01-31"))));
		this.api.ok(this.api.post("/api/v1/entities/batch", own, this.anna));
		JsonNode saved = this.trm.get(category);
		assertThat(saved.path("evaluationCriteria").asString()).isEqualTo("Via the batch");
		assertThat(saved.path("lastReviewed").asString()).isEqualTo("2026-01-31");
		ObjectNode locked = Api.object().put("atomic", true);
		locked.putArray("entities").add(Api.object().put("externalId", externalId).put("name", "Renamed " + tag)
			.put("metatypeId", this.fixture.metatype("TRM Category")));
		assertLocked(this.api.post("/api/v1/entities/batch", locked, this.anna));
	}

	@Test
	void anOwnSubcategoryUnderAnImportedCategoryIsStored() {
		String tag = tag();
		int parent = imported("Package parent " + tag);
		int child = this.trm.category("Own child " + tag, parent);
		assertThat(this.trm.parent(child)).isEqualTo(parent);
		assertThat(this.jdbc.queryForObject("SELECT source_package_id FROM entities WHERE id = ?", String.class, child))
			.isNull();
	}

}
