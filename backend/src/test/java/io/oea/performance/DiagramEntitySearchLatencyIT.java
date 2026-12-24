package io.oea.performance;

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
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * REQ-145 AC3 and the requirement "Latency of the entity search" (us-171-stencil-list D1): with
 * 10,000 applications, 20 searches for "auth" restricted to the metatype with a page of 8 answer
 * within 300 ms at the 95th percentile, and the search of an exact name does as well.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DiagramEntitySearchLatencyIT {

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

	@Test
	void searchOfThePopupOverTenThousandApplicationsWithin300Milliseconds() {
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		TestSession anna = principals.personWithIdpRole("solution-architect");
		long annaId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				anna.sessionId());
		UUID application = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation)
				VALUES ('00000000-0000-0000-0000-000000000001', ?, 'AP') RETURNING id""", UUID.class,
				"Application " + UUID.randomUUID().toString().substring(0, 8));
		UUID viewpoint = this.jdbc.queryForObject("""
				INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), ?, 'bpmn2', ?)
				RETURNING id""", UUID.class, "Applications " + UUID.randomUUID(), annaId);
		this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", viewpoint,
				application);
		// 10,000 applications, of which 1,000 have "auth" in their name
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?, CASE WHEN g % 10 = 0 THEN 'Auth Service ' || g ELSE 'System ' || g END, ?
				FROM generate_series(1, 10000) g""", application, annaId);
		String diagram = create(anna, viewpoint);
		String path = "/api/v1/views/diagrams/" + diagram + "/entities?q=auth&metatypeId=" + application + "&pageSize=8";
		JsonNode first = ok(call(path, anna));
		assertThat(first.path("items")).hasSize(8);
		assertThat(first.path("page").path("totalElements").asInt()).isEqualTo(1000);
		assertThat(p95(path, anna)).as("p95 of the search").isLessThan(300);
		String exact = "/api/v1/views/diagrams/" + diagram + "/entities?match=exact&q=auth%20service%2010&metatypeId="
				+ application + "&pageSize=8";
		assertThat(ok(call(exact, anna)).path("items")).hasSize(1);
		assertThat(p95(exact, anna)).as("p95 of the check of the name").isLessThan(300);
	}

	private long p95(String path, TestSession session) {
		List<Long> millis = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			long started = System.nanoTime();
			ok(call(path, session));
			millis.add((System.nanoTime() - started) / 1_000_000);
		}
		Collections.sort(millis);
		System.out.println("diagram entity search " + path.substring(path.indexOf('?')) + ": " + millis + " ms");
		return millis.get(18);
	}

	private String create(TestSession session, UUID viewpoint) {
		MvcTestResult result = this.mvc.post()
			.uri("/api/v1/diagrams")
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.contentType("application/json")
			.content("{\"name\": \"Latency " + UUID.randomUUID() + "\", \"viewpointId\": \"" + viewpoint + "\"}")
			.exchange();
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return JsonMapper.shared().readTree(content(result)).path("id").asString();
	}

	private MvcTestResult call(String path, TestSession session) {
		return this.mvc.get()
			.uri(java.net.URI.create(path))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.exchange();
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return JsonMapper.shared().readTree(content(result));
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-diagram-search-latency").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
