package io.oea.app.metamodel;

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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/document-collections (change us-070-document-collections; requirements "Document
 * collection definitions", "Chapter templates", "Texts per locale", "Arc42 template", "Delete a
 * collection" and "Archive a collection") on an own database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DocumentCollectionsTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String INSTANCE = PackageImporter.INSTANCE_CONFIGURATION.toString();

	private static final String COLLECTIONS = "/metamodel/document-collections";

	private static final String TEMPLATES = "/metamodel/document-collection-templates";

	/** The number of documented entities per collection; the documentation comes with change 2. */
	private static final Map<UUID, Long> DOCUMENTED = new ConcurrentHashMap<>();

	/** Stubs the count port: the documentation of an entity does not exist yet. */
	@TestConfiguration
	static class Documentation {

		@Bean
		@Primary
		DocumentedEntityCounts documentedEntities() {
			return (collectionId) -> DOCUMENTED.getOrDefault(collectionId, 0L);
		}

	}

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

	/** The last audit event before the test: the audit trail is append-only and not cleaned. */
	private long baseline;

	@BeforeEach
	void instance() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.architect = principals.personWithIdpRole("enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.nobody = principals.personWithoutRole();
		clean();
		this.baseline = this.jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM audit.events", Long.class);
	}

	@AfterEach
	void clean() {
		DOCUMENTED.clear();
		this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'gui-and-import' WHERE id = ?::uuid", INSTANCE);
		this.jdbc.update("DELETE FROM i18n_entries WHERE entity_type IN ('document_collection', 'document_chapter')");
		this.jdbc.update("DELETE FROM document_collections");
		this.jdbc.update("DELETE FROM metatypes WHERE name LIKE 'dctest %'");
	}

	// Requirement: Document collection definitions

	@Test
	void createReadChangeAndDeleteACollection() {
		UUID type = metatype("Application Component");
		ObjectNode write = write("Arc42 Standard");
		write.put("description", "Architecture documentation");
		write.putArray("metatypeIds").add(type.toString());
		chapter(write, "introduction", "Introduction", "What is the goal?");
		chapter(write, "constraints", "Constraints", "");
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		assertThat(result.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");
		JsonNode created = body(result);
		UUID id = id(created);
		assertThat(created.path("version").asInt()).isOne();
		assertThat(created.path("baseLocale").asString()).isEqualTo("en");
		assertThat(created.path("archived").asBoolean()).isFalse();
		assertThat(created.path("documentedEntityCount").asInt()).isZero();
		assertThat(created.path("metatypes").get(0).path("name").asString()).isEqualTo(typeName(type));
		assertThat(chapterIds(created)).containsExactly("introduction", "constraints");
		assertThat(created.path("chapters").get(0).path("prompt").asString()).isEqualTo("What is the goal?");

		// readers with entity:read see it; the collection is offered for the type
		MvcTestResult read = call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.viewer);
		assertThat(read).hasStatus(HttpStatus.OK);
		assertThat(read.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");
		assertThat(names(list("?metatypeId=" + type, this.viewer))).containsExactly("Arc42 Standard");

		// a change raises the version, the same write again keeps it and audits nothing
		write.put("description", "Changed");
		MvcTestResult updated = call(HttpMethod.PUT, COLLECTIONS + "/" + id, write, this.admin, "\"1\"");
		assertThat(updated).as(() -> content(updated)).hasStatus(HttpStatus.OK);
		assertThat(body(updated).path("version").asInt()).isEqualTo(2);
		assertThat(updated.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"2\"");
		MvcTestResult same = call(HttpMethod.PUT, COLLECTIONS + "/" + id, write, this.admin, "\"2\"");
		assertThat(same).as(() -> content(same)).hasStatus(HttpStatus.OK);
		assertThat(body(same).path("version").asInt()).isEqualTo(2);

		MvcTestResult deleted = call(HttpMethod.DELETE, COLLECTIONS + "/" + id, null, this.admin, "\"2\"");
		assertThat(deleted).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.admin)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(count("SELECT count(*) FROM document_chapter_templates")).isZero();
		assertThat(count("SELECT count(*) FROM document_collection_metatypes")).isZero();

		List<JsonNode> changes = changes(id);
		assertThat(changes.stream().map((change) -> change.path("eventType").asString()))
			.containsExactly("metamodel.document-collection-deleted", "metamodel.document-collection-updated",
					"metamodel.document-collection-created");
		assertThat(changes.get(2).path("kind").asString()).isEqualTo("document-collection");
		assertThat(changes.get(2).path("elementName").asString()).isEqualTo("Arc42 Standard");
		JsonNode createdDetails = changes.get(2).path("details");
		assertThat(createdDetails.path("chapterCount").asInt()).isEqualTo(2);
		assertThat(createdDetails.path("metatypeIds").get(0).asString()).isEqualTo(type.toString());
		JsonNode updatedDetails = changes.get(1).path("details");
		assertThat(updatedDetails.path("locale").asString()).isEqualTo("en");
		assertThat(updatedDetails.path("changedFields")).extracting(JsonNode::asString).containsExactly("description");
		assertThat(changes.get(0).path("details").path("name").asString()).isEqualTo("Arc42 Standard");
	}

	@Test
	void theCollectionsAreOrderedByNameIgnoringCase() {
		collection("beta");
		collection("Alpha");
		collection("Gamma");
		assertThat(names(list("", this.viewer))).containsExactly("Alpha", "beta", "Gamma");
	}

	@Test
	void theFilterByMetatypeKeepsTheCollectionsOfTheTypeAndItsBaseTypes() {
		UUID base = metatype("Base");
		UUID sub = subtype("Sub", base);
		UUID subSub = subtype("SubSub", sub);
		UUID other = metatype("Other");
		collectionFor("Of base", base);
		collectionFor("Of sub", sub);
		collectionFor("Of other", other);
		collection("Of none");
		// subtypes are covered by the collection of their base types, not the other way round
		assertThat(names(list("?metatypeId=" + base, this.viewer))).containsExactly("Of base");
		assertThat(names(list("?metatypeId=" + sub, this.viewer))).containsExactly("Of base", "Of sub");
		assertThat(names(list("?metatypeId=" + subSub, this.viewer))).containsExactly("Of base", "Of sub");
		assertThat(names(list("?metatypeId=" + other, this.viewer))).containsExactly("Of other");
		assertThat(names(list("?metatypeId=" + UUID.randomUUID(), this.viewer))).isEmpty();
		assertThat(names(list("", this.viewer))).hasSize(4);
	}

	@ParameterizedTest
	@CsvSource({ "1, 201", "200, 201", "0, 400", "201, 400" })
	void nameLengthAtItsLimits(int length, int status) {
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write("n".repeat(length)), this.admin);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		assertThat(count("SELECT count(*) FROM document_collections")).isEqualTo((status == 201) ? 1 : 0);
	}

	@ParameterizedTest
	@ValueSource(strings = { " ", "     " })
	void blankNameRejected(String name) {
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write(name), this.admin);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(result)).containsExactly("name");
		assertThat(count("SELECT count(*) FROM document_collections")).isZero();
	}

	@ParameterizedTest
	@CsvSource({ "0, 201", "2000, 201", "2001, 400" })
	void descriptionLengthAtItsLimits(int length, int status) {
		ObjectNode write = write("Documented");
		write.put("description", "d".repeat(length));
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 201) {
			assertThat(body(result).path("description").asString()).hasSize(length);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "Arc42 Standard", "arc42 standard", "ARC42 STANDARD", "  aRc42 StAnDaRd " })
	void nameTakenIgnoringCase(String name) {
		collection("Arc42 Standard");
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write(name), this.admin);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(result)).isEqualTo("urn:oea:problem:name-taken");
		assertThat(count("SELECT count(*) FROM document_collections")).isOne();
		assertThat(changesOfKind()).hasSize(1);
	}

	@Test
	void aNameTakenByAnArchivedCollectionIsTaken() {
		UUID id = collection("Arc42 Standard");
		assertThat(call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, this.admin, "\"1\""))
			.hasStatus(HttpStatus.OK);
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write("arc42 standard"), this.admin);
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(result)).isEqualTo("urn:oea:problem:name-taken");
	}

	@Test
	void renamingToTheNameOfAnotherCollectionIsRejected() {
		collection("First");
		UUID second = collection("Second");
		MvcTestResult result = call(HttpMethod.PUT, COLLECTIONS + "/" + second, write("FIRST"), this.admin, "\"1\"");
		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(result)).isEqualTo("urn:oea:problem:name-taken");
		assertThat(names(list("", this.admin))).containsExactly("First", "Second");
		// a case change of the own name is fine
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + second, write("SECOND"), this.admin, "\"1\""))
			.hasStatus(HttpStatus.OK);
	}

	@Test
	void unsupportedLocaleRejected() {
		ObjectNode write = write("Localized");
		write.put("locale", "xx");
		assertThat(call(HttpMethod.POST, COLLECTIONS, write, this.admin)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(call(HttpMethod.GET, COLLECTIONS + "?locale=xx", null, this.admin)).hasStatus(HttpStatus.BAD_REQUEST);
		UUID id = collection("Localized");
		assertThat(call(HttpMethod.GET, COLLECTIONS + "/" + id + "?locale=xx", null, this.admin))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(call(HttpMethod.GET, TEMPLATES + "?locale=xx", null, this.admin)).hasStatus(HttpStatus.BAD_REQUEST);
		for (String locale : List.of("de", "en", "fr", "it")) {
			assertThat(call(HttpMethod.GET, COLLECTIONS + "/" + id + "?locale=" + locale, null, this.admin))
				.hasStatus(HttpStatus.OK);
		}
	}

	@Test
	void aConnectionAnUnknownAndAnExtensionMetatypeAreRejected() {
		UUID connection = this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, is_connection, scope)
				VALUES (gen_random_uuid(), ?::uuid, 'dctest Data Flow', true, 'organization') RETURNING id""", UUID.class,
				INSTANCE);
		UUID extension = extensionMetatype();
		UUID element = metatype("Element");
		for (UUID invalid : List.of(connection, UUID.randomUUID(), extension)) {
			ObjectNode write = write("Invalid " + invalid);
			write.putArray("metatypeIds").add(element.toString()).add(invalid.toString());
			MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
			assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
			assertThat(invalidFields(result)).containsExactly("metatypeIds");
		}
		assertThat(count("SELECT count(*) FROM document_collections")).isZero();
		UUID id = collection("Valid");
		ObjectNode update = write("Valid");
		update.putArray("metatypeIds").add(connection.toString());
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, update, this.admin, "\"1\""))
			.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void numberOfAssignedMetatypesAtTheLimit() {
		List<UUID> types = new ArrayList<>();
		for (int i = 0; i < 201; i++) {
			types.add(this.jdbc.queryForObject("""
					INSERT INTO metatypes (id, config_id, name, scope)
					VALUES (gen_random_uuid(), ?::uuid, ?, 'organization') RETURNING id""", UUID.class, INSTANCE,
					"dctest Type " + i));
		}
		ObjectNode write = write("Many types");
		ArrayNode ids = write.putArray("metatypeIds");
		types.subList(0, 200).forEach((type) -> ids.add(type.toString()));
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		assertThat(body(result).path("metatypes")).hasSize(200);
		UUID id = id(body(result));
		ids.add(types.get(200).toString());
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, write, this.admin, "\"1\""))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(count("SELECT count(*) FROM document_collection_metatypes")).isEqualTo(200);
	}

	@Test
	void numberOfCollectionsAtTheLimitArchivedOnesCounted() {
		for (int i = 1; i <= 48; i++) {
			this.jdbc.update("INSERT INTO document_collections (name, base_locale) VALUES (?, 'en')", "dctest bulk " + i);
		}
		this.jdbc.update("""
				INSERT INTO document_collections (name, base_locale, archived_at, archived_by)
				VALUES ('dctest archived', 'en', now(), (SELECT min(id) FROM persons))""");
		// 49 exist, one of them archived: the 50th is created, the 51st is rejected
		assertThat(call(HttpMethod.POST, COLLECTIONS, write("Fiftieth"), this.admin)).hasStatus(HttpStatus.CREATED);
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write("Fifty-first"), this.admin);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(result)).containsExactly("documentCollections");
		assertThat(count("SELECT count(*) FROM document_collections")).isEqualTo(50);
		// the list holds at most 50 collections, the archived one only on request
		assertThat(list("", this.admin)).hasSize(49);
		assertThat(list("?includeArchived=true", this.admin)).hasSize(50);
		// deleting one makes room again
		UUID last = id(find(list("", this.admin), "Fiftieth"));
		assertThat(call(HttpMethod.DELETE, COLLECTIONS + "/" + last, null, this.admin, "\"1\""))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(call(HttpMethod.POST, COLLECTIONS, write("Fifty-first"), this.admin)).hasStatus(HttpStatus.CREATED);
	}

	// Requirement: Chapter templates

	@ParameterizedTest
	@CsvSource({ "a, 201", "abc-def-1, 201", "60, 201", "61, 400", "Glossary, 400", "a_b, 400", "-a, 400", "a-, 400",
			"a--b, 400", "a b, 400" })
	void chapterIdFormatAndLength(String chapterId, int status) {
		// a number stands for an ID of that many characters
		String id = chapterId.matches("[0-9]+") ? "c".repeat(Integer.parseInt(chapterId)) : chapterId;
		ObjectNode write = write("Chapters");
		chapter(write, id, "Title", "Prompt");
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		assertThat(count("SELECT count(*) FROM document_chapter_templates")).isEqualTo((status == 201) ? 1 : 0);
	}

	@ParameterizedTest
	@CsvSource({ "1, 0, 201", "200, 2000, 201", "0, 0, 400", "201, 0, 400", "1, 2001, 400" })
	void titleAndPromptLengthAtTheirLimits(int titleLength, int promptLength, int status) {
		ObjectNode write = write("Texts");
		chapter(write, "chapter", "t".repeat(titleLength), "p".repeat(promptLength));
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 201) {
			JsonNode chapter = body(result).path("chapters").get(0);
			assertThat(chapter.path("title").asString()).hasSize(titleLength);
			assertThat(chapter.path("prompt").asString()).hasSize(promptLength);
		}
	}

	@Test
	void aBlankTitleIsRejectedNamingTheChapter() {
		ObjectNode write = write("Blank title");
		chapter(write, "first", "First", "");
		chapter(write, "second", "   ", "");
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(result)).containsExactly("chapters/1/title");
	}

	@ParameterizedTest
	@CsvSource({ "100, 201", "101, 400", "0, 201" })
	void numberOfChaptersAtTheLimit(int count, int status) {
		ObjectNode write = write("Many chapters");
		for (int i = 0; i < count; i++) {
			chapter(write, "chapter-" + i, "Chapter " + i, "");
		}
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 201) {
			assertThat(body(result).path("chapters")).hasSize(count);
			assertThat(chapterIds(body(result)).stream().limit(1).toList())
				.isEqualTo((count > 0) ? List.of("chapter-0") : List.of());
		}
	}

	@Test
	void aDuplicateChapterIdNamesTheSecond() {
		ObjectNode write = write("Duplicate");
		chapter(write, "glossary", "Glossary", "");
		chapter(write, "risks", "Risks", "");
		chapter(write, "glossary", "Glossary again", "");
		MvcTestResult result = call(HttpMethod.POST, COLLECTIONS, write, this.admin);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(invalidFields(result)).containsExactly("chapters/2/chapterId");
		assertThat(count("SELECT count(*) FROM document_collections")).isZero();
		assertThat(changesOfKind()).isEmpty();
	}

	@Test
	void theOrderIsKeptAsSentAndATemplateKeepsItsIdentityAcrossAReorder() {
		ObjectNode write = write("Reorder");
		chapter(write, "alpha", "Alpha", "A");
		chapter(write, "beta", "Beta", "B");
		chapter(write, "gamma", "Gamma", "C");
		JsonNode created = created(call(HttpMethod.POST, COLLECTIONS, write, this.admin));
		UUID id = id(created);
		Map<String, String> uuids = chapterUuids(created);
		// a German label on "beta" must survive the reorder
		ObjectNode german = write("Reorder");
		german.put("locale", "de");
		chapter(german, "alpha", "Alpha", "A");
		chapter(german, "beta", "Beta deutsch", "B");
		chapter(german, "gamma", "Gamma", "C");
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, german, this.admin, "\"1\"")).hasStatus(HttpStatus.OK);

		ObjectNode reordered = write("Reorder");
		chapter(reordered, "gamma", "Gamma", "C");
		chapter(reordered, "alpha", "Alpha", "A");
		chapter(reordered, "beta", "Beta", "B");
		MvcTestResult result = call(HttpMethod.PUT, COLLECTIONS + "/" + id, reordered, this.admin, "\"2\"");
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		assertThat(chapterIds(body(result))).containsExactly("gamma", "alpha", "beta");
		assertThat(chapterUuids(body(result))).isEqualTo(uuids);
		JsonNode inGerman = body(call(HttpMethod.GET, COLLECTIONS + "/" + id + "?locale=de", null, this.admin));
		assertThat(chapterIds(inGerman)).containsExactly("gamma", "alpha", "beta");
		assertThat(inGerman.path("chapters").get(2).path("title").asString()).isEqualTo("Beta deutsch");
	}

	@Test
	void aRemovedChapterLosesItsLabelsAndAChangedIdIsANewTemplate() {
		ObjectNode write = write("Changing");
		chapter(write, "alpha", "Alpha", "");
		chapter(write, "beta", "Beta", "");
		JsonNode created = created(call(HttpMethod.POST, COLLECTIONS, write, this.admin));
		UUID id = id(created);
		Map<String, String> uuids = chapterUuids(created);
		ObjectNode german = write("Changing");
		german.put("locale", "de");
		chapter(german, "alpha", "Alpha deutsch", "");
		chapter(german, "beta", "Beta deutsch", "");
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, german, this.admin, "\"1\"")).hasStatus(HttpStatus.OK);
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE entity_type = 'document_chapter'")).isEqualTo(2);

		ObjectNode changed = write("Changing");
		chapter(changed, "alpha", "Alpha", "");
		chapter(changed, "beta-2", "Beta", "");
		JsonNode result = body(call(HttpMethod.PUT, COLLECTIONS + "/" + id, changed, this.admin, "\"2\""));
		assertThat(chapterIds(result)).containsExactly("alpha", "beta-2");
		assertThat(chapterUuids(result).get("alpha")).isEqualTo(uuids.get("alpha"));
		assertThat(chapterUuids(result).get("beta-2")).isNotEqualTo(uuids.get("beta"));
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE entity_type = 'document_chapter'")).isOne();
		assertThat(count("SELECT count(*) FROM document_chapter_templates")).isEqualTo(2);
	}

	// permissions, versions and the lock

	@Test
	void everyWriteNeedsMetamodelWriteAndReadingNeedsEntityRead() {
		UUID id = collection("Protected");
		ObjectNode write = write("Other");
		for (TestSession session : List.of(this.viewer, this.architect, this.nobody)) {
			boolean reader = session != this.nobody;
			assertThat(call(HttpMethod.POST, COLLECTIONS, write, session)).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, write, session, "\"1\"")).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.DELETE, COLLECTIONS + "/" + id, null, session, "\"1\"")).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, session, "\"1\""))
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.POST, COLLECTIONS + "/" + id + "/unarchive", null, session, "\"1\""))
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.GET, TEMPLATES, null, session)).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody("en"), session))
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.GET, COLLECTIONS, null, session))
				.hasStatus(reader ? HttpStatus.OK : HttpStatus.FORBIDDEN);
			assertThat(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, session))
				.hasStatus(reader ? HttpStatus.OK : HttpStatus.FORBIDDEN);
		}
		assertThat(names(list("", this.admin))).containsExactly("Protected");
		assertThat(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.admin).getResponse().getHeader("ETag"))
			.isEqualTo("\"1\"");
		assertThat(changesOfKind()).hasSize(1);
	}

	@Test
	void withoutASessionTheAnswerIs401() {
		assertThat(this.mvc.get().uri("/api/v1" + COLLECTIONS).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(this.mvc.post().uri("/api/v1" + COLLECTIONS).contentType("application/json").content("{}").exchange())
			.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void aMissingAndAStaleVersionAreRejected() {
		UUID id = collection("Versioned");
		ObjectNode write = write("Versioned");
		write.put("description", "changed");
		for (String path : List.of("", "/archive", "/unarchive")) {
			HttpMethod method = path.isEmpty() ? HttpMethod.PUT : HttpMethod.POST;
			ObjectNode body = path.isEmpty() ? write : null;
			assertThat(call(method, COLLECTIONS + "/" + id + path, body, this.admin, null))
				.hasStatus(HttpStatus.PRECONDITION_REQUIRED);
			MvcTestResult stale = call(method, COLLECTIONS + "/" + id + path, body, this.admin, "\"7\"");
			assertThat(stale).hasStatus(HttpStatus.PRECONDITION_FAILED);
			assertThat(type(stale)).isEqualTo("urn:oea:problem:stale-version");
		}
		assertThat(call(HttpMethod.DELETE, COLLECTIONS + "/" + id, null, this.admin, null))
			.hasStatus(HttpStatus.PRECONDITION_REQUIRED);
		assertThat(call(HttpMethod.DELETE, COLLECTIONS + "/" + id, null, this.admin, "\"7\""))
			.hasStatus(HttpStatus.PRECONDITION_FAILED);
		JsonNode unchanged = body(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.admin));
		assertThat(unchanged.path("version").asInt()).isOne();
		assertThat(unchanged.path("description").asString()).isEmpty();
		assertThat(unchanged.path("archived").asBoolean()).isFalse();
		assertThat(changes(id)).hasSize(1);
	}

	@Test
	void everyWriteIsRejectedInImportOnly() {
		UUID id = collection("Locked");
		UUID archived = collection("Locked archived");
		assertThat(call(HttpMethod.POST, COLLECTIONS + "/" + archived + "/archive", null, this.admin, "\"1\""))
			.hasStatus(HttpStatus.OK);
		this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE id = ?::uuid", INSTANCE);
		List<MvcTestResult> results = List.of(call(HttpMethod.POST, COLLECTIONS, write("New"), this.admin),
				call(HttpMethod.PUT, COLLECTIONS + "/" + id, write("Locked changed"), this.admin, "\"1\""),
				call(HttpMethod.DELETE, COLLECTIONS + "/" + id, null, this.admin, "\"1\""),
				call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, this.admin, "\"1\""),
				call(HttpMethod.POST, COLLECTIONS + "/" + archived + "/unarchive", null, this.admin, "\"2\""),
				call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody("en"), this.admin));
		for (MvcTestResult result : results) {
			assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(type(result)).isEqualTo("urn:oea:problem:metamodel-locked");
		}
		// a write in another locale is rejected like every other write
		ObjectNode german = write("Locked");
		german.put("locale", "de");
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, german, this.admin, "\"1\""))
			.hasStatus(HttpStatus.FORBIDDEN);
		// reading stays possible
		assertThat(names(list("?includeArchived=true", this.viewer))).containsExactly("Locked", "Locked archived");
		assertThat(count("SELECT count(*) FROM document_collections")).isEqualTo(2);
	}

	@Test
	void deletingAMetatypeRemovesItsAssignment() {
		UUID kept = metatype("Kept");
		UUID removed = metatype("Removed");
		ObjectNode write = write("Assigned");
		write.putArray("metatypeIds").add(kept.toString()).add(removed.toString());
		UUID id = id(created(call(HttpMethod.POST, COLLECTIONS, write, this.admin)));
		MvcTestResult deleted = call(HttpMethod.DELETE, "/metamodel/metatypes/" + removed, null, this.admin, "\"1\"");
		assertThat(deleted).as(() -> content(deleted)).hasStatus(HttpStatus.NO_CONTENT);
		JsonNode read = body(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.admin));
		assertThat(read.path("metatypes")).extracting((metatype) -> metatype.path("id").asString())
			.containsExactly(kept.toString());
	}

	@Test
	void deletingACollectionRemovesItsLabelsAndTheOrphanSweepKeepsTheOthers() {
		ObjectNode first = write("Doomed");
		chapter(first, "chapter", "Chapter", "");
		UUID doomed = id(created(call(HttpMethod.POST, COLLECTIONS, first, this.admin)));
		ObjectNode second = write("Survivor");
		chapter(second, "chapter", "Chapter", "");
		UUID survivor = id(created(call(HttpMethod.POST, COLLECTIONS, second, this.admin)));
		for (UUID id : List.of(doomed, survivor)) {
			ObjectNode german = write(id.equals(doomed) ? "Doomed" : "Survivor");
			german.put("locale", "de");
			german.put("description", "Beschreibung");
			chapter(german, "chapter", "Kapitel", "Frage");
			assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, german, this.admin, "\"1\"")).hasStatus(HttpStatus.OK);
		}
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE entity_type LIKE 'document_%'")).isEqualTo(6);
		// any delete path of the metamodel sweeps the labels of elements that do not exist
		UUID layer = id(created(call(HttpMethod.POST, "/metamodel/architecture-layers",
				JsonMapper.shared().createObjectNode().put("name", "dctest layer"), this.admin)));
		assertThat(call(HttpMethod.DELETE, "/metamodel/architecture-layers/" + layer, null, this.admin, "\"1\""))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE entity_type LIKE 'document_%'")).isEqualTo(6);
		assertThat(call(HttpMethod.DELETE, COLLECTIONS + "/" + doomed, null, this.admin, "\"2\""))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE entity_type LIKE 'document_%'")).isEqualTo(3);
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE entity_id = ?::uuid", survivor.toString())).isOne();
		JsonNode german = body(call(HttpMethod.GET, COLLECTIONS + "/" + survivor + "?locale=de", null, this.admin));
		assertThat(german.path("description").asString()).isEqualTo("Beschreibung");
		assertThat(german.path("chapters").get(0).path("title").asString()).isEqualTo("Kapitel");
		// a label of a collection that does not exist is removed by the sweep
		this.jdbc.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
				VALUES ('document_collection', gen_random_uuid(), 'de', 'name', 'Orphan', 'organization')""");
		UUID layer2 = id(created(call(HttpMethod.POST, "/metamodel/architecture-layers",
				JsonMapper.shared().createObjectNode().put("name", "dctest layer 2"), this.admin)));
		call(HttpMethod.DELETE, "/metamodel/architecture-layers/" + layer2, null, this.admin, "\"1\"");
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE value = 'Orphan'")).isZero();
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE entity_type LIKE 'document_%'")).isEqualTo(3);
	}

	// Requirement: Delete a collection

	@ParameterizedTest
	@CsvSource({ "0, 204", "1, 422", "3, 422" })
	void deletingWithAndWithoutDocumentation(long documented, int status) {
		UUID id = collection("Documented");
		DOCUMENTED.put(id, documented);
		MvcTestResult result = call(HttpMethod.DELETE, COLLECTIONS + "/" + id, null, this.admin, "\"1\"");
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(invalidFields(result)).containsExactly("documentedEntityCount");
			assertThat(body(result).path("detail").asString()).contains(Long.toString(documented));
			assertThat(count("SELECT count(*) FROM document_collections")).isOne();
			assertThat(changes(id).stream().map((change) -> change.path("eventType").asString()))
				.containsExactly("metamodel.document-collection-created");
			// the collection names the number in every read, and can be archived instead
			assertThat(body(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.viewer))
				.path("documentedEntityCount").asLong()).isEqualTo(documented);
			MvcTestResult archived = call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, this.admin, "\"1\"");
			assertThat(archived).hasStatus(HttpStatus.OK);
			assertThat(body(archived).path("documentedEntityCount").asLong()).isEqualTo(documented);
			assertThat(changes(id).get(0).path("details").path("documentedEntityCount").asLong()).isEqualTo(documented);
			assertThat(call(HttpMethod.DELETE, COLLECTIONS + "/" + id, null, this.admin, "\"2\""))
				.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		}
		else {
			assertThat(count("SELECT count(*) FROM document_collections")).isZero();
		}
	}

	// Requirement: Archive a collection

	@Test
	void archiveAndUnarchiveRaiseTheVersionAndAreAudited() {
		UUID type = metatype("Archivable");
		UUID id = collectionFor("Archivable", type);
		MvcTestResult archived = call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, this.admin, "\"1\"");
		assertThat(archived).as(() -> content(archived)).hasStatus(HttpStatus.OK);
		assertThat(archived.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"2\"");
		assertThat(body(archived).path("archived").asBoolean()).isTrue();
		assertThat(body(archived).path("archivedAt").isNull()).isFalse();
		assertThat(body(archived).path("version").asInt()).isEqualTo(2);
		// not listed without includeArchived, not offered for the type even with it
		assertThat(list("", this.viewer)).isEmpty();
		assertThat(names(list("?includeArchived=true", this.viewer))).containsExactly("Archivable");
		assertThat(list("?metatypeId=" + type, this.viewer)).isEmpty();
		assertThat(list("?includeArchived=true&metatypeId=" + type, this.viewer)).isEmpty();
		assertThat(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.viewer)).hasStatus(HttpStatus.OK);

		MvcTestResult unarchived = call(HttpMethod.POST, COLLECTIONS + "/" + id + "/unarchive", null, this.admin, "\"2\"");
		assertThat(unarchived).as(() -> content(unarchived)).hasStatus(HttpStatus.OK);
		assertThat(body(unarchived).path("archived").asBoolean()).isFalse();
		assertThat(body(unarchived).path("archivedAt").isNull()).isTrue();
		assertThat(body(unarchived).path("version").asInt()).isEqualTo(3);
		assertThat(names(list("?metatypeId=" + type, this.viewer))).containsExactly("Archivable");
		assertThat(changes(id).stream().map((change) -> change.path("eventType").asString()))
			.containsExactly("metamodel.document-collection-unarchived", "metamodel.document-collection-archived",
					"metamodel.document-collection-created");
	}

	@Test
	void anArchivedCollectionIsReadOnlyAndAConflictingArchiveIsRejected() {
		UUID id = collection("Frozen");
		assertThat(call(HttpMethod.POST, COLLECTIONS + "/" + id + "/unarchive", null, this.admin, "\"1\""))
			.hasStatus(HttpStatus.CONFLICT);
		assertThat(call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, this.admin, "\"1\""))
			.hasStatus(HttpStatus.OK);
		MvcTestResult again = call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, this.admin, "\"2\"");
		assertThat(again).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(again)).isEqualTo("urn:oea:problem:conflict");
		ObjectNode write = write("Frozen");
		write.put("description", "changed");
		MvcTestResult put = call(HttpMethod.PUT, COLLECTIONS + "/" + id, write, this.admin, "\"2\"");
		assertThat(put).hasStatus(HttpStatus.CONFLICT);
		assertThat(type(put)).isEqualTo("urn:oea:problem:conflict");
		JsonNode read = body(call(HttpMethod.GET, COLLECTIONS + "/" + id, null, this.admin));
		assertThat(read.path("version").asInt()).isEqualTo(2);
		assertThat(read.path("description").asString()).isEmpty();
		assertThat(changes(id)).hasSize(2);
	}

	@Test
	void anArchivedCollectionWithoutDocumentationCanBeDeleted() {
		UUID id = collection("Archived and empty");
		assertThat(call(HttpMethod.POST, COLLECTIONS + "/" + id + "/archive", null, this.admin, "\"1\""))
			.hasStatus(HttpStatus.OK);
		assertThat(call(HttpMethod.DELETE, COLLECTIONS + "/" + id, null, this.admin, "\"2\""))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(count("SELECT count(*) FROM document_collections")).isZero();
	}

	// Requirement: Texts per locale

	@Test
	void aWriteInAnotherLocaleStoresLabelsAndTheBaseTextsStay() {
		ObjectNode write = write("Arc42 Standard");
		write.put("description", "Architecture");
		chapter(write, "constraints", "Constraints", "Which limits apply?");
		UUID id = id(created(call(HttpMethod.POST, COLLECTIONS, write, this.admin)));
		ObjectNode german = write("Arc42 Standard Deutsch");
		german.put("locale", "de");
		german.put("description", "Architektur");
		chapter(german, "constraints", "Randbedingungen", "Welche Grenzen gelten?");
		MvcTestResult result = call(HttpMethod.PUT, COLLECTIONS + "/" + id, german, this.admin, "\"1\"");
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		// the answer is in the locale of the write, the version is 2
		assertThat(body(result).path("name").asString()).isEqualTo("Arc42 Standard Deutsch");
		assertThat(body(result).path("version").asInt()).isEqualTo(2);
		assertThat(body(result).path("baseLocale").asString()).isEqualTo("en");
		// the columns hold the English texts
		assertThat(this.jdbc.queryForObject("SELECT name FROM document_collections WHERE id = ?", String.class, id))
			.isEqualTo("Arc42 Standard");
		assertThat(this.jdbc.queryForObject("SELECT title FROM document_chapter_templates WHERE collection_id = ?",
				String.class, id))
			.isEqualTo("Constraints");
		// a read without locale and in English shows the base texts, in German the labels
		for (String path : List.of("", "?locale=en", "?locale=fr")) {
			JsonNode read = body(call(HttpMethod.GET, COLLECTIONS + "/" + id + path, null, this.admin));
			assertThat(read.path("name").asString()).isEqualTo("Arc42 Standard");
			assertThat(read.path("description").asString()).isEqualTo("Architecture");
			assertThat(read.path("chapters").get(0).path("title").asString()).isEqualTo("Constraints");
		}
		JsonNode inGerman = body(call(HttpMethod.GET, COLLECTIONS + "/" + id + "?locale=de", null, this.admin));
		assertThat(inGerman.path("name").asString()).isEqualTo("Arc42 Standard Deutsch");
		assertThat(inGerman.path("description").asString()).isEqualTo("Architektur");
		assertThat(inGerman.path("chapters").get(0).path("title").asString()).isEqualTo("Randbedingungen");
		assertThat(inGerman.path("chapters").get(0).path("prompt").asString()).isEqualTo("Welche Grenzen gelten?");
		assertThat(names(list("?locale=de", this.viewer))).containsExactly("Arc42 Standard Deutsch");
		assertThat(changes(id).get(0).path("details").path("locale").asString()).isEqualTo("de");
		// the same write again changes nothing
		MvcTestResult same = call(HttpMethod.PUT, COLLECTIONS + "/" + id, german, this.admin, "\"2\"");
		assertThat(body(same).path("version").asInt()).isEqualTo(2);
		assertThat(changes(id)).hasSize(2);
		// a French reader has no labels and sees the base texts
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE locale = 'fr'")).isZero();
	}

	@Test
	void aTextEqualToTheBaseTextOrAnEmptyOneRemovesTheLabel() {
		ObjectNode write = write("Base name");
		write.put("description", "Base description");
		chapter(write, "chapter", "Base title", "Base prompt");
		UUID id = id(created(call(HttpMethod.POST, COLLECTIONS, write, this.admin)));
		ObjectNode german = write("Deutscher Name");
		german.put("locale", "de");
		german.put("description", "Deutsche Beschreibung");
		chapter(german, "chapter", "Deutscher Titel", "Deutsche Frage");
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, german, this.admin, "\"1\"")).hasStatus(HttpStatus.OK);
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE locale = 'de'")).isEqualTo(4);
		// the name and the title equal the base texts, the description and the prompt are empty
		ObjectNode reset = write("Base name");
		reset.put("locale", "de");
		reset.put("description", "");
		chapter(reset, "chapter", "Base title", "");
		MvcTestResult result = call(HttpMethod.PUT, COLLECTIONS + "/" + id, reset, this.admin, "\"2\"");
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		assertThat(count("SELECT count(*) FROM i18n_entries WHERE locale = 'de'")).isZero();
		JsonNode inGerman = body(call(HttpMethod.GET, COLLECTIONS + "/" + id + "?locale=de", null, this.admin));
		assertThat(inGerman.path("name").asString()).isEqualTo("Base name");
		assertThat(inGerman.path("description").asString()).isEqualTo("Base description");
		assertThat(inGerman.path("chapters").get(0).path("title").asString()).isEqualTo("Base title");
		assertThat(inGerman.path("chapters").get(0).path("prompt").asString()).isEqualTo("Base prompt");
	}

	@Test
	void aWriteInAnotherLocaleDoesNotCheckTheNameAgainstTheBaseNamesButBlankIsRejected() {
		collection("Taken");
		UUID id = collection("Other");
		ObjectNode german = write("Taken");
		german.put("locale", "de");
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, german, this.admin, "\"1\"")).hasStatus(HttpStatus.OK);
		ObjectNode blank = write("  ");
		blank.put("locale", "de");
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, blank, this.admin, "\"2\""))
			.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
	}

	@Test
	void aGermanCollectionKeepsGermanBaseTexts() {
		ObjectNode write = write("Deutsche Sammlung");
		write.put("locale", "de");
		chapter(write, "kapitel", "Kapitel", "");
		JsonNode created = created(call(HttpMethod.POST, COLLECTIONS, write, this.admin));
		assertThat(created.path("baseLocale").asString()).isEqualTo("de");
		ObjectNode english = write("German collection");
		english.put("locale", "en");
		chapter(english, "kapitel", "Chapter", "");
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id(created), english, this.admin, "\"1\""))
			.hasStatus(HttpStatus.OK);
		assertThat(body(call(HttpMethod.GET, COLLECTIONS + "/" + id(created), null, this.admin)).path("name").asString())
			.isEqualTo("Deutsche Sammlung");
		assertThat(body(call(HttpMethod.GET, COLLECTIONS + "/" + id(created) + "?locale=en", null, this.admin))
			.path("name").asString()).isEqualTo("German collection");
	}

	// Requirement: Arc42 template

	@Test
	void theShippedTemplatesAreListedInTheLocale() {
		JsonNode english = body(call(HttpMethod.GET, TEMPLATES, null, this.admin));
		assertThat(english).hasSize(1);
		assertThat(english.get(0).path("id").asString()).isEqualTo("arc42");
		assertThat(english.get(0).path("name").asString()).isEqualTo("Arc42 Architecture");
		assertThat(english.get(0).path("chapterCount").asInt()).isEqualTo(12);
		JsonNode german = body(call(HttpMethod.GET, TEMPLATES + "?locale=de", null, this.admin));
		assertThat(german.get(0).path("name").asString()).isEqualTo("Arc42 Architektur");
	}

	@Test
	void importArc42InEnglishAndReadItInBothLocales() {
		MvcTestResult result = call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody("en"), this.admin);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		assertThat(result.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");
		JsonNode created = body(result);
		UUID id = id(created);
		assertThat(created.path("name").asString()).isEqualTo("Arc42 Architecture");
		assertThat(created.path("baseLocale").asString()).isEqualTo("en");
		assertThat(created.path("description").asString()).contains("arc42").contains("arc42.org");
		assertThat(created.path("metatypes")).isEmpty();
		assertThat(chapterIds(created)).containsExactly("context-goals", "constraints", "system-context",
				"solution-strategy", "building-blocks", "runtime-view", "deployment-view", "crosscutting-concepts",
				"architecture-decisions", "quality-requirements", "risks", "glossary");
		assertThat(created.path("chapters").get(0).path("title").asString()).isEqualTo("Introduction and Goals");
		assertThat(created.path("chapters").get(11).path("title").asString()).isEqualTo("Glossary");
		JsonNode inGerman = body(call(HttpMethod.GET, COLLECTIONS + "/" + id + "?locale=de", null, this.admin));
		assertThat(inGerman.path("name").asString()).isEqualTo("Arc42 Architektur");
		assertThat(inGerman.path("description").asString()).contains("arc42.org");
		assertThat(inGerman.path("chapters").get(0).path("title").asString()).isEqualTo("Einführung und Ziele");
		assertThat(inGerman.path("chapters").get(11).path("title").asString()).isEqualTo("Glossar");
		for (JsonNode chapter : created.path("chapters")) {
			assertThat(chapter.path("prompt").asString().length()).isBetween(1, 2000);
		}
		for (JsonNode chapter : inGerman.path("chapters")) {
			assertThat(chapter.path("prompt").asString().length()).isBetween(1, 2000);
		}
		// the copy is editable
		ObjectNode write = write("Arc42 Architecture");
		write.put("description", "Our own");
		chapter(write, "context-goals", "Introduction and Goals", "");
		assertThat(call(HttpMethod.PUT, COLLECTIONS + "/" + id, write, this.admin, "\"1\"")).hasStatus(HttpStatus.OK);
		// the audit names the template
		JsonNode event = changes(id).get(0);
		assertThat(event.path("eventType").asString()).isEqualTo("metamodel.document-collection-updated");
		JsonNode importEvent = changes(id).get(1);
		assertThat(importEvent.path("eventType").asString()).isEqualTo("metamodel.document-collection-created");
		assertThat(importEvent.path("details").path("cause").asString()).isEqualTo("template-import");
		assertThat(importEvent.path("details").path("templateId").asString()).isEqualTo("arc42");
		assertThat(importEvent.path("details").path("chapterCount").asInt()).isEqualTo(12);
	}

	@Test
	void importArc42InGermanMakesGermanTheBaseLocale() {
		JsonNode created = created(call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody("de"), this.admin));
		assertThat(created.path("baseLocale").asString()).isEqualTo("de");
		assertThat(created.path("name").asString()).isEqualTo("Arc42 Architektur");
		assertThat(created.path("chapters").get(0).path("title").asString()).isEqualTo("Einführung und Ziele");
		JsonNode inEnglish = body(call(HttpMethod.GET, COLLECTIONS + "/" + id(created) + "?locale=en", null, this.admin));
		assertThat(inEnglish.path("name").asString()).isEqualTo("Arc42 Architecture");
		assertThat(inEnglish.path("chapters").get(0).path("title").asString()).isEqualTo("Introduction and Goals");
		// another locale than en and de imports the English texts
		JsonNode french = created(call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody("fr"), this.admin));
		assertThat(french.path("baseLocale").asString()).isEqualTo("en");
		assertThat(french.path("name").asString()).isEqualTo("Arc42 Architecture");
	}

	@Test
	void aSecondAndAThirdImportAreNumbered() {
		assertThat(importedName("en")).isEqualTo("Arc42 Architecture");
		assertThat(importedName("en")).isEqualTo("Arc42 Architecture (2)");
		assertThat(importedName("en")).isEqualTo("Arc42 Architecture (3)");
		// the numbering fills a gap that a deletion left
		UUID second = id(find(list("", this.admin), "Arc42 Architecture (2)"));
		assertThat(call(HttpMethod.DELETE, COLLECTIONS + "/" + second, null, this.admin, "\"1\""))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(importedName("en")).isEqualTo("Arc42 Architecture (2)");
		// the labels of the other locale carry the number too
		JsonNode third = find(list("?locale=de", this.admin), "Arc42 Architektur (3)");
		assertThat(third.path("name").asString()).isEqualTo("Arc42 Architektur (3)");
	}

	@Test
	void importAsTheFiftyFirstCollectionIsRejected() {
		for (int i = 1; i <= 49; i++) {
			this.jdbc.update("INSERT INTO document_collections (name, base_locale) VALUES (?, 'en')", "dctest bulk " + i);
		}
		assertThat(call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody("en"), this.admin))
			.hasStatus(HttpStatus.CREATED);
		MvcTestResult result = call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody("en"), this.admin);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(count("SELECT count(*) FROM document_collections")).isEqualTo(50);
	}

	@Test
	void anUnknownTemplateAndAnUnsupportedLocaleAreRejected() {
		assertThat(call(HttpMethod.POST, TEMPLATES + "/iso-25010/import", importBody("en"), this.admin))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody("xx"), this.admin))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(call(HttpMethod.POST, TEMPLATES + "/arc42/import", JsonMapper.shared().createObjectNode(), this.admin))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(count("SELECT count(*) FROM document_collections")).isZero();
		assertThat(changesOfKind()).isEmpty();
	}

	// helpers

	private String importedName(String locale) {
		return body(call(HttpMethod.POST, TEMPLATES + "/arc42/import", importBody(locale), this.admin)).path("name")
			.asString();
	}

	private static ObjectNode importBody(String locale) {
		return JsonMapper.shared().createObjectNode().put("locale", locale);
	}

	private UUID collection(String name) {
		return id(created(call(HttpMethod.POST, COLLECTIONS, write(name), this.admin)));
	}

	private UUID collectionFor(String name, UUID metatype) {
		ObjectNode write = write(name);
		write.putArray("metatypeIds").add(metatype.toString());
		return id(created(call(HttpMethod.POST, COLLECTIONS, write, this.admin)));
	}

	private UUID metatype(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope) VALUES (gen_random_uuid(), ?::uuid, ?, 'organization')
				RETURNING id""", UUID.class, INSTANCE, "dctest " + name);
	}

	private UUID subtype(String name, UUID base) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope, base_metatype_id)
				VALUES (gen_random_uuid(), ?::uuid, ?, 'organization', ?) RETURNING id""", UUID.class, INSTANCE,
				"dctest " + name, base);
	}

	private String typeName(UUID id) {
		return this.jdbc.queryForObject("SELECT name FROM metatypes WHERE id = ?", String.class, id);
	}

	/** An element metatype of a solution extension. */
	private UUID extensionMetatype() {
		UUID solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by)
				SELECT gen_random_uuid(), ?, id, id FROM persons ORDER BY id LIMIT 1 RETURNING id""", UUID.class,
				"dctest solution " + UUID.randomUUID());
		UUID config = id(created(call(HttpMethod.POST, "/metamodel/configurations", JsonMapper.shared().createObjectNode()
			.put("solutionId", solution.toString()).put("name", "dctest extension " + UUID.randomUUID()), this.architect)));
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope) VALUES (gen_random_uuid(), ?, 'dctest Extension type',
				'organization') RETURNING id""", UUID.class, config);
	}

	private static ObjectNode write(String name) {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name).put("description", "");
		body.putArray("metatypeIds");
		body.putArray("chapters");
		return body;
	}

	private static void chapter(ObjectNode write, String chapterId, String title, String prompt) {
		((ArrayNode) write.get("chapters")).addObject()
			.put("chapterId", chapterId)
			.put("title", title)
			.put("prompt", prompt);
	}

	private JsonNode list(String query, TestSession session) {
		MvcTestResult result = call(HttpMethod.GET, COLLECTIONS + query, null, session);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private static List<String> names(JsonNode list) {
		List<String> names = new ArrayList<>();
		list.forEach((collection) -> names.add(collection.path("name").asString()));
		return names;
	}

	private static JsonNode find(JsonNode list, String name) {
		for (JsonNode node : list) {
			if (name.equals(node.path("name").asString())) {
				return node;
			}
		}
		throw new AssertionError("no collection " + name);
	}

	private static List<String> chapterIds(JsonNode collection) {
		List<String> ids = new ArrayList<>();
		collection.path("chapters").forEach((chapter) -> ids.add(chapter.path("chapterId").asString()));
		return ids;
	}

	private static Map<String, String> chapterUuids(JsonNode collection) {
		Map<String, String> ids = new java.util.LinkedHashMap<>();
		collection.path("chapters")
			.forEach((chapter) -> ids.put(chapter.path("chapterId").asString(), chapter.path("id").asString()));
		return ids;
	}

	private static List<String> invalidFields(MvcTestResult result) {
		List<String> fields = new ArrayList<>();
		body(result).path("invalidFields").forEach((field) -> fields.add(field.asString()));
		return fields;
	}

	/** The changes of kind document-collection that name the collection, newest first. */
	private List<JsonNode> changes(UUID id) {
		return changesOfKind().stream().filter((item) -> id.toString().equals(item.path("targetId").asString())).toList();
	}

	private List<JsonNode> changesOfKind() {
		List<JsonNode> items = new ArrayList<>();
		body(call(HttpMethod.GET, "/metamodel/changes?kind=document-collection", null, this.admin)).path("items")
			.forEach((item) -> {
				if (item.path("id").asLong() > this.baseline) {
					items.add(item);
				}
			});
		return items;
	}

	private MvcTestResult call(HttpMethod method, String path, ObjectNode body, TestSession session) {
		return call(method, path, body, session, null);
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

	private static JsonNode created(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return body(result);
	}

	private static UUID id(JsonNode node) {
		return UUID.fromString(node.path("id").asString());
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
			return Files.createTempDirectory("oea-document-collections").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
