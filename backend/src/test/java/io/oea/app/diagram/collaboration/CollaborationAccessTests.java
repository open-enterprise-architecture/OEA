package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.OeaPrincipal;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Spec diagram/collaboration-session, requirement "Leaving and withdrawn access" (US-161 AC3, AC6; REQ-197 AC3;
 * REQ-203 AC4; REQ-164, REQ-165): the sweep is called directly, with the clock of the test moved by hand.
 */
class CollaborationAccessTests extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Autowired
	private PlatformTransactionManager transactions;

	private static final Duration TEN = Duration.ofSeconds(10);

	private static UUID participantId(JsonNode welcome) {
		return UUID.fromString(welcome.path("self").path("participantId").asString());
	}

	private CollaborationConnection connectionOf(UUID participantId) {
		return this.registry.connections()
			.stream()
			.filter((connection) -> connection.participant().participantId().equals(participantId))
			.findFirst()
			.orElseThrow();
	}

	private void assertLeft(CollaborationClient observer, UUID participantId) {
		JsonNode left = observer.next("left");
		assertThat(left).isNotNull();
		assertThat(left.path("participantId").asString()).isEqualTo(participantId.toString());
	}

	/** Moves the clock, lets every client send a pong (a frame at the new time), then runs the sweep. */
	private void step(Duration by, CollaborationClient... clients) {
		this.clock.advance(by);
		for (CollaborationClient client : clients) {
			client.pong();
		}
		awaitFramesAtNow();
		this.sweep.sweep();
	}

	// Liveness

	@Test
	void aConnectionWhoseLastFrameIs2999MsOldStaysAndOneOf3000MsIsClosedWithTimeout() {
		// a client that does not read neither answers pings: a connection that is lost without a close
		CollaborationClient silent = CollaborationClient
			.connect(CollaborationClient.Options.of(this.port, this.diagram, viewer().token()).reading(false));
		await("silent joined", () -> connections() == 1);
		UUID silentId = this.registry.connections().getFirst().participant().participantId();
		CollaborationClient alive = joinAndWelcome(viewer());
		alive.next("joined");

		this.clock.advance(Duration.ofMillis(2999));
		this.sweep.sweep();
		await("ping", () -> alive.pings() >= 1);
		assertThat(connections()).isEqualTo(2);
		// the pong of the answering client is a frame at the new time
		awaitFrameOf(alive);

		this.clock.advance(Duration.ofMillis(1));
		this.sweep.sweep();
		assertLeft(alive, silentId);
		assertThat(connections()).isEqualTo(1);
		assertThat(this.registry.connections().getFirst().participant().participantId()).isNotEqualTo(silentId);
		// the silent client reads again: the ping of the first run and then the close
		silent.resume();
		assertThat(silent.awaitClose(TEN)).isEqualTo(1001);
		assertThat(silent.closeReason()).isEqualTo("timeout");
		assertThat(silent.pings()).isEqualTo(1);
	}

	/** Waits for the frame of the client at the current time (the pong that answers the ping of the sweep). */
	private void awaitFrameOf(CollaborationClient client) {
		await("pong of the client", () -> this.registry.connections()
			.stream()
			.anyMatch((connection) -> connection.lastFrame().equals(this.clock.instant())));
	}

	// Withdrawn access

	@Test
	void aRevokedSessionIsClosedWith4401AtTheNextRun() {
		TestSession michael = viewer();
		CollaborationClient observer = joinAndWelcome(viewer());
		CollaborationClient revoked = join(michael);
		UUID id = participantId(revoked.next("welcome"));
		observer.next("joined");
		this.jdbc.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE id = ?",
				michael.sessionId());
		this.sweep.sweep();
		assertThat(revoked.awaitClose(TEN)).isEqualTo(4401);
		assertThat(revoked.closeReason()).isEqualTo("session-ended");
		assertLeft(observer, id);
	}

	@Test
	void aPersonDeactivatedMeanwhileIsClosedWith4401() {
		TestSession michael = viewer();
		CollaborationClient observer = joinAndWelcome(viewer());
		CollaborationClient person = join(michael);
		UUID id = participantId(person.next("welcome"));
		observer.next("joined");
		this.jdbc.update("UPDATE persons SET status = 'inactive' WHERE id = ?", personId(michael));
		this.sweep.sweep();
		assertThat(person.awaitClose(TEN)).isEqualTo(4401);
		assertThat(person.closeReason()).isEqualTo("session-ended");
		assertLeft(observer, id);
	}

	@Test
	void theRevocationOfTheLastRoleWithReadPermissionClosesWith4403() {
		TestSession michael = viewer();
		CollaborationClient observer = joinAndWelcome(viewer());
		CollaborationClient person = join(michael);
		UUID id = participantId(person.next("welcome"));
		observer.next("joined");
		this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ?", michael.sessionId());
		// the role change evicts the permissions, as the services that change roles do
		this.permissions.evictAll();
		this.sweep.sweep();
		assertThat(person.awaitClose(TEN)).isEqualTo(4403);
		assertThat(person.closeReason()).isEqualTo("access-withdrawn");
		assertLeft(observer, id);
	}

	@Test
	void aRoleRevokedWhileAnotherRoleWithReadPermissionRemainsKeepsTheConnection() {
		TestSession michael = current(this.principals.personWithIdpRoles("viewer", "enterprise-architect"));
		CollaborationClient person = joinAndWelcome(michael);
		this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ? AND role_id = 'viewer'",
				michael.sessionId());
		this.permissions.evictAll();
		this.sweep.sweep();
		assertThat(person.quiet(Duration.ofMillis(300))).isTrue();
		assertThat(person.closeCode()).isEqualTo(-1);
		assertThat(connections()).isEqualTo(1);
	}

	@Test
	void aDeletedDiagramClosesAllItsConnectionsWith4404AndOthersStay() {
		UUID other = CollaborationFixtures.diagram(this.jdbc);
		CollaborationClient first = join(viewer());
		UUID firstId = participantId(first.next("welcome"));
		CollaborationClient second = join(viewer());
		UUID secondId = participantId(second.next("welcome"));
		first.next("joined");
		CollaborationClient elsewhere = join(viewer(), other);
		elsewhere.next("welcome");
		CollaborationFixtures.deleteDiagram(this.jdbc, this.diagram);
		this.sweep.sweep();
		assertThat(first.awaitClose(TEN)).isEqualTo(4404);
		assertThat(first.closeReason()).isEqualTo("diagram-deleted");
		assertThat(second.awaitClose(TEN)).isEqualTo(4404);
		assertThat(elsewhere.closeCode()).isEqualTo(-1);
		assertThat(connections()).isEqualTo(1);
		assertThat(firstId).isNotEqualTo(secondId);
	}

	@Test
	void theOthersReceiveLeftForEveryWithdrawal() {
		TestSession gone = viewer();
		CollaborationClient observer = joinAndWelcome(viewer());
		CollaborationClient revoked = join(gone);
		UUID id = participantId(revoked.next("welcome"));
		observer.next("joined");
		this.jdbc.update("UPDATE sessions SET revoked_at = now(), revoked_reason = 'logout' WHERE id = ?",
				gone.sessionId());
		this.sweep.sweep();
		assertLeft(observer, id);
		// nothing else is sent to the observer
		assertThat(observer.quiet(Duration.ofMillis(300))).isTrue();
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
		CollaborationClient person = joinAndWelcome(kurt);
		Instant start = micros();
		lastActivity(kurt, start);
		// 29 minutes in steps of one minute (a frame is needed every 3 s), then up to idle timeout minus 1 ms
		for (int minute = 1; minute <= 29; minute++) {
			step(Duration.ofMinutes(1), person);
		}
		step(Duration.ofSeconds(59).plusMillis(999), person);
		assertThat(person.closeCode()).isEqualTo(-1);
		assertThat(connections()).isEqualTo(1);
		// pongs are no activity
		assertThat(lastActivity(kurt)).isEqualTo(start);

		step(Duration.ofMillis(1), person);
		assertThat(person.awaitClose(TEN)).isEqualTo(4401);
		assertThat(person.closeReason()).isEqualTo("session-ended");
	}

	@Test
	void aPointerMessageEveryMinuteKeepsTheSessionBeyondTheIdleTimeout() {
		TestSession kurt = viewer();
		CollaborationClient person = joinAndWelcome(kurt);
		lastActivity(kurt, micros());
		for (int minute = 1; minute <= 40; minute++) {
			this.clock.advance(Duration.ofMinutes(1));
			person.pointer(minute, minute);
			awaitFramesAtNow();
			this.sweep.sweep();
			assertThat(person.closeCode()).as("minute " + minute).isEqualTo(-1);
		}
		assertThat(connections()).isEqualTo(1);
		// each minute the sweep touched the session: the last touch is the last minute
		assertThat(Duration.between(lastActivity(kurt), this.clock.instant())).isLessThan(Duration.ofMillis(1));
	}

	@Test
	void theCheckNeitherRefreshesTheIdpTokenNorWritesToTheSessionWhenNothingChanged() {
		TestSession kurt = viewer();
		CollaborationClient person = joinAndWelcome(kurt);
		// the re-evaluation at the IdP is due; the check of a request would try it, the sweep must not
		this.jdbc.update("UPDATE sessions SET idp_claims_evaluated_at = ? WHERE id = ?",
				Timestamp.from(this.clock.instant().minus(Duration.ofDays(2))), kurt.sessionId());
		String before = row(kurt);
		step(Duration.ofSeconds(2), person);
		step(Duration.ofSeconds(2), person);
		assertThat(person.closeCode()).isEqualTo(-1);
		assertThat(connections()).isEqualTo(1);
		assertThat(row(kurt)).isEqualTo(before);
	}

	private String row(TestSession session) {
		return this.jdbc.queryForObject("SELECT md5(s::text) FROM sessions s WHERE id = ?", String.class,
				session.sessionId());
	}

	// Permission cache

	@Test
	void aPermissionLookUpBetweenTheEvictionAndTheCommitDoesNotSurviveTheCommit() throws Exception {
		TestSession michael = viewer();
		OeaPrincipal principal = new OeaPrincipal(OeaPrincipal.Type.PERSON, null, personId(michael), "Michael",
				michael.sessionId(), true, Instant.now());
		assertThat(this.permissions.permissions(principal)).contains("entity:read");
		TransactionTemplate transaction = new TransactionTemplate(this.transactions);
		CountDownLatch evicted = new CountDownLatch(1);
		CountDownLatch cached = new CountDownLatch(1);
		ExecutorService other = Executors.newSingleThreadExecutor();
		try {
			Future<?> lookUp = other.submit(() -> {
				evicted.await();
				// outside the transaction: the role is still granted, and the result is cached again
				assertThat(this.permissions.permissions(principal)).contains("entity:read");
				cached.countDown();
				return null;
			});
			transaction.executeWithoutResult((status) -> {
				this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ?", michael.sessionId());
				this.permissions.evictAll();
				evicted.countDown();
				try {
					assertThat(cached.await(10, TimeUnit.SECONDS)).isTrue();
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			});
			lookUp.get(10, TimeUnit.SECONDS);
		}
		finally {
			other.shutdownNow();
		}
		// after the commit the old entry is gone
		assertThat(this.permissions.permissions(principal)).doesNotContain("entity:read");
	}

}
