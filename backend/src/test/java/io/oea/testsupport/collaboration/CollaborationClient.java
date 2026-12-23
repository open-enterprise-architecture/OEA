package io.oea.testsupport.collaboration;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A participant of a collaboration session for tests: a real WebSocket client (JDK) against the started
 * server, with the session cookie and the {@code Origin} a browser would send. It answers pings like a
 * browser, and a client that {@linkplain #connect(Options) does not read} leaves its demand at zero.
 */
public final class CollaborationClient implements AutoCloseable {

	public static final String SUBPROTOCOL = "oea.collaboration.v1";

	/** What the handshake sends; null values are left out of the request. */
	public record Options(int port, UUID diagramId, String sessionToken, String origin, String subprotocol,
			boolean reading, java.util.Map<String, String> headers, String path) {

		public static Options of(int port, UUID diagramId, String sessionToken) {
			return new Options(port, diagramId, sessionToken, "http://localhost:" + port, SUBPROTOCOL, true,
					java.util.Map.of(), null);
		}

		/** A connection to another path of the API than the collaboration session of a diagram, e.g. {@code /entities/1/presence}. */
		public static Options ofPath(int port, String path, String sessionToken, String subprotocol) {
			return new Options(port, null, sessionToken, "http://localhost:" + port, subprotocol, true,
					java.util.Map.of(), path);
		}

		public Options origin(String value) {
			return new Options(this.port, this.diagramId, this.sessionToken, value, this.subprotocol, this.reading,
					this.headers, this.path);
		}

		public Options subprotocol(String value) {
			return new Options(this.port, this.diagramId, this.sessionToken, this.origin, value, this.reading,
					this.headers, this.path);
		}

		public Options reading(boolean value) {
			return new Options(this.port, this.diagramId, this.sessionToken, this.origin, this.subprotocol, value,
					this.headers, this.path);
		}

		public Options header(String name, String value) {
			java.util.Map<String, String> all = new java.util.HashMap<>(this.headers);
			all.put(name, value);
			return new Options(this.port, this.diagramId, this.sessionToken, this.origin, this.subprotocol,
					this.reading, all, this.path);
		}

	}

	/** A refused handshake. */
	public record Refused(int status, String body) {
	}

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();

	private final CountDownLatch closed = new CountDownLatch(1);

	private final AtomicInteger pings = new AtomicInteger();

	private final boolean reading;

	private volatile boolean answerPings = true;

	private volatile WebSocket socket;

	private volatile int closeCode = -1;

	private volatile String closeReason;

	private volatile String protocol;

	private CollaborationClient(boolean reading) {
		this.reading = reading;
	}

	/** Opens the session; throws {@link RefusedException} if the handshake is refused. */
	public static CollaborationClient connect(Options options) {
		CollaborationClient client = new CollaborationClient(options.reading());
		WebSocket.Builder builder = HttpClient.newHttpClient().newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
		if (options.sessionToken() != null) {
			builder.header("Cookie", "__Host-OEA_SESSION=" + options.sessionToken());
		}
		if (options.origin() != null) {
			builder.header("Origin", options.origin());
		}
		options.headers().forEach(builder::header);
		if (options.subprotocol() != null) {
			builder.subprotocols(options.subprotocol());
		}
		URI uri = URI.create("ws://localhost:" + options.port() + "/api/v1" + ((options.path() != null) ? options.path()
				: "/diagrams/" + options.diagramId() + "/collaboration"));
		try {
			client.socket = builder.buildAsync(uri, client.listener()).get(15, TimeUnit.SECONDS);
			client.protocol = client.socket.getSubprotocol();
			return client;
		}
		catch (java.util.concurrent.ExecutionException ex) {
			if (ex.getCause() instanceof WebSocketHandshakeException handshake) {
				HttpResponse<?> response = handshake.getResponse();
				throw new RefusedException(new Refused(response.statusCode(), body(response)));
			}
			throw new IllegalStateException(ex);
		}
		catch (InterruptedException | java.util.concurrent.TimeoutException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The refusal of a handshake that must not succeed. */
	public static Refused refused(Options options) {
		try {
			connect(options).close();
		}
		catch (RefusedException ex) {
			return ex.refused();
		}
		throw new AssertionError("the handshake was not refused");
	}

	/** Thrown by {@link #connect} for a refused handshake. */
	public static final class RefusedException extends RuntimeException {

		private final transient Refused refused;

		RefusedException(Refused refused) {
			super("handshake refused with " + refused.status());
			this.refused = refused;
		}

		public Refused refused() {
			return this.refused;
		}

	}

	private static String body(HttpResponse<?> response) {
		Object body = response.body();
		if (body instanceof java.io.InputStream stream) {
			try (stream) {
				return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			}
			catch (java.io.IOException ex) {
				return "";
			}
		}
		return (body == null) ? "" : body.toString();
	}

	private WebSocket.Listener listener() {
		return new WebSocket.Listener() {

			private final StringBuilder text = new StringBuilder();

			@Override
			public void onOpen(WebSocket webSocket) {
				if (CollaborationClient.this.reading) {
					webSocket.request(1);
				}
			}

			@Override
			public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
				this.text.append(data);
				if (last) {
					String complete = this.text.toString();
					this.text.setLength(0);
					CollaborationClient.this.messages.add(MAPPER.readTree(complete));
				}
				webSocket.request(1);
				return null;
			}

			@Override
			public CompletionStage<?> onPing(WebSocket webSocket, ByteBuffer message) {
				CollaborationClient.this.pings.incrementAndGet();
				if (CollaborationClient.this.answerPings) {
					webSocket.sendPong(message);
				}
				webSocket.request(1);
				return null;
			}

			@Override
			public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
				CollaborationClient.this.closeCode = statusCode;
				CollaborationClient.this.closeReason = reason;
				CollaborationClient.this.closed.countDown();
				return null;
			}

			@Override
			public void onError(WebSocket webSocket, Throwable error) {
				if (CollaborationClient.this.closeCode == -1) {
					CollaborationClient.this.closeCode = 1006;
					CollaborationClient.this.closeReason = String.valueOf(error);
				}
				CollaborationClient.this.closed.countDown();
			}

		};
	}

	/** Whether pings are answered; a client that does not is a connection that is lost without a close. */
	public void answerPings(boolean answer) {
		this.answerPings = answer;
	}

	public String subprotocol() {
		return this.protocol;
	}

	/** One send at a time: the socket refuses a second one while the first is pending, and tests send from several threads. */
	public synchronized void send(String text) {
		try {
			this.socket.sendText(text, true).get(10, TimeUnit.SECONDS);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Sends the text without waiting; used to flood a connection. */
	public void sendAsync(String text) {
		try {
			this.socket.sendText(text, true).join();
		}
		catch (CompletionException ex) {
			// the server closed the connection
		}
	}

	public void pointer(Object x, Object y) {
		send("{\"type\":\"pointer\",\"x\":" + x + ",\"y\":" + y + "}");
	}

	public void selection(UUID... shapeIds) {
		List<String> quoted = new ArrayList<>();
		for (UUID id : shapeIds) {
			quoted.add("\"" + id + "\"");
		}
		send("{\"type\":\"selection\",\"shapeIds\":[" + String.join(",", quoted) + "]}");
	}

	/** An unsolicited pong, which counts as a frame of this connection. */
	public void pong() {
		try {
			this.socket.sendPong(ByteBuffer.allocate(0)).get(10, TimeUnit.SECONDS);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The next message, or null after the timeout. */
	public JsonNode next(Duration timeout) {
		try {
			return this.messages.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	public JsonNode next() {
		return next(Duration.ofSeconds(10));
	}

	/** The next message of the type, skipping others; null after the timeout. */
	public JsonNode next(String type) {
		long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (System.nanoTime() < end) {
			JsonNode message = next(Duration.ofMillis(200));
			if (message != null && type.equals(message.path("type").asString())) {
				return message;
			}
		}
		return null;
	}

	/** Starts to read again after a client that did not read. */
	public void resume() {
		this.socket.request(Long.MAX_VALUE);
	}

	/** Whether no message arrives within the time. */
	public boolean quiet(Duration within) {
		return next(within) == null;
	}

	public int pings() {
		return this.pings.get();
	}

	/** Waits for the close; the code is -1 if the connection is still open. */
	public int awaitClose(Duration timeout) {
		try {
			this.closed.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		return this.closeCode;
	}

	public int closeCode() {
		return this.closeCode;
	}

	public String closeReason() {
		return this.closeReason;
	}

	@Override
	public void close() {
		WebSocket current = this.socket;
		if (current != null && !current.isOutputClosed()) {
			try {
				current.sendClose(WebSocket.NORMAL_CLOSURE, "").get(5, TimeUnit.SECONDS);
			}
			catch (Exception ex) {
				current.abort();
			}
		}
	}

	/** Drops the connection without a close handshake, like a lost network. */
	public void abort() {
		this.socket.abort();
	}

}
