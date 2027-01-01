package io.oea.app.presence;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.catalog.Catalogs;
import io.oea.app.dashboard.Dashboards;
import io.oea.app.presence.PresenceAccess.Facts;
import io.oea.app.presence.PresenceAccess.Verdict;
import io.oea.app.security.OeaPrincipal;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Presence follows the release of the repository for the web portal (us-186-portal-release, design D4). */
class PresenceReleaseTests {

	private static final UUID CATALOG = UUID.randomUUID();

	private static final UUID DASHBOARD = UUID.randomUUID();

	private final PresenceAccess access = new PresenceAccess(null, null, null, null, null, null);

	static Stream<ObjectKey> objects() {
		return Stream.of(ObjectKey.entity(7), ObjectKey.catalog(CATALOG), ObjectKey.dashboard(DASHBOARD));
	}

	@ParameterizedTest
	@MethodSource("objects")
	void aReaderOfThePortalAloneJoinsOnlyWhileTheRepositoryIsReleased(ObjectKey key) {
		assertThat(verdict(key, Set.of("portal:read"), true)).isEqualTo(Verdict.ALLOWED);
		assertThat(verdict(key, Set.of("portal:read"), false)).isEqualTo(Verdict.DENIED);
		assertThat(verdict(key, Set.of("portal:read", "entity:read"), false)).isEqualTo(Verdict.ALLOWED);
	}

	private Verdict verdict(ObjectKey key, Set<String> granted, boolean released) {
		return this.access.verdict(key, person(1), granted,
				new Facts(Set.of(7), Set.of(), Map.of(CATALOG, new Catalogs.Access("instance", 2)),
						Map.of(DASHBOARD, new Dashboards.Access("instance", 2)), released));
	}

	private static OeaPrincipal person(long personId) {
		return new OeaPrincipal(OeaPrincipal.Type.PERSON, null, personId, "P" + personId, UUID.randomUUID(), false,
				Instant.now());
	}

}
