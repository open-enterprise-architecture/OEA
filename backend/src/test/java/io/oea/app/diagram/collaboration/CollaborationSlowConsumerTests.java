package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * Spec diagram/collaboration-session, requirement "Limits of a session", design D4: a consumer that does not read is closed with
 * 1008 {@code slow-consumer} while the others keep receiving. The send limits of this context are small, so that a
 * few megabytes fill the buffers of the connection.
 */
@TestPropertySource(properties = { "oea.collaboration.send-time-limit=PT1S", "oea.collaboration.send-buffer-limit=8KB" })
class CollaborationSlowConsumerTests extends CollaborationSessionTestBase {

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
	void aConsumerThatDoesNotReadIsClosedWhileTheOthersKeepReceiving() {
		CollaborationClient sender = joinAndWelcome(viewer());
		CollaborationClient reader = joinAndWelcome(viewer());
		CollaborationClient slow = CollaborationClient.connect(
				Options.of(this.port, this.diagram, viewer().token()).reading(false));
		sender.next("joined");
		sender.next("joined");
		await("three participants", () -> connections() == 3);
		String selection = selectionOf(100);
		long end = System.nanoTime() + Duration.ofSeconds(60).toNanos();
		int sent = 0;
		while (connections() == 3 && System.nanoTime() < end) {
			sender.sendAsync(selection);
			sent++;
			if (sent % 200 == 0) {
				// the reader keeps up
				while (reader.next(Duration.ofMillis(1)) != null) {
					// drained
				}
			}
		}
		await("slow consumer removed", () -> connections() == 2);
		// the others keep receiving
		sender.pointer(3, 4);
		assertThat(reader.next("pointer").path("x").asInt()).isEqualTo(3);
		// the connection of the slow consumer is gone; its close frame is behind the data that it did not read, so a
		// client sees the 1008 only if the server could still write it (PresenceRegistryTests checks the status)
		slow.resume();
		assertThat(slow.awaitClose(Duration.ofSeconds(10))).isIn(1008, 1006);
		slow.close();
	}

}
