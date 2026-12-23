package io.oea.app.presence;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationClient.Refused;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec platform/presence, requirement "Access to presence" (US-168 AC1, AC2, AC7; REQ-203 AC1, AC6; design D1, D2):
 * the handshake of each room, the order of the checks and the 404 that does not tell an unknown object from one that
 * may not be read.
 */
@AutoConfigureMockMvc
class PresenceHandshakeTests extends PresenceTestBase {

	@Autowired
	private MockMvcTester mvc;

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private Refused refused(ObjectKey key, TestSession session) {
		return CollaborationClient.refused(options(key, session));
	}

	private static UUID unknown() {
		return UUID.randomUUID();
	}

	// the four rooms

	@Test
	void everyRoomIsJoinedByAReaderOfTheClient() {
		TestSession owner = viewer();
		UUID solution = solution();
		int entity = entity();
		for (ObjectKey key : new ObjectKey[] { ObjectKey.entity(entity), ObjectKey.catalog(catalog("instance", owner)),
				ObjectKey.dashboard(dashboard("instance", owner)), ObjectKey.solutionEntity(solution, entity) }) {
			CollaborationClient client = join(key, viewer());
			assertThat(client.subprotocol()).isEqualTo(SUBPROTOCOL);
			assertThat(type(client.next("welcome"))).isEqualTo("welcome");
		}
	}

	@Test
	void aReaderOfThePortalJoinsEntityCatalogAndDashboardButNotTheSolutionRoom() {
		TestSession owner = viewer();
		TestSession portal = portalReader();
		int entity = entity();
		UUID solution = solution();
		assertThat(type(join(ObjectKey.entity(entity), portal).next("welcome"))).isEqualTo("welcome");
		assertThat(type(join(ObjectKey.catalog(catalog("instance", owner)), portal).next("welcome"))).isEqualTo("welcome");
		assertThat(type(join(ObjectKey.dashboard(dashboard("instance", owner)), portal).next("welcome")))
			.isEqualTo("welcome");
		assertThat(refused(ObjectKey.solutionEntity(solution, entity), portal).status()).isEqualTo(403);
	}

	@Test
	void clientAndPortalSeeEachOtherInOneRoom() {
		int entity = entity();
		TestSession portal = portalReader();
		TestSession client = viewer();
		CollaborationClient anna = join(ObjectKey.entity(entity), portal);
		anna.next("welcome");
		CollaborationClient kurt = join(ObjectKey.entity(entity), client);
		JsonNode welcome = kurt.next("welcome");
		assertThat(welcome.path("participants")).hasSize(1);
		assertThat(welcome.path("participants").get(0).path("personId").asLong()).isEqualTo(personId(portal));
		JsonNode joined = anna.next("joined");
		assertThat(joined.path("participant").path("personId").asLong()).isEqualTo(personId(client));
	}

	// 401 and 403

	@Test
	void withoutSessionTheAnswerIs401() {
		assertThat(CollaborationClient.refused(Options.ofPath(this.port, "/entities/" + entity() + "/presence", null, SUBPROTOCOL))
			.status()).isEqualTo(401);
	}

	@Test
	void withoutAnyReadPermissionTheAnswerIs403() {
		TestSession nobody = current(this.principals.personWithoutRole());
		assertThat(refused(ObjectKey.entity(entity()), nobody).status()).isEqualTo(403);
	}

	@Test
	void aServiceAccountWithReadPermissionIsRefusedWith403() throws Exception {
		TestSession admin = this.principals.personWithIdpRole("system-admin");
		this.jdbc.update("UPDATE sessions SET authenticated_at = now() WHERE id = ?", admin.sessionId());
		MvcTestResult created = this.mvc.post()
			.uri("/api/v1/admin/service-accounts")
			.cookie(new Cookie(SessionCookie.NAME, admin.token()))
			.header(CsrfOriginFilter.HEADER, admin.csrfToken())
			.contentType("application/json")
			.content("{\"name\":\"presence-" + UUID.randomUUID().toString().substring(0, 8) + "\",\"roles\":[\"viewer\"]}")
			.exchange();
		assertThat(created).hasStatus(HttpStatus.CREATED);
		JsonNode account = JsonMapper.shared().readTree(created.getResponse().getContentAsString());
		String basic = "Basic " + Base64.getEncoder()
			.encodeToString((account.path("id").asString() + ":" + account.path("clientSecret").asString())
				.getBytes(StandardCharsets.UTF_8));
		MvcTestResult token = this.mvc.post()
			.uri("/api/v1/oauth2/token")
			.header("Authorization", basic)
			.contentType("application/x-www-form-urlencoded")
			.content("grant_type=client_credentials")
			.exchange();
		assertThat(token).hasStatus(HttpStatus.OK);
		String bearer = JsonMapper.shared().readTree(token.getResponse().getContentAsString()).path("access_token").asString();
		int entity = entity();
		// the bearer reads through the API, but the presence is of persons
		assertThat(HttpClient.newHttpClient()
			.send(HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/api/v1/entities/" + entity + "/details"))
				.header("Authorization", "Bearer " + bearer)
				.build(), HttpResponse.BodyHandlers.ofString())
			.statusCode()).isEqualTo(200);
		Refused refused = CollaborationClient.refused(options(ObjectKey.entity(entity), null).header("Authorization", "Bearer " + bearer));
		assertThat(refused.status()).isEqualTo(403);
		assertThat(refused.body()).contains("urn:oea:problem:forbidden");
	}

	@Test
	void aMissingAndAForeignOriginAreRefusedWith403() {
		ObjectKey key = ObjectKey.entity(entity());
		TestSession session = viewer();
		Refused missing = CollaborationClient.refused(options(key, session).origin(null));
		assertThat(missing.status()).isEqualTo(403);
		assertThat(missing.body()).contains("csrf-rejected");
		Refused foreign = CollaborationClient.refused(options(key, session).origin("https://evil.example.org"));
		assertThat(foreign.status()).isEqualTo(403);
		assertThat(foreign.body()).contains("csrf-rejected");
		assertThat(this.registry.connections()).isEmpty();
	}

	@Test
	void withoutTheUpgradeHeadersOrTheSubprotocolTheAnswerIs400() {
		ObjectKey key = ObjectKey.entity(entity());
		TestSession session = viewer();
		assertThat(CollaborationClient.refused(options(key, session).subprotocol("oea.collaboration.v1")).status())
			.isEqualTo(400);
		assertThat(CollaborationClient.refused(options(key, session).subprotocol(null)).status()).isEqualTo(400);
	}

	// 404

	@Test
	void anUnknownEntityAnUnknownCatalogAnUnknownDashboardAndAnUnknownSolutionAnswer404() {
		TestSession session = viewer();
		assertThat(refused(ObjectKey.entity(2_000_000_000), session).status()).isEqualTo(404);
		assertThat(refused(ObjectKey.catalog(unknown()), session).status()).isEqualTo(404);
		assertThat(refused(ObjectKey.dashboard(unknown()), session).status()).isEqualTo(404);
		assertThat(refused(ObjectKey.solutionEntity(unknown(), entity()), session).status()).isEqualTo(404);
	}

	@Test
	void anotherPersonsPersonalCatalogAnswers404AsAnUnknownOneDoes() {
		TestSession kurt = viewer();
		TestSession franz = viewer();
		UUID personal = catalog("personal", kurt);
		Refused foreign = refused(ObjectKey.catalog(personal), franz);
		Refused none = refused(ObjectKey.catalog(unknown()), franz);
		assertThat(foreign.status()).isEqualTo(404);
		// the same answer, nothing that tells the two apart
		assertThat(foreign.body()).isEqualTo(none.body());
		assertThat(type(join(ObjectKey.catalog(personal), kurt).next("welcome"))).isEqualTo("welcome");
	}

	@Test
	void aPersonalCatalogOfTheReaderIsNotOpenWithOnlyThePortalPermission() {
		TestSession both = person("viewer");
		TestSession portalOnly = portalReader();
		UUID mine = catalog("personal", portalOnly);
		assertThat(refused(ObjectKey.catalog(mine), portalOnly).status()).isEqualTo(404);
		UUID own = catalog("personal", both);
		assertThat(type(join(ObjectKey.catalog(own), both).next("welcome"))).isEqualTo("welcome");
	}

	// task 2.1: the presence reads the same rule as the REST read of the owning feature (scope, owner, permission)

	private enum Reader {

		OWN_VIEWER, OTHER_VIEWER, OTHER_ADMINISTRATOR

	}

	@ParameterizedTest(name = "{0} {1} of the {2}: REST and presence agree")
	@MethodSource("readerCases")
	void presenceAnswersLikeTheRestReadOfCatalogsAndDashboards(String kind, String scope, Reader reader) {
		TestSession owner = viewer();
		TestSession session = switch (reader) {
			case OWN_VIEWER -> owner;
			case OTHER_VIEWER -> viewer();
			case OTHER_ADMINISTRATOR -> current(this.principals.personWithIdpRoles("viewer", "system-admin"));
		};
		boolean catalog = "catalog".equals(kind);
		UUID id = catalog ? catalog(scope, owner) : dashboard(scope, owner);
		String rest = catalog ? "/api/v1/catalogs/" + id : "/api/v1/views/dashboards/" + id;
		int restStatus = this.mvc.get()
			.uri(rest)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange()
			.getResponse()
			.getStatus();
		ObjectKey key = catalog ? ObjectKey.catalog(id) : ObjectKey.dashboard(id);
		int presenceStatus = presenceStatus(key, session);
		assertThat(restStatus == 200).as("REST answered " + restStatus + ", presence " + presenceStatus)
			.isEqualTo(presenceStatus == 101);
	}

	/** 101 for a joined session, otherwise the status of the refusal. */
	private int presenceStatus(ObjectKey key, TestSession session) {
		try {
			CollaborationClient.connect(options(key, session)).close();
			return 101;
		}
		catch (CollaborationClient.RefusedException ex) {
			return ex.refused().status();
		}
	}

	static Stream<Arguments> readerCases() {
		return Stream.of("catalog", "dashboard")
			.flatMap((kind) -> Stream.of("instance", "personal")
				.flatMap((scope) -> Stream.of(Reader.values()).map((reader) -> Arguments.of(kind, scope, reader))));
	}

	@Test
	void aPersonalDashboardOfAnotherPersonNeedsSettingsManage() {
		TestSession kurt = viewer();
		UUID personal = dashboard("personal", kurt);
		TestSession franz = viewer();
		assertThat(refused(ObjectKey.dashboard(personal), franz).status()).isEqualTo(404);
		assertThat(refused(ObjectKey.dashboard(personal), portalReader()).status()).isEqualTo(404);
		TestSession admin = current(this.principals.personWithIdpRoles("viewer", "system-admin"));
		assertThat(type(join(ObjectKey.dashboard(personal), admin).next("welcome"))).isEqualTo("welcome");
		// the portal ignores settings:manage
		TestSession adminPortal = current(this.principals.personWithIdpRoles("portal-reader", "system-admin"));
		assertThat(refused(ObjectKey.dashboard(personal), adminPortal).status()).isEqualTo(404);
		assertThat(type(join(ObjectKey.dashboard(personal), kurt).next("welcome"))).isEqualTo("welcome");
	}

	@Test
	void aDeletedEntityAnswers404AlsoForAHolderOfEntityRestore() {
		int entity = entity();
		deleteEntity(entity);
		assertThat(refused(ObjectKey.entity(entity), person("enterprise-architect")).status()).isEqualTo(404);
		assertThat(refused(ObjectKey.entity(entity), viewer()).status()).isEqualTo(404);
	}

	@Test
	void anEntityThatIsNotInTheContentOfTheSolutionAnswers404() {
		UUID solution = solution();
		int deleted = entity();
		deleteEntity(deleted);
		assertThat(refused(ObjectKey.solutionEntity(solution, deleted), viewer()).status()).isEqualTo(404);
		assertThat(refused(ObjectKey.solutionEntity(solution, 2_000_000_000), viewer()).status()).isEqualTo(404);
	}

	@ParameterizedTest(name = "{0}: entity ID {1} answers 400")
	@MethodSource("idsBelowOne")
	void anEntityIdBelowOneAnswers400(String room, int id) {
		assertThat(CollaborationClient.refused(Options.ofPath(this.port, idPath(room, id), viewer().token(), SUBPROTOCOL))
			.status()).isEqualTo(400);
	}

	@Test
	void anEntityIdOfOneIsAccepted() {
		// the first entity of the fresh database has the ID 1; the others are the ones of the tests before
		entity();
		this.jdbc.update("UPDATE entities SET deleted_at = NULL WHERE id = 1");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE id = 1", Integer.class)).isEqualTo(1);
		assertThat(type(join(ObjectKey.entity(1), viewer()).next("welcome"))).isEqualTo("welcome");
		assertThat(type(join(ObjectKey.solutionEntity(solution(), 1), viewer()).next("welcome"))).isEqualTo("welcome");
	}

	private String idPath(String room, int id) {
		return "entity".equals(room) ? "/entities/" + id + "/presence"
				: "/solutions/" + solution() + "/entities/" + id + "/presence";
	}

	static Stream<Arguments> idsBelowOne() {
		return Stream.of(Arguments.of("entity", 0), Arguments.of("entity", -1), Arguments.of("solution-entity", 0),
				Arguments.of("solution-entity", -1));
	}


}
