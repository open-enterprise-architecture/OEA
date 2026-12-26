package io.oea.app.documentation.collaboration;

import io.oea.app.diagram.collaboration.CollaborationProperties;
import io.oea.app.documentation.SharedChapters.Ref;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.shared.Participant;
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
 * Handler of the session of a document (US-178): joins the participant, validates what it sends and hands it to
 * {@link DocumentSessions}. Authentication, permission, origin and the document were checked at the handshake; the
 * sweep keeps checking them. No text of a chapter is logged.
 */
@Component
public class DocumentHandler extends TextWebSocketHandler {

	/** Subprotocol of the session. */
	public static final String SUBPROTOCOL = DocumentMessages.SUBPROTOCOL;

	/** Handshake attribute: the {@link OeaPrincipal} of the participant. */
	public static final String PRINCIPAL = "oea.documentation.principal";

	/** Handshake attribute: the {@link Ref} of the document. */
	public static final String DOCUMENT = "oea.documentation.document";

	/** Handshake attribute: whether the person has {@code entity:write}. */
	public static final String CAN_WRITE = "oea.documentation.can-write";

	/**
	 * Handshake attribute: the client started the connection without user input ({@code background=true}); it and its
	 * messages are no activity of the login session (D7 of us-179-offline-document-text).
	 */
	public static final String BACKGROUND = "oea.documentation.background";

	private static final String CONNECTION = "oea.documentation.connection";

	private static final String BLOCKING_SEND_TIMEOUT = "org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT";

	private static final Logger LOG = LoggerFactory.getLogger(DocumentHandler.class);

	private final DocumentSessions sessions;

	private final CollaborationProperties properties;

	private final Clock clock;

	public DocumentHandler(DocumentSessions sessions, CollaborationProperties properties, Clock clock) {
		this.sessions = sessions;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) throws Exception {
		OeaPrincipal principal = (OeaPrincipal) session.getAttributes().get(PRINCIPAL);
		Ref ref = (Ref) session.getAttributes().get(DOCUMENT);
		boolean canWrite = Boolean.TRUE.equals(session.getAttributes().get(CAN_WRITE));
		boolean background = Boolean.TRUE.equals(session.getAttributes().get(BACKGROUND));
		session.setTextMessageSizeLimit(DocumentMessages.MAX_FRAME_BYTES);
		if (session instanceof StandardWebSocketSession standard) {
			standard.getNativeSession().getUserProperties().put(BLOCKING_SEND_TIMEOUT,
					this.properties.sendTimeLimit().toMillis());
		}
		WebSocketSession out = new ConcurrentWebSocketSessionDecorator(session,
				(int) this.properties.sendTimeLimit().toMillis(), (int) Math.max(this.properties.sendBufferLimit().toBytes(),
						4L * 1024 * 1024));
		DocumentSessions.JoinResult result = this.sessions.join((colour) -> {
			DocumentConnection connection = new DocumentConnection(session, out, ref, principal,
					new Participant(UUID.randomUUID(), principal.personId(), principal.displayName(), colour), canWrite,
					background, this.clock.instant());
			session.getAttributes().put(CONNECTION, connection);
			return connection;
		}, ref, principal);
		switch (result) {
			case DOCUMENT_FULL -> session.close(new CloseStatus(1013, "document-full"));
			case INSTANCE_FULL -> session.close(new CloseStatus(1013, "instance-full"));
			case JOINED -> {
			}
		}
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		DocumentConnection connection = connection(session);
		if (connection == null) {
			return;
		}
		connection.received(this.clock.instant());
		String payload = message.getPayload();
		if (DocumentMessages.bytes(payload) > DocumentMessages.MAX_FRAME_BYTES) {
			this.sessions.close(connection, CloseStatus.TOO_BIG_TO_PROCESS);
			return;
		}
		var parsed = DocumentMessages.parse(payload);
		if (parsed.isEmpty()) {
			if (connection.invalidMessage()) {
				this.sessions.close(connection,
						new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "invalid-messages"));
			}
			return;
		}
		this.sessions.handle(connection, parsed.get());
	}

	@Override
	protected void handlePongMessage(WebSocketSession session, PongMessage message) {
		DocumentConnection connection = connection(session);
		if (connection != null) {
			connection.received(this.clock.instant());
		}
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) throws IOException {
		LOG.debug("Transport error of a document connection: {}", exception.toString());
		DocumentConnection connection = connection(session);
		if (connection != null) {
			this.sessions.leave(connection);
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		DocumentConnection connection = connection(session);
		if (connection != null) {
			this.sessions.leave(connection);
		}
	}

	private static DocumentConnection connection(WebSocketSession session) {
		return (DocumentConnection) session.getAttributes().get(CONNECTION);
	}

}
