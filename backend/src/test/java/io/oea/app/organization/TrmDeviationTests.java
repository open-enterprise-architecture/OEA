package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.SqlRecorder;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec continuum/trm-deviation (us-115-trm-categories D5): an entity classified in a category whose instance-of SBB is
 * neither the preferred standard nor an accepted alternative deviates, shown in the entity details, the portal details
 * and the catalogs. Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(SqlRecorder.class)
class TrmDeviationTests extends TrmTestBase {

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

	private TestSession portalReader;

	private String component;

	@BeforeEach
	void portal() {
		this.portalReader = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("portal-reader");
		this.component = this.fixture.metatype("Application Component");
	}

	private static String tag() {
		return Api.id().substring(0, 8);
	}

	private int component(String name) {
		return this.api.entity(this.anna, this.component, name);
	}

	private JsonNode details(int id) {
		return this.api.ok(this.api.get("/api/v1/entities/" + id + "/details", this.anna));
	}

	private JsonNode deviation(int id) {
		return details(id).path("trmDeviation");
	}

	private List<String> names(JsonNode deviation) {
		return deviation.path("categories").valueStream().map((c) -> c.path("name").asString()).toList();
	}

	/** An application classified in the category and an instance of the SBB; its ID. */
	private int use(String name, int category, int sbb) {
		int id = component(name);
		this.trm.classify(id, category);
		this.fixture.connection("Instance Of", id, sbb);
		return id;
	}

	// the rule

	/** the standing of the SBB of the application in the category */
	@ParameterizedTest
	@CsvSource({ "unlisted, true", "deprecated, true", "preferred, false", "accepted, false" })
	void anApplicationDeviatesWhenItsSbbIsNotPreferredOrAccepted(String standing, boolean deviates) {
		String tag = tag();
		int category = this.trm.category("Database " + tag, null);
		int listed = this.fixture.sbb("Listed " + tag, "approved");
		int used = "unlisted".equals(standing) ? this.fixture.sbb("Unlisted " + tag, "approved") : listed;
		switch (standing) {
			case "preferred" -> this.trm.assignOk(category, listed, List.of(), List.of());
			case "accepted" -> this.trm.assignOk(category, null, List.of(listed), List.of());
			case "deprecated" -> {
				int other = this.fixture.sbb("Other " + tag, "approved");
				this.trm.assignOk(category, other, List.of(), List.of(listed));
			}
			default -> {
				int other = this.fixture.sbb("Other " + tag, "approved");
				this.trm.assignOk(category, other, List.of(), List.of());
			}
		}
		int app = use("App " + tag, category, used);
		JsonNode deviation = deviation(app);
		assertThat(deviation.isNull()).isEqualTo(!deviates);
		if (deviates) {
			assertThat(names(deviation)).containsExactly("Database " + tag);
			assertThat(deviation.path("categoryCount").asInt()).isOne();
		}
	}

	@Test
	void aCategoryWithOnlyDeprecatedOptionsProducesNoDeviation() {
		String tag = tag();
		int category = this.trm.category("Only deprecated " + tag, null);
		int sbb = this.fixture.sbb("Old " + tag, "approved");
		this.trm.assignOk(category, null, List.of(), List.of(sbb));
		assertThat(deviation(use("App " + tag, category, sbb)).isNull()).isTrue();
	}

	@Test
	void aStandardSetLaterMakesTheDeviationAppear() {
		String tag = tag();
		int category = this.trm.category("Later " + tag, null);
		int used = this.fixture.sbb("Used " + tag, "approved");
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		int app = use("App " + tag, category, used);
		assertThat(deviation(app).isNull()).isTrue();
		this.trm.assignOk(category, standard, List.of(), List.of());
		assertThat(names(deviation(app))).containsExactly("Later " + tag);
	}

	@Test
	void aDeletedClassificationInstanceOfSbbOrCategoryEndsTheDeviation() {
		String tag = tag();
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		int used = this.fixture.sbb("Used " + tag, "approved");
		for (String what : List.of("classification", "instanceOf", "sbb", "category")) {
			int category = this.trm.sqlCategory("Ends " + what + " " + tag);
			this.trm.sqlConnection("Preferred Standard", category, standard);
			int app = this.trm.sqlCategory("App " + what + " " + tag);
			this.jdbc.update("UPDATE entities SET metatype_id = ?::uuid WHERE id = ?", this.component, app);
			int classification = this.trm.sqlConnection("Classified In", app, category);
			int instanceOf = this.trm.sqlConnection("Instance Of", app, used);
			assertThat(deviation(app).isNull()).as(what + " before").isFalse();
			switch (what) {
				case "classification" -> this.trm.delete(classification);
				case "instanceOf" -> this.trm.delete(instanceOf);
				case "sbb" -> this.trm.delete(used);
				default -> this.trm.delete(category);
			}
			assertThat(deviation(app).isNull()).as(what + " after").isTrue();
			if ("sbb".equals(what)) {
				this.api.ok(this.trm.undelete(used));
			}
		}
	}

	/** the number of deviating categories: the last one that lists all and the first one that cuts */
	@ParameterizedTest
	@CsvSource({ "20, 20, 20", "21, 20, 21" })
	void atMostTwentyCategoriesAreNamedAndAllAreCounted(int categories, int named, int counted) {
		String tag = tag();
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		int used = this.fixture.sbb("Used " + tag, "approved");
		int app = component("App " + tag);
		this.fixture.connection("Instance Of", app, used);
		for (int i = 0; i < categories; i++) {
			int category = this.trm.sqlCategory(String.format("Cat %02d %s", i, tag));
			this.trm.sqlConnection("Preferred Standard", category, standard);
			this.trm.sqlConnection("Classified In", app, category);
		}
		JsonNode deviation = deviation(app);
		assertThat(deviation.path("categories")).hasSize(named);
		assertThat(deviation.path("categoryCount").asInt()).isEqualTo(counted);
	}

	@Test
	void theUnsetPartsOfTheModelProduceNoDeviation() {
		String tag = tag();
		int category = this.trm.category("Unset " + tag, null);
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		int used = this.fixture.sbb("Used " + tag, "approved");
		this.trm.assignOk(category, standard, List.of(), List.of());
		int app = use("App " + tag, category, used);
		assertThat(deviation(app).isNull()).isFalse();
		String saved = this.jdbc.queryForObject("SELECT classified_in_metatype_id::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET classified_in_metatype_id = NULL");
		try {
			assertThat(deviation(app).isNull()).isTrue();
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET classified_in_metatype_id = ?::uuid", saved);
		}
	}

	@Test
	void aWriteOfADeviatingEntityIsNotBlocked() {
		String tag = tag();
		int category = this.trm.category("Unblocked " + tag, null);
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		int used = this.fixture.sbb("Used " + tag, "approved");
		this.trm.assignOk(category, standard, List.of(), List.of());
		int app = use("App " + tag, category, used);
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(Api.object().put("id", app).put("name", "Renamed " + tag)
			.put("metatypeId", this.component).put("expectedVersion", this.trm.version(app)));
		this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna));
	}

	@Test
	void aRestrictedGovernanceStatusChangesNothingAndAuditsNothing() {
		String tag = tag();
		int category = this.trm.category("Status " + tag, null);
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		int used = this.fixture.sbb("Used " + tag, "approved");
		this.trm.assignOk(category, standard, List.of(), List.of());
		int app = use("App " + tag, category, used);
		String status = this.fixture.property("SBB Governance Status");
		long audits = this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Long.class);
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", status);
		try {
			assertThat(this.api.ok(this.api.get("/api/v1/entities/" + app + "/details", this.viewer)).path("trmDeviation")
				.isNull()).as("the deviation does not read the shown status").isFalse();
		}
		finally {
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", status);
		}
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Long.class)).isEqualTo(audits);
	}

	// the portal and the catalogs

	@Test
	void thePortalDetailsAndTheCatalogsShowTheDeviation() {
		String tag = tag();
		int category = this.trm.category("Portal " + tag, null);
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		int used = this.fixture.sbb("Used " + tag, "approved");
		this.trm.assignOk(category, standard, List.of(), List.of());
		int deviating = use("Deviating " + tag, category, used);
		int conforming = use("Conforming " + tag, category, standard);
		JsonNode portal = this.api.ok(this.api.get("/api/v1/portal/entities/" + deviating, this.portalReader));
		assertThat(names(portal.path("trmDeviation"))).containsExactly("Portal " + tag);
		assertThat(this.api.ok(this.api.get("/api/v1/portal/entities/" + conforming, this.portalReader)).path("trmDeviation")
			.isNull()).isTrue();
		String catalog = this.api.created(this.api.post("/api/v1/catalogs", Api.object().put("name", "Trm " + Api.id())
			.put("primaryMetatypeId", this.component).put("scope", "instance"), this.anna)).path("id").asString();
		assertThat(row("/api/v1/catalogs/" + catalog + "/query?pageSize=200", deviating, this.anna).path("trmDeviation")
			.asBoolean()).isTrue();
		assertThat(row("/api/v1/catalogs/" + catalog + "/query?pageSize=200", conforming, this.anna).path("trmDeviation")
			.asBoolean()).isFalse();
		assertThat(row("/api/v1/portal/catalogs/" + catalog + "/query?pageSize=200", deviating, this.portalReader)
			.path("trmDeviation").asBoolean()).isTrue();
		assertThat(row("/api/v1/portal/catalogs/" + catalog + "/query?pageSize=200", conforming, this.portalReader)
			.path("trmDeviation").asBoolean()).isFalse();
	}

	@Test
	void aConnectionAndAnEntityWithoutClassificationNeverDeviate() {
		String tag = tag();
		int category = this.trm.category("Plain " + tag, null);
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		this.trm.assignOk(category, standard, List.of(), List.of());
		int unclassified = component("Unclassified " + tag);
		int used = this.fixture.sbb("Used " + tag, "approved");
		this.fixture.connection("Instance Of", unclassified, used);
		assertThat(deviation(unclassified).isNull()).isTrue();
		int connection = this.trm.assignment("Accepted Alternative", category, used);
		JsonNode details = this.api.ok(this.api.get("/api/v1/entities/" + connection + "/details", this.anna));
		assertThat(details.path("trmDeviation").isNull()).isTrue();
	}

	/** the statements of a catalog page do not grow with its size */
	@Test
	void theNumberOfStatementsOfACatalogPageDoesNotDependOnItsSize() {
		String tag = tag();
		String catalog = this.api.created(this.api.post("/api/v1/catalogs", Api.object().put("name", "Count " + Api.id())
			.put("primaryMetatypeId", this.component).put("scope", "instance"), this.anna)).path("id").asString();
		int category = this.trm.category("Count " + tag, null);
		int standard = this.fixture.sbb("Standard " + tag, "approved");
		this.trm.assignOk(category, standard, List.of(), List.of());
		List<Integer> counts = new ArrayList<>();
		for (int size : List.of(3, 60)) {
			ObjectNode body = Api.object().put("atomic", true);
			ArrayNode items = body.putArray("entities");
			for (int i = 0; i < size; i++) {
				items.add(Api.object().put("name", "Page " + size + " " + tag + " " + String.format("%03d", i))
					.put("metatypeId", this.component));
			}
			this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna));
			SqlRecorder.clear();
			JsonNode page = this.api.ok(this.api.get("/api/v1/catalogs/" + catalog + "/query?pageSize=200", this.anna));
			assertThat(page.path("rows").size()).isGreaterThanOrEqualTo(size);
			counts.add(SqlRecorder.statements().size());
		}
		assertThat(counts.get(1)).isEqualTo(counts.get(0));
	}

	private JsonNode row(String uri, int entityId, TestSession session) {
		for (JsonNode row : this.api.ok(this.api.get(uri, session)).path("rows")) {
			if (row.path("entityId").asInt() == entityId) {
				return row;
			}
		}
		throw new AssertionError("no row of " + entityId);
	}

}
