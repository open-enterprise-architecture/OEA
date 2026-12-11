package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.oea.app.security.Sessions;
import io.oea.core.continuum.ContinuumAnalysisStore;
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
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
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
 * Spec solution/plateau-blueprint (requirements "Choose a blueprint", "Blueprint after changes of the reference
 * architecture" and "Target of a plateau") at API level (us-109-patterns-reference-architectures D7, D10, D11). Own
 * database; the first test creates the baseline with a blueprint.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PlateauBlueprintTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String PLATEAUS = "/api/v1/plateaus";

	private static final String PROBLEM = "The blueprint must be an approved reference architecture.";

	private static String baseline;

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

	@MockitoSpyBean
	private ContinuumStore store;

	@MockitoSpyBean
	private ContinuumAnalysisStore analysis;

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

	private TestSession kurt;

	private TestSession michael;

	private TestSession viewer;

	@BeforeEach
	void instance() {
		this.api = new Api(this.mvc);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.kurt = principals.personWithIdpRole("enterprise-architect");
		this.michael = principals.personWithIdpRole("solution-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.fixture = new ContinuumFixture(this.api, this.jdbc, this.admin, this.kurt);
		this.fixture.importPackages();
	}

	// Requirement: Choose a blueprint

	@Test
	@Order(1)
	void theInitialBaselineTakesAnApprovedBlueprintAndItCanBeChangedAndCleared() {
		String tag = tag();
		int first = this.fixture.reference("Cloud-Native Platform " + tag, "approved");
		int second = this.fixture.reference("Banking Core Platform " + tag, "approved");
		int draft = this.fixture.reference("Draft Platform " + tag, "proposed");
		MvcTestResult unapproved = this.api.post(PLATEAUS, plateau("Baseline " + tag, "baseline", draft), this.kurt);
		assertThat(Api.status(unapproved)).as(() -> Api.content(unapproved)).isEqualTo(422);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM plateaus", Integer.class)).isZero();
		JsonNode created = this.api.created(this.api.post(PLATEAUS, plateau("Baseline " + tag, "baseline", first),
				this.kurt));
		baseline = created.path("id").asString();
		assertBlueprint(created, first, "Cloud-Native Platform " + tag, "approved");
		JsonNode changed = this.api.ok(update(baseline, second, this.kurt));
		assertBlueprint(changed, second, "Banking Core Platform " + tag, "approved");
		MvcTestResult wrong = update(baseline, draft, this.kurt);
		assertThat(Api.status(wrong)).isEqualTo(422);
		assertThat(Api.body(wrong).path("invalidFields").valueStream().map(JsonNode::asString))
			.containsExactly("blueprintId");
		assertThat(read(baseline).path("blueprint").path("entityId").asInt()).isEqualTo(second);
		JsonNode cleared = this.api.ok(update(baseline, null, this.kurt));
		assertThat(cleared.path("blueprint").isNull()).isTrue();
		assertThat(events("plateau.updated", baseline)).isEqualTo(2);
	}

	@Test
	void anApprovedReferenceArchitectureIsAcceptedForTargetAndTransitionAndNoEntityIsCreated() {
		String tag = tag();
		int reference = this.fixture.reference("Cloud-Native Platform " + tag, "approved");
		this.fixture.connection("Composed Of", reference, this.fixture.abb("API Gateway " + tag));
		int entities = count("SELECT count(*) FROM entities");
		int connections = count("SELECT count(*) FROM entity_connections");
		int deltas = count("SELECT count(*) FROM entity_deltas");
		for (String status : List.of("target", "transition")) {
			ObjectNode body = planned("Plan " + status + " " + tag, status, reference);
			JsonNode created = this.api.created(this.api.post(PLATEAUS, body, this.kurt));
			assertBlueprint(created, reference, "Cloud-Native Platform " + tag, "approved");
			assertThat(this.jdbc.queryForObject("""
					SELECT details->>'blueprintId' FROM audit.events WHERE event_type = 'plateau.created'
					AND target_id = ?""", String.class, created.path("id").asString())).isEqualTo(
							Integer.toString(reference));
			assertThat(read(created.path("id").asString()).path("blueprint").path("state").asString())
				.isEqualTo("approved");
		}
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(count("SELECT count(*) FROM entity_connections")).isEqualTo(connections);
		assertThat(count("SELECT count(*) FROM entity_deltas")).isEqualTo(deltas);
	}

	@Test
	void aPlateauWithoutABlueprintCarriesNullAndItsAuditNamesNone() {
		JsonNode created = this.api.created(this.api.post(PLATEAUS, planned("Plain " + tag(), "target", null),
				this.kurt));
		assertThat(created.path("blueprint").isNull()).isTrue();
		assertThat(this.jdbc.queryForObject("""
				SELECT details->>'blueprintId' IS NOT NULL FROM audit.events WHERE event_type = 'plateau.created'
				AND target_id = ?""", Boolean.class, created.path("id").asString())).isFalse();
	}

	/** what is chosen as blueprint: a reference architecture that is not approved, another kind, a deleted or unknown entity */
	@ParameterizedTest
	@ValueSource(strings = { "proposed", "deprecated", "abb", "pattern", "deleted", "unknown" })
	void anEntityThatIsNoApprovedReferenceArchitectureIsRejectedAndNothingIsStoredOrAudited(String what) {
		String tag = tag();
		int id = switch (what) {
			case "proposed", "deprecated" -> this.fixture.reference("Not approved " + tag, what);
			case "abb" -> this.fixture.abb("An ABB " + tag);
			case "pattern" -> this.fixture.pattern("A pattern " + tag);
			case "deleted" -> {
				int deleted = this.fixture.reference("Deleted " + tag, "approved");
				delete(deleted);
				yield deleted;
			}
			default -> 999999;
		};
		int plateaus = count("SELECT count(*) FROM plateaus");
		int events = count("SELECT count(*) FROM audit.events WHERE event_type LIKE 'plateau.%'");
		MvcTestResult result = this.api.post(PLATEAUS, planned("Rejected " + tag, "target", id), this.kurt);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
		assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
			.containsExactly("blueprintId");
		assertThat(Api.body(result).path("detail").asString()).isEqualTo(PROBLEM);
		assertThat(count("SELECT count(*) FROM plateaus")).isEqualTo(plateaus);
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type LIKE 'plateau.%'")).isEqualTo(events);
	}

	/** the part of the continuum model that is unset */
	@ParameterizedTest
	@CsvSource({ "reference_architecture_metatype_id", "architecture_governance_status_property_id",
			"approved_status_value_id" })
	void withoutAPartOfTheContinuumModelNoBlueprintCanBeChosen(String column) {
		String tag = tag();
		int reference = this.fixture.reference("Unset part " + tag, "approved");
		String saved = this.jdbc.queryForObject("SELECT " + column + "::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET " + column + " = NULL");
		try {
			MvcTestResult result = this.api.post(PLATEAUS, planned("Incomplete " + tag, "target", reference), this.kurt);
			assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.containsExactly("blueprintId");
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET " + column + " = ?::uuid", saved);
		}
	}

	@Test
	void aStatusTheWriterReadsOnlyThroughAnOverrideRoleOrNotAtAllCannotChooseTheBlueprintAndNoOverrideEventIsWritten() {
		String tag = tag();
		int reference = this.fixture.reference("Governed " + tag, "approved");
		String status = this.fixture.property("ABB Governance Status");
		restrictStatus(status);
		try {
			int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'");
			MvcTestResult missing = this.api.post(PLATEAUS, planned("No role " + tag, "target", reference), this.kurt);
			assertThat(Api.status(missing)).isEqualTo(422);
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = true "
					+ "WHERE id = 'enterprise-architect'");
			MvcTestResult override = this.api.post(PLATEAUS, planned("Override " + tag, "target", reference), this.kurt);
			assertThat(Api.status(override)).as(() -> Api.content(override)).isEqualTo(422);
			assertThat(Api.body(override).path("invalidFields").valueStream().map(JsonNode::asString))
				.containsExactly("blueprintId");
			assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'"))
				.isEqualTo(events);
			assertThat(count("SELECT count(*) FROM plateaus WHERE name LIKE '%" + tag + "'")).isZero();
		}
		finally {
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = false "
					+ "WHERE id = 'enterprise-architect'");
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", status);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", status);
		}
	}

	/** the blueprint ID and the answer: 0 is invalid, 1 is checked as an entity ID */
	@ParameterizedTest
	@CsvSource({ "0, 400", "-1, 400", "1, 0" })
	void theBlueprintIdIsAnIntegerOfAtLeastOne(int id, int status) {
		MvcTestResult result = this.api.post(PLATEAUS, planned("Id " + id + " " + tag(), "target", id), this.kurt);
		if (status == 0) {
			// 1 is a valid ID: it is checked as an entity ID, so the answer is 201 or 422, never 400
			assertThat(Api.status(result)).as(() -> Api.content(result)).isIn(201, 422);
		}
		else {
			assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
		}
	}

	@Test
	void aHolderOfSolutionWriteOnlyCannotSetABlueprint() {
		String tag = tag();
		int reference = this.fixture.reference("Forbidden " + tag, "approved");
		String target = this.api.created(this.api.post(PLATEAUS, planned("Forbidden plan " + tag, "target", null), this.kurt))
			.path("id").asString();
		MvcTestResult create = this.api.post(PLATEAUS, planned("By Michael " + tag, "target", reference), this.michael);
		assertThat(Api.status(create)).isEqualTo(403);
		MvcTestResult update = update(target, reference, this.michael);
		assertThat(Api.status(update)).isEqualTo(403);
		assertThat(read(target).path("blueprint").isNull()).isTrue();
	}

	// updates

	@Test
	void theBlueprintOfATargetIsChangedAndClearedAndEachChangeIsAuditedAndRaisesTheVersion() {
		String tag = tag();
		int first = this.fixture.reference("First " + tag, "approved");
		int second = this.fixture.reference("Second " + tag, "approved");
		String target = this.api.created(this.api.post(PLATEAUS, planned("Target " + tag, "target", first), this.kurt))
			.path("id").asString();
		int version = read(target).path("version").asInt();
		JsonNode changed = this.api.ok(update(target, second, this.kurt));
		assertBlueprint(changed, second, "Second " + tag, "approved");
		assertThat(changed.path("version").asInt()).isEqualTo(version + 1);
		JsonNode cleared = this.api.ok(update(target, null, this.kurt));
		assertThat(cleared.path("blueprint").isNull()).isTrue();
		assertThat(cleared.path("version").asInt()).isEqualTo(version + 2);
		List<String> fields = this.jdbc.queryForList("""
				SELECT details->'fields'->>0 FROM audit.events WHERE event_type = 'plateau.updated' AND target_id = ?
				ORDER BY id""", String.class, target);
		assertThat(fields).containsExactly("blueprint", "blueprint");
	}

	@Test
	void anUnchangedBlueprintOfAReferenceArchitectureThatIsNoLongerApprovedStillAllowsARename() {
		String tag = tag();
		int reference = this.fixture.reference("Aging " + tag, "approved");
		String target = this.api.created(this.api.post(PLATEAUS, planned("Aging plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		setStatus(reference, "deprecated");
		ObjectNode body = updateBody(target, reference);
		body.put("name", "Renamed " + tag);
		JsonNode renamed = this.api.ok(this.api.put(PLATEAUS + "/" + target, body, this.kurt,
				"\"" + read(target).path("version").asInt() + "\""));
		assertThat(renamed.path("name").asString()).isEqualTo("Renamed " + tag);
		assertBlueprint(renamed, reference, "Aging " + tag, "not-approved");
		// a changed blueprint is checked: the deprecated one cannot be chosen again for another plateau
		MvcTestResult other = this.api.post(PLATEAUS, planned("Other plan " + tag, "target", reference), this.kurt);
		assertThat(Api.status(other)).isEqualTo(422);
	}

	@Test
	void theBlueprintOfARealizedPlateauCannotBeSetChangedOrCleared() {
		String tag = tag();
		int reference = this.fixture.reference("Realized " + tag, "approved");
		int other = this.fixture.reference("Other realized " + tag, "approved");
		Long person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		String realized = this.jdbc.queryForObject("""
				INSERT INTO plateaus (id, name, status, valid_to, created_by, blueprint_entity_id)
				VALUES (gen_random_uuid(), ?, 'realized', DATE '2026-01-01', ?, ?) RETURNING id::text""", String.class,
				"Realized " + tag, person, reference);
		for (Integer blueprint : new Integer[] { null, other, reference }) {
			MvcTestResult result = update(realized, blueprint, this.kurt);
			assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(422);
			assertThat(Api.body(result).path("detail").asString()).isEqualTo("Realized plateau is read-only");
		}
		assertThat(read(realized).path("blueprint").path("entityId").asInt()).isEqualTo(reference);
	}

	@Test
	void aStaleVersionOfAnUpdateIsRejected() {
		String tag = tag();
		int reference = this.fixture.reference("Locked " + tag, "approved");
		String target = this.api.created(this.api.post(PLATEAUS, planned("Locked plan " + tag, "target", null), this.kurt))
			.path("id").asString();
		int version = read(target).path("version").asInt();
		ObjectNode body = updateBody(target, reference);
		MvcTestResult stale = this.api.put(PLATEAUS + "/" + target, body, this.kurt, "\"" + (version + 1) + "\"");
		assertThat(Api.status(stale)).as(() -> Api.content(stale)).isEqualTo(412);
		assertThat(read(target).path("blueprint").isNull()).isTrue();
	}

	// Requirement: Blueprint after changes of the reference architecture

	@Test
	void theStateFollowsTheStatusAndTheDeletionOfTheReferenceArchitecture() {
		String tag = tag();
		int reference = this.fixture.reference("Cloud " + tag, "approved");
		String target = this.api.created(this.api.post(PLATEAUS, planned("State plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		assertBlueprint(read(target), reference, "Cloud " + tag, "approved");
		setStatus(reference, "deprecated");
		assertBlueprint(read(target), reference, "Cloud " + tag, "not-approved");
		setStatus(reference, "approved");
		delete(reference);
		JsonNode deleted = read(target).path("blueprint");
		assertThat(deleted.path("state").asString()).isEqualTo("deleted");
		assertThat(deleted.path("name").isNull()).isTrue();
		assertThat(deleted.path("entityId").asInt()).isEqualTo(reference);
		undelete(reference);
		assertBlueprint(read(target), reference, "Cloud " + tag, "approved");
	}

	/** what makes the state unknown: the status cannot be read without an override role, or a part is unset */
	@ParameterizedTest
	@ValueSource(strings = { "restricted", "reference_architecture_metatype_id", "architecture_governance_status_property_id",
			"approved_status_value_id" })
	void theStateIsUnknownWhenTheStatusIsNotReadableOrAPartIsUnset(String why) {
		String tag = tag();
		int reference = this.fixture.reference("Unknown " + tag, "approved");
		String target = this.api.created(this.api.post(PLATEAUS, planned("Unknown plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		String status = this.fixture.property("ABB Governance Status");
		String saved = null;
		if ("restricted".equals(why)) {
			restrictStatus(status);
		}
		else {
			saved = this.jdbc.queryForObject("SELECT " + why + "::text FROM continuum_model", String.class);
			this.jdbc.update("UPDATE continuum_model SET " + why + " = NULL");
		}
		try {
			JsonNode blueprint = this.api.ok(this.api.get(PLATEAUS + "/" + target, this.michael)).path("blueprint");
			assertThat(blueprint.path("state").asString()).isEqualTo("unknown");
			assertThat(blueprint.path("name").asString()).isEqualTo("Unknown " + tag);
		}
		finally {
			if ("restricted".equals(why)) {
				this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", status);
				this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", status);
			}
			else {
				this.jdbc.update("UPDATE continuum_model SET " + why + " = ?::uuid", saved);
			}
		}
	}

	@Test
	void theGoLiveKeepsTheBlueprintOnTheNewBaselineAndTheRealizedPlateau() {
		String tag = tag();
		int old = this.fixture.reference("Old " + tag, "approved");
		int next = this.fixture.reference("Next " + tag, "approved");
		String current = this.jdbc.queryForObject("SELECT id::text FROM plateaus WHERE status = 'baseline'", String.class);
		this.api.ok(update(current, old, this.kurt));
		String target = this.api.created(this.api.post(PLATEAUS, plannedAfter("Go live " + tag, current, next), this.kurt))
			.path("id").asString();
		MvcTestResult result = this.api.call(HttpMethod.POST, PLATEAUS + "/" + target + "/go-live",
				Api.object().put("name", "Go live " + tag), this.kurt, "\"" + read(target).path("version").asInt() + "\"");
		JsonNode live = this.api.ok(result);
		assertBlueprint(live.path("baseline"), next, "Next " + tag, "approved");
		assertBlueprint(live.path("realized"), old, "Old " + tag, "approved");
		assertBlueprint(read(target), next, "Next " + tag, "approved");
		baseline = target;
	}

	// Requirement: Target of a plateau

	@Test
	void theTargetListsTheComposedAbbsAndPatternsAndCreatesNothing() {
		String tag = tag();
		int reference = this.fixture.reference("Platform " + tag, "approved");
		this.fixture.connections("Composed Of", reference, List.of(this.fixture.abb("API Gateway " + tag),
				this.fixture.abb("Identity Provider " + tag), this.fixture.abb("Event Bus " + tag)));
		this.fixture.connection("Composed Of", reference, this.fixture.pattern("Sidecar " + tag));
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Target 2027 " + tag, "target", reference),
				this.kurt)).path("id").asString();
		int entities = count("SELECT count(*) FROM entities");
		int deltas = count("SELECT count(*) FROM entity_deltas");
		int events = count("SELECT count(*) FROM audit.events");
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael));
		assertBlueprint(target, reference, "Platform " + tag, "approved");
		assertThat(names(target.path("abbs"))).containsExactly("API Gateway " + tag, "Event Bus " + tag,
				"Identity Provider " + tag);
		assertThat(names(target.path("patterns"))).containsExactly("Sidecar " + tag);
		assertThat(target.path("abbCount").asInt()).isEqualTo(3);
		assertThat(target.path("patternCount").asInt()).isOne();
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		assertThat(count("SELECT count(*) FROM entity_deltas")).isEqualTo(deltas);
		assertThat(count("SELECT count(*) FROM audit.events")).isEqualTo(events);
	}

	/** the number of composed ABBs of the blueprint: 200 are listed, beyond that only counted */
	@ParameterizedTest
	@CsvSource({ "200, 200", "201, 200" })
	void theTargetListsAtMostTwoHundredAbbsAndCountsAllOfThem(int composed, int listed) {
		String tag = tag();
		int reference = this.fixture.reference("Large " + tag, "approved");
		List<Integer> abbs = new ArrayList<>();
		ObjectNode batch = Api.object().put("atomic", true);
		ArrayNode entities = batch.putArray("entities");
		for (int i = 0; i < composed; i++) {
			entities.add(this.fixture.abbItem("Part " + tag + " " + String.format("%03d", i), "organization", null));
		}
		this.api.ok(this.api.post("/api/v1/entities/batch", batch, this.kurt)).path("items")
			.forEach((entity) -> abbs.add(entity.path("id").asInt()));
		this.fixture.connections("Composed Of", reference, abbs);
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Large plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael));
		assertThat(target.path("abbs")).hasSize(listed);
		assertThat(target.path("abbCount").asInt()).isEqualTo(composed);
		assertThat(target.path("patterns")).isEmpty();
	}

	@Test
	void aDeletedComposedAbbIsNotListedAndNotCounted() {
		String tag = tag();
		int reference = this.fixture.reference("Shrinking " + tag, "approved");
		int gone = this.fixture.abb("Gone " + tag);
		this.fixture.connections("Composed Of", reference, List.of(gone, this.fixture.abb("Stays " + tag)));
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Shrinking plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		delete(gone);
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.kurt));
		assertThat(names(target.path("abbs"))).containsExactly("Stays " + tag);
		assertThat(target.path("abbCount").asInt()).isOne();
	}

	/** what leaves the lists empty: no blueprint, a deleted one, the composed-of part unset */
	@ParameterizedTest
	@ValueSource(strings = { "none", "deleted", "composed_of_metatype_id" })
	void theTargetIsEmptyWithoutBlueprintWithADeletedOneOrWithoutTheComposedOfPart(String why) {
		String tag = tag();
		int reference = this.fixture.reference("Empty " + tag, "approved");
		this.fixture.connection("Composed Of", reference, this.fixture.abb("Part " + tag));
		String plateau = this.api.created(this.api.post(PLATEAUS,
				planned("Empty plan " + tag, "target", "none".equals(why) ? null : reference), this.kurt)).path("id")
			.asString();
		String saved = null;
		if ("deleted".equals(why)) {
			delete(reference);
		}
		else if ("composed_of_metatype_id".equals(why)) {
			saved = this.jdbc.queryForObject("SELECT composed_of_metatype_id::text FROM continuum_model", String.class);
			this.jdbc.update("UPDATE continuum_model SET composed_of_metatype_id = NULL");
		}
		try {
			JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael));
			assertThat(target.path("abbs")).isEmpty();
			assertThat(target.path("patterns")).isEmpty();
			assertThat(target.path("abbCount").asInt()).isZero();
			assertThat(target.path("patternCount").asInt()).isZero();
			if ("none".equals(why)) {
				assertThat(target.path("blueprint").isNull()).isTrue();
			}
			if ("deleted".equals(why)) {
				assertThat(target.path("blueprint").path("state").asString()).isEqualTo("deleted");
				assertThat(Api.content(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael)))
					.doesNotContain("Empty " + tag);
			}
		}
		finally {
			if (saved != null) {
				this.jdbc.update("UPDATE continuum_model SET composed_of_metatype_id = ?::uuid", saved);
			}
		}
	}

	// Coverage of the target ABBs (us-118-abb-coverage D8)

	@Test
	void theTargetMarksEveryAbbAsCoveredOrNotAmongTheEntitiesOfThePlateau() {
		String tag = tag();
		AnalysisFixture data = new AnalysisFixture(this.fixture, this.jdbc);
		int reference = this.fixture.reference("Covering " + tag, "approved");
		int gateway = data.abb("API Gateway " + tag, "approved");
		int identity = data.abb("Identity Provider " + tag, "approved");
		this.fixture.connections("Composed Of", reference, List.of(gateway, identity));
		data.connect("Conforms To", data.app("CRM " + tag), gateway);
		int keycloak = data.sbb("Keycloak " + tag, "approved");
		data.connect("Implements", keycloak, identity);
		int legacy = data.app("Legacy IAM " + tag);
		data.connect("Instance Of", legacy, keycloak);
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Covered plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		JsonNode before = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael));
		assertThat(before.path("coveredAbbCount").asInt()).isEqualTo(2);
		UUID solution = data.solution("CRM Replacement " + tag, "approved", UUID.fromString(currentBaseline()),
				UUID.fromString(plateau));
		data.retire(solution, legacy);
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael));
		assertThat(covered(target, "API Gateway " + tag)).isTrue();
		assertThat(covered(target, "Identity Provider " + tag)).isFalse();
		assertThat(target.path("coveredAbbCount").asInt()).isOne();
		assertThat(target.path("abbCount").asInt()).isEqualTo(2);
	}

	@Test
	void anUnapprovedTargetAbbWithAConformingEntityIsCoveredAndARetiredOneStaysListedAsNotCovered() {
		String tag = tag();
		AnalysisFixture data = new AnalysisFixture(this.fixture, this.jdbc);
		int reference = this.fixture.reference("Unapproved " + tag, "approved");
		int mesh = data.abb("Event Mesh " + tag, "proposed");
		int retired = data.abb("Retired ABB " + tag, "approved");
		this.fixture.connections("Composed Of", reference, List.of(mesh, retired));
		data.connect("Conforms To", data.app("Orders " + tag), mesh);
		data.connect("Conforms To", data.app("Billing " + tag), retired);
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Retire plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		UUID solution = data.solution("Retiring " + tag, "approved", UUID.fromString(currentBaseline()),
				UUID.fromString(plateau));
		data.retire(solution, retired);
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael));
		assertThat(covered(target, "Event Mesh " + tag)).isTrue();
		assertThat(covered(target, "Retired ABB " + tag)).isFalse();
		assertThat(target.path("coveredAbbCount").asInt()).isOne();
		assertThat(target.path("abbs")).hasSize(2);
	}

	/** the number of composed ABBs that are all covered: 200 are listed, all are counted as covered */
	@ParameterizedTest
	@CsvSource({ "199, 199", "200, 200", "201, 200" })
	void theCoveredNumberCountsTheAbbsBeyondTheListedTwoHundred(int composed, int listed) {
		String tag = tag();
		AnalysisFixture data = new AnalysisFixture(this.fixture, this.jdbc);
		int reference = this.fixture.reference("Wide " + tag, "approved");
		int app = data.app("Conformer " + tag);
		List<Integer> abbs = new ArrayList<>();
		for (int i = 0; i < composed; i++) {
			int abb = data.abb("Wide part " + tag + " " + String.format("%03d", i), "approved");
			data.connect("Conforms To", app, abb);
			abbs.add(abb);
		}
		this.fixture.connections("Composed Of", reference, abbs);
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Wide plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael));
		assertThat(target.path("abbs")).hasSize(listed);
		assertThat(target.path("abbCount").asInt()).isEqualTo(composed);
		assertThat(target.path("coveredAbbCount").asInt()).isEqualTo(composed);
		assertThat(target.path("abbs").valueStream().allMatch((abb) -> abb.path("covered").asBoolean())).isTrue();
	}

	@Test
	void aRealizedPlateauHasNoCoverage() {
		String tag = tag();
		AnalysisFixture data = new AnalysisFixture(this.fixture, this.jdbc);
		int reference = this.fixture.reference("Realized blueprint " + tag, "approved");
		int abb = data.abb("Realized part " + tag, "approved");
		data.connect("Conforms To", data.app("Conformer " + tag), abb);
		this.fixture.connections("Composed Of", reference, List.of(abb));
		Long person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		String realized = this.jdbc.queryForObject("""
				INSERT INTO plateaus (id, name, status, valid_to, created_by, blueprint_entity_id)
				VALUES (gen_random_uuid(), ?, 'realized', DATE '2026-01-01', ?, ?) RETURNING id::text""", String.class,
				"Realized " + tag, person, reference);
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + realized + "/blueprint", this.michael));
		assertThat(names(target.path("abbs"))).containsExactly("Realized part " + tag);
		assertThat(target.path("abbs").get(0).path("covered").isNull()).isTrue();
		assertThat(target.path("coveredAbbCount").isNull()).isTrue();
		assertThat(target.path("abbCount").asInt()).isOne();
	}

	@Test
	void withoutABlueprintTheCoveredNumberIsZeroAndWithoutEntityReadTheFlagsAreStillAnswered() {
		String tag = tag();
		AnalysisFixture data = new AnalysisFixture(this.fixture, this.jdbc);
		String empty = this.api.created(this.api.post(PLATEAUS, planned("No blueprint " + tag, "target", null), this.kurt))
			.path("id").asString();
		assertThat(this.api.ok(this.api.get(PLATEAUS + "/" + empty + "/blueprint", this.michael))
			.path("coveredAbbCount").asInt()).isZero();
		this.jdbc.update("INSERT INTO authorization_roles (id, name) VALUES ('plateau-names-only', 'Plateau names only') "
				+ "ON CONFLICT DO NOTHING");
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES ('plateau-names-only', "
				+ "'solution:write') ON CONFLICT DO NOTHING");
		TestSession reader = new TestPrincipals(this.sessions, this.accounts, this.jdbc)
			.personWithIdpRole("plateau-names-only");
		int reference = this.fixture.reference("Flags " + tag, "approved");
		int abb = data.abb("Flagged " + tag, "approved");
		this.fixture.connections("Composed Of", reference, List.of(abb));
		data.connect("Conforms To", data.app("Conformer " + tag), abb);
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Flags plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", reader));
		assertThat(covered(target, "Flagged " + tag)).isTrue();
		assertThat(Api.content(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", reader)))
			.doesNotContain("Conformer " + tag);
		assertThat(Api.status(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.viewer))).isEqualTo(403);
	}

	/** the number of target ABBs: the statements of the coverage do not depend on it */
	@ParameterizedTest
	@CsvSource({ "3", "200" })
	void theCoverageIsOneStatementWhateverTheNumberOfTargetAbbs(int composed) {
		String tag = tag();
		AnalysisFixture data = new AnalysisFixture(this.fixture, this.jdbc);
		int reference = this.fixture.reference("Constant " + tag, "approved");
		List<Integer> abbs = new ArrayList<>();
		for (int i = 0; i < composed; i++) {
			abbs.add(data.abb("Constant part " + tag + " " + i, "approved"));
		}
		this.fixture.connections("Composed Of", reference, abbs);
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Constant plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		clearInvocations(this.analysis);
		this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.michael));
		verify(this.analysis, times(1)).covered(anyCollection(), anyCollection(), anyCollection(), anyCollection(),
				anyCollection());
		verify(this.analysis, times(1)).counts(anyCollection(), anyCollection(), anyCollection(), anyCollection(),
				anyCollection());
	}

	private static boolean covered(JsonNode target, String name) {
		return target.path("abbs")
			.valueStream()
			.filter((abb) -> name.equals(abb.path("name").asString()))
			.findFirst()
			.orElseThrow()
			.path("covered")
			.asBoolean();
	}

	@Test
	void anUnknownPlateauAnswers404AndAHolderOfEntityReadOnlyAnswers403() {
		assertThat(Api.status(this.api.get(PLATEAUS + "/" + UUID.randomUUID() + "/blueprint", this.kurt))).isEqualTo(404);
		assertThat(Api.status(this.api.get(PLATEAUS + "/" + UUID.randomUUID() + "/blueprint", this.viewer)))
			.isEqualTo(403);
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Viewer plan " + tag(), "target", null), this.kurt))
			.path("id").asString();
		assertThat(Api.status(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", this.viewer))).isEqualTo(403);
	}

	@Test
	void aHolderOfSolutionWriteWithoutEntityReadSeesTheNamesButNoPropertyValue() {
		String tag = tag();
		this.jdbc.update("INSERT INTO authorization_roles (id, name) VALUES ('plateau-names-only', 'Plateau names only') "
				+ "ON CONFLICT DO NOTHING");
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES ('plateau-names-only', "
				+ "'solution:write') ON CONFLICT DO NOTHING");
		TestSession reader = new TestPrincipals(this.sessions, this.accounts, this.jdbc)
			.personWithIdpRole("plateau-names-only");
		assertThat(Api.status(this.api.get("/api/v1/entities/1/details", reader))).isEqualTo(403);
		int reference = this.fixture.reference("Visible platform " + tag, "approved");
		this.fixture.connection("Composed Of", reference, this.fixture.abb("Visible ABB " + tag));
		String plateau = this.api.created(this.api.post(PLATEAUS, planned("Names plan " + tag, "target", reference),
				this.kurt)).path("id").asString();
		JsonNode target = this.api.ok(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", reader));
		assertThat(target.path("blueprint").path("name").asString()).isEqualTo("Visible platform " + tag);
		assertThat(names(target.path("abbs"))).containsExactly("Visible ABB " + tag);
		assertThat(Api.content(this.api.get(PLATEAUS + "/" + plateau + "/blueprint", reader)))
			.doesNotContain("established").doesNotContain("organization");
	}

	@Test
	void aListOfPlateausReadsAllBlueprintsWithOneQueryForFiveAndForOne() {
		String tag = tag();
		List<Integer> references = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			references.add(this.fixture.reference("Listed " + tag + " " + i, "approved"));
		}
		for (int i = 0; i < 5; i++) {
			this.api.created(this.api.post(PLATEAUS, planned("Listed plan " + tag + " " + i, "target", references.get(i)),
					this.kurt));
		}
		clearInvocations(this.store);
		JsonNode list = this.api.ok(this.api.get(PLATEAUS, this.kurt));
		verify(this.store, times(1)).blueprints(anyCollection(), any(UUID.class));
		assertThat(list.valueStream().filter((plateau) -> plateau.path("name").asString().startsWith("Listed plan " + tag)
				&& "approved".equals(plateau.path("blueprint").path("state").asString())).count()).isEqualTo(5);
	}

	// helpers

	/** The status can be read by the role "governance-reader" only. */
	private void restrictStatus(String status) {
		this.jdbc.update("INSERT INTO authorization_roles (id, name) VALUES ('governance-reader', 'Governance reader') "
				+ "ON CONFLICT DO NOTHING");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", status);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, "
				+ "'governance-reader', 'read')", status);
	}

	private void assertBlueprint(JsonNode plateau, int entityId, String name, String state) {
		JsonNode blueprint = plateau.path("blueprint");
		assertThat(blueprint.path("entityId").asInt()).isEqualTo(entityId);
		assertThat(blueprint.path("name").asString()).isEqualTo(name);
		assertThat(blueprint.path("state").asString()).isEqualTo(state);
	}

	private static ObjectNode plateau(String name, String status, Integer blueprint) {
		ObjectNode body = Api.object().put("name", name).put("status", status);
		if (blueprint != null) {
			body.put("blueprintId", blueprint);
		}
		return body;
	}

	private ObjectNode planned(String name, String status, Integer blueprint) {
		return plannedAfter(name, currentBaseline(), blueprint, status);
	}

	private ObjectNode plannedAfter(String name, String succeeds, Integer blueprint) {
		return plannedAfter(name, succeeds, blueprint, "target");
	}

	private static ObjectNode plannedAfter(String name, String succeeds, Integer blueprint, String status) {
		return plateau(name, status, blueprint).put("succeeds", succeeds).put("basis", "catalog");
	}

	private String currentBaseline() {
		return this.jdbc.queryForObject("SELECT id::text FROM plateaus WHERE status = 'baseline'", String.class);
	}

	private MvcTestResult update(String plateau, Integer blueprint, TestSession session) {
		return this.api.put(PLATEAUS + "/" + plateau, updateBody(plateau, blueprint), session,
				"\"" + read(plateau).path("version").asInt() + "\"");
	}

	private ObjectNode updateBody(String plateau, Integer blueprint) {
		JsonNode current = read(plateau);
		ObjectNode body = Api.object().put("name", current.path("name").asString());
		for (String field : List.of("description", "succeeds", "basis", "validFrom")) {
			if (!current.path(field).isNull() && !current.path(field).isMissingNode()) {
				body.put(field, current.path(field).asString());
			}
		}
		if (blueprint != null) {
			body.put("blueprintId", blueprint);
		}
		return body;
	}

	private JsonNode read(String plateau) {
		return this.api.ok(this.api.get(PLATEAUS + "/" + plateau, this.kurt));
	}

	private void setStatus(int entity, String status) {
		this.jdbc.update("UPDATE entity_property_values SET value_enum = ? WHERE entity_id = ? AND property_def_id = ?::uuid",
				status, entity, this.fixture.property("ABB Governance Status"));
	}

	private void delete(int entity) {
		MvcTestResult result = this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + entity, null, this.kurt,
				"\"" + version(entity) + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
	}

	private void undelete(int entity) {
		MvcTestResult result = this.api.call(HttpMethod.POST, "/api/v1/entities/" + entity + "/undelete", null, this.kurt,
				"\"" + version(entity) + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
	}

	private int version(int entity) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
	}

	private int events(String type, String plateau) {
		return count("SELECT count(*) FROM audit.events WHERE event_type = '" + type + "' AND target_id = '" + plateau
				+ "'");
	}

	private int count(String sql) {
		return this.jdbc.queryForObject(sql, Integer.class);
	}

	private static String tag() {
		return Api.id().substring(0, 8);
	}

	private static List<String> names(JsonNode refs) {
		return refs.valueStream().map((ref) -> ref.path("name").asString()).toList();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-plateau-blueprint").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
