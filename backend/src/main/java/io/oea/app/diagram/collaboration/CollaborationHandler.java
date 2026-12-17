package io.oea.app.diagram.collaboration;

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
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.adapter.standard.StandardWebSocketSession;

/**
 * Handler of the collaboration session of a diagram (design D1 to D5 of us-161-collaboration-presence):
 * joins the participant, validates and relays its pointer and selection messages and removes it when
 * the connection ends. Authentication, permission and origin were checked at the handshake; the sweep
 * keeps checking them.
 */
@Component
public class CollaborationHandler extends TextWebSocketHandler {

	/** Subprotocol of the session. */
	public static final String SUBPROTOCOL = "oea.collaboration.v1";

	/** Handshake attribute: the {@link OeaPrincipal} of the participant. */
	public static final String PRINCIPAL = "oea.collaboration.principal";

	/** Handshake attribute: the {@link UUID} of the diagram. */
	public static final String DIAGRAM_ID = "oea.collaboration.diagram-id";

	private static final String CONNECTION = "oea.collaboration.connection";

	private static final String BLOCKING_SEND_TIMEOUT = "org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT";

	private static final Logger LOG = LoggerFactory.getLogger(CollaborationHandler.class);

	private final PresenceRegistry registry;

	private final CollaborationProperties properties;

	private final Clock clock;

	public CollaborationHandler(PresenceRegistry registry, CollaborationProperties properties, Clock clock) {
		this.registry = registry;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) throws Exception {
		OeaPrincipal principal = (OeaPrincipal) session.getAttributes().get(PRINCIPAL);
		UUID diagramId = (UUID) session.getAttributes().get(DIAGRAM_ID);
		session.setTextMessageSizeLimit(CollaborationMessages.MAX_FRAME_BYTES);
		if (session instanceof StandardWebSocketSession standard) {
			// a send that blocks longer than the limit fails instead of holding a thread for 20 s
			standard.getNativeSession().getUserProperties().put(BLOCKING_SEND_TIMEOUT,
					this.properties.sendTimeLimit().toMillis());
		}
		WebSocketSession out = new ConcurrentWebSocketSessionDecorator(session,
				(int) this.properties.sendTimeLimit().toMillis(), (int) this.properties.sendBufferLimit().toBytes());
		Long personId = principal.personId();
		Object identity = (personId != null) ? personId : principal.systemAdminAccountId();
		PresenceRegistry.JoinResult result = this.registry.join(diagramId, identity, personId, (colour) -> {
			CollaborationConnection connection = new CollaborationConnection(session, out, diagramId, principal,
					new Participant(UUID.randomUUID(), personId, principal.displayName(), colour),
					this.clock.instant());
			session.getAttributes().put(CONNECTION, connection);
			return connection;
		});
		switch (result) {
			case DIAGRAM_FULL -> session.close(new CloseStatus(1013, "diagram-full"));
			case INSTANCE_FULL -> session.close(new CloseStatus(1013, "instance-full"));
			case JOINED -> {
			}
		}
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		CollaborationConnection connection = connection(session);
		if (connection == null) {
			return;
		}
		connection.received(this.clock.instant());
		String payload = message.getPayload();
		if (CollaborationMessages.bytes(payload) > CollaborationMessages.MAX_FRAME_BYTES) {
			this.registry.close(connection, CloseStatus.TOO_BIG_TO_PROCESS);
			return;
		}
		var parsed = CollaborationMessages.parse(payload);
		if (parsed.isEmpty()) {
			if (connection.invalidMessage()) {
				this.registry.close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(),
						"invalid-messages"));
			}
			return;
		}
		connection.active();
		UUID self = connection.participant().participantId();
		switch (parsed.get()) {
			case CollaborationMessages.Pointer pointer -> {
				if (connection.pointerAllowed(this.clock.instant())) {
					this.registry.relay(connection, CollaborationMessages.pointer(self, pointer));
				}
			}
			case CollaborationMessages.Selection selection -> {
				connection.selection(selection.shapeIds());
				this.registry.relay(connection, CollaborationMessages.selection(self, selection.shapeIds()));
			}
		}
	}

	@Override
	protected void handlePongMessage(WebSocketSession session, PongMessage message) {
		CollaborationConnection connection = connection(session);
		if (connection != null) {
			connection.received(this.clock.instant());
		}
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) throws IOException {
		LOG.debug("Transport error of a collaboration connection: {}", exception.toString());
		CollaborationConnection connection = connection(session);
		if (connection != null) {
			this.registry.leave(connection);
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		CollaborationConnection connection = connection(session);
		if (connection != null) {
			this.registry.leave(connection);
		}
	}

	private static CollaborationConnection connection(WebSocketSession session) {
		return (CollaborationConnection) session.getAttributes().get(CONNECTION);
	}

}
