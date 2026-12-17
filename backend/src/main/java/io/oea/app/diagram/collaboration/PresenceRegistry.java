package io.oea.app.diagram.collaboration;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.handler.SessionLimitExceededException;

/**
 * The connections per diagram, in memory (design D3, D4 of us-161-collaboration-presence). Joining and
 * leaving are serialized, so a participant never receives {@code left} before its {@code joined}; every
 * send goes through the {@code ConcurrentWebSocketSessionDecorator} of the connection, so a slow
 * consumer is closed instead of holding the others back. Nothing is stored or audited.
 */
@Component
public class PresenceRegistry {

	private static final Logger LOG = LoggerFactory.getLogger(PresenceRegistry.class);

	/** Outcome of {@link #join}. */
	enum JoinResult {

		JOINED, DIAGRAM_FULL, INSTANCE_FULL

	}

	private final CollaborationProperties properties;

	private final Map<UUID, List<CollaborationConnection>> byDiagram = new HashMap<>();

	private int total;

	public PresenceRegistry(CollaborationProperties properties) {
		this.properties = properties;
	}

	/** The colour of a person who joins: the colour of its other connections, or a free one. */
	private int colourFor(UUID diagramId, Object identity, Long personId) {
		List<Integer> held = new ArrayList<>();
		for (CollaborationConnection other : present(diagramId)) {
			if (other.identity().equals(identity)) {
				return other.participant().colour();
			}
			held.add(other.participant().colour());
		}
		return CollaborationColours.assign(CollaborationColours.preferred(personId), held);
	}

	/**
	 * Adds the connection and tells it who is there and the others that it joined. The limits are
	 * checked here; a refused connection is not registered and nobody hears of it.
	 */
	synchronized JoinResult join(UUID diagramId, Object identity, Long personId,
			IntFunction<CollaborationConnection> factory) {
		List<CollaborationConnection> present = present(diagramId);
		if (present.size() >= this.properties.maxParticipantsPerDiagram()) {
			return JoinResult.DIAGRAM_FULL;
		}
		if (this.total >= this.properties.maxConnections()) {
			return JoinResult.INSTANCE_FULL;
		}
		// the colour is chosen together with the join, so two joins at once never take the same one
		CollaborationConnection connection = factory.apply(colourFor(diagramId, identity, personId));
		List<CollaborationConnection> others = List.copyOf(present);
		this.byDiagram.computeIfAbsent(connection.diagramId(), (id) -> new CopyOnWriteArrayList<>()).add(connection);
		this.total++;
		send(connection, CollaborationMessages.welcome(connection.participant(),
				others.stream().map(CollaborationConnection::participant).toList()));
		for (CollaborationConnection other : others) {
			if (!other.selection().isEmpty()) {
				send(connection, CollaborationMessages.selection(other.participant().participantId(), other.selection()));
			}
		}
		String joined = CollaborationMessages.joined(connection.participant());
		others.forEach((other) -> send(other, joined));
		return JoinResult.JOINED;
	}

	/** Removes the connection and tells the others; false if it was not registered (again). */
	synchronized boolean leave(CollaborationConnection connection) {
		List<CollaborationConnection> present = this.byDiagram.get(connection.diagramId());
		if (present == null || !present.remove(connection)) {
			return false;
		}
		this.total--;
		if (present.isEmpty()) {
			this.byDiagram.remove(connection.diagramId());
		}
		String left = CollaborationMessages.left(connection.participant().participantId());
		List.copyOf(present).forEach((other) -> send(other, left));
		return true;
	}

	/** Removes the connection at once, so the others see it leave, and closes it on a thread of its own. */
	void close(CollaborationConnection connection, CloseStatus status) {
		leave(connection);
		Thread.ofVirtual().name("collaboration-close").start(() -> {
			try {
				connection.raw().close(status);
			}
			catch (IOException | RuntimeException ex) {
				LOG.debug("Closing of a collaboration connection failed: {}", ex.toString());
			}
		});
	}

	/** All connections, for the sweep. */
	synchronized List<CollaborationConnection> connections() {
		List<CollaborationConnection> all = new ArrayList<>();
		this.byDiagram.values().forEach(all::addAll);
		return all;
	}

	/** Sends the text to every other connection of the diagram. */
	void relay(CollaborationConnection from, String text) {
		List<CollaborationConnection> present;
		synchronized (this) {
			present = List.copyOf(present(from.diagramId()));
		}
		for (CollaborationConnection other : present) {
			if (other != from) {
				send(other, text);
			}
		}
	}

	/** Sends the text; a connection that cannot take it in time is closed as a slow consumer. */
	void send(CollaborationConnection connection, String text) {
		try {
			connection.out().sendMessage(new TextMessage(text));
		}
		catch (SessionLimitExceededException ex) {
			close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "slow-consumer"));
		}
		catch (IOException | RuntimeException ex) {
			LOG.debug("Send to a collaboration connection failed: {}", ex.toString());
			close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "slow-consumer"));
		}
	}

	/** Closes every connection when the application stops. */
	@PreDestroy
	void shutdown() {
		connections().forEach((connection) -> {
			leaveQuietly(connection);
			try {
				connection.raw().close(new CloseStatus(CloseStatus.GOING_AWAY.getCode(), "shutdown"));
			}
			catch (IOException | RuntimeException ex) {
				LOG.debug("Closing at shutdown failed: {}", ex.toString());
			}
		});
	}

	private synchronized void leaveQuietly(CollaborationConnection connection) {
		List<CollaborationConnection> present = this.byDiagram.get(connection.diagramId());
		if (present != null && present.remove(connection)) {
			this.total--;
		}
	}

	private List<CollaborationConnection> present(UUID diagramId) {
		return this.byDiagram.getOrDefault(diagramId, List.of());
	}

}
