package io.oea.app.live;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.live.SseClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Opens event streams for tests and waits until the hub knows them. The server sends the headers of a stream before
 * it registers the stream, so an open connection does not show yet that a change is announced on it (#489).
 */
public final class LiveStreams {

	private static final Duration LIMIT = Duration.ofSeconds(20);

	private LiveStreams() {
	}

	/** Opens a stream of the session; an accepted one is registered when this method returns. */
	public static SseClient open(EventStreams streams, int port, UUID sessionId, String token,
			Map<String, String> headers) throws Exception {
		long before = registered(streams, sessionId);
		SseClient client = SseClient.open(port, token, headers);
		if (client.status() == 200) {
			Instant end = Instant.now().plus(LIMIT);
			while (registered(streams, sessionId) <= before && Instant.now().isBefore(end)) {
				Thread.sleep(10);
			}
			assertThat(registered(streams, sessionId)).as("registered streams of the session").isGreaterThan(before);
		}
		return client;
	}

	private static long registered(EventStreams streams, UUID sessionId) {
		return streams.streams()
			.stream()
			.filter((stream) -> !stream.isClosed() && sessionId.equals(stream.principal().sessionId()))
			.count();
	}

}
