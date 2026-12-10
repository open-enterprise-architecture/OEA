package io.oea.config.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SecurityConfiguration;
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
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Spec platform/portal-delivery (design D5 and D7 of us-078-plantuml-drawio): the frame sources of the portal
 * policy follow the stored Draw.io editor URL, and the Draw.io viewer page has a policy of its own and may be
 * framed by its own origin, while every other page stays unframeable.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class PortalFramePolicyTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final Path PORTAL = portal();

	private static final String SETTINGS = "/api/v1/admin/diagram-rendering";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> PORTAL.getParent().resolve("setup-token").toString());
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
		registry.add("oea.portal.directory", PORTAL::toString);
		registry.add("oea.rendering.policy-refresh", () -> "1s");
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

	private TestSession kurt;

	@BeforeEach
	void instance() {
		this.kurt = new TestPrincipals(this.sessions, this.accounts, this.jdbc).systemAdmin();
		save(null);
	}

	@Test
	void withoutADrawioUrlTheFrameSourceIsSelfOnly() {
		assertThat(policy("/portal")).isEqualTo(SecurityConfiguration.PORTAL_CONTENT_SECURITY_POLICY + "; frame-src 'self'");
		assertThat(policy("/portal")).contains("frame-ancestors 'none'").doesNotContain("unsafe-eval");
	}

	@Test
	void aSavedDrawioOriginIsInTheNextResponseAndRemovedAgain() {
		assertThat(policy("/portal")).endsWith("frame-src 'self'");
		save("https://drawio.example.org/");
		assertThat(policy("/portal")).endsWith("frame-src 'self' https://drawio.example.org");
		assertThat(policy("/assets/app-abc123.js")).endsWith("frame-src 'self' https://drawio.example.org");
		save("https://drawio.example.org:8443");
		assertThat(policy("/portal")).endsWith("frame-src 'self' https://drawio.example.org:8443");
		save(null);
		assertThat(policy("/portal")).endsWith("frame-src 'self'");
	}

	@Test
	void aChangeWrittenByAnotherInstanceIsPickedUpAfterTheRefreshInterval() throws InterruptedException {
		assertThat(policy("/portal")).endsWith("frame-src 'self'");
		this.jdbc.update("UPDATE diagram_rendering_settings SET drawio_editor_url = 'https://other.example.org', "
				+ "version = version + 1");
		long deadline = System.nanoTime() + 5_000_000_000L;
		while (!policy("/portal").endsWith("https://other.example.org") && System.nanoTime() < deadline) {
			Thread.sleep(100);
		}
		assertThat(policy("/portal")).endsWith("frame-src 'self' https://other.example.org");
	}

	@Test
	void theIndexAndTheAssetsStayUnframeableAndTheApiKeepsItsPolicy() {
		save("https://drawio.example.org");
		for (String path : new String[] { "/portal", "/assets/app-abc123.js", "/favicon.svg" }) {
			MvcTestResult result = this.mvc.get().uri(path).exchange();
			assertThat(result).headers().hasValue("X-Frame-Options", "DENY");
			assertThat(result.getResponse().getHeader("Content-Security-Policy")).contains("frame-ancestors 'none'");
		}
		MvcTestResult api = this.mvc.get()
			.uri("/api/v1/me")
			.cookie(new Cookie(SessionCookie.NAME, this.kurt.token()))
			.exchange();
		assertThat(api.getResponse().getHeader("Content-Security-Policy"))
			.isEqualTo("default-src 'none'; frame-ancestors 'none'");
		assertThat(api).headers().hasValue("X-Frame-Options", "DENY");
	}

	@Test
	void theViewerPageBehindATrustedProxyHasThePolicyOfItsOwnAndMayBeFramedByItsOrigin() throws Exception {
		HttpResponse<String> page = viewer("/drawio-viewer/index.html", "https", "oea.example.org", "443");
		assertThat(page.statusCode()).isEqualTo(200);
		assertThat(page.headers().firstValue("X-Frame-Options")).hasValue("SAMEORIGIN");
		assertThat(page.headers().firstValue("Content-Security-Policy")).hasValue(
				"default-src 'none'; script-src https://oea.example.org; style-src https://oea.example.org 'unsafe-inline'; "
						+ "img-src https://oea.example.org data:; base-uri 'none'; form-action 'none'; "
						+ "frame-ancestors https://oea.example.org");
		HttpResponse<String> script = viewer("/drawio-viewer/viewer.js", "https", "oea.example.org", "8443");
		assertThat(script.headers().firstValue("Content-Security-Policy").orElse(""))
			.contains("script-src https://oea.example.org:8443;")
			.contains("frame-ancestors https://oea.example.org:8443");
		// the portal's own index stays on the portal policy through the same proxy
		HttpResponse<String> index = viewer("/portal", "https", "oea.example.org", "443");
		assertThat(index.headers().firstValue("X-Frame-Options")).hasValue("DENY");
		assertThat(index.headers().firstValue("Content-Security-Policy").orElse("")).contains("frame-ancestors 'none'");
	}

	// helpers

	private HttpResponse<String> viewer(String path, String scheme, String host, String forwardedPort) throws Exception {
		return HttpClient.newHttpClient()
			.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.port + path))
				.header("X-Forwarded-Proto", scheme)
				.header("X-Forwarded-Host", host)
				.header("X-Forwarded-Port", forwardedPort)
				.build(), HttpResponse.BodyHandlers.ofString());
	}

	private String policy(String path) {
		return this.mvc.get().uri(path).exchange().getResponse().getHeader("Content-Security-Policy");
	}

	private void save(String drawio) {
		long version = this.jdbc.queryForObject("SELECT version FROM diagram_rendering_settings", Long.class);
		String body = "{\"plantumlServerUrl\":null,\"allowedHosts\":[],\"drawioEditorUrl\":"
				+ ((drawio == null) ? "null" : "\"" + drawio + "\"") + ",\"drawioEntitySearch\":false}";
		MvcTestResult result = this.mvc.method(HttpMethod.PUT)
			.uri(URI.create(SETTINGS))
			.cookie(new Cookie(SessionCookie.NAME, this.kurt.token()))
			.header(CsrfOriginFilter.HEADER, this.kurt.csrfToken())
			.header("If-Match", "\"" + version + "\"")
			.contentType("application/json")
			.content(body)
			.exchange();
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
	}

	private static Path portal() {
		try {
			Path portal = Files.createTempDirectory("oea-portal-frames").resolve("portal");
			Files.createDirectories(portal.resolve("assets"));
			Files.createDirectories(portal.resolve("drawio-viewer"));
			Files.writeString(portal.resolve("index.html"), "<!doctype html><title>OEA portal</title>");
			Files.writeString(portal.resolve("favicon.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\"/>");
			Files.writeString(portal.resolve("assets/app-abc123.js"), "console.log('portal')");
			Files.writeString(portal.resolve("drawio-viewer/index.html"), "<!doctype html><title>viewer</title>");
			Files.writeString(portal.resolve("drawio-viewer/viewer.js"), "console.log('viewer')");
			return portal;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
