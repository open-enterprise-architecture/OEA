package io.oea.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.live.EventStreams;
import io.oea.app.live.LiveStreams;
import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.live.SseClient;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec platform/event-stream, requirement "Stream of change hints" and design risk "a write without an audit event
 * stays invisible" (US-167 AC1, AC2): every write operation of the contract on entities, connections, catalogs,
 * dashboards and diagrams, called through the API of the started server, leads to the hint for the objects it
 * changed; a read and a rejected write lead to none.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "oea.web.rate-limit.requests-per-minute=100000", "oea.web.rate-limit.entity-batch-per-minute=100000" })
@AutoConfigureMockMvc
class LiveCoverageTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static boolean imported;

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
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@Autowired
	private EventStreams streams;

	private TestSession architect;

	private TestSession viewer;

	private final List<SseClient> clients = new ArrayList<>();

	private SseClient stream;

	@BeforeEach
	void fixtures() throws Exception {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
		this.architect = principals.personWithIdpRole("enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		if (!imported) {
			TestSession admin = principals.personWithIdpRole("metamodel-admin");
			this.jdbc.update("UPDATE sessions SET authenticated_at = now() WHERE id = ?", admin.sessionId());
			MvcTestResult result = send("POST", "/api/v1/metamodel/starter-packages/oea-starter-togaf-classic/import", "",
					admin, Map.of());
			assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
			imported = true;
		}
		this.stream = LiveStreams.open(this.streams, this.port, this.viewer.sessionId(), this.viewer.token(), Map.of());
		this.clients.add(this.stream);
	}

	@AfterEach
	void close() {
		this.clients.forEach(SseClient::close);
	}

	private MvcTestResult send(String method, String path, String body, TestSession session, Map<String, String> headers) {
		var request = this.mvc.method(org.springframework.http.HttpMethod.valueOf(method))
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json");
		for (var header : headers.entrySet()) {
			request = request.header(header.getKey(), header.getValue());
		}
		if (body != null) {
			request = request.content(body);
		}
		return request.exchange();
	}

	private JsonNode ok(MvcTestResult result, int... statuses) throws Exception {
		int status = result.getResponse().getStatus();
		String body = result.getResponse().getContentAsString();
		assertThat(status).as(body).isIn(statuses.length == 0 ? new Integer[] { 200, 201, 204 }
				: java.util.Arrays.stream(statuses).boxed().toArray(Integer[]::new));
		return body.isEmpty() ? null : JsonMapper.shared().readTree(body);
	}

	private UUID metatype(String name) {
		return this.jdbc.queryForObject("SELECT id FROM metatypes WHERE name = ?", UUID.class, name);
	}

	private final Map<Integer, String> externalIds = new java.util.HashMap<>();

	private int entity(String name) throws Exception {
		String externalId = "cov:" + UUID.randomUUID();
		JsonNode written = ok(send("POST", "/api/v1/entities/batch",
				"{\"entities\":[{\"name\":\"" + name + "\",\"externalId\":\"" + externalId + "\",\"metatypeId\":\""
						+ metatype("Application Component") + "\"}]}",
				this.architect, Map.of()));
		int id = written.path("items").get(0).path("id").asInt();
		this.externalIds.put(id, externalId);
		return id;
	}

	private void rename(int id, String name) throws Exception {
		ok(send("POST", "/api/v1/entities/batch", "{\"entities\":[{\"name\":\"" + name + "\",\"externalId\":\""
				+ this.externalIds.get(id) + "\",\"metatypeId\":\"" + metatype("Application Component") + "\"}]}",
				this.architect, Map.of()));
	}

	/** Waits for the next hint and gives its entities, catalogs and dashboards. */
	private JsonNode hint() throws Exception {
		SseClient.Received received = this.stream.next("changes", Duration.ofSeconds(5));
		assertThat(received).as("a hint; stream ended: " + this.stream.ended(Duration.ofMillis(1))).isNotNull();
		return received.event();
	}

	/** Drops the hints of the preparation. */
	private void settle() throws Exception {
		Thread.sleep(900);
		while (this.stream.next("changes", Duration.ofMillis(100)) != null) {
			// drained
		}
	}

	private static Set<Integer> entities(JsonNode hint) {
		Set<Integer> ids = new java.util.HashSet<>();
		hint.path("entities").forEach((item) -> ids.add(item.path("id").asInt()));
		return ids;
	}

	private static String version(JsonNode json) {
		return "\"" + json.path("version").asInt() + "\"";
	}

	private JsonNode get(String path, TestSession session) throws Exception {
		return ok(send("GET", path, null, session, Map.of()));
	}

	// Entities and connections

	@Test
	void batchWriteOfANewAndOfAChangedEntityIsAnnounced() throws Exception {
		int id = entity("Created");
		assertThat(entities(hint())).contains(id);
		settle();
		rename(id, "Changed");
		assertThat(entities(hint())).contains(id);
	}

	/** US-174: the change of one entity by its ID is announced like a batch write. */
	@Test
	void changeOfOneEntityByItsIdIsAnnounced() throws Exception {
		int id = entity("Patched");
		settle();
		MvcTestResult patched = send("PATCH", "/api/v1/entities/" + id, "{\"description\":\"Changed by the panel\"}",
				this.architect, Map.of("If-Match", "\"1\""));
		ok(patched);
		assertThat(entities(hint())).contains(id);
	}

	@Test
	void connectionIsAnnouncedWithBothEnds() throws Exception {
		int source = entity("Source");
		int target = entity("Target");
		settle();
		JsonNode created = ok(send("POST", "/api/v1/connections", "{\"connectionMetatypeId\":\"" + metatype("Composition")
				+ "\",\"name\":\"link\",\"sourceId\":" + source + ",\"targetId\":" + target + "}", this.architect,
				Map.of()));
		assertThat(entities(hint())).contains(created.path("id").asInt(), source, target);
	}

	@Test
	void parentChangeIsAnnounced() throws Exception {
		int parent = entity("Parent");
		int child = entity("Child");
		settle();
		ok(send("PUT", "/api/v1/entities/" + child + "/parent", "{\"parentEntityId\":" + parent + "}", this.architect,
				Map.of("If-Match", "\"1\"")));
		assertThat(entities(hint())).contains(child);
	}

	@Test
	void deletionWithItsCascadeAndItsRestoreAreAnnounced() throws Exception {
		int parent = entity("Doomed parent");
		int child = entity("Doomed child");
		ok(send("PUT", "/api/v1/entities/" + child + "/parent", "{\"parentEntityId\":" + parent + "}", this.architect,
				Map.of("If-Match", "\"1\"")));
		settle();
		JsonNode current = get("/api/v1/entities/" + parent + "/details", this.architect);
		MvcTestResult deleted = send("DELETE", "/api/v1/entities/" + parent, null, this.architect,
				Map.of("If-Match", version(current)));
		assertThat(deleted.getResponse().getStatus()).as(deleted.getResponse().getContentAsString()).isIn(200, 204);
		assertThat(entities(hint())).contains(parent, child);
		settle();
		MvcTestResult restored = send("POST", "/api/v1/entities/" + parent + "/undelete", "{}", this.architect,
				Map.of("If-Match", version(get("/api/v1/entities/" + parent + "/details", this.architect))));
		assertThat(restored.getResponse().getStatus()).as(restored.getResponse().getContentAsString()).isLessThan(300);
		assertThat(entities(hint())).contains(parent);
	}

	@Test
	void restoreOfAnEarlierVersionIsAnnounced() throws Exception {
		int id = entity("Versioned");
		rename(id, "Versioned 2");
		settle();
		JsonNode current = get("/api/v1/entities/" + id + "/details", this.architect);
		MvcTestResult restored = send("POST", "/api/v1/entities/" + id + "/restore", "{\"targetVersion\":1}", this.architect,
				Map.of("If-Match", version(current)));
		assertThat(restored.getResponse().getStatus()).as(restored.getResponse().getContentAsString()).isLessThan(300);
		assertThat(entities(hint())).contains(id);
	}

	// Catalogs and dashboards

	private JsonNode createCatalog(String scope, TestSession owner) throws Exception {
		return ok(send("POST", "/api/v1/catalogs", "{\"name\":\"Cat " + UUID.randomUUID() + "\",\"primaryMetatypeId\":\""
				+ metatype("Application Component") + "\",\"scope\":\"" + scope + "\"}", owner, Map.of()));
	}

	@Test
	void sharedCatalogIsAnnouncedToEveryReaderAndAChangeOfItsColumnsToo() throws Exception {
		JsonNode catalog = createCatalog("instance", this.architect);
		JsonNode hint = hint();
		assertThat(hint.path("catalogs").get(0).asString()).isEqualTo(catalog.path("id").asString());
		settle();
		MvcTestResult changed = send("PUT", "/api/v1/catalogs/" + catalog.path("id").asString() + "/columns",
				"{\"columns\":[]}", this.architect, Map.of("If-Match", version(catalog)));
		assertThat(changed.getResponse().getStatus()).as(changed.getResponse().getContentAsString()).isLessThan(300);
		assertThat(hint().path("catalogs").get(0).asString()).isEqualTo(catalog.path("id").asString());
	}

	/** US-174: renaming a catalog is announced to everybody who sees it. */
	@Test
	void renamingASharedCatalogIsAnnounced() throws Exception {
		JsonNode catalog = createCatalog("instance", this.architect);
		settle();
		MvcTestResult renamed = send("PUT", "/api/v1/catalogs/" + catalog.path("id").asString(),
				"{\"name\":\"Renamed " + UUID.randomUUID() + "\",\"description\":\"\",\"scope\":\"instance\"}", this.architect,
				Map.of("If-Match", version(catalog)));
		assertThat(renamed.getResponse().getStatus()).as(renamed.getResponse().getContentAsString()).isLessThan(300);
		assertThat(hint().path("catalogs").get(0).asString()).isEqualTo(catalog.path("id").asString());
	}

	/** US-184 AC5, AC7: sharing and deleting a catalog reach every reader, so that an open page reads again. */
	@Test
	void sharingAndDeletingACatalogAreAnnounced() throws Exception {
		JsonNode catalog = createCatalog("personal", this.architect);
		String path = "/api/v1/catalogs/" + catalog.path("id").asString();
		settle();
		JsonNode shared = ok(send("PUT", path,
				"{\"name\":\"Shared " + UUID.randomUUID() + "\",\"description\":\"\",\"scope\":\"instance\"}", this.architect,
				Map.of("If-Match", version(catalog))));
		assertThat(hint().path("catalogs").get(0).asString()).isEqualTo(catalog.path("id").asString());
		settle();
		MvcTestResult deleted = send("DELETE", path, null, this.architect, Map.of("If-Match", version(shared)));
		assertThat(deleted.getResponse().getStatus()).isEqualTo(204);
		assertThat(hint().path("catalogs").get(0).asString()).isEqualTo(catalog.path("id").asString());
	}

	@Test
	void personalCatalogIsAnnouncedToItsOwnerOnly() throws Exception {
		SseClient owner = LiveStreams.open(this.streams, this.port, this.architect.sessionId(), this.architect.token(), Map.of());
		this.clients.add(owner);
		JsonNode catalog = createCatalog("personal", this.architect);
		SseClient.Received received = owner.next("changes", Duration.ofSeconds(5));
		assertThat(received).isNotNull();
		assertThat(received.event().path("catalogs").get(0).asString()).isEqualTo(catalog.path("id").asString());
		assertThat(this.stream.next("changes", Duration.ofSeconds(2))).isNull();
	}

	@Test
	void dashboardCreateChangeAndDeleteAreAnnouncedAsTheScopeAllows() throws Exception {
		SseClient owner = LiveStreams.open(this.streams, this.port, this.architect.sessionId(), this.architect.token(), Map.of());
		this.clients.add(owner);
		JsonNode shared = ok(send("POST", "/api/v1/dashboards", "{\"name\":\"Shared " + UUID.randomUUID()
				+ "\",\"scope\":\"instance\"}", this.architect, Map.of()));
		assertThat(hint().path("dashboards").get(0).asString()).isEqualTo(shared.path("id").asString());
		settle();
		JsonNode changed = ok(send("PUT", "/api/v1/dashboards/" + shared.path("id").asString(),
				"{\"name\":\"Renamed " + UUID.randomUUID() + "\",\"description\":\"\",\"scope\":\"instance\"}",
				this.architect, Map.of("If-Match", version(shared))));
		assertThat(hint().path("dashboards").get(0).asString()).isEqualTo(shared.path("id").asString());
		settle();
		MvcTestResult deleted = send("DELETE", "/api/v1/dashboards/" + shared.path("id").asString(), null, this.architect,
				Map.of("If-Match", version(changed)));
		assertThat(deleted.getResponse().getStatus()).isLessThan(300);
		assertThat(hint().path("dashboards").get(0).asString()).isEqualTo(shared.path("id").asString());
		// a personal dashboard: its owner hears of it, another reader does not
		owner.next("changes", Duration.ofSeconds(1));
		settle();
		while (owner.next("changes", Duration.ofMillis(100)) != null) {
			// drained
		}
		ok(send("POST", "/api/v1/dashboards", "{\"name\":\"Mine " + UUID.randomUUID() + "\",\"scope\":\"personal\"}",
				this.architect, Map.of()));
		assertThat(owner.next("changes", Duration.ofSeconds(5))).isNotNull();
		assertThat(this.stream.next("changes", Duration.ofSeconds(2))).isNull();
	}

	// Diagrams

	@Test
	void renamingAndDeletingADiagramAnnounceTheEntitiesItShows() throws Exception {
		UUID diagram = CollaborationFixtures.diagram(this.jdbc);
		int shown = entity("Shown");
		this.jdbc.update("""
				INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order)
				VALUES (gen_random_uuid(), ?, ?, 0, 0, 100, 50, 0)""", diagram, shown);
		settle();
		JsonNode current = get("/api/v1/diagrams/" + diagram, this.architect);
		MvcTestResult renamed = send("PUT", "/api/v1/diagrams/" + diagram, "{\"name\":\"Renamed " + UUID.randomUUID()
				+ "\"}", this.architect, Map.of("If-Match", version(current)));
		assertThat(renamed.getResponse().getStatus()).as(renamed.getResponse().getContentAsString()).isLessThan(300);
		assertThat(entities(hint())).contains(shown);
		settle();
		JsonNode renamedJson = JsonMapper.shared().readTree(renamed.getResponse().getContentAsString());
		MvcTestResult deleted = send("DELETE", "/api/v1/diagrams/" + diagram, null, this.architect,
				Map.of("If-Match", version(renamedJson)));
		assertThat(deleted.getResponse().getStatus()).as(deleted.getResponse().getContentAsString()).isLessThan(300);
		assertThat(entities(hint())).contains(shown);
	}

	// Reads

	@Test
	void readsAndRejectedWritesAnnounceNothing() throws Exception {
		int id = entity("Read me");
		settle();
		get("/api/v1/entities/" + id + "/details", this.viewer);
		get("/api/v1/catalogs", this.viewer);
		// a viewer may not write: rejected, nothing changed
		MvcTestResult rejected = send("POST", "/api/v1/entities/batch", "{\"entities\":[{\"name\":\"No\",\"externalId\":\"x:1\","
				+ "\"metatypeId\":\"" + metatype("Application Component") + "\"}]}", this.viewer, Map.of());
		assertThat(rejected.getResponse().getStatus()).isEqualTo(403);
		assertThat(this.stream.next("changes", Duration.ofSeconds(2))).isNull();
	}

}
