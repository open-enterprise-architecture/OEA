package io.oea.testsupport.live;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A client of the event stream for tests: opens {@code GET /api/v1/events/stream} with the session cookie
 * (and an optional {@code Origin}), keeps the status and headers, and collects the JSON events and the
 * comment lines that arrive, each with the time of its arrival.
 */
public final class SseClient implements AutoCloseable {

	/** An event with the time it reached the client. */
	public record Received(JsonNode event, Instant at) {
	}

	private final HttpResponse<Stream<String>> response;

	private final LinkedBlockingQueue<Received> events = new LinkedBlockingQueue<>();

	private final List<Received> all = new CopyOnWriteArrayList<>();

	private final List<String> comments = new CopyOnWriteArrayList<>();

	private final Thread reader;

	private volatile boolean ended;

	private SseClient(HttpResponse<Stream<String>> response) {
		this.response = response;
		this.reader = Thread.ofVirtual().name("sse-test-reader").start(this::read);
	}

	/** Opens the stream; the status may be an error, whose body is then not read as events. */
	public static SseClient open(int port, String sessionToken, Map<String, String> headers) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/events/stream"))
			.header("Accept", "text/event-stream");
		if (sessionToken != null) {
			request.header("Cookie", "__Host-OEA_SESSION=" + sessionToken);
		}
		headers.forEach(request::header);
		HttpResponse<Stream<String>> response = HttpClient.newHttpClient()
			.send(request.build(), HttpResponse.BodyHandlers.ofLines());
		return new SseClient(response);
	}

	private void read() {
		try (Stream<String> lines = this.response.body()) {
			lines.forEach((line) -> {
				if (line.startsWith("data: ")) {
					Received received = new Received(JsonMapper.shared().readTree(line.substring(6)), Instant.now());
					this.all.add(received);
					this.events.add(received);
				}
				else if (line.startsWith(":")) {
					this.comments.add(line);
				}
			});
		}
		catch (RuntimeException ex) {
			// the stream was closed
		}
		finally {
			this.ended = true;
		}
	}

	public int status() {
		return this.response.statusCode();
	}

	public String header(String name) {
		return this.response.headers().firstValue(name).orElse(null);
	}

	/**
	 * A request for the stream that is expected to be refused; the response is read as text. A stream that
	 * is accepted would never end, so this must only be used where the server answers an error.
	 */
	public static HttpResponse<String> refused(int port, String sessionToken, Map<String, String> headers)
			throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/events/stream"))
			.timeout(Duration.ofSeconds(10));
		if (sessionToken != null) {
			request.header("Cookie", "__Host-OEA_SESSION=" + sessionToken);
		}
		headers.forEach(request::header);
		return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	/** The next event of the type within the timeout, others skipped; null if none came. */
	public Received next(String type, Duration timeout) throws InterruptedException {
		long end = System.nanoTime() + timeout.toNanos();
		while (true) {
			long left = end - System.nanoTime();
			if (left <= 0) {
				return null;
			}
			Received received = this.events.poll(left, TimeUnit.NANOSECONDS);
			if (received == null) {
				return null;
			}
			if (type == null || type.equals(received.event().path("type").asString())) {
				return received;
			}
		}
	}

	/** Every event received so far. */
	public List<Received> received() {
		return new ArrayList<>(this.all);
	}

	public List<String> comments() {
		return new ArrayList<>(this.comments);
	}

	/** Whether the server ended the response. */
	public boolean ended(Duration timeout) throws InterruptedException {
		this.reader.join(timeout.toMillis());
		return this.ended;
	}

	@Override
	public void close() {
		this.reader.interrupt();
		try {
			this.response.body().close();
		}
		catch (RuntimeException ex) {
			// closed already
		}
	}

}
