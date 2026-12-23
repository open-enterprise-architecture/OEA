package io.oea.app.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.oea.app.live.EventStreams.Admission;
import io.oea.app.live.LiveFixtures.Recorder;
import io.oea.testsupport.time.MutableClock;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Spec platform/event-stream, requirement "Limits of the stream" (design D4): the limits per session and
 * instance, the heartbeat, the slow consumer and the end of all streams.
 */
class EventStreamsTests {

	private MutableClock clock;

	@BeforeEach
	void start() {
		this.clock = new MutableClock();
	}

	@Test
	void tenthStreamOfASessionIsAdmittedAndTheEleventhIsNot() {
		EventStreams streams = LiveFixtures.registry(this.clock, 100);
		UUID session = UUID.randomUUID();
		for (int i = 1; i <= 10; i++) {
			assertThat(streams.reserve(session).admission()).as("stream " + i).isEqualTo(Admission.ADMITTED);
		}
		assertThat(streams.reserve(session).admission()).isEqualTo(Admission.SESSION_LIMIT);
		// another session is not affected
		assertThat(streams.reserve(UUID.randomUUID()).admission()).isEqualTo(Admission.ADMITTED);
	}

	@Test
	void closedStreamFreesItsPlace() {
		EventStreams streams = LiveFixtures.registry(this.clock, 100);
		var principal = LiveFixtures.person(1);
		EventStream first = null;
		for (int i = 0; i < 10; i++) {
			EventStream stream = LiveFixtures.open(streams, principal, Set.of(), new Recorder());
			first = (first == null) ? stream : first;
		}
		assertThat(streams.reserve(principal.sessionId()).admission()).isEqualTo(Admission.SESSION_LIMIT);
		first.close();
		assertThat(streams.reserve(principal.sessionId()).admission()).isEqualTo(Admission.ADMITTED);
	}

	@Test
	void thirdStreamOfAnInstanceWithLimitThreeIsAdmittedAndTheFourthIsNot() {
		EventStreams streams = LiveFixtures.registry(this.clock, 3);
		for (int i = 1; i <= 3; i++) {
			assertThat(streams.reserve(UUID.randomUUID()).admission()).as("stream " + i).isEqualTo(Admission.ADMITTED);
		}
		assertThat(streams.reserve(UUID.randomUUID()).admission()).isEqualTo(Admission.INSTANCE_LIMIT);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, -1, 10_001, 100_000 })
	void startupFailsForAMaximumOutsideOneToTenThousand(int max) {
		assertThatThrownBy(() -> new LiveProperties(true, max)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 1000, 10_000 })
	void startupSucceedsForTheBoundsOfTheMaximum(int max) {
		assertThat(new LiveProperties(true, max).maxStreams()).isEqualTo(max);
	}

	@Test
	void releasedReservationFreesItsPlace() {
		EventStreams streams = LiveFixtures.registry(this.clock, 1);
		var reserved = streams.reserve(UUID.randomUUID());
		assertThat(streams.reserve(UUID.randomUUID()).admission()).isEqualTo(Admission.INSTANCE_LIMIT);
		streams.release(reserved.reservation());
		streams.release(reserved.reservation());
		assertThat(streams.reserve(UUID.randomUUID()).admission()).isEqualTo(Admission.ADMITTED);
		assertThat(streams.reserve(UUID.randomUUID()).admission()).isEqualTo(Admission.INSTANCE_LIMIT);
	}

	@ParameterizedTest
	@CsvSource({ "14999,0", "15000,1" })
	void commentLineEveryFifteenSeconds(long millis, long comments) {
		EventStreams streams = LiveFixtures.registry(this.clock, 10);
		Recorder out = new Recorder();
		LiveFixtures.open(streams, LiveFixtures.person(1), Set.of(), out);
		this.clock.advance(Duration.ofMillis(millis));
		streams.maintain(this.clock.instant());
		assertThat(out.comments()).isEqualTo(comments);
	}

	@Test
	void eventResetsTheHeartbeat() {
		EventStreams streams = LiveFixtures.registry(this.clock, 10);
		Recorder out = new Recorder();
		EventStream stream = LiveFixtures.open(streams, LiveFixtures.person(1), Set.of(), out);
		this.clock.advance(Duration.ofSeconds(10));
		stream.offerSignal("{\"type\":\"metamodel_updated\"}");
		this.clock.advance(Duration.ofMillis(14_999));
		streams.maintain(this.clock.instant());
		assertThat(out.comments()).isZero();
	}

	@ParameterizedTest
	@CsvSource({ "1999,false", "2000,true" })
	void streamThatDoesNotTakeItsPendingEventIsClosedAtTwoSeconds(long millis, boolean closed) throws Exception {
		EventEnvironment env = new EventEnvironment(this.clock);
		env.out.gate = new CountDownLatch(1);
		env.stream.offerSignal("{\"type\":\"metamodel_updated\"}");
		env.awaitTaken();
		env.stream.offerSignal("{\"type\":\"access_changed\",\"purgeLocalData\":false}");
		this.clock.advance(Duration.ofMillis(millis));
		env.streams.maintain(this.clock.instant());
		assertThat(env.stream.isClosed()).isEqualTo(closed);
		env.out.gate.countDown();
		env.shutdown();
	}

	@Test
	void blockedStreamDoesNotDelayOthers() throws Exception {
		EventEnvironment blocked = new EventEnvironment(this.clock);
		blocked.out.gate = new CountDownLatch(1);
		blocked.stream.offerSignal("{\"type\":\"metamodel_updated\"}");
		Recorder fast = new Recorder();
		EventStream other = LiveFixtures.open(blocked.streams, LiveFixtures.person(2), Set.of(), fast);
		other.offerSignal("{\"type\":\"metamodel_updated\"}");
		for (int i = 0; i < 100 && fast.events().isEmpty(); i++) {
			Thread.sleep(20);
		}
		assertThat(fast.events("metamodel_updated")).hasSize(1);
		blocked.out.gate.countDown();
		blocked.shutdown();
	}

	@Test
	void twoBatchesForABlockedStreamAreMerged() throws Exception {
		EventEnvironment env = new EventEnvironment(this.clock);
		env.out.gate = new CountDownLatch(1);
		env.stream.offerSignal("{\"type\":\"metamodel_updated\"}");
		env.awaitTaken();
		env.stream.offerChanges(new ChangesPayload().entity(1, UUID.randomUUID()));
		env.stream.offerChanges(new ChangesPayload().entity(2, UUID.randomUUID()).catalog(UUID.randomUUID()));
		env.out.gate.countDown();
		for (int i = 0; i < 100 && env.out.events("changes").isEmpty(); i++) {
			Thread.sleep(20);
		}
		assertThat(env.out.events("changes")).hasSize(1);
		assertThat(env.out.events("changes").get(0).path("entities")).hasSize(2);
		assertThat(env.out.events("changes").get(0).path("catalogs")).hasSize(1);
		env.shutdown();
	}

	@Test
	void mergedBatchOverTheLimitBecomesAll() throws Exception {
		EventEnvironment env = new EventEnvironment(this.clock);
		env.out.gate = new CountDownLatch(1);
		env.stream.offerSignal("{\"type\":\"metamodel_updated\"}");
		env.awaitTaken();
		ChangesPayload first = new ChangesPayload();
		ChangesPayload second = new ChangesPayload();
		for (int i = 0; i < 100; i++) {
			first.entity(i, UUID.randomUUID());
			second.entity(1000 + i, UUID.randomUUID());
		}
		env.stream.offerChanges(first);
		env.stream.offerChanges(second);
		env.stream.offerChanges(new ChangesPayload().entity(5000, UUID.randomUUID()));
		env.out.gate.countDown();
		for (int i = 0; i < 100 && env.out.events("changes").isEmpty(); i++) {
			Thread.sleep(20);
		}
		assertThat(env.out.events("changes").get(0).path("all").asBoolean()).isTrue();
		assertThat(env.out.events("changes").get(0).path("entities")).isEmpty();
		env.shutdown();
	}

	@Test
	void endEventIsWrittenBeforeTheStreamCloses() {
		EventStreams streams = LiveFixtures.registry(this.clock, 10);
		Recorder out = new Recorder();
		EventStream stream = LiveFixtures.open(streams, LiveFixtures.person(1), Set.of(), out);
		stream.end("{\"type\":\"session_ended\",\"reason\":\"revoked\",\"purgeLocalData\":true}");
		assertThat(out.events("session_ended")).hasSize(1);
		assertThat(stream.isClosed()).isTrue();
		assertThat(streams.size()).isZero();
	}

	@Test
	void closingTheContextEndsEveryStream() {
		EventStreams streams = LiveFixtures.registry(this.clock, 10);
		Recorder a = new Recorder();
		Recorder b = new Recorder();
		LiveFixtures.open(streams, LiveFixtures.person(1), Set.of(), a);
		LiveFixtures.open(streams, LiveFixtures.person(2), Set.of(), b);
		streams.closeAll();
		assertThat(streams.size()).isZero();
		assertThat(streams.streams()).isEmpty();
	}

	/** A stream with a writer on a thread of its own, so a blocked write blocks nothing else. */
	private static final class EventEnvironment {

		final EventStreams streams;

		final Recorder out = new Recorder();

		final EventStream stream;

		private final java.util.concurrent.ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

		EventEnvironment(MutableClock clock) {
			this.streams = new EventStreams(new LiveProperties(true, 10), clock, this.executor);
			this.stream = LiveFixtures.open(this.streams, LiveFixtures.person(1), Set.of(), this.out);
		}

		/** Waits until the writer has taken the first event: it is blocked inside the write. */
		void awaitTaken() throws InterruptedException {
			for (int i = 0; i < 100; i++) {
				if (this.stream.stalled(java.time.Instant.MAX)) {
					Thread.sleep(10);
				}
				else {
					break;
				}
			}
			Thread.sleep(100);
		}

		void shutdown() throws InterruptedException {
			this.stream.close();
			this.executor.shutdown();
			this.executor.awaitTermination(5, TimeUnit.SECONDS);
		}

	}

}
