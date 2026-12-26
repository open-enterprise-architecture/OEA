package io.oea.config.security;

import io.oea.app.security.Sessions;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import java.util.regex.Pattern;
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
	 * The handshakes of the sessions of a document of an entity and of a solution; with {@code background=true} an open
	 * connection and its messages are no activity (D7 of us-179-offline-document-text). A browser cannot send the header
	 * {@link #BACKGROUND_HEADER} with a WebSocket, so these two operations take the query parameter.
	 */
	private static final Pattern DOCUMENT_SESSION_PATH = Pattern
		.compile(".*/(entities/[^/]+/documentation/[^/]+|solutions/[^/]+/documents/[^/]+)/collaboration");

	/** The query parameter of the handshake of a document session that marks it a background connection. */
	public static final String BACKGROUND_PARAMETER = "background";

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

	/**
	 * Only the value {@code true} marks a background read; the event stream and the presence handshakes never count, and
	 * neither does the handshake of a document session with {@code background=true}.
	 */
	private static boolean countsAsActivity(HttpServletRequest request) {
		return !"true".equals(request.getHeader(BACKGROUND_HEADER))
				&& !request.getRequestURI().endsWith(EVENT_STREAM_PATH)
				&& !request.getRequestURI().endsWith(PRESENCE_PATH_END) && !backgroundDocumentSession(request);
	}

	/** Whether the request is the handshake of a document session that the client started without user input. */
	public static boolean backgroundDocumentSession(HttpServletRequest request) {
		return DOCUMENT_SESSION_PATH.matcher(request.getRequestURI()).matches()
				&& "true".equals(request.getParameter(BACKGROUND_PARAMETER));
	}

}
