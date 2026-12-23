package io.oea.app.presence;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Refused;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/** Spec platform/presence: with {@code oea.presence.enabled=false} every presence endpoint answers 404. */
@TestPropertySource(properties = "oea.presence.enabled=false")
class PresenceDisabledTests extends PresenceTestBase {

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
	void everyRoomAnswers404() {
		var anna = viewer();
		for (ObjectKey key : new ObjectKey[] { ObjectKey.entity(entity()), ObjectKey.catalog(catalog("instance", anna)),
				ObjectKey.dashboard(dashboard("instance", anna)), ObjectKey.solutionEntity(solution(), entity()) }) {
			Refused refused = CollaborationClient.refused(options(key, anna));
			assertThat(refused.status()).as(key.toString()).isEqualTo(404);
		}
	}

}
