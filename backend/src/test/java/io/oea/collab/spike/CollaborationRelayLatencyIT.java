package io.oea.collab.spike;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec diagram/collaboration-operations (US-160 AC4, REQ-202 AC1 and AC2; design D6 of us-160-collaboration-spike): 20
 * participants are connected to one diagram with 150 shapes; each sends 20 pointer positions per second and one shape.move per
 * second for 10 s. The latency of each relayed message is measured from the time stamp the sender puts in the message to
 * the receipt at each other participant (same JVM clock, loopback, no network). The test prints p50, p95 and p99 per kind and
 * fails only when a critical threshold of REQ-202 is exceeded (pointer p95 500 ms, change p95 2 s); the target values (150 ms,
 * 500 ms) and the warning values (300 ms, 1 s) are compared in ADR-047.
 */
@SpringBootTest(classes = CollaborationRelayLatencyIT.Context.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CollaborationRelayLatencyIT {

	/** The context of this test alone: a class nested in a test class is not found by the component scan of other tests. */
	@SpringBootConfiguration
	@Import(RelayConfiguration.class)
	static class Context {
	}

	private static final Logger LOG = LoggerFactory.getLogger(CollaborationRelayLatencyIT.class);

	private static final int CLIENTS = 20;
	private static final int SECONDS = 10;
	private static final int POINTERS_PER_SECOND = 20;
	private static final long POINTER_CRITICAL_MS = 500;
	private static final long CHANGE_CRITICAL_MS = 2_000;

	@LocalServerPort
	int port;

	private final JsonMapper mapper = JsonMapper.builder().build();
	private final ConcurrentLinkedQueue<Long> pointerNanos = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<Long> changeNanos = new ConcurrentLinkedQueue<>();
	private final AtomicInteger appliedOwn = new AtomicInteger();

	/** One simulated participant: records the latency of the messages of the others. */
	private final class Client extends TextWebSocketHandler {
		final String id;
		final AtomicInteger applied = new AtomicInteger();
		volatile WebSocketSession session;

		Client(String id) {
			this.id = id;
		}

		@Override
		protected void handleTextMessage(WebSocketSession ignored, TextMessage message) throws Exception {
			long received = System.nanoTime();
			JsonNode frame = mapper.readTree(message.getPayload());
			switch (frame.path("type").asString()) {
				case "pointer" -> pointerNanos.add(received - frame.path("sent").asLong());
				case "applied" -> {
					applied.incrementAndGet();
					JsonNode op = frame.path("op");
					if (op.path("clientId").asString().equals(id)) {
						appliedOwn.incrementAndGet();
					} else {
						changeNanos.add(received - op.path("sent").asLong());
					}
				}
				default -> {
				}
			}
		}

		void send(String json) throws Exception {
			session.sendMessage(new TextMessage(json));
		}
	}

	@Test
	void twentyParticipantsOnADiagramOf150ShapesStayBelowTheCriticalThresholds() throws Exception {
		StandardWebSocketClient webSocketClient = new StandardWebSocketClient();
		List<Client> clients = new ArrayList<>();
		for (int i = 0; i < CLIENTS; i++) {
			Client client = new Client("c" + i);
			WebSocketSession session = webSocketClient.execute(client, "ws://localhost:" + port + RelayConfiguration.PATH + "?client=" + client.id).get(10, TimeUnit.SECONDS);
			client.session = new ConcurrentWebSocketSessionDecorator(session, 10_000, 4 * 1024 * 1024);
			clients.add(client);
		}

		ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(8);
		CountDownLatch done = new CountDownLatch(CLIENTS * 2);
		int pointers = SECONDS * POINTERS_PER_SECOND;
		for (Client client : clients) {
			Random random = new Random(client.id.hashCode());
			AtomicInteger pointerCount = new AtomicInteger();
			AtomicInteger moveCount = new AtomicInteger();
			long pointerOffset = random.nextInt(1000 / POINTERS_PER_SECOND);
			long moveOffset = random.nextInt(1000);
			scheduler.scheduleAtFixedRate(() -> {
				int n = pointerCount.incrementAndGet();
				if (n > pointers) {
					return;
				}
				try {
					client.send("{\"type\":\"pointer\",\"x\":" + random.nextInt(1000) + ",\"y\":" + random.nextInt(1000) + ",\"sent\":" + System.nanoTime() + "}");
				} catch (Exception e) {
					LOG.warn("Pointer send failed: {}", e.toString());
				}
				if (n == pointers) {
					done.countDown();
				}
			}, pointerOffset, 1000 / POINTERS_PER_SECOND, TimeUnit.MILLISECONDS);
			scheduler.scheduleAtFixedRate(() -> {
				int n = moveCount.incrementAndGet();
				if (n > SECONDS) {
					return;
				}
				try {
					client.send("{\"type\":\"op\",\"kind\":\"shape.move\",\"clientSeq\":" + n + ",\"shapeId\":\"s" + (1 + random.nextInt(RelayConfiguration.SHAPES)) + "\",\"x\":"
							+ random.nextInt(2000) + ",\"y\":" + random.nextInt(2000) + ",\"sent\":" + System.nanoTime() + "}");
				} catch (Exception e) {
					LOG.warn("Move send failed: {}", e.toString());
				}
				if (n == SECONDS) {
					done.countDown();
				}
			}, moveOffset, 1000, TimeUnit.MILLISECONDS);
		}
		assertThat(done.await(SECONDS + 15L, TimeUnit.SECONDS)).as("all messages sent").isTrue();
		scheduler.shutdownNow();

		int expectedPointers = CLIENTS * pointers * (CLIENTS - 1);
		int expectedChanges = CLIENTS * SECONDS * (CLIENTS - 1);
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while ((pointerNanos.size() < expectedPointers || changeNanos.size() < expectedChanges) && System.nanoTime() < deadline) {
			Thread.sleep(50);
		}
		for (Client client : clients) {
			client.session.close();
		}

		long[] pointer = sorted(pointerNanos);
		long[] change = sorted(changeNanos);
		String report = report("pointer", pointer, expectedPointers) + System.lineSeparator() + report("change", change, expectedChanges);
		LOG.info("Relay latency of {} participants, {} shapes:{}{}", CLIENTS, RelayConfiguration.SHAPES, System.lineSeparator(), report);
		System.out.println("RELAY-LATENCY " + CLIENTS + " participants, " + RelayConfiguration.SHAPES + " shapes" + System.lineSeparator() + report);

		// every message arrived: the relay lost none, and every client saw every accepted operation, gap-free
		assertThat(pointer.length).as("pointer deliveries").isEqualTo(expectedPointers);
		assertThat(change.length).as("change deliveries to the other participants").isEqualTo(expectedChanges);
		for (Client client : clients) {
			assertThat(client.applied.get()).as("applied operations at %s", client.id).isEqualTo(CLIENTS * SECONDS);
		}
		assertThat(appliedOwn.get()).as("own confirmations").isEqualTo(CLIENTS * SECONDS);
		// the critical thresholds of REQ-202
		assertThat(percentileMs(pointer, 95)).as("pointer p95 (ms)").isLessThan(POINTER_CRITICAL_MS);
		assertThat(percentileMs(change, 95)).as("change p95 (ms)").isLessThan(CHANGE_CRITICAL_MS);
	}

	private static long[] sorted(ConcurrentLinkedQueue<Long> values) {
		long[] array = values.stream().mapToLong(Long::longValue).toArray();
		Arrays.sort(array);
		return array;
	}

	/** The nearest-rank percentile in milliseconds. */
	private static double percentileMs(long[] sortedNanos, int percentile) {
		int rank = (int) Math.ceil(percentile / 100.0 * sortedNanos.length);
		return sortedNanos[Math.max(rank, 1) - 1] / 1_000_000.0;
	}

	private static String report(String kind, long[] sortedNanos, int expected) {
		return String.format("  %-7s n=%d/%d  p50=%.2f ms  p95=%.2f ms  p99=%.2f ms  max=%.2f ms", kind, sortedNanos.length, expected, percentileMs(sortedNanos, 50),
				percentileMs(sortedNanos, 95), percentileMs(sortedNanos, 99), sortedNanos.length == 0 ? 0 : sortedNanos[sortedNanos.length - 1] / 1_000_000.0);
	}
}
