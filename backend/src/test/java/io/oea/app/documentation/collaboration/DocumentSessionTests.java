package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.documentation.ChapterStructureChanged;
import io.oea.app.documentation.SharedChapters;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.core.documentation.DocumentTextStore;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The session of a document (change us-178-document-co-editing; requirements "Shared text", "Continuous saving",
 * "Versions" and "Writes from elsewhere") against the started server: real WebSocket clients, a real database. The
 * server does not read the updates, so the tests send arbitrary bytes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = { "oea.collaboration.sweep-interval=PT1H", "oea.web.rate-limit.requests-per-minute=100000" })
class DocumentSessionTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final JsonMapper JSON = JsonMapper.shared();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@Autowired
	private DocumentSweep sweep;

	private TestPrincipals principals;

	private int entity;

	private UUID collection;

	private UUID chapter;

	private final List<CollaborationClient> clients = new ArrayList<>();

	@BeforeEach
	void fixture() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
		long owner = this.jdbc.queryForObject("""
				INSERT INTO persons (name, email, status) VALUES ('Document owner', ?, 'active') RETURNING id""",
				Long.class, "owner-" + UUID.randomUUID() + "@example.org");
		UUID type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope)
				VALUES (gen_random_uuid(), '00000000-0000-0000-0000-000000000001'::uuid, ?, 'organization') RETURNING id""",
				UUID.class, "doctest " + UUID.randomUUID());
		this.entity = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?)
				RETURNING id""", Integer.class, type, "Doc " + UUID.randomUUID(), owner);
		this.collection = this.jdbc.queryForObject("""
				INSERT INTO document_collections (name, base_locale) VALUES (?, 'en') RETURNING id""", UUID.class,
				"Collection " + UUID.randomUUID());
		this.jdbc.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES (?, ?)",
				this.collection, type);
		UUID document = this.jdbc.queryForObject("""
				INSERT INTO entity_documents (entity_id, collection_id, created_by)
				VALUES (?, ?, ?) RETURNING id""", UUID.class, this.entity, this.collection, owner);
		this.chapter = this.jdbc.queryForObject("""
				INSERT INTO entity_document_chapters (document_id, title, content, position, updated_by)
				VALUES (?, 'Intro', 'start', 0, ?) RETURNING id""", UUID.class, document, owner);
	}

	@AfterEach
	void clean() {
		this.jdbc.update("DELETE FROM solution_documents");
		this.clients.forEach(CollaborationClient::close);
		this.clients.clear();
		this.jdbc.update("DELETE FROM documentation_text_states");
		this.jdbc.update("DELETE FROM entity_documents");
		this.jdbc.update("DELETE FROM document_collections");
	}

	private TestSession writer() {
		return current(this.principals.personWithIdpRole("enterprise-architect"));
	}

	private TestSession reader() {
		return current(this.principals.personWithIdpRole("viewer"));
	}

	private TestSession current(TestSession session) {
		this.jdbc.update("UPDATE sessions SET authenticated_at = now(), last_activity_at = now() WHERE id = ?",
				session.sessionId());
		return session;
	}

	private CollaborationClient join(TestSession session) {
		CollaborationClient client = CollaborationClient.connect(Options.ofPath(this.port,
				"/entities/" + this.entity + "/documentation/" + this.collection + "/collaboration", session.token(),
				"oea.documentation.v1"));
		this.clients.add(client);
		client.next("welcome");
		return client;
	}

	private static void send(CollaborationClient client, ObjectNode message) {
		client.send(message.toString());
	}

	private ObjectNode message(String type) {
		return JSON.createObjectNode().put("type", type).put("chapter", this.chapter.toString());
	}

	private JsonNode enter(CollaborationClient client, boolean write) {
		send(client, message("enter").put("write", write).put("schema", 1));
		return client.next("state");
	}

	private static String data(int bytes) {
		byte[] raw = new byte[bytes];
		Arrays.fill(raw, (byte) 7);
		return Base64.getEncoder().encodeToString(raw);
	}

	private JsonNode seed(CollaborationClient client, long counter) {
		JsonNode request = client.next("seed-request");
		assertThat(request).isNotNull();
		send(client, message("seed").put("version", request.path("version").asLong()).put("client", 1).put("counter", counter)
			.put("data", data(10)));
		return client.next("ack");
	}

	private JsonNode update(CollaborationClient client, String epoch, long clientId, long counter, int bytes) {
		send(client, message("update").put("epoch", epoch).put("client", clientId).put("counter", counter).put("data", data(bytes)));
		return client.next("ack");
	}

	private JsonNode reject(CollaborationClient client) {
		return client.next("reject");
	}

	private String content() {
		return this.jdbc.queryForObject("SELECT content FROM entity_document_chapters WHERE id = ?", String.class, this.chapter);
	}

	private long version() {
		return this.jdbc.queryForObject("SELECT version FROM entity_document_chapters WHERE id = ?", Long.class, this.chapter);
	}

	private int count(String where) {
		return this.jdbc.queryForObject("SELECT count(*) FROM entity_document_chapter_versions WHERE chapter_id = ? AND " + where,
				Integer.class, this.chapter);
	}

	private JsonNode save(CollaborationClient client, String epoch, long seq, String content) {
		send(client, message("text").put("epoch", epoch).put("seq", seq).put("content", content));
		return client.next("saved");
	}

	@Test
	void theFirstWriterSeedsTheStateAndTheSecondOneGetsIt() {
		CollaborationClient anna = join(writer());
		JsonNode first = enter(anna, true);
		assertThat(first.path("seq").asLong()).isZero();
		assertThat(first.path("writer").asBoolean()).isTrue();
		JsonNode ack = seed(anna, 1);
		assertThat(ack.path("seq").asLong()).isEqualTo(1);

		CollaborationClient ben = join(writer());
		JsonNode second = enter(ben, true);
		assertThat(second.path("epoch").asString()).isEqualTo(first.path("epoch").asString());
		assertThat(second.path("seq").asLong()).isEqualTo(1);
		assertThat(second.path("updates")).hasSize(1);
		// the seed is the saved text: no version, the chapter is as it was
		assertThat(content()).isEqualTo("start");
		assertThat(count("true")).isZero();
	}

	@Test
	void anUpdateIsAcknowledgedRelayedAndStoredOnceAndAMessageSentAgainIsAcknowledgedAgain() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		CollaborationClient ben = join(writer());
		enter(ben, true);

		JsonNode ack = update(anna, epoch, 1, 2, 100);
		assertThat(ack.path("seq").asLong()).isEqualTo(2);
		JsonNode relayed = ben.next("update");
		assertThat(relayed.path("seq").asLong()).isEqualTo(2);
		assertThat(relayed.path("counter").asLong()).isEqualTo(2);

		JsonNode again = update(anna, epoch, 1, 2, 100);
		assertThat(again.path("seq").asLong()).isEqualTo(2);
		assertThat(again.path("duplicate").asBoolean()).isTrue();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_updates", Integer.class)).isEqualTo(2);
		assertThat(ben.next(Duration.ofMillis(300))).isNull();
	}

	/**
	 * US-179, design D3 of us-179-offline-document-text, task 4.3: a page that restores kept text has a new sender ID and counts
	 * from 1. The repeat check of the server is per sender, so what it repeats of a former sender is stored again, as new updates
	 * (Yjs applies them as nothing new); the text stays as it was, and the next update of the new sender is stored, not taken for
	 * a repeat of a counter the former sender used.
	 */
	@Test
	void aSessionWithANewSenderThatRepeatsUpdatesOfAFormerOneStoresNoTextTwiceAndItsNextUpdateIsStored() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 100);
		update(anna, epoch, 1, 3, 100);
		assertThat(save(anna, epoch, 3, "first text").path("version").asLong()).isEqualTo(2);
		long version = version();
		int versions = count("true");

		// the page is opened again from the kept text: sender 2, counters from 1, the updates of sender 1 sent once more
		CollaborationClient ben = join(writer());
		assertThat(enter(ben, true).path("epoch").asString()).isEqualTo(epoch);
		for (int counter = 1; counter <= 3; counter++) {
			JsonNode ack = update(ben, epoch, 2, counter, 100);
			assertThat(ack.path("seq").asLong()).as("counter " + counter).isEqualTo(3 + counter);
			assertThat(ack.path("duplicate").asBoolean()).as("counter " + counter).isFalse();
		}
		// the text handed in is the one it was: no new version
		assertThat(save(ben, epoch, 6, "first text").path("version").asLong()).isEqualTo(version);
		assertThat(content()).isEqualTo("first text");
		assertThat(version()).isEqualTo(version);
		assertThat(count("true")).isEqualTo(versions);

		// the next update of the new sender is stored; a repeat of it is the repeat of a counter of the new sender
		JsonNode next = update(ben, epoch, 2, 4, 100);
		assertThat(next.path("seq").asLong()).isEqualTo(7);
		assertThat(next.path("duplicate").asBoolean()).isFalse();
		assertThat(update(ben, epoch, 2, 4, 100).path("duplicate").asBoolean()).isTrue();
		// and a counter of the former sender that it used is still a repeat for it, one above it is not
		assertThat(update(anna, epoch, 1, 3, 100).path("duplicate").asBoolean()).isTrue();
		assertThat(update(anna, epoch, 1, 4, 100).path("duplicate").asBoolean()).isFalse();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_updates", Integer.class)).isEqualTo(8);
	}

	@Test
	void anUpdateOfExactly524288BytesIsAcceptedAndOneOf524289IsRejected() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		assertThat(update(anna, epoch, 1, 2, 524_288).path("seq").asLong()).isEqualTo(2);
		send(anna, message("update").put("epoch", epoch).put("client", 1).put("counter", 3).put("data", data(524_289)));
		assertThat(reject(anna).path("reason").asString()).isEqualTo("too-large");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_updates", Integer.class)).isEqualTo(2);
	}

	@Test
	void aReaderChangesNothingAndAnOldEpochOrAnotherSchemaIsRefused() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);

		CollaborationClient reader = join(reader());
		assertThat(enter(reader, true).path("writer").asBoolean()).isFalse();
		send(reader, message("update").put("epoch", epoch).put("client", 9).put("counter", 1).put("data", data(5)));
		assertThat(reject(reader).path("reason").asString()).isEqualTo("forbidden");
		send(reader, message("text").put("epoch", epoch).put("seq", 1).put("content", "sneaky"));
		assertThat(content()).isEqualTo("start");

		send(anna, message("update").put("epoch", UUID.randomUUID().toString()).put("client", 1).put("counter", 5).put("data", data(5)));
		assertThat(reject(anna).path("reason").asString()).isEqualTo("stale-epoch");

		CollaborationClient other = join(writer());
		send(other, message("enter").put("write", true).put("schema", 2));
		assertThat(reject(other).path("reason").asString()).isEqualTo("refused");
	}

	@Test
	void aTextIsSavedAsTheOpenVersionOfThePersonAndASecondOneMovesIt() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		JsonNode saved = save(anna, epoch, 2, "first text");
		assertThat(saved.path("version").asLong()).isEqualTo(2);
		assertThat(content()).isEqualTo("first text");
		assertThat(version()).isEqualTo(2);
		assertThat(count("closed_at IS NULL")).isEqualTo(1);

		update(anna, epoch, 1, 3, 10);
		save(anna, epoch, 3, "second text");
		assertThat(content()).isEqualTo("second text");
		assertThat(version()).isEqualTo(3);
		// still one version of the person, now with the newest number
		assertThat(count("closed_at IS NULL AND version = 3")).isEqualTo(1);
		assertThat(count("true")).isEqualTo(1);
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'documentation.chapter-updated' AND details->>'chapterId' = ?",
				Integer.class, this.chapter.toString())).isEqualTo(1);
	}

	@Test
	void aTextOf100000CharactersIsSavedAndOneOf100001IsRejected() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		assertThat(save(anna, epoch, 2, "x".repeat(100_000)).path("version").asLong()).isEqualTo(2);
		update(anna, epoch, 1, 3, 10);
		send(anna, message("text").put("epoch", epoch).put("seq", 3).put("content", "x".repeat(100_001)));
		assertThat(anna.next("text-rejected").path("reason").asString()).isEqualTo("too-long");
		assertThat(content()).hasSize(100_000);
	}

	@Test
	void aTextThatCoversNoNewUpdateIsSuperseded() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "text");
		send(anna, message("text").put("epoch", epoch).put("seq", 2).put("content", "older"));
		assertThat(anna.next("text-rejected").path("reason").asString()).isEqualTo("superseded");
		assertThat(content()).isEqualTo("text");
	}

	@Test
	void aWriteFromElsewhereIsMergedByAWriterAndTheSavedTextOfTheOldStateIsNotWrittenOverIt() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);

		// a restore or a write through the API: a new chapter version with another text
		this.jdbc.update("UPDATE entity_document_chapters SET content = 'from elsewhere', version = version + 1 WHERE id = ?",
				this.chapter);
		long written = version();
		// the text of the old state must not overwrite it
		send(anna, message("text").put("epoch", epoch).put("seq", 2).put("content", "old state"));
		assertThat(anna.next("text-rejected").path("reason").asString()).isEqualTo("merge-pending");
		assertThat(content()).isEqualTo("from elsewhere");

		this.sweep.run();
		JsonNode request = anna.next("merge-request");
		assertThat(request).isNotNull();
		assertThat(request.path("version").asLong()).isEqualTo(written);
		assertThat(request.path("content").asString()).isEqualTo("from elsewhere");
		assertThat(request.path("base").asString()).isEqualTo("start");

		send(anna, message("merge").put("epoch", epoch).put("version", written).put("client", 1).put("counter", 3)
			.put("data", data(20)));
		assertThat(anna.next("ack").path("seq").asLong()).isEqualTo(3);
		// texts covering updates before the merge stay superseded, the one after it is saved
		send(anna, message("text").put("epoch", epoch).put("seq", 2).put("content", "old state"));
		assertThat(anna.next("text-rejected").path("reason").asString()).isEqualTo("superseded");
		assertThat(save(anna, epoch, 3, "merged text").path("version").asLong()).isEqualTo(written + 1);
		assertThat(content()).isEqualTo("merged text");
	}

	@Test
	void aMergeForAVersionThatWasNotAskedForIsRefused() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		send(anna, message("merge").put("epoch", epoch).put("version", 1).put("client", 1).put("counter", 9).put("data", data(5)));
		assertThat(anna.next("merge-refused")).isNotNull();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_updates", Integer.class)).isEqualTo(1);
	}

	@Test
	void theVersionClosesWhenThePersonLeavesAndTheStateEndsWhenEverythingIsSaved() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "text");
		assertThat(count("closed_at IS NULL")).isEqualTo(1);
		send(anna, message("leave"));
		awaitTrue(() -> count("closed_at IS NULL") == 0);
		assertThat(count("close_reason = 'left'")).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_states", Integer.class)).isZero();
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'documentation.chapter-version-closed'", Integer.class))
			.isGreaterThanOrEqualTo(1);
	}

	@Test
	void aStateWithUnsavedUpdatesStaysWhenTheLastWriterLeaves() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		send(anna, message("leave"));
		awaitTrue(() -> this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_states", Integer.class) == 1);
		CollaborationClient ben = join(writer());
		JsonNode state = enter(ben, true);
		assertThat(state.path("epoch").asString()).isEqualTo(epoch);
		assertThat(state.path("seq").asLong()).isEqualTo(2);
	}

	@Test
	void anUnknownChapterIsClosed() {
		CollaborationClient anna = join(writer());
		send(anna, JSON.createObjectNode().put("type", "enter").put("chapter", UUID.randomUUID().toString()).put("write", true)
			.put("schema", 1));
		assertThat(anna.next("chapter-closed").path("reason").asString()).isEqualTo("deleted");
	}

	@Test
	void aMessageThatIsNoValidMessageIsIgnoredAndThe10thClosesTheConnection() {
		CollaborationClient anna = join(writer());
		for (int index = 0; index < 10; index++) {
			anna.send("{\"type\":\"nonsense\"}");
		}
		assertThat(anna.awaitClose(Duration.ofSeconds(10))).isEqualTo(1008);
		assertThat(anna.closeReason()).isEqualTo("invalid-messages");
	}

	@Test
	void theLimitOf20UpdatesPerSecondRejectsTheExcess() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		int acked = 0;
		int limited = 0;
		for (int counter = 2; counter < 60; counter++) {
			send(anna, message("update").put("epoch", epoch).put("client", 1).put("counter", counter).put("data", data(5)));
		}
		long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (acked + limited < 58 && System.nanoTime() < end) {
			JsonNode next = anna.next(Duration.ofMillis(500));
			if (next == null) {
				continue;
			}
			if ("ack".equals(next.path("type").asString())) {
				acked++;
			}
			else if ("reject".equals(next.path("type").asString()) && "rate-limited".equals(next.path("reason").asString())) {
				limited++;
			}
		}
		assertThat(acked).isGreaterThanOrEqualTo(20).isLessThan(58);
		assertThat(limited).isGreaterThanOrEqualTo(1);
		assertThat(acked + limited).isEqualTo(58);
	}

	@Test
	void aCursorIsRelayedToTheOthers() {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		CollaborationClient ben = join(writer());
		enter(ben, true);
		send(anna, message("cursor").put("anchor", data(8)).put("head", data(8)));
		JsonNode cursor = ben.next("cursor");
		assertThat(cursor.path("anchor").asString()).isEqualTo(data(8));
		assertThat(cursor.path("participantId").asString()).isNotEmpty();
		// the sender does not get its own cursor back
		JsonNode own = anna.next(Duration.ofMillis(300));
		assertThat(own == null || !"cursor".equals(own.path("type").asString())).isTrue();
	}

	// ------------------------------------------------------------------ review 1 (findings A1 to A15)

	@Autowired
	private ApplicationEventPublisher events;

	@Autowired
	private TransactionTemplate tx;

	@Autowired
	private PermissionResolver resolver;

	private UUID solution;

	private UUID solutionDocument;

	private UUID solutionChapter;

	private void solutionFixture() {
		long owner = this.jdbc.queryForObject("SELECT created_by FROM entities WHERE id = ?", Long.class, this.entity);
		this.solution = this.jdbc.queryForObject(
				"INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?) RETURNING id",
				UUID.class, "Solution " + UUID.randomUUID(), owner, owner);
		this.solutionDocument = this.jdbc.queryForObject("""
				INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by)
				VALUES ('templates', ?, ?, ?, ?) RETURNING id""", UUID.class, this.solution, this.collection, this.entity, owner);
		this.solutionChapter = this.jdbc.queryForObject("""
				INSERT INTO solution_document_chapters (document_id, title, content, position, updated_by)
				VALUES (?, 'Intro', 'start', 0, ?) RETURNING id""", UUID.class, this.solutionDocument, owner);
	}

	private void role(String id, String... permissions) {
		this.jdbc.update("INSERT INTO authorization_roles (id, name, is_builtin, assignable_to_service_accounts) VALUES (?, ?, false, false)"
				+ " ON CONFLICT DO NOTHING", id, id);
		for (String permission : permissions) {
			this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", id,
					permission);
		}
	}

	private CollaborationClient joinSolution(TestSession session) {
		CollaborationClient client = CollaborationClient.connect(Options.ofPath(this.port,
				"/solutions/" + this.solution + "/documents/" + this.solutionDocument + "/collaboration", session.token(),
				"oea.documentation.v1"));
		this.clients.add(client);
		client.next("welcome");
		return client;
	}

	private JsonNode enterSolution(CollaborationClient client) {
		send(client, JSON.createObjectNode().put("type", "enter").put("chapter", this.solutionChapter.toString())
			.put("write", true).put("schema", 1));
		return client.next("state");
	}

	@Test
	void aSolutionDocumentNeedsSolutionWriteAndAnEntityDocumentNeedsEntityWriteAtTheHandshakeAndInTheSweep() {
		solutionFixture();
		role("only-entity-write", "portal:read", "entity:read", "entity:write");
		role("only-solution-write", "portal:read", "entity:read", "solution:write");
		TestSession entityWriter = current(this.principals.personWithIdpRole("only-entity-write"));
		TestSession solutionWriter = current(this.principals.personWithIdpRole("only-solution-write"));

		// the entity document: entity:write writes, solution:write only reads
		assertThat(enter(join(entityWriter), true).path("writer").asBoolean()).isTrue();
		assertThat(enter(join(solutionWriter), true).path("writer").asBoolean()).isFalse();
		// the solution document: solution:write writes, entity:write only reads
		assertThat(enterSolution(joinSolution(solutionWriter)).path("writer").asBoolean()).isTrue();
		assertThat(enterSolution(joinSolution(entityWriter)).path("writer").asBoolean()).isFalse();

		// the sweep: losing the right of the kind turns a writer into a reader (access message)
		role("only-solution-read", "portal:read", "entity:read");
		role("only-solution-extra", "solution:write");
		TestSession losing = current(this.principals.personWithIdpRoles("only-solution-read", "only-solution-extra"));
		CollaborationClient client = joinSolution(losing);
		assertThat(enterSolution(client).path("writer").asBoolean()).isTrue();
		this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ? AND role_id = 'only-solution-extra'",
				losing.sessionId());
		this.resolver.evictAll();
		this.sweep.run();
		assertThat(client.next("access").path("writable").asBoolean()).isFalse();
	}

	@Test
	void aRenameDoesNotHideAWriteFromElsewhereThatIsStillToBeMerged() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		this.jdbc.update("UPDATE entity_document_chapters SET content = 'from elsewhere', version = version + 1 WHERE id = ?",
				this.chapter);
		send(anna, message("rename").put("title", "New title"));
		anna.next("renamed");
		// the pending write is asked for with the head, and the text of the old state does not overwrite it
		assertThat(anna.next("merge-request").path("version").asLong()).isEqualTo(version());
		send(anna, message("text").put("epoch", epoch).put("seq", 2).put("content", "old state"));
		assertThat(anna.next("text-rejected").path("reason").asString()).isEqualTo("merge-pending");
		assertThat(content()).isEqualTo("from elsewhere");
	}

	@Test
	void textThatNobodySavedIsAskedForAtOnceWhenSomeoneEntersAfterARestart() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		send(anna, message("leave"));
		awaitTrue(() -> this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_states", Integer.class) == 1);
		CollaborationClient ben = join(writer());
		enter(ben, true);
		this.sweep.run();
		assertThat(ben.next("text-request").path("seq").asLong()).isEqualTo(2);
	}

	@Test
	void anOpenVersionOfAPersonWhoIsNotConnectedIsClosedBySweepWithoutARoom() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "text");
		assertThat(count("closed_at IS NULL")).isEqualTo(1);
		// the server restarts: the room is gone, the version stays open
		this.jdbc.update("UPDATE entity_document_chapter_versions SET opened_at = opened_at WHERE chapter_id = ?", this.chapter);
		anna.close();
		awaitTrue(() -> count("closed_at IS NULL") == 0);
		this.jdbc.update("""
				INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by, opened_at, closed_at)
				SELECT chapter_id, 99, title, 'orphan', saved_by, now(), NULL FROM entity_document_chapter_versions
				WHERE chapter_id = ? LIMIT 1""", this.chapter);
		assertThat(count("closed_at IS NULL")).isEqualTo(1);
		this.sweep.run();
		assertThat(count("closed_at IS NULL")).isZero();
		assertThat(count("close_reason = 'left' AND version = 99")).isEqualTo(1);
	}

	@Test
	void aDeletedChapterEndsTheSessionWithTheNameOfThePerson() {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		this.jdbc.update("DELETE FROM entity_document_chapters WHERE id = ?", this.chapter);
		this.tx.executeWithoutResult((status) -> this.events.publishEvent(new ChapterStructureChanged(
				new SharedChapters.Ref(DocumentTextStore.Kind.ENTITY,
						this.entity, this.collection, null, null),
				2, 1L, "Ben Writer", List.of(this.chapter))));
		JsonNode structure = anna.next("structure");
		assertThat(structure.path("version").asLong()).isEqualTo(2);
		JsonNode closed = anna.next("chapter-closed");
		assertThat(closed.path("reason").asString()).isEqualTo("deleted");
		assertThat(closed.path("person").asString()).isEqualTo("Ben Writer");
	}

	@Test
	void aRolledBackStructureChangeTellsNobody() {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		anna.next("seed-request");
		try {
			this.tx.executeWithoutResult((status) -> {
				this.events.publishEvent(new ChapterStructureChanged(
						new SharedChapters.Ref(DocumentTextStore.Kind.ENTITY,
								this.entity, this.collection, null, null),
						2, 1L, "Ben", List.of()));
				status.setRollbackOnly();
			});
		}
		catch (RuntimeException ex) {
			// a rollback is the point
		}
		assertThat(anna.next(Duration.ofMillis(400))).isNull();
	}

	@Test
	void aTextThatCoversNoUpdateOfTheSenderIsSavedForTheAuthorOfTheLastUpdateAndClosesItIfTheAuthorIsGone() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		CollaborationClient ben = join(writer());
		enter(ben, true);
		update(anna, epoch, 1, 2, 10);
		ben.next("update");
		long annaId = this.jdbc.queryForObject("SELECT person_id FROM documentation_text_updates WHERE seq = 2", Long.class);
		send(anna, message("leave"));
		sleep(600);
		// ben saves a text that covers only the update of anna
		send(ben, message("text").put("epoch", epoch).put("seq", 2).put("content", "annas words"));
		ben.next("saved");
		assertThat(this.jdbc.queryForObject(
				"SELECT saved_by FROM entity_document_chapter_versions WHERE chapter_id = ? ORDER BY version DESC LIMIT 1",
				Long.class, this.chapter)).isEqualTo(annaId);
		// anna is not connected: the version is closed at once
		awaitTrue(() -> count("closed_at IS NULL") == 0);
		assertThat(count("close_reason = 'left'")).isEqualTo(1);
	}

	@Test
	void theClosedVersionNamesTheTitleAndTheContentThatChangedSinceItOpened() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "text");
		send(anna, message("rename").put("title", "Renamed"));
		anna.next("renamed");
		send(anna, message("leave"));
		awaitTrue(() -> count("closed_at IS NULL") == 0);
		String fields = this.jdbc.queryForObject("""
				SELECT details->>'changedFields' FROM audit.events WHERE event_type = 'documentation.chapter-version-closed'
				AND details->>'chapterId' = ?""", String.class, this.chapter.toString());
		assertThat(fields).contains("content").contains("title");
	}

	@Test
	void aSeedLargerThanAFrameLeavesTheChapterReadOnlyInTheSessionWithoutALoop() {
		CollaborationClient anna = join(writer());
		enter(anna, true);
		JsonNode request = anna.next("seed-request");
		send(anna, message("seed").put("version", request.path("version").asLong()).put("client", 1).put("counter", 1)
			.put("data", data(784_897)));
		assertThat(anna.next("reject").path("reason").asString()).isEqualTo("too-large");
		this.sweep.run();
		assertThat(anna.next(Duration.ofMillis(400))).isNull();
		// the last size that fits is accepted by a writer of another chapter state
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM documentation_text_updates", Integer.class)).isZero();
	}

	@Test
	void readersGetTheSavedTextAtMostEveryTwoSecondsAndTheLastOneIsDelivered() {
		CollaborationClient anna = join(writer());
		String epoch = enter(anna, true).path("epoch").asString();
		seed(anna, 1);
		CollaborationClient reader = join(reader());
		enter(reader, false);
		update(anna, epoch, 1, 2, 10);
		save(anna, epoch, 2, "first");
		assertThat(reader.next("saved").path("content").asString()).isEqualTo("first");
		update(anna, epoch, 1, 3, 10);
		save(anna, epoch, 3, "second");
		// held back: nothing within the interval
		assertThat(reader.next(Duration.ofMillis(500))).isNull();
		awaitTrue(() -> {
			this.sweep.run();
			return true;
		});
		try {
			Thread.sleep(2100);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		this.sweep.run();
		assertThat(reader.next("saved").path("content").asString()).isEqualTo("second");
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private static void awaitTrue(BooleanSupplier condition) {
		long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (System.nanoTime() < end) {
			if (condition.getAsBoolean()) {
				return;
			}
			try {
				Thread.sleep(50);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(ex);
			}
		}
		throw new AssertionError("condition not met in time");
	}

}
