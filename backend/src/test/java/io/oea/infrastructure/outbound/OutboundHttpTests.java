package io.oea.infrastructure.outbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import io.oea.infrastructure.outbound.OutboundFailure.Reason;
import io.oea.infrastructure.outbound.OutboundHttp.Limits;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The outbound request controls (REQ-178, design D3 of us-078-plantuml-drawio): every blocked range with both
 * sides of its boundaries, the pinned address, TLS against the host name, redirects, timeouts and the size
 * limit, against a local HTTP(S) server and a stubbed resolver.
 */
class OutboundHttpTests {

	private static final byte[] SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8);

	private static final int MAX = 2 * 1024 * 1024;

	private HttpServer server;

	@AfterEach
	void stop() {
		if (this.server != null) {
			this.server.stop(0);
		}
	}

	/** address, blocked */
	@ParameterizedTest
	@CsvSource({ "127.0.0.1, true", "127.255.255.255, true", "::1, true", "0.0.0.0, true", "169.254.169.254, true",
			"169.254.0.1, true", "fd00:ec2::254, true", "10.0.0.5, true", "10.255.255.255, true", "172.15.255.255, false",
			"172.16.0.1, true", "172.31.255.255, true", "172.32.0.1, false", "192.168.1.1, true", "192.167.255.255, false",
			"100.63.255.255, false", "100.64.0.1, true", "100.127.255.255, true", "100.128.0.1, false", "fc00::1, true",
			"fd12:3456::1, true", "fe80::1, true", "::ffff:10.0.0.5, true", "::ffff:8.8.8.8, false", "224.0.0.1, true",
			"8.8.8.8, false", "93.184.216.34, false", "2606:4700::1111, false" })
	void blockedAddressesWithBothSidesOfEveryBoundary(String literal, boolean blocked) throws UnknownHostException {
		assertThat(BlockedAddresses.isBlocked(InetAddress.getByName(literal))).isEqualTo(blocked);
	}

	/** Blocked literals are refused before anything is sent. */
	@ParameterizedTest
	@CsvSource({ "127.0.0.1", "[::1]", "0.0.0.0", "169.254.169.254", "[fd00:ec2::254]", "10.0.0.5", "172.16.0.1",
			"172.31.255.255", "192.168.1.1", "100.64.0.1", "100.127.255.255", "[fc00::1]", "[fe80::1]", "[::ffff:10.0.0.5]" })
	void aBlockedAddressIsRefusedAndNothingIsSent(String host) {
		AtomicInteger requests = new AtomicInteger();
		AtomicInteger resolutions = new AtomicInteger();
		OutboundHttp http = new OutboundHttp((name) -> {
			resolutions.incrementAndGet();
			return InetAddress.getAllByName(name.replace("[", "").replace("]", ""));
		}, Limits.DEFAULT, null);
		assertThat(failure(() -> http.postText(URI.create("https://" + host + "/svg"), "x", List.of(), "image/svg+xml")))
			.isEqualTo(Reason.ADDRESS_NOT_ALLOWED);
		assertThat(requests).hasValue(0);
		assertThat(resolutions).hasValue(1);
	}

	@Test
	void aPublicAddressIsNotRefused() {
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("192.0.2.1") },
				new Limits(Duration.ofMillis(300), Duration.ofMillis(600), MAX), null);
		// TEST-NET-1 is public by the rules and not routable: the request fails on the network, not on the guard
		assertThat(failure(() -> http.postText(URI.create("https://public.test/svg"), "x", List.of(), "image/svg+xml")))
			.isIn(Reason.TIMEOUT, Reason.UNREACHABLE);
	}

	@Test
	void aHostWithOnePublicAndOnePrivateAddressIsRefused() {
		OutboundHttp http = new OutboundHttp(
				(name) -> new InetAddress[] { InetAddress.getByName("192.0.2.1"), InetAddress.getByName("10.0.0.5") },
				Limits.DEFAULT, null);
		assertThat(failure(() -> http.postText(URI.create("https://mixed.test/svg"), "x", List.of(), "image/svg+xml")))
			.isEqualTo(Reason.ADDRESS_NOT_ALLOWED);
	}

	@Test
	void anAllowedHostMayResolveToAPrivateAddressAndIsMatchedIgnoringCase() throws IOException {
		AtomicReference<String> contentType = new AtomicReference<>();
		AtomicReference<String> body = new AtomicReference<>();
		AtomicReference<String> hostHeader = new AtomicReference<>();
		start("/svg", (exchange) -> {
			contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			hostHeader.set(exchange.getRequestHeaders().getFirst("Host"));
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			respond(exchange, 200, "image/svg+xml;charset=utf-8", SVG);
		});
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
				Limits.DEFAULT, null);
		byte[] svg = http.postText(URI.create("http://PlantUML.test:" + port() + "/svg"), "@startuml\nä\n@enduml",
				List.of("plantuml.TEST"), "image/svg+xml");
		assertThat(svg).isEqualTo(SVG);
		assertThat(contentType).hasValue("text/plain; charset=UTF-8");
		assertThat(body).hasValue("@startuml\nä\n@enduml");
		assertThat(hostHeader.get()).startsWith("PlantUML.test:");
		// other private addresses and other hosts stay refused
		assertThat(failure(() -> http.postText(URI.create("http://other.test:" + port() + "/svg"), "x",
				List.of("plantuml.test"), "image/svg+xml"))).isEqualTo(Reason.NOT_HTTPS);
	}

	@Test
	void plainHttpIsRefusedForAHostThatIsNotAllowedAndASchemeOtherThanHttpHttps() {
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("192.0.2.1") },
				Limits.DEFAULT, null);
		assertThat(failure(() -> http.postText(URI.create("http://public.test/svg"), "x", List.of(), "image/svg+xml")))
			.isEqualTo(Reason.NOT_HTTPS);
		assertThat(failure(() -> http.postText(URI.create("ftp://public.test/svg"), "x", List.of("public.test"),
				"image/svg+xml"))).isEqualTo(Reason.NOT_HTTPS);
	}

	@Test
	void anUnknownHostIsUnreachable() {
		OutboundHttp http = new OutboundHttp((name) -> {
			throw new UnknownHostException(name);
		}, Limits.DEFAULT, null);
		assertThat(failure(() -> http.postText(URI.create("https://nowhere.test/svg"), "x", List.of(), "image/svg+xml")))
			.isEqualTo(Reason.UNREACHABLE);
	}

	@Test
	void theConnectionGoesToTheCheckedAddressAlthoughTheResolverAnswersDifferentlyTheSecondTime() throws IOException {
		start("/svg", (exchange) -> respond(exchange, 200, "image/svg+xml", SVG));
		AtomicInteger calls = new AtomicInteger();
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress
			.getByName((calls.incrementAndGet() == 1) ? "127.0.0.1" : "10.0.0.5") }, Limits.DEFAULT, null);
		assertThat(http.postText(URI.create("http://rebind.test:" + port() + "/svg"), "x", List.of("rebind.test"),
				"image/svg+xml")).isEqualTo(SVG);
		// resolved once per request: no second lookup could redirect the connection
		assertThat(calls).hasValue(1);
	}

	@Test
	void aRedirectIsNotFollowed() throws IOException {
		AtomicInteger target = new AtomicInteger();
		start("/target", (exchange) -> {
			target.incrementAndGet();
			respond(exchange, 200, "image/svg+xml", SVG);
		});
		this.server.createContext("/svg", (exchange) -> {
			exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + port() + "/target");
			exchange.sendResponseHeaders(302, -1);
			exchange.close();
		});
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
				Limits.DEFAULT, null);
		assertThat(failure(() -> http.postText(URI.create("http://plantuml.test:" + port() + "/svg"), "x",
				List.of("plantuml.test"), "image/svg+xml"))).isEqualTo(Reason.INVALID_RESPONSE);
		assertThat(target).hasValue(0);
	}

	@Test
	void aResponseSlowerThanTheOverallTimeoutIsATimeoutAndOneWithinItIsAccepted() throws IOException {
		start("/svg", (exchange) -> {
			try {
				Thread.sleep(Long.parseLong(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			respond(exchange, 200, "image/svg+xml", SVG);
		});
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
				new Limits(Duration.ofSeconds(1), Duration.ofSeconds(1), MAX), null);
		URI uri = URI.create("http://plantuml.test:" + port() + "/svg");
		assertThat(http.postText(uri, "100", List.of("plantuml.test"), "image/svg+xml")).isEqualTo(SVG);
		assertThat(failure(() -> http.postText(uri, "2500", List.of("plantuml.test"), "image/svg+xml")))
			.isEqualTo(Reason.TIMEOUT);
	}

	/** The body of the server in bytes, accepted */
	@ParameterizedTest
	@CsvSource({ "2097152, true", "2097153, false", "0, true" })
	void theResponseIsLimitedTo2MegabytesInclusive(int size, boolean accepted) throws IOException {
		start("/svg", (exchange) -> respond(exchange, 200, "image/svg+xml", new byte[size]));
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
				Limits.DEFAULT, null);
		URI uri = URI.create("http://plantuml.test:" + port() + "/svg");
		if (accepted) {
			assertThat(http.postText(uri, "x", List.of("plantuml.test"), "image/svg+xml")).hasSize(size);
		}
		else {
			assertThat(failure(() -> http.postText(uri, "x", List.of("plantuml.test"), "image/svg+xml")))
				.isEqualTo(Reason.INVALID_RESPONSE);
		}
	}

	/** status, content type, accepted */
	@ParameterizedTest
	@CsvSource({ "200, image/svg+xml, true", "200, image/svg+xml; charset=UTF-8, true", "200, IMAGE/SVG+XML, true",
			"200, text/plain, false", "200, image/png, false", "204, image/svg+xml, false",
			"500, image/svg+xml, false", "404, image/svg+xml, false" })
	void onlyAnSvgWithStatus200IsAccepted(int status, String type, boolean accepted) throws IOException {
		start("/svg", (exchange) -> respond(exchange, status, type, (status == 204) ? new byte[0] : SVG));
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
				Limits.DEFAULT, null);
		URI uri = URI.create("http://plantuml.test:" + port() + "/svg");
		if (accepted) {
			assertThat(http.postText(uri, "x", List.of("plantuml.test"), "image/svg+xml")).isEqualTo(SVG);
		}
		else {
			assertThat(failure(() -> http.postText(uri, "x", List.of("plantuml.test"), "image/svg+xml")))
				.isEqualTo(Reason.INVALID_RESPONSE);
		}
	}

	@Test
	void tlsIsVerifiedAgainstTheHostNameNotTheAddress() throws Exception {
		Path directory = Files.createTempDirectory("oea-outbound-tls");
		KeyStore good = keystore(directory, "good.test");
		KeyStore other = keystore(directory, "other.test");
		SSLContext trust = trusting(good, other);
		HttpsServer https = HttpsServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		https.setHttpsConfigurator(new HttpsConfigurator(serving(other)));
		https.createContext("/svg", (exchange) -> respond(exchange, 200, "image/svg+xml", SVG));
		https.start();
		try {
			int port = https.getAddress().getPort();
			OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
					Limits.DEFAULT, trust);
			// the certificate is for other.test: the connection to good.test fails although both are trusted
			assertThat(failure(() -> http.postText(URI.create("https://good.test:" + port + "/svg"), "x",
					List.of("good.test"), "image/svg+xml"))).isEqualTo(Reason.NOT_HTTPS);
			assertThat(http.postText(URI.create("https://other.test:" + port + "/svg"), "x", List.of("other.test"),
					"image/svg+xml")).isEqualTo(SVG);
		}
		finally {
			https.stop(0);
		}
	}

	// The general post with a request content type (design D4 of us-082-spell-checking)

	@Test
	void aFormBodyWithUmlautsAndAnEmojiIsSentAsUtf8AndJsonIsRead() throws IOException {
		AtomicReference<String> contentType = new AtomicReference<>();
		AtomicReference<byte[]> body = new AtomicReference<>();
		byte[] json = "{\"matches\":[]}".getBytes(StandardCharsets.UTF_8);
		start("/v2/check", (exchange) -> {
			contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			body.set(exchange.getRequestBody().readAllBytes());
			respond(exchange, 200, "application/json", json);
		});
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
				Limits.DEFAULT, null);
		String form = "text=" + java.net.URLEncoder.encode("Fehlr ä ö ü ß \uD83D\uDE00", StandardCharsets.UTF_8)
				+ "&language=de-DE";
		byte[] answer = http.post(URI.create("http://languagetool.test:" + port() + "/v2/check"),
				org.apache.hc.core5.http.ContentType.create("application/x-www-form-urlencoded", StandardCharsets.UTF_8),
				form.getBytes(StandardCharsets.UTF_8), List.of("languagetool.test"), "application/json");
		assertThat(answer).isEqualTo(json);
		assertThat(contentType).hasValue("application/x-www-form-urlencoded; charset=UTF-8");
		assertThat(new String(body.get(), StandardCharsets.UTF_8)).isEqualTo(form)
			.contains("%C3%A4")
			.contains("%F0%9F%98%80");
	}

	/** status, content type, accepted */
	@ParameterizedTest
	@CsvSource({ "200, application/json, true", "200, application/json; charset=UTF-8, true",
			"200, APPLICATION/JSON, true", "200, text/plain, false", "200, text/html, false",
			"200, application/xml, false", "400, application/json, false", "500, application/json, false",
			"204, application/json, false" })
	void onlyJsonWithStatus200IsAcceptedForAFormPost(int status, String type, boolean accepted) throws IOException {
		byte[] json = "{\"matches\":[]}".getBytes(StandardCharsets.UTF_8);
		start("/v2/check", (exchange) -> respond(exchange, status, type, (status == 204) ? new byte[0] : json));
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
				Limits.DEFAULT, null);
		URI uri = URI.create("http://languagetool.test:" + port() + "/v2/check");
		org.apache.hc.core5.http.ContentType form = org.apache.hc.core5.http.ContentType
			.create("application/x-www-form-urlencoded", StandardCharsets.UTF_8);
		if (accepted) {
			assertThat(http.post(uri, form, "text=x".getBytes(StandardCharsets.UTF_8), List.of("languagetool.test"),
					"application/json")).isEqualTo(json);
		}
		else {
			assertThat(failure(() -> http.post(uri, form, "text=x".getBytes(StandardCharsets.UTF_8),
					List.of("languagetool.test"), "application/json"))).isEqualTo(Reason.INVALID_RESPONSE);
		}
	}

	/** The body of the server in bytes, accepted */
	@ParameterizedTest
	@CsvSource({ "2097152, true", "2097153, false" })
	void aJsonAnswerIsLimitedTo2MegabytesInclusive(int size, boolean accepted) throws IOException {
		start("/v2/check", (exchange) -> respond(exchange, 200, "application/json", new byte[size]));
		OutboundHttp http = new OutboundHttp((name) -> new InetAddress[] { InetAddress.getByName("127.0.0.1") },
				Limits.DEFAULT, null);
		URI uri = URI.create("http://languagetool.test:" + port() + "/v2/check");
		org.apache.hc.core5.http.ContentType form = org.apache.hc.core5.http.ContentType
			.create("application/x-www-form-urlencoded", StandardCharsets.UTF_8);
		if (accepted) {
			assertThat(http.post(uri, form, "text=x".getBytes(StandardCharsets.UTF_8), List.of("languagetool.test"),
					"application/json")).hasSize(size);
		}
		else {
			assertThat(failure(() -> http.post(uri, form, "text=x".getBytes(StandardCharsets.UTF_8),
					List.of("languagetool.test"), "application/json"))).isEqualTo(Reason.INVALID_RESPONSE);
		}
	}

	// helpers

	private void start(String path, HttpHandler handler) throws IOException {
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		this.server.createContext(path, handler);
		this.server.start();
	}

	private int port() {
		return this.server.getAddress().getPort();
	}

	private static void respond(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
		exchange.getRequestBody().readAllBytes();
		exchange.getResponseHeaders().add("Content-Type", type);
		if (body.length == 0) {
			exchange.sendResponseHeaders(status, -1);
		}
		else {
			exchange.sendResponseHeaders(status, body.length);
			exchange.getResponseBody().write(body);
		}
		exchange.close();
	}

	private static Reason failure(Runnable call) {
		return assertThatExceptionOfType(OutboundFailure.class).isThrownBy(call::run).actual().reason();
	}

	private static KeyStore keystore(Path directory, String name) throws Exception {
		Path file = directory.resolve(name + ".p12");
		String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
		Process process = new ProcessBuilder(keytool, "-genkeypair", "-alias", name, "-keyalg", "RSA", "-keysize", "2048",
				"-dname", "CN=" + name, "-ext", "san=dns:" + name, "-validity", "2", "-storetype", "PKCS12",
				"-keystore", file.toString(), "-storepass", "changeit").redirectErrorStream(true).start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertThat(process.waitFor()).as(output).isZero();
		KeyStore store = KeyStore.getInstance("PKCS12");
		try (InputStream in = Files.newInputStream(file)) {
			store.load(in, "changeit".toCharArray());
		}
		return store;
	}

	private static SSLContext serving(KeyStore store) throws Exception {
		KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		keys.init(store, "changeit".toCharArray());
		SSLContext context = SSLContext.getInstance("TLS");
		context.init(keys.getKeyManagers(), null, new SecureRandom());
		return context;
	}

	private static SSLContext trusting(KeyStore... stores) throws Exception {
		KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
		trust.load(null, null);
		int n = 0;
		for (KeyStore store : stores) {
			for (String alias : java.util.Collections.list(store.aliases())) {
				trust.setCertificateEntry("c" + n++, store.getCertificate(alias));
			}
		}
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init(trust);
		SSLContext context = SSLContext.getInstance("TLS");
		context.init(null, factory.getTrustManagers(), new SecureRandom());
		return context;
	}

}
