package io.oea.app.presence;

import io.oea.app.shared.Participant;
import io.oea.app.security.OeaPrincipal;
import java.io.IOException;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.adapter.standard.StandardWebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Handler of the presence of an object (design D1 to D4 of us-168-presence-and-concurrent-editing): joins
 * the participant, validates and relays its {@code focus} messages and removes it when the connection ends.
 * Authentication, permission, origin and the object were checked at the handshake; the sweep keeps
 * checking them. Only the field name travels, never what a person types, and nothing is logged with content.
 */
@Component
public class ObjectPresenceHandler extends TextWebSocketHandler {

	/** Subprotocol of the presence. */
	public static final String SUBPROTOCOL = "oea.presence.v1";

	/** Handshake attribute: the {@link OeaPrincipal} of the participant. */
	public static final String PRINCIPAL = "oea.presence.principal";

	/** Handshake attribute: the {@link ObjectKey} of the object. */
	public static final String OBJECT = "oea.presence.object";

	private static final String CONNECTION = "oea.presence.connection";

	private static final String BLOCKING_SEND_TIMEOUT = "org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT";

	private static final Logger LOG = LoggerFactory.getLogger(ObjectPresenceHandler.class);

	private final ObjectPresenceRegistry registry;

	private final PresenceProperties properties;

	private final Clock clock;

	public ObjectPresenceHandler(ObjectPresenceRegistry registry, PresenceProperties properties, Clock clock) {
		this.registry = registry;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) throws Exception {
		OeaPrincipal principal = (OeaPrincipal) session.getAttributes().get(PRINCIPAL);
		ObjectKey key = (ObjectKey) session.getAttributes().get(OBJECT);
		session.setTextMessageSizeLimit(PresenceMessages.MAX_FRAME_BYTES);
		if (session instanceof StandardWebSocketSession standard) {
			// a send that blocks longer than the limit fails instead of holding a thread for 20 s
			standard.getNativeSession().getUserProperties().put(BLOCKING_SEND_TIMEOUT,
					this.properties.sendTimeLimit().toMillis());
		}
		WebSocketSession out = new ConcurrentWebSocketSessionDecorator(session,
				(int) this.properties.sendTimeLimit().toMillis(), (int) this.properties.sendBufferLimit().toBytes());
		Long personId = principal.personId();
		Object identity = (personId != null) ? personId : principal.systemAdminAccountId();
		ObjectPresenceRegistry.JoinResult result = this.registry.join(key, identity, personId, (colour) -> {
			PresenceConnection connection = new PresenceConnection(session, out, key, principal,
					new Participant(UUID.randomUUID(), personId, principal.displayName(), colour), this.clock.instant());
			session.getAttributes().put(CONNECTION, connection);
			return connection;
		});
		switch (result) {
			case OBJECT_FULL -> session.close(new CloseStatus(1013, "object-full"));
			case INSTANCE_FULL -> session.close(new CloseStatus(1013, "instance-full"));
			case JOINED -> {
			}
		}
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		PresenceConnection connection = connection(session);
		if (connection == null) {
			return;
		}
		connection.received(this.clock.instant());
		String payload = message.getPayload();
		if (PresenceMessages.bytes(payload) > PresenceMessages.MAX_FRAME_BYTES) {
			this.registry.close(connection, CloseStatus.TOO_BIG_TO_PROCESS);
			return;
		}
		var parsed = PresenceMessages.parse(payload);
		if (parsed.isEmpty() || !connection.key().carriesFocus()) {
			// a focus message outside the dialog "Modify entity" is as invalid as a malformed one
			if (connection.invalidMessage()) {
				this.registry.close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "invalid-messages"));
			}
			return;
		}
		connection.active();
		// the sender is serialized with the sweep, so a message and the flush of a pending one never cross
		synchronized (connection.focusLock()) {
			connection.focus(parsed.get().field());
			if (connection.focusAllowed(this.clock.instant())) {
				this.registry.deliverFocus(connection);
			}
		}
	}

	@Override
	protected void handlePongMessage(WebSocketSession session, PongMessage message) {
		PresenceConnection connection = connection(session);
		if (connection != null) {
			connection.received(this.clock.instant());
		}
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) throws IOException {
		LOG.debug("Transport error of a presence connection: {}", exception.toString());
		PresenceConnection connection = connection(session);
		if (connection != null) {
			this.registry.leave(connection);
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		PresenceConnection connection = connection(session);
		if (connection != null) {
			this.registry.leave(connection);
		}
	}

	private static PresenceConnection connection(WebSocketSession session) {
		return (PresenceConnection) session.getAttributes().get(CONNECTION);
	}

}
