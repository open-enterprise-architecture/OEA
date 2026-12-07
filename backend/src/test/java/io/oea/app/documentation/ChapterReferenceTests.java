package io.oea.app.documentation;

import static io.oea.app.documentation.SolutionDocumentationSupport.body;
import static io.oea.app.documentation.SolutionDocumentationSupport.content;
import static io.oea.app.documentation.SolutionDocumentationSupport.json;
import static io.oea.app.documentation.SolutionDocumentationSupport.named;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * Spec solution/solution-documentation "Chapter references in solution copies" (change us-131-chapter-cross-references
 * D4): the reference IDs of the chapters of solution documents, in the copies and in the go-live, on an own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ChapterReferenceTests {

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

	private static final String REFERENCE = "{{Risks#chapter:%s}}";

	private String referenceIdOf(JsonNode document, String title) {
		return named(this.s.get(document), title).path("referenceId").asString();
	}

	private String repositoryIdOf(String title) {
		return this.s.repositoryChapter(this.s.entity, this.s.collection, title).path("id").asString();
	}

	private void goLive(String plateau) {
		MvcTestResult result = this.s.plateauGoLive(plateau);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-chapter-references").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	// the copy of the repository document

	@Test
	void aChapterCopiedFromTheRepositoryHasTheRepositoryChapterAsReferenceAndTheTextIsCopiedUnchanged() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		String context = repositoryIdOf("Context");
		String text = "See {{Context#chapter:" + context + "}} and {{Gone|x#chapter:" + UUID.randomUUID() + "}}";
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, text);

		JsonNode copy = this.s.start(this.crm, this.s.entity, this.s.collection);

		assertThat(referenceIdOf(copy, "Context")).isEqualTo(context);
		assertThat(named(this.s.get(copy), "Context").path("id").asString()).isNotEqualTo(context);
		assertThat(this.s.chapter(copy, "Introduction").path("content").asString()).isEqualTo(text);
		assertThat(this.s.chapter(copy, "Context").path("referenceId").asString()).isEqualTo(context);
	}

	@Test
	void aChapterAddedInTheSolutionAndASeededChapterHaveTheirOwnIdAsReference() {
		JsonNode seeded = this.s.start(this.crm, this.s.entity, this.s.collection);
		JsonNode intro = named(this.s.get(seeded), "Introduction");
		assertThat(intro.path("referenceId").asString()).isEqualTo(intro.path("id").asString());
		this.s.createOk(seeded, null, "Risks");
		JsonNode node = named(this.s.get(seeded), "Risks");
		assertThat(node.path("referenceId").asString()).isEqualTo(node.path("id").asString());
	}

	@Test
	void aSecondChapterOfADocumentWithTheSameReferenceIdIsRejectedByTheDatabase() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode copy = this.s.start(this.crm, this.s.entity, this.s.collection);
		String reference = referenceIdOf(copy, "Context");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> this.jdbc.update(
				"UPDATE solution_document_chapters SET reference_id = ?::uuid WHERE document_id = ?::uuid AND title = 'Constraints'",
				reference, copy.path("id").asString()))
			.hasMessageContaining("solution_document_chapters_reference_unique");
	}

	// the copy from a predecessor solution

	@Test
	void aChapterCreatedInThePredecessorSolutionKeepsItsReferenceIdInTheCopyAlsoOverTwoPlateaus() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.createOk(source, null, "Risks");
		String reference = referenceIdOf(source, "Risks");

		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);

		assertThat(referenceIdOf(copy, "Risks")).isEqualTo(reference);
		assertThat(named(this.s.get(copy), "Risks").path("id").asString()).isNotEqualTo(reference);
		String t3 = this.s.plateau("Target 2029", this.t2, "predecessor");
		String third = this.s.solutionIn(t3, "Third Wave");
		JsonNode again = this.s.start(third, this.s.entity, this.s.collection);
		assertThat(referenceIdOf(again, "Risks")).isEqualTo(reference);
		assertThat(referenceIdOf(again, "Context")).isEqualTo(referenceIdOf(copy, "Context"));
	}

	// the go-live

	@Test
	void aChapterCreatedInASolutionKeepsItsReferenceIdAsRepositoryIdAtTheGoLive() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.createOk(document, null, "Risks");
		String reference = referenceIdOf(document, "Risks");
		String text = REFERENCE.formatted(reference);
		this.s.saveOk(document, "Context", null, text);

		assertThat(this.s.preview(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(body(this.s.preview(this.s.solution, this.s.michael)).path("documentationConflicts")).isEmpty();
		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		assertThat(repositoryIdOf("Risks")).isEqualTo(reference);
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Context").path("content").asString())
			.isEqualTo(text);
	}

	@Test
	void aReferenceIdThatIsTakenGivesTheCreatedChapterANewIdAndRewritesTheReferenceInTheWrittenText() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.createOk(document, null, "Risks");
		String reference = referenceIdOf(document, "Risks");
		this.s.saveOk(document, "Context", null, "{{Risks#chapter:" + reference + "}} {{Risks#chapter:" + UUID.randomUUID()
				+ "}} {{Risks#chapter:not-a-uuid}}");
		// another repository document owns the ID already
		int other = this.s.entity(this.s.type, "Other " + UUID.randomUUID());
		this.s.repositoryStart(other, this.s.collection);
		String otherDocument = this.jdbc.queryForObject("SELECT id::text FROM entity_documents WHERE entity_id = ?", String.class,
				other);
		this.jdbc.update("""
				INSERT INTO entity_document_chapters (id, document_id, title, position, updated_by)
				VALUES (?::uuid, ?::uuid, 'Taken', 50, (SELECT min(id) FROM persons))""", reference, otherDocument);

		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		String created = repositoryIdOf("Risks");
		assertThat(created).isNotEqualTo(reference);
		String written = this.s.repositoryChapter(this.s.entity, this.s.collection, "Context").path("content").asString();
		assertThat(written).startsWith("{{Risks#chapter:" + created + "}} ")
			.endsWith(" {{Risks#chapter:not-a-uuid}}")
			.doesNotContain(reference);
	}

	@Test
	void aSeededChapterMatchedToARepositoryChapterByTemplateRewritesTheReferencesToItsRepositoryId() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String seededContext = referenceIdOf(document, "Context");
		this.s.saveOk(document, "Introduction", null, "{{Context#chapter:" + seededContext + "}}");
		this.s.repositoryStart(this.s.entity, this.s.collection);

		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		String context = repositoryIdOf("Context");
		assertThat(context).isNotEqualTo(seededContext);
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("content").asString())
			.isEqualTo("{{Context#chapter:" + context + "}}");
	}

	@Test
	void aCopiedChapterWithAReferenceCausesNoConflictAndAChapterChangedOnBothSidesStillDoes() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		String context = repositoryIdOf("Context");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "See {{Context#chapter:" + context + "}}");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Constraints", null, "Changed in the solution");

		assertThat(body(this.s.preview(this.s.solution, this.s.michael)).path("documentationConflicts")).isEmpty();
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Constraints", null, "Changed in the repository");

		assertThat(body(this.s.preview(this.s.solution, this.s.michael)).path("documentationConflicts")).hasSize(1);
	}

	@Test
	void aChapterCreatedInAPlateauSolutionResolvesInTheLaterCopyAndInTheRepositoryAfterEachGoLive() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.createOk(source, null, "Risks");
		String reference = referenceIdOf(source, "Risks");
		this.s.saveOk(source, "Context", null, REFERENCE.formatted(reference));
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		assertThat(referenceIdOf(copy, "Risks")).isEqualTo(reference);

		goLive(this.t1);

		assertThat(repositoryIdOf("Risks")).isEqualTo(reference);
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Context").path("content").asString())
			.isEqualTo(REFERENCE.formatted(reference));
		assertThat(body(this.s.plateauPreview(this.t2)).path("solutions").get(0).path("documentationConflicts")).isEmpty();

		goLive(this.t2);

		assertThat(repositoryIdOf("Risks")).isEqualTo(reference);
		assertThat(this.s.titles(this.s.repositoryDocument(this.s.entity, this.s.collection)).stream()
			.filter("Risks"::equals)).hasSize(1);
		assertThat(referenceIdOf(copy, "Risks")).isEqualTo(reference);
	}

	@Test
	void aChapterCreatedInASolutionThatNeverGoesLiveStillResolvesInTheLaterSolutionsGoLive() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode source = this.s.start(this.crm, this.s.entity, this.s.collection);
		this.s.createOk(source, null, "Risks");
		String reference = referenceIdOf(source, "Risks");
		JsonNode copy = this.s.start(this.analytics, this.s.entity, this.s.collection);
		this.s.saveOk(copy, "Context", null, REFERENCE.formatted(reference));
		this.jdbc.update("DELETE FROM solution_documents WHERE id = ?::uuid", source.path("id").asString());

		goLive(this.t1);
		goLive(this.t2);

		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Context").path("content").asString())
			.isEqualTo(REFERENCE.formatted(reference));
		assertThat(repositoryIdOf("Risks")).isEqualTo(referenceIdOf(this.s.get(copy), "Risks"));
	}

	@Test
	void aWithdrawnDeletionBringsTheChapterBackWithItsRepositoryChapterAsReference() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		String constraints = repositoryIdOf("Constraints");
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

		assertThat(referenceIdOf(second, "Constraints")).isEqualTo(constraints);
	}

}
