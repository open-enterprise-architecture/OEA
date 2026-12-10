package io.oea.app.documentation;

import static io.oea.app.documentation.SolutionDocumentationSupport.body;
import static io.oea.app.documentation.SolutionDocumentationSupport.content;
import static io.oea.app.documentation.SolutionDocumentationSupport.json;
import static io.oea.app.documentation.SolutionDocumentationSupport.named;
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
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec portal/portal-entity-documentation (change us-071-portal-entity-documentation; requirements "Documentation in
 * the portal" and "Mentions and rendering in the portal"): the documents, chapters and names for readers of the web
 * portal, on an own database. The diagram view is tested in PortalEntityDiagramTests, the rendering operations in
 * DiagramRenderingTests.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PortalEntityDocumentationTests {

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

	private TestSession petra;

	@BeforeEach
	void fixture() {
		this.s = new SolutionDocumentationSupport(this.mvc, this.jdbc, this.sessions, this.accounts);
		this.s.fixture();
		this.petra = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRole("portal-reader");
	}

	@AfterEach
	void clean() {
		this.s.clean();
	}

	// Requirement: Documentation in the portal

	@Test
	void aPortalReaderReadsTheDocumentListTheDocumentAndTheChapterWithoutOfferedCollectionsAndTemplates() {
		UUID other = this.s.collection("Offered Second", this.s.type, "One");
		this.s.repositoryStart(this.s.entity, this.s.collection);
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", "intro", "# Hello\n\nThe text");
		// the work area offers the second collection, the portal does not
		assertThat(this.s.call(HttpMethod.GET, work(), null, this.s.viewer, null)).hasStatus(HttpStatus.OK);
		assertThat(body(this.s.call(HttpMethod.GET, work(), null, this.s.viewer, null)).path("offered")).hasSize(1);
		JsonNode list = ok(get(portal()));
		assertThat(list.path("entityId").asInt()).isEqualTo(this.s.entity);
		assertThat(list.path("documents")).hasSize(1);
		assertThat(list.path("documents").get(0).path("collectionName").asString()).isEqualTo("Arc42 Architecture");
		assertThat(list.path("documents").get(0).path("progress").path("written").asInt()).isEqualTo(1);
		assertThat(list.path("offered")).isEmpty();
		assertThat(other).isNotNull();

		MvcTestResult read = get(portal() + "/" + this.s.collection);
		assertThat(read).as(() -> content(read)).hasStatus(HttpStatus.OK);
		assertThat(read.getResponse().getHeader("ETag")).isNull();
		JsonNode document = body(read);
		assertThat(document.path("chapters").valueStream().map((c) -> c.path("title").asString()).toList())
			.containsExactly("Introduction", "Constraints", "Context");
		assertThat(document.path("availableTemplates")).isEmpty();
		assertThat(document.path("revisedIn")).isEmpty();

		String chapterId = named(document, "Introduction").path("id").asString();
		MvcTestResult chapter = get(portal() + "/" + this.s.collection + "/chapters/" + chapterId);
		assertThat(chapter).as(() -> content(chapter)).hasStatus(HttpStatus.OK);
		assertThat(chapter.getResponse().getHeader("ETag")).isNull();
		assertThat(body(chapter).path("content").asString()).isEqualTo("# Hello\n\nThe text");
		assertThat(body(chapter).path("alias").asString()).isEqualTo("intro");
	}

	@Test
	void theDocumentsOfAnEntityWithoutDocumentsAreAnEmptyList() {
		JsonNode list = ok(get(portal()));
		assertThat(list.path("documents")).isEmpty();
		assertThat(list.path("offered")).isEmpty();
	}

	@Test
	void anActiveSolutionThatRevisesTheDocumentIsNotNamedAndTheRepositoryChaptersAreShown() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		this.s.repositorySaveOk(this.s.entity, this.s.collection, "Introduction", null, "Repository text");
		JsonNode revision = this.s.start(this.s.solution, this.s.entity, this.s.collection);
		assertThat(revision.path("id").asString()).isNotBlank();
		assertThat(this.s.repositoryDocument(this.s.entity, this.s.collection).path("revisedIn")).hasSize(1);
		MvcTestResult result = get(portal() + "/" + this.s.collection);
		assertThat(body(result).path("revisedIn")).isEmpty();
		assertThat(content(result)).doesNotContain("CRM Renewal");
		String chapterId = named(body(result), "Introduction").path("id").asString();
		assertThat(body(get(portal() + "/" + this.s.collection + "/chapters/" + chapterId)).path("content").asString())
			.isEqualTo("Repository text");
	}

	@Test
	void anUnknownDocumentAChapterOfAnotherDocumentAndAnUnknownChapterAreNotFound() {
		UUID second = this.s.collection("Second", this.s.type, "Only");
		this.s.repositoryStart(this.s.entity, this.s.collection);
		int other = this.s.entity(this.s.type, "Other " + UUID.randomUUID());
		this.s.repositoryStart(other, this.s.collection);
		String chapterId = named(this.s.repositoryDocument(this.s.entity, this.s.collection), "Introduction").path("id")
			.asString();
		String foreign = named(this.s.repositoryDocument(other, this.s.collection), "Introduction").path("id").asString();
		assertThat(second).isNotNull();
		// no document of the entity in the collection
		assertThat(get(portal() + "/" + second)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get(portal() + "/" + UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get(portal() + "/" + second + "/chapters/" + chapterId)).hasStatus(HttpStatus.NOT_FOUND);
		// the chapter of the document of another entity and a chapter that does not exist
		assertThat(get(portal() + "/" + this.s.collection + "/chapters/" + foreign)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get(portal() + "/" + this.s.collection + "/chapters/" + UUID.randomUUID()))
			.hasStatus(HttpStatus.NOT_FOUND);
		// the read of the right chapter still answers
		assertThat(get(portal() + "/" + this.s.collection + "/chapters/" + chapterId)).hasStatus(HttpStatus.OK);
	}

	@Test
	void aDeletedOrUnknownEntityIsNotFoundForEveryoneAlsoForTheHolderOfRestore() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		String chapterId = named(this.s.repositoryDocument(this.s.entity, this.s.collection), "Introduction").path("id")
			.asString();
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				this.s.entity);
		for (TestSession session : List.of(this.petra, this.s.anna)) {
			assertThat(this.s.call(HttpMethod.GET, portal(), null, session, null)).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(this.s.call(HttpMethod.GET, portal() + "/" + this.s.collection, null, session, null))
				.hasStatus(HttpStatus.NOT_FOUND);
			assertThat(this.s.call(HttpMethod.GET,
					portal() + "/" + this.s.collection + "/chapters/" + chapterId, null, session, null))
				.hasStatus(HttpStatus.NOT_FOUND);
		}
		assertThat(get("/portal/entities/2000000000/documentation")).hasStatus(HttpStatus.NOT_FOUND);
	}

	/** entity ID, expected status: 0 is below the range, 1 is the first valid ID (a documentation read answers 200 or 404). */
	@ParameterizedTest
	@CsvSource({ "0, 400", "-1, 400" })
	void anEntityIdBelowOneIsRejected(String id, int status) {
		assertThat(get("/portal/entities/" + id + "/documentation").getResponse().getStatus()).isEqualTo(status);
		assertThat(get("/portal/entities/" + id + "/documentation/" + this.s.collection).getResponse().getStatus())
			.isEqualTo(status);
	}

	@Test
	void theEntityIdOneIsAnswered() {
		int status = get("/portal/entities/1/documentation").getResponse().getStatus();
		assertThat(status).isIn(200, 404);
		assertThat(get("/portal/entities/" + this.s.entity + "/documentation")).hasStatus(HttpStatus.OK);
	}

	@ParameterizedTest
	@CsvSource({ "de, 200", "en, 200", "fr, 200", "it, 200", "xx, 400", "EN, 400" })
	void theLocaleIsOneOfTheOfferedOnes(String locale, int status) {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		String chapterId = named(this.s.repositoryDocument(this.s.entity, this.s.collection), "Introduction").path("id")
			.asString();
		for (String path : List.of(portal(), portal() + "/" + this.s.collection,
				portal() + "/" + this.s.collection + "/chapters/" + chapterId)) {
			assertThat(get(path + "?locale=" + locale).getResponse().getStatus()).as(path).isEqualTo(status);
		}
	}

	@Test
	void withoutPortalReadTheAnswerIs403AndWithoutASessionIs401() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		String chapterId = named(this.s.repositoryDocument(this.s.entity, this.s.collection), "Introduction").path("id")
			.asString();
		for (String path : List.of(portal(), portal() + "/" + this.s.collection,
				portal() + "/" + this.s.collection + "/chapters/" + chapterId)) {
			assertThat(this.s.call(HttpMethod.GET, path, null, this.s.nobody, null)).as(path).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(this.mvc.get().uri("/api/v1" + path).exchange()).as(path).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(this.s.call(HttpMethod.GET, path, null, this.petra, null)).as(path).hasStatus(HttpStatus.OK);
		}
		assertThat(this.s.call(HttpMethod.POST, "/portal/entity-names", names(List.of(1), List.of()), this.s.nobody, null))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void thePortalReadsNothingThatChangesAndAuditsNothing() {
		this.s.repositoryStart(this.s.entity, this.s.collection);
		long events = this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Long.class);
		String chapterId = named(this.s.repositoryDocument(this.s.entity, this.s.collection), "Introduction").path("id")
			.asString();
		get(portal());
		get(portal() + "/" + this.s.collection);
		get(portal() + "/" + this.s.collection + "/chapters/" + chapterId);
		get("/portal/diagrams/" + UUID.randomUUID());
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Long.class)).isEqualTo(events);
	}

	// Requirement: Mentions and rendering in the portal

	/** number of entity IDs, expected status: 1 and 200 are the first and last valid count, 0 and 201 the first invalid ones. */
	@ParameterizedTest
	@CsvSource({ "1, 200", "2, 200", "199, 200", "200, 200", "0, 400", "201, 400" })
	void between1And200IdsAreResolved(int count, int status) {
		int[] ids = IntStream.rangeClosed(1, count).toArray();
		MvcTestResult result = this.s.call(HttpMethod.POST, "/portal/entity-names",
				names(IntStream.of(ids).boxed().toList(), List.of()), this.petra, null);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
	}

	@Test
	void idsAndDeltaIdsTogetherAreCountedAndTheirSumHas200AsLimit() {
		List<Integer> ids = IntStream.rangeClosed(1, 100).boxed().toList();
		List<String> deltas = IntStream.range(0, 100).mapToObj((i) -> UUID.randomUUID().toString()).toList();
		assertThat(this.s.call(HttpMethod.POST, "/portal/entity-names", names(ids, deltas), this.petra, null))
			.hasStatus(HttpStatus.OK);
		List<String> more = new ArrayList<>(deltas);
		more.add(UUID.randomUUID().toString());
		assertThat(this.s.call(HttpMethod.POST, "/portal/entity-names", names(ids, more), this.petra, null))
			.hasStatus(HttpStatus.BAD_REQUEST);
	}

	@ParameterizedTest
	@CsvSource({ "2147483647, 200", "2147483648, 400", "0, 400", "-1, 400" })
	void anIdIs1To2147483647(long id, int status) {
		ObjectNode body = json();
		body.putArray("ids").add(id);
		MvcTestResult result = this.s.call(HttpMethod.POST, "/portal/entity-names", body, this.petra, null);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
	}

	@Test
	void anEmptyRequestIsRejected() {
		assertThat(this.s.call(HttpMethod.POST, "/portal/entity-names", json(), this.petra, null))
			.hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void onlyActiveEntitiesAndDeltasThatWentLiveAreNamedAndNoProposedNameIsReturned() {
		int active = this.s.entity(this.s.type, "Active " + UUID.randomUUID());
		int deleted = this.s.entity(this.s.type, "Deleted " + UUID.randomUUID());
		this.jdbc.update("UPDATE entities SET deleted_at = now(), deleted_by = (SELECT min(id) FROM persons) WHERE id = ?",
				deleted);
		String delta = this.s.newDelta(this.s.solution, "Salesforce Proposed");
		MvcTestResult result = this.s.call(HttpMethod.POST, "/portal/entity-names",
				names(List.of(active, deleted, 2_000_000_000), List.of(delta, UUID.randomUUID().toString())), this.petra,
				null);
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		JsonNode names = body(result);
		assertThat(names.path("entities")).hasSize(1);
		assertThat(names.path("entities").get(0).path("id").asInt()).isEqualTo(active);
		assertThat(names.path("deltas")).isEmpty();
		assertThat(content(result)).doesNotContain("Salesforce Proposed").doesNotContain("Deleted ");
	}

	// the calls

	private String portal() {
		return "/portal/entities/" + this.s.entity + "/documentation";
	}

	private String work() {
		return "/entities/" + this.s.entity + "/documentation";
	}

	private MvcTestResult get(String path) {
		return this.s.call(HttpMethod.GET, path, null, this.petra, null);
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private static ObjectNode names(List<Integer> ids, List<String> deltaIds) {
		ObjectNode body = json();
		ArrayNode idArray = body.putArray("ids");
		ids.forEach(idArray::add);
		ArrayNode deltaArray = body.putArray("deltaIds");
		deltaIds.forEach(deltaArray::add);
		return body;
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-portal-documentation").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
