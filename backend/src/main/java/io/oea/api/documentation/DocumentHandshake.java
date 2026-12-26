package io.oea.api.documentation;

import io.oea.api.WebSocketHandshakes;
import io.oea.app.diagram.collaboration.CollaborationProperties;
import io.oea.app.documentation.SharedChapters.Ref;
import io.oea.app.documentation.collaboration.DocumentHandler;
import io.oea.app.documentation.collaboration.DocumentSessions;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.config.security.OeaSessionFilter;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

/**
 * The WebSocket upgrades of the session of a document (US-178, design D1 of us-178-document-co-editing). Each is a
 * contract operation, so it passes the filter chain and the contract-driven authorization; here follow the checks of
 * the session in the order of the contract: person (no service account), origin, document and switch, upgrade offered.
 */
@Component
public class DocumentHandshake {

	private final CollaborationProperties properties;

	private final DocumentHandler handler;

	private final PermissionResolver permissions;

	private final DocumentSessions sessions;

	private final List<String> allowedOrigins;

	private final DefaultHandshakeHandler handshake = new DefaultHandshakeHandler();

	public DocumentHandshake(CollaborationProperties properties, DocumentHandler handler, PermissionResolver permissions,
			DocumentSessions sessions, @Value("${oea.security.cors.allowed-origins:}") List<String> allowedOrigins) {
		this.properties = properties;
		this.handler = handler;
		this.permissions = permissions;
		this.sessions = sessions;
		this.allowedOrigins = List.copyOf(allowedOrigins);
		this.handshake.setSupportedProtocols(DocumentHandler.SUBPROTOCOL);
	}

	@PostConstruct
	void start() {
		this.handshake.start();
	}

	/** Answers the upgrade itself and returns no body (a null entity tells Spring MVC that the request is handled). */
	public ResponseEntity<Void> join(Ref ref) {
		ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
		try {
			handshake(ref, attributes.getRequest(), attributes.getResponse());
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		return null;
	}

	private void handshake(Ref ref, HttpServletRequest request, HttpServletResponse response) throws IOException {
		OeaPrincipal principal = WebSocketHandshakes.person(response);
		if (principal == null || !WebSocketHandshakes.originAllowed(request, response, this.allowedOrigins)) {
			return;
		}
		if (!this.properties.enabled() || !this.sessions.exists(ref)) {
			WebSocketHandshakes.notFound(response);
			return;
		}
		if (!WebSocketHandshakes.upgradeOffered(request, response, DocumentHandler.SUBPROTOCOL)) {
			return;
		}
		Map<String, Object> attributes = new HashMap<>();
		attributes.put(DocumentHandler.PRINCIPAL, principal);
		attributes.put(DocumentHandler.DOCUMENT, ref);
		attributes.put(DocumentHandler.BACKGROUND, OeaSessionFilter.backgroundDocumentSession(request));
		attributes.put(DocumentHandler.CAN_WRITE,
				principal.personId() != null && this.permissions.permissions(principal).contains(ref.writePermission()));
		WebSocketHandshakes.upgrade(this.handshake, request, response, this.handler, attributes);
	}

}
