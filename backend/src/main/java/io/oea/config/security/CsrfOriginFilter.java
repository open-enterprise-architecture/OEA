package io.oea.config.security;

import io.oea.app.security.Sessions;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * CSRF protection for state-changing requests (REQ-187 AC3, design D2): an {@code Origin}
 * header, if sent, must be the own origin or an allowed one; requests authenticated by the
 * session cookie additionally need {@code X-XSRF-TOKEN} matching the token derived from it. Requests
 * authenticated by a bearer token are exempt: browsers never attach that header by themselves
 * (design D5 of s12-client-credentials-token).
 */
public class CsrfOriginFilter extends OncePerRequestFilter {

	public static final String HEADER = "X-XSRF-TOKEN";

	private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

	private final List<String> allowedOrigins;

	public CsrfOriginFilter(List<String> allowedOrigins) {
		this.allowedOrigins = List.copyOf(allowedOrigins);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (SecurityContextHolder.getContext().getAuthentication() instanceof OeaAuthentication bearer
				&& bearer.bearer()) {
			chain.doFilter(request, response);
			return;
		}
		if (!SAFE_METHODS.contains(request.getMethod())) {
			String origin = request.getHeader("Origin");
			if (origin != null && !originAllowed(request, origin)) {
				reject(response);
				return;
			}
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
			if (authentication instanceof OeaAuthentication session && !tokenMatches(request, session)) {
				reject(response);
				return;
			}
		}
		chain.doFilter(request, response);
	}

	private boolean originAllowed(HttpServletRequest request, String origin) {
		return originAllowed(request, origin, this.allowedOrigins);
	}

	/**
	 * Whether the {@code Origin} is the own origin or one of the allowed ones; shared with the
	 * collaboration handshake (design D1 of us-161-collaboration-presence).
	 *
	 * @param allowedOrigins origins as configured, normalized here
	 */
	public static boolean originAllowed(HttpServletRequest request, String origin, List<String> allowedOrigins) {
		String normalized = normalize(origin);
		String own = normalize(request.getScheme() + "://" + request.getServerName() + ":" + request.getServerPort());
		return normalized.equals(own) || allowedOrigins.stream().map(CsrfOriginFilter::normalize).anyMatch(normalized::equals);
	}

	private static boolean tokenMatches(HttpServletRequest request, OeaAuthentication session) {
		String presented = request.getHeader(HEADER);
		return presented != null && MessageDigest.isEqual(presented.getBytes(StandardCharsets.US_ASCII),
				Sessions.csrfToken(session.sessionToken()).getBytes(StandardCharsets.US_ASCII));
	}

	private static void reject(HttpServletResponse response) throws IOException {
		Problems.write(response, HttpServletResponse.SC_FORBIDDEN, "csrf-rejected", "Request rejected");
	}

	/** {@code scheme://host:port} with explicit default ports, lower case. */
	static String normalize(String origin) {
		try {
			URI uri = URI.create(origin.strip());
			int port = uri.getPort();
			if (port == -1) {
				port = "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
			}
			return (uri.getScheme() + "://" + uri.getHost() + ":" + port).toLowerCase(Locale.ROOT);
		}
		catch (IllegalArgumentException | NullPointerException ex) {
			return "invalid";
		}
	}

}
