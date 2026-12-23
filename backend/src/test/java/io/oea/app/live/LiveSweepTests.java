package io.oea.app.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.oea.app.live.LiveFixtures.Recorder;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.testsupport.time.MutableClock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Spec platform/event-stream, requirement "End of access" (design D4): the sweep ends streams of ended
 * sessions and announces changed permissions, without side effects on the session.
 */
class LiveSweepTests {

	private Sessions sessions;

	private PermissionResolver permissions;

	private EventStreams streams;

	private LiveSweep sweep;

	private final Recorder out = new Recorder();

	private OeaPrincipal principal;

	private EventStream stream;

	@BeforeEach
	void start() {
		this.sessions = mock(Sessions.class);
		this.permissions = mock(PermissionResolver.class);
		this.streams = LiveFixtures.registry(new MutableClock(), 10);
		this.sweep = new LiveSweep(this.streams, this.sessions, this.permissions);
		this.principal = LiveFixtures.person(1);
		when(this.sessions.endReasons(anyCollection())).thenReturn(Map.of());
		when(this.permissions.permissions(this.principal)).thenReturn(Set.of("entity:read"));
		when(this.permissions.roles(this.principal)).thenReturn(List.of("viewer"));
		this.stream = LiveFixtures.open(this.streams, this.principal, Set.of("entity:read"), this.out);
	}

	@Test
	void sweepWithoutStreamsReadsNothing() {
		this.stream.close();
		this.sweep.run();
		verify(this.sessions, never()).endReasons(anyCollection());
	}

	@ParameterizedTest
	@ValueSource(strings = { "logout", "revoked", "idle-timeout", "lifetime-expired", "refresh-reuse" })
	void endedSessionGetsSessionEndedAndTheStreamCloses(String reason) {
		when(this.sessions.endReasons(anyCollection())).thenReturn(Map.of(this.principal.sessionId(), reason));
		this.sweep.run();
		assertThat(this.out.events("session_ended")).hasSize(1);
		assertThat(this.out.events("session_ended").get(0).path("reason").asString()).isEqualTo(reason);
		assertThat(this.out.events("session_ended").get(0).path("purgeLocalData").asBoolean()).isTrue();
		assertThat(this.stream.isClosed()).isTrue();
	}

	@Test
	void changedPermissionsAreAnnouncedOnceAndAppliedToTheStream() {
		when(this.permissions.permissions(this.principal)).thenReturn(Set.of());
		when(this.permissions.roles(this.principal)).thenReturn(List.of("viewer"));
		this.sweep.run();
		this.sweep.run();
		assertThat(this.out.events("access_changed")).hasSize(1);
		assertThat(this.out.events("access_changed").get(0).path("purgeLocalData").asBoolean()).isFalse();
		assertThat(this.stream.permissions()).isEmpty();
	}

	@Test
	void withoutAnyRoleTheClientIsToldToPurgeItsLocalData() {
		when(this.permissions.permissions(this.principal)).thenReturn(Set.of());
		when(this.permissions.roles(this.principal)).thenReturn(List.of());
		this.sweep.run();
		assertThat(this.out.events("access_changed").get(0).path("purgeLocalData").asBoolean()).isTrue();
	}

	@Test
	void unchangedPermissionsSendNothing() {
		this.sweep.run();
		this.sweep.run();
		assertThat(this.out.events()).isEmpty();
		assertThat(this.stream.isClosed()).isFalse();
	}

	@Test
	void aFailingCheckOfOneStreamDoesNotKeepTheOthersFromLosingTheirAccess() {
		OeaPrincipal other = LiveFixtures.person(2);
		Recorder otherOut = new Recorder();
		EventStream second = LiveFixtures.open(this.streams, other, Set.of("entity:read"), otherOut);
		when(this.permissions.permissions(this.principal)).thenThrow(new IllegalStateException("role is gone"));
		when(this.permissions.permissions(other)).thenReturn(Set.of());
		when(this.permissions.roles(other)).thenReturn(List.of());
		this.sweep.run();
		assertThat(second.permissions()).isEmpty();
		assertThat(otherOut.events("access_changed")).hasSize(1);
	}

}
