package io.oea.api.presence;

import io.oea.api.WebSocketHandshakes;
import io.oea.api.generated.PresenceApi;
import io.oea.app.presence.ObjectKey;
import io.oea.app.presence.ObjectPresenceHandler;
import io.oea.app.presence.PresenceAccess;
import io.oea.app.presence.PresenceProperties;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

/**
 * The WebSocket upgrades of the presence of an object (US-168, design D1 of us-168-presence-and-concurrent-editing).
 * Each handshake is a contract operation, so it passes the filter chain and the contract-driven authorization
 * like every other call; here follow the checks specific to the presence, in the order of the contract, before
 * the upgrade. An object that does not exist and one the caller may not read answer 404 alike. The controller
 * answers itself and returns no body.
 */
@RestController
public class PresenceController implements PresenceApi {

	private final PresenceProperties properties;

	private final ObjectPresenceHandler handler;

	private final PresenceAccess access;

	private final PermissionResolver permissions;

	private final List<String> allowedOrigins;

	private final DefaultHandshakeHandler handshake = new DefaultHandshakeHandler();

	public PresenceController(PresenceProperties properties, ObjectPresenceHandler handler, PresenceAccess access,
			PermissionResolver permissions, @Value("${oea.security.cors.allowed-origins:}") List<String> allowedOrigins) {
		this.properties = properties;
		this.handler = handler;
		this.access = access;
		this.permissions = permissions;
		this.allowedOrigins = List.copyOf(allowedOrigins);
		this.handshake.setSupportedProtocols(ObjectPresenceHandler.SUBPROTOCOL);
	}

	@PostConstruct
	void start() {
		this.handshake.start();
	}

	@Override
	public ResponseEntity<Void> joinEntityPresence(Integer id) {
		return join(ObjectKey.entity(id));
	}

	@Override
	public ResponseEntity<Void> joinCatalogPresence(UUID id) {
		return join(ObjectKey.catalog(id));
	}

	@Override
	public ResponseEntity<Void> joinDashboardPresence(UUID id) {
		return join(ObjectKey.dashboard(id));
	}

	@Override
	public ResponseEntity<Void> joinSolutionEntityPresence(UUID id, Integer entityId) {
		return join(ObjectKey.solutionEntity(id, entityId));
	}

	private ResponseEntity<Void> join(ObjectKey key) {
		ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder
			.currentRequestAttributes();
		try {
			handshake(key, attributes.getRequest(), attributes.getResponse());
		}
		catch (IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
		// the response is written; a null entity tells Spring MVC that the request is handled
		return null;
	}

	private void handshake(ObjectKey key, HttpServletRequest request, HttpServletResponse response) throws IOException {
		OeaPrincipal principal = WebSocketHandshakes.person(response);
		if (principal == null || !WebSocketHandshakes.originAllowed(request, response, this.allowedOrigins)) {
			return;
		}
		if (!this.properties.enabled()
				|| !this.access.mayJoin(key, principal, this.permissions.permissions(principal))) {
			WebSocketHandshakes.notFound(response);
			return;
		}
		if (!WebSocketHandshakes.upgradeOffered(request, response, ObjectPresenceHandler.SUBPROTOCOL)) {
			return;
		}
		Map<String, Object> attributes = new HashMap<>();
		attributes.put(ObjectPresenceHandler.PRINCIPAL, principal);
		attributes.put(ObjectPresenceHandler.OBJECT, key);
		WebSocketHandshakes.upgrade(this.handshake, request, response, this.handler, attributes);
	}

}
