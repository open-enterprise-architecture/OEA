package io.oea.app.diagram.collaboration;

import io.oea.app.shared.CollaborationColours;
import io.oea.app.shared.ConnectionBudget;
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

	private final ConnectionBudget budget;

	public PresenceRegistry(CollaborationProperties properties, ConnectionBudget budget) {
		this.properties = properties;
		this.budget = budget;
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
	synchronized JoinResult join(UUID diagramId, Object identity, Long personId, long operationSeq, boolean canEdit,
			IntFunction<CollaborationConnection> factory) {
		List<CollaborationConnection> present = present(diagramId);
		if (present.size() >= this.properties.maxParticipantsPerDiagram()) {
			return JoinResult.DIAGRAM_FULL;
		}
		if (!this.budget.acquire(this.properties.maxConnections())) {
			return JoinResult.INSTANCE_FULL;
		}
		// the colour is chosen together with the join, so two joins at once never take the same one
		CollaborationConnection connection;
		try {
			connection = factory.apply(colourFor(diagramId, identity, personId));
		}
		catch (RuntimeException ex) {
			// a connection that could not be created gives its place back
			this.budget.release();
			throw ex;
		}
		List<CollaborationConnection> others = List.copyOf(present);
		this.byDiagram.computeIfAbsent(connection.diagramId(), (id) -> new CopyOnWriteArrayList<>()).add(connection);
		connection.canEdit(canEdit);
		send(connection, CollaborationMessages.welcome(connection.participant(),
				others.stream().map(CollaborationConnection::participant).toList(), operationSeq, canEdit));
		for (CollaborationConnection other : others) {
			if (!other.selection().isEmpty()) {
				send(connection, CollaborationMessages.selection(other.participant().participantId(), other.selection()));
			}
		}
		String joined = CollaborationMessages.joined(connection.participant());
		others.forEach((other) -> send(other, joined));
		return JoinResult.JOINED;
	}

	private volatile java.util.function.BiConsumer<UUID, Long> authorLeft = (diagram, person) -> {
	};

	/** Registers what happens when the last connection of a person to a diagram ended (closes its versions). */
	public void onAuthorLeft(java.util.function.BiConsumer<UUID, Long> action) {
		this.authorLeft = action;
	}

	/** Removes the connection and tells the others; false if it was not registered (again). */
	boolean leave(CollaborationConnection connection) {
		boolean left = leaveRegistered(connection);
		Long person = connection.principal().personId();
		if (left && person != null && !isPresent(connection.diagramId(), person)) {
			try {
				this.authorLeft.accept(connection.diagramId(), person);
			}
			catch (RuntimeException ex) {
				LOG.warn("The versions of a person who left a diagram were not closed: {}", ex.toString());
			}
		}
		return left;
	}

	private synchronized boolean isPresent(UUID diagramId, long personId) {
		return present(diagramId).stream().anyMatch((other) -> other.principal().personId() != null
				&& other.principal().personId() == personId);
	}

	private synchronized boolean leaveRegistered(CollaborationConnection connection) {
		List<CollaborationConnection> present = this.byDiagram.get(connection.diagramId());
		if (present == null || !present.remove(connection)) {
			return false;
		}
		this.budget.release();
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

	/** Sends to every connection of the diagram, the sender included, the text the function gives for it ({@code null}: none). */
	void broadcast(UUID diagramId, java.util.function.Function<CollaborationConnection, String> text) {
		List<CollaborationConnection> present;
		synchronized (this) {
			present = List.copyOf(present(diagramId));
		}
		for (CollaborationConnection connection : present) {
			String message = text.apply(connection);
			if (message != null) {
				send(connection, message);
			}
		}
	}

	/** Tells every participant of the diagram to read the view again (a change of the viewpoint). */
	public void resync(UUID diagramId) {
		String text = CollaborationMessages.resync();
		broadcast(diagramId, (connection) -> text);
	}

	/** Tells every participant of the diagram that a restore was applied (change us-166-diagram-checkpoints D5). */
	public void restored(UUID diagramId, long serverSeq, long personId, String displayName, String checkpointName, Long versionId) {
		String text = CollaborationMessages.restored(serverSeq, personId, displayName, checkpointName, versionId);
		broadcast(diagramId, (connection) -> text);
	}

	/** The connections of the diagram. */
	synchronized List<CollaborationConnection> connectionsOf(UUID diagramId) {
		return List.copyOf(present(diagramId));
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
			this.budget.release();
		}
	}

	private List<CollaborationConnection> present(UUID diagramId) {
		return this.byDiagram.getOrDefault(diagramId, List.of());
	}

}
