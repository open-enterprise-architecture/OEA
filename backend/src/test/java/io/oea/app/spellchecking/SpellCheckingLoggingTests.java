package io.oea.app.spellchecking;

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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The checked text and the answer of the server are never logged (design D2 of us-082-spell-checking), also with
 * the root logger at DEBUG: the wire and header loggers of the HttpClient stay at WARN, and a failure logs only
 * its reason.
 */
// MockMvc prints the exchanges of the test itself at DEBUG; that is not the application
@SpringBootTest(properties = { "logging.level.root=DEBUG", "logging.level.org.springframework.test.web.servlet=INFO" })
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SpellCheckingLoggingTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String TEXT = "Zebrafisch-Geheimtext Fehlr";

	private static final String ANSWER_SECRET = "Antwort-Geheimnis";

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

	@Test
	void neitherTheTextNorTheAnswerIsLoggedAndAFailureLogsOnlyItsReason(CapturedOutput output) throws IOException {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession kurt = principals.systemAdmin();
		TestSession michael = principals.personWithIdpRole("integration-writer");
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		int[] status = { 200 };
		server.createContext("/", (exchange) -> {
			exchange.getRequestBody().readAllBytes();
			byte[] body = ("{\"matches\":[{\"offset\":0,\"length\":3,\"message\":\"" + ANSWER_SECRET
					+ "\",\"replacements\":[{\"value\":\"" + ANSWER_SECRET + "\"}]}]}").getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status[0], body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		try {
			// the DEBUG level of the root logger is on, so the wire loggers would log if they were not capped
			assertThat(LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).isDebugEnabled()).isTrue();
			assertThat(LoggerFactory.getLogger("org.apache.hc.client5.http.wire").isDebugEnabled()).isFalse();
			assertThat(LoggerFactory.getLogger("org.apache.hc.client5.http.headers").isDebugEnabled()).isFalse();
			String url = "http://localhost:" + server.getAddress().getPort();
			assertThat(call(HttpMethod.PUT, "/api/v1/admin/spell-checking",
					"{\"languageToolUrl\":\"" + url + "\",\"allowedHosts\":[\"localhost\"]}", kurt, "\"1\"")
				.getResponse()
				.getStatus()).isEqualTo(200);
			String request = "{\"text\":\"" + TEXT + "\",\"language\":\"de-DE\"}";
			MvcTestResult ok = call(HttpMethod.POST, "/api/v1/documentation/spell-check", request, michael, null);
			assertThat(ok.getResponse().getStatus()).isEqualTo(200);
			status[0] = 500;
			MvcTestResult failed = call(HttpMethod.POST, "/api/v1/documentation/spell-check", request, michael, null);
			assertThat(failed.getResponse().getStatus()).isEqualTo(502);
			MvcTestResult test = call(HttpMethod.POST, "/api/v1/admin/spell-checking/test",
					"{\"languageToolUrl\":\"" + url + "\",\"allowedHosts\":[\"localhost\"]}", kurt, null);
			assertThat(test.getResponse().getStatus()).isEqualTo(200);
		}
		finally {
			server.stop(0);
		}
		String log = output.getAll();
		assertThat(log).contains("DEBUG");
		assertThat(log).doesNotContain("Zebrafisch").doesNotContain(ANSWER_SECRET).doesNotContain("Geheimtext");
		assertThat(log).contains("LanguageTool check failed: invalid-response");
	}

	private MvcTestResult call(HttpMethod method, String path, String body, TestSession session, String ifMatch) {
		var request = this.mvc.method(method)
			.uri(java.net.URI.create(path))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json")
			.content(body);
		if (ifMatch != null) {
			request = request.header("If-Match", ifMatch);
		}
		return request.exchange();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-spell-logging").toString();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
