package io.oea.app.documentation;

import static io.oea.app.documentation.SolutionDocumentationSupport.body;
import static io.oea.app.documentation.SolutionDocumentationSupport.content;
import static io.oea.app.documentation.SolutionDocumentationSupport.etag;
import static io.oea.app.documentation.SolutionDocumentationSupport.invalidFields;
import static io.oea.app.documentation.SolutionDocumentationSupport.json;
import static io.oea.app.documentation.SolutionDocumentationSupport.named;
import static io.oea.app.documentation.SolutionDocumentationSupport.titles;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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

/**
 * Spec solution/solution-go-live, the documentation in the go-live (change us-071-solution-documentation;
 * requirements "Documentation in the go-live", "Documentation conflicts" and "Resolution of documentation conflicts") and
 * spec repository/entity-documentation "Versions from a solution", on an own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SolutionDocumentGoLiveTests {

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

	@BeforeEach
	void fixture() {
		this.s = new SolutionDocumentationSupport(this.mvc, this.jdbc, this.sessions, this.accounts);
		this.s.fixture();
	}

	@AfterEach
	void clean() {
		this.s.clean();
	}

	// Requirement: Documentation in the go-live

	@Test
	void aChapterChangedOnlyInTheSolutionReplacesTheRepositoryChapterWithANewVersionNamingTheSolution() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", "intro", "Changed in the solution");
		JsonNode preview = body(this.s.preview(this.s.solution, this.s.michael));
		assertThat(preview.path("counts").path("documentsChanged").asInt()).isOne();
		assertThat(preview.path("documentationConflicts")).isEmpty();

		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		assertThat(body(result).path("counts").path("documentsChanged").asInt()).isOne();
		JsonNode chapter = this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction");
		assertThat(chapter.path("content").asString()).isEqualTo("Changed in the solution");
		assertThat(chapter.path("alias").asString()).isEqualTo("intro");
		assertThat(chapter.path("version").asInt()).isEqualTo(3);
		String chapterId = chapter.path("id").asString();
		JsonNode version = body(this.s.call(HttpMethod.GET, "/entities/" + this.s.entity + "/documentation/" + this.s.collection
				+ "/chapters/" + chapterId + "/versions/3", null, this.s.viewer, null));
		assertThat(version.path("solution").path("name").asString()).startsWith("CRM Renewal");
		assertThat(version.path("savedBy").path("id").asLong()).isEqualTo(this.s.michaelId);
		JsonNode earlier = body(this.s.call(HttpMethod.GET, "/entities/" + this.s.entity + "/documentation/" + this.s.collection
				+ "/chapters/" + chapterId + "/versions/2", null, this.s.viewer, null));
		assertThat(earlier.path("solution").isNull()).isTrue();
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isOne();
		List<Event> events = this.s.events();
		Event taken = events.stream().filter((event) -> "documentation.taken-live".equals(event.type())).findFirst().orElseThrow();
		assertThat(taken.details().path("solutionId").asString()).isEqualTo(this.s.solution);
		assertThat(taken.details().path("changedChapters").asInt()).isOne();
		Event wentLive = events.stream().filter((event) -> "solution.went-live".equals(event.type())).findFirst().orElseThrow();
		assertThat(wentLive.details().path("documentsChanged").asInt()).isOne();
	}

	@Test
	void aRepositoryChapterTheSolutionDidNotChangeAndOneAddedAfterTheCopyStay() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "From the solution");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Constraints", null, "Risks from the repository");
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		this.s.call(HttpMethod.POST, "/entities/" + this.s.entity + "/documentation/" + this.s.collection + "/chapters",
				json().put("title", "Added later"), this.s.anna, etag(repository.path("version").asLong()));

		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);

		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Constraints").path("content").asString())
			.isEqualTo("Risks from the repository");
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("content").asString())
			.isEqualTo("From the solution");
		assertThat(titles(this.s.repositoryDocument(this.s.entity, this.s.collection)))
			.containsExactly("Introduction", "Constraints", "Context", "Added later");
	}

	@Test
	void aChapterAddedInTheSolutionIsCreatedUnderItsParentAndWithoutAnAlreadyLinkedTemplate() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		JsonNode created = this.s.createOk(document, named(document, "Introduction").path("id").asString(), "Sub");
		this.s.saveOk(document, "Sub", null, "Written in the solution");
		assertThat(created).isNotNull();

		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);

		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		assertThat(named(repository, "Sub").path("parentId").asString())
			.isEqualTo(named(repository, "Introduction").path("id").asString());
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Sub").path("content").asString())
			.isEqualTo("Written in the solution");
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(4);
	}

	@Test
	void aChapterDeletedInTheSolutionIsDeletedAndRepositorySubchaptersAddedSinceMoveUp() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(this.s.delete(document, "Constraints")).hasStatus(HttpStatus.OK);
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		this.s.call(HttpMethod.POST, "/entities/" + this.s.entity + "/documentation/" + this.s.collection + "/chapters",
				json().put("title", "Late").put("parentId", named(repository, "Constraints").path("id").asString()), this.s.anna,
				etag(repository.path("version").asLong()));

		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);

		JsonNode after = this.s.repositoryDocument(this.s.entity, this.s.collection);
		assertThat(titles(after)).containsExactly("Introduction", "Context", "Late");
		assertThat(named(after, "Late").path("parentId").isNull()).isTrue();
		assertThat(named(after, "Late").path("position").asInt()).isEqualTo(2);
	}

	@Test
	void aChapterDeletedOnBothSidesIsNoConflict() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(this.s.delete(document, "Context")).hasStatus(HttpStatus.OK);
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		this.s.call(HttpMethod.DELETE, "/entities/" + this.s.entity + "/documentation/" + this.s.collection + "/chapters/"
				+ named(repository, "Context").path("id").asString(), null, this.s.anna, etag(repository.path("version").asLong()));

		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).containsExactly("Introduction", "Constraints");
	}

	@Test
	void aChapterMovedInTheSolutionGetsItsParentAndPosition() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(this.s.move(document, "Context", named(document, "Introduction").path("id").asString(), 0)).hasStatus(HttpStatus.OK);

		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);

		JsonNode after = this.s.repositoryDocument(this.s.entity, this.s.collection);
		assertThat(titles(after)).containsExactly("Introduction", "Context", "Constraints");
		assertThat(named(after, "Context").path("parentId").asString()).isEqualTo(named(after, "Introduction").path("id").asString());
		assertThat(named(after, "Constraints").path("position").asInt()).isEqualTo(1);
	}

	@Test
	void theDocumentOfANewEntityIsCreatedWithItsChapters() {
		String delta = this.s.newDelta(this.s.solution, "Salesforce");
		JsonNode document = this.s.startDelta(this.s.solution, delta, this.s.collection);
		this.s.saveOk(document, "Introduction", "intro", "About Salesforce");

		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);

		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		int entity = this.jdbc.queryForObject("SELECT entity_id FROM entity_deltas WHERE id = ?::uuid", Integer.class, delta);
		JsonNode repository = this.s.repositoryDocument(entity, this.s.collection);
		assertThat(titles(repository)).containsExactly("Introduction", "Constraints", "Context");
		assertThat(this.s.repositoryChapter(entity, this.s.collection, "Introduction").path("content").asString()).isEqualTo("About Salesforce");
		assertThat(this.s.count("SELECT count(*) FROM solution_documents WHERE delta_id = ?::uuid", delta)).isOne();
	}

	@Test
	void anEntityWithoutARepositoryDocumentGetsOne() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Constraints", null, "Written");
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).containsExactly("Introduction", "Constraints",
				"Context");
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Constraints").path("content").asString()).isEqualTo("Written");
	}

	@Test
	void aSeededDocumentWhoseRepositoryDocumentWasStartedMeanwhileIsMatchedByTemplate() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "From the solution");
		this.s.createOk(document, null, "Extra");
		this.s.repositoryStart(this.s.entity, this.s.collection);

		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);

		JsonNode after = this.s.repositoryDocument(this.s.entity, this.s.collection);
		assertThat(titles(after)).containsExactly("Introduction", "Constraints", "Context", "Extra");
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("content").asString())
			.isEqualTo("From the solution");
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(4);
	}

	@Test
	void aSeededChapterChangedInTheRepositoryMeanwhileIsAConflict() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "From the solution");
		this.s.repositoryStart(this.s.entity, this.s.collection);
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "From the repository");
		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(body(result).path("documentationConflicts").get(0).path("kind").asString()).isEqualTo("changed-in-both");
	}

	@Test
	void theDocumentOfAnEntityDeletedMeanwhileIsApplied() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Applied");
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE id = ?", this.s.entity);
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(this.jdbc.queryForObject("""
				SELECT c.content FROM entity_document_chapters c JOIN entity_documents d ON d.id = c.document_id
				WHERE d.entity_id = ? AND c.title = 'Introduction'""", String.class, this.s.entity)).isEqualTo("Applied");
	}

	@Test
	void aGoLiveWithoutDocumentsLeavesTheRepositoryDocumentationUnchanged() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		int versions = this.s.count("SELECT count(*) FROM entity_document_chapter_versions");
		JsonNode preview = body(this.s.preview(this.s.solution, this.s.michael));
		assertThat(preview.path("counts").path("documentsChanged").asInt()).isZero();
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapter_versions")).isEqualTo(versions);
		assertThat(this.s.events()).extracting(Event::type).doesNotContain("documentation.taken-live");
	}

	@Test
	void anUnchangedDocumentChangesNothingAndIsNotCounted() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		this.s.start(this.s.solution, this.s.entity, this.s.collection);
		JsonNode preview = body(this.s.preview(this.s.solution, this.s.michael));
		assertThat(preview.path("counts").path("documentsChanged").asInt()).isZero();
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapter_versions")).isEqualTo(3);
	}

	@Test
	void aWarningBetweenTwoSolutionsDoesNotBlockTheGoLive() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode first = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String other = this.s.solution("Cloud Move");
		JsonNode second = this.s.start(other, this.s.entity, this.s.collection);
		this.s.saveOk(first, "Introduction", null, "From the first solution");
		this.s.saveOk(second, "Constraints", null, "From the second solution");
		assertThat(this.s.get(first).path("warnings")).hasSize(1);
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(this.s.goLive(other, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("content").asString())
			.isEqualTo("From the first solution");
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Constraints").path("content").asString())
			.isEqualTo("From the second solution");
	}

	// Requirement: Documentation conflicts

	@ParameterizedTest
	@CsvSource({ "0,false", "1,true" })
	void aChapterChangedInBothIsAConflictOnlyWhenTheRepositoryVersionExceedsTheBase(int repositorySaves, boolean conflict) {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		for (int i = 0; i < repositorySaves; i++) {
			this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text " + i);
		}
		JsonNode preview = body(this.s.preview(this.s.solution, this.s.michael));
		assertThat(preview.path("documentationConflicts")).hasSize(conflict ? 1 : 0);
		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);
		if (conflict) {
			assertThat(result).hasStatus(HttpStatus.CONFLICT);
			assertThat(type(result)).isEqualTo("urn:oea:problem:merge-required");
			JsonNode entry = body(result).path("documentationConflicts").get(0);
			assertThat(entry.path("kind").asString()).isEqualTo("changed-in-both");
			assertThat(entry.path("chapterTitle").asString()).isEqualTo("Introduction");
			assertThat(entry.path("subject").path("entityId").asInt()).isEqualTo(this.s.entity);
			assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("content").asString())
				.isEqualTo("Repository text 0");
			assertThat(this.jdbc.queryForObject("SELECT status FROM solutions WHERE id = ?::uuid", String.class, this.s.solution))
				.isEqualTo("draft");
		}
		else {
			assertThat(result).hasStatus(HttpStatus.OK);
		}
	}

	@Test
	void aChapterChangedInTheSolutionAndDeletedInTheRepositoryIsAConflict() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Constraints", null, "Risks");
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		this.s.call(HttpMethod.DELETE, "/entities/" + this.s.entity + "/documentation/" + this.s.collection + "/chapters/"
				+ named(repository, "Constraints").path("id").asString(), null, this.s.anna, etag(repository.path("version").asLong()));
		JsonNode conflict = body(this.s.preview(this.s.solution, this.s.michael)).path("documentationConflicts").get(0);
		assertThat(conflict.path("kind").asString()).isEqualTo("deleted-in-repository");
		assertThat(conflict.path("chapterTitle").asString()).isEqualTo("Constraints");
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void aChapterDeletedInTheSolutionAndChangedInTheRepositoryIsAConflictNamingTheRepositoryChapter() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(this.s.delete(document, "Context")).hasStatus(HttpStatus.OK);
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Context", null, "Changed in the repository");
		JsonNode conflict = body(this.s.preview(this.s.solution, this.s.michael)).path("documentationConflicts").get(0);
		assertThat(conflict.path("kind").asString()).isEqualTo("deleted-in-solution");
		assertThat(conflict.path("chapterId").asString())
			.isEqualTo(named(this.s.repositoryDocument(this.s.entity, this.s.collection), "Context").path("id").asString());
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.CONFLICT);
		assertThat(titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).contains("Context");
	}

	@Test
	void anAliasTakenInTheMergedDocumentIsAConflictClearedByASaveOfAnotherAlias() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", "goals", "Text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Constraints", "goals", "Taken in the repository");
		JsonNode conflict = body(this.s.preview(this.s.solution, this.s.michael)).path("documentationConflicts").get(0);
		assertThat(conflict.path("kind").asString()).isEqualTo("alias-taken");
		assertThat(conflict.path("chapterTitle").asString()).isEqualTo("Introduction");
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.CONFLICT);
		this.s.saveOk(document, "Introduction", "own-goals", "Text");
		assertThat(body(this.s.preview(this.s.solution, this.s.michael)).path("documentationConflicts")).isEmpty();
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
	}

	@Test
	void documentationConflictsComeTogetherWithFieldConflictsAndNothingChanges() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		this.s.delta(this.s.solution, json().put("deltaType", "modified").put("entityId", this.s.entity).put("description", "New"));
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		this.jdbc.update("UPDATE entities SET description = 'Other' WHERE id = ?", this.s.entity);
		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(result)).isEqualTo("urn:oea:problem:merge-required");
		assertThat(body(result).path("conflicts")).hasSize(1);
		assertThat(body(result).path("documentationConflicts")).hasSize(1);
		assertThat(this.jdbc.queryForObject("SELECT description FROM entities WHERE id = ?", String.class, this.s.entity))
			.isEqualTo("Other");
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("content").asString())
			.isEqualTo("Repository text");
		assertThat(this.jdbc.queryForObject("SELECT status FROM solutions WHERE id = ?::uuid", String.class, this.s.solution))
			.isEqualTo("draft");
		assertThat(this.s.events()).extracting(Event::type).doesNotContain("solution.went-live");
	}

	@Test
	void theListOfConflictsGivesTheTextsOfEachSide() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		List<JsonNode> conflicts = this.s.conflicts(this.s.solution);
		assertThat(conflicts).hasSize(1);
		JsonNode conflict = conflicts.get(0);
		assertThat(conflict.path("base").path("content").asString()).isEqualTo("Original");
		assertThat(conflict.path("base").path("version").asInt()).isEqualTo(2);
		assertThat(conflict.path("repository").path("content").asString()).isEqualTo("Repository text");
		assertThat(conflict.path("repository").path("version").asInt()).isEqualTo(3);
		assertThat(conflict.path("solution").path("content").asString()).isEqualTo("Solution text");
		assertThat(this.s.call(HttpMethod.GET, "/solutions/" + this.s.solution + "/documentation-conflicts", null, this.s.viewer, null))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	// the limits of the merged document

	@Test
	void aMergedDocumentOfExactlyFiveHundredChaptersGoesLiveAndFiveHundredAndOneIsRefused() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.jdbc.update("""
				INSERT INTO entity_document_chapters (document_id, parent_id, title, position, updated_by)
				SELECT d.id, NULL, 'Repository ' || n, n + 3, ? FROM entity_documents d, generate_series(0, 495) n
				WHERE d.entity_id = ?""", this.s.michaelId, this.s.entity);
		String id = document.path("id").asString();
		this.s.createOk(document, null, "Added in the solution");
		// 499 repository chapters and 1 added
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(499);
		assertThat(this.s.count("SELECT count(*) FROM solution_document_chapters WHERE document_id = ?::uuid", id)).isEqualTo(4);
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(500);
	}

	@Test
	void aMergedDocumentOver500ChaptersGives409DocumentationLimitAndChangesNothing() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.jdbc.update("""
				INSERT INTO entity_document_chapters (document_id, parent_id, title, position, updated_by)
				SELECT d.id, NULL, 'Repository ' || n, n + 3, ? FROM entity_documents d, generate_series(0, 496) n
				WHERE d.entity_id = ?""", this.s.michaelId, this.s.entity);
		this.s.createOk(document, null, "Added in the solution");
		this.s.createOk(document, null, "Added too");
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(500);
		MvcTestResult result = this.s.goLive(this.s.solution, this.s.michael);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(result)).isEqualTo("urn:oea:problem:documentation-limit");
		assertThat(body(result).path("documentIds").get(0).asString()).isEqualTo(document.path("id").asString());
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(500);
		assertThat(this.jdbc.queryForObject("SELECT status FROM solutions WHERE id = ?::uuid", String.class, this.s.solution))
			.isEqualTo("draft");
	}

	@Test
	void aMergedDocumentOfDepthFiveGoesLiveAndDepthSixIsRefused() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String parent = named(document, "Introduction").path("id").asString();
		for (int level = 2; level <= 5; level++) {
			JsonNode created = this.s.createOk(document, parent, "Level " + level);
			parent = named(created, "Level " + level).path("id").asString();
		}
		// a repository chapter that moves under the deepest solution chapter in the merge exceeds the depth
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		JsonNode chapter = this.s.repositoryChapter(this.s.entity, this.s.collection, "Context");
		JsonNode current = this.s.repositoryDocument(this.s.entity, this.s.collection);
		assertThat(repository).isNotNull();
		this.jdbc.update("""
				UPDATE solution_document_chapters SET moved = TRUE, parent_id = ?::uuid, position = 0
				WHERE base_chapter_id = ?::uuid""", parent, chapter.path("id").asString());
		assertThat(current).isNotNull();
		MvcTestResult refused = this.s.goLive(this.s.solution, this.s.michael);
		assertThat(refused).as(() -> content(refused)).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(refused)).isEqualTo("urn:oea:problem:documentation-limit");
		// the moved chapter back to the root: depth 5 goes live
		this.jdbc.update("UPDATE solution_document_chapters SET parent_id = NULL, position = 5 WHERE base_chapter_id = ?::uuid",
				chapter.path("id").asString());
		MvcTestResult live = this.s.goLive(this.s.solution, this.s.michael);
		assertThat(live).as(() -> content(live)).hasStatus(HttpStatus.OK);
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(7);
	}

	// Requirement: Resolution of documentation conflicts

	@Test
	void aMergedResolutionRecordsTheRepositoryVersionRemovesTheConflictAndGoesLive() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		JsonNode conflict = this.s.conflicts(this.s.solution).get(0);
		String chapterId = conflict.path("chapterId").asString();
		JsonNode solutionChapter = this.s.chapter(document, "Introduction");

		MvcTestResult resolved = this.s.resolve(document, chapterId, merged(3, "Introduction", null, "Merged text"),
				solutionChapter.path("version").asLong());

		assertThat(resolved).as(() -> content(resolved)).hasStatus(HttpStatus.OK);
		JsonNode after = this.s.chapter(document, "Introduction");
		assertThat(after.path("content").asString()).isEqualTo("Merged text");
		assertThat(after.path("version").asInt()).isEqualTo(solutionChapter.path("version").asInt() + 1);
		assertThat(this.jdbc.queryForObject("SELECT base_version FROM solution_document_chapters WHERE id = ?::uuid", Integer.class,
				chapterId)).isEqualTo(3);
		assertThat(this.s.conflicts(this.s.solution)).isEmpty();
		assertThat(this.s.events()).extracting(Event::type).contains("documentation.conflict-resolved");
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("content").asString())
			.isEqualTo("Merged text");
	}

	@Test
	void aMergedResolutionAgainstAnOlderRepositoryVersionGives409AndTheConflictStays() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		String chapterId = this.s.conflicts(this.s.solution).get(0).path("chapterId").asString();
		long version = this.s.chapter(document, "Introduction").path("version").asLong();
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text again");
		MvcTestResult stale = this.s.resolve(document, chapterId, merged(3, "Introduction", null, "Merged"), version);
		assertThat(stale).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(stale)).isEqualTo("urn:oea:problem:conflict");
		assertThat(invalidFields(stale)).containsExactly("repositoryVersion");
		assertThat(this.s.conflicts(this.s.solution)).hasSize(1);
		assertThat(this.s.chapter(document, "Introduction").path("content").asString()).isEqualTo("Solution text");
	}

	@Test
	void keepAndDropResolveAChapterDeletedInTheRepository() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Constraints", null, "Kept");
		this.s.saveOk(document, "Context", null, "Dropped");
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		for (String title : List.of("Constraints", "Context")) {
			this.s.call(HttpMethod.DELETE, "/entities/" + this.s.entity + "/documentation/" + this.s.collection + "/chapters/"
					+ named(this.s.repositoryDocument(this.s.entity, this.s.collection), title).path("id").asString(), null, this.s.anna,
					etag(this.s.repositoryDocument(this.s.entity, this.s.collection).path("version").asLong()));
		}
		assertThat(repository).isNotNull();
		assertThat(this.s.conflicts(this.s.solution)).hasSize(2);
		JsonNode current = this.s.get(document);
		String constraints = named(current, "Constraints").path("id").asString();
		String context = named(current, "Context").path("id").asString();
		assertThat(this.s.resolve(document, constraints, json().put("resolution", "keep"), named(current, "Constraints").path("version").asLong()))
			.hasStatus(HttpStatus.OK);
		JsonNode afterKeep = this.s.get(document);
		assertThat(named(afterKeep, "Constraints").path("baseChapterId").isNull()).isTrue();
		assertThat(named(afterKeep, "Constraints").path("changed").asBoolean()).isTrue();
		assertThat(this.s.resolve(document, context, json().put("resolution", "drop"), named(afterKeep, "Context").path("version").asLong()))
			.hasStatus(HttpStatus.OK);
		assertThat(titles(this.s.get(document))).containsExactly("Introduction", "Constraints");
		assertThat(this.s.conflicts(this.s.solution)).isEmpty();
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).containsExactly("Introduction", "Constraints");
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Constraints").path("content").asString()).isEqualTo("Kept");
	}

	@Test
	void keepDeletionAcceptsTheDeletionAgainstTheCurrentVersionAndTheGoLiveDeletesTheChapter() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(this.s.delete(document, "Context")).hasStatus(HttpStatus.OK);
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Context", null, "Changed since");
		JsonNode conflict = this.s.conflicts(this.s.solution).get(0);
		String chapterId = conflict.path("chapterId").asString();
		assertThat(conflict.path("repository").path("version").asInt()).isEqualTo(2);
		assertThat(conflict.path("solution").isNull()).isTrue();
		long documentVersion = this.s.get(document).path("version").asLong();
		MvcTestResult old = this.s.resolve(document, chapterId, deletion("keep-deletion", 1), documentVersion);
		assertThat(old).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(old)).containsExactly("repositoryVersion");
		assertThat(this.s.resolve(document, chapterId, deletion("keep-deletion", 2), documentVersion)).hasStatus(HttpStatus.OK);
		assertThat(this.s.conflicts(this.s.solution)).isEmpty();
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(titles(this.s.repositoryDocument(this.s.entity, this.s.collection))).containsExactly("Introduction", "Constraints");
	}

	@Test
	void withdrawDeletionAddsTheRepositoryChapterBackUnchanged() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(this.s.delete(document, "Context")).hasStatus(HttpStatus.OK);
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Context", null, "Changed since");
		String chapterId = this.s.conflicts(this.s.solution).get(0).path("chapterId").asString();
		long documentVersion = this.s.get(document).path("version").asLong();
		MvcTestResult resolved = this.s.resolve(document, chapterId, deletion("withdraw-deletion", 2), documentVersion);
		assertThat(resolved).as(() -> content(resolved)).hasStatus(HttpStatus.OK);
		JsonNode after = this.s.get(document);
		assertThat(titles(after)).containsExactly("Introduction", "Constraints", "Context");
		assertThat(named(after, "Context").path("changed").asBoolean()).isFalse();
		assertThat(this.s.chapter(document, "Context").path("content").asString()).isEqualTo("Changed since");
		assertThat(this.s.count("SELECT count(*) FROM solution_document_removed_chapters")).isZero();
		assertThat(this.s.goLive(this.s.solution, this.s.michael)).hasStatus(HttpStatus.OK);
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Context").path("content").asString()).isEqualTo("Changed since");
	}

	@Test
	void aResolutionOfAChapterWithoutAConflictOrOfTheWrongKindGives422AndChangesNothing() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		JsonNode current = this.s.get(document);
		String quiet = named(current, "Constraints").path("id").asString();
		long quietVersion = named(current, "Constraints").path("version").asLong();
		MvcTestResult none = this.s.resolve(document, quiet, merged(1, "Constraints", null, "x"), quietVersion);
		assertThat(none).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(none)).containsExactly("chapterId");
		String conflicting = named(current, "Introduction").path("id").asString();
		long conflictingVersion = named(current, "Introduction").path("version").asLong();
		for (var body : List.of(json().put("resolution", "keep"), json().put("resolution", "drop"))) {
			MvcTestResult wrong = this.s.resolve(document, conflicting, body, conflictingVersion);
			assertThat(wrong).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
			assertThat(invalidFields(wrong)).containsExactly("resolution");
		}
		MvcTestResult unknown = this.s.resolve(document, UUID.randomUUID().toString(), merged(3, "Introduction", null, "x"), 1L);
		assertThat(unknown).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(this.s.chapter(document, "Introduction").path("content").asString()).isEqualTo("Solution text");
		assertThat(this.s.events()).extracting(Event::type).doesNotContain("documentation.conflict-resolved");
	}

	@Test
	void aResolutionNeedsSolutionWriteAndTheVersionOfTheChapter() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		String chapterId = named(this.s.get(document), "Introduction").path("id").asString();
		long version = this.s.chapter(document, "Introduction").path("version").asLong();
		String path = this.s.path(document) + "/conflicts/" + chapterId;
		assertThat(this.s.call(HttpMethod.POST, path, merged(3, "Introduction", null, "x"), this.s.viewer, etag(version)))
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.s.resolve(document, chapterId, merged(3, "Introduction", null, "x"), null)).hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		assertThat(this.s.resolve(document, chapterId, merged(3, "Introduction", null, "x"), version + 5)).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(this.s.conflicts(this.s.solution)).hasSize(1);
	}

	@ParameterizedTest
	@CsvSource({ "100000,Introduction,,3,true", "100001,Introduction,,3,false", "5,Introduction,,3,true", "5,TITLE200,,3,true",
			"5,TITLE201,,3,false", "5,Introduction,ALIAS60,3,true", "5,Introduction,ALIAS61,3,false", "5,Introduction,,1,true",
			"5,Introduction,,0,false" })
	void theResolvedTextKeepsTheLimitsOfAChapterOnBothSides(int length, String title, String alias, int repositoryVersion,
			boolean accepted) {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Solution text");
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		String chapterId = named(this.s.get(document), "Introduction").path("id").asString();
		long version = this.s.chapter(document, "Introduction").path("version").asLong();
		String resolvedTitle = "TITLE200".equals(title) ? "t".repeat(200) : "TITLE201".equals(title) ? "t".repeat(201) : title;
		String resolvedAlias = "ALIAS60".equals(alias) ? "a".repeat(60) : "ALIAS61".equals(alias) ? "a".repeat(61) : null;
		MvcTestResult result = this.s.resolve(document, chapterId,
				merged(repositoryVersion, resolvedTitle, resolvedAlias, "m".repeat(length)), version);
		if (accepted && repositoryVersion == 3) {
			assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		}
		else if (accepted) {
			// 1 is a valid repositoryVersion that is not the current one: a conflict, not a validation error
			assertThat(result).hasStatus(HttpStatus.CONFLICT);
		}
		else {
			assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		}
	}

	// the plateau go-live is unaffected

	@Test
	void aSolutionInPlateauModeNeverGetsDocumentsSoItsCountsAreZero() {
		String plateau = this.s.plateauSolution("ERP Extension");
		this.s.repositoryStart(this.s.entity, this.s.collection);
		assertThat(this.s.startCall(plateau, this.s.startBody(this.s.entity, null, this.s.collection), this.s.michael))
			.hasStatus(HttpStatus.CONFLICT);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isZero();
	}

	private static tools.jackson.databind.node.ObjectNode merged(int repositoryVersion, String title, String alias, String content) {
		var body = json().put("resolution", "merged").put("repositoryVersion", repositoryVersion).put("title", title)
			.put("content", content);
		if (alias == null) {
			body.putNull("alias");
		}
		else {
			body.put("alias", alias);
		}
		return body;
	}

	private static tools.jackson.databind.node.ObjectNode deletion(String resolution, int repositoryVersion) {
		return json().put("resolution", resolution).put("repositoryVersion", repositoryVersion);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-solution-documentation-golive").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
