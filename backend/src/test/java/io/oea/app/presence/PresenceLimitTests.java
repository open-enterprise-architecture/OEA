package io.oea.app.presence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * Spec platform/presence, requirement "Limits of presence": with {@code max-connections} of 3 the 3rd connection of
 * the instance joins and the 4th is closed with {@code instance-full}, on any object; the limit is not shared with the
 * diagram session; the setting is checked at startup (REQ-202).
 */
@TestPropertySource(properties = { "oea.presence.max-connections=3" })
class PresenceLimitTests extends PresenceTestBase {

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
	void the3rdConnectionJoinsAndThe4thIsClosedWithInstanceFullAlsoOnAnotherObject() {
		TestSession anna = viewer();
		CollaborationClient first = join(ObjectKey.entity(entity()), anna);
		CollaborationClient second = join(ObjectKey.catalog(catalog("instance", anna)), anna);
		CollaborationClient third = join(ObjectKey.entity(entity()), anna);
		assertThat(type(first.next("welcome"))).isEqualTo("welcome");
		assertThat(type(second.next("welcome"))).isEqualTo("welcome");
		assertThat(type(third.next("welcome"))).isEqualTo("welcome");
		assertThat(this.registry.connections()).hasSize(3);

		CollaborationClient refused = join(ObjectKey.dashboard(dashboard("instance", anna)), anna);
		assertThat(refused.awaitClose(TEN)).isEqualTo(1013);
		assertThat(refused.closeReason()).isEqualTo("instance-full");
		assertThat(second.quiet(Duration.ofMillis(300))).isTrue();
		assertThat(this.registry.connections()).hasSize(3);
		// a place is free again after a close
		third.close();
		await("place freed", () -> this.registry.connections().size() == 2);
		assertThat(type(join(ObjectKey.entity(entity()), anna).next("welcome"))).isEqualTo("welcome");
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, -1, 10_001, 100_000 })
	void startupFailsForAMaximumOutsideOneToTenThousand(int max) {
		assertThatThrownBy(() -> properties(max)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 1000, 10_000 })
	void startupSucceedsForTheBoundsOfTheMaximum(int max) {
		assertThat(properties(max).maxConnections()).isEqualTo(max);
	}

	private static PresenceProperties properties(int max) {
		return new PresenceProperties(true, 50, max, Duration.ofSeconds(1), Duration.ofSeconds(2),
				org.springframework.util.unit.DataSize.ofKilobytes(64));
	}

}
