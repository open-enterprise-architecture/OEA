package io.oea.app.diagram.collaboration;

import io.oea.app.shared.CollaborationColours;

import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.time.MutableClock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Real clients against the started server for the tests of the collaboration session: the injected clock
 * can be moved, the sweep does not run by itself ({@code sweep-interval} of one hour) unless a subclass
 * says otherwise, and the registry is read to wait for what the server has seen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(CollaborationSessionTestBase.ClockConfiguration.class)
@TestPropertySource(properties = { "oea.collaboration.sweep-interval=PT1H",
		"oea.web.rate-limit.requests-per-minute=100000" })
abstract class CollaborationSessionTestBase {

	@LocalServerPort
	protected int port;

	@Autowired
	protected JdbcTemplate jdbc;

	@Autowired
	protected Sessions sessions;

	@Autowired
	protected SystemAdminAccountRepository accounts;

	@Autowired
	protected PermissionResolver permissions;

	@Autowired
	protected PresenceRegistry registry;

	@Autowired
	protected CollaborationSweep sweep;

	@Autowired
	protected MutableClock clock;

	protected TestPrincipals principals;

	protected UUID diagram;

	private final List<CollaborationClient> clients = new ArrayList<>();

	@BeforeEach
	void fixtures() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.diagram = CollaborationFixtures.diagram(this.jdbc);
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
	}

	@AfterEach
	void closeClients() {
		this.clients.forEach(CollaborationClient::close);
		this.clients.clear();
		// every test starts without connections of the previous one
		await("connections closed", () -> this.registry.connections().isEmpty());
	}

	protected TestSession viewer() {
		return current(this.principals.personWithIdpRole("viewer"));
	}

	/**
	 * Sessions are stored with the time of the database, the sessions service reads the clock of the test, which
	 * other tests have moved: the session is active now, whatever the clock says.
	 */
	protected TestSession current(TestSession session) {
		this.jdbc.update("UPDATE sessions SET authenticated_at = ?, last_activity_at = ? WHERE id = ?",
				java.sql.Timestamp.from(this.clock.instant()), java.sql.Timestamp.from(this.clock.instant()),
				session.sessionId());
		return session;
	}

	protected CollaborationClient join(TestSession session) {
		return join(session, this.diagram);
	}

	/** Opens a connection and waits for its welcome; the welcome is kept for {@link #welcome}. */
	protected CollaborationClient join(TestSession session, UUID diagramId) {
		CollaborationClient client = CollaborationClient.connect(Options.of(this.port, diagramId, session.token()));
		this.clients.add(client);
		return client;
	}

	protected CollaborationClient joinAndWelcome(TestSession session) {
		CollaborationClient client = join(session);
		client.next("welcome");
		return client;
	}

	protected long personId(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				session.sessionId());
	}

	/** A session of a person whose preferred colour index is {@code residue} (the person ID modulo 12). */
	protected TestSession personWithResidue(int residue) {
		for (int i = 0; i < 40; i++) {
			TestSession session = viewer();
			if (CollaborationColours.preferred(personId(session)) == residue) {
				return session;
			}
		}
		throw new IllegalStateException("no person with the residue " + residue);
	}

	/** Waits until the condition holds; the server handles frames on its own threads. */
	protected static void await(String what, BooleanSupplier condition) {
		long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (System.nanoTime() < end) {
			if (condition.getAsBoolean()) {
				return;
			}
			try {
				Thread.sleep(10);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(ex);
			}
		}
		throw new AssertionError("timeout waiting for: " + what);
	}

	/** Waits until the server has seen a frame of every connection at the current time of the clock. */
	protected void awaitFramesAtNow() {
		await("frames at now", () -> this.registry.connections()
			.stream()
			.allMatch((connection) -> !connection.lastFrame().isBefore(this.clock.instant())));
	}

	protected int connections() {
		return this.registry.connections().size();
	}

	protected static String selectionOf(int count) {
		List<String> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			ids.add("\"" + UUID.randomUUID() + "\"");
		}
		return "{\"type\":\"selection\",\"shapeIds\":[" + String.join(",", ids) + "]}";
	}

	protected static String type(JsonNode message) {
		return (message == null) ? "<none>" : message.path("type").asString();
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
