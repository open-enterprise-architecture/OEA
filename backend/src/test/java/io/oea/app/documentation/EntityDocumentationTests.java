package io.oea.app.documentation;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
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
import org.springframework.http.HttpHeaders;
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
 * Spec repository/entity-documentation (change us-071-entity-documentation; requirements "Documents of an
 * entity", "Chapters", "Nesting and moving", "Guiding questions and templates", "Progress", "Chapter
 * versions", "Read-only documents" and "Concurrency and audit") and the real count of documented entities
 * (spec metamodel/document-collections, "Delete a collection") on an own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EntityDocumentationTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final String COLLECTIONS = "/metamodel/document-collections";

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

	private TestSession admin;

	private TestSession architect;

	private TestSession viewer;

	private TestSession nobody;

	private long baseline;

	private UUID type;

	private int entity;

	private UUID collection;

	@BeforeEach
	void fixture() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.architect = principals.personWithIdpRole("enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.nobody = principals.personWithoutRole();
		clean();
		this.baseline = this.jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM audit.events", Long.class);
		this.type = metatype("App " + UUID.randomUUID());
		this.entity = entity(this.type, "CRM " + UUID.randomUUID());
		this.collection = collection("Arc42 Architecture", this.type, "Introduction", "Constraints", "Context");
	}

	@AfterEach
	void clean() {
		this.jdbc.update("DELETE FROM entity_documents");
		this.jdbc.update("DELETE FROM i18n_entries WHERE entity_type IN ('document_collection', 'document_chapter')");
		this.jdbc.update("DELETE FROM document_collections");
	}

	// Requirement: Documents of an entity

	@Test
	void theOfferedCollectionsAndTheDocumentsAreListedByNameIgnoringCase() {
		UUID other = collection("arc42 Second", this.type, "One");
		UUID unassigned = collection("Elsewhere", metatype("Other " + UUID.randomUUID()), "One");
		JsonNode before = list(this.viewer);
		assertThat(names(before.path("documents"), "collectionName")).isEmpty();
		assertThat(names(before.path("offered"), "name")).containsExactly("Arc42 Architecture", "arc42 Second");
		assertThat(before.path("offered").get(0).path("templateCount").asInt()).isEqualTo(3);
		assertThat(before.path("offered").get(0).path("collectionId").asString()).isEqualTo(this.collection.toString());
		start(this.collection, null);
		start(other, null);
		JsonNode after = list(this.viewer);
		assertThat(names(after.path("documents"), "collectionName")).containsExactly("Arc42 Architecture", "arc42 Second");
		assertThat(after.path("offered")).isEmpty();
		JsonNode summary = after.path("documents").get(0);
		assertThat(summary.path("progress").path("written").asInt()).isZero();
		assertThat(summary.path("progress").path("total").asInt()).isEqualTo(3);
		assertThat(summary.path("readOnly").asBoolean()).isFalse();
		assertThat(summary.path("readOnlyReason").isNull()).isTrue();
		assertThat(unassigned).isNotNull();
	}

	@Test
	void aCollectionAssignedToABaseTypeIsOfferedForASubtype() {
		UUID sub = subtype("Sub " + UUID.randomUUID(), this.type);
		int subEntity = entity(sub, "Sub entity " + UUID.randomUUID());
		MvcTestResult result = call(HttpMethod.GET, documentation(subEntity), null, this.viewer, null);
		assertThat(names(body(result).path("offered"), "name")).containsExactly("Arc42 Architecture");
		// the collection of the subtype is not offered for the base type
		UUID subCollection = collection("Only for subtype", sub, "One");
		assertThat(names(list(this.viewer).path("offered"), "name")).containsExactly("Arc42 Architecture");
		assertThat(names(body(call(HttpMethod.GET, documentation(subEntity), null, this.viewer, null)).path("offered"), "name"))
			.containsExactly("Arc42 Architecture", "Only for subtype");
		assertThat(subCollection).isNotNull();
	}

	@Test
	void startingSeedsTheTemplatesAsRootChaptersInOrderAndIsAudited() {
		MvcTestResult result = call(HttpMethod.POST, documentation(this.entity), startBody(this.collection, null), this.architect, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		assertThat(result.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");
		JsonNode document = body(result);
		assertThat(document.path("version").asInt()).isOne();
		assertThat(document.path("collectionName").asString()).isEqualTo("Arc42 Architecture");
		assertThat(titles(document)).containsExactly("Introduction", "Constraints", "Context");
		for (int i = 0; i < 3; i++) {
			JsonNode chapter = document.path("chapters").get(i);
			assertThat(chapter.path("parentId").isNull()).isTrue();
			assertThat(chapter.path("position").asInt()).isEqualTo(i);
			assertThat(chapter.path("written").asBoolean()).isFalse();
			assertThat(chapter.path("version").asInt()).isOne();
			assertThat(chapter.path("prompt").asString()).isEqualTo("Prompt of " + chapter.path("title").asString());
		}
		assertThat(document.path("availableTemplates")).isEmpty();
		assertThat(count("SELECT count(*) FROM entity_document_chapter_versions")).isEqualTo(3);
		List<Event> events = events();
		assertThat(events).extracting(Event::type).containsExactly("documentation.document-started");
		JsonNode details = events.get(0).details();
		assertThat(details.path("entityId").asInt()).isEqualTo(this.entity);
		assertThat(details.path("collectionId").asString()).isEqualTo(this.collection.toString());
		assertThat(details.path("chapterCount").asInt()).isEqualTo(3);
		assertThat(details.path("locale").asString()).isEqualTo("en");
	}

	@ParameterizedTest
	@CsvSource({ "de", "en", "fr" })
	void theTitlesAreSeededInTheLocaleOfTheAuthorAndFallBackToTheBaseTitle(String locale) {
		UUID id = importedArc42();
		this.jdbc.update("INSERT INTO document_collection_metatypes VALUES (?, ?)", id, this.type);
		JsonNode document = body(call(HttpMethod.POST, documentation(this.entity), startBody(id, locale), this.architect, null));
		assertThat(titles(document)).hasSize(12);
		assertThat(titles(document).get(0)).isEqualTo("de".equals(locale) ? germanFirstTitle() : englishFirstTitle());
		assertThat(titles(document).get(0)).isNotEqualTo("de".equals(locale) ? englishFirstTitle() : germanFirstTitle());
	}

	@Test
	void aSecondStartOfTheSameCollectionConflicts() {
		start(this.collection, null);
		MvcTestResult result = call(HttpMethod.POST, documentation(this.entity), startBody(this.collection, null), this.architect, null);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(result)).isEqualTo("urn:oea:problem:conflict");
		assertThat(count("SELECT count(*) FROM entity_documents")).isOne();
		assertThat(events()).hasSize(1);
	}

	@Test
	void aCollectionThatIsArchivedUnassignedOrUnknownIsRejectedWithNoDocument() {
		UUID archived = collection("Archived one", this.type, "One");
		archive(archived);
		UUID elsewhere = collection("Elsewhere", metatype("Other " + UUID.randomUUID()), "One");
		for (UUID id : List.of(archived, elsewhere, UUID.randomUUID())) {
			MvcTestResult result = call(HttpMethod.POST, documentation(this.entity), startBody(id, null), this.architect, null);
			assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
			assertThat(invalidFields(result)).containsExactly("collectionId");
		}
		assertThat(count("SELECT count(*) FROM entity_documents")).isZero();
		assertThat(events()).isEmpty();
	}

	@Test
	void aReaderCannotStartADocumentButCanReadIt() {
		MvcTestResult denied = call(HttpMethod.POST, documentation(this.entity), startBody(this.collection, null), this.viewer, null);
		assertThat(denied).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(count("SELECT count(*) FROM entity_documents")).isZero();
		start(this.collection, null);
		assertThat(call(HttpMethod.GET, document(), null, this.viewer, null)).hasStatus(HttpStatus.OK);
		assertThat(call(HttpMethod.GET, documentation(this.entity), null, this.viewer, null)).hasStatus(HttpStatus.OK);
	}

	@Test
	void everyReadNeedsASessionAndAPermission() {
		start(this.collection, null);
		JsonNode doc = getDocument();
		String chapter = doc.path("chapters").get(0).path("id").asString();
		List<String> reads = List.of(documentation(this.entity), document(), document() + "/chapters/" + chapter,
				document() + "/chapters/" + chapter + "/versions", document() + "/chapters/" + chapter + "/versions/1");
		for (String path : reads) {
			assertThat(this.mvc.get().uri("/api/v1" + path).exchange()).as(path).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(call(HttpMethod.GET, path, null, this.nobody, null)).as(path).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.GET, path, null, this.viewer, null)).as(path).hasStatus(HttpStatus.OK);
		}
	}

	// Requirement: Chapters

	@Test
	void aNewChapterIsAddedAtTheEndWithEmptyContent() {
		start(this.collection, null);
		JsonNode document = createChapter(null, null, "Risks", null);
		assertThat(titles(document)).containsExactly("Introduction", "Constraints", "Context", "Risks");
		JsonNode risks = chapterNamed(document, "Risks");
		assertThat(risks.path("position").asInt()).isEqualTo(3);
		assertThat(risks.path("written").asBoolean()).isFalse();
		assertThat(risks.path("templateId").isNull()).isTrue();
		assertThat(risks.path("prompt").isNull()).isTrue();
		assertThat(document.path("version").asInt()).isEqualTo(2);
		assertThat(document.path("progress").path("total").asInt()).isEqualTo(4);
		assertThat(events().get(1).type()).isEqualTo("documentation.chapter-created");
		JsonNode details = events().get(1).details();
		assertThat(details.path("title").asString()).isEqualTo("Risks");
		assertThat(details.path("chapterId").asString()).isEqualTo(risks.path("id").asString());
		assertThat(details.has("parentId")).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "200, 200", "0, 400", "201, 400" })
	void theTitleOfAChapterHas1To200Characters(int length, int status) {
		start(this.collection, null);
		MvcTestResult create = call(HttpMethod.POST, chapters(), json().put("title", "t".repeat(length)), this.architect,
				etag(getDocument().path("version").asLong()));
		assertThat(create.getResponse().getStatus()).as(() -> content(create)).isEqualTo((status == 200) ? 201 : status);
		JsonNode chapter = chapter(getDocument(), "Introduction");
		MvcTestResult save = save(chapter, "t".repeat(length), null, "");
		assertThat(save.getResponse().getStatus()).as(() -> content(save)).isEqualTo(status);
	}

	@ParameterizedTest
	@ValueSource(strings = { " ", "     ", "\t" })
	void aBlankTitleIsRejectedNamingTheTitle(String title) {
		start(this.collection, null);
		MvcTestResult create = call(HttpMethod.POST, chapters(), json().put("title", title), this.architect,
				etag(getDocument().path("version").asLong()));
		assertThat(create).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(create)).containsExactly("title");
		MvcTestResult save = save(chapter(getDocument(), "Introduction"), title, null, "");
		assertThat(save).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(save)).containsExactly("title");
		assertThat(titles(getDocument())).containsExactly("Introduction", "Constraints", "Context");
		assertThat(events()).hasSize(1);
	}

	private static String aliasValue(String alias) {
		return ("SIXTY".equals(alias)) ? "a".repeat(60) : ("SIXTYONE".equals(alias)) ? "a".repeat(61) : alias;
	}

	@ParameterizedTest
	@CsvSource(value = { "NULL, 200", "a, 200", "a-b-1, 200", "context, 200", "SIXTY, 200", "'', 400", "SIXTYONE, 400",
			"Context, 400", "a_b, 400", "-a, 400", "a--b, 400" }, nullValues = "NULL")
	void theAliasOfASavedChapterIsNullOrKebabCaseOfAtMost60Characters(String alias, int status) {
		start(this.collection, null);
		MvcTestResult save = save(chapter(getDocument(), "Introduction"), "Introduction", aliasValue(alias), "");
		assertThat(save.getResponse().getStatus()).as(() -> content(save)).isEqualTo(status);
		if (status == 200) {
			assertThat(chapter(getDocument(), "Introduction").path("alias").asString(null)).isEqualTo(aliasValue(alias));
		}
	}

	@ParameterizedTest
	@CsvSource(value = { "NULL, 201", "a, 201", "a-b-1, 201", "context, 201", "SIXTY, 201", "'', 400", "SIXTYONE, 400",
			"Context, 400", "a_b, 400", "-a, 400", "a--b, 400" }, nullValues = "NULL")
	void theAliasOfANewChapterIsNullOrKebabCaseOfAtMost60Characters(String alias, int status) {
		start(this.collection, null);
		ObjectNode body = json().put("title", "New");
		if (alias != null) {
			body.put("alias", aliasValue(alias));
		}
		MvcTestResult create = call(HttpMethod.POST, chapters(), body, this.architect, etag(getDocument().path("version").asLong()));
		assertThat(create.getResponse().getStatus()).as(() -> content(create)).isEqualTo(status);
	}

	@Test
	void anAliasTakenInTheDocumentConflictsAndKeepsTheChapterAlias() {
		start(this.collection, null);
		assertThat(save(chapter(getDocument(), "Context"), "Context", "context", "")).hasStatus(HttpStatus.OK);
		JsonNode other = chapter(getDocument(), "Introduction");
		MvcTestResult taken = save(other, "Introduction", "context", "");
		assertThat(taken).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(taken)).isEqualTo("urn:oea:problem:conflict");
		assertThat(invalidFields(taken)).containsExactly("alias");
		assertThat(chapter(getDocument(), "Introduction").path("alias").isNull()).isTrue();
		MvcTestResult created = call(HttpMethod.POST, chapters(), json().put("title", "Again").put("alias", "context"),
				this.architect, etag(getDocument().path("version").asLong()));
		assertThat(created).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(created)).containsExactly("alias");
		assertThat(events().stream().map(Event::type)).containsExactly("documentation.document-started",
				"documentation.chapter-updated");
	}

	@ParameterizedTest
	@CsvSource({ "100000, 200", "100001, 400", "0, 200" })
	void theContentHasAtMost100000Characters(int length, int status) {
		start(this.collection, null);
		MvcTestResult save = save(chapter(getDocument(), "Introduction"), "Introduction", null, "c".repeat(length));
		assertThat(save.getResponse().getStatus()).as(() -> content(save).substring(0, Math.min(300, content(save).length())))
			.isEqualTo(status);
		if (status == 200) {
			assertThat(body(save).path("content").asString()).hasSize(length);
			assertThat(body(save).path("written").asBoolean()).isEqualTo(length > 0);
		}
	}

	@Test
	void theFivehundredthChapterIsAcceptedAndThe501stRejected() {
		start(this.collection, null);
		long person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		UUID document = this.jdbc.queryForObject("SELECT id FROM entity_documents", UUID.class);
		this.jdbc.update("""
				INSERT INTO entity_document_chapters (document_id, title, position, updated_by)
				SELECT ?, 'Bulk ' || n, n, ? FROM generate_series(3, 498) AS n""", document, person);
		assertThat(count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(499);
		MvcTestResult last = call(HttpMethod.POST, chapters(), json().put("title", "Number 500"), this.architect,
				etag(getDocument().path("version").asLong()));
		assertThat(last).as(() -> content(last)).hasStatus(HttpStatus.CREATED);
		assertThat(body(last).path("progress").path("total").asInt()).isEqualTo(500);
		MvcTestResult over = call(HttpMethod.POST, chapters(), json().put("title", "Number 501"), this.architect,
				etag(body(last).path("version").asLong()));
		assertThat(over).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(over)).containsExactly("chapters");
		assertThat(count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(500);
	}

	@Test
	void deletingAChapterDeletesItsSubchaptersAndVersionsAndIsAuditedWithTheirNumber() {
		start(this.collection, null);
		JsonNode doc = createChapter(chapterId("Constraints"), null, "Sub one", null);
		doc = createChapter(chapterId("Constraints"), null, "Sub two", null);
		doc = createChapter(chapterId("Sub two"), null, "Deep", null);
		String constraints = chapterId("Constraints");
		String deep = chapterId("Deep");
		save(chapter(getDocument(), "Deep"), "Deep", null, "text");
		assertThat(count("SELECT count(*) FROM entity_document_chapter_versions WHERE chapter_id = ?::uuid", deep)).isEqualTo(2);
		long before = doc.path("version").asLong();
		MvcTestResult deleted = call(HttpMethod.DELETE, chapterPath(constraints), null, this.architect, etag(before));
		assertThat(deleted).as(() -> content(deleted)).hasStatus(HttpStatus.OK);
		JsonNode after = body(deleted);
		assertThat(titles(after)).containsExactly("Introduction", "Context");
		assertThat(after.path("version").asLong()).isEqualTo(before + 1);
		assertThat(deleted.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo(etag(before + 1));
		// the gap among the siblings is closed
		assertThat(chapterNamed(after, "Context").path("position").asInt()).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(2);
		assertThat(count("SELECT count(*) FROM entity_document_chapter_versions WHERE chapter_id = ?::uuid", deep)).isZero();
		Event event = events().get(events().size() - 1);
		assertThat(event.type()).isEqualTo("documentation.chapter-deleted");
		assertThat(event.details().path("deletedSubchapters").asInt()).isEqualTo(3);
		assertThat(event.details().path("title").asString()).isEqualTo("Constraints");
		assertThat(event.details().path("chapterId").asString()).isEqualTo(constraints);
	}

	// Requirement: Nesting and moving

	@Test
	void aSubchapterIsAChildOfItsParent() {
		start(this.collection, null);
		JsonNode doc = createChapter(chapterId("Context"), null, "Whitebox", null);
		JsonNode child = chapterNamed(doc, "Whitebox");
		assertThat(child.path("parentId").asString()).isEqualTo(chapterId("Context"));
		assertThat(titles(doc)).containsExactly("Introduction", "Constraints", "Context", "Whitebox");
	}

	@ParameterizedTest
	@CsvSource({ "1, 201", "2, 201", "3, 201", "4, 201", "5, 422" })
	void aChapterAtDepth5IsAcceptedAndAtDepth6Rejected(int parentDepth, int status) {
		start(this.collection, null);
		String parent = chainTo(parentDepth);
		MvcTestResult result = call(HttpMethod.POST, chapters(), json().put("title", "Next").put("parentId", parent),
				this.architect, etag(getDocument().path("version").asLong()));
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(invalidFields(result)).containsExactly("parentId");
			assertThat(count("SELECT count(*) FROM entity_document_chapters WHERE title = 'Next'")).isZero();
		}
	}

	@ParameterizedTest
	@CsvSource({ "2, 200", "3, 200", "4, 422" })
	void aMoveOfAChapterWithASubchapterIsCheckedAgainstTheDeepestSubchapter(int parentDepth, int status) {
		start(this.collection, null);
		// "Mover" with one subchapter at the root, and a chain of the wanted depth elsewhere
		createChapter(null, null, "Mover", null);
		createChapter(chapterId("Mover"), null, "Mover child", null);
		String parent = chainTo(parentDepth);
		MvcTestResult result = move("Mover", parent, 0);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 200) {
			JsonNode doc = body(result);
			assertThat(chapterNamed(doc, "Mover").path("parentId").asString()).isEqualTo(parent);
			assertThat(chapterNamed(doc, "Mover child").path("parentId").asString()).isEqualTo(chapterId("Mover"));
		}
		else {
			assertThat(invalidFields(result)).containsExactly("parentId");
			assertThat(chapterNamed(getDocument(), "Mover").path("parentId").isNull()).isTrue();
		}
	}

	@Test
	void aChapterMovedByDragBecomesTheLastChildOfItsNewParent() {
		start(this.collection, null);
		long version = getDocument().path("version").asLong();
		MvcTestResult result = move("Context", chapterId("Constraints"), 0);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		JsonNode doc = body(result);
		assertThat(chapterNamed(doc, "Context").path("parentId").asString()).isEqualTo(chapterId("Constraints"));
		assertThat(chapterNamed(doc, "Context").path("position").asInt()).isZero();
		assertThat(titles(doc)).containsExactly("Introduction", "Constraints", "Context");
		assertThat(doc.path("version").asLong()).isEqualTo(version + 1);
		// the sibling positions are consecutive again
		assertThat(chapterNamed(doc, "Constraints").path("position").asInt()).isEqualTo(1);
		Event event = events().get(events().size() - 1);
		assertThat(event.type()).isEqualTo("documentation.chapter-moved");
		assertThat(event.details().path("oldPosition").asInt()).isEqualTo(2);
		assertThat(event.details().path("newPosition").asInt()).isZero();
		assertThat(event.details().path("newParentId").asString()).isEqualTo(chapterId("Constraints"));
		assertThat(event.details().has("oldParentId")).isFalse();
		// a move does not write a version of the chapter
		assertThat(chapterNamed(doc, "Context").path("version").asInt()).isOne();
		assertThat(count("SELECT count(*) FROM entity_document_chapter_versions")).isEqualTo(3);
	}

	@Test
	void aMoveWithinTheSiblingsReordersThem() {
		start(this.collection, null);
		JsonNode doc = body(move("Context", null, 0));
		assertThat(titles(doc)).containsExactly("Context", "Introduction", "Constraints");
		assertThat(chapterNamed(doc, "Introduction").path("position").asInt()).isEqualTo(1);
		doc = body(move("Context", null, 2));
		assertThat(titles(doc)).containsExactly("Introduction", "Constraints", "Context");
	}

	@Test
	void aMoveToTheCurrentPlaceChangesNothing() {
		start(this.collection, null);
		long version = getDocument().path("version").asLong();
		MvcTestResult result = move("Constraints", null, 1);
		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(body(result).path("version").asLong()).isEqualTo(version);
		assertThat(events()).hasSize(1);
	}

	@ParameterizedTest
	@CsvSource({ "0, 200", "2, 200", "3, 422", "-1, 400" })
	void aMovePositionIsFromZeroToTheNumberOfTheOtherSiblings(int position, int status) {
		start(this.collection, null);
		MvcTestResult result = move("Introduction", null, position);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(invalidFields(result)).containsExactly("position");
		}
	}

	@ParameterizedTest
	@CsvSource({ "0, 201", "3, 201", "4, 422", "-1, 400" })
	void aCreatePositionIsFromZeroToTheNumberOfSiblings(int position, int status) {
		start(this.collection, null);
		MvcTestResult result = call(HttpMethod.POST, chapters(), json().put("title", "Placed").put("position", position),
				this.architect, etag(getDocument().path("version").asLong()));
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 201) {
			assertThat(chapterNamed(body(result), "Placed").path("position").asInt()).isEqualTo(position);
			assertThat(titles(body(result)).get(position)).isEqualTo("Placed");
		}
		else if (status == 422) {
			assertThat(invalidFields(result)).containsExactly("position");
		}
	}

	@Test
	void aMoveUnderItselfOrADescendantOrAForeignParentIsRejectedAndChangesNothing() {
		start(this.collection, null);
		createChapter(chapterId("Context"), null, "Child", null);
		createChapter(chapterId("Child"), null, "Grandchild", null);
		UUID otherType = metatype("Other " + UUID.randomUUID());
		int other = entity(otherType, "Other " + UUID.randomUUID());
		UUID otherCollection = collection("Foreign", otherType, "Foreign chapter");
		call(HttpMethod.POST, documentation(other), startBody(otherCollection, null), this.architect, null);
		String foreign = body(call(HttpMethod.GET, documentation(other) + "/" + otherCollection, null, this.viewer, null))
			.path("chapters").get(0).path("id").asString();
		long version = getDocument().path("version").asLong();
		for (String parent : List.of(chapterId("Context"), chapterId("Child"), chapterId("Grandchild"), foreign,
				UUID.randomUUID().toString())) {
			MvcTestResult result = move("Context", parent, 0);
			assertThat(result).as(parent).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
			assertThat(invalidFields(result)).containsExactly("parentId");
		}
		JsonNode doc = getDocument();
		assertThat(doc.path("version").asLong()).isEqualTo(version);
		assertThat(chapterNamed(doc, "Context").path("parentId").isNull()).isTrue();
		assertThat(events().stream().filter((event) -> event.type().endsWith("chapter-moved"))).isEmpty();
	}

	// Requirement: Guiding questions and templates

	@Test
	void theGuidingQuestionIsResolvedInTheRequestedLocale() {
		UUID id = importedArc42();
		this.jdbc.update("INSERT INTO document_collection_metatypes VALUES (?, ?)", id, this.type);
		body(call(HttpMethod.POST, documentation(this.entity), startBody(id, "de"), this.architect, null));
		String path = documentation(this.entity) + "/" + id;
		JsonNode german = body(call(HttpMethod.GET, path + "?locale=de", null, this.viewer, null));
		JsonNode english = body(call(HttpMethod.GET, path + "?locale=en", null, this.viewer, null));
		JsonNode first = german.path("chapters").get(0);
		assertThat(first.path("prompt").asString()).isNotEmpty();
		assertThat(first.path("prompt").asString()).isNotEqualTo(english.path("chapters").get(0).path("prompt").asString());
		JsonNode single = body(call(HttpMethod.GET, path + "/chapters/" + first.path("id").asString() + "?locale=de", null,
				this.viewer, null));
		assertThat(single.path("prompt").asString()).isEqualTo(first.path("prompt").asString());
	}

	@Test
	void aRemovedTemplateLeavesTheChapterWithItsTitleAndContentAndNoGuidingQuestion() {
		start(this.collection, null);
		save(chapter(getDocument(), "Context"), "Context", null, "Written text");
		UUID template = this.jdbc.queryForObject("SELECT id FROM document_chapter_templates WHERE title = 'Context'", UUID.class);
		this.jdbc.update("DELETE FROM document_chapter_templates WHERE id = ?", template);
		JsonNode context = chapterNamed(getDocument(), "Context");
		assertThat(context.path("templateId").isNull()).isTrue();
		assertThat(context.path("prompt").isNull()).isTrue();
		assertThat(context.path("written").asBoolean()).isTrue();
		JsonNode single = body(call(HttpMethod.GET, chapterPath(context.path("id").asString()), null, this.viewer, null));
		assertThat(single.path("content").asString()).isEqualTo("Written text");
		assertThat(single.path("prompt").isNull()).isTrue();
	}

	@Test
	void aTemplateWithoutAChapterIsOfferedAgainAndLinksTheNewChapter() {
		start(this.collection, null);
		String templateId = chapter(getDocument(), "Context").path("templateId").asString();
		JsonNode doc = body(call(HttpMethod.DELETE, chapterPath(chapterId("Context")), null, this.architect,
				etag(getDocument().path("version").asLong())));
		assertThat(doc.path("availableTemplates")).hasSize(1);
		assertThat(doc.path("availableTemplates").get(0).path("id").asString()).isEqualTo(templateId);
		assertThat(doc.path("availableTemplates").get(0).path("title").asString()).isEqualTo("Context");
		MvcTestResult created = call(HttpMethod.POST, chapters(), json().put("templateId", templateId), this.architect,
				etag(doc.path("version").asLong()));
		assertThat(created).as(() -> content(created)).hasStatus(HttpStatus.CREATED);
		JsonNode again = chapterNamed(body(created), "Context");
		assertThat(again.path("templateId").asString()).isEqualTo(templateId);
		assertThat(again.path("prompt").asString()).isEqualTo("Prompt of Context");
		assertThat(body(created).path("availableTemplates")).isEmpty();
		// a template that is linked already is rejected naming templateId
		MvcTestResult twice = call(HttpMethod.POST, chapters(), json().put("templateId", templateId), this.architect,
				etag(body(created).path("version").asLong()));
		assertThat(twice).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(twice)).containsExactly("templateId");
		MvcTestResult unknown = call(HttpMethod.POST, chapters(), json().put("templateId", UUID.randomUUID().toString()),
				this.architect, etag(body(created).path("version").asLong()));
		assertThat(invalidFields(unknown)).containsExactly("templateId");
	}

	@Test
	void aChapterWithoutATitleAndWithoutATemplateIsRejectedNamingTheTitle() {
		start(this.collection, null);
		MvcTestResult result = call(HttpMethod.POST, chapters(), json(), this.architect, etag(getDocument().path("version").asLong()));
		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(result)).containsExactly("title");
	}

	@Test
	void aTemplateOfAnotherCollectionCannotBeLinked() {
		start(this.collection, null);
		UUID other = collection("Other collection", this.type, "Foreign template");
		String foreign = this.jdbc.queryForObject("SELECT id::text FROM document_chapter_templates WHERE collection_id = ?",
				String.class, other);
		MvcTestResult result = call(HttpMethod.POST, chapters(), json().put("templateId", foreign), this.architect,
				etag(getDocument().path("version").asLong()));
		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(result)).containsExactly("templateId");
	}

	@Test
	void aRenamedOrMovedChapterKeepsItsTemplateLink() {
		start(this.collection, null);
		String templateId = chapter(getDocument(), "Context").path("templateId").asString();
		save(chapter(getDocument(), "Context"), "Renamed", null, "");
		JsonNode doc = body(move("Renamed", chapterId("Introduction"), 0));
		assertThat(chapterNamed(doc, "Renamed").path("templateId").asString()).isEqualTo(templateId);
		assertThat(chapterNamed(doc, "Renamed").path("prompt").asString()).isEqualTo("Prompt of Context");
	}

	// Requirement: Progress

	@Test
	void theProgressCountsTheChaptersWithContentAndIgnoresWhitespace() {
		start(this.collection, null);
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "Text");
		save(chapter(getDocument(), "Constraints"), "Constraints", null, " \n\t ");
		JsonNode doc = getDocument();
		assertThat(doc.path("progress").path("written").asInt()).isOne();
		assertThat(doc.path("progress").path("total").asInt()).isEqualTo(3);
		assertThat(chapterNamed(doc, "Introduction").path("written").asBoolean()).isTrue();
		assertThat(chapterNamed(doc, "Constraints").path("written").asBoolean()).isFalse();
		JsonNode summary = list(this.viewer).path("documents").get(0);
		assertThat(summary.path("progress").path("written").asInt()).isOne();
		assertThat(summary.path("progress").path("total").asInt()).isEqualTo(3);
	}

	// Requirement: Chapter versions

	@Test
	void everySaveThatChangesTheTextWritesAVersionNewestFirst() {
		start(this.collection, null);
		JsonNode chapter = chapter(getDocument(), "Introduction");
		String id = chapter.path("id").asString();
		MvcTestResult first = save(chapter, "Introduction", null, "First text");
		assertThat(first).hasStatus(HttpStatus.OK);
		assertThat(first.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"2\"");
		assertThat(body(first).path("version").asInt()).isEqualTo(2);
		MvcTestResult second = save(body(first), "Introduction", "intro", "Second text");
		assertThat(body(second).path("version").asInt()).isEqualTo(3);
		JsonNode versions = body(call(HttpMethod.GET, chapterPath(id) + "/versions", null, this.viewer, null));
		assertThat(versions.path("items")).hasSize(3);
		assertThat(versions.path("items").get(0).path("version").asInt()).isEqualTo(3);
		assertThat(versions.path("items").get(2).path("version").asInt()).isOne();
		assertThat(versions.path("items").get(0).path("savedBy").path("name").asString()).isNotEmpty();
		assertThat(versions.path("items").get(0).path("written").asBoolean()).isTrue();
		assertThat(versions.path("items").get(2).path("written").asBoolean()).isFalse();
		assertThat(versions.path("items").get(0).has("content")).isFalse();
		assertThat(versions.path("page").path("totalElements").asInt()).isEqualTo(3);
		assertThat(versions.path("nextCursor").isNull()).isTrue();
		JsonNode one = body(call(HttpMethod.GET, chapterPath(id) + "/versions/2", null, this.viewer, null));
		assertThat(one.path("content").asString()).isEqualTo("First text");
		assertThat(one.path("alias").isNull()).isTrue();
		JsonNode three = body(call(HttpMethod.GET, chapterPath(id) + "/versions/3", null, this.viewer, null));
		assertThat(three.path("alias").asString()).isEqualTo("intro");
		assertThat(call(HttpMethod.GET, chapterPath(id) + "/versions/4", null, this.viewer, null)).hasStatus(HttpStatus.NOT_FOUND);
		List<Event> updates = events().stream().filter((event) -> event.type().endsWith("chapter-updated")).toList();
		assertThat(updates).hasSize(2);
		assertThat(updates.get(0).details().path("changedFields")).extracting(JsonNode::asString).containsExactly("content");
		assertThat(updates.get(1).details().path("changedFields")).extracting(JsonNode::asString).containsExactly("alias",
				"content");
		assertThat(updates.get(1).details().path("version").asInt()).isEqualTo(3);
		// the content never reaches the audit trail
		assertThat(updates.get(0).details().toString()).doesNotContain("First text");
	}

	@Test
	void aSaveWithoutAChangeKeepsTheVersionAndAuditsNothing() {
		start(this.collection, null);
		JsonNode chapter = chapter(getDocument(), "Introduction");
		MvcTestResult same = save(chapter, "Introduction", null, "");
		assertThat(same).hasStatus(HttpStatus.OK);
		assertThat(body(same).path("version").asInt()).isOne();
		assertThat(same.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");
		assertThat(count("SELECT count(*) FROM entity_document_chapter_versions")).isEqualTo(3);
		assertThat(events()).hasSize(1);
	}

	@ParameterizedTest
	@CsvSource({ "1, 200", "2, 200", "0, 400", "-1, 400" })
	void theVersionListIsPagedWithAPageSizeFrom1To200(int pageSize, int status) {
		start(this.collection, null);
		String id = chapterId("Introduction");
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "One");
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "Two");
		MvcTestResult result = call(HttpMethod.GET, chapterPath(id) + "/versions?pageSize=" + pageSize, null, this.viewer, null);
		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		if (status == 200) {
			assertThat(body(result).path("items")).hasSize(Math.min(pageSize, 3));
		}
	}

	@ParameterizedTest
	@CsvSource({ "200, 200", "201, 400" })
	void aPageSizeOf200IsAcceptedAnd201Rejected(int pageSize, int status) {
		start(this.collection, null);
		MvcTestResult result = call(HttpMethod.GET, chapterPath(chapterId("Introduction")) + "/versions?pageSize=" + pageSize,
				null, this.viewer, null);
		assertThat(result.getResponse().getStatus()).isEqualTo(status);
	}

	@Test
	void theCursorLeadsToTheNextPageAndIsRejectedForAnotherChapter() {
		start(this.collection, null);
		String id = chapterId("Introduction");
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "One");
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "Two");
		JsonNode first = body(call(HttpMethod.GET, chapterPath(id) + "/versions?pageSize=2", null, this.viewer, null));
		assertThat(first.path("items")).hasSize(2);
		assertThat(first.path("nextCursor").asString()).isNotEmpty();
		JsonNode second = body(call(HttpMethod.GET,
				chapterPath(id) + "/versions?pageSize=2&page=1&cursor=" + first.path("nextCursor").asString(), null, this.viewer,
				null));
		assertThat(second.path("items")).hasSize(1);
		assertThat(second.path("items").get(0).path("version").asInt()).isOne();
		assertThat(second.path("nextCursor").isNull()).isTrue();
		MvcTestResult other = call(HttpMethod.GET, chapterPath(chapterId("Constraints"))
				+ "/versions?pageSize=2&page=1&cursor=" + first.path("nextCursor").asString(), null, this.viewer, null);
		assertThat(other).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(invalidFields(other)).containsExactly("cursor");
	}

	@Test
	void aRestoreWritesANewVersionWithTheOldTextAndIsAudited() {
		start(this.collection, null);
		JsonNode chapter = chapter(getDocument(), "Introduction");
		String id = chapter.path("id").asString();
		save(chapter, "Introduction", null, "Version two");
		save(chapter(getDocument(), "Introduction"), "Introduction", "intro", "Version three");
		MvcTestResult restored = call(HttpMethod.POST, chapterPath(id) + "/restore", json().put("version", 2), this.architect,
				etag(3));
		assertThat(restored).as(() -> content(restored)).hasStatus(HttpStatus.OK);
		assertThat(body(restored).path("version").asInt()).isEqualTo(4);
		assertThat(body(restored).path("content").asString()).isEqualTo("Version two");
		assertThat(body(restored).path("alias").isNull()).isTrue();
		JsonNode four = body(call(HttpMethod.GET, chapterPath(id) + "/versions/4", null, this.viewer, null));
		assertThat(four.path("content").asString()).isEqualTo("Version two");
		Event event = events().get(events().size() - 1);
		assertThat(event.type()).isEqualTo("documentation.chapter-restored");
		assertThat(event.details().path("restoredVersion").asInt()).isEqualTo(2);
		assertThat(event.details().path("version").asInt()).isEqualTo(4);
		MvcTestResult unknown = call(HttpMethod.POST, chapterPath(id) + "/restore", json().put("version", 9), this.architect,
				etag(4));
		assertThat(unknown).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void aRestoreWithAnAliasTakenSinceThenConflicts() {
		start(this.collection, null);
		String id = chapterId("Introduction");
		save(chapter(getDocument(), "Introduction"), "Introduction", "shared", "Text");
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "Text two");
		save(chapter(getDocument(), "Constraints"), "Constraints", "shared", "");
		MvcTestResult result = call(HttpMethod.POST, chapterPath(id) + "/restore", json().put("version", 2), this.architect,
				etag(3));
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(result)).containsExactly("alias");
		assertThat(chapter(getDocument(), "Introduction").path("version").asInt()).isEqualTo(3);
	}

	@ParameterizedTest
	@ValueSource(strings = { "PUT", "DELETE" })
	void aVersionIsImmutable(String method) {
		start(this.collection, null);
		MvcTestResult result = call(HttpMethod.valueOf(method), chapterPath(chapterId("Introduction")) + "/versions/1",
				json(), this.architect, etag(1));
		assertThat(result).hasStatus(HttpStatus.METHOD_NOT_ALLOWED);
		assertThat(result.getResponse().getHeader(HttpHeaders.ALLOW)).isEqualTo("GET");
		assertThat(count("SELECT count(*) FROM entity_document_chapter_versions")).isEqualTo(3);
	}

	// Requirement: Read-only documents

	@ParameterizedTest
	@ValueSource(strings = { "create", "update", "move", "delete", "restore" })
	void everyWriteToADocumentOfAnArchivedCollectionIsRejected(String operation) {
		prepareForWrites();
		archive(this.collection);
		assertReadOnly(operation, "archived");
	}

	@ParameterizedTest
	@ValueSource(strings = { "create", "update", "move", "delete", "restore" })
	void everyWriteToADocumentOfAnUnassignedCollectionIsRejected(String operation) {
		prepareForWrites();
		this.jdbc.update("DELETE FROM document_collection_metatypes WHERE collection_id = ?", this.collection);
		assertReadOnly(operation, "not-assigned");
	}

	@Test
	void archivedWinsWhenBothApplyAndTheDocumentIsWritableAgainAfterUnarchiving() {
		prepareForWrites();
		this.jdbc.update("DELETE FROM document_collection_metatypes WHERE collection_id = ?", this.collection);
		archive(this.collection);
		JsonNode doc = getDocument();
		assertThat(doc.path("readOnly").asBoolean()).isTrue();
		assertThat(doc.path("readOnlyReason").asString()).isEqualTo("archived");
		assertThat(list(this.viewer).path("documents").get(0).path("readOnlyReason").asString()).isEqualTo("archived");
		// reads stay possible and the collection is not offered again
		assertThat(call(HttpMethod.GET, chapterPath(chapterId("Introduction")), null, this.viewer, null)).hasStatus(HttpStatus.OK);
		JsonNode collectionJson = body(call(HttpMethod.GET, COLLECTIONS + "/" + this.collection, null, this.admin, null));
		call(HttpMethod.POST, COLLECTIONS + "/" + this.collection + "/unarchive", null, this.admin,
				etag(collectionJson.path("version").asLong()));
		assertThat(getDocument().path("readOnlyReason").asString()).isEqualTo("not-assigned");
		this.jdbc.update("INSERT INTO document_collection_metatypes VALUES (?, ?)", this.collection, this.type);
		doc = getDocument();
		assertThat(doc.path("readOnly").asBoolean()).isFalse();
		assertThat(doc.path("readOnlyReason").isNull()).isTrue();
		assertThat(save(chapter(doc, "Introduction"), "Introduction", null, "Writable again")).hasStatus(HttpStatus.OK);
	}

	@Test
	void aWriteToAReadOnlyDocumentChangesNothingAndIsNotAudited() {
		prepareForWrites();
		archive(this.collection);
		int events = events().size();
		MvcTestResult result = save(chapter(getDocument(), "Introduction"), "Introduction", null, "Changed");
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(invalidFields(result)).containsExactly("readOnlyReason");
		assertThat(body(call(HttpMethod.GET, chapterPath(chapterId("Introduction")), null, this.viewer, null)).path("content")
			.asString()).isEqualTo("Some content");
		assertThat(events()).hasSize(events);
	}

	// Requirement: Concurrency and audit

	@ParameterizedTest
	@ValueSource(strings = { "create", "update", "move", "delete", "restore" })
	void everyWriteNeedsIfMatchAndAStaleOneIsRejected(String operation) {
		prepareForWrites();
		int events = events().size();
		MvcTestResult missing = write(operation, null);
		assertThat(missing).hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		MvcTestResult stale = write(operation, etag(Long.parseLong(currentIfMatch(operation).replace("\"", "")) + 7));
		assertThat(stale).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(body(stale).path("currentVersion").isNumber()).isTrue();
		MvcTestResult garbage = write(operation, "W/\"1\"");
		assertThat(garbage).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(events()).hasSize(events);
		MvcTestResult ok = write(operation, currentIfMatch(operation));
		assertThat(ok.getResponse().getStatus()).as(() -> content(ok)).isIn(200, 201);
		assertThat(events()).hasSize(events + 1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "create", "update", "move", "delete", "restore" })
	void everyWriteNeedsEntityWrite(String operation) {
		prepareForWrites();
		MvcTestResult result = write(operation, currentIfMatch(operation), this.viewer);
		assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(write(operation, currentIfMatch(operation), this.nobody)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(4);
	}

	@Test
	void structureChangesRaiseTheDocumentVersionAndASaveOnlyTheChapterVersion() {
		start(this.collection, null);
		assertThat(getDocument().path("version").asInt()).isOne();
		JsonNode created = createChapter(null, null, "Fourth", null);
		assertThat(created.path("version").asInt()).isEqualTo(2);
		save(chapter(created, "Fourth"), "Fourth", null, "Text");
		JsonNode afterSave = getDocument();
		assertThat(afterSave.path("version").asInt()).isEqualTo(2);
		assertThat(chapterNamed(afterSave, "Fourth").path("version").asInt()).isEqualTo(2);
		assertThat(chapterNamed(afterSave, "Introduction").path("version").asInt()).isOne();
		assertThat(body(move("Fourth", null, 0)).path("version").asInt()).isEqualTo(3);
		// the chapter version does not change by a move or by structure changes of other chapters
		assertThat(chapterNamed(getDocument(), "Fourth").path("version").asInt()).isEqualTo(2);
		// a stale document version rejects a structure change after a parallel one
		MvcTestResult stale = call(HttpMethod.POST, chapters(), json().put("title", "Late"), this.architect, etag(2));
		assertThat(stale).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(titles(getDocument())).doesNotContain("Late");
	}

	@Test
	void aStaleSaveKeepsTheContentOfTheOtherAuthor() {
		start(this.collection, null);
		JsonNode opened = chapter(getDocument(), "Introduction");
		assertThat(save(opened, "Introduction", null, "Anna's text")).hasStatus(HttpStatus.OK);
		MvcTestResult stale = save(opened, "Introduction", null, "Michael's text");
		assertThat(stale).hasStatus(HttpStatus.PRECONDITION_FAILED);
		assertThat(body(call(HttpMethod.GET, chapterPath(opened.path("id").asString()), null, this.viewer, null)).path("content")
			.asString()).isEqualTo("Anna's text");
	}

	@Test
	void everyAcceptedWriteIsAuditedWithoutContentAndRejectedWritesAreNot() {
		prepareForWrites();
		List<Event> events = events();
		assertThat(events).extracting(Event::type).containsExactly("documentation.document-started",
				"documentation.chapter-created", "documentation.chapter-updated", "documentation.chapter-updated",
				"documentation.chapter-moved", "documentation.chapter-created", "documentation.chapter-deleted",
				"documentation.chapter-restored");
		for (Event event : events) {
			assertThat(event.targetType()).isEqualTo("entity-document");
			assertThat(event.details().path("entityId").asInt()).isEqualTo(this.entity);
			assertThat(event.details().path("collectionId").asString()).isEqualTo(this.collection.toString());
			assertThat(event.details().toString()).doesNotContain("Some content");
			assertThat(event.entityId()).isNull();
		}
		int before = events.size();
		save(chapter(getDocument(), "Introduction"), " ", null, "x");
		call(HttpMethod.POST, chapters(), json().put("title", "Late"), this.architect, etag(99));
		move("Introduction", UUID.randomUUID().toString(), 0);
		assertThat(events()).hasSize(before);
	}

	// Entity states

	@Test
	void aDeletedEntityAnswers404AndItsDocumentationReturnsWithIt() {
		start(this.collection, null);
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "Kept text");
		String chapter = chapterId0("Introduction");
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE id = ?", this.entity);
		for (String path : List.of(documentation(this.entity), document(), document() + "/chapters/" + chapter)) {
			assertThat(call(HttpMethod.GET, path, null, this.viewer, null)).as(path).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(call(HttpMethod.GET, path, null, this.architect, null)).as(path).hasStatus(HttpStatus.NOT_FOUND);
		}
		assertThat(call(HttpMethod.POST, documentation(this.entity), startBody(this.collection, null), this.architect, null))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(call(HttpMethod.POST, chapters(), json().put("title", "x"), this.architect, etag(1)))
			.hasStatus(HttpStatus.NOT_FOUND);
		this.jdbc.update("UPDATE entities SET deleted_at = NULL, deleted_by = NULL WHERE id = ?", this.entity);
		assertThat(chapter(getDocument(), "Introduction").path("written").asBoolean()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "/entities/999999/documentation", "/entities/0/documentation", "/entities/-1/documentation",
			"/entities/x/documentation" })
	void anUnknownEntityAnswers404AndAnInvalidIdAnswers400(String path) {
		MvcTestResult result = call(HttpMethod.GET, path, null, this.viewer, null);
		assertThat(result.getResponse().getStatus()).isEqualTo(path.contains("999999") ? 404 : 400);
	}

	@Test
	void anUnknownDocumentOrChapterAnswers404AndANonUuidAnswers400() {
		assertThat(call(HttpMethod.GET, document(), null, this.viewer, null)).hasStatus(HttpStatus.NOT_FOUND);
		start(this.collection, null);
		assertThat(call(HttpMethod.GET, chapterPath(UUID.randomUUID().toString()), null, this.viewer, null))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(call(HttpMethod.GET, documentation(this.entity) + "/not-a-uuid", null, this.viewer, null))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(call(HttpMethod.GET, document() + "/chapters/not-a-uuid", null, this.viewer, null))
			.hasStatus(HttpStatus.BAD_REQUEST);
	}

	@ParameterizedTest
	@CsvSource({ "de, 200", "en, 200", "fr, 200", "it, 200", "es, 400", "'', 400", "DE, 400" })
	void theLocaleIsOneOfTheFourSupportedOnes(String locale, int status) {
		start(this.collection, null);
		String query = "?locale=" + locale;
		assertThat(call(HttpMethod.GET, documentation(this.entity) + query, null, this.viewer, null).getResponse().getStatus())
			.isEqualTo(status);
		assertThat(call(HttpMethod.GET, document() + query, null, this.viewer, null).getResponse().getStatus()).isEqualTo(status);
	}

	// Count of documented entities (spec metamodel/document-collections, "Delete a collection")

	@Test
	void aCollectionWithoutDocumentationIsDeletedAndOneWithDocumentationIsRejectedNamingTheCount() {
		UUID empty = collection("Empty one", this.type, "One");
		MvcTestResult deleted = call(HttpMethod.DELETE, COLLECTIONS + "/" + empty, null, this.admin, etag(1));
		assertThat(deleted).hasStatus(HttpStatus.NO_CONTENT);
		start(this.collection, null);
		assertThat(documentedCount(this.collection)).isOne();
		MvcTestResult rejected = call(HttpMethod.DELETE, COLLECTIONS + "/" + this.collection, null, this.admin, etag(1));
		assertThat(rejected).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(rejected)).containsExactly("documentedEntityCount");
		assertThat(body(rejected).path("detail").asString()).startsWith("1 entities");
		assertThat(count("SELECT count(*) FROM document_collections WHERE id = ?", this.collection)).isOne();
	}

	@Test
	void aCollectionWhoseOnlyDocumentedEntityIsDeletedIsStillRejectedNamingOne() {
		start(this.collection, null);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE id = ?", this.entity);
		// the list names the count, which includes the deleted entity
		assertThat(documentedCount(this.collection)).isOne();
		MvcTestResult rejected = call(HttpMethod.DELETE, COLLECTIONS + "/" + this.collection, null, this.admin, etag(1));
		assertThat(rejected).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(rejected)).containsExactly("documentedEntityCount");
		assertThat(body(rejected).path("detail").asString()).startsWith("1 entities");
		assertThat(count("SELECT count(*) FROM document_collections WHERE id = ?", this.collection)).isOne();
		// restored with its documentation, the entity is documented as before
		this.jdbc.update("UPDATE entities SET deleted_at = NULL, deleted_by = NULL WHERE id = ?", this.entity);
		assertThat(documentedCount(this.collection)).isOne();
	}

	@Test
	void theOnlyDocumentedEntityBeingDeletedStillCountsAndEachEntityCountsOnce() {
		start(this.collection, null);
		int second = entity(this.type, "Second " + UUID.randomUUID());
		call(HttpMethod.POST, documentation(second), startBody(this.collection, null), this.architect, null);
		assertThat(documentedCount(this.collection)).isEqualTo(2);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE id = ?", second);
		assertThat(documentedCount(this.collection)).isEqualTo(2);
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = created_by WHERE id = ?", this.entity);
		MvcTestResult rejected = call(HttpMethod.DELETE, COLLECTIONS + "/" + this.collection, null, this.admin, etag(1));
		assertThat(rejected).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(body(rejected).path("detail").asString()).startsWith("2 entities");
		this.jdbc.update("UPDATE entities SET deleted_at = NULL, deleted_by = NULL WHERE id IN (?, ?)", second, this.entity);
	}

	// helpers

	/**
	 * A document with the chapters Introduction (version 4 with the content "Some content"), Spare, Constraints and
	 * Context, after one write of every kind.
	 */
	private void prepareForWrites() {
		start(this.collection, null);
		createChapter(null, null, "Spare", null);
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "Some content");
		save(chapter(getDocument(), "Introduction"), "Introduction", null, "Some more content");
		MvcTestResult moved = move("Spare", null, 1);
		assertThat(moved).hasStatus(HttpStatus.OK);
		MvcTestResult created = call(HttpMethod.POST, chapters(), json().put("title", "Temporary"), this.architect,
				etag(getDocument().path("version").asLong()));
		assertThat(created).hasStatus(HttpStatus.CREATED);
		MvcTestResult deleted = call(HttpMethod.DELETE, chapterPath(chapterId("Temporary")), null, this.architect,
				etag(getDocument().path("version").asLong()));
		assertThat(deleted).hasStatus(HttpStatus.OK);
		MvcTestResult restored = call(HttpMethod.POST, chapterPath(chapterId("Introduction")) + "/restore",
				json().put("version", 2), this.architect, etag(chapter(getDocument(), "Introduction").path("version").asLong()));
		assertThat(restored).hasStatus(HttpStatus.OK);
	}

	private void assertReadOnly(String operation, String reason) {
		int events = events().size();
		MvcTestResult result = write(operation, currentIfMatch(operation));
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(result)).isEqualTo("urn:oea:problem:conflict");
		assertThat(invalidFields(result)).containsExactly("readOnlyReason");
		assertThat(getDocument().path("readOnlyReason").asString()).isEqualTo(reason);
		assertThat(events()).hasSize(events);
		assertThat(count("SELECT count(*) FROM entity_document_chapters")).isEqualTo(4);
	}

	private String currentIfMatch(String operation) {
		return switch (operation) {
			case "update", "restore" -> etag(chapter(getDocument(), "Introduction").path("version").asLong());
			default -> etag(getDocument().path("version").asLong());
		};
	}

	private MvcTestResult write(String operation, String ifMatch) {
		return write(operation, ifMatch, this.architect);
	}

	/** One write of the operation on the document prepared by {@link #prepareForWrites()}. */
	private MvcTestResult write(String operation, String ifMatch, TestSession session) {
		JsonNode document = getDocument();
		return switch (operation) {
			case "create" -> call(HttpMethod.POST, chapters(), json().put("title", "Created"), session, ifMatch);
			case "update" -> call(HttpMethod.PUT, chapterPath(chapter(document, "Introduction").path("id").asString()),
					json().put("title", "Introduction").putNull("alias").put("content", "Changed by test"), session, ifMatch);
			case "move" -> call(HttpMethod.POST, chapterPath(chapter(document, "Spare").path("id").asString()) + "/move",
					json().putNull("parentId").put("position", 0), session, ifMatch);
			case "delete" -> call(HttpMethod.DELETE, chapterPath(chapter(document, "Spare").path("id").asString()), null,
					session, ifMatch);
			case "restore" -> call(HttpMethod.POST, chapterPath(chapter(document, "Introduction").path("id").asString())
					+ "/restore", json().put("version", 1), session, ifMatch);
			default -> throw new IllegalArgumentException(operation);
		};
	}

	/** The ID of the deepest chapter of a chain of the given depth under "Introduction"; depth 1 is "Introduction". */
	private String chainTo(int depth) {
		String id = chapterId("Introduction");
		for (int level = 2; level <= depth; level++) {
			JsonNode doc = createChapter(id, null, "Level " + level, null);
			id = chapterNamed(doc, "Level " + level).path("id").asString();
		}
		return id;
	}

	private MvcTestResult move(String title, String parentId, int position) {
		ObjectNode body = json().put("position", position);
		if (parentId == null) {
			body.putNull("parentId");
		}
		else {
			body.put("parentId", parentId);
		}
		return call(HttpMethod.POST, chapterPath(chapterId(title)) + "/move", body, this.architect,
				etag(getDocument().path("version").asLong()));
	}

	private MvcTestResult save(JsonNode chapter, String title, String alias, String content) {
		ObjectNode body = json().put("title", title).put("content", content);
		if (alias == null) {
			body.putNull("alias");
		}
		else {
			body.put("alias", alias);
		}
		return call(HttpMethod.PUT, chapterPath(chapter.path("id").asString()), body, this.architect,
				etag(chapter.path("version").asLong()));
	}

	private JsonNode createChapter(String parentId, Integer position, String title, String templateId) {
		ObjectNode body = json().put("title", title);
		if (parentId != null) {
			body.put("parentId", parentId);
		}
		if (position != null) {
			body.put("position", position);
		}
		if (templateId != null) {
			body.put("templateId", templateId);
		}
		MvcTestResult result = call(HttpMethod.POST, chapters(), body, this.architect, etag(getDocument().path("version").asLong()));
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	private JsonNode start(UUID collectionId, String locale) {
		MvcTestResult result = call(HttpMethod.POST, documentation(this.entity), startBody(collectionId, locale), this.architect,
				null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	private static ObjectNode startBody(UUID collectionId, String locale) {
		ObjectNode body = json().put("collectionId", collectionId.toString());
		if (locale != null) {
			body.put("locale", locale);
		}
		return body;
	}

	private JsonNode list(TestSession session) {
		MvcTestResult result = call(HttpMethod.GET, documentation(this.entity), null, session, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private JsonNode getDocument() {
		MvcTestResult result = call(HttpMethod.GET, document(), null, this.viewer, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private String documentation(int id) {
		return "/entities/" + id + "/documentation";
	}

	private String document() {
		return documentation(this.entity) + "/" + this.collection;
	}

	private String chapters() {
		return document() + "/chapters";
	}

	private String chapterPath(String chapterId) {
		return chapters() + "/" + chapterId;
	}

	private String chapterId(String title) {
		return chapterId0(title);
	}

	private String chapterId0(String title) {
		return chapter(getDocument(), title).path("id").asString();
	}

	private static JsonNode chapter(JsonNode document, String title) {
		return chapterNamed(document, title);
	}

	private static JsonNode chapterNamed(JsonNode document, String title) {
		for (JsonNode chapter : document.path("chapters")) {
			if (title.equals(chapter.path("title").asString())) {
				return chapter;
			}
		}
		throw new AssertionError("no chapter " + title + " in " + titles(document));
	}

	private static List<String> titles(JsonNode document) {
		List<String> titles = new ArrayList<>();
		document.path("chapters").forEach((chapter) -> titles.add(chapter.path("title").asString()));
		return titles;
	}

	private static List<String> names(JsonNode list, String field) {
		List<String> names = new ArrayList<>();
		list.forEach((node) -> names.add(node.path(field).asString()));
		return names;
	}

	private static String etag(long version) {
		return "\"" + version + "\"";
	}

	private static List<String> invalidFields(MvcTestResult result) {
		List<String> fields = new ArrayList<>();
		body(result).path("invalidFields").forEach((field) -> fields.add(field.asString()));
		return fields;
	}

	private long documentedCount(UUID id) {
		return body(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.admin, null)).path("documentedEntityCount").asLong();
	}

	private void archive(UUID id) {
		JsonNode current = body(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.admin, null));
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, this.admin,
				etag(current.path("version").asLong()));
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
	}

	/** An imported Arc42 collection (12 chapter templates, English base texts, German labels). */
	private UUID importedArc42() {
		MvcTestResult result = call(HttpMethod.POST, "/metamodel/document-collection-templates/arc42/import",
				json().put("locale", "en"), this.admin, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return UUID.fromString(body(result).path("id").asString());
	}

	private String englishFirstTitle() {
		return this.jdbc.queryForObject("""
				SELECT title FROM document_chapter_templates t JOIN document_collections c ON c.id = t.collection_id
				WHERE c.name LIKE 'Arc42 Architecture (2)' AND t.position = 0""", String.class);
	}

	private String germanFirstTitle() {
		return this.jdbc.queryForObject("""
				SELECT l.value FROM document_chapter_templates t JOIN document_collections c ON c.id = t.collection_id
				JOIN i18n_entries l ON l.entity_id = t.id AND l.entity_type = 'document_chapter' AND l.locale = 'de'
				    AND l.field = 'title'
				WHERE c.name LIKE 'Arc42 Architecture (2)' AND t.position = 0""", String.class);
	}

	private UUID metatype(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope) VALUES (gen_random_uuid(), ?::uuid, ?, 'organization')
				RETURNING id""", UUID.class, INSTANCE, "edtest " + name);
	}

	private UUID subtype(String name, UUID base) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope, base_metatype_id)
				VALUES (gen_random_uuid(), ?::uuid, ?, 'organization', ?) RETURNING id""", UUID.class, INSTANCE,
				"edtest " + name, base);
	}

	private int entity(UUID metatype, String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, metatype, name);
	}

	/** A collection assigned to the metatype with templates of the given titles, whose prompts are "Prompt of {title}". */
	private UUID collection(String name, UUID metatype, String... titles) {
		ObjectNode write = json().put("name", name).put("description", "");
		write.putArray("metatypeIds").add(metatype.toString());
		var chapters = write.putArray("chapters");
		for (String title : titles) {
			chapters.addObject().put("chapterId", title.toLowerCase().replace(' ', '-')).put("title", title)
				.put("prompt", "Prompt of " + title);
		}
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin, null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return UUID.fromString(body(result).path("id").asString());
	}

	private static ObjectNode json() {
		return JsonMapper.shared().createObjectNode();
	}

	private record Event(String type, String targetType, Integer entityId, JsonNode details) {
	}

	/** The documentation audit events of this test, oldest first. */
	private List<Event> events() {
		return this.jdbc.query("""
				SELECT event_type, target_type, entity_id, details::text FROM audit.events
				WHERE id > ? AND event_type LIKE 'documentation.%' ORDER BY id""",
				(rs, n) -> new Event(rs.getString(1), rs.getString(2), (Integer) rs.getObject(3),
						JsonMapper.shared().readTree(rs.getString(4))),
				this.baseline);
	}

	private MvcTestResult call(HttpMethod method, String path, ObjectNode body, TestSession session, String ifMatch) {
		var request = this.mvc.method(method)
			.uri("/api/v1" + path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken());
		if (ifMatch != null) {
			request = request.header(HttpHeaders.IF_MATCH, ifMatch);
		}
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	private int count(String sql, Object... arguments) {
		return this.jdbc.queryForObject(sql, Integer.class, arguments);
	}

	private static String type(MvcTestResult result) {
		return body(result).path("type").asString();
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static JsonNode body(MvcTestResult result) {
		try {
			return JsonMapper.shared().readTree(content(result));
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-entity-documentation").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
