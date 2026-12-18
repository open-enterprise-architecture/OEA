package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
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
 * Spec diagram/diagram-co-editing (US-162, REQ-202 AC1 and AC2; design D12 of us-162-diagram-co-editing) and diagram/collaboration-editing
 * (US-163, design D6 of us-163-live-shape-movement): 20 participants on one
 * diagram of 150 shapes, each sending one {@code shape.set}, 20 pointers and 20 drag messages per second for 10 s through the real
 * session with persistence and audit. The clock of the test moves by one second every second, as the rate windows of the
 * connections need; 20 messages per second stay below the relay limit of 30, so every pointer and every drag message is delivered. The latency of a pointer or a drag message is the time from its send to its receipt at each other participant; the
 * latency of a change the time from the send of the operation to the {@code applied} message at each other participant (one
 * JVM clock, loopback). p95 of changes at most 500 ms and of pointers and drag messages at most 150 ms; no operation and no drag message is lost. The percentiles are
 * printed and recorded in ADR-047 "Validation Result".
 */
class CollaborationEditingLatencyIT extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final int CLIENTS = 20;

	private static final int SHAPES = 150;

	private static final int SECONDS = 10;

	private static final int POINTERS_PER_SECOND = 20;

	private static final int DRAGS_PER_SECOND = 20;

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

	private final ConcurrentLinkedQueue<Long> dragNanos = new ConcurrentLinkedQueue<>();

	private final ConcurrentLinkedQueue<Long> changeNanos = new ConcurrentLinkedQueue<>();

	private final AtomicInteger acks = new AtomicInteger();

	private final AtomicInteger rejects = new AtomicInteger();

	@Test
	void twentyParticipantsOnADiagramOf150ShapesMeetTheTargetValuesWithPersistence() throws Exception {
		UUID metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES ('00000000-0000-0000-0000-000000000001'::uuid, ?, 'AC')
				RETURNING id""", UUID.class, "Component " + UUID.randomUUID());
		this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) SELECT viewpoint_id, ? FROM diagrams WHERE id = ?",
				metatype, this.diagram);
		List<UUID> shapes = new ArrayList<>();
		StringBuilder batch = new StringBuilder();
		for (int i = 0; i < SHAPES; i++) {
			int entity = this.jdbc.queryForObject("""
					INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons)) RETURNING id""",
					Integer.class, metatype, "Shape " + i);
			UUID shape = UUID.randomUUID();
			shapes.add(shape);
			batch.append(i == 0 ? "" : ",").append("{\"kind\":\"shape.add\",\"target\":\"").append(shape).append("\",\"entityId\":")
				.append(entity).append(",\"x\":0,\"y\":0,\"width\":100,\"height\":40}");
		}
		List<CollaborationClient> clients = new ArrayList<>();
		for (int i = 0; i < CLIENTS; i++) {
			clients.add(joinAndWelcome(current(this.principals.personWithIdpRole("enterprise-architect"))));
		}
		clients.get(0).send("{\"type\":\"ops\",\"clientSeq\":1,\"ops\":[" + batch + "]}");
		assertThat(clients.get(0).next("ack")).isNotNull();
		Thread.sleep(500);

		AtomicBoolean reading = new AtomicBoolean(true);
		java.util.concurrent.ExecutorService readers = Executors.newFixedThreadPool(CLIENTS);
		for (int c = 0; c < CLIENTS; c++) {
			int self = c;
			CollaborationClient client = clients.get(c);
			readers.submit(() -> {
				while (reading.get()) {
					JsonNode message = client.next(Duration.ofMillis(100));
					if (message == null) {
						continue;
					}
					long received = System.nanoTime();
					switch (message.path("type").asString()) {
						case "pointer" -> {
							Long at = this.sent.get("p" + message.path("y").asInt() + ":" + message.path("x").asInt());
							if (at != null) {
								this.pointerNanos.add(received - at);
							}
						}
						case "drag" -> {
							JsonNode first = message.path("shapes").path(0);
							Long at = this.sent.get("d" + first.path("y").asInt() + ":" + first.path("x").asInt());
							if (at != null) {
								this.dragNanos.add(received - at);
							}
						}
						case "applied" -> {
							JsonNode op = message.path("op");
							int author = shapes.indexOf(UUID.fromString(op.path("target").asString()));
							Long at = this.sent.get("c" + author + ":" + op.path("x").asInt());
							if (at != null && author != self && message.path("author").path("participantId").isString()) {
								this.changeNanos.add(received - at);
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
		CountDownLatch done = new CountDownLatch(CLIENTS * 3);
		int pointers = SECONDS * POINTERS_PER_SECOND;
		int drags = SECONDS * DRAGS_PER_SECOND;
		// the rate windows of the connections follow the clock of the test: a new window every second
		scheduler.scheduleAtFixedRate(() -> this.clock.advance(Duration.ofSeconds(1)), 1000, 1000, TimeUnit.MILLISECONDS);
		for (int c = 0; c < CLIENTS; c++) {
			int self = c;
			CollaborationClient client = clients.get(c);
			AtomicInteger pointerCount = new AtomicInteger();
			AtomicInteger changeCount = new AtomicInteger();
			AtomicInteger dragCount = new AtomicInteger();
			scheduler.scheduleAtFixedRate(() -> {
				int n = dragCount.incrementAndGet();
				if (n > drags) {
					return;
				}
				this.sent.put("d" + self + ":" + n, System.nanoTime());
				client.send("{\"type\":\"drag\",\"shapes\":[{\"id\":\"" + shapes.get(self) + "\",\"x\":" + n + ",\"y\":" + self
						+ ",\"width\":100,\"height\":40}]}");
				if (n == drags) {
					client.send("{\"type\":\"drag\",\"shapes\":[]}");
					done.countDown();
				}
			}, c * 3L, 1000 / DRAGS_PER_SECOND, TimeUnit.MILLISECONDS);
			scheduler.scheduleAtFixedRate(() -> {
				int n = pointerCount.incrementAndGet();
				if (n > pointers) {
					return;
				}
				this.sent.put("p" + self + ":" + n, System.nanoTime());
				client.pointer(n, self);
				if (n == pointers) {
					done.countDown();
				}
			}, c * 2L, 1000 / POINTERS_PER_SECOND, TimeUnit.MILLISECONDS);
			scheduler.scheduleAtFixedRate(() -> {
				int n = changeCount.incrementAndGet();
				if (n > SECONDS) {
					return;
				}
				this.sent.put("c" + self + ":" + n, System.nanoTime());
				client.send("{\"type\":\"op\",\"clientSeq\":" + (n + 1) + ",\"op\":{\"kind\":\"shape.set\",\"target\":\""
						+ shapes.get(self) + "\",\"x\":" + n + "}}");
				if (n == SECONDS) {
					done.countDown();
				}
			}, c * 40L, 1000, TimeUnit.MILLISECONDS);
		}
		assertThat(done.await(SECONDS + 20L, TimeUnit.SECONDS)).as("all messages sent").isTrue();
		scheduler.shutdownNow();
		int expectedChanges = CLIENTS * SECONDS * (CLIENTS - 1);
		int expectedDrags = CLIENTS * drags * (CLIENTS - 1);
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
		while ((this.changeNanos.size() < expectedChanges || this.dragNanos.size() < expectedDrags) && System.nanoTime() < deadline) {
			Thread.sleep(50);
		}
		reading.set(false);
		readers.shutdown();
		readers.awaitTermination(5, TimeUnit.SECONDS);

		long[] pointer = sorted(this.pointerNanos);
		long[] drag = sorted(this.dragNanos);
		long[] change = sorted(this.changeNanos);
		System.out.println("EDITING-LATENCY " + CLIENTS + " participants, " + SHAPES + " shapes" + System.lineSeparator()
				+ report("pointer", pointer, CLIENTS * pointers * (CLIENTS - 1)) + System.lineSeparator()
				+ report("drag", drag, expectedDrags) + System.lineSeparator()
				+ report("change", change, expectedChanges) + System.lineSeparator() + "  acks=" + this.acks.get()
				+ " rejects=" + this.rejects.get());
		assertThat(this.rejects.get()).as("rejected operations").isZero();
		assertThat(this.acks.get()).as("acknowledged operations").isEqualTo(CLIENTS * SECONDS);
		assertThat(change.length).as("change deliveries").isEqualTo(expectedChanges);
		assertThat(drag.length).as("drag deliveries").isEqualTo(expectedDrags);
		assertThat(this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram))
			.as("every operation is in the log, gap-free").isEqualTo((long) SHAPES + CLIENTS * SECONDS);
		assertThat(percentileMs(change, 95)).as("change p95 (ms)").isLessThanOrEqualTo(500.0);
		assertThat(percentileMs(pointer, 95)).as("pointer p95 (ms)").isLessThanOrEqualTo(150.0);
		assertThat(percentileMs(drag, 95)).as("drag p95 (ms)").isLessThanOrEqualTo(150.0);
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
