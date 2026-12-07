package io.oea.testsupport.auth;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.oea.testsupport.containers.OeaKeycloak;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A stub identity provider endpoint for the online token validation (change us-001-online-token-validation, US-001
 * AC4): a JDK {@link HttpServer} on {@code 127.0.0.1} that serves the discovery document of the development realm with
 * {@code userinfo_endpoint} pointing at itself, and answers the userinfo request in a chosen {@link Mode}. It counts the
 * calls and remembers the access token it received.
 */
public final class UserinfoStub implements AutoCloseable {

	/** How the stub answers the userinfo request. */
	public enum Mode {

		/** Forwards the request to the userinfo endpoint of Keycloak, which really checks the token and its session. */
		FORWARD,
		/** Answers with {@link #status(int)} and no body. */
		STATUS,
		/** Answers 200 with a JSON object that has another {@code sub}. */
		OTHER_SUBJECT,
		/** Answers 200 with a JSON object without {@code sub}. */
		NO_SUBJECT,
		/** Answers 200 with a body that is not JSON (a signed userinfo JWT). */
		NOT_JSON,
		/** Answers 200 with a JSON array. */
		NOT_AN_OBJECT,
		/** Redirects to {@code /redirect-target}, which counts its calls. */
		REDIRECT,
		/** Closes the connection without an answer. */
		CLOSE

	}

	private final HttpServer server;

	private final String keycloakUserinfo;

	private final AtomicInteger userinfoCalls = new AtomicInteger();

	private final AtomicInteger redirectTargetCalls = new AtomicInteger();

	private final AtomicReference<String> accessToken = new AtomicReference<>();

	private volatile Mode mode = Mode.FORWARD;

	private volatile int status = 200;

	private volatile long delayMillis;

	private volatile boolean withUserinfoEndpoint = true;

	public UserinfoStub() throws IOException {
		this.keycloakUserinfo = keycloakDocument().path("userinfo_endpoint").asString();
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.server.setExecutor(Executors.newCachedThreadPool());
		this.server.createContext("/.well-known/openid-configuration", this::discovery);
		this.server.createContext("/userinfo", this::userinfo);
		this.server.createContext("/redirect-target", (exchange) -> {
			this.redirectTargetCalls.incrementAndGet();
			reply(exchange, 200, "{\"sub\":\"redirected\"}");
		});
		this.server.start();
	}

	/** Base URL; used as discovery location of the development realm. */
	public String location() {
		return "http://127.0.0.1:" + this.server.getAddress().getPort();
	}

	/** Application arguments that make the application fetch the discovery document of the development realm here. */
	public String[] discoveryArguments() {
		return new String[] { "--oea.security.oidc.discovery-locations[0].issuer=" + OeaKeycloak.issuer(),
				"--oea.security.oidc.discovery-locations[0].location=" + location() };
	}

	public UserinfoStub mode(Mode mode) {
		this.mode = mode;
		return this;
	}

	public UserinfoStub status(int status) {
		this.mode = Mode.STATUS;
		this.status = status;
		return this;
	}

	/** Delays every answer of the userinfo endpoint. */
	public UserinfoStub delay(long millis) {
		this.delayMillis = millis;
		return this;
	}

	/** Whether the discovery document names the userinfo endpoint. */
	public UserinfoStub withUserinfoEndpoint(boolean withUserinfoEndpoint) {
		this.withUserinfoEndpoint = withUserinfoEndpoint;
		return this;
	}

	public int userinfoCalls() {
		return this.userinfoCalls.get();
	}

	public int redirectTargetCalls() {
		return this.redirectTargetCalls.get();
	}

	/** The access token of the last userinfo request, or {@code null}. */
	public String lastAccessToken() {
		return this.accessToken.get();
	}

	@Override
	public void close() {
		this.server.stop(0);
	}

	private void discovery(HttpExchange exchange) throws IOException {
		ObjectNode document = (ObjectNode) keycloakDocument();
		if (this.withUserinfoEndpoint) {
			document.put("userinfo_endpoint", location() + "/userinfo");
		}
		else {
			document.remove("userinfo_endpoint");
		}
		reply(exchange, 200, document.toString());
	}

	private void userinfo(HttpExchange exchange) throws IOException {
		this.userinfoCalls.incrementAndGet();
		String authorization = exchange.getRequestHeaders().getFirst("Authorization");
		if (authorization != null && authorization.startsWith("Bearer ")) {
			this.accessToken.set(authorization.substring("Bearer ".length()));
		}
		sleep();
		switch (this.mode) {
			case FORWARD -> forward(exchange, authorization);
			case STATUS -> reply(exchange, this.status, "");
			case OTHER_SUBJECT -> reply(exchange, 200, "{\"sub\":\"another-subject\"}");
			case NO_SUBJECT -> reply(exchange, 200, "{\"email\":\"someone@example.org\"}");
			case NOT_JSON -> reply(exchange, 200, "eyJhbGciOiJSUzI1NiJ9.e30.signature", "application/jwt");
			case NOT_AN_OBJECT -> reply(exchange, 200, "[\"sub\"]");
			case REDIRECT -> {
				exchange.getResponseHeaders().add("Location", location() + "/redirect-target");
				reply(exchange, 302, "");
			}
			case CLOSE -> exchange.close();
		}
	}

	private void forward(HttpExchange exchange, String authorization) throws IOException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.keycloakUserinfo)).GET();
		if (authorization != null) {
			request.header("Authorization", authorization);
		}
		try {
			HttpResponse<String> answer = HttpClient.newHttpClient()
				.send(request.build(), HttpResponse.BodyHandlers.ofString());
			reply(exchange, answer.statusCode(), answer.body());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			exchange.close();
		}
	}

	private void sleep() {
		if (this.delayMillis > 0) {
			try {
				Thread.sleep(this.delayMillis);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static JsonNode keycloakDocument() throws IOException {
		try {
			HttpResponse<String> response = HttpClient.newHttpClient()
				.send(HttpRequest.newBuilder(URI.create(OeaKeycloak.issuer() + "/.well-known/openid-configuration"))
					.GET()
					.build(), HttpResponse.BodyHandlers.ofString());
			return JsonMapper.shared().readTree(response.body());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IOException(ex);
		}
	}

	private static void reply(HttpExchange exchange, int status, String body) throws IOException {
		reply(exchange, status, body, "application/json");
	}

	private static void reply(HttpExchange exchange, int status, String body, String contentType) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", contentType);
		exchange.sendResponseHeaders(status, (bytes.length == 0) ? -1 : bytes.length);
		if (bytes.length > 0) {
			exchange.getResponseBody().write(bytes);
		}
		exchange.close();
	}

}
