package io.oea.app.presence;

import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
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
 * Real clients against the started server for the tests of the presence of objects (US-168): the injected
 * clock can be moved, the sweep does not run by itself ({@code sweep-interval} of one hour) and the registry is
 * read to wait for what the server has seen. Every test class declares its own database (a dynamic property source per class keeps the contexts apart).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PresenceTestBase.ClockConfiguration.class)
@TestPropertySource(properties = { "oea.presence.sweep-interval=PT1H", "oea.collaboration.sweep-interval=PT1H",
		"oea.web.rate-limit.requests-per-minute=100000" })
abstract class PresenceTestBase {

	static final String SUBPROTOCOL = "oea.presence.v1";

	protected static final Duration TEN = Duration.ofSeconds(10);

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
	protected ObjectPresenceRegistry registry;

	@Autowired
	protected ObjectPresenceSweep sweep;

	@Autowired
	protected MutableClock clock;

	protected TestPrincipals principals;

	private final List<CollaborationClient> clients = new ArrayList<>();

	@BeforeEach
	void fixtures() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
	}

	@AfterEach
	void closeClients() {
		this.clients.forEach(CollaborationClient::close);
		this.clients.clear();
		await("connections closed", () -> this.registry.connections().isEmpty());
	}

	protected TestSession person(String role) {
		return current(this.principals.personWithIdpRole(role));
	}

	protected TestSession viewer() {
		return person("viewer");
	}

	protected TestSession portalReader() {
		return person("portal-reader");
	}

	/** A session is stored with the time of the database; it is active now, whatever the clock of the test says. */
	protected TestSession current(TestSession session) {
		this.jdbc.update("UPDATE sessions SET authenticated_at = ?, last_activity_at = ? WHERE id = ?",
				java.sql.Timestamp.from(this.clock.instant()), java.sql.Timestamp.from(this.clock.instant()),
				session.sessionId());
		return session;
	}

	protected long personId(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class, session.sessionId());
	}

	// objects

	protected int entity() {
		viewer();
		UUID type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, "Presence Type " + UUID.randomUUID());
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, type, "Entity " + UUID.randomUUID());
	}

	protected void deleteEntity(int id) {
		this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE id = ?", id);
	}

	protected UUID catalog(String scope, TestSession owner) {
		UUID type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, "Catalog Type " + UUID.randomUUID());
		long person = personId(owner);
		return this.jdbc.queryForObject("""
				INSERT INTO catalogs (name, primary_metatype_id, scope, created_by, last_modified_by)
				VALUES (?, ?, ?, ?, ?) RETURNING id""", UUID.class, "Catalog " + UUID.randomUUID(), type, scope, person,
				person);
	}

	protected UUID dashboard(String scope, TestSession owner) {
		long person = personId(owner);
		return this.jdbc.queryForObject("""
				INSERT INTO dashboards (name, scope, owner_id, created_by, updated_by) VALUES (?, ?, ?, ?, ?)
				RETURNING id""", UUID.class, "Dashboard " + UUID.randomUUID(), scope, person, person, person);
	}

	protected UUID solution() {
		viewer();
		return this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by)
				SELECT gen_random_uuid(), ?, min(id), min(id) FROM persons RETURNING id""", UUID.class,
				"Solution " + UUID.randomUUID());
	}

	/** A string property with the roles that read it; {@code mode} is role-restricted or connection-scoped. */
	protected UUID property(String mode, String... readRoles) {
		String suffix = UUID.randomUUID().toString().replace("-", "");
		UUID scoping = "connection-scoped".equals(mode)
				? this.jdbc.queryForObject("""
						INSERT INTO metatypes (config_id, name, is_connection)
						SELECT id, ?, true FROM metamodel_configurations LIMIT 1 RETURNING id""", UUID.class,
						"Scoping " + suffix.substring(0, 8)) : null;
		UUID id = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode,
				                                  scoping_connection_type_id)
				VALUES (?, ?, 'string', ?, ?) RETURNING id""", UUID.class, "Presence " + suffix.substring(0, 8),
				"p_" + suffix.substring(0, 20), mode, scoping);
		for (String role : readRoles) {
			this.jdbc.update("INSERT INTO property_visibility_roles (property_def_id, role_id, access) VALUES (?, ?, 'read')",
					id, role);
		}
		return id;
	}

	protected static void focus(CollaborationClient client, String field) {
		client.send("{\"type\":\"focus\",\"field\":" + ((field == null) ? "null" : "\"" + field + "\"") + "}");
	}

	/** The next focus message; null when none arrives within a short time (other messages are skipped). */
	protected static JsonNode focusWithin(CollaborationClient client, Duration within) {
		long end = System.nanoTime() + within.toNanos();
		while (System.nanoTime() < end) {
			JsonNode message = client.next(Duration.ofMillis(50));
			if (message != null && "focus".equals(message.path("type").asString())) {
				return message;
			}
		}
		return null;
	}

	protected static JsonNode focusOf(CollaborationClient client) {
		JsonNode message = focusWithin(client, TEN);
		if (message == null) {
			throw new AssertionError("no focus message");
		}
		return message;
	}

	// connections

	protected static String path(ObjectKey key) {
		return switch (key.room()) {
			case ENTITY -> "/entities/" + key.number() + "/presence";
			case CATALOG -> "/catalogs/" + key.id() + "/presence";
			case DASHBOARD -> "/views/dashboards/" + key.id() + "/presence";
			case SOLUTION_ENTITY -> "/solutions/" + key.id() + "/entities/" + key.number() + "/presence";
		};
	}

	protected Options options(ObjectKey key, TestSession session) {
		return Options.ofPath(this.port, path(key), (session == null) ? null : session.token(), SUBPROTOCOL);
	}

	protected CollaborationClient join(ObjectKey key, TestSession session) {
		CollaborationClient client = CollaborationClient.connect(options(key, session));
		this.clients.add(client);
		return client;
	}

	protected CollaborationClient joinAndWelcome(ObjectKey key, TestSession session) {
		CollaborationClient client = join(key, session);
		client.next("welcome");
		return client;
	}

	/** Waits until the condition holds; the server handles frames on its own threads. */
	protected static void await(String what, BooleanSupplier condition) {
		long end = System.nanoTime() + TEN.toNanos();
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

	/** Moves the clock, lets every client send a pong (a frame at the new time), then runs the sweep. */
	protected void step(Duration by, CollaborationClient... live) {
		this.clock.advance(by);
		for (CollaborationClient client : live) {
			client.pong();
		}
		awaitFramesAtNow();
		this.sweep.sweep();
	}

	protected static UUID participantId(JsonNode welcome) {
		return UUID.fromString(welcome.path("self").path("participantId").asString());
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
