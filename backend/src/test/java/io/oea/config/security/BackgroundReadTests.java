package io.oea.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import io.oea.testsupport.time.MutableClock;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Spec identity/sessions, requirement "Background reads are no activity" (US-167 AC9; design D5 of
 * us-167-live-views): a request marked {@code OEA-Background: true} is authenticated and counted like any
 * other, but does not move the activity of the session; any other value of the header, and no header,
 * does. The request limit of this context is 5 per minute.
 */
@SpringBootTest(properties = "oea.web.rate-limit.requests-per-minute=5")
@AutoConfigureMockMvc
@Import(BackgroundReadTests.ClockConfiguration.class)
class BackgroundReadTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", BackgroundReadTests::tokenFile);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private static String tokenFile() {
		try {
			return Files.createTempDirectory("oea-background").resolve("setup-token").toString();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MutableClock clock;

	private TestPrincipals principals;

	@BeforeEach
	void principals() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
	}

	/** A session whose last activity is now by the clock of the test. */
	private TestSession session() {
		TestSession session = this.principals.personWithIdpRole("viewer");
		this.jdbc.update("UPDATE sessions SET authenticated_at = ?, last_activity_at = ?, absolute_expires_at = ? WHERE id = ?",
				Timestamp.from(this.clock.instant()), Timestamp.from(this.clock.instant()),
				Timestamp.from(this.clock.instant().plus(Duration.ofHours(12))), session.sessionId());
		return session;
	}

	private Instant lastActivity(TestSession session) {
		return this.jdbc.queryForObject("SELECT last_activity_at FROM sessions WHERE id = ?", Timestamp.class,
				session.sessionId()).toInstant();
	}

	private MvcTestResult read(TestSession session, String header) {
		var request = this.mvc.get().uri("/api/v1/catalogs").cookie(new Cookie(SessionCookie.NAME, session.token()));
		if (header != null) {
			request = request.header("OEA-Background", header);
		}
		return request.exchange();
	}

	@Test
	void backgroundReadKeepsTheLastActivity() {
		TestSession session = session();
		Instant before = lastActivity(session);
		this.clock.advance(Duration.ofSeconds(61));
		assertThat(read(session, "true")).hasStatus(HttpStatus.OK);
		assertThat(lastActivity(session)).isEqualTo(before);
	}

	/** US-168, requirement "Limits of presence": a client reconnects its presence without user input. */
	@ParameterizedTest
	@ValueSource(strings = { "/api/v1/entities/1/presence", "/api/v1/catalogs/00000000-0000-4000-8000-000000000001/presence",
			"/api/v1/views/dashboards/00000000-0000-4000-8000-000000000001/presence",
			"/api/v1/solutions/00000000-0000-4000-8000-000000000001/entities/1/presence" })
	void presenceHandshakeKeepsTheLastActivity(String path) {
		TestSession session = session();
		Instant before = lastActivity(session);
		this.clock.advance(Duration.ofSeconds(61));
		assertThat(this.mvc.get().uri(path).cookie(new Cookie(SessionCookie.NAME, session.token())).exchange())
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(lastActivity(session)).isEqualTo(before);
	}

	@Test
	void requestWithoutTheHeaderMovesTheLastActivity() {
		TestSession session = session();
		Instant before = lastActivity(session);
		this.clock.advance(Duration.ofSeconds(61));
		assertThat(read(session, null)).hasStatus(HttpStatus.OK);
		assertThat(lastActivity(session)).isAfter(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "false", "1", "TRUE", "True", "yes", "", " true", "true " })
	void anyOtherValueOfTheHeaderMovesTheLastActivity(String value) {
		TestSession session = session();
		Instant before = lastActivity(session);
		this.clock.advance(Duration.ofSeconds(61));
		assertThat(read(session, value)).hasStatus(HttpStatus.OK);
		assertThat(lastActivity(session)).as("value '" + value + "'").isAfter(before);
	}

	@Test
	void expiredSessionIsRefusedAlsoForABackgroundRead() {
		TestSession session = session();
		// the idle timeout is 30 minutes: 29:59 is accepted, 30:00 is not
		this.clock.advance(Duration.ofMinutes(30).minusSeconds(1));
		assertThat(read(session, "true")).hasStatus(HttpStatus.OK);
		this.clock.advance(Duration.ofSeconds(1));
		assertThat(read(session, "true")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void unattendedPageEndsWithTheIdleTimeoutAndAnActivePageDoesNot() {
		TestSession unattended = session();
		TestSession active = session();
		for (int minute = 0; minute < 31; minute++) {
			this.clock.advance(Duration.ofMinutes(1));
			// the live reads and the polls of the bell, every minute
			read(unattended, "true");
			if (minute == 20) {
				assertThat(read(active, null)).hasStatus(HttpStatus.OK);
			}
		}
		assertThat(read(unattended, "true")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(read(active, "true")).hasStatus(HttpStatus.OK);
	}

	@Test
	void backgroundReadsCountForTheRateLimit() {
		TestSession session = session();
		for (int i = 0; i < 5; i++) {
			assertThat(read(session, "true")).hasStatus(HttpStatus.OK);
		}
		assertThat(read(session, "true")).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfiguration {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock();
		}

	}

}
