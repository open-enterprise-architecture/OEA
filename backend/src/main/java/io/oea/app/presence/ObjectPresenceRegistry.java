package io.oea.app.presence;

import io.oea.app.shared.CollaborationColours;
import io.oea.app.shared.Participant;
import io.oea.app.metamodel.PropertyAccess;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
 * The connections per object, in memory (design D3, D4 of us-168-presence-and-concurrent-editing). Joining
 * and leaving are serialized, so a participant never receives {@code left} before its {@code joined};
 * every send goes through the {@code ConcurrentWebSocketSessionDecorator} of the connection, so a slow
 * consumer is closed instead of holding the others back. A participant is told about the field of another
 * only if it may read the property; what it was told is kept per connection, so a marker that must go
 * is withdrawn with a {@code focus} of null and nothing is sent about a property that stays hidden.
 * Nothing is stored or audited.
 */
@Component
public class ObjectPresenceRegistry {

	private static final Logger LOG = LoggerFactory.getLogger(ObjectPresenceRegistry.class);

	/** Outcome of {@link #join}. */
	enum JoinResult {

		JOINED, OBJECT_FULL, INSTANCE_FULL

	}

	private final PresenceProperties properties;

	private final PropertyAccess access;

	private final Clock clock;

	private final Map<ObjectKey, List<PresenceConnection>> byObject = new HashMap<>();

	private int total;

	public ObjectPresenceRegistry(PresenceProperties properties, PropertyAccess access, Clock clock) {
		this.properties = properties;
		this.access = access;
		this.clock = clock;
	}

	/** The colour of a person who joins: the colour of its other connections, or a free one. */
	private int colourFor(ObjectKey key, Object identity, Long personId) {
		List<Integer> held = new ArrayList<>();
		for (PresenceConnection other : present(key)) {
			if (other.identity().equals(identity)) {
				return other.participant().colour();
			}
			held.add(other.participant().colour());
		}
		return CollaborationColours.assign(CollaborationColours.preferred(personId), held);
	}

	/**
	 * Adds the connection and tells it who is there and the others that it joined. The limits are checked
	 * here; a refused connection is not registered and nobody hears of it.
	 */
	synchronized JoinResult join(ObjectKey key, Object identity, Long personId,
			IntFunction<PresenceConnection> factory) {
		List<PresenceConnection> present = present(key);
		if (present.size() >= this.properties.maxParticipantsPerObject()) {
			return JoinResult.OBJECT_FULL;
		}
		if (this.total >= this.properties.maxConnections()) {
			return JoinResult.INSTANCE_FULL;
		}
		// the colour is chosen together with the join, so two joins at once never take the same one
		PresenceConnection connection = factory.apply(colourFor(key, identity, personId));
		List<PresenceConnection> others = List.copyOf(present);
		this.byObject.computeIfAbsent(key, (id) -> new CopyOnWriteArrayList<>()).add(connection);
		this.total++;
		List<String> shown = new ArrayList<>();
		synchronized (connection) {
			for (PresenceConnection other : others) {
				String visible = visibleTo(connection, other);
				if (visible != null) {
					connection.told().put(other.participant().participantId(), visible);
				}
				shown.add(PresenceMessages.participant(other.participant(), visible));
			}
		}
		send(connection, PresenceMessages.welcome(PresenceMessages.participant(connection.participant(), null), shown));
		String joined = PresenceMessages.joined(PresenceMessages.participant(connection.participant(), null));
		others.forEach((other) -> send(other, joined));
		return JoinResult.JOINED;
	}

	/** Removes the connection and tells the others; false if it was not registered (again). */
	boolean leave(PresenceConnection connection) {
		return leaveRegistered(connection);
	}

	private synchronized boolean leaveRegistered(PresenceConnection connection) {
		List<PresenceConnection> present = this.byObject.get(connection.key());
		if (present == null || !present.remove(connection)) {
			return false;
		}
		this.total--;
		if (present.isEmpty()) {
			this.byObject.remove(connection.key());
		}
		UUID id = connection.participant().participantId();
		String left = PresenceMessages.left(id);
		for (PresenceConnection other : List.copyOf(present)) {
			other.told().remove(id);
			send(other, left);
		}
		return true;
	}

	/** Removes the connection at once, so the others see it leave, and closes it on a thread of its own. */
	void close(PresenceConnection connection, CloseStatus status) {
		leave(connection);
		Thread.ofVirtual().name("presence-close").start(() -> {
			try {
				connection.raw().close(status);
			}
			catch (IOException | RuntimeException ex) {
				LOG.debug("Closing of a presence connection failed: {}", ex.toString());
			}
		});
	}

	/** All connections, for the sweep. */
	synchronized List<PresenceConnection> connections() {
		List<PresenceConnection> all = new ArrayList<>();
		this.byObject.values().forEach(all::addAll);
		return all;
	}

	/** The connections to the object. */
	synchronized List<PresenceConnection> connectionsOf(ObjectKey key) {
		return List.copyOf(present(key));
	}

	/**
	 * Tells the others the focus of the sender now, to each one only what it may see. Idempotent: it
	 * compares with what each one was told, so a later call never repeats a message.
	 */
	void deliverFocus(PresenceConnection sender) {
		for (PresenceConnection other : connectionsOf(sender.key())) {
			if (other != sender) {
				tell(other, sender);
			}
		}
	}

	/** Brings what the recipient was told about the focus of the others in line with its access now. */
	void reconcile(PresenceConnection recipient) {
		for (PresenceConnection other : connectionsOf(recipient.key())) {
			if (other != recipient && (isProperty(other.focus())
					|| isProperty(recipient.told().get(other.participant().participantId())))) {
				tell(recipient, other);
			}
		}
	}

	private void tell(PresenceConnection recipient, PresenceConnection sender) {
		synchronized (recipient) {
			String visible = visibleTo(recipient, sender);
			UUID id = sender.participant().participantId();
			if (Objects.equals(recipient.told().get(id), visible)) {
				return;
			}
			if (visible == null) {
				recipient.told().remove(id);
			}
			else {
				recipient.told().put(id, visible);
			}
			send(recipient, PresenceMessages.focus(id, visible));
		}
	}

	/** The focus of the sender as the recipient may see it; call under the lock of the recipient. */
	private String visibleTo(PresenceConnection recipient, PresenceConnection sender) {
		String field = sender.focus();
		if (!isProperty(field)) {
			return field;
		}
		UUID propertyDefId = UUID.fromString(field.substring(6));
		PropertyAccess.Snapshot snapshot = recipient.access(this.clock.instant(),
				() -> this.access.of(recipient.principal()));
		return snapshot.readableFor(propertyDefId, sender.key().number()) ? field : null;
	}

	private static boolean isProperty(String field) {
		return field != null && field.startsWith("value:");
	}

	/** Sends the text; a connection that cannot take it in time is closed as a slow consumer. */
	void send(PresenceConnection connection, String text) {
		try {
			connection.out().sendMessage(new TextMessage(text));
		}
		catch (SessionLimitExceededException ex) {
			close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "slow-consumer"));
		}
		catch (IOException | RuntimeException ex) {
			LOG.debug("Send to a presence connection failed: {}", ex.toString());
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

	private synchronized void leaveQuietly(PresenceConnection connection) {
		List<PresenceConnection> present = this.byObject.get(connection.key());
		if (present != null && present.remove(connection)) {
			this.total--;
		}
	}

	private List<PresenceConnection> present(ObjectKey key) {
		return this.byObject.getOrDefault(key, List.of());
	}

	/** Number of connections held, for tests and the instance limit. */
	synchronized int total() {
		return this.total;
	}

}
