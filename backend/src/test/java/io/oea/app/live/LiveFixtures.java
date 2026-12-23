package io.oea.app.live;

import io.oea.app.security.OeaPrincipal;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Fakes of the event stream tests: an output that records, and streams with a direct writer. */
final class LiveFixtures {

	private LiveFixtures() {
	}

	/** An output that records its writes and can block them, as a slow consumer does. */
	static final class Recorder implements StreamOutput {

		final List<String> writes = new CopyOnWriteArrayList<>();

		volatile boolean closed;

		volatile CountDownLatch gate;

		@Override
		public void write(String text) throws IOException {
			CountDownLatch latch = this.gate;
			if (latch != null) {
				try {
					latch.await();
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
					throw new IOException(ex);
				}
			}
			this.writes.add(text);
		}

		@Override
		public void close() {
			this.closed = true;
		}

		/** The JSON events written, comment lines left out. */
		List<JsonNode> events() {
			List<JsonNode> events = new ArrayList<>();
			for (String text : this.writes) {
				for (String block : text.split("\n\n")) {
					if (block.startsWith("data: ")) {
						events.add(JsonMapper.shared().readTree(block.substring(6)));
					}
				}
			}
			return events;
		}

		List<JsonNode> events(String type) {
			return events().stream().filter((event) -> type.equals(event.path("type").asString())).toList();
		}

		long comments() {
			return this.writes.stream().flatMap((text) -> java.util.Arrays.stream(text.split("\n\n")))
				.filter((block) -> block.startsWith(":"))
				.count();
		}

	}

	static OeaPrincipal person(long personId) {
		return new OeaPrincipal(OeaPrincipal.Type.PERSON, null, personId, "P" + personId, UUID.randomUUID(), false,
				Instant.now());
	}

	static EventStreams registry(Clock clock, int max) {
		return new EventStreams(new LiveProperties(true, max), clock, Runnable::run);
	}

	static EventStream open(EventStreams streams, OeaPrincipal principal, Set<String> permissions, Recorder out) {
		EventStreams.Reserved reserved = streams.reserve(principal.sessionId());
		return streams.attach(reserved.reservation(), principal, permissions, out);
	}

}
