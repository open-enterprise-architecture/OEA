package io.oea.app.documentation;

import static io.oea.app.documentation.SolutionDocumentationSupport.body;
import static io.oea.app.documentation.SolutionDocumentationSupport.content;
import static io.oea.app.documentation.SolutionDocumentationSupport.etag;
import static io.oea.app.documentation.SolutionDocumentationSupport.invalidFields;
import static io.oea.app.documentation.SolutionDocumentationSupport.json;
import static io.oea.app.documentation.SolutionDocumentationSupport.named;
import static io.oea.app.documentation.SolutionDocumentationSupport.type;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.documentation.SolutionDocumentationSupport.Event;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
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
import tools.jackson.databind.node.ObjectNode;

/**
 * Specs solution/solution-documentation (plateau mode, predecessor sources, proposed entities, notice, reassignment)
 * and solution/plateau-go-live (documentation in the plateau go-live, its conflicts and resolution), change
 * us-071-plateau-documentation, on an own database.
 *
 * <p>
 * Every test starts from the baseline, the plateau "Target 2027" (basis catalog) with the solutions "CRM Replacement"
 * and "ERP Extension", and the plateau "Target 2028" (basis predecessor) with "Analytics Platform".
 */
@SpringBootTest
@AutoConfigureMockMvc
class PlateauDocumentationTests {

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

	/** "CRM Replacement" and "ERP Extension" of Target 2027, "Analytics Platform" of Target 2028. */
	private String crm;

	private String erp;

	private String analytics;

	/** The name of the entity "CRM Replacement" proposes; unique, because the entities of the tests stay. */
	private String salesforce;

	@BeforeEach
	void fixture() {
		this.s = new SolutionDocumentationSupport(this.mvc, this.jdbc, this.sessions, this.accounts);
		this.s.fixture();
		this.baseline = this.s.baselineId();
		this.t1 = this.s.plateau("Target 2027", this.baseline, "catalog");
		this.t2 = this.s.plateau("Target 2028", this.t1, "predecessor");
		this.crm = this.s.solutionIn(this.t1, "CRM Replacement");
		this.erp = this.s.solutionIn(this.t1, "ERP Extension");
		this.analytics = this.s.solutionIn(this.t2, "Analytics Platform");
		this.salesforce = "Salesforce " + UUID.randomUUID().toString().substring(0, 8);
	}

	// helpers

	/** The repository document with the three templates, "Introduction" holding the text. */
	private void repository(String introduction) {
		this.s.repositoryWithContent(introduction);
	}

	/** Starts the document of the entity in the solution and saves the chapter. */
	private JsonNode document(String solution, String chapter, String text) {
		JsonNode document = this.s.start(solution, this.s.entity, this.s.collection);
		return this.s.saveOk(document, chapter, null, text).isMissingNode() ? document : this.s.get(document);
	}

	private JsonNode documentOf(String solution) {
		String id = this.jdbc.queryForObject("SELECT id::text FROM solution_documents WHERE solution_id = ?::uuid AND entity_id = ?",
				String.class, solution, this.s.entity);
		return this.s.get(json().put("solutionId", solution).put("id", id));
	}

	private String documentId(String solution) {
		return this.jdbc.queryForObject("SELECT id::text FROM solution_documents WHERE solution_id = ?::uuid AND entity_id = ?",
				String.class, solution, this.s.entity);
	}

	private String text(JsonNode document, String chapter) {
		return this.s.chapter(document, chapter).path("content").asString();
	}

	private String repositoryText(String chapter) {
		return this.s.repositoryChapter(this.s.entity, this.s.collection, chapter).path("content").asString();
	}

	private void goLive(String plateau) {
		MvcTestResult result = this.s.plateauGoLive(plateau);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
	}

	private JsonNode conflictsOf(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(result)).isEqualTo("urn:oea:problem:merge-required");
		return body(result).path("documentationConflicts");
	}

	private static ObjectNode merged(String token, String title, String alias, String content) {
		ObjectNode body = json().put("resolution", "merged").put("stateToken", token).put("title", title).put("content", content);
		if (alias == null) {
			body.putNull("alias");
		}
		else {
			body.put("alias", alias);
		}
		return body;
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-plateau-documentation").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	// Requirement: Documentation in plateau mode

	@Test
	void theBasisCatalogCopiesTheRepositoryDocument() {
		repository("Repository text");
		JsonNode document = this.s.start(this.crm, this.s.entity, this.s.collection);
		assertThat(document.path("readOnly").asBoolean()).isFalse();
		assertThat(text(document, "Introduction")).isEqualTo("Repository text");
		assertThat(this.jdbc.queryForObject("SELECT source_kind FROM solution_documents WHERE id = ?::uuid", String.class,
				document.path("id").asString())).isEqualTo("repository");
		assertThat(this.s.entityDocuments(this.crm, this.s.entity).path("readOnlyReason").isNull()).isTrue();
	}

	@Test
	void aPredecessorSolutionWithOneDocumentIsTheSourceOfTheCopy() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "From CRM Replacement");
		JsonNode before = this.s.entityDocuments(this.analytics, this.s.entity);
		JsonNode sources = before.path("documents").get(0).path("sources");
		assertThat(sources).hasSize(1);
		assertThat(sources.get(0).path("documentId").asString()).isEqualTo(source.path("id").asString());
		assertThat(sources.get(0).path("solution").path("solutionId").asString()).isEqualTo(this.crm);
		assertThat(sources.get(0).path("changedChapters").asInt()).isEqualTo(1);

		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);

		assertThat(text(copy, "Introduction")).isEqualTo("From CRM Replacement");
		assertThat(this.s.get(source).path("version").asLong()).isEqualTo(source.path("version").asLong());
		assertThat(this.jdbc.queryForMap("""
				SELECT source_kind, source_document_id::text AS source FROM solution_documents WHERE id = ?::uuid""",
				copy.path("id").asString())).containsEntry("source_kind", "solution")
			.containsEntry("source", source.path("id").asString());
		// the chapter keeps the repository chapter, names the source chapter, has the source's text as base and its repository
		// text as origin
		var chapter = this.jdbc.queryForMap("""
				SELECT base_chapter_id IS NOT NULL AS repo, source_chapter_id IS NOT NULL AS source, base_version, base_content,
				       origin_content, changed FROM solution_document_chapters WHERE document_id = ?::uuid AND title = 'Introduction'""",
				copy.path("id").asString());
		assertThat(chapter).containsEntry("repo", true)
			.containsEntry("source", true)
			.containsEntry("base_content", "From CRM Replacement")
			.containsEntry("origin_content", "Repository text")
			.containsEntry("changed", false);
		assertThat(chapter.get("base_version")).isNull();
		Event event = this.s.events().stream().filter((e) -> e.type().equals("documentation.document-started")).reduce((a, b) -> b)
			.orElseThrow();
		assertThat(event.details().path("sourceKind").asString()).isEqualTo("solution");
		assertThat(event.details().path("sourceSolutionId").asString()).isEqualTo(this.crm);
		assertThat(event.details().path("sourceDocumentId").asString()).isEqualTo(source.path("id").asString());
	}

	@Test
	void theCopyLeavesTheSourceAndTheRepositoryUnchanged() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "From CRM Replacement");
		this.s.start(this.analytics, this.s.entity, this.s.collection);
		assertThat(text(this.s.get(source), "Introduction")).isEqualTo("From CRM Replacement");
		assertThat(repositoryText("Introduction")).isEqualTo("Repository text");
	}

	@Test
	void theCopyReachesBackOverLayersWithoutADocument() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "From Target 2027");
		String t3 = this.s.plateau("Phase 2", this.t2, "predecessor");
		String phase = this.s.solutionIn(t3, "Phase Solution");
		JsonNode list = this.s.entityDocuments(phase, this.s.entity);
		assertThat(list.path("documents").get(0).path("sources").get(0).path("documentId").asString())
			.isEqualTo(source.path("id").asString());
		assertThat(text(this.s.start(phase, this.s.entity, this.s.collection), "Introduction")).isEqualTo("From Target 2027");
	}

	@Test
	void aLayerWithTheBasisCatalogEndsTheChain() {
		repository("Repository text");
		document(this.crm, "Introduction", "From Target 2027");
		String catalog = this.s.plateau("Fresh start", this.t2, "catalog");
		String t4 = this.s.plateau("Phase 3", catalog, "predecessor");
		String phase = this.s.solutionIn(t4, "Phase Solution");
		// Target 2027 lies behind the layer with the basis catalog
		assertThat(this.s.entityDocuments(phase, this.s.entity).path("documents").get(0).path("sources")).isEmpty();
		assertThat(text(this.s.start(phase, this.s.entity, this.s.collection), "Introduction")).isEqualTo("Repository text");
	}

	@Test
	void aPredecessorThatWentLiveIsTheRepository() {
		repository("Repository text");
		document(this.crm, "Introduction", "From CRM Replacement");
		goLive(this.t1);
		assertThat(this.s.entityDocuments(this.analytics, this.s.entity).path("documents").get(0).path("sources")).isEmpty();
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		assertThat(text(copy, "Introduction")).isEqualTo("From CRM Replacement");
		assertThat(this.jdbc.queryForObject("SELECT source_kind FROM solution_documents WHERE id = ?::uuid", String.class,
				copy.path("id").asString())).isEqualTo("repository");
	}

	@ParameterizedTest
	@ValueSource(strings = { "implemented", "archived" })
	void aCompletedPredecessorSolutionIsNoCandidate(String status) {
		repository("Repository text");
		document(this.crm, "Introduction", "From CRM Replacement");
		this.s.setStatus(this.crm, status);
		assertThat(this.s.entityDocuments(this.analytics, this.s.entity).path("documents").get(0).path("sources")).isEmpty();
		assertThat(text(this.s.start(this.analytics, this.s.entity, this.s.collection), "Introduction"))
			.isEqualTo("Repository text");
	}

	@Test
	void anEntityWithoutAnyDocumentOffersTheCollectionWithItsSourcesAndStartsFromTheTemplates() {
		JsonNode document = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Seeded in CRM Replacement");
		JsonNode offered = this.s.entityDocuments(this.analytics, this.s.entity).path("offered");
		assertThat(offered).hasSize(1);
		assertThat(offered.get(0).path("sources")).hasSize(1);
		assertThat(text(this.s.start(this.analytics, this.s.entity, this.s.collection), "Introduction"))
			.isEqualTo("Seeded in CRM Replacement");
		// without a predecessor document the templates are seeded
		int other = this.s.entity(this.s.type, "Other " + UUID.randomUUID());
		JsonNode seeded = this.s.start(this.analytics, other, this.s.collection);
		assertThat(seeded.path("chapters")).hasSize(3);
		assertThat(this.jdbc.queryForObject("SELECT source_kind FROM solution_documents WHERE id = ?::uuid", String.class,
				seeded.path("id").asString())).isEqualTo("templates");
	}

	@Test
	void theCopyTakesOverTheRemovedChaptersOfTheSourceAsInheritedAndAppliesThemWhenTheSourceNeverWentLive() {
		repository("Repository text");
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		assertThat(this.s.delete(source, "Constraints")).hasStatus(HttpStatus.OK);
		this.s.start(this.analytics, this.s.entity, this.s.collection);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM solution_document_removed_chapters WHERE document_id = ?::uuid AND inherited
				    AND base_title = 'Constraints'""", Integer.class, documentId(this.analytics))).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM solution_document_removed_chapters WHERE document_id = ?::uuid",
				Integer.class, documentId(this.crm))).isEqualTo(1);
		this.s.setStatus(this.crm, "archived");
		goLive(this.t1);
		goLive(this.t2);
		assertThat(this.s.titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).doesNotContain("Constraints");
	}

	@Test
	void anInheritedRemovalOfAChapterTheRepositoryChangedSinceConflicts() {
		repository("Repository text");
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		assertThat(this.s.delete(source, "Constraints")).hasStatus(HttpStatus.OK);
		this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.setStatus(this.crm, "archived");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Constraints", null, "Anna wrote this");
		goLive(this.t1);
		JsonNode conflicts = conflictsOf(this.s.plateauGoLive(this.t2));
		assertThat(conflicts).hasSize(1);
		assertThat(conflicts.get(0).path("kind").asString()).isEqualTo("deleted-in-solution");
	}

	// Requirement: Choosing the predecessor version

	@Test
	void twoCandidatesNeedAChoiceAndTheCopyUsesTheChosenOne() {
		repository("Repository text");
		JsonNode first = document(this.crm, "Introduction", "From CRM Replacement");
		JsonNode second = document(this.erp, "Introduction", "From ERP Extension");
		JsonNode sources = this.s.entityDocuments(this.analytics, this.s.entity).path("documents").get(0).path("sources");
		assertThat(sources).hasSize(2);
		assertThat(sources.get(0).path("solution").path("name").asString()).startsWith("CRM Replacement");
		assertThat(sources.get(1).path("solution").path("name").asString()).startsWith("ERP Extension");

		MvcTestResult missing = this.s.startFrom(this.analytics, this.s.entity, this.s.collection, null);
		assertThat(missing).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(missing)).containsExactly("sourceDocumentId");
		assertThat(this.s.count("SELECT count(*) FROM solution_documents WHERE solution_id = ?::uuid", this.analytics)).isZero();

		JsonNode copy = this.s.startFromOk(this.analytics, this.s.entity, this.s.collection, second.path("id").asString());
		assertThat(text(copy, "Introduction")).isEqualTo("From ERP Extension");
		assertThat(first.path("id").asString()).isNotEqualTo(second.path("id").asString());
	}

	@Test
	void aSourceThatIsNoCandidateIsRejected() {
		repository("Repository text");
		document(this.crm, "Introduction", "From CRM Replacement");
		JsonNode own = document(this.erp, "Introduction", "From ERP Extension");
		this.s.setStatus(this.erp, "archived");
		for (String source : List.of(UUID.randomUUID().toString(), own.path("id").asString())) {
			MvcTestResult result = this.s.startFrom(this.analytics, this.s.entity, this.s.collection, source);
			assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
			assertThat(invalidFields(result)).containsExactly("sourceDocumentId");
		}
		assertThat(this.s.count("SELECT count(*) FROM solution_documents WHERE solution_id = ?::uuid", this.analytics)).isZero();
	}

	@Test
	void oneCandidateIsCopiedWithOrWithoutTheChoiceButNoCandidateGivesNoChoice() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "From CRM Replacement");
		assertThat(this.s.startFrom(this.analytics, this.s.entity, this.s.collection, source.path("id").asString()))
			.hasStatus(HttpStatus.CREATED);
		// no candidate in the plateau of "ERP Extension" (the first plateau has none before it)
		MvcTestResult none = this.s.startFrom(this.erp, this.s.entity, this.s.collection, source.path("id").asString());
		assertThat(none).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(none)).containsExactly("sourceDocumentId");
	}

	@Test
	void startingNeedsTheWritePermission() {
		repository("Repository text");
		document(this.crm, "Introduction", "From CRM Replacement");
		MvcTestResult result = this.s.startCall(this.analytics, this.s.startBody(this.s.entity, null, this.s.collection), this.s.viewer);
		assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents WHERE solution_id = ?::uuid", this.analytics)).isZero();
	}

	// Requirement: Proposed entities of a predecessor

	@Test
	void aProposedEntityOfAPredecessorSolutionIsDocumentedAndBoundWhenItGoesLive() {
		String delta = this.s.newDelta(this.crm, this.salesforce);
		JsonNode source = this.s.startDelta(this.crm, delta, this.s.collection);
		this.s.saveOk(source, "Introduction", null, "Salesforce intro");

		JsonNode list = body(this.s.call(HttpMethod.GET, "/solutions/" + this.analytics + "/entity-documentation?deltaId=" + delta,
				null, this.s.viewer, null));
		assertThat(list.path("readOnly").asBoolean()).isFalse();
		assertThat(list.path("offered").get(0).path("sources")).hasSize(1);
		MvcTestResult started = this.s.startCall(this.analytics, this.s.startBody(null, delta, this.s.collection), this.s.michael);
		assertThat(started).as(() -> content(started)).hasStatus(HttpStatus.CREATED);
		JsonNode copy = body(started);
		assertThat(text(copy, "Introduction")).isEqualTo("Salesforce intro");
		assertThat(copy.path("subject").path("deltaId").asString()).isEqualTo(delta);

		goLive(this.t1);

		int created = this.jdbc.queryForObject("SELECT id FROM entities WHERE name = ?", Integer.class, this.salesforce);
		assertThat(this.jdbc.queryForMap("SELECT entity_id, delta_id FROM solution_documents WHERE id = ?::uuid",
				copy.path("id").asString())).containsEntry("entity_id", created).containsEntry("delta_id", null);
		// the own document of the predecessor keeps its delta
		assertThat(this.jdbc.queryForObject("SELECT delta_id::text FROM solution_documents WHERE id = ?::uuid", String.class,
				source.path("id").asString())).isEqualTo(delta);
		Event event = this.s.events().stream()
			.filter((e) -> e.type().equals("solution.went-live") && e.details().path("name").asString().startsWith("CRM Replacement"))
			.findFirst()
			.orElseThrow();
		assertThat(event.details().path("documentsBound").asInt()).isEqualTo(1);
		// and the later go-live adds the chapters it copied from the entity's document, which now exists
		goLive(this.t2);
		assertThat(this.s.repositoryChapter(created, this.s.collection, "Introduction").path("content").asString())
			.isEqualTo("Salesforce intro");
	}

	@Test
	void aDeltaOfASolutionOutsideTheLayersIsNotFound() {
		String otherPlateau = this.s.plateau("Other 2027", this.baseline, "catalog");
		String other = this.s.solutionIn(otherPlateau, "Other Solution");
		String delta = this.s.newDelta(other, "Elsewhere");
		MvcTestResult result = this.s.startCall(this.analytics, this.s.startBody(null, delta, this.s.collection), this.s.michael);
		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(this.s.call(HttpMethod.GET, "/solutions/" + this.analytics + "/entity-documentation?deltaId=" + delta, null,
				this.s.viewer, null)).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void removingTheDeltaKeepsTheDocumentOfALaterSolutionAsOrphaned() {
		String delta = this.s.newDelta(this.crm, this.salesforce);
		JsonNode source = this.s.startDelta(this.crm, delta, this.s.collection);
		this.s.saveOk(source, "Introduction", null, "Salesforce intro");
		JsonNode copy = body(this.s.startCall(this.analytics, this.s.startBody(null, delta, this.s.collection), this.s.michael));

		JsonNode deltas = body(this.s.call(HttpMethod.GET, "/solutions/" + this.crm + "/deltas", null, this.s.michael, null));
		assertThat(deltas.path("items").get(0).path("documentsInOtherSolutions").asInt()).isEqualTo(1);

		MvcTestResult removed = this.s.call(HttpMethod.DELETE, "/solutions/" + this.crm + "/deltas/" + delta, null, this.s.michael, null);
		assertThat(removed).hasStatus(HttpStatus.NO_CONTENT);

		assertThat(this.s.count("SELECT count(*) FROM solution_documents WHERE id = ?::uuid", source.path("id").asString())).isZero();
		JsonNode orphan = this.s.get(copy);
		assertThat(orphan.path("orphaned").asBoolean()).isTrue();
		assertThat(orphan.path("readOnly").asBoolean()).isTrue();
		assertThat(orphan.path("readOnlyReason").asString()).isEqualTo("not-in-baseline");
		assertThat(orphan.path("subject").path("name").asString()).isEqualTo(this.salesforce);
		assertThat(this.jdbc.queryForObject("SELECT subject_name FROM solution_documents WHERE id = ?::uuid", String.class,
				copy.path("id").asString())).isEqualTo(this.salesforce);
		Event event = this.s.jdbcEvents("solution.delta-removed").get(0);
		assertThat(event.details().path("documentsInOtherSolutions").asInt()).isEqualTo(1);
		assertThat(this.s.call(HttpMethod.GET, this.s.documents(this.analytics), null, this.s.viewer, null)).hasStatus(HttpStatus.OK);
	}

	@Test
	void anOrphanedDocumentIsReadOnlyCanBeDiscardedAndIsNotAppliedAtTheGoLive() {
		String delta = this.s.newDelta(this.crm, this.salesforce);
		this.s.startDelta(this.crm, delta, this.s.collection);
		JsonNode copy = body(this.s.startCall(this.analytics, this.s.startBody(null, delta, this.s.collection), this.s.michael));
		this.s.setStatus(this.crm, "archived");
		JsonNode orphan = this.s.get(copy);
		assertThat(orphan.path("orphaned").asBoolean()).isTrue();
		assertThat(orphan.path("readOnlyReason").asString()).isEqualTo("not-in-baseline");
		MvcTestResult write = this.s.save(orphan, named(orphan, "Introduction"), "Introduction", null, "x");
		assertThat(write).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(write)).containsExactly("readOnlyReason");
		MvcTestResult page = this.s.call(HttpMethod.GET, this.s.documents(this.analytics), null, this.s.viewer, null);
		assertThat(body(page).path("items").get(0).path("orphaned").asBoolean()).isTrue();

		goLive(this.t1);
		MvcTestResult preview = this.s.plateauPreview(this.t2);
		assertThat(preview).hasStatus(HttpStatus.OK);
		assertThat(body(preview).path("counts").path("documentsChanged").asInt()).isZero();
		goLive(this.t2);
		assertThat(this.s.count("SELECT count(*) FROM entities WHERE name = ?", this.salesforce)).isZero();
		assertThat(this.s.call(HttpMethod.DELETE, this.s.path(copy), null, this.s.michael, etag(orphan.path("version").asLong())))
			.hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void anOrphanedDocumentCanBeDiscardedAndABasisChangedToCatalogOrphansToo() {
		String delta = this.s.newDelta(this.crm, this.salesforce);
		this.s.startDelta(this.crm, delta, this.s.collection);
		JsonNode copy = body(this.s.startCall(this.analytics, this.s.startBody(null, delta, this.s.collection), this.s.michael));
		assertThat(this.s.get(copy).path("orphaned").asBoolean()).isFalse();
		this.jdbc.update("UPDATE plateaus SET basis = 'catalog' WHERE id = ?::uuid", this.t2);
		JsonNode orphan = this.s.get(copy);
		assertThat(orphan.path("orphaned").asBoolean()).isTrue();
		assertThat(this.s.collectionDeletion(this.s.collection)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		MvcTestResult discard = this.s.call(HttpMethod.DELETE, this.s.path(copy), null, this.s.michael,
				etag(orphan.path("version").asLong()));
		assertThat(discard).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents WHERE id = ?::uuid", copy.path("id").asString())).isZero();
	}

	@Test
	void anEntityRetiredByAPredecessorSolutionIsReadOnlyInALaterSolution() {
		repository("Repository text");
		this.s.retiringDelta(this.crm, this.s.entity);
		MvcTestResult start = this.s.startCall(this.analytics, this.s.startBody(this.s.entity, null, this.s.collection), this.s.michael);
		assertThat(start).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(start)).containsExactly("readOnlyReason");
		JsonNode list = this.s.entityDocuments(this.analytics, this.s.entity);
		assertThat(list.path("readOnlyReason").asString()).isEqualTo("retiring");
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isZero();
	}

	@Test
	void aCompletedSolutionWinsOverTheOtherReasons() {
		String delta = this.s.newDelta(this.crm, this.salesforce);
		this.s.startDelta(this.crm, delta, this.s.collection);
		JsonNode copy = body(this.s.startCall(this.analytics, this.s.startBody(null, delta, this.s.collection), this.s.michael));
		this.s.setStatus(this.crm, "archived");
		this.s.setStatus(this.analytics, "implemented");
		assertThat(this.s.get(copy).path("readOnlyReason").asString()).isEqualTo("solution-completed");
		MvcTestResult write = this.s.save(copy, named(this.s.get(copy), "Introduction"), "Introduction", null, "x");
		assertThat(type(write)).isEqualTo("urn:oea:problem:solution-completed");
	}

	// Requirement: Documentation in a plateau go-live

	@Test
	void twoSolutionsChangingDifferentChaptersAreBothApplied() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(first, "Constraints", null, "Quality goals of CRM");
		JsonNode second = this.s.start(this.erp, this.s.entity, this.s.collection);
		this.s.saveOk(second, "Context", null, "Risks of ERP");

		JsonNode preview = body(this.s.plateauPreview(this.t1));
		assertThat(preview.path("counts").path("documentsChanged").asInt()).isEqualTo(2);
		assertThat(preview.path("solutions").get(0).path("counts").path("documentsChanged").asInt()).isEqualTo(1);
		assertThat(preview.path("solutions").get(0).path("documentationConflicts")).isEmpty();

		goLive(this.t1);

		assertThat(repositoryText("Constraints")).isEqualTo("Quality goals of CRM");
		assertThat(repositoryText("Context")).isEqualTo("Risks of ERP");
		assertThat(repositoryText("Introduction")).isEqualTo("Repository text");
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM entity_document_chapter_versions v JOIN entity_document_chapters c ON c.id = v.chapter_id
				WHERE v.solution_id = ?::uuid AND c.title = 'Constraints'""", Integer.class, this.crm)).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM entity_document_chapter_versions v JOIN entity_document_chapters c ON c.id = v.chapter_id
				WHERE v.solution_id = ?::uuid AND c.title = 'Context'""", Integer.class, this.erp)).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT (details->>'documentsChanged')::int FROM audit.events "
				+ "WHERE event_type = 'plateau.went-live' ORDER BY id DESC LIMIT 1", Integer.class)).isEqualTo(2);
		assertThat(this.jdbc.queryForObject("SELECT live_chapter_id IS NOT NULL FROM solution_document_chapters "
				+ "WHERE document_id = ?::uuid AND title = 'Constraints'", Boolean.class, documentId(this.crm))).isTrue();
	}

	@Test
	void theSameChapterChangedByBothConflictsForTheLaterSolutionAndChangesNothing() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(first, "Constraints", null, "CRM text");
		JsonNode second = this.s.start(this.erp, this.s.entity, this.s.collection);
		this.s.saveOk(second, "Constraints", null, "ERP text");

		JsonNode preview = body(this.s.plateauPreview(this.t1));
		JsonNode conflicts = preview.path("solutions").get(1).path("documentationConflicts");
		assertThat(conflicts).hasSize(1);
		assertThat(conflicts.get(0).path("kind").asString()).isEqualTo("changed-in-both");
		assertThat(conflicts.get(0).path("solutionId").asString()).isEqualTo(this.erp);
		assertThat(conflicts.get(0).path("origin").path("kind").asString()).isEqualTo("solution");
		assertThat(conflicts.get(0).path("origin").path("solutionId").asString()).isEqualTo(this.crm);
		assertThat(conflicts.get(0).path("origin").path("name").asString()).startsWith("CRM Replacement");
		assertThat(conflicts.get(0).path("stateToken").asString()).matches("[0-9a-f]{64}");
		assertThat(preview.path("solutions").get(0).path("documentationConflicts")).isEmpty();

		MvcTestResult result = this.s.plateauGoLive(this.t1);
		JsonNode stopped = conflictsOf(result);
		assertThat(stopped).hasSize(1);
		assertThat(stopped.get(0).path("solutionId").asString()).isEqualTo(this.erp);
		assertThat(stopped.get(0).path("chapterTitle").asString()).isEqualTo("Constraints");
		assertThat(repositoryText("Constraints")).isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT status FROM plateaus WHERE id = ?::uuid", String.class, this.t1)).isEqualTo("target");
		assertThat(this.jdbc.queryForObject("SELECT status FROM solutions WHERE id = ?::uuid", String.class, this.crm))
			.isNotEqualTo("implemented");
	}

	@Test
	void onlyTheEarlierSolutionChangingTheChapterIsNoConflict() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(first, "Constraints", null, "CRM text");
		this.s.start(this.erp, this.s.entity, this.s.collection);
		assertThat(this.s.plateauPreview(this.t1)).hasStatus(HttpStatus.OK);
		assertThat(body(this.s.plateauPreview(this.t1)).path("solutions").get(1).path("documentationConflicts")).isEmpty();
		goLive(this.t1);
		assertThat(repositoryText("Constraints")).isEqualTo("CRM text");
	}

	@Test
	void theSourceSolutionGoingLiveAndTheLaterSolutionKeepingTheChapterTakesTheSourcesText() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "First of CRM");
		this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.saveOk(source, "Introduction", null, "Second of CRM");

		goLive(this.t1);
		goLive(this.t2);

		assertThat(repositoryText("Introduction")).isEqualTo("Second of CRM");
	}

	@Test
	void theSourceChangingTheChapterAfterTheCopyAndTheLaterSolutionToo() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "First of CRM");
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.saveOk(copy, "Introduction", null, "Analytics text");
		this.s.saveOk(source, "Introduction", null, "Second of CRM");
		goLive(this.t1);

		JsonNode conflicts = conflictsOf(this.s.plateauGoLive(this.t2));
		assertThat(conflicts).hasSize(1);
		assertThat(conflicts.get(0).path("solutionId").asString()).isEqualTo(this.analytics);
		assertThat(conflicts.get(0).path("origin").path("kind").asString()).isEqualTo("repository");
		assertThat(repositoryText("Introduction")).isEqualTo("Second of CRM");
	}

	@Test
	void aSourceThatNeverWentLiveIsTakenOverWithItsUnchangedChapters() {
		repository("Repository text");
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(source, "Introduction", null, "Quality goals");
		this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.setStatus(this.crm, "archived");
		this.s.jdbcDiscard(documentId(this.crm));

		goLive(this.t1);
		goLive(this.t2);

		assertThat(repositoryText("Introduction")).isEqualTo("Quality goals");
		assertThat(repositoryText("Constraints")).isEmpty();
	}

	@Test
	void aRepositoryChangeSinceTheSourceCopiedOnlyConflictsWhereTheChapterDiffers() {
		repository("Repository text");
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(source, "Introduction", null, "Quality goals");
		this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.setStatus(this.crm, "archived");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Anna's text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Context", null, "Anna's context");
		goLive(this.t1);

		JsonNode conflicts = conflictsOf(this.s.plateauGoLive(this.t2));
		assertThat(conflicts).hasSize(1);
		assertThat(conflicts.get(0).path("chapterTitle").asString()).isEqualTo("Introduction");
		assertThat(conflicts.get(0).path("kind").asString()).isEqualTo("changed-in-both");
		assertThat(repositoryText("Context")).isEqualTo("Anna's context");
	}

	@Test
	void aChapterTheSourceAddedIsCreatedWhenItNeverWentLive() {
		repository("Repository text");
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.createOk(source, null, "Risks");
		this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.setStatus(this.crm, "archived");
		goLive(this.t1);
		goLive(this.t2);
		assertThat(this.s.titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).contains("Risks");
	}

	@Test
	void aChapterTheSourceAddedMapsThroughTheLiveChapterAndItsDeletionDeletesIt() {
		repository("Repository text");
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.createOk(source, null, "Risks");
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		goLive(this.t1);
		assertThat(this.s.titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).contains("Risks");
		assertThat(this.s.delete(copy, "Risks")).hasStatus(HttpStatus.OK);
		goLive(this.t2);
		assertThat(this.s.titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).doesNotContain("Risks");
	}

	@Test
	void aDeletionOnOneSideAndAChangeOnTheOtherConflictInBothDirections() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		JsonNode second = this.s.start(this.erp, this.s.entity, this.s.collection);
		// CRM Replacement deletes "Constraints", ERP Extension changes it
		assertThat(this.s.delete(first, "Constraints")).hasStatus(HttpStatus.OK);
		this.s.saveOk(second, "Constraints", null, "ERP changed it");
		JsonNode conflicts = conflictsOf(this.s.plateauGoLive(this.t1));
		assertThat(conflicts).hasSize(1);
		assertThat(conflicts.get(0).path("kind").asString()).isEqualTo("deleted-in-repository");
		assertThat(conflicts.get(0).path("solutionId").asString()).isEqualTo(this.erp);

		// the other direction: CRM Replacement changes "Context", ERP Extension deletes it
		this.s.saveOk(first, "Context", null, "CRM changed it");
		assertThat(this.s.delete(second, "Context")).hasStatus(HttpStatus.OK);
		JsonNode both = conflictsOf(this.s.plateauGoLive(this.t1));
		assertThat(both.findValuesAsString("kind")).contains("deleted-in-solution", "deleted-in-repository");
	}

	// Requirement: Resolution of plateau documentation conflicts

	/** CRM Replacement and ERP Extension both change "Constraints"; answers the conflict of ERP Extension. */
	private JsonNode solutionAgainstSolution() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(first, "Constraints", null, "CRM text");
		JsonNode second = this.s.start(this.erp, this.s.entity, this.s.collection);
		this.s.saveOk(second, "Constraints", null, "ERP text");
		return this.s.conflict(this.erp, "Constraints");
	}

	@Test
	void theConflictShowsTheCopiedTheStateAndTheSolutionTextWithTheOrigin() {
		JsonNode conflict = solutionAgainstSolution();
		assertThat(conflict.path("base").path("content").asString()).isEmpty();
		assertThat(conflict.path("repository").path("content").asString()).isEqualTo("CRM text");
		assertThat(conflict.path("repository").path("version").isNull()).isTrue();
		assertThat(conflict.path("solution").path("content").asString()).isEqualTo("ERP text");
		assertThat(conflict.path("origin").path("name").asString()).startsWith("CRM Replacement");
	}

	@Test
	void aMergedResolutionAgainstTheStateLetsTheGoLiveRun() {
		JsonNode conflict = solutionAgainstSolution();
		JsonNode document = documentOf(this.erp);
		JsonNode chapter = named(document, "Constraints");
		MvcTestResult result = this.s.resolve(document, conflict.path("chapterId").asString(),
				merged(conflict.path("stateToken").asString(), "Constraints", null, "Merged text"), chapter.path("version").asLong());
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		assertThat(this.s.conflicts(this.erp)).isEmpty();
		Event event = this.s.events().stream().filter((e) -> e.type().equals("documentation.conflict-resolved")).findFirst()
			.orElseThrow();
		assertThat(event.details().path("origin").asString()).isEqualTo(this.crm);

		goLive(this.t1);

		assertThat(repositoryText("Constraints")).isEqualTo("Merged text");
	}

	@Test
	void aStaleStateTokenIsRejectedAndTheConflictStays() {
		JsonNode conflict = solutionAgainstSolution();
		JsonNode first = documentOf(this.crm);
		this.s.saveOk(first, "Constraints", null, "CRM text again");
		JsonNode document = documentOf(this.erp);
		MvcTestResult result = this.s.resolve(document, conflict.path("chapterId").asString(),
				merged(conflict.path("stateToken").asString(), "Constraints", null, "Merged text"),
				named(document, "Constraints").path("version").asLong());
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(result)).containsExactly("stateToken");
		assertThat(this.s.conflicts(this.erp)).hasSize(1);
		assertThat(text(documentOf(this.erp), "Constraints")).isEqualTo("ERP text");
		// the new token resolves
		JsonNode fresh = this.s.conflict(this.erp, "Constraints");
		assertThat(this.s.resolve(document, fresh.path("chapterId").asString(),
				merged(fresh.path("stateToken").asString(), "Constraints", null, "Merged text"),
				named(this.s.get(document), "Constraints").path("version").asLong())).hasStatus(HttpStatus.OK);
	}

	@Test
	void aRepositorySaveInvalidatesTheTokenOfAConflictAgainstTheRepository() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "First of CRM");
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.saveOk(copy, "Introduction", null, "Analytics text");
		this.s.saveOk(source, "Introduction", null, "Second of CRM");
		goLive(this.t1);
		JsonNode conflict = this.s.conflict(this.analytics, "Introduction");
		assertThat(conflict.path("origin").path("kind").asString()).isEqualTo("repository");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Anna wrote this");
		JsonNode document = this.s.get(copy);
		long version = named(document, "Introduction").path("version").asLong();
		MvcTestResult stale = this.s.resolve(document, conflict.path("chapterId").asString(),
				merged(conflict.path("stateToken").asString(), "Introduction", null, "Merged text"), version);
		assertThat(stale).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(stale)).containsExactly("stateToken");
		assertThat(this.s.conflicts(this.analytics)).hasSize(1);
		JsonNode fresh = this.s.conflict(this.analytics, "Introduction");
		assertThat(fresh.path("repository").path("content").asString()).isEqualTo("Anna wrote this");
		assertThat(this.s.resolve(document, fresh.path("chapterId").asString(),
				merged(fresh.path("stateToken").asString(), "Introduction", null, "Merged text"), version)).hasStatus(HttpStatus.OK);
		goLive(this.t2);
		assertThat(repositoryText("Introduction")).isEqualTo("Merged text");
	}

	@Test
	void droppingAChapterTheStateDeletedRemovesItFromTheSolutionDocument() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		JsonNode second = this.s.start(this.erp, this.s.entity, this.s.collection);
		assertThat(this.s.delete(first, "Constraints")).hasStatus(HttpStatus.OK);
		this.s.saveOk(second, "Constraints", null, "ERP changed it");
		JsonNode conflict = this.s.conflict(this.erp, "Constraints");
		MvcTestResult dropped = this.s.resolve(second, conflict.path("chapterId").asString(), json().put("resolution", "drop"),
				named(this.s.get(second), "Constraints").path("version").asLong());
		assertThat(dropped).as(() -> content(dropped)).hasStatus(HttpStatus.OK);
		assertThat(SolutionDocumentationSupport.titles(this.s.get(second))).doesNotContain("Constraints");
		assertThat(this.s.conflicts(this.erp)).isEmpty();
		goLive(this.t1);
		assertThat(this.s.titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).doesNotContain("Constraints");
	}

	@ParameterizedTest
	@CsvSource(textBlock = """
			both,true,true,BAD_REQUEST
			neither,false,false,BAD_REQUEST
			token-only,false,true,OK
			version-only,true,false,UNPROCESSABLE_CONTENT
			""")
	void exactlyOneOfRepositoryVersionAndStateTokenIsSentAndAPlateauSolutionTakesTheToken(String name, boolean version,
			boolean token, String status) {
		JsonNode conflict = solutionAgainstSolution();
		JsonNode document = documentOf(this.erp);
		ObjectNode body = merged(conflict.path("stateToken").asString(), "Constraints", null, "Merged text");
		if (!token) {
			body.remove("stateToken");
		}
		if (version) {
			body.put("repositoryVersion", 1);
		}
		MvcTestResult result = this.s.resolve(document, conflict.path("chapterId").asString(), body,
				named(document, "Constraints").path("version").asLong());
		assertThat(result).as(() -> name + ": " + content(result)).hasStatus(HttpStatus.valueOf(status));
	}

	@ParameterizedTest
	@CsvSource(textBlock = """
			63,a,BAD_REQUEST
			64,a,OK
			65,a,BAD_REQUEST
			64,A,BAD_REQUEST
			""")
	void theStateTokenHasExactly64LowercaseHexadecimalCharacters(int length, String letter, String status) {
		JsonNode conflict = solutionAgainstSolution();
		JsonNode document = documentOf(this.erp);
		String token = (length == 64 && "a".equals(letter)) ? conflict.path("stateToken").asString() : letter.repeat(length);
		MvcTestResult result = this.s.resolve(document, conflict.path("chapterId").asString(),
				merged(token, "Constraints", null, "Merged text"), named(document, "Constraints").path("version").asLong());
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.valueOf(status));
	}

	@Test
	void aProjectSolutionTakesNoStateToken() {
		repository("Repository text");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		MvcTestResult result = this.s.resolve(document, UUID.randomUUID().toString(),
				merged("a".repeat(64), "Introduction", null, "x"), 1L);
		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(result)).containsExactly("stateToken");
	}

	@ParameterizedTest
	@CsvSource({ "100000,200,OK", "100001,200,BAD_REQUEST", "100000,201,BAD_REQUEST" })
	void theMergedTextKeepsTheChapterLimits(int content, int title, String status) {
		JsonNode conflict = solutionAgainstSolution();
		JsonNode document = documentOf(this.erp);
		MvcTestResult result = this.s.resolve(document, conflict.path("chapterId").asString(),
				merged(conflict.path("stateToken").asString(), "t".repeat(title), null, "m".repeat(content)),
				named(document, "Constraints").path("version").asLong());
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.valueOf(status));
	}

	@Test
	void resolvingNeedsTheWritePermissionAndAFreshVersion() {
		JsonNode conflict = solutionAgainstSolution();
		JsonNode document = documentOf(this.erp);
		ObjectNode body = merged(conflict.path("stateToken").asString(), "Constraints", null, "Merged text");
		long version = named(document, "Constraints").path("version").asLong();
		MvcTestResult forbidden = this.s.call(HttpMethod.POST, this.s.path(document) + "/conflicts/" + conflict.path("chapterId").asString(),
				body, this.s.viewer, etag(version));
		assertThat(forbidden).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.s.resolve(document, conflict.path("chapterId").asString(), body, version + 1)).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(this.s.conflicts(this.erp)).hasSize(1);
	}

	@Test
	void keepingAChapterAddsItAsNewAndDroppingItDeletesIt() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		JsonNode second = this.s.start(this.erp, this.s.entity, this.s.collection);
		assertThat(this.s.delete(first, "Constraints")).hasStatus(HttpStatus.OK);
		this.s.saveOk(second, "Constraints", null, "ERP changed it");
		JsonNode conflict = this.s.conflict(this.erp, "Constraints");
		MvcTestResult kept = this.s.resolve(second, conflict.path("chapterId").asString(), json().put("resolution", "keep"),
				named(this.s.get(second), "Constraints").path("version").asLong());
		assertThat(kept).as(() -> content(kept)).hasStatus(HttpStatus.OK);
		assertThat(this.s.conflicts(this.erp)).isEmpty();
		goLive(this.t1);
		assertThat(repositoryText("Constraints")).isEqualTo("ERP changed it");
	}

	@Test
	void aDeletionConflictIsAcceptedAgainstTheStateOrWithdrawn() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(first, "Constraints", null, "CRM changed it");
		JsonNode second = this.s.start(this.erp, this.s.entity, this.s.collection);
		assertThat(this.s.delete(second, "Constraints")).hasStatus(HttpStatus.OK);
		JsonNode conflict = this.s.conflict(this.erp, "Constraints");
		assertThat(conflict.path("kind").asString()).isEqualTo("deleted-in-solution");
		assertThat(conflict.path("solution").isNull()).isTrue();
		JsonNode document = this.s.get(second);
		MvcTestResult kept = this.s.resolve(document, conflict.path("chapterId").asString(),
				json().put("resolution", "keep-deletion").put("stateToken", conflict.path("stateToken").asString()),
				document.path("version").asLong());
		assertThat(kept).as(() -> content(kept)).hasStatus(HttpStatus.OK);
		assertThat(this.s.conflicts(this.erp)).isEmpty();
		goLive(this.t1);
		assertThat(this.s.titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).doesNotContain("Constraints");
	}

	@Test
	void aWithdrawnDeletionBringsTheStateTextBack() {
		repository("Repository text");
		JsonNode first = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.saveOk(first, "Constraints", null, "CRM changed it");
		JsonNode second = this.s.start(this.erp, this.s.entity, this.s.collection);
		assertThat(this.s.delete(second, "Constraints")).hasStatus(HttpStatus.OK);
		JsonNode conflict = this.s.conflict(this.erp, "Constraints");
		JsonNode document = this.s.get(second);
		MvcTestResult result = this.s.resolve(document, conflict.path("chapterId").asString(),
				json().put("resolution", "withdraw-deletion").put("stateToken", conflict.path("stateToken").asString()),
				document.path("version").asLong());
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		assertThat(text(this.s.get(second), "Constraints")).isEqualTo("CRM changed it");
		assertThat(this.s.conflicts(this.erp)).isEmpty();
		goLive(this.t1);
		assertThat(repositoryText("Constraints")).isEqualTo("CRM changed it");
	}

	// Requirement: Predecessor notice

	@Test
	void theNoticeNamesTheChaptersTheSourceChangedAddedOrDeletedSinceTheCopy() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "First of CRM");
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		assertThat(this.s.get(copy).path("sourceChanges").isNull()).isTrue();
		this.s.saveOk(source, "Introduction", null, "Second of CRM");
		this.s.createOk(source, null, "Risks");
		assertThat(this.s.delete(source, "Context")).hasStatus(HttpStatus.OK);

		JsonNode notice = this.s.get(copy).path("sourceChanges");
		assertThat(notice.path("solution").path("solutionId").asString()).isEqualTo(this.crm);
		assertThat(notice.path("chapters").findValuesAsString("")).isEmpty();
		List<String> titles = new java.util.ArrayList<>();
		notice.path("chapters").forEach((title) -> titles.add(title.asString()));
		assertThat(titles).containsExactlyInAnyOrder("Introduction", "Risks", "Context");
		JsonNode page = body(this.s.call(HttpMethod.GET, this.s.documents(this.analytics), null, this.s.viewer, null));
		assertThat(page.path("items").get(0).path("sourceChangeCount").asInt()).isEqualTo(3);
		// the notice never blocks
		this.s.saveOk(copy, "Introduction", null, "Own text");
	}

	@Test
	void aDeletedSourceGivesNoNotice() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "First of CRM");
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.saveOk(source, "Introduction", null, "Second of CRM");
		assertThat(this.s.get(copy).path("sourceChanges").isNull()).isFalse();
		this.s.jdbcDiscard(source.path("id").asString());
		assertThat(this.s.get(copy).path("sourceChanges").isNull()).isTrue();
	}

	@Test
	void aResolutionAgainstTheSourcesTextClearsTheNotice() {
		repository("Repository text");
		JsonNode source = document(this.crm, "Introduction", "First of CRM");
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.saveOk(copy, "Introduction", null, "Analytics text");
		this.s.saveOk(source, "Introduction", null, "Second of CRM");
		goLive(this.t1);
		assertThat(this.s.get(copy).path("sourceChanges").path("chapters")).hasSize(1);
		JsonNode conflict = this.s.conflict(this.analytics, "Introduction");
		JsonNode document = this.s.get(copy);
		MvcTestResult result = this.s.resolve(document, conflict.path("chapterId").asString(),
				merged(conflict.path("stateToken").asString(), "Introduction", null, "Merged"),
				named(document, "Introduction").path("version").asLong());
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		assertThat(this.s.get(copy).path("sourceChanges").isNull()).isTrue();
		goLive(this.t2);
		assertThat(repositoryText("Introduction")).isEqualTo("Merged");
	}

	// Requirement: Reassigning an orphaned document

	/** An orphaned document of "Salesforce" in "Analytics Platform". */
	private JsonNode orphan() {
		String delta = this.s.newDelta(this.crm, this.salesforce);
		JsonNode source = this.s.startDelta(this.crm, delta, this.s.collection);
		this.s.saveOk(source, "Introduction", null, "Salesforce intro");
		JsonNode copy = body(this.s.startCall(this.analytics, this.s.startBody(null, delta, this.s.collection), this.s.michael));
		this.s.setStatus(this.crm, "archived");
		return this.s.get(copy);
	}

	private MvcTestResult reassign(JsonNode document, ObjectNode body, Long version) {
		return this.s.call(HttpMethod.POST, this.s.path(document) + "/subject", body, this.s.michael,
				(version != null) ? etag(version) : null);
	}

	@Test
	void anOrphanedDocumentIsAssignedToAnEntityKeepingItsChapters() {
		repository("Repository text");
		JsonNode orphan = orphan();
		int target = this.s.entity(this.s.type, "Target " + UUID.randomUUID());
		MvcTestResult result = reassign(orphan, json().put("entityId", target), orphan.path("version").asLong());
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		JsonNode assigned = body(result);
		assertThat(assigned.path("orphaned").asBoolean()).isFalse();
		assertThat(assigned.path("readOnly").asBoolean()).isFalse();
		assertThat(assigned.path("subject").path("entityId").asInt()).isEqualTo(target);
		assertThat(assigned.path("version").asLong()).isGreaterThan(orphan.path("version").asLong());
		assertThat(text(assigned, "Introduction")).isEqualTo("Salesforce intro");
		Event event = this.s.events().stream().filter((e) -> e.type().equals("documentation.document-reassigned")).findFirst()
			.orElseThrow();
		assertThat(event.details().path("entityId").asInt()).isEqualTo(target);
		assertThat(event.details().path("subjectName").asString()).isEqualTo(this.salesforce);
	}

	/** Design D7 of us-182-read-audit-log: the document of a proposed person, started, kept, reassigned and taken live, leaves no name. */
	@Test
	void theDocumentOfAProposedPersonLeavesNoNameInTheAuditTrail() {
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", this.s.type);
		repository("Repository text");
		JsonNode orphan = orphan();
		goLive(this.t1);
		int target = this.s.entity(this.s.type, "Target " + this.salesforce);
		MvcTestResult result = reassign(orphan, json().put("entityId", target), orphan.path("version").asLong());
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		goLive(this.t2);
		Event event = this.s.events().stream().filter((e) -> e.type().equals("documentation.document-reassigned")).findFirst()
			.orElseThrow();
		assertThat(event.details().has("subjectName")).isFalse();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events e WHERE e::text LIKE '%' || ? || '%'",
				Integer.class, this.salesforce)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.event_changes c WHERE c::text LIKE '%' || ? || '%'",
				Integer.class, this.salesforce)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type LIKE 'documentation.%'",
				Integer.class)).isPositive();
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = NULL WHERE id = 1");
	}

	@Test
	void anOrphanedDocumentIsAssignedToAnOwnDeltaAndToADeltaOfALayer() {
		JsonNode orphan = orphan();
		String own = this.s.newDelta(this.analytics, "Own Delta");
		MvcTestResult first = reassign(orphan, json().put("deltaId", own), orphan.path("version").asLong());
		assertThat(first).as(() -> content(first)).hasStatus(HttpStatus.OK);
		assertThat(body(first).path("subject").path("deltaId").asString()).isEqualTo(own);
		assertThat(this.jdbc.queryForObject("SELECT subject_name FROM solution_documents WHERE id = ?::uuid", String.class,
				orphan.path("id").asString())).isEqualTo("Own Delta");
	}

	@Test
	void aReassignedDocumentIsAddedToTheRepositoryDocumentOfItsNewSubjectAtTheGoLive() {
		repository("Repository text");
		JsonNode orphan = orphan();
		goLive(this.t1);
		int target = this.s.entity(this.s.type, "Target " + UUID.randomUUID());
		this.s.repositoryStart(target, this.s.collection);
		this.s.repositorySaveOk(target, this.s.collection, "Context", null, "Existing context");
		MvcTestResult result = reassign(orphan, json().put("entityId", target), orphan.path("version").asLong());
		assertThat(result).hasStatus(HttpStatus.OK);
		goLive(this.t2);
		JsonNode repository = this.s.repositoryDocument(target, this.s.collection);
		for (String kept : List.of("Existing context", "Salesforce intro")) {
			assertThat(this.jdbc.queryForObject("""
					SELECT count(*) FROM entity_document_chapters c JOIN entity_documents d ON d.id = c.document_id
					WHERE d.entity_id = ? AND c.content = ?""", Integer.class, target, kept)).isEqualTo(1);
		}
		// the chapters are added; the template chapter of the repository document stays empty
		List<String> titles = SolutionDocumentationSupport.titles(repository);
		assertThat(titles.stream().filter("Introduction"::equals).count()).isEqualTo(2);
		assertThat(titles).hasSize(6);
	}

	@Test
	void reassigningAnUnorphanedDocumentOrToATakenSubjectGivesConflicts() {
		repository("Repository text");
		JsonNode orphan = orphan();
		JsonNode active = this.s.start(this.analytics, this.s.entity, this.s.collection);
		MvcTestResult notOrphaned = reassign(active, json().put("entityId", this.s.entity), active.path("version").asLong());
		assertThat(notOrphaned).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(notOrphaned)).containsExactly("orphaned");
		MvcTestResult taken = reassign(orphan, json().put("entityId", this.s.entity), orphan.path("version").asLong());
		assertThat(taken).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(taken)).containsExactly("collectionId");
		assertThat(this.s.get(orphan).path("orphaned").asBoolean()).isTrue();
		assertThat(this.s.events().stream().filter((e) -> e.type().equals("documentation.document-reassigned"))).isEmpty();
	}

	@Test
	void aTargetThatIsRetiringOrWithoutTheCollectionGives422() {
		JsonNode orphan = orphan();
		int retiring = this.s.entity(this.s.type, "Retiring " + UUID.randomUUID());
		this.s.retiringDelta(this.analytics, retiring);
		MvcTestResult first = reassign(orphan, json().put("entityId", retiring), orphan.path("version").asLong());
		assertThat(first).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(first)).containsExactly("entityId");
		UUID other = this.s.metatype("Other type");
		int without = this.s.entity(other, "Without " + UUID.randomUUID());
		MvcTestResult second = reassign(orphan, json().put("entityId", without), orphan.path("version").asLong());
		assertThat(second).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(this.s.get(orphan).path("orphaned").asBoolean()).isTrue();
	}

	@Test
	void anUnknownTargetGives404AndBothOrNeitherGive422() {
		JsonNode orphan = orphan();
		long version = orphan.path("version").asLong();
		assertThat(reassign(orphan, json().put("entityId", 2_000_000_000), version)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(reassign(orphan, json().put("deltaId", UUID.randomUUID().toString()), version)).hasStatus(HttpStatus.NOT_FOUND);
		String otherPlateau = this.s.plateau("Other 2027", this.baseline, "catalog");
		String elsewhere = this.s.newDelta(this.s.solutionIn(otherPlateau, "Other Solution"), "Elsewhere");
		assertThat(reassign(orphan, json().put("deltaId", elsewhere), version)).hasStatus(HttpStatus.NOT_FOUND);
		MvcTestResult both = reassign(orphan, json().put("entityId", this.s.entity).put("deltaId", elsewhere), version);
		assertThat(both).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(both)).containsExactly("entityId");
		assertThat(reassign(orphan, json(), version)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@ParameterizedTest
	@CsvSource({ "1,OK", "0,BAD_REQUEST" })
	void theEntityIdOfAReassignmentIsAtLeast1(int entityId, String status) {
		JsonNode orphan = orphan();
		int target = this.s.entity(this.s.type, "Target " + UUID.randomUUID());
		assertThat(this.s.count("SELECT count(*) FROM entities WHERE id = ?", 1)).as("entity 1 exists").isLessThanOrEqualTo(1);
		MvcTestResult result = reassign(orphan, json().put("entityId", (entityId == 1) ? target : entityId), orphan.path("version").asLong());
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.valueOf(status));
	}

	@Test
	void aDeltaIdThatIsNoUuidGives400() {
		JsonNode orphan = orphan();
		assertThat(reassign(orphan, json().put("deltaId", "not-a-uuid"), orphan.path("version").asLong()))
			.hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void reassigningNeedsAFreshVersionTheWritePermissionAndAnOpenSolution() {
		JsonNode orphan = orphan();
		int target = this.s.entity(this.s.type, "Target " + UUID.randomUUID());
		ObjectNode body = json().put("entityId", target);
		assertThat(reassign(orphan, body, orphan.path("version").asLong() + 1)).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(reassign(orphan, body, null)).hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		assertThat(this.s.call(HttpMethod.POST, this.s.path(orphan) + "/subject", body, this.s.viewer,
				etag(orphan.path("version").asLong()))).hasStatus(HttpStatus.FORBIDDEN);
		this.s.setStatus(this.analytics, "archived");
		MvcTestResult completed = reassign(orphan, body, orphan.path("version").asLong());
		assertThat(completed).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(completed)).isEqualTo("urn:oea:problem:solution-completed");
		assertThat(this.s.events().stream().filter((e) -> e.type().equals("documentation.document-reassigned"))).isEmpty();
	}

}
