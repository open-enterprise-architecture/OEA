package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * Spec diagram/collaboration-session, requirement "Leaving and withdrawn access" (REQ-203 AC4): with the sweep running
 * by itself every second, a revoked role closes the connection within 5 s of real time.
 */
@TestPropertySource(properties = "oea.collaboration.sweep-interval=PT1S")
class CollaborationSweepSchedulerTests extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void aRevokedRoleClosesTheConnectionWithin5SecondsOfRealTime() {
		TestSession michael = viewer();
		CollaborationClient observer = joinAndWelcome(viewer());
		CollaborationClient person = join(michael);
		UUID id = UUID.fromString(person.next("welcome").path("self").path("participantId").asString());
		observer.next("joined");

		long start = System.nanoTime();
		this.jdbc.update("DELETE FROM session_idp_roles WHERE session_id = ?", michael.sessionId());
		this.permissions.evictAll();
		assertThat(person.awaitClose(Duration.ofSeconds(5))).isEqualTo(4403);
		assertThat(person.closeReason()).isEqualTo("access-withdrawn");
		assertThat(observer.next("left").path("participantId").asString()).isEqualTo(id.toString());
		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
	}

}
