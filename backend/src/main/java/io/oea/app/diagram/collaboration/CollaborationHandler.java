package io.oea.app.diagram.collaboration;

import io.oea.app.shared.Participant;

import io.oea.app.security.OeaPrincipal;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.node.ObjectNode;
import io.oea.app.security.PermissionResolver;
import io.oea.core.diagram.DiagramOperationStore;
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

	private final DiagramOperations operations;

	private final AppliedFilter filter;

	private final DiagramOperationStore log;

	private final PermissionResolver permissions;

	private final DiagramReplay replay;

	public CollaborationHandler(PresenceRegistry registry, CollaborationProperties properties, Clock clock,
			DiagramOperations operations, AppliedFilter filter, DiagramOperationStore log,
			PermissionResolver permissions, DiagramReplay replay) {
		this.replay = replay;
		this.registry = registry;
		this.properties = properties;
		this.clock = clock;
		this.operations = operations;
		this.filter = filter;
		this.log = log;
		this.permissions = permissions;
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
		boolean canEdit = personId != null && this.permissions.permissions(principal).contains("entity:write");
		long operationSeq = this.log.current(diagramId);
		PresenceRegistry.JoinResult result = this.registry.join(diagramId, identity, personId, operationSeq, canEdit, (colour) -> {
			CollaborationConnection connection = new CollaborationConnection(session, out, diagramId, principal,
					new Participant(UUID.randomUUID(), personId, principal.displayName(), colour),
					this.clock.instant());
			connection.keys().clock(this.clock);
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
			case CollaborationMessages.Drag drag -> drag(connection, drag);
			case CollaborationMessages.Operations ops -> operations(connection, ops);
			case CollaborationMessages.Replay replay -> replay(connection, replay);
			case CollaborationMessages.BadOperations bad -> {
				if (bad.clientSeq() != null) {
					this.registry.send(connection, CollaborationMessages.reject(bad.clientSeq(),
							new DiagramOperations.Rejected("invalid", null, null, bad.reason(), null)));
				}
				if (connection.invalidMessage()) {
					this.registry.close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(),
							"invalid-messages"));
				}
			}
		}
	}

	/**
	 * Relays a drag position to the others (design D1, D2 of us-163). The end message of a relayed drag always passes, also after
	 * the loss of edit access; any other end message is dropped. A non-empty one passes for a participant who may edit, within
	 * 30 per second. Nothing is read from the database or stored.
	 */
	private void drag(CollaborationConnection connection, CollaborationMessages.Drag drag) {
		UUID self = connection.participant().participantId();
		if (drag.end()) {
			if (connection.dragEnded()) {
				this.registry.relay(connection, CollaborationMessages.drag(self, drag.shapes()));
			}
			return;
		}
		if (!connection.canEdit() || !connection.dragAllowed(this.clock.instant())) {
			return;
		}
		connection.dragRelayed();
		this.registry.relay(connection, CollaborationMessages.drag(self, drag.shapes()));
	}

	private void operations(CollaborationConnection connection, CollaborationMessages.Operations message) {
		if (!connection.clientSeq(message.clientSeq())) {
			this.registry.send(connection, CollaborationMessages.reject(message.clientSeq(),
					new DiagramOperations.Rejected("duplicate", null, null, "The client sequence number is not greater.", null)));
			return;
		}
		if (!connection.operationsAllowed(this.clock.instant(), message.ops().size())) {
			this.registry.send(connection, CollaborationMessages.reject(message.clientSeq(),
					new DiagramOperations.Rejected("rate-limited", null, null, "Too many operations per second.", null)));
			return;
		}
		OeaPrincipal principal = connection.principal();
		DiagramOperations.Outcome outcome = this.operations.submit(principal, principal.sessionId(), connection.diagramId(),
				message.ops(), connection.keys(), (accepted) -> deliver(connection, message.clientSeq(), accepted));
		if (outcome instanceof DiagramOperations.Rejected rejected) {
			this.registry.send(connection, CollaborationMessages.reject(message.clientSeq(), rejected));
		}
	}

	/** A replay (design D4 of us-164-offline-diagram-editing): the checks of the message, then the groups. */
	private void replay(CollaborationConnection connection, CollaborationMessages.Replay message) {
		if (!connection.clientSeq(message.clientSeq())) {
			this.registry.send(connection, CollaborationMessages.reject(message.clientSeq(),
					new DiagramOperations.Rejected("duplicate", null, null, "The client sequence number is not greater.", null)));
			return;
		}
		OeaPrincipal principal = connection.principal();
		Object checked = this.replay.validate(principal, connection.diagramId(), message.baseSeq(), message.groups());
		if (checked instanceof DiagramReplay.Refused refused) {
			this.registry.send(connection, CollaborationMessages.reject(message.clientSeq(), refused.rejected()));
			if (refused.counts() && connection.invalidMessage()) {
				this.registry.close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "invalid-messages"));
			}
			return;
		}
		DiagramReplay.Valid valid = (DiagramReplay.Valid) checked;
		if (!connection.operationsAllowed(this.clock.instant(), valid.operations())) {
			this.registry.send(connection, CollaborationMessages.reject(message.clientSeq(),
					new DiagramOperations.Rejected("rate-limited", null, null, "Too many operations per second.", null)));
			return;
		}
		List<DiagramReplay.GroupResult> results;
		try {
			results = this.replay.apply(principal, principal.sessionId(), connection.diagramId(), message.baseSeq(),
					valid.groups(), connection.keys(), (accepted) -> deliverToOthers(connection, accepted));
		}
		catch (RuntimeException ex) {
			LOG.warn("A replay of a collaboration session failed: {}", ex.toString(), ex);
			this.registry.send(connection, CollaborationMessages.reject(message.clientSeq(),
					new DiagramOperations.Rejected("internal", null, null, "The replay could not be applied.", null)));
			return;
		}
		this.registry.send(connection, CollaborationMessages.replayed(message.clientSeq(), results));
	}

	/** The {@code applied} messages of a replayed group to everybody but the sender, whose {@code replayed} names the result. */
	private void deliverToOthers(CollaborationConnection connection, DiagramOperations.Accepted accepted) {
		for (DiagramOperations.AppliedOp applied : accepted.applied()) {
			this.registry.broadcast(connection.diagramId(), (recipient) -> {
				if (recipient == connection) {
					return null;
				}
				try {
					return CollaborationMessages.applied(connection.participant(), applied,
							this.filter.forRecipient(recipient.principal(), connection.diagramId(), applied));
				}
				catch (RuntimeException ex) {
					LOG.warn("An applied operation could not be prepared for a participant: {}", ex.toString());
					return null;
				}
			});
		}
	}

	/** The {@code ack} to the sender and the {@code applied} messages to everybody, in the order of the numbers. */
	private void deliver(CollaborationConnection connection, long clientSeq, DiagramOperations.Accepted accepted) {
		OeaPrincipal principal = connection.principal();
		List<ObjectNode> old = new ArrayList<>();
		for (int i = 0; i < accepted.old().size(); i++) {
			old.add(this.filter.forSender(principal, accepted.old().get(i), accepted.applied().get(i).entityId()));
		}
		this.registry.send(connection, CollaborationMessages.ack(clientSeq, accepted, old));
		for (DiagramOperations.AppliedOp applied : accepted.applied()) {
			this.registry.broadcast(connection.diagramId(), (recipient) -> {
				try {
					return CollaborationMessages.applied(connection.participant(), applied,
							this.filter.forRecipient(recipient.principal(), connection.diagramId(), applied));
				}
				catch (RuntimeException ex) {
					LOG.warn("An applied operation could not be prepared for a participant: {}", ex.toString());
					return null;
				}
			});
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
