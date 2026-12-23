package io.oea.app.presence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.oea.core.catalog.CatalogStore;
import io.oea.core.entity.EntityViewStore;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

/**
 * Spec platform/presence, requirement "Withdrawn access" (US-168 AC8, REQ-197 AC4; design D2): liveness, a withdrawn
 * session, permission or object, the idle timeout, and one read per kind of object and run.
 */
class PresenceSweepTests extends PresenceTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@MockitoSpyBean
	private EntityViewStore entityStore;

	@MockitoSpyBean
	private CatalogStore catalogStore;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private int connections() {
		return this.registry.connections().size();
	}

	private void assertLeft(CollaborationClient observer, UUID participantId) {
		assertThat(observer.next("left").path("participantId").asString()).isEqualTo(participantId.toString());
	}

	// Liveness

	@Test
	void aConnectionWhoseLastFrameIs2999MsOldStaysAndOneOf3000MsIsClosedWithTimeout() {
		ObjectKey key = ObjectKey.entity(entity());
		// a client that does not read neither answers pings: a connection that is lost without a close
		CollaborationClient silent = CollaborationClient.connect(options(key, viewer()).reading(false));
		await("silent joined", () -> connections() == 1);
		UUID silentId = this.registry.connections().getFirst().participant().participantId();
		CollaborationClient alive = joinAndWelcome(key, viewer());
		alive.next("joined");

		this.clock.advance(Duration.ofMillis(2999));
		this.sweep.sweep();
		await("ping", () -> alive.pings() >= 1);
		assertThat(connections()).isEqualTo(2);
		awaitFrameOf();

		this.clock.advance(Duration.ofMillis(1));
		this.sweep.sweep();
		assertLeft(alive, silentId);
		assertThat(connections()).isEqualTo(1);
		silent.resume();
		assertThat(silent.awaitClose(TEN)).isEqualTo(1001);
		assertThat(silent.closeReason()).isEqualTo("timeout");
	}

	private void awaitFrameOf() {
		await("pong of the client", () -> this.registry.connections()
			.stream()
			.anyMatch((connection) -> connection.lastFrame().equals(this.clock.instant())));
	}

	// Withdrawn access

	@Test
	void aRevokedSessionIsClosedWith4401AndTheOthersHearOfIt() {
		ObjectKey key = ObjectKey.catalog(catalog("instance", viewer()));
		TestSession michael = viewer();
		CollaborationClient observer = joinAndWelcome(key, viewer());
		CollaborationClient revoked = join(key, michael);
		UUID id = participantId(revoked.next("welcome"));
		observer.next("joined");
		this.jdbc.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE id = ?",
				michael.sessionId());
		this.sweep.sweep();
		assertThat(revoked.awaitClose(TEN)).isEqualTo(4401);
		assertThat(revoked.closeReason()).isEqualTo("session-ended");
		assertLeft(observer, id);
		assertThat(observer.quiet(Duration.ofMillis(300))).isTrue();
	}

	@Test
	void theRevocationOfTheLastRoleWithReadPermissionClosesWith4403() {
		ObjectKey key = ObjectKey.entity(entity());
		TestSession michael = viewer();
		CollaborationClient person = joinAndWelcome(key, michael);
		this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ?", michael.sessionId());
		this.permissions.evictAll();
		this.sweep.sweep();
		assertThat(person.awaitClose(TEN)).isEqualTo(4403);
		assertThat(person.closeReason()).isEqualTo("access-withdrawn");
	}

	@Test
	void aRoleRevokedWhileAnotherRoleWithReadPermissionRemainsKeepsTheConnection() {
		ObjectKey key = ObjectKey.entity(entity());
		TestSession michael = current(this.principals.personWithIdpRoles("viewer", "enterprise-architect"));
		CollaborationClient person = joinAndWelcome(key, michael);
		this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ? AND role_id = 'viewer'",
				michael.sessionId());
		this.permissions.evictAll();
		this.sweep.sweep();
		assertThat(person.quiet(Duration.ofMillis(300))).isTrue();
		assertThat(person.closeCode()).isEqualTo(-1);
	}

	@Test
	void aDeletedEntityClosesAllItsConnectionsWith4404AndOthersStay() {
		int deleted = entity();
		CollaborationClient first = joinAndWelcome(ObjectKey.entity(deleted), viewer());
		CollaborationClient second = joinAndWelcome(ObjectKey.entity(deleted), viewer());
		CollaborationClient elsewhere = joinAndWelcome(ObjectKey.entity(entity()), viewer());
		deleteEntity(deleted);
		this.sweep.sweep();
		assertThat(first.awaitClose(TEN)).isEqualTo(4404);
		assertThat(first.closeReason()).isEqualTo("object-deleted");
		assertThat(second.awaitClose(TEN)).isEqualTo(4404);
		assertThat(elsewhere.closeCode()).isEqualTo(-1);
		assertThat(connections()).isEqualTo(1);
	}

	@Test
	void aCatalogTurnedPersonalEndsOnlyTheConnectionOfTheOneWhoMayNotReadIt() {
		TestSession owner = viewer();
		UUID catalog = catalog("instance", owner);
		ObjectKey key = ObjectKey.catalog(catalog);
		CollaborationClient mine = joinAndWelcome(key, owner);
		CollaborationClient other = joinAndWelcome(key, viewer());
		this.jdbc.update("UPDATE catalogs SET scope = 'personal' WHERE id = ?", catalog);
		this.sweep.sweep();
		assertThat(other.awaitClose(TEN)).isEqualTo(4403);
		assertThat(mine.closeCode()).isEqualTo(-1);
		assertThat(connections()).isEqualTo(1);
	}

	@Test
	void aDashboardTurnedPersonalEndsOnlyTheConnectionOfTheOneWhoMayNotReadIt() {
		TestSession owner = viewer();
		UUID dashboard = dashboard("instance", owner);
		ObjectKey key = ObjectKey.dashboard(dashboard);
		CollaborationClient mine = joinAndWelcome(key, owner);
		CollaborationClient other = joinAndWelcome(key, viewer());
		this.jdbc.update("UPDATE dashboards SET scope = 'personal' WHERE id = ?", dashboard);
		this.sweep.sweep();
		assertThat(other.awaitClose(TEN)).isEqualTo(4403);
		assertThat(mine.closeCode()).isEqualTo(-1);
	}

	@Test
	void theMarkerOfAPropertyThatTheReaderMayNotReadAnyMoreIsWithdrawnAtTheNextRun() {
		ObjectKey key = ObjectKey.solutionEntity(solution(), entity());
		UUID property = property("role-restricted", "enterprise-architect", "viewer");
		String field = "value:" + property;
		CollaborationClient kurt = joinAndWelcome(key, person("enterprise-architect"));
		CollaborationClient franz = joinAndWelcome(key, viewer());
		kurt.next("joined");
		focus(kurt, field);
		assertThat(focusOf(franz).path("field").asString()).isEqualTo(field);
		this.jdbc.update("DELETE FROM property_visibility_roles WHERE property_def_id = ? AND role_id = 'viewer'", property);
		this.permissions.evictAll();
		// the snapshot of a connection is at most 2 s old
		this.clock.advance(Duration.ofSeconds(2));
		kurt.pong();
		franz.pong();
		awaitFramesAtNow();
		this.sweep.sweep();
		JsonNode withdrawn = focusOf(franz);
		assertThat(withdrawn.path("field").isNull()).isTrue();
		assertThat(withdrawn.toString()).doesNotContain(field);
	}

	// Idle timeout

	private Instant micros() {
		return this.clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private void lastActivity(TestSession session, Instant at) {
		this.jdbc.update("UPDATE sessions SET last_activity_at = ? WHERE id = ?", Timestamp.from(at),
				session.sessionId());
	}

	private Instant lastActivity(TestSession session) {
		return this.jdbc.queryForObject("SELECT last_activity_at FROM sessions WHERE id = ?", Timestamp.class,
				session.sessionId())
			.toInstant();
	}

	@Test
	void withOnlyPongsTheSessionIsValidAtIdleTimeoutMinus1MsAndEndsAtTheIdleTimeout() {
		TestSession kurt = viewer();
		CollaborationClient person = joinAndWelcome(ObjectKey.entity(entity()), kurt);
		Instant start = micros();
		lastActivity(kurt, start);
		for (int minute = 1; minute <= 29; minute++) {
			step(Duration.ofMinutes(1), person);
		}
		step(Duration.ofSeconds(59).plusMillis(999), person);
		assertThat(person.closeCode()).isEqualTo(-1);
		assertThat(lastActivity(kurt)).isEqualTo(start);
		step(Duration.ofMillis(1), person);
		assertThat(person.awaitClose(TEN)).isEqualTo(4401);
		assertThat(person.closeReason()).isEqualTo("session-ended");
	}

	@Test
	void aFocusMessageEveryMinuteKeepsTheSessionBeyondTheIdleTimeout() {
		TestSession kurt = viewer();
		ObjectKey key = ObjectKey.solutionEntity(solution(), entity());
		CollaborationClient person = joinAndWelcome(key, kurt);
		lastActivity(kurt, micros());
		for (int minute = 1; minute <= 40; minute++) {
			this.clock.advance(Duration.ofMinutes(1));
			focus(person, (minute % 2 == 0) ? "name" : "description");
			awaitFramesAtNow();
			this.sweep.sweep();
			assertThat(person.closeCode()).as("minute " + minute).isEqualTo(-1);
		}
		assertThat(Duration.between(lastActivity(kurt), this.clock.instant())).isLessThan(Duration.ofMillis(1));
	}

	// One read per kind and run

	@Test
	void theSweepReadsOncePerKindOfObjectWhateverTheNumberOfConnections() {
		TestSession owner = viewer();
		UUID catalog = catalog("instance", owner);
		for (int i = 0; i < 3; i++) {
			joinAndWelcome(ObjectKey.entity(entity()), viewer());
		}
		for (int i = 0; i < 3; i++) {
			joinAndWelcome(ObjectKey.catalog(catalog), viewer());
		}
		awaitFramesAtNow();
		clearInvocations(this.entityStore, this.catalogStore);
		this.sweep.sweep();
		verify(this.entityStore, times(1)).existingActive(org.mockito.ArgumentMatchers.anyCollection());
		verify(this.catalogStore, times(1)).findAll(org.mockito.ArgumentMatchers.anyCollection());
	}

}
