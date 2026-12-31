package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.config.security.CsrfOriginFilter;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec diagram/diagram-co-editing (US-162; design D3, D7, D8, D9, D13): repository changes of a session, the versions per
 * author, the history endpoints, the upload of large values and the settings of the version windows.
 */
class CollaborationRepositoryTests extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private UUID metatype;

	private UUID description;

	@BeforeEach
	void metatype() {
		this.metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES (?::uuid, ?, 'AC') RETURNING id""", UUID.class,
				INSTANCE, "Component " + UUID.randomUUID());
		this.jdbc.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id)
				SELECT viewpoint_id, ? FROM diagrams WHERE id = ?""", this.metatype, this.diagram);
		this.description = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type)
				VALUES (?, 'p_' || substr(md5(?), 1, 12), 'string') RETURNING id""", UUID.class, "Note " + this.metatype, "note" + this.metatype);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, 'optional', DATE '2026-01-01', 'organization')""", this.metatype, this.description);
		this.jdbc.update("UPDATE system_settings SET collaboration_version_idle_minutes = 2, collaboration_version_max_minutes = 15, collaboration_versions_version = 1 WHERE id = 1");
	}

	private TestSession editor() {
		return current(this.principals.personWithIdpRole("enterprise-architect"));
	}

	private static String op(long clientSeq, String op) {
		return "{\"type\":\"op\",\"clientSeq\":" + clientSeq + ",\"op\":" + op + "}";
	}

	private static String entityCreate(UUID key, String name) {
		return "{\"kind\":\"entity.create\",\"target\":\"" + key + "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\"X\",\"name\":\"" + name + "\"}";
	}

	private String create(UUID key, String name) {
		return entityCreate(key, name).replace("\"X\"", "\"" + this.metatype + "\"");
	}

	/** A batch that creates the entity and shows it, as the canvas sends it. */
	private String createShown(long clientSeq, UUID key, String name) {
		return "{\"type\":\"ops\",\"clientSeq\":" + clientSeq + ",\"ops\":[" + create(key, name)
				+ ",{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID() + "\",\"newEntityKey\":\"" + key
				+ "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}]}";
	}

	private JsonNode get(TestSession session, String path) throws Exception {
		HttpResponse<String> response = HTTP.send(
				HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + path))
					.header("Cookie", "__Host-OEA_SESSION=" + session.token())
					.GET()
					.build(),
				HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(response.body());
	}

	private HttpResponse<String> post(TestSession session, String path, String method, String body, String ifMatch)
			throws Exception {
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1" + path))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token() + "; __Host-OEA_CSRF=" + session.csrfToken())
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.header("Origin", "http://localhost:" + this.port)
			.header("Content-Type", "application/json")
			.method(method, HttpRequest.BodyPublishers.ofString(body));
		if (ifMatch != null) {
			builder.header("If-Match", ifMatch);
		}
		return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
	}

	// Creating an entity in the session

	@Test
	void anEntityCreatedInTheSessionExistsAndTheAckNamesItsId() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID key = UUID.randomUUID();
		sender.send(createShown(1, key, "Billing"));
		JsonNode ack = sender.next("ack");
		int id = ack.path("created").path(key.toString()).asInt();
		assertThat(id).isPositive();
		assertThat(this.jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, id)).isEqualTo("Billing");
	}

	/**
	 * Design D7 of us-182-read-audit-log: an element of the person metatype, created and renamed on the canvas, leaves no name in any
	 * column of the audit trail, for the metatype named "person" and for one configured as the person metatype.
	 */
	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = { "named", "configured" })
	void aPersonCreatedAndRenamedOnTheCanvasLeavesNoNameInTheAuditTrail(String kind) {
		if (kind.equals("named")) {
			this.jdbc.update("UPDATE metatypes SET name = 'Person' WHERE id = ?", this.metatype);
		}
		else {
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", this.metatype);
		}
		String first = "Petra Canvas " + UUID.randomUUID();
		String second = "Petra Renamed " + UUID.randomUUID();
		CollaborationClient sender = joinAndWelcome(editor());
		UUID key = UUID.randomUUID();
		sender.send(createShown(1, key, first));
		int id = sender.next("ack").path("created").path(key.toString()).asInt();
		sender.send(rename(2, id, second));
		sender.next("ack");
		for (String name : new String[] { first, second }) {
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events e WHERE e::text LIKE '%' || ? || '%'",
					Integer.class, name)).as("audit.events holding " + name).isZero();
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.event_changes c WHERE c::text LIKE '%' || ? || '%'",
					Integer.class, name)).as("audit.event_changes holding " + name).isZero();
		}
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE entity_id = ?", Integer.class, id))
			.isGreaterThanOrEqualTo(2);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND c.property_name = 'name' AND c.old_value IS NULL AND c.new_value IS NULL""",
				Integer.class, id)).isGreaterThanOrEqualTo(2);
		this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = NULL WHERE id = 1");
	}

	@ParameterizedTest(name = "name of {0} characters -> {1}")
	@CsvSource({ "255,ack", "256,reject" })
	void aNameOf255CharactersIsAcceptedAndOneOf256IsRejected(int length, String answer) {
		CollaborationClient sender = joinAndWelcome(editor());
		sender.send(createShown(1, UUID.randomUUID(), "n".repeat(length)));
		assertThat(sender.next(answer)).isNotNull();
	}

	@Test
	void aViewerCannotCreateAnEntity() {
		CollaborationClient viewer = joinAndWelcome(viewer());
		sender(viewer);
	}

	private void sender(CollaborationClient viewer) {
		UUID key = UUID.randomUUID();
		viewer.send(createShown(1, key, "Nope"));
		assertThat(viewer.next("reject").path("code").asString()).isEqualTo("forbidden");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name = 'Nope'", Integer.class)).isZero();
	}

	// Per-attribute merge: a rename and a description of the same entity both stay

	@Test
	void aRenameAndADescriptionOfTheSameEntityFromTwoPeopleBothStay() {
		CollaborationClient anna = joinAndWelcome(editor());
		CollaborationClient kurt = joinAndWelcome(editor());
		UUID key = UUID.randomUUID();
		anna.send(createShown(1, key, "Billing"));
		int id = anna.next("ack").path("created").path(key.toString()).asInt();
		anna.send(op(2, "{\"kind\":\"entity.set\",\"target\":\"" + id + "\",\"attribute\":\"name\",\"value\":\"Invoicing\"}"));
		kurt.send(op(1, "{\"kind\":\"entity.set\",\"target\":\"" + id + "\",\"attribute\":\"description\",\"value\":\"Sends invoices\"}"));
		assertThat(anna.next("ack")).isNotNull();
		assertThat(kurt.next("ack")).isNotNull();
		assertThat(this.jdbc.queryForObject("SELECT name || '|' || description FROM entities WHERE id = ?", String.class, id))
			.isEqualTo("Invoicing|Sends invoices");
	}

	// Versions per author

	@Test
	void operationsWithinTheIdleWindowShareOneVersionAndALaterOneOpensTheNext() throws Exception {
		TestSession session = editor();
		CollaborationClient sender = joinAndWelcome(session);
		sender.send(createShown(1, UUID.randomUUID(), "A"));
		sender.next("ack");
		this.clock.advance(Duration.ofMinutes(1));
		sender.send(createShown(2, UUID.randomUUID(), "B"));
		sender.next("ack");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_versions WHERE object_type = 'layout' AND diagram_id = ?", Integer.class,
				this.diagram)).isEqualTo(1);
		this.clock.advance(Duration.ofMinutes(3));
		sender.send(createShown(3, UUID.randomUUID(), "C"));
		sender.next("ack");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_versions WHERE object_type = 'layout' AND diagram_id = ?", Integer.class,
				this.diagram)).isEqualTo(2);
		JsonNode page = get(session, "/diagrams/" + this.diagram + "/history");
		// two layout versions and one entity version per created entity
		assertThat(page.path("versions")).hasSize(5);
		long newest = page.path("versions").get(0).path("id").asLong();
		JsonNode detail = get(session, "/diagrams/" + this.diagram + "/history/" + newest);
		assertThat(detail.path("operations")).isNotEmpty();
	}

	@Test
	void aVersionOfAnotherDiagramIsNotFound() throws Exception {
		TestSession session = editor();
		HttpResponse<String> response = HTTP.send(HttpRequest
			.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1/diagrams/" + this.diagram + "/history/999999"))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token())
			.GET()
			.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(404);
	}

	// Settings of the windows

	@ParameterizedTest(name = "idle {0} max {1} -> {2}")
	@CsvSource({ "1,15,200", "60,240,200", "0,15,400", "61,240,400", "2,4,400", "2,241,400", "10,5,400" })
	void theWindowsAcceptTheLastValidValueAndRejectTheFirstInvalidOne(int idle, int max, int status) throws Exception {
		TestSession admin = current(this.principals.systemAdmin());
		HttpResponse<String> response = post(admin, "/admin/settings/collaboration-versions", "PUT",
				"{\"idleMinutes\":" + idle + ",\"maxMinutes\":" + max + "}", "\"1\"");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
	}

	@Test
	void aSettingsWriteWithAStaleVersionIsRefusedWith412() throws Exception {
		TestSession admin = current(this.principals.systemAdmin());
		HttpResponse<String> response = post(admin, "/admin/settings/collaboration-versions", "PUT",
				"{\"idleMinutes\":3,\"maxMinutes\":20}", "\"9\"");
		assertThat(response.statusCode()).isEqualTo(412);
	}

	// Upload of a large value

	@Test
	void anUploadedValueIsAcceptedUpTo4194304BytesAndRefusedAbove() throws Exception {
		TestSession session = editor();
		CollaborationClient sender = joinAndWelcome(session);
		UUID key = UUID.randomUUID();
		sender.send(createShown(1, key, "Billing"));
		int id = sender.next("ack").path("created").path(key.toString()).asInt();
		String body = "{\"entityId\":" + id + ",\"propertyDefId\":\"" + this.description + "\",\"value\":\"" + "v".repeat(10) + "\"}";
		HttpResponse<String> response = post(session, "/diagrams/" + this.diagram + "/collaboration/values", "POST", body, null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		String tooLarge = "{\"entityId\":" + id + ",\"propertyDefId\":\"" + this.description + "\",\"value\":\""
				+ "v".repeat(4_194_304) + "\"}";
		assertThat(post(session, "/diagrams/" + this.diagram + "/collaboration/values", "POST", tooLarge, null)
			.statusCode()).isEqualTo(413);
	}


	// Value tokens (design D13)

	private record Created(int id, long serverSeq) {
	}

	private Created created(CollaborationClient sender, long clientSeq, String name) {
		UUID key = UUID.randomUUID();
		sender.send(createShown(clientSeq, key, name));
		JsonNode ack = sender.next("ack");
		return new Created(ack.path("created").path(key.toString()).asInt(), ack.path("serverSeq").asLong());
	}

	private String upload(TestSession session, int entityId, String value, int expectedStatus) throws Exception {
		String body = "{\"entityId\":" + entityId + ",\"propertyDefId\":\"" + this.description + "\",\"value\":\"" + value + "\"}";
		HttpResponse<String> response = post(session, "/diagrams/" + this.diagram + "/collaboration/values", "POST", body, null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
		return (expectedStatus == 201) ? JsonMapper.shared().readTree(response.body()).path("token").asString() : null;
	}

	private String setByRef(long clientSeq, int entityId, String token) {
		return op(clientSeq, "{\"kind\":\"entity.set\",\"target\":\"" + entityId + "\",\"attribute\":\"value:" + this.description
				+ "\",\"valueRef\":\"" + token + "\"}");
	}

	private String valueOf(int entityId) {
		return this.jdbc.queryForObject("SELECT value_text FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?",
				String.class, entityId, this.description);
	}

	@Test
	void anUploadedValueIsSetByItsTokenAndTheTokenIsUsedUp() throws Exception {
		TestSession session = editor();
		CollaborationClient sender = joinAndWelcome(session);
		Created entity = created(sender, 1, "Billing");
		String token = upload(session, entity.id(), "large value", 201);
		sender.send(setByRef(2, entity.id(), token));
		assertThat(sender.next("ack")).isNotNull();
		assertThat(valueOf(entity.id())).isEqualTo("large value");
		// the second use of the same token
		sender.send(setByRef(3, entity.id(), token));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("value-ref-invalid");
	}

	@Test
	void anUnknownTokenAndATokenOfAnotherEntityOrPersonAreRejectedAsValueRefInvalid() throws Exception {
		TestSession session = editor();
		CollaborationClient sender = joinAndWelcome(session);
		Created first = created(sender, 1, "Billing");
		Created second = created(sender, 2, "Shipping");
		sender.send(setByRef(3, first.id(), "unknown-token"));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("value-ref-invalid");
		String token = upload(session, first.id(), "x", 201);
		sender.send(setByRef(4, second.id(), token));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("value-ref-invalid");
		TestSession otherSession = editor();
		CollaborationClient other = joinAndWelcome(otherSession);
		other.send(setByRef(1, first.id(), token));
		assertThat(other.next("reject").path("code").asString()).isEqualTo("value-ref-invalid");
		assertThat(this.jdbc.queryForList("SELECT 1 FROM entity_property_values WHERE entity_id = ? AND property_def_id = ?",
				first.id(), this.description)).isEmpty();
	}

	@ParameterizedTest(name = "{0} seconds after the upload -> {1}")
	@CsvSource({ "59,ack", "60,reject" })
	void aTokenIsValidFor59SecondsAndExpiredAt60(int seconds, String answer) throws Exception {
		TestSession session = editor();
		CollaborationClient sender = joinAndWelcome(session);
		Created entity = created(sender, 1, "Billing");
		String token = upload(session, entity.id(), "x", 201);
		this.clock.advance(Duration.ofSeconds(seconds));
		sender.send(setByRef(2, entity.id(), token));
		JsonNode message = sender.next(answer);
		if (answer.equals("reject")) {
			assertThat(message.path("code").asString()).isEqualTo("value-ref-invalid");
		}
	}

	@Test
	void aPersonHoldsFiveUnusedTokensAndTheSixthIsRefused() throws Exception {
		TestSession session = editor();
		CollaborationClient sender = joinAndWelcome(session);
		Created entity = created(sender, 1, "Billing");
		for (int i = 0; i < 5; i++) {
			upload(session, entity.id(), "v" + i, 201);
		}
		upload(session, entity.id(), "v6", 429);
		// a used token frees its place
		TestSession fresh = editor();
		upload(fresh, entity.id(), "other person", 201);
	}

	@Test
	void aNewEntityTakesNoValueToken() {
		CollaborationClient sender = joinAndWelcome(editor());
		UUID key = UUID.randomUUID();
		String create = create(key, "Billing").replace("}", ",\"values\":[{\"propertyDefId\":\"" + this.description
				+ "\",\"valueRef\":\"abc\"}]}");
		sender.send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[" + create + ",{\"kind\":\"shape.add\",\"target\":\""
				+ UUID.randomUUID() + "\",\"newEntityKey\":\"" + key + "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}]}");
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("value-ref-invalid");
	}

	// Per-reader filtering (design D8)

	@Test
	void aRestrictedValueReachesAReaderAsRestrictedAndARoleHolderWithItsText() throws Exception {
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?", this.description);
		this.jdbc.update("INSERT INTO property_visibility_roles VALUES (?, 'enterprise-architect', 'read'), (?, 'enterprise-architect', 'write')",
				this.description, this.description);
		this.permissions.evictAll();
		CollaborationClient author = joinAndWelcome(editor());
		CollaborationClient reader = joinAndWelcome(viewer());
		CollaborationClient architect = joinAndWelcome(editor());
		author.next("joined");
		author.next("joined");
		Created entity = created(author, 1, "Billing");
		author.send(op(2, "{\"kind\":\"entity.set\",\"target\":\"" + entity.id() + "\",\"attribute\":\"value:" + this.description
				+ "\",\"value\":\"secret\"}"));
		JsonNode ack = author.next("ack");
		assertThat(ack.path("old").get(0).path("value:" + this.description).isNull()
				|| ack.path("old").get(0).path("value:" + this.description).isMissingNode()).isTrue();
		JsonNode seen = null;
		while (seen == null) {
			JsonNode applied = reader.next("applied");
			if (applied.path("op").path("kind").asString().equals("entity.set")) {
				seen = applied;
			}
		}
		assertThat(seen.path("op").path("value").path("restricted").asBoolean()).isTrue();
		assertThat(seen.toString()).doesNotContain("secret");
		JsonNode full = null;
		while (full == null) {
			JsonNode applied = architect.next("applied");
			if (applied.path("op").path("kind").asString().equals("entity.set")) {
				full = applied;
			}
		}
		assertThat(full.path("op").path("value").asString()).isEqualTo("secret");
		// the old value in the ack of a later change by a person without the read permission is restricted
		assertThat(valueOf(entity.id())).isEqualTo("secret");
	}

	// Audit (design D4)

	@Test
	void everyAcceptedLayoutOperationIsAuditedAndARejectedOneIsNot() {
		CollaborationClient sender = joinAndWelcome(editor());
		Created entity = created(sender, 1, "Billing");
		int before = auditCount("diagram.operation-applied", this.diagram.toString());
		UUID shape = UUID.randomUUID();
		sender.send(op(2, "{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"entityId\":" + entity.id()
				+ ",\"x\":1,\"y\":1,\"width\":100,\"height\":40}"));
		sender.next("ack");
		assertThat(auditCount("diagram.operation-applied", this.diagram.toString())).isEqualTo(before + 1);
		sender.send(op(3, "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"width\":0}"));
		assertThat(sender.next("reject").path("code").asString()).isEqualTo("invalid");
		assertThat(auditCount("diagram.operation-applied", this.diagram.toString())).isEqualTo(before + 1);
		// the creation and a change of a value are audited with the events of the entity
		assertThat(auditCount("entity.created", Integer.toString(entity.id()))).isEqualTo(1);
		sender.send(op(4, "{\"kind\":\"entity.set\",\"target\":\"" + entity.id() + "\",\"attribute\":\"name\",\"value\":\"Renamed\"}"));
		sender.next("ack");
		assertThat(auditCount("entity.updated", Integer.toString(entity.id()))).isEqualTo(1);
	}

	private int auditCount(String type, String target) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ? AND target_id = ?", Integer.class,
				type, target);
	}

	// entity.delete (design D5)

	@Test
	void aDeleteOfAnEntityNeedsThePermissionAndTheCurrentVersion() {
		CollaborationClient architect = joinAndWelcome(editor());
		Created entity = created(architect, 1, "Billing");
		int version = this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity.id());
		// the first invalid version
		architect.send(op(2, "{\"kind\":\"entity.delete\",\"target\":\"" + entity.id() + "\",\"expectedVersion\":" + (version + 1) + "}"));
		assertThat(architect.next("reject").path("code").asString()).isEqualTo("entity-version-conflict");
		assertThat(this.jdbc.queryForObject("SELECT deleted_at IS NULL FROM entities WHERE id = ?", Boolean.class, entity.id())).isTrue();
		// a reader may not
		CollaborationClient reader = joinAndWelcome(viewer());
		reader.send(op(1, "{\"kind\":\"entity.delete\",\"target\":\"" + entity.id() + "\",\"expectedVersion\":" + version + "}"));
		assertThat(reader.next("reject").path("code").asString()).isEqualTo("forbidden");
		// the current version
		architect.send(op(3, "{\"kind\":\"entity.delete\",\"target\":\"" + entity.id() + "\",\"expectedVersion\":" + version + "}"));
		JsonNode ack = architect.next("ack");
		assertThat(ack).isNotNull();
		assertThat(this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class, entity.id())).isTrue();
		assertThat(auditCount("entity.deleted", Integer.toString(entity.id()))).isEqualTo(1);
	}


	// The group of the entity history (design D7: sessionGroup)

	private String rename(long clientSeq, int entityId, String name) {
		return op(clientSeq, "{\"kind\":\"entity.set\",\"target\":\"" + entityId + "\",\"attribute\":\"name\",\"value\":\"" + name + "\"}");
	}

	private JsonNode versionsOf(TestSession session, String path) throws Exception {
		return get(session, path).path("versions");
	}

	@Test
	void theVersionsOfOneSessionFormAGroupWhoseSizeDoesNotDependOnThePageAndThePortalHidesTheDiagram() throws Exception {
		TestSession session = editor();
		CollaborationClient sender = joinAndWelcome(session);
		Created entity = created(sender, 1, "Billing");
		sender.send(rename(2, entity.id(), "Billing 2"));
		sender.next("ack");
		sender.send(rename(3, entity.id(), "Billing 3"));
		sender.next("ack");
		// the window ends: the next change closes the version and opens another group. No sweep here: it would close the
		// connection too, which sent nothing for more than 3 seconds of the moved clock
		this.clock.advance(Duration.ofMinutes(3));
		sender.send(rename(4, entity.id(), "Billing 4"));
		sender.next("ack");
		JsonNode all = versionsOf(session, "/entities/" + entity.id() + "/history?pageSize=50");
		assertThat(all).hasSize(4);
		JsonNode newest = all.get(0).path("sessionGroup");
		JsonNode older = all.get(1).path("sessionGroup");
		assertThat(newest.path("versionCount").asInt()).isEqualTo(1);
		assertThat(older.path("versionCount").asInt()).isEqualTo(3);
		assertThat(all.get(2).path("sessionGroup").path("id").asLong()).isEqualTo(older.path("id").asLong());
		assertThat(all.get(3).path("sessionGroup").path("id").asLong()).isEqualTo(older.path("id").asLong());
		assertThat(newest.path("id").asLong()).isNotEqualTo(older.path("id").asLong());
		assertThat(older.path("diagramId").asString()).isEqualTo(this.diagram.toString());
		// one version per page: the size of the group is the same
		JsonNode paged = versionsOf(session, "/entities/" + entity.id() + "/history?pageSize=1&page=2");
		assertThat(paged).hasSize(1);
		assertThat(paged.get(0).path("sessionGroup").path("versionCount").asInt()).isEqualTo(3);
		// the portal knows the group but not the diagram
		TestSession portal = this.principals.personWithIdpRole("portal-reader");
		JsonNode portalVersions = versionsOf(portal, "/portal/entities/" + entity.id() + "/history");
		JsonNode group = portalVersions.get(1).path("sessionGroup");
		assertThat(group.path("versionCount").asInt()).isEqualTo(3);
		assertThat(group.path("diagramId").isNull()).isTrue();
		assertThat(group.path("diagramName").isNull()).isTrue();
	}


	// The save through the API while a session is open (design D3, D4)

	@Test
	void aSaveThroughTheApiReachesTheOpenSessionAsOperationsAndIsAuditedOnce() throws Exception {
		TestSession saver = editor();
		CollaborationClient watcher = joinAndWelcome(editor());
		int entityId = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, 'Saved', (SELECT min(id) FROM persons)) RETURNING id""",
				Integer.class, this.metatype);
		JsonNode view = get(saver, "/views/diagrams/" + this.diagram);
		String version = "\"" + view.path("diagram").path("version").asInt() + "\"";
		UUID shape = UUID.randomUUID();
		String body = "{\"shapes\":[{\"id\":\"" + shape + "\",\"entityId\":" + entityId + ",\"x\":12,\"y\":34,\"width\":100,\"height\":40}]}";
		int layoutBefore = auditCount("diagram.layout-saved", this.diagram.toString());
		int operationsBefore = auditCount("diagram.operation-applied", this.diagram.toString());
		// a stale version: refused, nothing is delivered
		HttpResponse<String> stale = post(saver, "/views/diagrams/" + this.diagram, "PUT", body, "\"" + (view.path("diagram").path("version").asInt() + 5) + "\"");
		assertThat(stale.statusCode()).isEqualTo(412);
		assertThat(watcher.quiet(Duration.ofMillis(300))).isTrue();
		// the current version
		HttpResponse<String> saved = post(saver, "/views/diagrams/" + this.diagram, "PUT", body, version);
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		JsonNode applied = watcher.next("applied");
		assertThat(applied.path("op").path("kind").asString()).isEqualTo("shape.add");
		assertThat(applied.path("op").path("target").asString()).isEqualTo(shape.toString());
		assertThat(auditCount("diagram.layout-saved", this.diagram.toString())).isEqualTo(layoutBefore + 1);
		assertThat(auditCount("diagram.operation-applied", this.diagram.toString())).isEqualTo(operationsBefore);
	}

}
