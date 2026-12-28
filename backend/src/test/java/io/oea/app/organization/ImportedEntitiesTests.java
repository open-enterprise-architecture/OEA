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
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
 * Spec continuum/imported-building-blocks (us-108-sbb-governance-protection D4 to D7): the origin marking, the write
 * protection of imported entities and connections on every write path, and the organization's additions that stay
 * writable (ADR-002, ADR-049). The fixture marks an entity as imported by SQL, as the content import of S21 will. Own
 * database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ImportedEntitiesTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CODE = "IMPORTED_READ_ONLY";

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

	private TestSession viewer;

	/** The imported ABB "Identity Provider" of the test with its external ID and name. */
	private record Imported(int id, String externalId, String name) {
	}

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.anna = principals.personWithIdpRole("enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.fixture = new ContinuumFixture(this.api, this.jdbc, this.admin, this.anna);
		this.fixture.importPackages();
		ownerProperty();
	}

	// the origin marking

	@Test
	void anImportedEntityAnswersItsPackageAndAnOwnEntityAnswersNull() {
		Imported idp = importedAbb();
		int own = this.fixture.abb("Own IAM " + Api.id());
		JsonNode details = this.api.ok(this.api.get("/api/v1/entities/" + idp.id() + "/details", this.anna));
		assertThat(details.path("sourcePackage").path("packageId").asString()).isEqualTo("togaf-10-trm");
		assertThat(details.path("sourcePackage").path("version").asString()).isEqualTo("10.0.0");
		assertThat(details.path("sourcePackage").path("name").asString()).isEqualTo("TOGAF 10 TRM");
		assertThat(this.api.ok(this.api.get("/api/v1/entities/" + own + "/details", this.anna)).path("sourcePackage")
			.isNull()).isTrue();
	}

	@Test
	void everyCreatePathCreatesAnOwnEntity() {
		Imported idp = importedAbb();
		String tag = Api.id().substring(0, 8);
		int batch = this.fixture.abb("Batch " + tag);
		int sbb = this.fixture.sbb("SBB " + tag, "approved");
		int connection = this.fixture.connection("Implements", sbb, idp.id());
		ObjectNode body = Api.object().put("connectionMetatypeId", this.fixture.metatype("Instance Of"))
			.put("sourceId", this.fixture.abb("Source " + tag))
			.put("targetId", sbb);
		int viaOperation = this.api.created(this.api.post("/api/v1/connections", body, this.anna)).path("id").asInt();
		ObjectNode block = Api.object().put("kind", "abb").put("name", "Library " + tag);
		ArrayNode properties = block.putArray("properties");
		properties.add(this.fixture.property("Continuum Level", "organization"));
		properties.add(this.fixture.property("Maturity Level", "established"));
		properties.add(this.fixture.property("ABB Governance Status", "proposed"));
		block.putArray("refinesIds").add(idp.id());
		JsonNode created = this.api.created(this.api.post("/api/v1/continuum/building-blocks", block, this.anna));
		int canvas = canvasEntity(tag);
		for (int id : List.of(batch, sbb, connection, viaOperation, created.path("entityId").asInt(),
				created.path("connectionIds").get(0).asInt(), canvas)) {
			assertThat(origin(id)).as("entity " + id).isNull();
		}
		assertThat(origin(idp.id())).isEqualTo("togaf-10-trm");
	}

	// Requirement: Write protection of imported entities

	/** a locked change of an atomic batch: the name, the description, a package value, a package and an own value */
	@ParameterizedTest
	@ValueSource(strings = { "name", "description", "maturity", "maturityAndOwner", "nameAndOwner" })
	void aLockedChangeInAnAtomicBatchIsRejectedNamingTheItemAndChangesNothing(String change) {
		Imported idp = importedAbb();
		State before = state(idp.id());
		long events = events();
		MvcTestResult result = batch(true, lockedItem(idp, change));
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly(CODE);
		assertThat(ContinuumFixture.fields(result).get(0)).startsWith("entities[0]");
		assertThat(ContinuumFixture.messages(result).get(0)).contains(idp.name()).contains("TOGAF 10 TRM");
		assertThat(state(idp.id())).isEqualTo(before);
		assertThat(owner(idp.id())).isNull();
		assertThat(events()).isEqualTo(events);
	}

	@Test
	void aLockedChangeInANonAtomicBatchFailsItsItemAndTheOtherItemsAreWritten() {
		Imported idp = importedAbb();
		State before = state(idp.id());
		String name = "Other " + Api.id();
		MvcTestResult result = batch(false, lockedItem(idp, "name"),
				this.fixture.abbItem(name, "organization", null));
		JsonNode items = this.api.ok(result).path("items");
		assertThat(items.get(0).path("status").asString()).isEqualTo("error");
		assertThat(items.get(0).path("errors").get(0).path("code").asString()).isEqualTo(CODE);
		assertThat(items.get(1).path("status").asString()).isEqualTo("created");
		assertThat(state(idp.id())).isEqualTo(before);
	}

	@Test
	void aLockedChangeOfAnImportedConnectionInABatchIsRejectedNamingTheConnection() {
		Imported idp = importedAbb();
		int mfa = this.fixture.abb("MFA Identity Provider " + Api.id());
		int connection = importedConnection(mfa, idp.id());
		State before = state(connection);
		ObjectNode item = Api.object().put("connectionMetatypeId", this.fixture.metatype("Refines"))
			.put("sourceId", mfa)
			.put("targetId", idp.id())
			.put("externalId", externalId(connection))
			.put("name", "Renamed refinement");
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("connections").add(item);
		MvcTestResult result = this.api.post("/api/v1/entities/batch", body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(result)).containsExactly(CODE);
		assertThat(ContinuumFixture.fields(result).get(0)).startsWith("connections[0]");
		assertThat(state(connection)).isEqualTo(before);
	}

	@Test
	void anUpsertWithTheCurrentDataWritesNoVersionAndNoAuditEvent() {
		Imported idp = importedAbb();
		State before = state(idp.id());
		long events = events();
		JsonNode result = this.api.ok(batch(true, itemOf(idp, idp.name(), "Provides identities", "established", null)));
		assertThat(result.path("items").get(0).path("status").asString()).isEqualTo("unchanged");
		assertThat(state(idp.id())).isEqualTo(before);
		assertThat(events()).isEqualTo(events);
	}

	@Test
	void aDiagramSaveWithALockedChangeIsRejectedNamingTheUpdateBeforeAnotherEntitysVersionConflict() {
		Imported idp = importedAbb();
		int own = this.fixture.abb("Own " + Api.id());
		State before = state(idp.id());
		String diagram = diagram();
		ObjectNode body = layout();
		shape(body, idp.id(), 0, 0);
		shape(body, own, 200, 0);
		ArrayNode updates = body.putArray("entityUpdates");
		updates.add(Api.object().put("entityId", idp.id()).put("expectedVersion", before.version()).put("name", "IdP"));
		updates.add(Api.object().put("entityId", own).put("expectedVersion", 99).put("description", "stale"));
		MvcTestResult result = save(diagram, body);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.content(result)).contains(CODE);
		assertThat(invalidFields(result)).contains("entityUpdates[0].entityId").doesNotContain("entityUpdates[1].entityId");
		assertThat(state(idp.id())).isEqualTo(before);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_shapes WHERE diagram_id = ?::uuid",
				Integer.class, diagram)).isZero();
	}

	@Test
	void aDiagramSaveWithAParentChangeOfAnImportedEntityIsRejectedNamingTheParentChange() {
		Imported idp = importedAbb();
		int container = this.fixture.abb("Container " + Api.id());
		int own = this.fixture.abb("Own " + Api.id());
		State before = state(idp.id());
		String diagram = diagram();
		ObjectNode body = layout();
		shape(body, idp.id(), 0, 0);
		shape(body, container, 200, 0);
		shape(body, own, 400, 0);
		ArrayNode changes = body.putArray("parentChanges");
		changes.add(Api.object().put("entityId", idp.id()).put("expectedVersion", before.version())
			.put("parentEntityId", container));
		changes.add(Api.object().put("entityId", own).put("expectedVersion", 99).put("parentEntityId", container));
		MvcTestResult result = save(diagram, body);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(invalidFields(result)).contains("parentChanges[0].entityId").doesNotContain("parentChanges[1].entityId");
		assertThat(state(idp.id())).isEqualTo(before);
	}

	@Test
	void aDiagramSaveThatOnlyPlacesTheShapesAndWritesOrganizationValuesIsAccepted() {
		Imported idp = importedAbb();
		int own = this.fixture.abb("Own " + Api.id());
		String diagram = diagram();
		ObjectNode body = layout();
		shape(body, idp.id(), 0, 0);
		shape(body, own, 200, 0);
		State before = state(idp.id());
		ArrayNode updates = body.putArray("entityUpdates");
		updates.add(Api.object().put("entityId", idp.id()).put("expectedVersion", before.version())
			.set("properties", ownerValue("IAM Team")));
		MvcTestResult saved = save(diagram, body);
		assertThat(Api.status(saved)).as(() -> Api.content(saved)).isEqualTo(200);
		assertThat(owner(idp.id())).isEqualTo("IAM Team");
		assertThat(state(idp.id()).version()).isEqualTo(before.version() + 1);
		assertThat(state(idp.id()).name()).isEqualTo(idp.name());
		// the shapes of the imported entity move and leave the diagram again
		ObjectNode moved = layout();
		shape(moved, idp.id(), 300, 100);
		assertThat(Api.status(save(diagram, moved))).isEqualTo(200);
		assertThat(Api.status(save(diagram, layout()))).isEqualTo(200);
	}

	@Test
	void theParentOfAnImportedEntityIsLockedButTheCurrentParentIsAccepted() {
		Imported idp = importedAbb();
		int parent = this.fixture.abb("New parent " + Api.id());
		State before = state(idp.id());
		MvcTestResult unchanged = setParent(idp.id(), null, before.version());
		assertThat(Api.status(unchanged)).as(() -> Api.content(unchanged)).isEqualTo(200);
		MvcTestResult rejected = setParent(idp.id(), parent, before.version());
		assertThat(Api.status(rejected)).as(() -> Api.content(rejected)).isEqualTo(422);
		assertThat(errorCodes(rejected)).containsExactly(CODE);
		assertThat(invalidFields(rejected)).containsExactly("entityId");
		assertThat(state(idp.id())).isEqualTo(before);
	}

	@Test
	void anImportedEntityIsTheParentOfAnOwnEntityWithItsCompositionConnection() {
		Imported idp = importedAbb();
		int child = this.fixture.abb("Own child " + Api.id());
		State before = state(idp.id());
		MvcTestResult result = setParent(child, idp.id(), state(child).version());
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
		assertThat(state(idp.id())).isEqualTo(before);
	}

	@Test
	void anAidWithAnImportedChildIsNotDeletedAndItsChildStaysInPlace() {
		int aid = this.api.created(this.api.post("/api/v1/structuring-aids",
				Api.object().put("name", "Aid " + Api.id()), this.anna)).path("id").asInt();
		int child = this.fixture.abb("Child " + Api.id());
		this.api.ok(setParent(child, aid, state(child).version()));
		markImported(child);
		State before = state(child);
		MvcTestResult result = this.api.call(HttpMethod.DELETE, "/api/v1/structuring-aids/" + aid, null, this.anna,
				"\"" + state(aid).version() + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(errorCodes(result)).containsExactly(CODE);
		assertThat(state(child)).isEqualTo(before);
		assertThat(state(aid).deleted()).isFalse();
	}

	@Test
	void deletingAnImportedEntityItsPreviewAndTheDeletionOfAnImportedConnectionAreRejected() {
		Imported idp = importedAbb();
		int mfa = this.fixture.abb("MFA Identity Provider " + Api.id());
		int connection = importedConnection(mfa, idp.id());
		for (int target : new int[] { idp.id(), connection }) {
			State before = state(target);
			MvcTestResult preview = this.api.get("/api/v1/entities/" + target + "/deletion", this.anna);
			assertThat(Api.status(preview)).as(() -> Api.content(preview)).isEqualTo(422);
			assertThat(errorCodes(preview)).containsExactly(CODE);
			MvcTestResult deletion = delete(target, before.version());
			assertThat(Api.status(deletion)).as(() -> Api.content(deletion)).isEqualTo(422);
			assertThat(errorCodes(deletion)).containsExactly(CODE);
			assertThat(invalidFields(deletion)).containsExactly("entityId");
			assertThat(state(target)).isEqualTo(before);
		}
	}

	@Test
	void deletingAnOwnParentWithAnImportedChildNamesTheChildAndDeletesNothing() {
		String name = "Identity Provider " + Api.id();
		int child = this.fixture.abb(name);
		Imported idp = new Imported(child, null, name);
		int parent = this.fixture.abb("Security Domain " + Api.id());
		this.api.ok(setParent(child, parent, state(child).version()));
		markImported(child);
		State before = state(idp.id());
		assertThat(before.parent()).isEqualTo(parent);
		MvcTestResult result = delete(parent, state(parent).version());
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(errorCodes(result)).containsExactly(CODE);
		assertThat(Api.content(result)).contains(idp.name());
		assertThat(state(parent).deleted()).isFalse();
		assertThat(state(idp.id()).deleted()).isFalse();
		MvcTestResult preview = this.api.get("/api/v1/entities/" + parent + "/deletion", this.anna);
		assertThat(Api.status(preview)).isEqualTo(422);
	}

	@Test
	void theChecksOfThePermissionAndOfTheVersionComeBeforeTheProtection() {
		Imported idp = importedAbb();
		int version = state(idp.id()).version();
		assertThat(Api.status(this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + idp.id(), null, this.viewer,
				"\"" + version + "\""))).isEqualTo(403);
		assertThat(Api.status(this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + idp.id(), null, this.anna, null)))
			.isEqualTo(428);
		assertThat(Api.status(delete(idp.id(), version + 5))).isEqualTo(412);
		assertThat(Api.status(delete(idp.id(), version))).isEqualTo(422);
	}

	@Test
	void anImportedEntityWithAnOpenIssueAnswers422AndNot409() {
		Imported idp = importedAbb();
		String solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by)
				VALUES (gen_random_uuid(), ?, (SELECT min(id) FROM persons), (SELECT min(id) FROM persons))
				RETURNING id::text""", String.class, "Issue solution " + Api.id());
		this.jdbc.update("""
				INSERT INTO solution_open_issues (id, solution_id, entity_id, field, kind, kept_value)
				VALUES (gen_random_uuid(), ?::uuid, ?, 'Legacy', 'not-in-metamodel', 'x')""", solution, idp.id());
		MvcTestResult result = delete(idp.id(), state(idp.id()).version());
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		MvcTestResult upsert = batch(true, lockedItem(idp, "name"));
		assertThat(Api.status(upsert)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(upsert)).containsExactly(CODE);
		// an own entity with an open issue still answers 409
		int own = this.fixture.abb("Blocked " + Api.id());
		this.jdbc.update("""
				INSERT INTO solution_open_issues (id, solution_id, entity_id, field, kind, kept_value)
				VALUES (gen_random_uuid(), ?::uuid, ?, 'Legacy', 'not-in-metamodel', 'x')""", solution, own);
		assertThat(Api.status(delete(own, state(own).version()))).isEqualTo(409);
	}

	@Test
	void aDeletedImportedEntityStaysDeletedOnUndeleteAndOnARestoringUpsert() {
		Imported idp = importedAbb();
		this.jdbc.update("UPDATE entities SET source_package_id = NULL, source_package_version = NULL, "
				+ "source_package_name = NULL WHERE id = ?", idp.id());
		assertThat(Api.status(delete(idp.id(), state(idp.id()).version()))).isEqualTo(200);
		markImported(idp.id());
		State before = state(idp.id());
		assertThat(before.deleted()).isTrue();
		MvcTestResult undelete = this.api.call(HttpMethod.POST, "/api/v1/entities/" + idp.id() + "/undelete", null,
				this.anna, "\"" + before.version() + "\"");
		assertThat(Api.status(undelete)).as(() -> Api.content(undelete)).isEqualTo(422);
		assertThat(errorCodes(undelete)).containsExactly(CODE);
		MvcTestResult upsert = batch(true, itemOf(idp, idp.name(), "Provides identities", "established", null));
		assertThat(Api.status(upsert)).as(() -> Api.content(upsert)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(upsert)).containsExactly(CODE);
		assertThat(state(idp.id())).isEqualTo(before);
	}

	@Test
	void aDeletedOwnParentWithAnImportedChildIsNotRestored() {
		String name = "Identity Provider " + Api.id();
		int child = this.fixture.abb(name);
		int parent = this.fixture.abb("Domain " + Api.id());
		this.api.ok(setParent(child, parent, state(child).version()));
		assertThat(Api.status(delete(parent, state(parent).version()))).isEqualTo(200);
		markImported(child);
		MvcTestResult undelete = this.api.call(HttpMethod.POST, "/api/v1/entities/" + parent + "/undelete", null,
				this.anna, "\"" + state(parent).version() + "\"");
		assertThat(Api.status(undelete)).as(() -> Api.content(undelete)).isEqualTo(422);
		assertThat(errorCodes(undelete)).containsExactly(CODE);
		assertThat(state(parent).deleted()).isTrue();
	}

	@Test
	void anOwnEntityIsRestoredWhenItsDeletedConnectionRunsToAnImportedEntity() {
		Imported idp = importedAbb();
		int sbb = this.fixture.sbb("Keycloak " + Api.id(), "approved");
		int connection = this.fixture.connection("Implements", sbb, idp.id());
		assertThat(Api.status(delete(sbb, state(sbb).version()))).isEqualTo(200);
		assertThat(state(connection).deleted()).isTrue();
		MvcTestResult undelete = this.api.call(HttpMethod.POST, "/api/v1/entities/" + sbb + "/undelete", null,
				this.anna, "\"" + state(sbb).version() + "\"");
		assertThat(Api.status(undelete)).as(() -> Api.content(undelete)).isEqualTo(200);
		assertThat(state(connection).deleted()).isFalse();
	}

	/** a version whose description and own value differ from the current one: the restore skips the locked field */
	@Test
	void aVersionRestoreSkipsTheLockedFieldsAndRestoresTheOrganizationValue() {
		String name = "Identity Provider " + Api.id();
		ObjectNode created = this.fixture.abbItem(name, "common-systems", null);
		created.put("externalId", "restore:" + Api.id().substring(0, 8)).put("description", "First description");
		created.withArray("properties").add(this.fixture.property("Owner", "Team A"));
		int id = this.api.ok(batch(true, created)).path("items").get(0).path("id").asInt();
		Imported idp = new Imported(id, created.path("externalId").asString(), name);
		this.api.ok(batch(true, itemOf(idp, name, "Second description", "established", "Team B")));
		markImported(id);
		assertThat(state(id).version()).isEqualTo(2);
		JsonNode preview = this.api.ok(this.api.get("/api/v1/entities/" + id + "/restore?targetVersion=1", this.anna));
		for (JsonNode field : preview.path("fields")) {
			boolean description = "description".equals(field.path("field").asString());
			assertThat(field.path("restore").asBoolean()).as(field.path("label").asString()).isEqualTo(!description);
			if (description) {
				assertThat(field.path("reason").asString()).isEqualTo("imported");
			}
		}
		long events = events();
		ObjectNode request = Api.object().put("targetVersion", 1);
		MvcTestResult restored = this.api.call(HttpMethod.POST, "/api/v1/entities/" + id + "/restore", request, this.anna, "\"2\"");
		JsonNode result = this.api.ok(restored);
		assertThat(owner(id)).isEqualTo("Team A");
		assertThat(state(id).description()).isEqualTo("Second description");
		assertThat(state(id).version()).isEqualTo(3);
		assertThat(result.path("notRestored").valueStream().map((field) -> field.path("reason").asString()).toList())
			.containsExactly("imported");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE id > ? AND event_type = "
				+ "'entity.restored'", Integer.class, events)).isOne();
	}

	@Test
	void aVersionRestoreThatDiffersOnlyInTheDescriptionIsNothingToRestoreAndAPartialRestoreOfItIsRejected() {
		String name = "Identity Provider " + Api.id();
		ObjectNode created = this.fixture.abbItem(name, "common-systems", null);
		created.put("externalId", "restore:" + Api.id().substring(0, 8)).put("description", "First description");
		int id = this.api.ok(batch(true, created)).path("items").get(0).path("id").asInt();
		Imported idp = new Imported(id, created.path("externalId").asString(), name);
		this.api.ok(batch(true, itemOf(idp, name, "Second description", "established", null)));
		markImported(id);
		MvcTestResult full = this.api.call(HttpMethod.POST, "/api/v1/entities/" + id + "/restore",
				Api.object().put("targetVersion", 1), this.anna, "\"2\"");
		assertThat(Api.status(full)).as(() -> Api.content(full)).isEqualTo(422);
		assertThat(Api.content(full)).contains("nothing-to-restore");
		ObjectNode partial = Api.object().put("targetVersion", 1);
		partial.putArray("fields").add("description");
		MvcTestResult selected = this.api.call(HttpMethod.POST, "/api/v1/entities/" + id + "/restore", partial, this.anna, "\"2\"");
		assertThat(Api.status(selected)).as(() -> Api.content(selected)).isEqualTo(422);
		assertThat(errorCodes(selected)).containsExactly(CODE);
		assertThat(invalidFields(selected)).containsExactly("fields");
		assertThat(state(id).version()).isEqualTo(2);
		assertThat(state(id).description()).isEqualTo("Second description");
	}

	@Test
	void aSolutionDeltaThatChangesALockedFieldOrRetiresAnImportedEntityIsRejected() {
		Imported idp = importedAbb();
		String solution = solution();
		ObjectNode description = Api.object().put("deltaType", "modified").put("entityId", idp.id())
			.put("description", "Changed");
		MvcTestResult modified = this.api.post("/api/v1/solutions/" + solution + "/deltas", description, this.anna);
		assertThat(Api.status(modified)).as(() -> Api.content(modified)).isEqualTo(422);
		assertThat(errorCodes(modified)).containsExactly(CODE);
		assertThat(invalidFields(modified)).containsExactly("entityId");
		ObjectNode maturity = Api.object().put("deltaType", "modified").put("entityId", idp.id());
		maturity.putArray("properties").add(this.fixture.property("Maturity Level", "emerging"));
		assertThat(Api.status(this.api.post("/api/v1/solutions/" + solution + "/deltas", maturity, this.anna)))
			.isEqualTo(422);
		ObjectNode retiring = Api.object().put("deltaType", "retiring").put("entityId", idp.id());
		MvcTestResult retired = this.api.post("/api/v1/solutions/" + solution + "/deltas", retiring, this.anna);
		assertThat(Api.status(retired)).as(() -> Api.content(retired)).isEqualTo(422);
		assertThat(errorCodes(retired)).containsExactly(CODE);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_deltas WHERE solution_id = ?::uuid",
				Integer.class, solution)).isZero();
	}

	@Test
	void aDeltaOfOrganizationValuesIsStoredEditedWithoutALockedFieldAndGoesLive() {
		Imported idp = importedAbb();
		String solution = solution();
		ObjectNode delta = Api.object().put("deltaType", "modified").put("entityId", idp.id());
		delta.set("properties", ownerValue("IAM Team"));
		JsonNode stored = this.api.created(this.api.post("/api/v1/solutions/" + solution + "/deltas", delta, this.anna));
		String deltaId = stored.path("id").asString();
		// the edit adds the name: rejected at the changed field
		ObjectNode edit = Api.object().put("name", "IdP");
		edit.set("properties", ownerValue("IAM Team"));
		String etag = Api.etag(this.api.get("/api/v1/solutions/" + solution + "/deltas/" + deltaId, this.anna));
		MvcTestResult rejected = this.api.put("/api/v1/solutions/" + solution + "/deltas/" + deltaId, edit, this.anna,
				(etag != null) ? etag : "\"" + stored.path("version").asInt() + "\"");
		assertThat(Api.status(rejected)).as(() -> Api.content(rejected)).isEqualTo(422);
		assertThat(errorCodes(rejected)).containsExactly(CODE);
		assertThat(invalidFields(rejected)).containsExactly("name");
		State before = state(idp.id());
		MvcTestResult live = this.api.post("/api/v1/solutions/" + solution + "/go-live", null, this.anna);
		assertThat(Api.status(live)).as(() -> Api.content(live)).isEqualTo(200);
		assertThat(owner(idp.id())).isEqualTo("IAM Team");
		assertThat(state(idp.id()).version()).isEqualTo(before.version() + 1);
		assertThat(state(idp.id()).name()).isEqualTo(idp.name());
	}

	@Test
	void aNecessityOverrideOfTheOrganizationDoesNotMakeAPackagePropertyItsOwn() {
		Imported idp = importedAbb();
		String abb = this.fixture.metatype("Architecture Building Block");
		String maturity = this.fixture.property("Maturity Level");
		this.jdbc.update("UPDATE metatype_property_mappings SET valid_from = valid_from - 1 WHERE metatype_id = ?::uuid "
				+ "AND property_def_id = ?::uuid", abb, maturity);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope,
				                                         effective_applied_at)
				SELECT metatype_id, property_def_id, 'mandatory', valid_from + 1, 'organization', now()
				FROM metatype_property_mappings WHERE metatype_id = ?::uuid AND property_def_id = ?::uuid""", abb, maturity);
		try {
			MvcTestResult result = batch(true, lockedItem(idp, "maturity"));
			assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
			assertThat(ContinuumFixture.codes(result)).containsExactly(CODE);
			// the organization's own property stays writable
			assertThat(Api.status(batch(true, itemOf(idp, idp.name(), "Provides identities", "established", "Own"))))
				.isEqualTo(200);
		}
		finally {
			this.jdbc.update("DELETE FROM metatype_property_mappings WHERE metatype_id = ?::uuid AND property_def_id = "
					+ "?::uuid AND scope = 'organization'", abb, maturity);
			this.jdbc.update("UPDATE metatype_property_mappings SET valid_from = valid_from + 1 WHERE metatype_id = "
					+ "?::uuid AND property_def_id = ?::uuid", abb, maturity);
		}
	}

	@Test
	void anOrganizationValueIsWrittenWithANewVersionAndAnUpsertThatRepeatsTheLockedFieldsWithAnOwnValueIsStored() {
		Imported idp = importedAbb();
		State before = state(idp.id());
		JsonNode written = this.api.ok(batch(true, itemOf(idp, idp.name(), "Provides identities", "established",
				"IAM Team")));
		assertThat(written.path("items").get(0).path("status").asString()).isEqualTo("updated");
		assertThat(owner(idp.id())).isEqualTo("IAM Team");
		assertThat(state(idp.id()).version()).isEqualTo(before.version() + 1);
		assertThat(state(idp.id()).name()).isEqualTo(before.name());
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'entity.updated' "
				+ "AND target_id = ?", Integer.class, Integer.toString(idp.id()))).isPositive();
	}

	@Test
	void theDetailsPanelOfAnImportedEntityLocksTheNameAndThePackageValuesAndNotTheOrganizationValue() {
		Imported idp = importedAbb();
		int own = this.fixture.abb("Own " + Api.id());
		String diagram = diagram();
		ObjectNode body = layout();
		shape(body, idp.id(), 0, 0);
		shape(body, own, 200, 0);
		this.api.ok(save(diagram, body));
		JsonNode details = this.api.ok(this.api.get("/api/v1/views/diagrams/" + diagram + "/entities/" + idp.id(),
				this.anna));
		assertThat(details.path("nameWritable").asBoolean()).isFalse();
		assertThat(details.path("sourcePackage").path("name").asString()).isEqualTo("TOGAF 10 TRM");
		assertThat(writable(details, "Maturity Level")).isFalse();
		assertThat(writable(details, "Continuum Level")).isFalse();
		assertThat(writable(details, "Owner")).isTrue();
		JsonNode ownDetails = this.api.ok(this.api.get("/api/v1/views/diagrams/" + diagram + "/entities/" + own,
				this.anna));
		assertThat(ownDetails.path("nameWritable").asBoolean()).isTrue();
		assertThat(ownDetails.path("sourcePackage").isNull()).isTrue();
		assertThat(writable(ownDetails, "Maturity Level")).isTrue();
		JsonNode viewed = this.api.ok(this.api.get("/api/v1/views/diagrams/" + diagram + "/entities/" + idp.id(),
				this.viewer));
		assertThat(viewed.path("nameWritable").asBoolean()).isFalse();
		assertThat(writable(viewed, "Owner")).isFalse();
		// the view marks the shapes
		JsonNode view = this.api.ok(this.api.get("/api/v1/views/diagrams/" + diagram, this.anna));
		for (JsonNode shape : view.path("shapes")) {
			assertThat(shape.path("entity").path("imported").asBoolean())
				.isEqualTo(shape.path("entity").path("id").asInt() == idp.id());
		}
	}

	private boolean writable(JsonNode details, String property) {
		String id = this.fixture.property(property);
		for (JsonNode field : details.path("fields")) {
			if (id.equals(field.path("propertyDefId").asString())) {
				return field.path("writable").asBoolean();
			}
		}
		throw new AssertionError("no field " + property);
	}

	@Test
	void anImportedConnectionIsMarkedOnTheEdgeAndItsDetails() {
		Imported idp = importedAbb();
		int mfa = this.fixture.abb("MFA Identity Provider " + Api.id());
		int connection = importedConnection(mfa, idp.id());
		String diagram = diagram();
		ObjectNode body = layout();
		String source = shape(body, mfa, 0, 0);
		String target = shape(body, idp.id(), 200, 0);
		ArrayNode edges = body.putArray("edges");
		edges.add(Api.object().put("id", Api.id()).put("connectionId", connection).put("sourceShapeId", source)
			.put("targetShapeId", target).put("routing", "straight").<ObjectNode>set("points", JsonMapper.shared().createArrayNode()));
		this.api.ok(save(diagram, body));
		JsonNode view = this.api.ok(this.api.get("/api/v1/views/diagrams/" + diagram, this.anna));
		assertThat(view.path("edges").get(0).path("connection").path("imported").asBoolean()).isTrue();
		JsonNode details = this.api.ok(this.api.get("/api/v1/views/diagrams/" + diagram + "/entities/" + connection,
				this.anna));
		assertThat(details.path("nameWritable").asBoolean()).isFalse();
		assertThat(details.path("sourcePackage").path("packageId").asString()).isEqualTo("togaf-10-trm");
	}

	// Requirement: Own connections of imported entities

	@Test
	void ownConnectionsAtAnImportedEntityAreCreatedChangedAndDeleted() {
		Imported idp = importedAbb();
		State before = state(idp.id());
		int sbb = this.fixture.sbb("Keycloak " + Api.id(), "approved");
		int viaBatch = this.fixture.connection("Implements", sbb, idp.id());
		ObjectNode body = Api.object().put("connectionMetatypeId", this.fixture.metatype("Refines"))
			.put("sourceId", this.fixture.abb("Refiner " + Api.id()))
			.put("targetId", idp.id());
		int viaOperation = this.api.created(this.api.post("/api/v1/connections", body, this.anna)).path("id").asInt();
		assertThat(origin(viaBatch)).isNull();
		assertThat(origin(viaOperation)).isNull();
		assertThat(Api.status(delete(viaBatch, state(viaBatch).version()))).isEqualTo(200);
		assertThat(Api.status(delete(viaOperation, state(viaOperation).version()))).isEqualTo(200);
		assertThat(state(idp.id())).isEqualTo(before);
	}

	@Test
	void anOwnSbbWithAConnectionToAnImportedAbbIsDeletedAndTheAbbStaysUnchanged() {
		Imported idp = importedAbb();
		State before = state(idp.id());
		int sbb = this.fixture.sbb("Keycloak " + Api.id(), "approved");
		int connection = this.fixture.connection("Implements", sbb, idp.id());
		MvcTestResult result = delete(sbb, state(sbb).version());
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
		assertThat(state(connection).deleted()).isTrue();
		assertThat(state(idp.id())).isEqualTo(before);
	}

	@Test
	void aBuildingBlockRefiningAndImplementingImportedAbbsIsCreatedWithOwnConnections() {
		Imported idp = importedAbb();
		String tag = Api.id().substring(0, 8);
		ObjectNode abb = Api.object().put("kind", "abb").put("name", "Enterprise IAM " + tag);
		ArrayNode properties = abb.putArray("properties");
		properties.add(this.fixture.property("Continuum Level", "organization"));
		properties.add(this.fixture.property("Maturity Level", "established"));
		properties.add(this.fixture.property("ABB Governance Status", "proposed"));
		abb.putArray("refinesIds").add(idp.id());
		JsonNode refining = this.api.created(this.api.post("/api/v1/continuum/building-blocks", abb, this.anna));
		ObjectNode sbb = Api.object().put("kind", "sbb").put("name", "Keycloak " + tag);
		sbb.putArray("properties").add(this.fixture.property("SBB Governance Status", "approved"));
		sbb.putArray("implementsIds").add(idp.id());
		JsonNode implementing = this.api.created(this.api.post("/api/v1/continuum/building-blocks", sbb, this.anna));
		assertThat(origin(refining.path("connectionIds").get(0).asInt())).isNull();
		assertThat(origin(implementing.path("connectionIds").get(0).asInt())).isNull();
	}

	@Test
	void aDeltaRetiringAnOwnSbbWithAConnectionToAnImportedAbbIsStored() {
		Imported idp = importedAbb();
		int sbb = this.fixture.sbb("Keycloak " + Api.id(), "approved");
		this.fixture.connection("Implements", sbb, idp.id());
		String solution = solution();
		ObjectNode retiring = Api.object().put("deltaType", "retiring").put("entityId", sbb);
		MvcTestResult result = this.api.post("/api/v1/solutions/" + solution + "/deltas", retiring, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(201);
	}

	@Test
	void theDocumentationOfAnImportedEntityIsStartedAndItsChapterIsSaved() {
		Imported idp = importedAbb();
		ObjectNode collection = Api.object().put("name", "Imported docs " + Api.id()).put("description", "");
		collection.putArray("metatypeIds").add(this.fixture.metatype("Architecture Building Block"));
		collection.putArray("chapters").addObject().put("chapterId", "introduction").put("title", "Introduction")
			.put("prompt", "Prompt");
		String collectionId = this.api.created(this.api.post("/api/v1/metamodel/document-collections", collection,
				this.admin)).path("id").asString();
		JsonNode document = this.api.created(this.api.post("/api/v1/entities/" + idp.id() + "/documentation",
				Api.object().put("collectionId", collectionId), this.anna));
		JsonNode chapter = document.path("chapters").get(0);
		String path = "/api/v1/entities/" + idp.id() + "/documentation/" + collectionId + "/chapters/"
				+ chapter.path("id").asString();
		MvcTestResult saved = this.api.put(path, Api.object().put("title", "Introduction").putNull("alias")
			.put("content", "Written"), this.anna, "\"" + chapter.path("version").asInt() + "\"");
		assertThat(Api.status(saved)).as(() -> Api.content(saved)).isEqualTo(200);
	}

	// helpers: the fixture

	/** An ABB with its external ID, marked as imported from the package "TOGAF 10 TRM" in version 10.0.0. */
	private Imported importedAbb() {
		String tag = Api.id().substring(0, 8);
		String name = "Identity Provider " + tag;
		String externalId = "imported:" + tag;
		ObjectNode item = this.fixture.abbItem(name, "common-systems", null);
		item.put("externalId", externalId).put("description", "Provides identities");
		int id = this.api.ok(batch(true, item)).path("items").get(0).path("id").asInt();
		markImported(id);
		return new Imported(id, externalId, name);
	}

	private int importedConnection(int source, int target) {
		ObjectNode item = Api.object().put("connectionMetatypeId", this.fixture.metatype("Refines"))
			.put("sourceId", source)
			.put("targetId", target)
			.put("externalId", "imported-connection:" + Api.id().substring(0, 8));
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("connections").add(item);
		int id = this.api.ok(this.api.post("/api/v1/entities/batch", body, this.anna)).path("items").get(0).path("id")
			.asInt();
		markImported(id);
		return id;
	}

	private void markImported(int id) {
		this.jdbc.update("""
				UPDATE entities SET source_package_id = 'togaf-10-trm', source_package_version = '10.0.0',
				source_package_name = 'TOGAF 10 TRM' WHERE id = ?""", id);
	}

	private String externalId(int id) {
		return this.jdbc.queryForObject("SELECT external_id FROM entities WHERE id = ?", String.class, id);
	}

	/** The organization's own property "Owner", mapped to the ABB and SBB types with the scope organization (ADR-049). */
	private void ownerProperty() {
		if (this.jdbc.queryForObject("SELECT count(*) FROM property_definitions WHERE name = 'Owner'",
				Integer.class) == 0) {
			this.api.created(this.api.post("/api/v1/metamodel/property-definitions",
					Api.object().put("name", "Owner").put("dataType", "string"), this.admin));
		}
		for (String type : List.of("Architecture Building Block", "Solution Building Block")) {
			this.jdbc.update("""
					INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope,
					                                         effective_applied_at)
					VALUES (?::uuid, ?::uuid, 'optional', current_date - 1, 'organization', now())
					ON CONFLICT DO NOTHING""", this.fixture.metatype(type), this.fixture.property("Owner"));
		}
	}

	private ArrayNode ownerValue(String value) {
		ArrayNode properties = JsonMapper.shared().createArrayNode();
		properties.add(this.fixture.property("Owner", value));
		return properties;
	}

	private String owner(int id) {
		return this.jdbc.queryForList("""
				SELECT value_text FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?::uuid""",
				String.class, id, this.fixture.property("Owner")).stream().findFirst().orElse(null);
	}

	private String origin(int id) {
		return this.jdbc.queryForObject("SELECT source_package_id FROM entities WHERE id = ?", String.class, id);
	}

	private int canvasEntity(String tag) {
		String diagram = diagram();
		ObjectNode body = layout();
		String key = Api.id();
		ObjectNode entity = this.fixture.abbItem("Canvas " + tag, "organization", null);
		entity.put("key", key);
		body.putArray("newEntities").add(entity);
		((ArrayNode) body.path("shapes")).add(Api.object().put("id", Api.id()).put("newEntityKey", key)
			.put("x", BigDecimal.ZERO).put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(100))
			.put("height", BigDecimal.valueOf(60)));
		MvcTestResult saved = save(diagram, body);
		assertThat(Api.status(saved)).as(() -> Api.content(saved)).isEqualTo(200);
		return this.jdbc.queryForObject("SELECT id FROM entities WHERE name = ?", Integer.class, "Canvas " + tag);
	}

	// helpers: items and calls

	private ObjectNode itemOf(Imported idp, String name, String description, String maturity, String owner) {
		ObjectNode item = Api.object().put("externalId", idp.externalId())
			.put("name", name)
			.put("metatypeId", this.fixture.metatype("Architecture Building Block"))
			.put("description", description);
		ArrayNode properties = item.putArray("properties");
		properties.add(this.fixture.property("Continuum Level", "common-systems"));
		properties.add(this.fixture.property("Maturity Level", maturity));
		properties.add(this.fixture.property("ABB Governance Status", "proposed"));
		if (owner != null) {
			properties.add(this.fixture.property("Owner", owner));
		}
		return item;
	}

	/** An upsert item that changes the named locked field, and with {@code AndOwner} the own value too. */
	private ObjectNode lockedItem(Imported idp, String change) {
		return switch (change) {
			case "name" -> itemOf(idp, "IdP", "Provides identities", "established", null);
			case "description" -> itemOf(idp, idp.name(), "Another description", "established", null);
			case "maturity" -> itemOf(idp, idp.name(), "Provides identities", "emerging", null);
			case "maturityAndOwner" -> itemOf(idp, idp.name(), "Provides identities", "emerging", "IAM Team");
			default -> itemOf(idp, "IdP", "Provides identities", "established", "IAM Team");
		};
	}

	private MvcTestResult batch(boolean atomic, ObjectNode... items) {
		ObjectNode body = Api.object().put("atomic", atomic).put("strategy", "upsert");
		ArrayNode entities = body.putArray("entities");
		for (ObjectNode item : items) {
			entities.add(item);
		}
		return this.api.post("/api/v1/entities/batch", body, this.anna);
	}

	private MvcTestResult setParent(int entity, Integer parent, int version) {
		ObjectNode body = Api.object();
		if (parent == null) {
			body.putNull("parentEntityId");
		}
		else {
			body.put("parentEntityId", parent);
		}
		return this.api.put("/api/v1/entities/" + entity + "/parent", body, this.anna, "\"" + version + "\"");
	}

	private MvcTestResult delete(int entity, int version) {
		return this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + entity, null, this.anna, "\"" + version + "\"");
	}

	private static List<String> errorCodes(MvcTestResult result) {
		return Api.body(result).path("errors").valueStream().map((error) -> error.path("code").asString()).toList();
	}

	private static List<String> invalidFields(MvcTestResult result) {
		JsonNode body = Api.body(result);
		if (body.has("invalidFields")) {
			return body.path("invalidFields").valueStream().map(JsonNode::asString).toList();
		}
		return body.path("errors").valueStream().map((error) -> error.path("field").asString()).toList();
	}

	/** The stored state of an entity that a rejected write must leave as it is. */
	private record State(String name, String description, int version, Integer parent, boolean deleted) {
	}

	private State state(int id) {
		return this.jdbc.queryForObject("""
				SELECT name, coalesce(description, ''), version, parent_entity_id, deleted_at IS NOT NULL
				FROM entities WHERE id = ?""", (rs, n) -> new State(rs.getString(1), rs.getString(2), rs.getInt(3),
				rs.getObject(4, Integer.class), rs.getBoolean(5)), id);
	}

	private long events() {
		return this.jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM audit.events", Long.class);
	}

	private String solution() {
		return this.api.created(this.api.post("/api/v1/solutions", Api.object().put("name", "Imported " + Api.id()),
				this.anna)).path("id").asString();
	}

	private String diagram() {
		String viewpoint = this.jdbc.queryForObject("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'",
				String.class);
		return this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Imported " + Api.id()).put("viewpointId", viewpoint), this.anna))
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

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-imported-entities").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
