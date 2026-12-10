package io.oea.app.rendering;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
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
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
 * Specs platform/diagram-rendering-settings and repository/documentation-rendering (PlantUML diagrams) of
 * us-078-plantuml-drawio on an own database: the settings with their rules, limits, version and audit, the
 * PlantUML test and the rendering through a stub server. Kurt, a system admin account, holds
 * {@code settings:manage}; Franz holds only {@code entity:read}, a person without role neither.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DiagramRenderingTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String SETTINGS = "/api/v1/admin/diagram-rendering";

	private static final String TEST = SETTINGS + "/plantuml-test";

	private static final String CAPABILITIES = "/api/v1/rendering/capabilities";

	private static final String RENDER = "/api/v1/rendering/plantuml";

	private static final String SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>secret-body</text></svg>";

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

	private TestSession kurt;

	private TestSession franz;

	private TestSession nobody;

	private TestSession petra;

	private HttpServer plantuml;

	private final AtomicReference<String> receivedType = new AtomicReference<>();

	private final AtomicReference<String> receivedBody = new AtomicReference<>();

	private final AtomicReference<String> receivedPath = new AtomicReference<>();

	private final AtomicInteger requests = new AtomicInteger();

	private volatile int answer = 200;

	private int baseline;

	@BeforeEach
	void instance() throws IOException {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = principals.systemAdmin();
		this.franz = principals.personWithIdpRole("viewer");
		this.nobody = principals.personWithoutRole();
		this.petra = principals.personWithIdpRole("portal-reader");
		this.jdbc.update("""
				UPDATE diagram_rendering_settings SET plantuml_server_url = NULL, allowed_hosts = '{}',
				drawio_editor_url = NULL, drawio_entity_search = FALSE, version = 1, updated_at = NULL, updated_by = NULL""");
		this.baseline = rawEvents();
		this.answer = 200;
		this.requests.set(0);
		this.plantuml = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		this.plantuml.createContext("/", (exchange) -> {
			this.requests.incrementAndGet();
			this.receivedPath.set(exchange.getRequestURI().getPath());
			this.receivedType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			this.receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] body = SVG.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "image/svg+xml");
			exchange.sendResponseHeaders(this.answer, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		this.plantuml.start();
	}

	@AfterEach
	void stopServer() {
		this.plantuml.stop(0);
	}

	// Requirement: Diagram rendering settings

	@Test
	void theDefaultHasNeitherServerNorEditorAndNoHosts() {
		MvcTestResult result = call(HttpMethod.GET, SETTINGS, null, this.kurt, null);
		JsonNode settings = ok(result);
		assertThat(settings.path("plantumlServerUrl").isNull()).isTrue();
		assertThat(settings.path("drawioEditorUrl").isNull()).isTrue();
		assertThat(settings.path("allowedHosts")).isEmpty();
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
	}

	@Test
	void bothAreConfiguredWithTheNextVersionAndAuditedWithOldAndNewValues() {
		JsonNode first = ok(call(HttpMethod.PUT, SETTINGS,
				write("https://plantuml.example.org", List.of(), "https://drawio.example.org"), this.kurt, "\"1\""));
		assertThat(first.path("plantumlServerUrl").asString()).isEqualTo("https://plantuml.example.org");
		MvcTestResult read = call(HttpMethod.GET, SETTINGS, null, this.kurt, null);
		assertThat(read.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		assertThat(ok(read).path("drawioEditorUrl").asString()).isEqualTo("https://drawio.example.org");
		assertThat(events()).isOne();
		JsonNode details = auditDetails();
		assertThat(details.path("old").path("plantumlServerUrl").isNull()).isTrue();
		assertThat(details.path("new").path("plantumlServerUrl").asString()).isEqualTo("https://plantuml.example.org");
		assertThat(details.path("new").path("drawioEditorUrl").asString()).isEqualTo("https://drawio.example.org");
		assertThat(details.path("new").has("allowedHosts")).isFalse();
		// only the changed field is recorded the next time
		ok(call(HttpMethod.PUT, SETTINGS, write("https://plantuml.example.org", List.of("plantuml"),
				"https://drawio.example.org"), this.kurt, "\"2\""));
		JsonNode second = auditDetails();
		assertThat(second.path("old").path("allowedHosts")).isEmpty();
		assertThat(second.path("new").path("allowedHosts").get(0).asString()).isEqualTo("plantuml");
		assertThat(second.path("new").has("plantumlServerUrl")).isFalse();
		assertThat(second.path("new").has("drawioEditorUrl")).isFalse();
		assertThat(events()).isEqualTo(2);
	}

	// Requirement: Draw.io entity search setting (us-077-drawio-entity-search)

	@Test
	void theEntitySearchIsOffByDefaultAndNotOffered() {
		assertThat(ok(call(HttpMethod.GET, SETTINGS, null, this.kurt, null)).path("drawioEntitySearch").asBoolean(true))
			.isFalse();
		assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, this.franz, null)).path("drawioEntitySearch")
			.asBoolean(true)).isFalse();
	}

	@Test
	void switchingTheEntitySearchOnStoresAuditsAndIsOffered() {
		JsonNode on = ok(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), "https://drawio.example.org", true),
				this.kurt, "\"1\""));
		assertThat(on.path("drawioEntitySearch").asBoolean()).isTrue();
		assertThat(version()).isEqualTo(2);
		JsonNode details = auditDetails();
		assertThat(details.path("old").path("drawioEntitySearch").asBoolean(true)).isFalse();
		assertThat(details.path("new").path("drawioEntitySearch").asBoolean(false)).isTrue();
		assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, this.franz, null)).path("drawioEntitySearch").asBoolean())
			.isTrue();
		// off again: old true, new false, and the capability follows
		ok(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), "https://drawio.example.org", false), this.kurt,
				"\"2\""));
		assertThat(auditDetails().path("old").path("drawioEntitySearch").asBoolean(false)).isTrue();
		assertThat(auditDetails().path("new").path("drawioEntitySearch").asBoolean(true)).isFalse();
		assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, this.franz, null)).path("drawioEntitySearch")
			.asBoolean(true)).isFalse();
	}

	@Test
	void theEntitySearchNeedsAnEditorUrlAlsoWhenTheUrlIsCleared() {
		MvcTestResult without = call(HttpMethod.PUT, SETTINGS, write(null, List.of(), null, true), this.kurt, "\"1\"");
		assertThat(status(without)).isEqualTo(422);
		assertThat(body(without).path("invalidFields").get(0).asString()).isEqualTo("drawioEntitySearch");
		assertThat(version()).isOne();
		ok(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), "https://drawio.example.org", true), this.kurt,
				"\"1\""));
		MvcTestResult cleared = call(HttpMethod.PUT, SETTINGS, write(null, List.of(), "", true), this.kurt, "\"2\"");
		assertThat(status(cleared)).isEqualTo(422);
		assertThat(body(cleared).path("invalidFields").get(0).asString()).isEqualTo("drawioEntitySearch");
		assertThat(version()).isEqualTo(2);
		// clearing the URL with the search off in the same write is fine
		assertThat(ok(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), "", false), this.kurt, "\"2\""))
			.path("drawioEditorUrl").isNull()).isTrue();
	}

	@Test
	void theEntitySearchIsRefusedWithoutThePermissionAndWithAStaleVersion() {
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), "https://drawio.example.org", true),
				this.franz, "\"1\""))).isEqualTo(403);
		ok(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), "https://drawio.example.org", false), this.kurt,
				"\"1\""));
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), "https://drawio.example.org", true),
				this.kurt, "\"1\""))).isEqualTo(412);
		assertThat(this.jdbc.queryForObject("SELECT drawio_entity_search FROM diagram_rendering_settings",
				Boolean.class)).isFalse();
	}

	@Test
	void aWriteThatChangesNothingKeepsTheVersionAndAuditsNothing() {
		ok(call(HttpMethod.PUT, SETTINGS, write("https://plantuml.example.org", List.of(), null), this.kurt, "\"1\""));
		MvcTestResult same = call(HttpMethod.PUT, SETTINGS, write("https://plantuml.example.org", List.of(), null),
				this.kurt, "\"2\"");
		ok(same);
		assertThat(same.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		assertThat(events()).isOne();
		assertThat(version()).isEqualTo(2);
	}

	@Test
	void withoutOrWithAStaleVersionNothingIsStoredOrAudited() {
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write("https://plantuml.example.org", List.of(), null),
				this.kurt, null))).isEqualTo(428);
		ok(call(HttpMethod.PUT, SETTINGS, write("https://a.example.org", List.of(), null), this.kurt, "\"1\""));
		MvcTestResult stale = call(HttpMethod.PUT, SETTINGS, write("https://b.example.org", List.of(), null), this.kurt,
				"\"1\"");
		assertThat(status(stale)).isEqualTo(412);
		assertThat(body(stale).path("type").asString()).endsWith("stale-version");
		assertThat(this.jdbc.queryForObject("SELECT plantuml_server_url FROM diagram_rendering_settings", String.class))
			.isEqualTo("https://a.example.org");
		assertThat(events()).isOne();
	}

	@Test
	void anEmptyUrlMeansNotConfigured() {
		ok(call(HttpMethod.PUT, SETTINGS, write("https://plantuml.example.org", List.of(), "https://drawio.example.org"),
				this.kurt, "\"1\""));
		JsonNode cleared = ok(call(HttpMethod.PUT, SETTINGS, write("", List.of(), ""), this.kurt, "\"2\""));
		assertThat(cleared.path("plantumlServerUrl").isNull()).isTrue();
		assertThat(cleared.path("drawioEditorUrl").isNull()).isTrue();
		assertThat(this.jdbc.queryForObject(
				"SELECT plantuml_server_url IS NULL AND drawio_editor_url IS NULL FROM diagram_rendering_settings",
				Boolean.class)).isTrue();
	}

	@Test
	void withoutSettingsManageAndWithoutASessionTheSettingsAndTheTestAreRefused() {
		for (TestSession session : new TestSession[] { this.franz, this.nobody }) {
			assertThat(status(call(HttpMethod.GET, SETTINGS, null, session, null))).isEqualTo(403);
			assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), null), session, "\"1\"")))
				.isEqualTo(403);
			assertThat(status(call(HttpMethod.POST, TEST, testBody("https://plantuml.example.org", List.of()), session,
					null))).isEqualTo(403);
		}
		assertThat(this.mvc.get().uri(SETTINGS).exchange().getResponse().getStatus()).isEqualTo(401);
		assertThat(events()).isZero();
	}

	// Requirement: PlantUML server URL rules

	/** url, allowed hosts (comma separated), accepted */
	@ParameterizedTest
	@CsvSource({ "https://plantuml.example.org, '', true", "https://plantuml.example.org/path/, '', true",
			"http://plantuml:8080, '', false", "http://plantuml:8080, plantuml, true", "http://PlantUML:8080, plantuml, true",
			"http://plantuml:8080, other, false", "https://user:secret@plantuml.example.org, '', false",
			"https://plantuml.example.org?a=1, '', false", "https://plantuml.example.org#x, '', false",
			"ftp://plantuml.example.org, '', false", "plantuml.example.org, '', false", "/relative, '', false",
			"https://169.254.169.254/, '', true" })
	void thePlantumlUrlRules(String url, String hosts, boolean accepted) {
		List<String> allowed = hosts.isBlank() ? List.of() : List.of(hosts);
		MvcTestResult result = call(HttpMethod.PUT, SETTINGS, write(url, allowed, null), this.kurt, "\"1\"");
		if (accepted) {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		}
		else {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
			assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("plantumlServerUrl");
			assertThat(version()).isOne();
		}
	}

	/** host, accepted */
	@ParameterizedTest
	@CsvSource({ "plantuml, true", "plantuml.internal.example.org, true", "10.0.0.7, true", "::1, true",
			"fd00::7, true", "https://plantuml, false", "plantuml:8080, false", "plantuml/svg, false",
			"under_score, true", "-plantuml, false", "plan tuml, false", "999.1.1.1, false" })
	void theAllowedHostRules(String host, boolean accepted) {
		MvcTestResult result = call(HttpMethod.PUT, SETTINGS, write(null, List.of(host), null), this.kurt, "\"1\"");
		if (accepted) {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		}
		else {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
			assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("allowedHosts");
		}
	}

	@Test
	void aDuplicateHostIgnoringCaseIsRejected() {
		MvcTestResult result = call(HttpMethod.PUT, SETTINGS, write(null, List.of("plantuml", "PlantUML"), null),
				this.kurt, "\"1\"");
		assertThat(status(result)).isEqualTo(422);
		assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("allowedHosts");
	}

	// Requirement: Draw.io editor URL rules

	/** url, stored form, or "-" for a rejection */
	@ParameterizedTest
	@CsvSource({ "https://drawio.example.org, https://drawio.example.org",
			"https://drawio.example.org:8443, https://drawio.example.org:8443",
			"https://drawio.example.org/, https://drawio.example.org", "https://drawio.example.org:443, https://drawio.example.org",
			"HTTPS://Drawio.Example.org, https://drawio.example.org",
			"http://localhost:8081, http://localhost:8081", "http://127.0.0.1:8081, http://127.0.0.1:8081",
			"http://127.1.2.3, http://127.1.2.3", "http://[::1]:8081, http://[::1]:8081",
			"http://drawio.example.org, -", "http://128.0.0.1:8081, -", "http://localhost.example.org, -",
			"https://drawio.example.org/edit, -", "https://drawio.example.org/?a=1, -", "https://drawio.example.org#x, -",
			"https://user@drawio.example.org, -", "ftp://drawio.example.org, -", "drawio.example.org, -" })
	void theDrawioUrlRules(String url, String stored) {
		MvcTestResult result = call(HttpMethod.PUT, SETTINGS, write(null, List.of(), url), this.kurt, "\"1\"");
		if (!stored.equals("-")) {
			assertThat(ok(result).path("drawioEditorUrl").asString()).isEqualTo(stored);
		}
		else {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
			assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("drawioEditorUrl");
			assertThat(version()).isOne();
		}
	}

	// Limits

	@ParameterizedTest
	@ValueSource(strings = { "plantuml", "drawio" })
	void aUrlOf2000CharactersIsAcceptedAnd2001RejectedWith400(String which) {
		String base = which.equals("plantuml") ? "https://plantuml.example.org/" : "https://";
		String accepted = base + "a".repeat(2000 - base.length());
		String rejected = accepted + "a";
		MvcTestResult first = call(HttpMethod.PUT, SETTINGS,
				which.equals("plantuml") ? write(accepted, List.of(), null) : write(null, List.of(), accepted), this.kurt,
				"\"1\"");
		assertThat(status(first)).as(() -> content(first)).isEqualTo(200);
		MvcTestResult second = call(HttpMethod.PUT, SETTINGS,
				which.equals("plantuml") ? write(rejected, List.of(), null) : write(null, List.of(), rejected), this.kurt,
				"\"2\"");
		assertThat(status(second)).isEqualTo(400);
		assertThat(version()).isEqualTo(2);
	}

	@Test
	void twentyHostsAreAcceptedAndTwentyOneRejectedWith400() {
		List<String> twenty = java.util.stream.IntStream.rangeClosed(1, 20).mapToObj((n) -> "host" + n).toList();
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, twenty, null), this.kurt, "\"1\""))).isEqualTo(200);
		List<String> twentyOne = java.util.stream.IntStream.rangeClosed(1, 21).mapToObj((n) -> "host" + n).toList();
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, twentyOne, null), this.kurt, "\"2\"")))
			.isEqualTo(400);
	}

	@Test
	void aHostOf253CharactersIsAcceptedAnd254RejectedAndAnEmptyHostRejectedWith400() {
		String host253 = ("a".repeat(63) + ".").repeat(3) + "a".repeat(61);
		assertThat(host253).hasSize(253);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of(host253), null), this.kurt, "\"1\"")))
			.isEqualTo(200);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of(host253 + "a"), null), this.kurt, "\"2\"")))
			.isEqualTo(400);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of(""), null), this.kurt, "\"2\"")))
			.isEqualTo(400);
	}

	// Requirement: Connection tests

	@Test
	void theTestSucceedsForAReachableServerWithoutTheStoredSettingAndNeverReturnsTheBody() {
		String url = "http://localhost:" + this.plantuml.getAddress().getPort();
		MvcTestResult result = call(HttpMethod.POST, TEST, testBody(url, List.of("localhost")), this.kurt, null);
		JsonNode answer = ok(result);
		assertThat(answer.path("ok").asBoolean()).isTrue();
		assertThat(content(result)).doesNotContain("secret-body").doesNotContain("svg");
		assertThat(this.receivedPath).hasValue("/svg");
		assertThat(this.receivedType).hasValue("text/plain; charset=UTF-8");
		assertThat(this.receivedBody.get()).startsWith("@startuml");
		assertThat(this.jdbc.queryForObject("SELECT plantuml_server_url IS NULL FROM diagram_rendering_settings",
				Boolean.class)).isTrue();
		assertThat(events()).isZero();
	}

	/** server behavior, reason */
	@ParameterizedTest
	@CsvSource({ "500, invalid-response" })
	void theTestReportsTheReasonOfAFailure(int status, String reason) {
		this.answer = status;
		String url = "http://localhost:" + this.plantuml.getAddress().getPort();
		MvcTestResult result = call(HttpMethod.POST, TEST, testBody(url, List.of("localhost")), this.kurt, null);
		JsonNode answer = ok(result);
		assertThat(answer.path("ok").asBoolean()).isFalse();
		assertThat(answer.path("reason").asString()).isEqualTo(reason);
		assertThat(content(result)).doesNotContain("secret-body");
	}

	@Test
	void theTestReportsUnreachableAddressNotAllowedAndNotHttps() {
		int closed = this.plantuml.getAddress().getPort();
		this.plantuml.stop(0);
		String unreachable = "http://localhost:" + closed;
		assertThat(ok(call(HttpMethod.POST, TEST, testBody(unreachable, List.of("localhost")), this.kurt, null))
			.path("reason")
			.asString()).isEqualTo("unreachable");
		assertThat(ok(call(HttpMethod.POST, TEST, testBody("https://169.254.169.254/", List.of()), this.kurt, null))
			.path("reason")
			.asString()).isEqualTo("address-not-allowed");
		assertThat(ok(call(HttpMethod.POST, TEST, testBody("https://localhost:" + closed, List.of()), this.kurt, null))
			.path("reason")
			.asString()).isEqualTo("address-not-allowed");
		assertThat(this.requests).hasValue(0);
	}

	@Test
	void theTestValidatesTheUrlAsTheSaveDoes() {
		MvcTestResult result = call(HttpMethod.POST, TEST, testBody("http://plantuml:8080", List.of()), this.kurt, null);
		assertThat(status(result)).isEqualTo(422);
		assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("plantumlServerUrl");
		assertThat(status(call(HttpMethod.POST, TEST, testBody("", List.of()), this.kurt, null))).isEqualTo(400);
	}

	// Requirement: PlantUML diagrams

	@Test
	void capabilitiesFollowTheStoredSettingForEveryReader() {
		for (TestSession reader : new TestSession[] { this.franz, this.kurt }) {
			if (reader == this.kurt) {
				continue;
			}
			JsonNode none = ok(call(HttpMethod.GET, CAPABILITIES, null, reader, null));
			assertThat(none.path("plantuml").asBoolean()).isFalse();
			assertThat(none.path("drawioEditorUrl").isNull()).isTrue();
		}
		ok(call(HttpMethod.PUT, SETTINGS, write("https://plantuml.example.org", List.of(), "https://drawio.example.org"),
				this.kurt, "\"1\""));
		JsonNode configured = ok(call(HttpMethod.GET, CAPABILITIES, null, this.franz, null));
		assertThat(configured.path("plantuml").asBoolean()).isTrue();
		assertThat(configured.path("drawioEditorUrl").asString()).isEqualTo("https://drawio.example.org");
		ok(call(HttpMethod.PUT, SETTINGS, write(null, List.of(), null), this.kurt, "\"2\""));
		assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, this.franz, null)).path("plantuml").asBoolean()).isFalse();
	}

	@Test
	void theSourceIsForwardedAsPlainTextAndTheSvgIsReturned() {
		configure();
		MvcTestResult result = call(HttpMethod.POST, RENDER, source("@startuml\nAlice -> Bob: hi\n@enduml"), this.franz,
				null);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		assertThat(result.getResponse().getContentType()).startsWith("image/svg+xml");
		assertThat(content(result)).isEqualTo(SVG);
		assertThat(this.receivedPath).hasValue("/svg");
		assertThat(this.receivedType).hasValue("text/plain; charset=UTF-8");
		assertThat(this.receivedBody).hasValue("@startuml\nAlice -> Bob: hi\n@enduml");
		assertThat(events()).isZero();
	}

	@Test
	void withoutAServerTheAnswerIs409AndNothingIsSent() {
		MvcTestResult result = call(HttpMethod.POST, RENDER, source("@startuml\n@enduml"), this.franz, null);
		assertThat(status(result)).isEqualTo(409);
		assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:rendering-not-configured");
		assertThat(this.requests).hasValue(0);
	}

	/** a line of the source, rejected */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "!include https://example.org/x.puml|true", "!includeurl https://x|true",
			"!includesub file!A|true", "!includedef x|true", "!import lib.jar|true", "!INCLUDE x|true", "!Import x|true",
			"   !include x|true", "\t!includeurl x|true", "note !include x|false", "# !include x|false", "!define A 1|false",
			"!theme plain|false", "!includ x|false" })
	void anIncludeOrImportDirectiveIsRejectedWith422AndNothingIsSent(String line, boolean rejected) {
		configure();
		MvcTestResult result = call(HttpMethod.POST, RENDER, source("@startuml\nA -> B\n" + line + "\n@enduml"),
				this.franz, null);
		if (rejected) {
			assertThat(status(result)).isEqualTo(422);
			assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("source");
			assertThat(this.requests).hasValue(0);
		}
		else {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
			assertThat(this.requests).hasValue(1);
		}
	}

	@Test
	void aSourceOf100000CharactersIsForwardedAnd100001RejectedWith400AndAnEmptyOne() {
		configure();
		assertThat(status(call(HttpMethod.POST, RENDER, source("a".repeat(100_000)), this.franz, null))).isEqualTo(200);
		assertThat(this.receivedBody.get()).hasSize(100_000);
		assertThat(status(call(HttpMethod.POST, RENDER, source("a".repeat(100_001)), this.franz, null))).isEqualTo(400);
		assertThat(status(call(HttpMethod.POST, RENDER, source(""), this.franz, null))).isEqualTo(400);
		assertThat(this.requests).hasValue(1);
	}

	/** Change us-071-portal-entity-documentation: the portal renders the same blocks with the same limits. */
	@Test
	void aPortalReaderUsesTheCapabilitiesAndRendersWithTheLimitsOfEveryReaderAndWithoutAnyPermissionIsRefused() {
		assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, this.petra, null)).path("plantuml").asBoolean()).isFalse();
		assertThat(status(call(HttpMethod.GET, CAPABILITIES, null, this.nobody, null))).isEqualTo(403);
		assertThat(status(call(HttpMethod.POST, RENDER, source("@startuml\n@enduml"), this.nobody, null))).isEqualTo(403);
		// no server configured: the answer is the specified 409, not a refusal
		assertThat(status(call(HttpMethod.POST, RENDER, source("@startuml\n@enduml"), this.petra, null))).isEqualTo(409);
		configure();
		assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, this.petra, null)).path("plantuml").asBoolean()).isTrue();
		assertThat(status(call(HttpMethod.POST, RENDER, source("a".repeat(100_000)), this.petra, null))).isEqualTo(200);
		assertThat(this.receivedBody.get()).hasSize(100_000);
		assertThat(status(call(HttpMethod.POST, RENDER, source("a".repeat(100_001)), this.petra, null))).isEqualTo(400);
		assertThat(status(call(HttpMethod.POST, RENDER, source(""), this.petra, null))).isEqualTo(400);
		assertThat(status(call(HttpMethod.POST, RENDER, source("@startuml\n!include /etc/passwd\n@enduml"), this.petra,
				null))).isEqualTo(422);
		assertThat(this.requests).hasValue(1);
	}

	@Test
	void aServerErrorGives502WithTheReasonAndAForbiddenAddress502WithAddressNotAllowed() {
		configure();
		this.answer = 500;
		MvcTestResult failed = call(HttpMethod.POST, RENDER, source("@startuml\n@enduml"), this.franz, null);
		assertThat(status(failed)).isEqualTo(502);
		assertThat(body(failed).path("type").asString()).isEqualTo("urn:oea:problem:rendering-failed");
		assertThat(body(failed).path("reason").asString()).isEqualTo("invalid-response");
		assertThat(content(failed)).doesNotContain("secret-body");
		this.jdbc.update("UPDATE diagram_rendering_settings SET plantuml_server_url = 'https://169.254.169.254/'");
		MvcTestResult refused = call(HttpMethod.POST, RENDER, source("@startuml\n@enduml"), this.franz, null);
		assertThat(status(refused)).isEqualTo(502);
		assertThat(body(refused).path("reason").asString()).isEqualTo("address-not-allowed");
	}

	@Test
	void withoutEntityReadOrASessionRenderingAndCapabilitiesAreRefused() {
		assertThat(status(call(HttpMethod.GET, CAPABILITIES, null, this.nobody, null))).isEqualTo(403);
		assertThat(status(call(HttpMethod.POST, RENDER, source("@startuml\n@enduml"), this.nobody, null))).isEqualTo(403);
		assertThat(this.mvc.get().uri(CAPABILITIES).exchange().getResponse().getStatus()).isEqualTo(401);
		assertThat(this.mvc.post().uri(RENDER).contentType("application/json").content("{\"source\":\"x\"}").exchange()
			.getResponse()
			.getStatus()).isIn(401, 403);
	}

	// helpers

	private void configure() {
		String url = "http://localhost:" + this.plantuml.getAddress().getPort();
		ok(call(HttpMethod.PUT, SETTINGS, write(url, List.of("localhost"), null), this.kurt, "\"1\""));
		this.baseline = rawEvents();
	}

	private static ObjectNode write(String plantuml, List<String> hosts, String drawio) {
		return write(plantuml, hosts, drawio, false);
	}

	private static ObjectNode write(String plantuml, List<String> hosts, String drawio, boolean entitySearch) {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		if (plantuml == null) {
			body.putNull("plantumlServerUrl");
		}
		else {
			body.put("plantumlServerUrl", plantuml);
		}
		ArrayNode array = body.putArray("allowedHosts");
		hosts.forEach(array::add);
		if (drawio == null) {
			body.putNull("drawioEditorUrl");
		}
		else {
			body.put("drawioEditorUrl", drawio);
		}
		body.put("drawioEntitySearch", entitySearch);
		return body;
	}

	private static ObjectNode testBody(String url, List<String> hosts) {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("plantumlServerUrl", url);
		ArrayNode array = body.putArray("allowedHosts");
		hosts.forEach(array::add);
		return body;
	}

	private static ObjectNode source(String source) {
		return JsonMapper.shared().createObjectNode().put("source", source);
	}

	private int events() {
		return rawEvents() - this.baseline;
	}

	private int rawEvents() {
		return this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'settings.diagram-rendering-changed'",
				Integer.class);
	}

	private int version() {
		return this.jdbc.queryForObject("SELECT version FROM diagram_rendering_settings", Integer.class);
	}

	private JsonNode auditDetails() {
		return JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'settings.diagram-rendering-changed'
				ORDER BY id DESC LIMIT 1""", String.class));
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		return body(result);
	}

	private static int status(MvcTestResult result) {
		return result.getResponse().getStatus();
	}

	private MvcTestResult call(HttpMethod method, String path, JsonNode body, TestSession session, String ifMatch) {
		var request = this.mvc.method(method)
			.uri(java.net.URI.create(path))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken());
		if (ifMatch != null) {
			request = request.header("If-Match", ifMatch);
		}
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static JsonNode body(MvcTestResult result) {
		return JsonMapper.shared().readTree(content(result));
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-diagram-rendering").toString();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
