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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.sql.Connection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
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
 * Spec solution/solution-documentation (change us-071-solution-documentation; requirements "Solution documents",
 * "Editing a solution document", "Reading solution documentation", "Discard a solution document", "Read-only solution
 * documentation", "Revision notice in the repository", "Warnings between solutions", "Area Documentation") on an own
 * database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SolutionDocumentationTests {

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
	private DataSource dataSource;

	@Autowired
	private io.oea.app.solution.SolutionDeltas deltas;

	@Autowired
	private org.springframework.transaction.PlatformTransactionManager transactions;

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

	// Requirement: Solution documents

	@Test
	void theStartCopiesTheRepositoryDocumentWithItsChaptersAndLeavesTheRepositoryUnchanged() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", "intro", "The introduction");
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		String parent = named(repository, "Introduction").path("id").asString();
		this.s.call(HttpMethod.POST, "/entities/" + this.s.entity + "/documentation/" + this.s.collection + "/chapters",
				json().put("title", "Nested").put("parentId", parent), this.s.anna, etag(repository.path("version").asLong()));
		JsonNode before = this.s.repositoryDocument(this.s.entity, this.s.collection);
		int versions = this.s.count("SELECT count(*) FROM entity_document_chapter_versions");

		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);

		assertThat(titles(document)).containsExactlyElementsOf(titles(before));
		assertThat(document.path("version").asInt()).isOne();
		assertThat(document.path("readOnly").asBoolean()).isFalse();
		assertThat(document.path("changedChapters").asInt()).isZero();
		assertThat(document.path("subject").path("entityId").asInt()).isEqualTo(this.s.entity);
		for (JsonNode chapter : document.path("chapters")) {
			assertThat(chapter.path("version").asInt()).isOne();
			assertThat(chapter.path("changed").asBoolean()).isFalse();
			assertThat(chapter.path("moved").asBoolean()).isFalse();
			assertThat(chapter.path("baseChapterId").asString()).isNotEmpty();
		}
		JsonNode nested = named(document, "Nested");
		assertThat(nested.path("parentId").asString()).isEqualTo(named(document, "Introduction").path("id").asString());
		JsonNode introduction = this.s.chapter(document, "Introduction");
		assertThat(introduction.path("content").asString()).isEqualTo("The introduction");
		assertThat(introduction.path("alias").asString()).isEqualTo("intro");
		assertThat(this.s.repositoryDocument(this.s.entity, this.s.collection).path("chapters")).isEqualTo(before.path("chapters"));
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapter_versions")).isEqualTo(versions);
		assertThat(this.s.count("SELECT count(*) FROM solution_document_chapter_versions")).isEqualTo(4);
	}

	@Test
	void withoutARepositoryDocumentTheTemplatesAreSeededAsRootChapters() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(titles(document)).containsExactly("Introduction", "Constraints", "Context");
		for (JsonNode chapter : document.path("chapters")) {
			assertThat(chapter.path("parentId").isNull()).isTrue();
			assertThat(chapter.path("baseChapterId").isNull()).isTrue();
			assertThat(chapter.path("changed").asBoolean()).isFalse();
			assertThat(chapter.path("written").asBoolean()).isFalse();
		}
		assertThat(this.s.count("SELECT count(*) FROM entity_documents")).isZero();
	}

	@Test
	void aDeltaNewIsDocumentedAgainstItsMetatype() {
		String delta = this.s.newDelta(this.s.solution, "Salesforce");
		JsonNode document = this.s.startDelta(this.s.solution, delta, this.s.collection);
		assertThat(titles(document)).containsExactly("Introduction", "Constraints", "Context");
		assertThat(document.path("subject").path("deltaId").asString()).isEqualTo(delta);
		assertThat(document.path("subject").path("entityId").isNull()).isTrue();
		assertThat(document.path("subject").path("name").asString()).isEqualTo("Salesforce");
		JsonNode list = body(this.s.call(HttpMethod.GET, "/solutions/" + this.s.solution + "/entity-documentation?deltaId=" + delta,
				null, this.s.viewer, null));
		assertThat(list.path("documents")).hasSize(1);
		assertThat(list.path("documents").get(0).path("origin").asString()).isEqualTo("solution");
	}

	@Test
	void editingADeltaNewKeepsItsDocumentAndTheNameFollows() {
		String delta = this.s.newDelta(this.s.solution, "Salesforce");
		JsonNode document = this.s.startDelta(this.s.solution, delta, this.s.collection);
		ObjectNode edit = json().put("name", "Salesforce Cloud");
		edit.putArray("properties");
		assertThat(this.s.call(HttpMethod.PUT, "/solutions/" + this.s.solution + "/deltas/" + delta, edit, this.s.michael, null))
			.hasStatus(HttpStatus.OK);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isOne();
		JsonNode read = body(this.s.call(HttpMethod.GET, this.s.path(document), null, this.s.viewer, null));
		assertThat(read.path("subject").path("name").asString()).isEqualTo("Salesforce Cloud");
		assertThat(read.path("chapters")).hasSize(3);
		JsonNode list = body(this.s.call(HttpMethod.GET, "/solutions/" + this.s.solution + "/documents", null, this.s.viewer, null));
		assertThat(list.toString()).contains("Salesforce Cloud").doesNotContain("\"Salesforce\"");
	}

	@Test
	void anEditOfADeltaNewAndTheStartOfItsDocumentAtTheSameMomentBothCompleteWithoutADeadlock() throws Exception {
		String delta = this.s.newDelta(this.s.solution, "Salesforce");
		java.util.concurrent.CountDownLatch written = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
		io.oea.app.security.OeaPrincipal principal = new io.oea.app.security.OeaPrincipal(
				io.oea.app.security.OeaPrincipal.Type.PERSON, null, this.s.michaelId, "Michael", this.s.michael.sessionId(), true,
				java.time.Instant.now());
		ExecutorService pool = Executors.newCachedThreadPool();
		try {
			Future<?> edit = pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(this.transactions)
				.executeWithoutResult((status) -> {
					this.deltas.update(principal, UUID.fromString(this.s.solution), UUID.fromString(delta), 1L,
							new io.oea.app.solution.SolutionDeltas.Modification("Salesforce Cloud", null, List.of()));
					written.countDown();
					try {
						release.await(60, TimeUnit.SECONDS);
					}
					catch (InterruptedException ex) {
						Thread.currentThread().interrupt();
					}
				}));
			assertThat(written.await(30, TimeUnit.SECONDS)).isTrue();
			Future<MvcTestResult> start = pool.submit(() -> this.s.startCall(this.s.solution,
					this.s.startBody(null, delta, this.s.collection), this.s.michael));
			Thread.sleep(500);
			release.countDown();
			edit.get(30, TimeUnit.SECONDS);
			assertThat(start.get(30, TimeUnit.SECONDS)).hasStatus(HttpStatus.CREATED);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(this.s.count("SELECT count(*) FROM solution_documents WHERE delta_id = '" + delta + "'::uuid")).isOne();
		assertThat(this.s.count("SELECT count(*) FROM entity_deltas WHERE id = '" + delta + "'::uuid AND name = 'Salesforce Cloud'")).isOne();
	}

	@Test
	void aSecondStartGivesConflictAndChangesNothing() {
		this.s.start(this.s.solution, this.s.entity, this.s.collection);
		int events = this.s.events().size();
		MvcTestResult second = this.s.startCall(this.s.solution, this.s.startBody(this.s.entity, null, this.s.collection),
				this.s.michael);
		assertThat(second).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(second)).isEqualTo("urn:oea:problem:conflict");
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isOne();
		assertThat(this.s.events()).hasSize(events);
	}

	@Test
	void theStartIsAuditedWithTheSolution() {
		this.s.start(this.s.solution, this.s.entity, this.s.collection);
		List<Event> events = this.s.events();
		assertThat(events).extracting(Event::type).containsExactly("documentation.document-started");
		assertThat(events.get(0).details().path("solutionId").asString()).isEqualTo(this.s.solution);
		assertThat(events.get(0).details().path("entityId").asInt()).isEqualTo(this.s.entity);
		assertThat(events.get(0).details().path("chapterCount").asInt()).isEqualTo(3);
	}

	@ParameterizedTest
	@ValueSource(strings = { "unassigned", "archived", "unknown" })
	void aCollectionThatIsNotOfferedGives422NamingTheCollection(String kind) {
		UUID id = switch (kind) {
			case "unassigned" -> this.s.collection("Elsewhere", this.s.metatype("Other " + UUID.randomUUID()), "One");
			case "archived" -> {
				UUID archived = this.s.collection("Old", this.s.type, "One");
				this.jdbc.update("UPDATE document_collections SET archived_at = now(), archived_by = (SELECT min(id) FROM persons) WHERE id = ?", archived);
				yield archived;
			}
			default -> UUID.randomUUID();
		};
		MvcTestResult result = this.s.startCall(this.s.solution, this.s.startBody(this.s.entity, null, id), this.s.michael);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(result)).containsExactly("collectionId");
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isZero();
	}

	@Test
	void bothOrNoneOfEntityAndDeltaGive422NamingEntityId() {
		String delta = this.s.newDelta(this.s.solution, "Salesforce");
		MvcTestResult both = this.s.startCall(this.s.solution, this.s.startBody(this.s.entity, delta, this.s.collection), this.s.michael);
		MvcTestResult none = this.s.startCall(this.s.solution, this.s.startBody(null, null, this.s.collection), this.s.michael);
		for (MvcTestResult result : List.of(both, none)) {
			assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
			assertThat(invalidFields(result)).containsExactly("entityId");
		}
	}

	@Test
	void anEntityIdBelowOneGives400AndTheFirstValidIdIsAccepted() {
		MvcTestResult zero = this.s.startCall(this.s.solution, this.s.startBody(0, null, this.s.collection), this.s.michael);
		assertThat(zero).hasStatus(HttpStatus.BAD_REQUEST);
		int one = this.s.jdbc.queryForObject("SELECT min(id) FROM entities", Integer.class);
		assertThat(one).isGreaterThanOrEqualTo(1);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isZero();
	}

	@Test
	void aDeletedEntityAnEntityOutsideTheContentAndAForeignOrNonNewDeltaGive404() {
		int deleted = this.s.entity(this.s.type, "Deleted " + UUID.randomUUID());
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE id = ?", deleted);
		String other = this.s.solution("Other solution");
		String foreign = this.s.newDelta(other, "Foreign");
		String retiring = this.s.retiringDelta(this.s.solution, this.s.entity(this.s.type, "Retired " + UUID.randomUUID()));
		for (MvcTestResult result : List.of(
				this.s.startCall(this.s.solution, this.s.startBody(deleted, null, this.s.collection), this.s.michael),
				this.s.startCall(this.s.solution, this.s.startBody(2_000_000_000, null, this.s.collection), this.s.michael),
				this.s.startCall(this.s.solution, this.s.startBody(null, foreign, this.s.collection), this.s.michael),
				this.s.startCall(this.s.solution, this.s.startBody(null, retiring, this.s.collection), this.s.michael),
				this.s.startCall(UUID.randomUUID().toString(), this.s.startBody(this.s.entity, null, this.s.collection),
						this.s.michael))) {
			assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.NOT_FOUND);
		}
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isZero();
	}

	@Test
	void withoutSolutionWriteTheStartIsForbiddenAndWithoutASessionUnauthorized() {
		for (var session : List.of(this.s.viewer, this.s.nobody)) {
			MvcTestResult denied = this.s.startCall(this.s.solution, this.s.startBody(this.s.entity, null, this.s.collection), session);
			assertThat(denied).hasStatus(HttpStatus.FORBIDDEN);
		}
		assertThat(this.mvc.post().uri("/api/v1" + this.s.documents(this.s.solution)).exchange())
			.hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isZero();
	}

	// Requirement: Editing a solution document

	@Test
	void aSaveGoesToTheSolutionAndLeavesTheRepositoryAndTheChangedFlagFollowsTheBaseText() {
		this.s.repositoryWithContent("Original");
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);

		JsonNode saved = this.s.saveOk(document, "Introduction", null, "Changed in the solution");
		assertThat(saved.path("version").asInt()).isEqualTo(2);
		assertThat(saved.path("changed").asBoolean()).isTrue();
		assertThat(this.s.get(document).path("changedChapters").asInt()).isOne();
		assertThat(this.s.repositoryDocument(this.s.entity, this.s.collection).path("chapters")).isEqualTo(repository.path("chapters"));
		assertThat(this.s.repositoryChapter(this.s.entity, this.s.collection, "Introduction").path("content").asString())
			.isEqualTo("Original");

		JsonNode back = this.s.saveOk(document, "Introduction", null, "Original");
		assertThat(back.path("changed").asBoolean()).isFalse();
		assertThat(back.path("version").asInt()).isEqualTo(3);
		assertThat(this.s.get(document).path("changedChapters").asInt()).isZero();
	}

	@Test
	void aRestoreBackToTheBaseTextClearsTheChangedFlag() {
		this.s.repositoryWithContent("Original");
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		JsonNode saved = this.s.saveOk(document, "Introduction", null, "Changed");
		MvcTestResult restored = this.s.call(HttpMethod.POST, this.s.path(document) + "/chapters/" + saved.path("id").asString()
				+ "/restore", json().put("version", 1), this.s.michael, etag(saved.path("version").asLong()));
		assertThat(restored).as(() -> content(restored)).hasStatus(HttpStatus.OK);
		assertThat(body(restored).path("content").asString()).isEqualTo("Original");
		assertThat(body(restored).path("changed").asBoolean()).isFalse();
		assertThat(body(restored).path("version").asInt()).isEqualTo(3);
	}

	@Test
	void everyAcceptedWriteIsAuditedWithTheSolutionAndWithoutTheContent() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Secret content of the chapter");
		JsonNode created = this.s.createOk(document, null, "Extra");
		assertThat(this.s.move(document, "Extra", null, 0)).hasStatus(HttpStatus.OK);
		assertThat(this.s.delete(document, "Extra")).hasStatus(HttpStatus.OK);
		assertThat(created).isNotNull();
		List<Event> events = this.s.events();
		assertThat(events).extracting(Event::type)
			.containsExactly("documentation.document-started", "documentation.chapter-updated", "documentation.chapter-created",
					"documentation.chapter-moved", "documentation.chapter-deleted");
		for (Event event : events) {
			assertThat(event.details().path("solutionId").asString()).isEqualTo(this.s.solution);
			assertThat(event.details().toString()).doesNotContain("Secret content");
		}
	}

	@ParameterizedTest
	@CsvSource({ "1,true", "200,true", "201,false" })
	void theTitleLimitHasBothSides(int length, boolean accepted) {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		MvcTestResult result = this.s.save(document, named(document, "Introduction"), "t".repeat(length), null, "");
		assertThat(result).hasStatus(accepted ? HttpStatus.OK : HttpStatus.BAD_REQUEST);
	}

	@Test
	void anEmptyTitleIsRejected() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(this.s.save(document, named(document, "Introduction"), "", null, "")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(this.s.save(document, named(document, "Introduction"), "   ", null, "")).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@ParameterizedTest
	@CsvSource({ "60,true", "61,false" })
	void theAliasLimitHasBothSides(int length, boolean accepted) {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		MvcTestResult result = this.s.save(document, named(document, "Introduction"), "Introduction", "a".repeat(length), "");
		assertThat(result).hasStatus(accepted ? HttpStatus.OK : HttpStatus.BAD_REQUEST);
	}

	@ParameterizedTest
	@CsvSource({ "100000,true", "100001,false" })
	void theContentLimitHasBothSides(int length, boolean accepted) {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		MvcTestResult result = this.s.save(document, named(document, "Introduction"), "Introduction", null, "x".repeat(length));
		assertThat(result).hasStatus(accepted ? HttpStatus.OK : HttpStatus.BAD_REQUEST);
	}

	@Test
	void theFiveHundredthChapterIsAcceptedAndTheFiveHundredAndFirstRejected() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String id = document.path("id").asString();
		this.jdbc.update("""
				INSERT INTO solution_document_chapters (id, document_id, parent_id, title, position, updated_by, reference_id)
				SELECT g, ?::uuid, NULL, 'Filler ' || n, n + 3, ?, g FROM (SELECT n, gen_random_uuid() AS g FROM generate_series(0, 495) n) f""",
				id, this.s.michaelId);
		assertThat(this.s.count("SELECT count(*) FROM solution_document_chapters WHERE document_id = ?::uuid", id)).isEqualTo(499);
		MvcTestResult last = this.s.create(document, json().put("title", "The 500th"));
		assertThat(last).as(() -> content(last)).hasStatus(HttpStatus.CREATED);
		MvcTestResult over = this.s.create(document, json().put("title", "The 501st"));
		assertThat(over).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(over)).containsExactly("chapters");
		assertThat(this.s.count("SELECT count(*) FROM solution_document_chapters WHERE document_id = ?::uuid", id)).isEqualTo(500);
	}

	@Test
	void aDepthOfFiveIsAcceptedAndSixRejected() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String id = named(document, "Introduction").path("id").asString();
		for (int level = 2; level <= 5; level++) {
			JsonNode created = this.s.createOk(document, id, "Level " + level);
			id = named(created, "Level " + level).path("id").asString();
		}
		MvcTestResult over = this.s.create(document, json().put("title", "Level 6").put("parentId", id));
		assertThat(over).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(over)).containsExactly("parentId");
	}

	@ParameterizedTest
	@ValueSource(strings = { "create", "update", "move", "delete", "restore" })
	void aMissingIfMatchGives428AndAStaleOne412AndNothingChanges(String operation) {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		int events = this.s.events().size();
		String chapterId = named(document, "Introduction").path("id").asString();
		for (String ifMatch : new String[] { null, "\"99\"" }) {
			MvcTestResult result = switch (operation) {
				case "create" -> this.s.call(HttpMethod.POST, this.s.path(document) + "/chapters", json().put("title", "New"),
						this.s.michael, ifMatch);
				case "update" -> this.s.call(HttpMethod.PUT, this.s.path(document) + "/chapters/" + chapterId,
						json().put("title", "Introduction").putNull("alias").put("content", "x"), this.s.michael, ifMatch);
				case "move" -> this.s.call(HttpMethod.POST, this.s.path(document) + "/chapters/" + chapterId + "/move",
						json().putNull("parentId").put("position", 1), this.s.michael, ifMatch);
				case "delete" -> this.s.call(HttpMethod.DELETE, this.s.path(document) + "/chapters/" + chapterId, null,
						this.s.michael, ifMatch);
				default -> this.s.call(HttpMethod.POST, this.s.path(document) + "/chapters/" + chapterId + "/restore",
						json().put("version", 1), this.s.michael, ifMatch);
			};
			assertThat(result).hasStatus((ifMatch == null) ? HttpStatus.PRECONDITION_REQUIRED : HttpStatus.PRECONDITION_FAILED);
		}
		assertThat(this.s.events()).hasSize(events);
		assertThat(this.s.get(document)).isEqualTo(document);
	}

	@Test
	void aMoveMarksTheChapterAndADeleteRecordsTheCopiedChapters() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(this.s.move(document, "Context", null, 0)).hasStatus(HttpStatus.OK);
		JsonNode moved = this.s.get(document);
		assertThat(titles(moved)).containsExactly("Context", "Introduction", "Constraints");
		assertThat(named(moved, "Context").path("moved").asBoolean()).isTrue();
		assertThat(named(moved, "Introduction").path("moved").asBoolean()).isFalse();
		JsonNode nested = this.s.createOk(document, named(moved, "Introduction").path("id").asString(), "Added");
		assertThat(named(nested, "Added").path("changed").asBoolean()).isTrue();
		assertThat(this.s.delete(document, "Introduction")).hasStatus(HttpStatus.OK);
		assertThat(this.s.count("SELECT count(*) FROM solution_document_removed_chapters WHERE document_id = ?::uuid",
				document.path("id").asString())).isOne();
		assertThat(titles(this.s.get(document))).containsExactly("Context", "Constraints");
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(3);
	}

	// Requirement: Reading solution documentation

	@Test
	void theRepositoryDocumentIsListedReadOnlyBeforeTheStartAndTheSolutionDocumentAfterIt() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		UUID second = this.s.collection("Security Review", this.s.type, "One");
		String path = "/solutions/" + this.s.solution + "/entity-documentation?entityId=" + this.s.entity;
		JsonNode before = body(this.s.call(HttpMethod.GET, path, null, this.s.viewer, null));
		assertThat(before.path("documents")).hasSize(1);
		assertThat(before.path("documents").get(0).path("origin").asString()).isEqualTo("repository");
		assertThat(before.path("documents").get(0).path("readOnly").asBoolean()).isTrue();
		assertThat(before.path("documents").get(0).path("documentId").isNull()).isTrue();
		assertThat(before.path("offered")).hasSize(1);
		assertThat(before.path("offered").get(0).path("collectionId").asString()).isEqualTo(second.toString());
		this.s.start(this.s.solution, this.s.entity, this.s.collection);
		JsonNode after = body(this.s.call(HttpMethod.GET, path, null, this.s.viewer, null));
		assertThat(after.path("documents")).hasSize(1);
		assertThat(after.path("documents").get(0).path("origin").asString()).isEqualTo("solution");
		assertThat(after.path("documents").get(0).path("readOnly").asBoolean()).isFalse();
		assertThat(after.path("readOnly").asBoolean()).isFalse();
	}

	@Test
	void theDocumentNamesTheChangedChapters() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "One");
		this.s.saveOk(document, "Constraints", null, "Two");
		this.s.createOk(document, null, "Added");
		JsonNode read = this.s.get(document);
		assertThat(read.path("changedChapters").asInt()).isEqualTo(3);
		assertThat(named(read, "Context").path("changed").asBoolean()).isFalse();
		assertThat(named(read, "Added").path("changed").asBoolean()).isTrue();
	}

	@Test
	void readsNeedEntityReadAndWritesNeedSolutionWrite() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String chapter = named(document, "Introduction").path("id").asString();
		String path = this.s.path(document);
		List<String> reads = List.of(this.s.documents(this.s.solution), path, path + "/chapters/" + chapter,
				path + "/chapters/" + chapter + "/versions", path + "/chapters/" + chapter + "/versions/1",
				"/solutions/" + this.s.solution + "/entity-documentation?entityId=" + this.s.entity);
		for (String read : reads) {
			assertThat(this.mvc.get().uri("/api/v1" + read).exchange()).as(read).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(this.s.call(HttpMethod.GET, read, null, this.s.nobody, null)).as(read).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(this.s.call(HttpMethod.GET, read, null, this.s.viewer, null)).as(read).hasStatus(HttpStatus.OK);
		}
		int events = this.s.events().size();
		String ifMatch = etag(document.path("version").asLong());
		for (var write : List.of(
				new Object[] { HttpMethod.POST, path + "/chapters", json().put("title", "x") },
				new Object[] { HttpMethod.PUT, path + "/chapters/" + chapter, json().put("title", "x").putNull("alias").put("content", "") },
				new Object[] { HttpMethod.DELETE, path + "/chapters/" + chapter, null },
				new Object[] { HttpMethod.POST, path + "/chapters/" + chapter + "/move", json().putNull("parentId").put("position", 0) },
				new Object[] { HttpMethod.POST, path + "/chapters/" + chapter + "/restore", json().put("version", 1) },
				new Object[] { HttpMethod.DELETE, path, null })) {
			for (var session : List.of(this.s.viewer, this.s.nobody)) {
				MvcTestResult denied = this.s.call((HttpMethod) write[0], (String) write[1], (ObjectNode) write[2], session, ifMatch);
				assertThat(denied).as(write[0] + " " + write[1]).hasStatus(HttpStatus.FORBIDDEN);
			}
		}
		assertThat(this.s.call(HttpMethod.GET, "/solutions/" + this.s.solution + "/documentation-conflicts", null, this.s.viewer, null))
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.s.events()).hasSize(events);
		assertThat(this.s.get(document)).isEqualTo(document);
	}

	// Requirement: Discard a solution document

	@Test
	void discardingDeletesTheDocumentWithItsChaptersAndVersionsAndLeavesTheRepository() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Changed");
		assertThat(this.s.delete(document, "Context")).hasStatus(HttpStatus.OK);
		JsonNode current = this.s.get(document);
		MvcTestResult stale = this.s.call(HttpMethod.DELETE, this.s.path(document), null, this.s.michael, etag(99));
		assertThat(stale).hasStatus(HttpStatus.PRECONDITION_FAILED);
		MvcTestResult missing = this.s.call(HttpMethod.DELETE, this.s.path(document), null, this.s.michael, null);
		assertThat(missing).hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		MvcTestResult discarded = this.s.call(HttpMethod.DELETE, this.s.path(document), null, this.s.michael,
				etag(current.path("version").asLong()));
		assertThat(discarded).hasStatus(HttpStatus.NO_CONTENT);
		for (String table : List.of("solution_documents", "solution_document_chapters", "solution_document_chapter_versions",
				"solution_document_removed_chapters")) {
			assertThat(this.s.count("SELECT count(*) FROM " + table)).as(table).isZero();
		}
		assertThat(this.s.count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(3);
		assertThat(this.s.events()).extracting(Event::type).contains("documentation.document-discarded");
		assertThat(this.s.call(HttpMethod.GET, this.s.path(document), null, this.s.viewer, null)).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void removingADeltaNewDiscardsItsDocumentsAndRemovingADeltaModifiedKeepsThem() {
		String delta = this.s.newDelta(this.s.solution, "Salesforce");
		this.s.startDelta(this.s.solution, delta, this.s.collection);
		int other = this.s.entity(this.s.type, "Other " + UUID.randomUUID());
		String modified = this.s.delta(this.s.solution, json().put("deltaType", "modified").put("entityId", other)
			.put("description", "New"));
		this.s.start(this.s.solution, other, this.s.collection);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isEqualTo(2);
		assertThat(this.s.call(HttpMethod.DELETE, "/solutions/" + this.s.solution + "/deltas/" + modified, null, this.s.michael, null))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isEqualTo(2);
		assertThat(this.s.call(HttpMethod.DELETE, "/solutions/" + this.s.solution + "/deltas/" + delta, null, this.s.michael, null))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(this.s.count("SELECT count(*) FROM solution_documents")).isOne();
		assertThat(this.s.count("SELECT count(*) FROM solution_documents WHERE entity_id = ?", other)).isOne();
	}

	// Requirement: Read-only solution documentation

	@Test
	void aRetiringSubjectIsReadOnlyForEveryWriteAndTheStart() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.retiringDelta(this.s.solution, this.s.entity);
		int events = this.s.events().size();
		assertReadOnly(document, "retiring");
		UUID second = this.s.collection("Security Review", this.s.type, "One");
		MvcTestResult start = this.s.startCall(this.s.solution, this.s.startBody(this.s.entity, null, second), this.s.michael);
		assertThat(start).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(start)).containsExactly("readOnlyReason");
		assertThat(this.s.events()).hasSize(events);
		JsonNode list = body(this.s.call(HttpMethod.GET, "/solutions/" + this.s.solution + "/entity-documentation?entityId="
				+ this.s.entity, null, this.s.viewer, null));
		assertThat(list.path("readOnlyReason").asString()).isEqualTo("retiring");
		assertThat(list.path("offered")).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "archived", "not-assigned" })
	void anArchivedAndAnUnassignedCollectionMakeTheDocumentReadOnly(String reason) {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		if ("archived".equals(reason)) {
			this.jdbc.update("UPDATE document_collections SET archived_at = now(), archived_by = (SELECT min(id) FROM persons) WHERE id = ?", this.s.collection);
		}
		else {
			this.jdbc.update("DELETE FROM document_collection_metatypes WHERE collection_id = ?", this.s.collection);
		}
		assertReadOnly(document, reason);
	}

	@ParameterizedTest
	@ValueSource(strings = { "implemented", "archived" })
	void aCompletedSolutionGives409SolutionCompletedForEveryWrite(String status) {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.jdbc.update("UPDATE solutions SET status = ? WHERE id = ?::uuid", status, this.s.solution);
		int events = this.s.events().size();
		String chapterId = named(document, "Introduction").path("id").asString();
		String path = this.s.path(document);
		String chapterIfMatch = etag(named(document, "Introduction").path("version").asLong());
		String documentIfMatch = etag(document.path("version").asLong());
		List<MvcTestResult> results = List.of(
				this.s.call(HttpMethod.POST, path + "/chapters", json().put("title", "x"), this.s.michael, documentIfMatch),
				this.s.call(HttpMethod.PUT, path + "/chapters/" + chapterId, json().put("title", "x").putNull("alias").put("content", ""),
						this.s.michael, chapterIfMatch),
				this.s.call(HttpMethod.DELETE, path + "/chapters/" + chapterId, null, this.s.michael, documentIfMatch),
				this.s.call(HttpMethod.POST, path + "/chapters/" + chapterId + "/move", json().putNull("parentId").put("position", 1),
						this.s.michael, documentIfMatch),
				this.s.call(HttpMethod.POST, path + "/chapters/" + chapterId + "/restore", json().put("version", 1), this.s.michael,
						chapterIfMatch),
				this.s.call(HttpMethod.DELETE, path, null, this.s.michael, documentIfMatch),
				this.s.startCall(this.s.solution, this.s.startBody(this.s.entity, null, this.s.collection), this.s.michael));
		for (MvcTestResult result : results) {
			assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CONFLICT);
			assertThat(type(result)).isEqualTo("urn:oea:problem:solution-completed");
		}
		assertThat(this.s.events()).hasSize(events);
		JsonNode read = this.s.get(document);
		assertThat(read.path("readOnly").asBoolean()).isTrue();
		assertThat(read.path("readOnlyReason").asString()).isEqualTo("solution-completed");
		assertThat(this.s.count("SELECT count(*) FROM solution_document_chapters")).isEqualTo(3);
	}

	@Test
	void aWriteWaitingForAGoLiveOfTheSameSolutionSeesImplemented() throws Exception {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		JsonNode chapter = named(document, "Introduction");
		ExecutorService executor = Executors.newSingleThreadExecutor();
		try (Connection goLive = this.dataSource.getConnection()) {
			goLive.setAutoCommit(false);
			// the go-live locks the solution row FOR UPDATE
			goLive.createStatement().execute("SELECT id FROM solutions WHERE id = '" + this.s.solution + "'::uuid FOR UPDATE");
			Future<MvcTestResult> write = executor.submit(() -> this.s.save(document, chapter, "Introduction", null, "Too late"));
			Thread.sleep(500);
			assertThat(write.isDone()).as("the write waits for the go-live").isFalse();
			goLive.createStatement().executeUpdate("UPDATE solutions SET status = 'implemented' WHERE id = '" + this.s.solution + "'::uuid");
			goLive.commit();
			MvcTestResult result = write.get(10, TimeUnit.SECONDS);
			assertThat(result).hasStatus(HttpStatus.CONFLICT);
			assertThat(type(result)).isEqualTo("urn:oea:problem:solution-completed");
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(this.s.chapter(document, "Introduction").path("content").asString()).isEmpty();
	}

	private void assertReadOnly(JsonNode document, String reason) {
		int events = this.s.events().size();
		JsonNode current = this.s.get(document);
		String chapter = named(current, "Introduction").path("id").asString();
		String path = this.s.path(document);
		List<MvcTestResult> results = List.of(
				this.s.call(HttpMethod.POST, path + "/chapters", json().put("title", "x"), this.s.michael, etag(current.path("version").asLong())),
				this.s.call(HttpMethod.PUT, path + "/chapters/" + chapter, json().put("title", "x").putNull("alias").put("content", ""),
						this.s.michael, etag(named(current, "Introduction").path("version").asLong())),
				this.s.call(HttpMethod.DELETE, path + "/chapters/" + chapter, null, this.s.michael, etag(current.path("version").asLong())),
				this.s.call(HttpMethod.POST, path + "/chapters/" + chapter + "/move", json().putNull("parentId").put("position", 1),
						this.s.michael, etag(current.path("version").asLong())),
				this.s.call(HttpMethod.POST, path + "/chapters/" + chapter + "/restore", json().put("version", 1), this.s.michael,
						etag(named(current, "Introduction").path("version").asLong())));
		for (MvcTestResult result : results) {
			assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CONFLICT);
			assertThat(type(result)).isEqualTo("urn:oea:problem:conflict");
			assertThat(invalidFields(result)).containsExactly("readOnlyReason");
		}
		assertThat(this.s.events()).hasSize(events);
		JsonNode read = this.s.get(document);
		assertThat(read.path("readOnly").asBoolean()).isTrue();
		assertThat(read.path("readOnlyReason").asString()).isEqualTo(reason);
		assertThat(read.path("chapters")).isEqualTo(current.path("chapters"));
	}

	// Requirement: Revision notice in the repository, Warnings between solutions

	@Test
	void theRepositoryNamesActiveSolutionsAndTheOtherSolutionsWarnWithoutBlocking() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		JsonNode first = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		String otherSolution = this.s.solution("Cloud Move");
		JsonNode second = this.s.start(otherSolution, this.s.entity, this.s.collection);
		JsonNode repository = this.s.repositoryDocument(this.s.entity, this.s.collection);
		assertThat(repository.path("revisedIn")).hasSize(2);
		assertThat(names(repository.path("revisedIn"))).contains(name(this.s.solution), name(otherSolution));
		assertThat(this.s.get(first).path("warnings")).hasSize(1);
		assertThat(this.s.get(first).path("warnings").get(0).path("solutionId").asString()).isEqualTo(otherSolution);
		assertThat(this.s.get(second).path("warnings").get(0).path("solutionId").asString()).isEqualTo(this.s.solution);
		JsonNode area = body(this.s.call(HttpMethod.GET, this.s.documents(this.s.solution), null, this.s.viewer, null));
		assertThat(area.path("items").get(0).path("warnings")).hasSize(1);
		this.s.saveOk(first, "Introduction", null, "Both can save");
		this.s.saveOk(second, "Introduction", null, "Both can save");
		this.jdbc.update("UPDATE solutions SET status = 'implemented' WHERE id = ?::uuid", otherSolution);
		assertThat(this.s.repositoryDocument(this.s.entity, this.s.collection).path("revisedIn")).hasSize(1);
		assertThat(this.s.get(first).path("warnings")).isEmpty();
		this.jdbc.update("UPDATE solutions SET status = 'archived' WHERE id = ?::uuid", this.s.solution);
		assertThat(this.s.repositoryDocument(this.s.entity, this.s.collection).path("revisedIn")).isEmpty();
	}

	@Test
	void aDeltaNewCausesNeitherANoticeNorAWarning() {
		String delta = this.s.newDelta(this.s.solution, "Salesforce");
		JsonNode document = this.s.startDelta(this.s.solution, delta, this.s.collection);
		assertThat(document.path("warnings")).isEmpty();
		this.s.repositoryStart(this.s.entity, this.s.collection);
		assertThat(this.s.repositoryDocument(this.s.entity, this.s.collection).path("revisedIn")).isEmpty();
	}

	// Requirement: Area "Documentation"

	@ParameterizedTest
	@CsvSource({ "1,true", "200,true", "0,false", "201,false" })
	void thePageSizeOfTheAreaHasBothSidesOfEachBoundary(int pageSize, boolean accepted) {
		this.s.start(this.s.solution, this.s.entity, this.s.collection);
		MvcTestResult result = this.s.call(HttpMethod.GET, this.s.documents(this.s.solution) + "?pageSize=" + pageSize, null,
				this.s.viewer, null);
		assertThat(result).hasStatus(accepted ? HttpStatus.OK : HttpStatus.BAD_REQUEST);
	}

	@Test
	void fiftyOneDocumentsGiveFiftyAndACursorToTheFiftyFirst() {
		for (int i = 0; i < 51; i++) {
			int entity = this.s.entity(this.s.type, String.format("Entity %02d %s", i, UUID.randomUUID()));
			this.jdbc.update("""
					INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by)
					VALUES ('templates', ?::uuid, ?, ?, ?)""", this.s.solution, this.s.collection, entity, this.s.michaelId);
		}
		JsonNode first = body(this.s.call(HttpMethod.GET, this.s.documents(this.s.solution), null, this.s.viewer, null));
		assertThat(first.path("items")).hasSize(50);
		assertThat(first.path("page").path("totalElements").asInt()).isEqualTo(51);
		String cursor = first.path("nextCursor").asString();
		assertThat(cursor).isNotEmpty();
		JsonNode second = body(this.s.call(HttpMethod.GET, this.s.documents(this.s.solution) + "?page=1&cursor=" + cursor, null,
				this.s.viewer, null));
		assertThat(second.path("items")).hasSize(1);
		assertThat(second.path("nextCursor").isNull()).isTrue();
		MvcTestResult foreign = this.s.call(HttpMethod.GET, this.s.documents(this.s.solution) + "?page=1&pageSize=10&cursor=" + cursor,
				null, this.s.viewer, null);
		assertThat(foreign).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void theAreaListsTheSubjectTheCollectionAndTheChangedChapters() {
		JsonNode document = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		this.s.saveOk(document, "Introduction", null, "Changed");
		JsonNode item = body(this.s.call(HttpMethod.GET, this.s.documents(this.s.solution), null, this.s.viewer, null)).path("items")
			.get(0);
		assertThat(item.path("documentId").asString()).isEqualTo(document.path("id").asString());
		assertThat(item.path("subject").path("entityId").asInt()).isEqualTo(this.s.entity);
		assertThat(item.path("collectionName").asString()).isEqualTo("Arc42 Architecture");
		assertThat(item.path("changedChapters").asInt()).isOne();
		assertThat(item.path("conflictCount").asInt()).isZero();
	}

	// Requirement: collection count

	@Test
	void aCollectionWithOnlySolutionDocumentsCannotBeDeletedAndNamesTheCount() {
		this.s.start(this.s.solution, this.s.entity, this.s.collection);
		MvcTestResult rejected = this.s.call(HttpMethod.DELETE, SolutionDocumentationSupport.COLLECTIONS + "/" + this.s.collection,
				null, this.s.admin, etag(1));
		assertThat(rejected).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(rejected)).containsExactly("documentedEntityCount");
		assertThat(this.s.count("SELECT count(*) FROM document_collections WHERE id = ?", this.s.collection)).isOne();
	}

	private String name(String solutionId) {
		return this.jdbc.queryForObject("SELECT name FROM solutions WHERE id = ?::uuid", String.class, solutionId);
	}

	private static List<String> names(JsonNode revisions) {
		List<String> names = new java.util.ArrayList<>();
		revisions.forEach((revision) -> names.add(revision.path("name").asString()));
		return names;
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-solution-documentation").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
