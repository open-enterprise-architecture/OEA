package io.oea.infrastructure.outbound;

import io.oea.infrastructure.outbound.OutboundFailure.Reason;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.util.Timeout;
import org.springframework.stereotype.Component;

/**
 * Outbound HTTP requests under the outbound request controls (REQ-178, design D3 of
 * us-078-plantuml-drawio), on Apache HttpClient 5: the host is resolved once, every address must be
 * public unless the host is allowed, and the connection goes to exactly the checked addresses (no
 * second DNS answer can redirect it), while SNI and the certificate check use the host of the URL.
 * Redirects are not followed, no proxy of the environment is used, connections are not reused, the
 * request has a connect timeout and an overall deadline, and the response is limited in size.
 */
@Component
public class OutboundHttp {

	/** Resolves a host name; the production resolver is the system one. */
	@FunctionalInterface
	public interface Resolver {

		InetAddress[] resolve(String host) throws UnknownHostException;

	}

	/** Timeouts and the size limit of a request. */
	public record Limits(Duration connectTimeout, Duration overallTimeout, int maxResponseBytes) {

		public static final Limits DEFAULT = new Limits(Duration.ofSeconds(5), Duration.ofSeconds(10), 2 * 1024 * 1024);

	}

	private static final ScheduledExecutorService DEADLINES = Executors.newSingleThreadScheduledExecutor((task) -> {
		Thread thread = new Thread(task, "outbound-deadline");
		thread.setDaemon(true);
		return thread;
	});

	private final Resolver resolver;

	private final Limits limits;

	private final SSLContext sslContext;

	public OutboundHttp() {
		this(InetAddress::getAllByName, Limits.DEFAULT, null);
	}

	/** For tests: a stubbed resolver, shortened limits and a trust of their own. */
	public OutboundHttp(Resolver resolver, Limits limits, SSLContext sslContext) {
		this.resolver = resolver;
		this.limits = limits;
		this.sslContext = sslContext;
	}

	/**
	 * Posts {@code body} as {@code text/plain; charset=UTF-8} and returns the body of a 200 answer of the
	 * media type {@code expectedType}.
	 * @param allowedHosts hosts (ignoring case) that may resolve to non-public addresses and may be
	 * reached over plain HTTP
	 * @throws OutboundFailure with the reason of the refusal or failure
	 */
	public byte[] postText(URI uri, String body, Collection<String> allowedHosts, String expectedType) {
		return post(uri, ContentType.create("text/plain", StandardCharsets.UTF_8), body.getBytes(StandardCharsets.UTF_8),
				allowedHosts, expectedType);
	}

	/**
	 * Posts {@code body} with the content type {@code requestType} and returns the body of a 200 answer of the
	 * media type {@code expectedType} (compared without parameters). The checks, the pinning, the timeouts and the
	 * size limit are those of {@link #postText}.
	 * @throws OutboundFailure with the reason of the refusal or failure
	 */
	public byte[] post(URI uri, ContentType requestType, byte[] body, Collection<String> allowedHosts,
			String expectedType) {
		String host = host(uri);
		boolean allowed = allowedHosts.stream().anyMatch((entry) -> entry.equalsIgnoreCase(host));
		String scheme = (uri.getScheme() != null) ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
		if (!scheme.equals("https") && !(scheme.equals("http") && allowed)) {
			throw new OutboundFailure(Reason.NOT_HTTPS);
		}
		InetAddress[] addresses = resolve(host);
		if (!allowed && Arrays.stream(addresses).anyMatch(BlockedAddresses::isBlocked)) {
			throw new OutboundFailure(Reason.ADDRESS_NOT_ALLOWED);
		}
		DnsResolver pinned = new DnsResolver() {
			@Override
			public InetAddress[] resolve(String ignored) {
				return addresses.clone();
			}

			@Override
			public String resolveCanonicalHostname(String ignored) {
				return host;
			}
		};
		AtomicBoolean deadlineHit = new AtomicBoolean();
		try (PoolingHttpClientConnectionManager manager = connectionManager(pinned);
				CloseableHttpClient client = client(manager)) {
			HttpPost post = new HttpPost(uri);
			post.setEntity(new ByteArrayEntity(body, requestType));
			ScheduledFuture<?> deadline = DEADLINES.schedule(() -> {
				deadlineHit.set(true);
				post.abort();
			}, this.limits.overallTimeout().toMillis(), TimeUnit.MILLISECONDS);
			try {
				return client.execute(post, (response) -> {
					if (response.getCode() != 200) {
						throw new OutboundFailure(Reason.INVALID_RESPONSE);
					}
					Header type = response.getFirstHeader("Content-Type");
					if (type == null || !mediaType(type.getValue()).equals(expectedType)) {
						throw new OutboundFailure(Reason.INVALID_RESPONSE);
					}
					return read(response.getEntity());
				});
			}
			finally {
				deadline.cancel(false);
			}
		}
		catch (OutboundFailure ex) {
			throw ex;
		}
		catch (IOException ex) {
			throw new OutboundFailure(deadlineHit.get() ? Reason.TIMEOUT : reasonOf(ex), ex);
		}
		catch (RuntimeException ex) {
			throw new OutboundFailure(deadlineHit.get() ? Reason.TIMEOUT : Reason.UNREACHABLE, ex);
		}
	}

	private InetAddress[] resolve(String host) {
		try {
			InetAddress[] addresses = this.resolver.resolve(host);
			if (addresses == null || addresses.length == 0) {
				throw new OutboundFailure(Reason.UNREACHABLE);
			}
			return addresses;
		}
		catch (UnknownHostException ex) {
			throw new OutboundFailure(Reason.UNREACHABLE, ex);
		}
	}

	private PoolingHttpClientConnectionManager connectionManager(DnsResolver dns) {
		ClientTlsStrategyBuilder tls = ClientTlsStrategyBuilder.create();
		if (this.sslContext != null) {
			tls.setSslContext(this.sslContext);
		}
		return PoolingHttpClientConnectionManagerBuilder.create()
			.setDnsResolver(dns)
			.setTlsSocketStrategy(tls.buildClassic())
			.setMaxConnTotal(1)
			.setMaxConnPerRoute(1)
			.setDefaultConnectionConfig(ConnectionConfig.custom()
				.setConnectTimeout(Timeout.ofMilliseconds(this.limits.connectTimeout().toMillis()))
				.setSocketTimeout(Timeout.ofMilliseconds(this.limits.overallTimeout().toMillis()))
				.build())
			.build();
	}

	/** No redirects, no retries and no proxy of the environment ({@code useSystemProperties} is not called). */
	private static CloseableHttpClient client(PoolingHttpClientConnectionManager manager) {
		HttpClientBuilder builder = HttpClients.custom()
			.setConnectionManager(manager)
			.disableRedirectHandling()
			.disableAutomaticRetries()
			.disableCookieManagement();
		return builder.build();
	}

	private byte[] read(HttpEntity entity) throws IOException {
		if (entity == null) {
			return new byte[0];
		}
		int max = this.limits.maxResponseBytes();
		try (InputStream in = entity.getContent()) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[8192];
			int read;
			while ((read = in.read(buffer)) != -1) {
				if (out.size() + read > max) {
					throw new OutboundFailure(Reason.INVALID_RESPONSE);
				}
				out.write(buffer, 0, read);
			}
			return out.toByteArray();
		}
	}

	private static Reason reasonOf(IOException ex) {
		if (ex instanceof ConnectTimeoutException || ex instanceof SocketTimeoutException) {
			return Reason.TIMEOUT;
		}
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			if (cause instanceof SSLException) {
				return Reason.NOT_HTTPS;
			}
			if (cause instanceof SocketTimeoutException) {
				return Reason.TIMEOUT;
			}
		}
		return Reason.UNREACHABLE;
	}

	private static String mediaType(String contentType) {
		int end = contentType.indexOf(';');
		return (end < 0 ? contentType : contentType.substring(0, end)).strip().toLowerCase(Locale.ROOT);
	}

	/** The host of the URI without the brackets of an IPv6 literal. */
	public static String host(URI uri) {
		String host = uri.getHost();
		if (host == null) {
			throw new OutboundFailure(Reason.UNREACHABLE);
		}
		return (host.startsWith("[") && host.endsWith("]")) ? host.substring(1, host.length() - 1) : host;
	}

}
