package io.oea.app.documentation;

import static io.oea.app.documentation.SolutionDocumentationSupport.body;
import static io.oea.app.documentation.SolutionDocumentationSupport.content;
import static io.oea.app.documentation.SolutionDocumentationSupport.json;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Specs repository/entity-details "Entity names by ID", solution/solution-documentation "Mentions in solution
 * documents" and "Mentions at the go-live" (change us-073-entity-mentions D2, D4, D7), on an own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EntityMentionTests {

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

	private SolutionDocumentationSupport s;

	private String baseline;

	private String t1;

	private String t2;

	private String crm;

	private String analytics;

	/** A metatype whose proposed entities are mentionable before the go-live. */
	private UUID logical;

	private String suffix;

	@BeforeEach
	void fixture() {
		this.s = new SolutionDocumentationSupport(this.mvc, this.jdbc, this.sessions, this.accounts);
		this.s.fixture();
		this.suffix = UUID.randomUUID().toString().substring(0, 8);
		this.baseline = this.s.baselineId();
		this.t1 = this.s.plateau("Target 2027", this.baseline, "catalog");
		this.t2 = this.s.plateau("Target 2028", this.t1, "predecessor");
		this.crm = this.s.solutionIn(this.t1, "CRM Replacement");
		this.analytics = this.s.solutionIn(this.t2, "Analytics Platform");
		this.logical = this.s.metatype("Logical " + this.suffix);
		this.jdbc.update("UPDATE metatypes SET mentionable_before_go_live = true WHERE id = ?", this.logical);
	}

	// helpers

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-entity-mentions").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private String name(String name) {
		return name + " " + this.suffix;
	}

	private int entity(String name) {
		return this.s.entity(this.s.type, name(name));
	}

	private void delete(int entityId) {
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE id = ?", entityId);
	}

	private void rename(int entityId, String name) {
		this.jdbc.update("UPDATE entities SET name = ? WHERE id = ?", name, entityId);
	}

	private ObjectNode query(List<?> ids, List<String> deltaIds, String solutionId) {
		ObjectNode body = json();
		var idArray = body.putArray("ids");
		ids.forEach((id) -> idArray.add(((Number) id).longValue()));
		var deltaArray = body.putArray("deltaIds");
		deltaIds.forEach(deltaArray::add);
		if (solutionId != null) {
			body.put("solutionId", solutionId);
		}
		return body;
	}

	private MvcTestResult resolve(ObjectNode body, TestSession session) {
		return this.s.call(HttpMethod.POST, "/views/entities/names", body, session, null);
	}

	private JsonNode names(List<?> ids, List<String> deltaIds, String solutionId) {
		MvcTestResult result = resolve(query(ids, deltaIds, solutionId), this.s.viewer);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private static List<String> entityNames(JsonNode answer) {
		List<String> names = new ArrayList<>();
		answer.path("entities").forEach((entity) -> names.add(entity.path("name").asString()));
		return names;
	}

	private static List<String> deltaNames(JsonNode answer) {
		List<String> names = new ArrayList<>();
		answer.path("deltas").forEach((delta) -> names.add(delta.path("name").asString()));
		return names;
	}

	private String logicalDelta(String solutionId, String name) {
		return this.s.delta(solutionId, json().put("deltaType", "new").put("metatypeId", this.logical.toString())
			.put("name", name)
			.set("properties", JsonMapper.shared().createArrayNode()));
	}

	private String modifiedName(String solutionId, int entityId, String name) {
		ObjectNode body = json().put("deltaType", "modified").put("entityId", entityId).put("name", name);
		body.putArray("properties");
		return this.s.delta(solutionId, body);
	}

	private MvcTestResult search(String solutionId, String query, TestSession session) {
		return this.s.call(HttpMethod.GET, "/solutions/" + solutionId + "/mention-targets"
				+ ((query != null) ? "?" + query : ""), null, session, null);
	}

	private List<String> targets(String solutionId, String query) {
		MvcTestResult result = search(solutionId, query, this.s.viewer);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		List<String> names = new ArrayList<>();
		body(result).path("items").forEach((item) -> names.add(item.path("name").asString()));
		return names;
	}

	private void goLive(String plateau) {
		MvcTestResult result = this.s.plateauGoLive(plateau);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
	}

	private String repositoryText(String title) {
		return this.s.repositoryChapter(this.s.entity, this.s.collection, title).path("content").asString();
	}

	// Requirement: Entity names by ID

	@Test
	void aProposedEntityThatIsEditedIsAnsweredWithItsNewName() {
		String delta = logicalDelta(this.s.solution, "CRM Clowd " + this.suffix);
		ObjectNode edit = json().put("name", "CRM Cloud " + this.suffix);
		edit.putArray("properties");
		assertThat(this.s.call(HttpMethod.PUT, "/solutions/" + this.s.solution + "/deltas/" + delta, edit, this.s.michael, null))
			.hasStatus(HttpStatus.OK);

		assertThat(deltaNames(names(List.of(), List.of(delta), this.s.solution))).containsExactly("CRM Cloud " + this.suffix);
	}

	@Test
	void anActiveEntityIsAnsweredWithItsNameAndADeletedAndAnUnknownOneAreLeftOut() {
		int crmSystem = entity("CRM-System");
		int gone = entity("Gone");
		delete(gone);

		JsonNode answer = names(List.of(crmSystem, gone, 2_000_000_000), List.of(), null);

		assertThat(answer.path("entities")).hasSize(1);
		assertThat(answer.path("entities").get(0).path("id").asInt()).isEqualTo(crmSystem);
		assertThat(answer.path("entities").get(0).path("name").asString()).isEqualTo(name("CRM-System"));
		assertThat(answer.path("deltas")).isEmpty();
		// only the ID and the name are returned
		assertThat(answer.path("entities").get(0).propertyNames()).containsExactlyInAnyOrder("id", "name");
	}

	@Test
	void aRenamedEntityIsAnsweredWithTheNewNameAndARestoredOneIsAnsweredAgain() {
		int crmSystem = entity("CRM-System");
		rename(crmSystem, "Salesforce CRM " + this.suffix);
		assertThat(entityNames(names(List.of(crmSystem), List.of(), null))).containsExactly("Salesforce CRM " + this.suffix);

		delete(crmSystem);
		assertThat(names(List.of(crmSystem), List.of(), null).path("entities")).isEmpty();
		this.jdbc.update("UPDATE entities SET deleted_at = NULL WHERE id = ?", crmSystem);
		assertThat(entityNames(names(List.of(crmSystem), List.of(), null))).containsExactly("Salesforce CRM " + this.suffix);
	}

	@Test
	void aConnectionIsAnsweredAndADuplicateIsAnsweredOnce() {
		int source = entity("Source");
		int target = entity("Target");
		UUID connectionType = this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope, is_connection)
				VALUES (gen_random_uuid(), ?::uuid, ?, 'organization', true) RETURNING id""", UUID.class,
				SolutionDocumentationSupport.INSTANCE, "sdtest Flow " + this.suffix);
		int connection = this.s.entity(connectionType, name("Flow"));
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				connection, source, target);

		JsonNode answer = names(List.of(connection, source, source), List.of(), null);

		assertThat(entityNames(answer)).containsExactlyInAnyOrder(name("Flow"), name("Source"));
	}

	@ParameterizedTest
	@CsvSource({ "1,200", "200,200", "100,100" })
	void oneToTwoHundredIdsAreResolved(int entities, int total) {
		List<Integer> ids = new ArrayList<>();
		List<String> deltas = new ArrayList<>();
		for (int i = 0; i < total; i++) {
			if (i < entities) {
				ids.add(i + 1);
			}
			else {
				deltas.add(UUID.randomUUID().toString());
			}
		}

		MvcTestResult result = resolve(query(ids, deltas, null), this.s.viewer);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
	}

	@Test
	void noIdAndMoreThanTwoHundredIdsAreRejectedAndNothingIsReturned() {
		assertThat(resolve(query(List.of(), List.of(), null), this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(resolve(json(), this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
		List<Integer> ids = new ArrayList<>();
		for (int i = 1; i <= 201; i++) {
			ids.add(i);
		}
		assertThat(resolve(query(ids, List.of(), null), this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
		// 100 entity IDs and 101 delta IDs
		List<String> deltas = new ArrayList<>();
		for (int i = 0; i < 101; i++) {
			deltas.add(UUID.randomUUID().toString());
		}
		assertThat(resolve(query(ids.subList(0, 100), deltas, null), this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@ParameterizedTest
	@ValueSource(longs = { 1, 2147483647 })
	void theFirstAndTheLastEntityIdAreAccepted(long id) {
		assertThat(resolve(query(List.of(id), List.of(), null), this.s.viewer)).hasStatus(HttpStatus.OK);
	}

	@ParameterizedTest
	@ValueSource(longs = { 0, -1, 2147483648L })
	void anEntityIdOutsideTheRangeIsRejected(long id) {
		assertThat(resolve(query(List.of(id), List.of(), null), this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void aMalformedDeltaIdAndAMalformedSolutionIdAreRejected() {
		assertThat(resolve(query(List.of(), List.of("not-a-uuid"), null), this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(resolve(query(List.of(1), List.of(), "not-a-uuid"), this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void withoutEntityReadNothingIsReturned() {
		MvcTestResult result = resolve(query(List.of(this.s.entity), List.of(), null), this.s.nobody);
		assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(content(result)).doesNotContain("CRM");
	}

	@Test
	void resolvingWritesNoAuditEvent() {
		int before = this.s.count("SELECT count(*) FROM audit.events");
		names(List.of(this.s.entity), List.of(UUID.randomUUID().toString()), null);
		names(List.of(this.s.entity), List.of(), this.crm);
		search(this.crm, null, this.s.viewer);
		assertThat(this.s.count("SELECT count(*) FROM audit.events")).isEqualTo(before);
	}

	@Test
	void aProposedEntityIsLeftOutWithoutASolutionUntilItGoesLiveAndThenAnsweredWithItsEntity() {
		String delta = logicalDelta(this.s.solution, name("Customer Portal"));
		assertThat(names(List.of(), List.of(delta), null).path("deltas")).isEmpty();

		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);

		int created = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = ?", Integer.class,
				name("Customer Portal"));
		JsonNode answer = names(List.of(), List.of(delta), null);
		assertThat(answer.path("deltas")).hasSize(1);
		assertThat(answer.path("deltas").get(0).path("deltaId").asString()).isEqualTo(delta);
		assertThat(answer.path("deltas").get(0).path("name").asString()).isEqualTo(name("Customer Portal"));
		assertThat(answer.path("deltas").get(0).path("entityId").asInt()).isEqualTo(created);
		delete(created);
		assertThat(names(List.of(), List.of(delta), null).path("deltas")).isEmpty();
	}

	@Test
	void withASolutionTheNamesAreThoseOfItsState() {
		int crmSystem = entity("CRM-System");
		int gone = entity("Gone");
		delete(gone);
		modifiedName(this.crm, crmSystem, "CRM Cloud " + this.suffix);
		String portal = logicalDelta(this.crm, name("Customer Portal"));
		String backend = this.s.newDelta(this.crm, name("Portal Backend"));

		JsonNode own = names(List.of(crmSystem, gone), List.of(portal, backend), this.crm);
		// the solution of the later plateau sees the proposals of the earlier one, and its own rename not
		JsonNode later = names(List.of(crmSystem), List.of(portal), this.analytics);
		JsonNode repository = names(List.of(crmSystem), List.of(), null);

		assertThat(entityNames(own)).containsExactly("CRM Cloud " + this.suffix);
		assertThat(deltaNames(own)).containsExactlyInAnyOrder(name("Customer Portal"), name("Portal Backend"));
		own.path("deltas").forEach((delta) -> assertThat(delta.path("entityId").isNull()).isTrue());
		assertThat(entityNames(later)).containsExactly("CRM Cloud " + this.suffix);
		assertThat(deltaNames(later)).containsExactly(name("Customer Portal"));
		assertThat(entityNames(repository)).containsExactly(name("CRM-System"));
	}

	@Test
	void aRemovedProposalAndADeltaOfAnotherSolutionAreLeftOutAndAnUnknownSolutionIsNotFound() {
		String own = logicalDelta(this.crm, name("Own"));
		String otherPlateau = this.s.plateau("Other 2027", this.baseline, "catalog");
		String other = this.s.solutionIn(otherPlateau, "Other Solution");
		String foreign = logicalDelta(other, name("Foreign"));
		assertThat(deltaNames(names(List.of(), List.of(own, foreign), this.crm))).containsExactly(name("Own"));

		this.s.call(HttpMethod.DELETE, "/solutions/" + this.crm + "/deltas/" + own, null, this.s.michael, null);

		assertThat(names(List.of(), List.of(own), this.crm).path("deltas")).isEmpty();
		assertThat(resolve(query(List.of(1), List.of(), UUID.randomUUID().toString()), this.s.viewer))
			.hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void aProposedEntityThatWentLiveIsAnsweredAsItsEntityInTheStateOfALaterSolution() {
		String delta = logicalDelta(this.crm, name("Customer Portal"));
		goLive(this.t1);
		int created = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = ?", Integer.class,
				name("Customer Portal"));

		JsonNode answer = names(List.of(created), List.of(delta), this.analytics);

		assertThat(entityNames(answer)).containsExactly(name("Customer Portal"));
		assertThat(answer.path("deltas").get(0).path("entityId").asInt()).isEqualTo(created);
	}

	// Requirement: Mentions in solution documents (the search)

	@Test
	void theSearchOffersTheEntitiesOfTheContentWithPlannedNamesAndRetiringOnesButNoConnections() {
		int crmSystem = entity("CRM-System");
		int erp = entity("ERP-Core");
		int retiring = entity("Legacy");
		int gone = entity("Gone");
		delete(gone);
		modifiedName(this.crm, crmSystem, "CRM Cloud " + this.suffix);
		this.s.retiringDelta(this.crm, retiring);
		UUID connectionType = this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope, is_connection)
				VALUES (gen_random_uuid(), ?::uuid, ?, 'organization', true) RETURNING id""", UUID.class,
				SolutionDocumentationSupport.INSTANCE, "sdtest Flow " + this.suffix);
		int connection = this.s.entity(connectionType, name("Flow"));
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				connection, crmSystem, erp);

		List<String> found = targets(this.crm, "q=" + this.suffix);
		List<String> all = targets(this.crm, "q=Cloud");

		assertThat(found).containsExactly("CRM Cloud " + this.suffix, name("ERP-Core"), name("Legacy"));
		assertThat(all).containsExactly("CRM Cloud " + this.suffix);
		// the solution of the later plateau sees the baseline name, its predecessor's rename applies as a layer
		assertThat(targets(this.analytics, "q=" + this.suffix)).containsExactly("CRM Cloud " + this.suffix,
				name("ERP-Core"), name("Legacy"));
	}

	@Test
	void aProposedEntityIsOfferedOnlyForAMentionableMetatypeAndWithItsDeltaId() {
		String portal = logicalDelta(this.crm, name("Customer Portal"));
		this.s.newDelta(this.crm, name("Portal Backend"));

		MvcTestResult result = search(this.crm, "q=Portal", this.s.viewer);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		JsonNode items = body(result).path("items");
		assertThat(items).hasSize(1);
		assertThat(items.get(0).path("deltaId").asString()).isEqualTo(portal);
		assertThat(items.get(0).path("entityId").isNull()).isTrue();
		assertThat(items.get(0).path("name").asString()).isEqualTo(name("Customer Portal"));
		assertThat(items.get(0).path("metatype").path("id").asString()).isEqualTo(this.logical.toString());
		// turning the setting off hides it again
		this.jdbc.update("UPDATE metatypes SET mentionable_before_go_live = false WHERE id = ?", this.logical);
		assertThat(targets(this.crm, "q=Portal")).isEmpty();
	}

	@Test
	void aProposedEntityOfAPredecessorPlateauIsOfferedInTheSolutionOfALaterPlateauOnly() {
		logicalDelta(this.crm, name("Customer Portal"));

		assertThat(targets(this.analytics, "q=Customer Portal")).containsExactly(name("Customer Portal"));
		String sibling = this.s.solutionIn(this.t1, "Sibling");
		assertThat(targets(sibling, "q=Customer Portal")).isEmpty();
		assertThat(targets(this.s.solution, "q=Customer Portal")).isEmpty();
	}

	@Test
	void theSearchIsOrderedByNameIgnoringCaseThenIdAndPaged() {
		int first = entity("alpha");
		int second = entity("Alpha");
		entity("Beta");

		assertThat(targets(this.crm, "q=" + this.suffix + "&pageSize=2")).containsExactly(name("alpha"), name("Alpha"));
		assertThat(targets(this.crm, "q=" + this.suffix + "&pageSize=2&page=1")).containsExactly(name("Beta"));
		JsonNode page = body(search(this.crm, "q=" + this.suffix + "&pageSize=2", this.s.viewer));
		assertThat(page.path("page").path("totalElements").asInt()).isEqualTo(3);
		assertThat(page.path("items").get(0).path("entityId").asInt()).isEqualTo(first);
		assertThat(page.path("items").get(1).path("entityId").asInt()).isEqualTo(second);
	}

	@Test
	void thePercentAndTheUnderscoreAreLiteralInTheSearch() {
		entity("100% Sure");
		entity("100 Sure");
		entity("a_b");
		entity("axb");

		assertThat(targets(this.crm, "q=100% Sure")).containsExactly(name("100% Sure"));
		assertThat(targets(this.crm, "q=a_b")).containsExactly(name("a_b"));
	}

	@Test
	void theLengthOfTheQueryHasItsBoundaryAt255Characters() {
		assertThat(search(this.crm, "q=" + "a".repeat(255), this.s.viewer)).hasStatus(HttpStatus.OK);
		assertThat(search(this.crm, "q=" + "a".repeat(256), this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@ParameterizedTest
	@CsvSource({ "1,200", "200,200", "0,400", "201,400" })
	void thePageSizeHasItsBoundariesAtOneAndTwoHundred(int pageSize, int status) {
		assertThat(search(this.crm, "pageSize=" + pageSize, this.s.viewer).getResponse().getStatus()).isEqualTo(status);
	}

	@Test
	void theSearchRejectsANegativePageAnUnknownSolutionAndAReaderWithoutEntityRead() {
		assertThat(search(this.crm, "page=-1", this.s.viewer)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(search(UUID.randomUUID().toString(), null, this.s.viewer)).hasStatus(HttpStatus.NOT_FOUND);
		MvcTestResult result = search(this.crm, null, this.s.nobody);
		assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(content(result)).doesNotContain("CRM");
	}

	// Requirement: Mentions at the go-live

	@Test
	void theProjectGoLiveRewritesTheMentionOfItsOwnProposalAndLeavesTheOthersUnchanged() {
		String delta = logicalDelta(this.s.solution, name("Customer Portal"));
		String foreign = UUID.randomUUID().toString();
		int mentioned = entity("ERP-Core");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String text = "[[Customer Portal#delta:" + delta.toUpperCase() + "]] [[Old#delta:" + foreign + "]] [[ERP#entity:"
				+ mentioned + "]]\n```\n[[x#delta:" + delta + "]]\n```";
		this.s.saveOk(document, "Introduction", null, text);

		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		int created = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = ?", Integer.class,
				name("Customer Portal"));
		assertThat(repositoryText("Introduction")).isEqualTo("[[Customer Portal#entity:" + created + "]] [[Old#delta:"
				+ foreign + "]] [[ERP#entity:" + mentioned + "]]\n```\n[[x#entity:" + created + "]]\n```");
	}

	@Test
	void aCopyOfAPredecessorChapterCausesNoConflictAndTheRepositoryMentionsTheEntityByItsIdAfterTheGoLives() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		String delta = logicalDelta(this.crm, name("Customer Portal"));
		String mention = "[[Customer Portal#delta:" + delta + "]]";
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(source, "Introduction", null, "See " + mention);
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		assertThat(this.s.chapter(copy, "Introduction").path("content").asString()).isEqualTo("See " + mention);
		this.s.saveOk(copy, "Constraints", null, "Constraint with " + mention);

		goLive(this.t1);

		int created = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = ?", Integer.class,
				name("Customer Portal"));
		String entityMention = "[[Customer Portal#entity:" + created + "]]";
		assertThat(repositoryText("Introduction")).isEqualTo("See " + entityMention);
		assertThat(body(this.s.plateauPreview(this.t2)).path("solutions").get(0).path("documentationConflicts")).isEmpty();
		// the later solution changes the chapter it copied, its mention still names the delta
		this.s.saveOk(copy, "Introduction", null, "See " + mention + " and more");
		assertThat(body(this.s.plateauPreview(this.t2)).path("solutions").get(0).path("documentationConflicts")).isEmpty();

		goLive(this.t2);

		assertThat(repositoryText("Introduction")).isEqualTo("See " + entityMention + " and more");
		assertThat(repositoryText("Constraints")).isEqualTo("Constraint with " + entityMention);
	}

	@Test
	void aChapterChangedOnBothSidesStillConflictsAndTheConflictTextsAreInTheRewrittenForm() {
		String delta = logicalDelta(this.s.solution("Portal Delivery"), name("Customer Portal"));
		// the solution that proposes it goes live first
		String proposing = this.jdbc.queryForObject("SELECT solution_id::text FROM entity_deltas WHERE id = ?::uuid",
				String.class, delta);
		MvcTestResult live = this.s.goLive(proposing, this.s.michael);
		assertThat(live).as(() -> content(live)).hasStatus(HttpStatus.OK);
		int created = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = ?", Integer.class,
				name("Customer Portal"));
		this.s.repositoryStart(this.s.entity, this.s.collection);
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Base");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution [[Customer Portal#delta:" + delta + "]]");

		assertThat(this.s.conflicts(this.s.solution)).isEmpty();
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null,
				"Repository [[Customer Portal#delta:" + delta + "]]");

		List<JsonNode> conflicts = this.s.conflicts(this.s.solution);
		assertThat(conflicts).hasSize(1);
		assertThat(conflicts.get(0).path("solution").path("content").asString())
			.isEqualTo("Solution [[Customer Portal#entity:" + created + "]]");
		assertThat(conflicts.get(0).path("repository").path("content").asString())
			.isEqualTo("Repository [[Customer Portal#entity:" + created + "]]");
		assertThat(conflicts.get(0).path("base").path("content").asString()).isEqualTo("Base");
	}

	@Test
	void aCopyBetweenSolutionsIsByteIdentical() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		String delta = logicalDelta(this.crm, name("Customer Portal"));
		String text = "[[Customer Portal#delta:" + delta + "]] [[X#entity:" + this.s.entity + "]]";
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(source, "Introduction", null, text);

		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);

		assertThat(this.s.chapter(copy, "Introduction").path("content").asString()).isEqualTo(text);
	}

}
