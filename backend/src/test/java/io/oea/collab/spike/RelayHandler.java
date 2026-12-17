package io.oea.collab.spike;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The relay prototype of the collaboration spike (US-160, design D5 of us-160-collaboration-spike): one diagram, JSON text
 * frames. {@code op} frames are ordered by the {@link DiagramSequencer} and answered with {@code applied} to every connection or
 * with {@code dropped} to the sender; {@code pointer} frames go to all other connections, unordered. It has no authentication,
 * authorization or origin check (REQ-203) and exists only in the test scope.
 */
final class RelayHandler extends TextWebSocketHandler {

	private static final Logger LOG = LoggerFactory.getLogger(RelayHandler.class);
	private static final int SEND_TIME_LIMIT_MS = 10_000;
	private static final int BUFFER_SIZE_LIMIT = 4 * 1024 * 1024;

	private final DiagramSequencer sequencer;
	private final ObjectMapper mapper;
	private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

	RelayHandler(DiagramSequencer sequencer, ObjectMapper mapper) {
		this.sequencer = sequencer;
		this.mapper = mapper;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		String clientId = clientId(session);
		sessions.put(clientId, new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT));
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		sessions.remove(clientId(session));
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
		String clientId = clientId(session);
		JsonNode frame = mapper.readTree(message.getPayload());
		switch (frame.path("type").asString()) {
			case "op" -> {
				SpikeOperation op = SpikeOperation.of(frame, clientId);
				ObjectNode operation = ((ObjectNode) frame.deepCopy());
				operation.remove("type");
				operation.put("clientId", clientId);
				sequencer.submit(op, outcome -> {
					if (outcome.applied()) {
						ObjectNode applied = mapper.createObjectNode();
						applied.put("type", "applied");
						applied.put("serverSeq", outcome.serverSeq());
						applied.set("op", operation);
						sendToAll(applied.toString());
					} else {
						ObjectNode dropped = mapper.createObjectNode();
						dropped.put("type", "dropped");
						dropped.put("clientSeq", op.clientSeq());
						dropped.put("reason", outcome.reason());
						send(sessions.get(clientId), dropped.toString());
					}
				});
			}
			case "pointer" -> {
				ObjectNode pointer = (ObjectNode) frame.deepCopy();
				pointer.put("clientId", clientId);
				String text = pointer.toString();
				sessions.forEach((id, other) -> {
					if (!id.equals(clientId)) {
						send(other, text);
					}
				});
			}
			default -> LOG.warn("Unknown frame type from {}", clientId);
		}
	}

	private void sendToAll(String text) {
		sessions.values().forEach(session -> send(session, text));
	}

	private void send(WebSocketSession session, String text) {
		if (session == null) {
			return;
		}
		try {
			session.sendMessage(new TextMessage(text));
		} catch (IOException | RuntimeException e) {
			LOG.warn("Send failed: {}", e.toString());
		}
	}

	private static String clientId(WebSocketSession session) {
		String query = session.getUri() == null ? null : session.getUri().getQuery();
		return query != null && query.startsWith("client=") ? query.substring("client=".length()) : session.getId();
	}
}
