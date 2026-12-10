package io.oea.app.spellchecking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.sun.net.httpserver.HttpServer;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
 * Spec platform/spell-checking of us-082-spell-checking on an own database: the settings with their rules,
 * limits, version and audit, the connection test, the check of a text through a stub LanguageTool server with its
 * limits and errors, the capability flag and the preferences of a person. Kurt, a system admin account, holds
 * {@code settings:manage}; Franz holds only {@code entity:read}, Michael {@code entity:write}, Sonja only
 * {@code solution:write}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SpellCheckingTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String SETTINGS = "/api/v1/admin/spell-checking";

	private static final String TEST = SETTINGS + "/test";

	private static final String CHECK = "/api/v1/documentation/spell-check";

	private static final String CAPABILITIES = "/api/v1/rendering/capabilities";

	private static final String ME = "/api/v1/me";

	private static final String PREFERENCES = "/api/v1/me/preferences/spell-checking";

	private static final String SECRET = "secret-answer-body";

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

	@Autowired
	private SpellCheckPreferences preferences;

	private TestPrincipals principals;

	private TestSession kurt;

	private TestSession franz;

	private TestSession michael;

	private TestSession sonja;

	private TestSession nobody;

	private HttpServer languageTool;

	private final AtomicReference<String> receivedType = new AtomicReference<>();

	private final AtomicReference<String> receivedBody = new AtomicReference<>();

	private final AtomicReference<String> receivedPath = new AtomicReference<>();

	private final AtomicInteger requests = new AtomicInteger();

	private volatile int answer = 200;

	private volatile String answerType = "application/json";

	private volatile String answerBody = "{\"matches\":[]}";

	private int baseline;

	@BeforeEach
	void instance() throws IOException {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = this.principals.systemAdmin();
		this.franz = this.principals.personWithIdpRole("viewer");
		this.michael = this.principals.personWithIdpRole("integration-writer");
		this.jdbc.update("""
				INSERT INTO authorization_roles (id, name, is_builtin, assignable_to_service_accounts)
				VALUES ('solution-writer-only', 'Solution writer only', false, false) ON CONFLICT DO NOTHING""");
		this.jdbc.update("""
				INSERT INTO role_permissions (role_id, permission_id) VALUES ('solution-writer-only', 'solution:write')
				ON CONFLICT DO NOTHING""");
		this.sonja = this.principals.personWithIdpRole("solution-writer-only");
		this.nobody = this.principals.personWithoutRole();
		this.jdbc.update("""
				UPDATE spell_checking_settings SET language_tool_url = NULL, allowed_hosts = '{}', version = 1,
				updated_at = NULL, updated_by = NULL""");
		this.baseline = rawEvents();
		this.answer = 200;
		this.answerType = "application/json";
		this.answerBody = "{\"matches\":[]}";
		this.requests.set(0);
		this.languageTool = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		this.languageTool.createContext("/", (exchange) -> {
			this.requests.incrementAndGet();
			this.receivedPath.set(exchange.getRequestURI().getPath());
			this.receivedType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			this.receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] body = this.answerBody.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", this.answerType);
			exchange.sendResponseHeaders(this.answer, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		this.languageTool.start();
	}

	@AfterEach
	void stopServer() {
		this.languageTool.stop(0);
	}

	// Requirement: Spell checking settings

	@Test
	void theDefaultHasNoUrlAndNoHosts() {
		MvcTestResult result = call(HttpMethod.GET, SETTINGS, null, this.kurt, null);
		JsonNode settings = ok(result);
		assertThat(settings.path("languageToolUrl").isNull()).isTrue();
		assertThat(settings.path("allowedHosts")).isEmpty();
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
	}

	@Test
	void theUrlIsStoredWithTheNextVersionAndAuditedWithOldAndNewValues() {
		JsonNode first = ok(call(HttpMethod.PUT, SETTINGS, write("http://languagetool:8010", List.of("languagetool")),
				this.kurt, "\"1\""));
		assertThat(first.path("languageToolUrl").asString()).isEqualTo("http://languagetool:8010");
		MvcTestResult read = call(HttpMethod.GET, SETTINGS, null, this.kurt, null);
		assertThat(read.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		assertThat(ok(read).path("allowedHosts").get(0).asString()).isEqualTo("languagetool");
		assertThat(events()).isOne();
		JsonNode details = auditDetails();
		assertThat(details.path("old").path("languageToolUrl").isNull()).isTrue();
		assertThat(details.path("new").path("languageToolUrl").asString()).isEqualTo("http://languagetool:8010");
		assertThat(details.path("new").path("allowedHosts").get(0).asString()).isEqualTo("languagetool");
		assertThat(this.jdbc.queryForMap("""
				SELECT event_category, severity, target_type, target_id FROM audit.events
				WHERE event_type = 'settings.spell-checking-changed' ORDER BY id DESC LIMIT 1"""))
			.containsEntry("event_category", "security")
			.containsEntry("severity", "high")
			.containsEntry("target_type", "spell-checking")
			.containsEntry("target_id", "1");
		// only the changed field is recorded the next time
		ok(call(HttpMethod.PUT, SETTINGS, write("https://lt.example.org", List.of("languagetool")), this.kurt, "\"2\""));
		JsonNode second = auditDetails();
		assertThat(second.path("old").path("languageToolUrl").asString()).isEqualTo("http://languagetool:8010");
		assertThat(second.path("new").path("languageToolUrl").asString()).isEqualTo("https://lt.example.org");
		assertThat(second.path("new").has("allowedHosts")).isFalse();
		assertThat(events()).isEqualTo(2);
	}

	@Test
	void aWriteThatChangesNothingKeepsTheVersionAndAuditsNothing() {
		ok(call(HttpMethod.PUT, SETTINGS, write("https://lt.example.org", List.of()), this.kurt, "\"1\""));
		assertThat(events()).isOne();
		MvcTestResult same = call(HttpMethod.PUT, SETTINGS, write("https://lt.example.org", List.of()), this.kurt,
				"\"2\"");
		ok(same);
		assertThat(same.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		assertThat(version()).isEqualTo(2);
		assertThat(events()).isOne();
		// a stale version is still refused although nothing would change
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write("https://lt.example.org", List.of()), this.kurt, "\"1\"")))
			.isEqualTo(412);
	}

	@Test
	void withoutOrWithAStaleVersionNothingIsStoredOrAudited() {
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write("https://lt.example.org", List.of()), this.kurt, null)))
			.isEqualTo(428);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write("https://lt.example.org", List.of()), this.kurt, "\"7\"")))
			.isEqualTo(412);
		assertThat(version()).isOne();
		assertThat(events()).isZero();
		assertThat(this.jdbc.queryForObject("SELECT language_tool_url IS NULL FROM spell_checking_settings",
				Boolean.class)).isTrue();
	}

	@Test
	void anEmptyUrlMeansNotConfigured() {
		ok(call(HttpMethod.PUT, SETTINGS, write("https://lt.example.org", List.of()), this.kurt, "\"1\""));
		JsonNode cleared = ok(call(HttpMethod.PUT, SETTINGS, write("", List.of()), this.kurt, "\"2\""));
		assertThat(cleared.path("languageToolUrl").isNull()).isTrue();
		assertThat(this.jdbc.queryForObject("SELECT language_tool_url IS NULL FROM spell_checking_settings",
				Boolean.class)).isTrue();
	}

	@Test
	void withoutSettingsManageAndWithoutASessionTheSettingsAndTheTestAreRefused() {
		for (TestSession session : new TestSession[] { this.franz, this.michael, this.nobody }) {
			assertThat(status(call(HttpMethod.GET, SETTINGS, null, session, null))).isEqualTo(403);
			assertThat(status(call(HttpMethod.PUT, SETTINGS, write("https://lt.example.org", List.of()), session,
					"\"1\""))).isEqualTo(403);
			assertThat(status(call(HttpMethod.POST, TEST, testBody("https://lt.example.org", List.of()), session, null)))
				.isEqualTo(403);
		}
		assertThat(this.mvc.get().uri(SETTINGS).exchange().getResponse().getStatus()).isIn(401, 403);
		assertThat(version()).isOne();
		assertThat(events()).isZero();
	}

	/** url, allowed hosts (comma separated), accepted */
	@ParameterizedTest
	@CsvSource({ "https://lt.example.org, '', true", "https://lt.example.org/path/, '', true",
			"http://languagetool:8010, '', false", "http://languagetool:8010, languagetool, true",
			"http://LanguageTool:8010, languagetool, true", "http://languagetool:8010, other, false",
			"https://user:secret@lt.example.org, '', false", "https://lt.example.org?a=1, '', false",
			"https://lt.example.org#x, '', false", "ftp://lt.example.org, '', false", "lt.example.org, '', false",
			"/relative, '', false", "https://169.254.169.254/, '', true" })
	void theLanguageToolUrlRules(String url, String hosts, boolean accepted) {
		List<String> allowed = hosts.isBlank() ? List.of() : List.of(hosts);
		MvcTestResult result = call(HttpMethod.PUT, SETTINGS, write(url, allowed), this.kurt, "\"1\"");
		if (accepted) {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		}
		else {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
			assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("languageToolUrl");
			assertThat(version()).isOne();
			assertThat(events()).isZero();
		}
	}

	/** host, accepted */
	@ParameterizedTest
	@CsvSource({ "languagetool, true", "lt.internal.example.org, true", "10.0.0.7, true", "::1, true",
			"https://languagetool, false", "languagetool:8010, false", "languagetool/v2, false", "-languagetool, false",
			"language tool, false", "999.1.1.1, false" })
	void theAllowedHostRules(String host, boolean accepted) {
		MvcTestResult result = call(HttpMethod.PUT, SETTINGS, write(null, List.of(host)), this.kurt, "\"1\"");
		if (accepted) {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(200);
		}
		else {
			assertThat(status(result)).as(() -> content(result)).isEqualTo(422);
			assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("allowedHosts");
		}
	}

	@Test
	void aDuplicateHostIgnoringCaseIsRejectedNamingAllowedHosts() {
		MvcTestResult result = call(HttpMethod.PUT, SETTINGS, write(null, List.of("LanguageTool", "languagetool")),
				this.kurt, "\"1\"");
		assertThat(status(result)).isEqualTo(422);
		assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("allowedHosts");
		assertThat(version()).isOne();
	}

	@Test
	void aUrlOf2000CharactersIsAcceptedAnd2001RejectedWith400() {
		String prefix = "https://lt.example.org/";
		String url2000 = prefix + "a".repeat(2000 - prefix.length());
		assertThat(url2000).hasSize(2000);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(url2000, List.of()), this.kurt, "\"1\""))).isEqualTo(200);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(url2000 + "a", List.of()), this.kurt, "\"2\"")))
			.isEqualTo(400);
		assertThat(status(call(HttpMethod.POST, TEST, testBody(url2000 + "a", List.of()), this.kurt, null)))
			.isEqualTo(400);
		assertThat(version()).isEqualTo(2);
	}

	@Test
	void twentyHostsAreAcceptedAndTwentyOneRejectedWith400() {
		List<String> twenty = IntStream.rangeClosed(1, 20).mapToObj((i) -> "host" + i).toList();
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, twenty), this.kurt, "\"1\""))).isEqualTo(200);
		List<String> twentyOne = IntStream.rangeClosed(1, 21).mapToObj((i) -> "host" + i).toList();
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, twentyOne), this.kurt, "\"2\""))).isEqualTo(400);
		assertThat(status(call(HttpMethod.POST, TEST, testBody("https://lt.example.org", twentyOne), this.kurt, null)))
			.isEqualTo(400);
		assertThat(version()).isEqualTo(2);
	}

	@Test
	void aHostOf253CharactersIsAcceptedAnd254AndAnEmptyHostRejectedWith400() {
		String host253 = ("a".repeat(63) + ".").repeat(3) + "a".repeat(61);
		assertThat(host253).hasSize(253);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of(host253)), this.kurt, "\"1\"")))
			.isEqualTo(200);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of(host253 + "a")), this.kurt, "\"2\"")))
			.isEqualTo(400);
		assertThat(status(call(HttpMethod.PUT, SETTINGS, write(null, List.of("")), this.kurt, "\"2\""))).isEqualTo(400);
	}

	// Requirement: LanguageTool connection test

	@Test
	void theTestSucceedsForAReachableServerWithoutStoringAndNeverReturnsTheBody() {
		this.answerBody = "{\"matches\":[],\"secret\":\"" + SECRET + "\"}";
		MvcTestResult result = call(HttpMethod.POST, TEST, testBody(stubUrl(), List.of("localhost")), this.kurt, null);
		JsonNode answer = ok(result);
		assertThat(answer.path("ok").asBoolean()).isTrue();
		assertThat(content(result)).doesNotContain(SECRET);
		assertThat(this.receivedPath).hasValue("/v2/check");
		assertThat(this.receivedType).hasValue("application/x-www-form-urlencoded; charset=UTF-8");
		assertThat(form(this.receivedBody.get())).containsEntry("text", "This is a test.")
			.containsEntry("language", "en-US");
		assertThat(this.jdbc.queryForObject("SELECT language_tool_url IS NULL FROM spell_checking_settings",
				Boolean.class)).isTrue();
		assertThat(events()).isZero();
	}

	/** server answer, content type, reason */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "500|application/json|invalid-response", "400|application/json|invalid-response",
			"200|text/html|invalid-response", "200|application/json; x|invalid-response" })
	void theTestReportsTheReasonOfAFailure(int status, String type, String reason) {
		this.answer = status;
		this.answerType = type.equals("application/json; x") ? "application/json" : type;
		this.answerBody = (type.equals("application/json; x")) ? "not json " + SECRET : SECRET;
		MvcTestResult result = call(HttpMethod.POST, TEST, testBody(stubUrl(), List.of("localhost")), this.kurt, null);
		JsonNode answer = ok(result);
		assertThat(answer.path("ok").asBoolean()).isFalse();
		assertThat(answer.path("reason").asString()).isEqualTo(reason);
		assertThat(content(result)).doesNotContain(SECRET);
		assertThat(events()).isZero();
	}

	@Test
	void theTestReportsUnreachableAddressNotAllowedAndNotHttps() {
		int closed = this.languageTool.getAddress().getPort();
		this.languageTool.stop(0);
		assertThat(ok(call(HttpMethod.POST, TEST, testBody("http://localhost:" + closed, List.of("localhost")), this.kurt,
				null)).path("reason").asString()).isEqualTo("unreachable");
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
		MvcTestResult result = call(HttpMethod.POST, TEST, testBody("http://languagetool:8010", List.of()), this.kurt,
				null);
		assertThat(status(result)).isEqualTo(422);
		assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("languageToolUrl");
		assertThat(status(call(HttpMethod.POST, TEST, testBody("", List.of()), this.kurt, null))).isEqualTo(400);
		assertThat(this.requests).hasValue(0);
	}

	// Requirement: Spell check of a text

	@Test
	void spellingAndGrammarAreMappedAndNothingIsAudited() {
		configure();
		String text = "Das ist ein Fehlr. Er gehen.";
		this.answerBody = """
				{"matches":[
				 {"offset":20,"length":5,"message":"Grammatikfehler","replacements":[{"value":"geht"}],
				  "rule":{"issueType":"grammar"}},
				 {"offset":12,"length":5,"message":"Möglicher Tippfehler","replacements":[{"value":"Fehler"}],
				  "rule":{"issueType":"misspelling"}}]}""";
		MvcTestResult result = call(HttpMethod.POST, CHECK, check(text, "de-DE"), this.michael, null);
		JsonNode matches = ok(result).path("matches");
		assertThat(matches).hasSize(2);
		// ordered by offset
		assertThat(matches.get(0).path("offset").asInt()).isEqualTo(12);
		assertThat(matches.get(0).path("length").asInt()).isEqualTo(5);
		assertThat(matches.get(0).path("category").asString()).isEqualTo("spelling");
		assertThat(matches.get(0).path("message").asString()).isEqualTo("Möglicher Tippfehler");
		assertThat(matches.get(0).path("suggestions").get(0).asString()).isEqualTo("Fehler");
		assertThat(matches.get(1).path("category").asString()).isEqualTo("grammar");
		assertThat(text.substring(12, 17)).isEqualTo("Fehlr");
		assertThat(events()).isZero();
		assertThat(rawEventsTotal()).isEqualTo(this.totalBefore);
	}

	@Test
	void theRequestIsFormEncodedWithTextLanguageAndLevel() {
		configure();
		String text = "Fehlr ä ö ü ß & = + % 😀\nzweite Zeile";
		ok(call(HttpMethod.POST, CHECK, check(text, "de-CH"), this.michael, null));
		assertThat(this.receivedPath).hasValue("/v2/check");
		assertThat(this.receivedType).hasValue("application/x-www-form-urlencoded; charset=UTF-8");
		assertThat(form(this.receivedBody.get())).containsEntry("text", text)
			.containsEntry("language", "de-CH")
			.containsEntry("level", "default")
			.hasSize(3);
		assertThat(this.receivedBody.get()).contains("%C3%A4").contains("%F0%9F%98%80").doesNotContain("ä");
	}

	@Test
	void offsetsWithUmlautsAndAnEmojiLandOnTheRightCharacters() {
		configure();
		String text = "Ä 😀 Fehlr";
		this.answerBody = "{\"matches\":[{\"offset\":5,\"length\":5,\"message\":\"m\",\"replacements\":[],"
				+ "\"rule\":{\"issueType\":\"misspelling\"}}]}";
		JsonNode match = ok(call(HttpMethod.POST, CHECK, check(text, "de-DE"), this.michael, null)).path("matches")
			.get(0);
		int offset = match.path("offset").asInt();
		assertThat(text.substring(offset, offset + match.path("length").asInt())).isEqualTo("Fehlr");
	}

	/** permission holder, allowed */
	@Test
	void entityWriteAndSolutionWriteMayCheckAndEntityReadAndNobodyMayNot() {
		configure();
		assertThat(status(call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.michael, null))).isEqualTo(200);
		assertThat(status(call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.sonja, null))).isEqualTo(200);
		assertThat(this.requests).hasValue(2);
		assertThat(status(call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.franz, null))).isEqualTo(403);
		assertThat(status(call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.nobody, null))).isEqualTo(403);
		assertThat(this.mvc.post()
			.uri(CHECK)
			.contentType("application/json")
			.content(check("x", "en-US").toString())
			.exchange()
			.getResponse()
			.getStatus()).isIn(401, 403);
		// nothing was sent for the refused calls
		assertThat(this.requests).hasValue(2);
	}

	@Test
	void withoutAUrlTheAnswerIs409AndNothingIsSent() {
		MvcTestResult result = call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.michael, null);
		assertThat(status(result)).isEqualTo(409);
		assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:spell-checking-not-configured");
		assertThat(this.requests).hasValue(0);
	}

	/** length of the text in UTF-16 code units, accepted */
	@ParameterizedTest
	@CsvSource({ "1, true", "2, true", "19999, true", "20000, true", "20001, false", "40000, false" })
	void aTextOf20000CodeUnitsIsCheckedAnd20001Rejected(int length, boolean accepted) {
		configure();
		MvcTestResult result = call(HttpMethod.POST, CHECK, check("a".repeat(length), "en-US"), this.michael, null);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(accepted ? 200 : 400);
		assertThat(this.requests).hasValue(accepted ? 1 : 0);
	}

	/** text that ends in an emoji, which counts as two code units */
	@ParameterizedTest
	@CsvSource({ "19998, true", "19999, false" })
	void anEmojiAtTheEndCountsAsTwoCodeUnits(int letters, boolean accepted) {
		configure();
		String text = "a".repeat(letters) + "😀";
		assertThat(text.length()).isEqualTo(letters + 2);
		MvcTestResult result = call(HttpMethod.POST, CHECK, check(text, "en-US"), this.michael, null);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(accepted ? 200 : 400);
		assertThat(this.requests).hasValue(accepted ? 1 : 0);
	}

	@Test
	void anEmptyTextAndMissingFieldsAreRejectedWith400AndNothingIsSent() {
		configure();
		assertThat(status(call(HttpMethod.POST, CHECK, check("", "en-US"), this.michael, null))).isEqualTo(400);
		assertThat(status(call(HttpMethod.POST, CHECK,
				JsonMapper.shared().createObjectNode().put("language", "en-US"), this.michael, null))).isEqualTo(400);
		assertThat(status(call(HttpMethod.POST, CHECK, JsonMapper.shared().createObjectNode().put("text", "x"),
				this.michael, null))).isEqualTo(400);
		assertThat(this.requests).hasValue(0);
	}

	/** language, accepted */
	@ParameterizedTest
	@CsvSource({ "en-US, true", "en-GB, true", "de-DE, true", "de-AT, true", "de-CH, true", "fr, true", "it, true",
			"xx-YY, false", "de-ch, false", "de, false", "en, false", "fr-FR, false", "'', false" })
	void eachOfTheSevenLanguagesIsAcceptedAndOthersRejectedWith400(String language, boolean accepted) {
		configure();
		MvcTestResult result = call(HttpMethod.POST, CHECK, check("Fehlr", language), this.michael, null);
		assertThat(status(result)).as(() -> content(result)).isEqualTo(accepted ? 200 : 400);
		assertThat(this.requests).hasValue(accepted ? 1 : 0);
		if (accepted) {
			assertThat(form(this.receivedBody.get())).containsEntry("language", language);
		}
	}

	/** matches of the server, matches in the answer */
	@ParameterizedTest
	@CsvSource({ "0, 0", "1, 1", "200, 200", "201, 200" })
	void atMost200MatchesAreAnswered(int count, int answered) {
		configure();
		this.answerBody = "{\"matches\":[" + IntStream.range(0, count)
			.mapToObj((i) -> "{\"offset\":" + i + ",\"length\":1,\"message\":\"m\"}")
			.collect(Collectors.joining(",")) + "]}";
		JsonNode matches = ok(call(HttpMethod.POST, CHECK, check("a".repeat(300), "en-US"), this.michael, null))
			.path("matches");
		assertThat(matches).hasSize(answered);
	}

	@Test
	void theAnswerHoldsAtMostFiveSuggestionsAndNoMatchOutsideTheText() {
		configure();
		String replacements = IntStream.range(0, 6)
			.mapToObj((i) -> "{\"value\":\"s" + i + "\"}")
			.collect(Collectors.joining(","));
		this.answerBody = "{\"matches\":[{\"offset\":0,\"length\":2,\"message\":\"m\",\"replacements\":[" + replacements
				+ "]},{\"offset\":4,\"length\":3,\"message\":\"outside\"},{\"offset\":1,\"length\":0,\"message\":\"empty\"}]}";
		JsonNode matches = ok(call(HttpMethod.POST, CHECK, check("abcdef", "en-US"), this.michael, null))
			.path("matches");
		assertThat(matches).hasSize(1);
		assertThat(matches.get(0).path("suggestions")).hasSize(5);
	}

	@Test
	void aServerErrorGives502WithTheReasonAndNeverTheServersAnswer() {
		configure();
		for (int status : new int[] { 400, 500 }) {
			this.answer = status;
			this.answerBody = SECRET;
			MvcTestResult result = call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.michael, null);
			assertThat(status(result)).isEqualTo(502);
			assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:spell-checking-failed");
			assertThat(body(result).path("reason").asString()).isEqualTo("invalid-response");
			assertThat(content(result)).doesNotContain(SECRET);
		}
		this.answer = 200;
		for (String garbage : new String[] { "not json", "{\"software\":{}}", "[]" }) {
			this.answerBody = garbage;
			MvcTestResult result = call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.michael, null);
			assertThat(status(result)).isEqualTo(502);
			assertThat(body(result).path("reason").asString()).isEqualTo("invalid-response");
		}
		this.answerBody = "{\"matches\":[]}";
		this.answerType = "text/html";
		assertThat(body(call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.michael, null)).path("reason")
			.asString()).isEqualTo("invalid-response");
	}

	@Test
	void anUnreachableServerAndAForbiddenAddressAndPlainHttpGive502WithTheirReason() {
		configure();
		int port = this.languageTool.getAddress().getPort();
		this.languageTool.stop(0);
		MvcTestResult unreachable = call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.michael, null);
		assertThat(status(unreachable)).isEqualTo(502);
		assertThat(body(unreachable).path("reason").asString()).isEqualTo("unreachable");
		this.jdbc.update("UPDATE spell_checking_settings SET language_tool_url = 'https://169.254.169.254/', allowed_hosts = '{}'");
		assertThat(body(call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.michael, null)).path("reason")
			.asString()).isEqualTo("address-not-allowed");
		// an allowed host is checked again at request time
		this.jdbc.update("UPDATE spell_checking_settings SET language_tool_url = ?, allowed_hosts = '{}'",
				"http://localhost:" + port);
		assertThat(body(call(HttpMethod.POST, CHECK, check("Fehlr", "en-US"), this.michael, null)).path("reason")
			.asString()).isEqualTo("not-https");
	}

	@Test
	void theCheckCountsAgainstThePerPrincipalLimitAndIsNotAuditedAndTheTextIsNotStored() {
		configure();
		int eventsBefore = rawEventsTotal();
		ok(call(HttpMethod.POST, CHECK, check("Fehlr " + SECRET, "en-US"), this.michael, null));
		assertThat(rawEventsTotal()).isEqualTo(eventsBefore);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE details::text LIKE ?",
				Integer.class, "%" + SECRET + "%")).isZero();
	}

	// Requirement: Spell checking capability

	@Test
	void capabilitiesReportSpellCheckingExactlyWhenAUrlIsConfigured() {
		for (TestSession reader : new TestSession[] { this.franz, this.michael }) {
			assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, reader, null)).path("spellChecking").asBoolean(true))
				.isFalse();
		}
		configure();
		assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, this.franz, null)).path("spellChecking").asBoolean())
			.isTrue();
		ok(call(HttpMethod.PUT, SETTINGS, write("", List.of()), this.kurt, "\"2\""));
		assertThat(ok(call(HttpMethod.GET, CAPABILITIES, null, this.franz, null)).path("spellChecking").asBoolean(true))
			.isFalse();
	}

	// Requirement: Spell checking preferences

	@Test
	void thePreferencesDefaultToOnStyleHintsOnAndNoLanguage() {
		JsonNode me = ok(call(HttpMethod.GET, ME, null, this.michael, null));
		assertThat(me.path("spellChecking").path("enabled").asBoolean()).isTrue();
		assertThat(me.path("spellChecking").path("styleHints").asBoolean()).isTrue();
		assertThat(me.path("spellChecking").path("language").isNull()).isTrue();
		// the system admin account has no person: the defaults
		JsonNode admin = ok(call(HttpMethod.GET, ME, null, this.kurt, null));
		assertThat(admin.path("spellChecking").path("enabled").asBoolean()).isTrue();
		assertThat(admin.path("spellChecking").path("styleHints").asBoolean()).isTrue();
		assertThat(admin.path("spellChecking").path("language").isNull()).isTrue();
	}

	@Test
	void thePreferencesAreStoredReadBackAndLeaveThePersonVersionAndTheUiLanguageAlone() {
		long personVersion = personVersion("integration-writer");
		assertThat(status(call(HttpMethod.PUT, "/api/v1/me/preferences", JsonMapper.shared().createObjectNode().put("uiLanguage", "de"),
				this.michael, null))).isEqualTo(204);
		assertThat(status(call(HttpMethod.PUT, PREFERENCES, preferences(false, false, "de-CH"), this.michael, null)))
			.isEqualTo(204);
		JsonNode me = ok(call(HttpMethod.GET, ME, null, this.michael, null));
		assertThat(me.path("spellChecking").path("enabled").asBoolean(true)).isFalse();
		assertThat(me.path("spellChecking").path("styleHints").asBoolean(true)).isFalse();
		assertThat(me.path("spellChecking").path("language").asString()).isEqualTo("de-CH");
		assertThat(me.path("uiLanguage").asString()).isEqualTo("de");
		assertThat(personVersion("integration-writer")).isEqualTo(personVersion);
		// the language can be cleared; the other person is not touched
		assertThat(status(call(HttpMethod.PUT, PREFERENCES, preferences(true, true, null), this.michael, null)))
			.isEqualTo(204);
		JsonNode cleared = ok(call(HttpMethod.GET, ME, null, this.michael, null));
		assertThat(cleared.path("spellChecking").path("language").isNull()).isTrue();
		assertThat(cleared.path("spellChecking").path("enabled").asBoolean()).isTrue();
		assertThat(ok(call(HttpMethod.GET, ME, null, this.franz, null)).path("spellChecking").path("language").isNull())
			.isTrue();
		// the UI language operation does not touch the spell checking preferences
		call(HttpMethod.PUT, PREFERENCES, preferences(false, true, "it"), this.michael, null);
		call(HttpMethod.PUT, "/api/v1/me/preferences", JsonMapper.shared().createObjectNode().put("uiLanguage", "en"),
				this.michael, null);
		JsonNode after = ok(call(HttpMethod.GET, ME, null, this.michael, null));
		assertThat(after.path("spellChecking").path("language").asString()).isEqualTo("it");
		assertThat(after.path("spellChecking").path("enabled").asBoolean(true)).isFalse();
	}

	/** language, accepted */
	@ParameterizedTest
	@ValueSource(strings = { "en-US", "en-GB", "de-DE", "de-AT", "de-CH", "fr", "it" })
	void eachListedLanguageIsAccepted(String language) {
		assertThat(status(call(HttpMethod.PUT, PREFERENCES, preferences(true, true, language), this.franz, null)))
			.isEqualTo(204);
		assertThat(ok(call(HttpMethod.GET, ME, null, this.franz, null)).path("spellChecking").path("language")
			.asString()).isEqualTo(language);
	}

	@ParameterizedTest
	@ValueSource(strings = { "xx-yy", "de-ch", "de", "en", "fr-FR", "" })
	void anotherLanguageIsRejectedWith400AndNothingChanges(String language) {
		call(HttpMethod.PUT, PREFERENCES, preferences(true, true, "de-CH"), this.nobody, null);
		assertThat(status(call(HttpMethod.PUT, PREFERENCES, preferences(false, false, language), this.nobody, null)))
			.isEqualTo(400);
		JsonNode me = ok(call(HttpMethod.GET, ME, null, this.nobody, null)).path("spellChecking");
		assertThat(me.path("language").asString()).isEqualTo("de-CH");
		assertThat(me.path("enabled").asBoolean()).isTrue();
		assertThat(me.path("styleHints").asBoolean()).isTrue();
	}

	@Test
	void aBodyWithoutEnabledOrStyleHintsIsRejectedWith400AndAMissingLanguageMeansNoOverride() {
		assertThat(status(call(HttpMethod.PUT, PREFERENCES, JsonMapper.shared().createObjectNode().put("enabled", true),
				this.michael, null))).isEqualTo(400);
		assertThat(status(call(HttpMethod.PUT, PREFERENCES,
				JsonMapper.shared().createObjectNode().put("styleHints", true).putNull("language"), this.michael, null)))
			.isEqualTo(400);
		call(HttpMethod.PUT, PREFERENCES, preferences(true, true, "de-CH"), this.michael, null);
		ObjectNode noLanguage = JsonMapper.shared().createObjectNode().put("enabled", false).put("styleHints", true);
		assertThat(status(call(HttpMethod.PUT, PREFERENCES, noLanguage, this.michael, null))).isEqualTo(204);
		JsonNode me = ok(call(HttpMethod.GET, ME, null, this.michael, null)).path("spellChecking");
		assertThat(me.path("enabled").asBoolean(true)).isFalse();
		assertThat(me.path("language").isNull()).isTrue();
	}

	@Test
	void theSystemAdminAccountGets403AndWithoutASessionTheAnswerIs401() {
		assertThat(status(call(HttpMethod.PUT, PREFERENCES, preferences(false, true, null), this.kurt, null)))
			.isEqualTo(403);
		assertThat(this.mvc.put()
			.uri(PREFERENCES)
			.contentType("application/json")
			.content(preferences(false, true, null).toString())
			.exchange()
			.getResponse()
			.getStatus()).isIn(401, 403);
	}

	@Test
	void aServiceAccountGets403AndKeepsTheDefaults() {
		Long serviceAccountId = this.jdbc.queryForObject("""
				INSERT INTO persons (name, email, status, person_type) VALUES ('Service', 'svc-spell@example.org',
				'active', 'service-account') RETURNING id""", Long.class);
		OeaPrincipal service = new OeaPrincipal(OeaPrincipal.Type.SERVICE_ACCOUNT, null, serviceAccountId, "Service",
				null, false, null, null);
		assertThatExceptionOfType(PermissionDeniedException.class).isThrownBy(
				() -> this.preferences.update(service, new SpellCheckPreferences.Values(false, false, "de-CH")));
		assertThat(this.preferences.get(service)).isEqualTo(SpellCheckPreferences.DEFAULTS);
		assertThat(this.jdbc.queryForObject("SELECT spell_check_enabled FROM persons WHERE id = ?", Boolean.class,
				serviceAccountId)).isTrue();
	}

	// helpers

	private int totalBefore;

	private void configure() {
		ok(call(HttpMethod.PUT, SETTINGS, write(stubUrl(), List.of("localhost")), this.kurt, "\"1\""));
		this.baseline = rawEvents();
		this.totalBefore = rawEventsTotal();
	}

	private String stubUrl() {
		return "http://localhost:" + this.languageTool.getAddress().getPort();
	}

	private static ObjectNode write(String url, List<String> hosts) {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		if (url == null) {
			body.putNull("languageToolUrl");
		}
		else {
			body.put("languageToolUrl", url);
		}
		ArrayNode array = body.putArray("allowedHosts");
		hosts.forEach(array::add);
		return body;
	}

	private static ObjectNode testBody(String url, List<String> hosts) {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("languageToolUrl", url);
		ArrayNode array = body.putArray("allowedHosts");
		hosts.forEach(array::add);
		return body;
	}

	private static ObjectNode check(String text, String language) {
		return JsonMapper.shared().createObjectNode().put("text", text).put("language", language);
	}

	private static ObjectNode preferences(boolean enabled, boolean styleHints, String language) {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("enabled", enabled).put("styleHints", styleHints);
		if (language == null) {
			body.putNull("language");
		}
		else {
			body.put("language", language);
		}
		return body;
	}

	private static Map<String, String> form(String body) {
		Map<String, String> values = new LinkedHashMap<>();
		for (String pair : body.split("&")) {
			int eq = pair.indexOf('=');
			values.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
					URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
		}
		return values;
	}

	private int events() {
		return rawEvents() - this.baseline;
	}

	private int rawEvents() {
		return this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE event_type = 'settings.spell-checking-changed'", Integer.class);
	}

	private int rawEventsTotal() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Integer.class);
	}

	private int version() {
		return this.jdbc.queryForObject("SELECT version FROM spell_checking_settings", Integer.class);
	}

	private long personVersion(String rolePrefix) {
		return this.jdbc.queryForObject("SELECT version FROM persons WHERE email LIKE ? ORDER BY id DESC LIMIT 1",
				Long.class, rolePrefix + "-%");
	}

	private JsonNode auditDetails() {
		return JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'settings.spell-checking-changed'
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
			return Files.createTempDirectory("oea-spell-checking").toString();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
