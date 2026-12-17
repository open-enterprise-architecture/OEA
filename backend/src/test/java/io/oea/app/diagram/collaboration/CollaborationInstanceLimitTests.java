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
 * Spec diagram/collaboration-session, requirement "Limits of a session": with {@code max-connections} of 3 the 3rd
 * connection of the instance joins and the 4th is closed with {@code instance-full} (REQ-202), also on another diagram.
 */
@TestPropertySource(properties = "oea.collaboration.max-connections=3")
class CollaborationInstanceLimitTests extends CollaborationSessionTestBase {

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
	void the3rdConnectionJoinsAndThe4thIsClosedWithInstanceFull() {
		TestSession anna = viewer();
		UUID other = CollaborationFixtures.diagram(this.jdbc);
		CollaborationClient first = join(anna);
		CollaborationClient second = join(anna, other);
		CollaborationClient third = join(anna);
		assertThat(type(first.next("welcome"))).isEqualTo("welcome");
		assertThat(type(second.next("welcome"))).isEqualTo("welcome");
		assertThat(type(third.next("welcome"))).isEqualTo("welcome");
		assertThat(connections()).isEqualTo(3);

		CollaborationClient refused = join(anna, other);
		assertThat(refused.awaitClose(Duration.ofSeconds(10))).isEqualTo(1013);
		assertThat(refused.closeReason()).isEqualTo("instance-full");
		assertThat(refused.quiet(Duration.ofMillis(300))).isTrue();
		// nobody on the other diagram heard of it
		assertThat(second.quiet(Duration.ofMillis(300))).isTrue();
		assertThat(connections()).isEqualTo(3);
	}

}
