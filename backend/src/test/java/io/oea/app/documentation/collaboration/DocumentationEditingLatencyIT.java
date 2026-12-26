package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Spec documentation/document-co-editing, requirement "Latency" (task 2.7, REQ-197 and REQ-202; design D4 and D8 of
 * us-178-document-co-editing): 20 participants write one chapter, each sending one update and 20 pointers per second for
 * 10 s through the real session with persistence of every update. The clock of the test moves by one second every second,
 * as the rate windows of the connections need. The latency of an update is the time from its send to its relay at each other
 * participant, that of a pointer the time to its receipt (one JVM clock, loopback, database in a container). p95 of updates at most 500 ms
 * and of pointers at most 150 ms; no update is lost and the numbers are gap-free. The percentiles are printed and recorded in ADR-047
 * "Validation Result".
 */
class DocumentationEditingLatencyIT extends DocumentTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final int CLIENTS = 20;

	private static final int SECONDS = 10;

	private static final int POINTERS_PER_SECOND = 20;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private final ConcurrentHashMap<String, Long> sent = new ConcurrentHashMap<>();

	private final ConcurrentLinkedQueue<Long> pointerNanos = new ConcurrentLinkedQueue<>();

	private final ConcurrentLinkedQueue<Long> updateNanos = new ConcurrentLinkedQueue<>();

	private final AtomicInteger acks = new AtomicInteger();

	private final AtomicInteger rejects = new AtomicInteger();

	@Test
	void twentyParticipantsInOneChapterMeetTheTargetValuesWithPersistence() throws Exception {
		List<CollaborationClient> clients = new ArrayList<>();
		for (int index = 0; index < CLIENTS; index++) {
			clients.add(join(writer()));
		}
		String epoch = seeded(clients.get(0));
		for (int index = 1; index < CLIENTS; index++) {
			enter(clients.get(index), true);
		}
		sleep(500);

		AtomicBoolean reading = new AtomicBoolean(true);
		ExecutorService readers = Executors.newFixedThreadPool(CLIENTS);
		for (int index = 0; index < CLIENTS; index++) {
			CollaborationClient client = clients.get(index);
			readers.submit(() -> {
				while (reading.get()) {
					JsonNode message = client.next(Duration.ofMillis(100));
					if (message == null) {
						continue;
					}
					long received = System.nanoTime();
					switch (message.path("type").asString()) {
						case "pointer" -> {
							Long at = this.sent.get("p" + message.path("block").asInt());
							if (at != null) {
								this.pointerNanos.add(received - at);
							}
						}
						case "update" -> {
							Long at = this.sent.get("u" + message.path("client").asLong() + ":" + message.path("counter").asLong());
							if (at != null) {
								this.updateNanos.add(received - at);
							}
						}
						case "ack" -> this.acks.incrementAndGet();
						case "reject" -> this.rejects.incrementAndGet();
						default -> {
						}
					}
				}
			});
		}
		ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(12);
		CountDownLatch done = new CountDownLatch(CLIENTS * 2);
		int pointers = SECONDS * POINTERS_PER_SECOND;
		// the rate windows of the connections follow the clock of the test: a new window every second
		scheduler.scheduleAtFixedRate(() -> this.clock.advance(Duration.ofSeconds(1)), 1000, 1000, TimeUnit.MILLISECONDS);
		for (int index = 0; index < CLIENTS; index++) {
			int self = index;
			CollaborationClient client = clients.get(index);
			AtomicInteger pointerCount = new AtomicInteger();
			AtomicInteger updateCount = new AtomicInteger();
			scheduler.scheduleAtFixedRate(() -> {
				int n = pointerCount.incrementAndGet();
				if (n > pointers) {
					return;
				}
				int block = self * 1000 + n;
				this.sent.put("p" + block, System.nanoTime());
				send(client, message("pointer").put("block", block).put("x", 0.5).put("y", 0.5));
				if (n == pointers) {
					done.countDown();
				}
			}, index * 2L, 1000 / POINTERS_PER_SECOND, TimeUnit.MILLISECONDS);
			scheduler.scheduleAtFixedRate(() -> {
				int n = updateCount.incrementAndGet();
				if (n > SECONDS) {
					return;
				}
				long counter = n + 1;
				this.sent.put("u" + (self + 1) + ":" + counter, System.nanoTime());
				send(client, message("update").put("epoch", epoch).put("client", self + 1).put("counter", counter)
					.put("data", data(100)));
				if (n == SECONDS) {
					done.countDown();
				}
			}, index * 40L, 1000, TimeUnit.MILLISECONDS);
		}
		assertThat(done.await(SECONDS + 20L, TimeUnit.SECONDS)).as("all messages sent").isTrue();
		scheduler.shutdownNow();
		int expectedUpdates = CLIENTS * SECONDS * (CLIENTS - 1);
		int expectedPointers = CLIENTS * pointers * (CLIENTS - 1);
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
		while ((this.updateNanos.size() < expectedUpdates || this.pointerNanos.size() < expectedPointers
				|| this.acks.get() < CLIENTS * SECONDS) && System.nanoTime() < deadline) {
			sleep(50);
		}
		reading.set(false);
		readers.shutdown();
		readers.awaitTermination(5, TimeUnit.SECONDS);

		long[] pointer = sorted(this.pointerNanos);
		long[] update = sorted(this.updateNanos);
		System.out.println("DOCUMENT-LATENCY " + CLIENTS + " participants, one chapter" + System.lineSeparator()
				+ report("pointer", pointer, expectedPointers) + System.lineSeparator()
				+ report("update", update, expectedUpdates) + System.lineSeparator() + "  acks=" + this.acks.get()
				+ " rejects=" + this.rejects.get());
		assertThat(this.rejects.get()).as("rejected updates").isZero();
		assertThat(this.acks.get()).as("acknowledged updates").isEqualTo(CLIENTS * SECONDS);
		assertThat(update.length).as("update deliveries").isEqualTo(expectedUpdates);
		assertThat(pointer.length).as("pointer deliveries").isEqualTo(expectedPointers);
		assertThat(this.jdbc.queryForList("SELECT seq FROM documentation_text_updates ORDER BY seq", Long.class))
			.as("every update is stored, gap-free")
			.hasSize(1 + CLIENTS * SECONDS)
			.isSorted();
		assertThat(this.jdbc.queryForObject("SELECT max(seq) FROM documentation_text_updates", Long.class))
			.isEqualTo(1L + CLIENTS * SECONDS);
		assertThat(percentileMs(update, 95)).as("update p95 (ms)").isLessThanOrEqualTo(500.0);
		assertThat(percentileMs(pointer, 95)).as("pointer p95 (ms)").isLessThanOrEqualTo(150.0);
	}

	private static long[] sorted(ConcurrentLinkedQueue<Long> values) {
		long[] array = values.stream().mapToLong(Long::longValue).toArray();
		Arrays.sort(array);
		return array;
	}

	private static double percentileMs(long[] sortedNanos, int percentile) {
		if (sortedNanos.length == 0) {
			return Double.MAX_VALUE;
		}
		int rank = (int) Math.ceil(percentile / 100.0 * sortedNanos.length);
		return sortedNanos[Math.max(rank, 1) - 1] / 1_000_000.0;
	}

	private static String report(String kind, long[] sortedNanos, int expected) {
		return String.format("  %-7s n=%d/%d  p50=%.2f ms  p95=%.2f ms  p99=%.2f ms", kind, sortedNanos.length, expected,
				percentileMs(sortedNanos, 50), percentileMs(sortedNanos, 95), percentileMs(sortedNanos, 99));
	}

}
