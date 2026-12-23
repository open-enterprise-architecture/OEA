package io.oea.api;

import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.OeaAuthentication;
import io.oea.config.security.Problems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeFailureException;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

/**
 * The checks every WebSocket handshake of the contract shares (design D4 of us-168-presence-and-concurrent-editing,
 * from {@code CollaborationController}): a person and no service account, the {@code Origin}, the upgrade headers
 * with the subprotocol and the upgrade itself. Each check that fails answers and returns false/null, so the
 * controller stops; the order of the checks is the one of the contract and stays with the controller.
 */
public final class WebSocketHandshakes {

	private WebSocketHandshakes() {
	}

	/** The principal of the request, or {@code null} after answering 403 for a service account or a bearer token. */
	public static OeaPrincipal person(HttpServletResponse response) throws IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		OeaAuthentication session = (OeaAuthentication) authentication;
		OeaPrincipal principal = session.getPrincipal();
		if (session.bearer() || principal.type() == OeaPrincipal.Type.SERVICE_ACCOUNT) {
			Problems.write(response, HttpServletResponse.SC_FORBIDDEN, "forbidden", "Forbidden");
			return null;
		}
		return principal;
	}

	/** Whether the {@code Origin} is the own one or an allowed one; otherwise answers 403 {@code csrf-rejected}. */
	public static boolean originAllowed(HttpServletRequest request, HttpServletResponse response,
			List<String> allowedOrigins) throws IOException {
		String origin = request.getHeader("Origin");
		if (origin == null || !CsrfOriginFilter.originAllowed(request, origin, allowedOrigins)) {
			Problems.write(response, HttpServletResponse.SC_FORBIDDEN, "csrf-rejected", "Request rejected");
			return false;
		}
		return true;
	}

	/** Answers 404 and returns false. */
	public static boolean notFound(HttpServletResponse response) throws IOException {
		Problems.write(response, HttpServletResponse.SC_NOT_FOUND, "not-found", "Not found");
		return false;
	}

	/** Whether the request asks for the upgrade with the subprotocol; otherwise answers 400. */
	public static boolean upgradeOffered(HttpServletRequest request, HttpServletResponse response, String subprotocol)
			throws IOException {
		if (!upgradeRequested(request) || !offersSubprotocol(request, subprotocol)) {
			Problems.write(response, HttpServletResponse.SC_BAD_REQUEST, "validation-failed", "Invalid request");
			return false;
		}
		return true;
	}

	/** Performs the upgrade; a handshake that fails answers 400. */
	public static void upgrade(DefaultHandshakeHandler handshake, HttpServletRequest request,
			HttpServletResponse response, WebSocketHandler handler, Map<String, Object> attributes)
			throws IOException {
		try {
			handshake.doHandshake(new ServletServerHttpRequest(request), new ServletServerHttpResponse(response),
					handler, attributes);
		}
		catch (HandshakeFailureException ex) {
			if (!response.isCommitted()) {
				Problems.write(response, HttpServletResponse.SC_BAD_REQUEST, "validation-failed", "Invalid request");
			}
		}
	}

	private static boolean upgradeRequested(HttpServletRequest request) {
		return "websocket".equalsIgnoreCase(request.getHeader("Upgrade"))
				&& tokens(Collections.list(request.getHeaders("Connection"))).contains("upgrade")
				&& request.getHeader("Sec-WebSocket-Key") != null;
	}

	private static boolean offersSubprotocol(HttpServletRequest request, String subprotocol) {
		return tokens(Collections.list(request.getHeaders("Sec-WebSocket-Protocol"))).contains(subprotocol);
	}

	/** The comma-separated values of the header lines, lower case. */
	private static List<String> tokens(List<String> lines) {
		return lines.stream()
			.flatMap((line) -> Arrays.stream(line.split(",")))
			.map((token) -> token.strip().toLowerCase(Locale.ROOT))
			.toList();
	}

}
