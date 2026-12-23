package io.oea.config.security;

import io.oea.app.security.Sessions;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Authenticates requests by the session cookie (design D1). */
public class OeaSessionFilter extends OncePerRequestFilter {

	/** Marks a request the client started without user input; it is no activity of the session (D5 of us-167-live-views). */
	public static final String BACKGROUND_HEADER = "OEA-Background";

	/** Path of the event stream: an open stream is never activity of the session. */
	static final String EVENT_STREAM_PATH = "/api/v1/events/stream";

	/**
	 * End of the paths of the presence handshakes: a client reconnects without user input, and an open connection
	 * is no activity; only its {@code focus} messages are (D3 of us-168-presence-and-concurrent-editing).
	 */
	static final String PRESENCE_PATH_END = "/presence";

	/**
	 * Security schemes of the contract that this release accepts; all others must be marked as
	 * planned ({@link SecuritySchemeCoverageCheck}).
	 */
	public static final Set<String> ACCEPTED_SCHEMES = Set.of("cookieAuth", "bearerAuth", "oauth2ClientCredentials",
			"clientSecretBasic");

	private final Sessions sessions;

	public OeaSessionFilter(Sessions sessions) {
		this.sessions = sessions;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String token = SessionCookie.read(request);
		// a bearer authentication of OeaTokenFilter is kept
		if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
			this.sessions.authenticate(token, countsAsActivity(request)).ifPresent((principal) -> SecurityContextHolder.getContext()
				.setAuthentication(new OeaAuthentication(principal, token)));
		}
		chain.doFilter(request, response);
	}

	/** Only the value {@code true} marks a background read; the event stream and the presence handshakes never count. */
	private static boolean countsAsActivity(HttpServletRequest request) {
		return !"true".equals(request.getHeader(BACKGROUND_HEADER))
				&& !request.getRequestURI().endsWith(EVENT_STREAM_PATH)
				&& !request.getRequestURI().endsWith(PRESENCE_PATH_END);
	}

}
