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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec continuum/continuum-library (patterns and reference architectures: the list, the filter {@code approved}, the
 * creation) and continuum/architecture-patterns, continuum/reference-architectures (related patterns, composition) at
 * API level (us-109-patterns-reference-architectures D6, D10). Own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContinuumPatternLibraryTests {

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

	/** the number of related patterns of a pattern and the number named: 20 are named, beyond that only counted */
	@ParameterizedTest
	@CsvSource({ "0, 0", "1, 1", "20, 20", "21, 20" })
	void thePatternListsAtMostTwentyRelatedPatternsAndCountsAllOfThem(int related, int named) {
		String tag = tag();
		int pattern = this.fixture.pattern("Hub " + tag);
		this.fixture.connections("Related To", pattern, patterns("Related " + tag, related));
		JsonNode item = one("Hub " + tag);
		assertThat(item.path("kind").asString()).isEqualTo("pattern");
		assertThat(item.path("related")).hasSize(named);
		assertThat(item.path("relatedCount").asInt()).isEqualTo(related);
		assertThat(item.path("governanceStatus").isNull()).isTrue();
		assertThat(item.path("withoutComposition").asBoolean()).isFalse();
	}

	@Test
	void aRelationIsListedOnBothPatternsOnceAndADeletedRelatedPatternIsNotListed() {
		String tag = tag();
		int cqrs = this.fixture.pattern("CQRS " + tag);
		int sourcing = this.fixture.pattern("Event Sourcing " + tag);
		int saga = this.fixture.pattern("Saga " + tag);
		this.fixture.connection("Related To", cqrs, sourcing);
		this.fixture.connection("Related To", sourcing, cqrs);
		this.fixture.connection("Related To", cqrs, saga);
		JsonNode seen = one("Event Sourcing " + tag);
		assertThat(names(seen.path("related"))).containsExactly("CQRS " + tag);
		assertThat(seen.path("relatedCount").asInt()).isOne();
		JsonNode hub = one("CQRS " + tag);
		assertThat(names(hub.path("related"))).containsExactly("Event Sourcing " + tag, "Saga " + tag);
		assertThat(hub.path("relatedCount").asInt()).isEqualTo(2);
		delete(saga);
		hub = one("CQRS " + tag);
		assertThat(names(hub.path("related"))).containsExactly("Event Sourcing " + tag);
		assertThat(hub.path("relatedCount").asInt()).isOne();
	}

	/** the number of composed ABBs or patterns of a reference architecture and the number named */
	@ParameterizedTest
	@CsvSource({ "0, 0, abb", "1, 1, abb", "20, 20, abb", "21, 20, abb", "20, 20, pattern", "21, 20, pattern" })
	void theReferenceArchitectureListsAtMostTwentyComposedAbbsAndPatternsAndCountsAllOfThem(int composed, int named,
			String kind) {
		String tag = tag();
		int reference = this.fixture.reference("Platform " + tag, "approved");
		this.fixture.connections("Composed Of", reference,
				"abb".equals(kind) ? abbs("Part " + tag, composed) : patterns("Part " + tag, composed));
		JsonNode item = one("Platform " + tag);
		assertThat(item.path("kind").asString()).isEqualTo("referenceArchitecture");
		String list = "abb".equals(kind) ? "composedOfAbbs" : "composedOfPatterns";
		String count = "abb".equals(kind) ? "composedOfAbbCount" : "composedOfPatternCount";
		assertThat(item.path(list)).hasSize(named);
		assertThat(item.path(count).asInt()).isEqualTo(composed);
		assertThat(item.path("withoutComposition").asBoolean()).isEqualTo(composed == 0);
	}

	@Test
	void aReferenceArchitectureListsItsAbbsAndPatternsApartAndADeletedPartIsNotCounted() {
		String tag = tag();
		int reference = this.fixture.reference("Cloud-Native Platform " + tag, "approved");
		List<Integer> abbs = new ArrayList<>();
		for (String name : List.of("API Gateway", "Identity Provider", "Event Bus")) {
			int abb = this.fixture.abb(name + " " + tag);
			abbs.add(abb);
			this.fixture.connection("Composed Of", reference, abb);
		}
		this.fixture.connection("Composed Of", reference, this.fixture.pattern("Sidecar " + tag));
		JsonNode item = one("Cloud-Native Platform " + tag);
		assertThat(item.path("governanceStatus").asString()).isEqualTo("approved");
		assertThat(names(item.path("composedOfAbbs"))).containsExactly("API Gateway " + tag, "Event Bus " + tag,
				"Identity Provider " + tag);
		assertThat(item.path("composedOfAbbCount").asInt()).isEqualTo(3);
		assertThat(names(item.path("composedOfPatterns"))).containsExactly("Sidecar " + tag);
		assertThat(item.path("withoutComposition").asBoolean()).isFalse();
		delete(abbs.get(2));
		assertThat(one("Cloud-Native Platform " + tag).path("composedOfAbbCount").asInt()).isEqualTo(2);
	}

	@Test
	void anAbbCarriesItsArchitectureStatusAndAnSbbItsOwn() {
		String tag = tag();
		this.fixture.abb("Enterprise IAM " + tag);
		this.fixture.sbb("Keycloak " + tag, "acceptable");
		assertThat(one("Enterprise IAM " + tag).path("governanceStatus").asString()).isEqualTo("proposed");
		assertThat(one("Keycloak " + tag).path("governanceStatus").asString()).isEqualTo("acceptable");
	}

	@Test
	void anEmptyReferenceArchitectureIsMarkedAndTheMarkFollowsItsConnections() {
		String tag = tag();
		int reference = this.fixture.reference("Draft Platform " + tag, "proposed");
		assertThat(one("Draft Platform " + tag).path("withoutComposition").asBoolean()).isTrue();
		this.fixture.connection("Composed Of", reference, this.fixture.abb("API Gateway " + tag));
		assertThat(one("Draft Platform " + tag).path("withoutComposition").asBoolean()).isFalse();
	}

	@Test
	void aKindWhosePartIsUnsetGivesAnEmptyPage() {
		String tag = tag();
		this.fixture.pattern("Present " + tag);
		String pattern = this.jdbc.queryForObject("SELECT pattern_metatype_id::text FROM continuum_model", String.class);
		this.jdbc.update("UPDATE continuum_model SET pattern_metatype_id = NULL");
		try {
			assertThat(items(this.api.ok(this.api.get(LIST + "?kind=pattern", this.franz)))).isEmpty();
			assertThat(items(this.api.ok(this.api.get(LIST + "?q=" + tag, this.franz)))).isEmpty();
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET pattern_metatype_id = ?::uuid", pattern);
		}
	}

	@Test
	void aRestrictedArchitectureStatusIsMarkedRestrictedAndAnOverrideReadIsAudited() {
		String tag = tag();
		this.fixture.reference("Quiet Platform " + tag, "approved");
		String status = this.fixture.property("ABB Governance Status");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", status);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, "
				+ "'enterprise-architect', 'read')", status);
		this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = false WHERE id = 'viewer'");
		try {
			JsonNode item = one("Quiet Platform " + tag);
			assertThat(item.path("governanceStatus").isNull()).isTrue();
			assertThat(item.path("governanceStatusRestricted").asBoolean()).isTrue();
			assertThat(items(this.api.ok(this.api.get(LIST + "?q=" + tag, this.anna))).get(0).path("governanceStatus")
				.asString()).isEqualTo("approved");
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = true WHERE id = 'viewer'");
			int events = overrideEvents();
			assertThat(one("Quiet Platform " + tag).path("governanceStatus").asString()).isEqualTo("approved");
			assertThat(overrideEvents()).isEqualTo(events + 1);
			assertThat(this.jdbc.queryForObject("""
					SELECT details ->> 'channel' FROM audit.events WHERE event_type = 'property-override-access'
					ORDER BY id DESC LIMIT 1""", String.class)).isEqualTo("continuum-library");
		}
		finally {
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = false WHERE id = 'viewer'");
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", status);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", status);
		}
	}

	// the filter approved

	@Test
	void theFilterApprovedKeepsApprovedReferenceArchitecturesOnly() {
		String tag = tag();
		this.fixture.reference("Approved " + tag, "approved");
		this.fixture.reference("Proposed " + tag, "proposed");
		this.fixture.reference("Deprecated " + tag, "deprecated");
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?kind=referenceArchitecture&approved=true&q=" + tag,
				this.franz))))).containsExactly("Approved " + tag);
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?kind=referenceArchitecture&approved=false&q=" + tag,
				this.franz))))).containsExactly("Approved " + tag, "Deprecated " + tag, "Proposed " + tag);
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?kind=referenceArchitecture&q=" + tag, this.franz)))))
			.hasSize(3);
	}

	@Test
	void anApprovalReadableOnlyThroughAnOverrideRoleOrRestrictedToAMissingRoleDoesNotCountAndIsNotAudited() {
		String tag = tag();
		this.fixture.reference("Secret " + tag, "approved");
		String status = this.fixture.property("ABB Governance Status");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?::uuid", status);
		this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?::uuid, "
				+ "'auditor', 'read')", status);
		try {
			int events = overrideEvents();
			// the role is missing
			assertThat(items(this.api.ok(this.api.get(LIST + "?approved=true&q=" + tag, this.franz)))).isEmpty();
			// the reader reads the status only through an override role
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = true WHERE id = 'viewer'");
			assertThat(items(this.api.ok(this.api.get(LIST + "?approved=true&q=" + tag, this.franz)))).isEmpty();
			assertThat(overrideEvents()).isEqualTo(events);
		}
		finally {
			this.jdbc.update("UPDATE authorization_roles SET overrides_property_visibility = false WHERE id = 'viewer'");
			this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ?::uuid", status);
			this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'public' WHERE id = ?::uuid", status);
		}
	}

	@Test
	void aValueThatIsNotABooleanGives400AndTheFilterWithoutItsPartsGives422NamingApproved() {
		assertThat(Api.status(this.api.get(LIST + "?approved=maybe", this.franz))).isEqualTo(400);
		String approved = this.jdbc.queryForObject("SELECT approved_status_value_id::text FROM continuum_model",
				String.class);
		this.jdbc.update("UPDATE continuum_model SET approved_status_value_id = NULL");
		try {
			MvcTestResult result = this.api.get(LIST + "?approved=true", this.franz);
			assertThat(Api.status(result)).isEqualTo(422);
			assertThat(Api.body(result).path("invalidFields").valueStream().map(JsonNode::asString))
				.contains("approved");
			assertThat(Api.status(this.api.get(LIST + "?approved=false", this.franz))).isEqualTo(200);
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET approved_status_value_id = ?::uuid", approved);
		}
	}

	// Requirement: Create a building block

	/** the number of related patterns of a new pattern and the status: 0, 2 and 50 are accepted, 51 is not */
	@ParameterizedTest
	@CsvSource({ "0, 201", "2, 201", "50, 201", "51, 400" })
	void aPatternIsRelatedToZeroToFiftyPatternsInTheOrderOfTheRequest(int count, int status) {
		String tag = tag();
		List<Integer> ids = patterns("Target " + tag, count);
		ObjectNode body = patternBody("Related hub " + tag, "a problem");
		ArrayNode related = body.putArray("relatedIds");
		List<Integer> reversed = new ArrayList<>(ids);
		java.util.Collections.reverse(reversed);
		reversed.forEach(related::add);
		MvcTestResult result = this.api.post(LIST, body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
		if (status == 201) {
			assertThat(targets(Api.body(result))).isEqualTo(reversed);
			assertThat(entityCount("Related hub " + tag)).isOne();
		}
		else {
			assertThat(entityCount("Related hub " + tag)).isZero();
		}
	}

	/** the number of composed building blocks of a new reference architecture */
	@ParameterizedTest
	@CsvSource({ "0, 201", "4, 201", "100, 201", "101, 400" })
	void aReferenceArchitectureIsComposedOfZeroToOneHundredAbbsAndPatterns(int count, int status) {
		String tag = tag();
		List<Integer> ids = new ArrayList<>();
		if (count > 0) {
			ObjectNode batch = Api.object().put("atomic", true);
			ArrayNode entities = batch.putArray("entities");
			for (int i = 0; i < count; i++) {
				String name = "Composed " + tag + " " + String.format("%03d", i);
				entities.add((i == count - 1 && count > 1) ? this.fixture.patternItem(name, "problem", null)
						: this.fixture.abbItem(name, "organization", null));
			}
			this.api.ok(this.api.post("/api/v1/entities/batch", batch, this.anna)).path("items")
				.forEach((entity) -> ids.add(entity.path("id").asInt()));
		}
		ObjectNode body = referenceBody("Composed platform " + tag, "organization", "approved");
		ArrayNode composed = body.putArray("composedOfIds");
		ids.forEach(composed::add);
		MvcTestResult result = this.api.post(LIST, body, this.anna);
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(status);
		if (status == 201) {
			assertThat(targets(Api.body(result))).isEqualTo(ids);
		}
		else {
			assertThat(entityCount("Composed platform " + tag)).isZero();
		}
	}

	@Test
	void theCreatedPatternAndItsConnectionsAreAuditedWithOneBatchId() {
		String tag = tag();
		int saga = this.fixture.pattern("Saga " + tag);
		ObjectNode body = patternBody("CQRS " + tag, "a problem");
		body.putArray("relatedIds").add(saga);
		JsonNode created = this.api.created(this.api.post(LIST, body, this.anna));
		List<String> batches = this.jdbc.queryForList("""
				SELECT details ->> 'batchId' FROM audit.events WHERE event_type = 'entity.created'
				AND target_id IN (?, ?)""", String.class, created.path("entityId").asString(),
				created.path("connectionIds").get(0).asString());
		assertThat(batches).hasSize(2).doesNotContainNull();
		assertThat(batches.get(0)).isEqualTo(batches.get(1));
		assertThat(names(items(this.api.ok(this.api.get(LIST + "?kind=pattern&q=CQRS " + tag, this.franz)))))
			.containsExactly("CQRS " + tag);
	}

	@Test
	void aDuplicateInARelatedOrComposedListGives400AndStoresNothing() {
		String tag = tag();
		int pattern = this.fixture.pattern("Twice " + tag);
		ObjectNode related = patternBody("Dup related " + tag, "a problem");
		related.putArray("relatedIds").add(pattern).add(pattern);
		MvcTestResult first = this.api.post(LIST, related, this.anna);
		assertThat(Api.status(first)).as(() -> Api.content(first)).isEqualTo(400);
		ObjectNode composed = referenceBody("Dup composed " + tag, "organization", "approved");
		composed.putArray("composedOfIds").add(pattern).add(pattern);
		MvcTestResult second = this.api.post(LIST, composed, this.anna);
		assertThat(Api.status(second)).isEqualTo(400);
		assertThat(entityCount("Dup related " + tag)).isZero();
		assertThat(entityCount("Dup composed " + tag)).isZero();
	}

	@Test
	void aTargetOfAnotherKindOrADeletedOrUnknownOneIsRejectedAtItsPosition() {
		String tag = tag();
		int pattern = this.fixture.pattern("Fine pattern " + tag);
		int abb = this.fixture.abb("An ABB " + tag);
		int sbb = this.fixture.sbb("An SBB " + tag, "approved");
		int gone = this.fixture.pattern("Gone pattern " + tag);
		delete(gone);
		ObjectNode abbAsRelated = patternBody("ABB related " + tag, "a problem");
		abbAsRelated.putArray("relatedIds").add(pattern).add(abb);
		MvcTestResult wrong = this.api.post(LIST, abbAsRelated, this.anna);
		assertThat(Api.status(wrong)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(wrong)).containsExactly("relatedIds[1]");
		assertThat(ContinuumFixture.codes(wrong)).containsExactly("TARGET_NOT_ALLOWED");
		for (int target : new int[] { gone, 999999 }) {
			ObjectNode body = patternBody("Gone related " + tag + target, "a problem");
			body.putArray("relatedIds").add(target);
			MvcTestResult result = this.api.post(LIST, body, this.anna);
			assertThat(Api.status(result)).isEqualTo(422);
			assertThat(ContinuumFixture.fields(result)).containsExactly("relatedIds[0]");
			assertThat(ContinuumFixture.codes(result)).containsExactly("TARGET_NOT_FOUND");
		}
		ObjectNode sbbAsComposed = referenceBody("SBB composed " + tag, "organization", "approved");
		sbbAsComposed.putArray("composedOfIds").add(sbb).add(abb);
		MvcTestResult composed = this.api.post(LIST, sbbAsComposed, this.anna);
		assertThat(Api.status(composed)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(composed)).containsExactly("composedOfIds[0]");
		ObjectNode goneComposed = referenceBody("Gone composed " + tag, "organization", "approved");
		goneComposed.putArray("composedOfIds").add(abb).add(gone);
		MvcTestResult goneResult = this.api.post(LIST, goneComposed, this.anna);
		assertThat(ContinuumFixture.fields(goneResult)).containsExactly("composedOfIds[1]");
		for (String name : List.of("ABB related ", "SBB composed ", "Gone composed ")) {
			assertThat(entityCount(name + tag)).isZero();
		}
	}

	@Test
	void aListOfAnotherKindIsRejectedNamingTheList() {
		String tag = tag();
		int abb = this.fixture.abb("Misplaced " + tag);
		ObjectNode abbBody = abbBody("ABB with composition " + tag);
		abbBody.putArray("composedOfIds").add(abb);
		MvcTestResult first = this.api.post(LIST, abbBody, this.anna);
		assertThat(Api.status(first)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(first)).containsExactly("composedOfIds");
		ObjectNode pattern = patternBody("Pattern refining " + tag, "a problem");
		pattern.putArray("refinesIds").add(abb);
		assertThat(ContinuumFixture.fields(this.api.post(LIST, pattern, this.anna))).containsExactly("refinesIds");
		ObjectNode reference = referenceBody("Reference related " + tag, "organization", "approved");
		reference.putArray("relatedIds").add(this.fixture.pattern("Other " + tag));
		MvcTestResult third = this.api.post(LIST, reference, this.anna);
		assertThat(Api.status(third)).isEqualTo(422);
		assertThat(ContinuumFixture.fields(third)).containsExactly("relatedIds");
		assertThat(entityCount("ABB with composition " + tag)).isZero();
	}

	@Test
	void aKindWhosePartIsUnsetAndAConnectionWhosePartIsUnsetAreRejected() {
		String tag = tag();
		int pattern = this.fixture.pattern("Linked " + tag);
		int abb = this.fixture.abb("Linked ABB " + tag);
		String patternPart = this.jdbc.queryForObject("SELECT pattern_metatype_id::text FROM continuum_model",
				String.class);
		String referencePart = this.jdbc.queryForObject("SELECT reference_architecture_metatype_id::text FROM continuum_model",
				String.class);
		String composedOf = this.jdbc.queryForObject("SELECT composed_of_metatype_id::text FROM continuum_model",
				String.class);
		String relatedTo = this.jdbc.queryForObject("SELECT related_to_metatype_id::text FROM continuum_model",
				String.class);
		try {
			this.jdbc.update("UPDATE continuum_model SET pattern_metatype_id = NULL");
			MvcTestResult noPattern = this.api.post(LIST, patternBody("No pattern kind " + tag, "a problem"), this.anna);
			assertThat(ContinuumFixture.fields(noPattern)).containsExactly("kind");
			this.jdbc.update("UPDATE continuum_model SET reference_architecture_metatype_id = NULL");
			MvcTestResult noReference = this.api.post(LIST, referenceBody("No reference kind " + tag, "organization",
					"approved"), this.anna);
			assertThat(Api.status(noReference)).isEqualTo(422);
			assertThat(ContinuumFixture.fields(noReference)).containsExactly("kind");
			this.jdbc.update("UPDATE continuum_model SET pattern_metatype_id = ?::uuid, "
					+ "reference_architecture_metatype_id = ?::uuid, composed_of_metatype_id = NULL, "
					+ "related_to_metatype_id = NULL", patternPart, referencePart);
			ObjectNode composed = referenceBody("No composed-of " + tag, "organization", "approved");
			composed.putArray("composedOfIds").add(abb);
			assertThat(ContinuumFixture.fields(this.api.post(LIST, composed, this.anna))).containsExactly("composedOfIds");
			ObjectNode related = patternBody("No related-to " + tag, "a problem");
			related.putArray("relatedIds").add(pattern);
			assertThat(ContinuumFixture.fields(this.api.post(LIST, related, this.anna))).containsExactly("relatedIds");
			// empty lists need no connection part
			assertThat(Api.status(this.api.post(LIST, referenceBody("Empty composed " + tag, "organization",
					"approved"), this.anna))).isEqualTo(201);
		}
		finally {
			this.jdbc.update("""
					UPDATE continuum_model SET pattern_metatype_id = ?::uuid, reference_architecture_metatype_id = ?::uuid,
					composed_of_metatype_id = ?::uuid, related_to_metatype_id = ?::uuid""", patternPart, referencePart,
					composedOf, relatedTo);
		}
		assertThat(entityCount("No pattern kind " + tag)).isZero();
		assertThat(entityCount("No composed-of " + tag)).isZero();
	}

	@Test
	void aPatternWithoutAProblemAndAnIndustryReferenceArchitectureWithoutIndustryAreRejectedAtTheirFields() {
		String tag = tag();
		int entities = count("SELECT count(*) FROM entities");
		MvcTestResult noProblem = this.api.post(LIST, patternBody("No problem " + tag, null), this.anna);
		assertThat(Api.status(noProblem)).as(() -> Api.content(noProblem)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(noProblem)).containsExactly("PROBLEM_REQUIRED");
		assertThat(ContinuumFixture.fields(noProblem))
			.containsExactly("properties[" + this.fixture.property("Pattern Problem") + "]");
		assertThat(ContinuumFixture.messages(noProblem)).containsExactly("Pattern Problem is a mandatory field.");
		MvcTestResult noIndustry = this.api.post(LIST, referenceBody("No industry " + tag, "industry", "approved"),
				this.anna);
		assertThat(Api.status(noIndustry)).isEqualTo(422);
		assertThat(ContinuumFixture.codes(noIndustry)).containsExactly("INDUSTRY_REQUIRED");
		assertThat(ContinuumFixture.fields(noIndustry))
			.containsExactly("properties[" + this.fixture.property("Industry") + "]");
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
		ObjectNode withIndustry = referenceBody("With industry " + tag, "industry", "approved");
		addProperty(withIndustry, "Industry", "Banking");
		assertThat(Api.status(this.api.post(LIST, withIndustry, this.anna))).isEqualTo(201);
	}

	@Test
	void aReferenceArchitectureWithoutCompositionAndAPatternWithoutRelationsAreCreated() {
		String tag = tag();
		assertThat(this.api.created(this.api.post(LIST, referenceBody("Draft " + tag, "organization", "proposed"),
				this.anna)).path("connectionIds")).isEmpty();
		assertThat(one("Draft " + tag).path("withoutComposition").asBoolean()).isTrue();
		assertThat(this.api.created(this.api.post(LIST, patternBody("Sidecar " + tag, "a problem"), this.anna))
			.path("connectionIds")).isEmpty();
	}

	@Test
	void importedBuildingBlocksCanBeComposedAndRelatedWithOwnConnections() {
		String tag = tag();
		int abb = this.fixture.abb("Imported ABB " + tag, "common-systems", null);
		int pattern = this.fixture.pattern("Imported pattern " + tag);
		this.jdbc.update("""
				UPDATE entities SET source_package_id = 'togaf-10-trm', source_package_version = '10.0.0',
				source_package_name = 'TOGAF 10 TRM' WHERE id IN (?, ?)""", abb, pattern);
		ObjectNode reference = referenceBody("Own platform " + tag, "organization", "approved");
		reference.putArray("composedOfIds").add(abb).add(pattern);
		JsonNode composed = this.api.created(this.api.post(LIST, reference, this.anna));
		ObjectNode related = patternBody("Own pattern " + tag, "a problem");
		related.putArray("relatedIds").add(pattern);
		JsonNode relatedCreated = this.api.created(this.api.post(LIST, related, this.anna));
		for (JsonNode connection : List.of(composed.path("connectionIds").get(0), composed.path("connectionIds").get(1),
				relatedCreated.path("connectionIds").get(0))) {
			assertThat(this.jdbc.queryForObject("SELECT source_package_id IS NULL FROM entities WHERE id = ?",
					Boolean.class, connection.asInt())).isTrue();
		}
	}

	@Test
	void aReaderCannotCreateAPatternAndNothingIsStored() {
		int entities = count("SELECT count(*) FROM entities");
		MvcTestResult result = this.api.post(LIST, patternBody("Denied " + tag(), "a problem"), this.franz);
		assertThat(Api.status(result)).isEqualTo(403);
		assertThat(count("SELECT count(*) FROM entities")).isEqualTo(entities);
	}

	// helpers

	private ObjectNode abbBody(String name) {
		ObjectNode body = Api.object().put("kind", "abb").put("name", name);
		ArrayNode properties = body.putArray("properties");
		properties.add(this.fixture.property("Continuum Level", "organization"));
		properties.add(this.fixture.property("Maturity Level", "established"));
		properties.add(this.fixture.property("ABB Governance Status", "proposed"));
		return body;
	}

	private ObjectNode patternBody(String name, String problem) {
		ObjectNode body = Api.object().put("kind", "pattern").put("name", name);
		ArrayNode properties = body.putArray("properties");
		if (problem != null) {
			properties.add(this.fixture.property("Pattern Problem", problem));
		}
		return body;
	}

	private ObjectNode referenceBody(String name, String level, String status) {
		ObjectNode body = Api.object().put("kind", "referenceArchitecture").put("name", name);
		ArrayNode properties = body.putArray("properties");
		properties.add(this.fixture.property("Continuum Level", level));
		properties.add(this.fixture.property("Maturity Level", "established"));
		properties.add(this.fixture.property("ABB Governance Status", status));
		return body;
	}

	private void addProperty(ObjectNode body, String property, String value) {
		((ArrayNode) body.path("properties")).add(this.fixture.property(property, value));
	}

	/** creates {@code count} patterns named after the tag and returns their IDs */
	private List<Integer> patterns(String tag, int count) {
		List<Integer> ids = new ArrayList<>();
		if (count == 0) {
			return ids;
		}
		ObjectNode batch = Api.object().put("atomic", true);
		ArrayNode entities = batch.putArray("entities");
		for (int i = 0; i < count; i++) {
			entities.add(this.fixture.patternItem(tag + " " + String.format("%02d", i), "problem", null));
		}
		this.api.ok(this.api.post("/api/v1/entities/batch", batch, this.anna)).path("items")
			.forEach((entity) -> ids.add(entity.path("id").asInt()));
		return ids;
	}

	/** creates {@code count} ABBs named after the prefix and returns their IDs */
	private List<Integer> abbs(String prefix, int count) {
		List<Integer> ids = new ArrayList<>();
		if (count == 0) {
			return ids;
		}
		ObjectNode batch = Api.object().put("atomic", true);
		ArrayNode entities = batch.putArray("entities");
		for (int i = 0; i < count; i++) {
			entities.add(this.fixture.abbItem(prefix + " " + String.format("%02d", i), "organization", null));
		}
		this.api.ok(this.api.post("/api/v1/entities/batch", batch, this.anna)).path("items")
			.forEach((entity) -> ids.add(entity.path("id").asInt()));
		return ids;
	}

	/** the targets of the created connections, in the order of the answer */
	private List<Integer> targets(JsonNode created) {
		return created.path("connectionIds")
			.valueStream()
			.map((connection) -> this.jdbc.queryForObject(
					"SELECT target_entity_id FROM entity_connections WHERE entity_id = ?", Integer.class,
					connection.asInt()))
			.toList();
	}

	private JsonNode one(String name) {
		return items(this.api.ok(this.api.get(LIST + "?q=" + name, this.franz))).get(0);
	}

	private int entityCount(String name) {
		return count("SELECT count(*) FROM entities WHERE name = ?", name);
	}

	private int count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Integer.class, args);
	}

	private int overrideEvents() {
		return count("SELECT count(*) FROM audit.events WHERE event_type = 'property-override-access'");
	}

	private void delete(int entity) {
		int version = this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
		MvcTestResult result = this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + entity, null, this.anna,
				"\"" + version + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
	}

	private static String tag() {
		return Api.id().substring(0, 8);
	}

	private static JsonNode items(JsonNode page) {
		return page.path("items");
	}

	private static List<String> names(JsonNode items) {
		return items.valueStream().map((item) -> item.path("name").asString()).toList();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-continuum-pattern-library").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
