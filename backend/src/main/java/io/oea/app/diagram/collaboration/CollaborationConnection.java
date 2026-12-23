package io.oea.app.diagram.collaboration;

import io.oea.app.shared.Participant;

import io.oea.app.security.OeaPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.socket.WebSocketSession;

/** One open connection of a participant: its identity, its send path and the counters of its limits. */
final class CollaborationConnection {

	/** Pointer messages relayed per connection and second. */
	static final int POINTERS_PER_SECOND = 30;

	/** Non-empty drag messages relayed per connection and second (design D2 of us-163). */
	static final int DRAGS_PER_SECOND = 30;

	/** Invalid messages that close the connection. */
	static final int INVALID_LIMIT = 10;

	private final WebSocketSession raw;

	private final WebSocketSession out;

	private final UUID diagramId;

	private final OeaPrincipal principal;

	private final Participant participant;

	private final AtomicInteger invalid = new AtomicInteger();

	private final AtomicBoolean activity = new AtomicBoolean();

	private volatile Instant lastFrame;

	private volatile List<UUID> selection = List.of();

	private long windowSecond = Long.MIN_VALUE;

	private int windowCount;

	private long dragWindowSecond = Long.MIN_VALUE;

	private int dragWindowCount;

	private boolean dragging;

	/** Messages and operations per second (design D1 of us-162-diagram-co-editing). */
	static final int MESSAGES_PER_SECOND = 20;

	static final int OPERATIONS_PER_SECOND = 500;

	private long opWindowSecond = Long.MIN_VALUE;

	private int opMessages;

	private int opCount;

	private long lastClientSeq;

	private volatile boolean canEdit;

	private final Keys keys = new Keys();

	CollaborationConnection(WebSocketSession raw, WebSocketSession out, UUID diagramId, OeaPrincipal principal,
			Participant participant, Instant now) {
		this.raw = raw;
		this.out = out;
		this.diagramId = diagramId;
		this.principal = principal;
		this.participant = participant;
		this.lastFrame = now;
	}

	WebSocketSession raw() {
		return this.raw;
	}

	WebSocketSession out() {
		return this.out;
	}

	UUID diagramId() {
		return this.diagramId;
	}

	OeaPrincipal principal() {
		return this.principal;
	}

	Participant participant() {
		return this.participant;
	}

	/** The person (or admin account) behind the connection; one colour per identity. */
	Object identity() {
		return (this.principal.personId() != null) ? this.principal.personId() : this.principal.systemAdminAccountId();
	}

	Instant lastFrame() {
		return this.lastFrame;
	}

	void received(Instant now) {
		this.lastFrame = now;
	}

	/** Counts an invalid message; true when the connection must be closed. */
	boolean invalidMessage() {
		return this.invalid.incrementAndGet() >= INVALID_LIMIT;
	}

	void active() {
		this.activity.set(true);
	}

	/** Whether input arrived since the last call. */
	boolean takeActivity() {
		return this.activity.getAndSet(false);
	}

	List<UUID> selection() {
		return this.selection;
	}

	void selection(List<UUID> shapes) {
		this.selection = shapes;
	}

	boolean canEdit() {
		return this.canEdit;
	}

	void canEdit(boolean value) {
		this.canEdit = value;
	}

	Keys keys() {
		return this.keys;
	}

	/** Accepts a client sequence number greater than the last one; false for one that is not. */
	synchronized boolean clientSeq(long seq) {
		if (seq <= this.lastClientSeq) {
			return false;
		}
		this.lastClientSeq = seq;
		return true;
	}

	/** Whether an {@code op} or {@code ops} message with this many operations fits into the current second. */
	synchronized boolean operationsAllowed(Instant now, int operations) {
		long second = now.getEpochSecond();
		if (second != this.opWindowSecond) {
			this.opWindowSecond = second;
			this.opMessages = 0;
			this.opCount = 0;
		}
		if (this.opMessages >= MESSAGES_PER_SECOND || this.opCount + operations > OPERATIONS_PER_SECOND) {
			return false;
		}
		this.opMessages++;
		this.opCount += operations;
		return true;
	}

	/** The IDs the server named for the keys of this connection, valid for 60 s (design D2). */
	static final class Keys implements DiagramOperations.Keys {

		private record Entry(int id, Instant at) {
		}

		private final java.util.Map<UUID, Entry> entities = new java.util.concurrent.ConcurrentHashMap<>();

		private final java.util.Map<UUID, Entry> connections = new java.util.concurrent.ConcurrentHashMap<>();

		private volatile java.time.Clock clock = java.time.Clock.systemUTC();

		void clock(java.time.Clock value) {
			this.clock = value;
		}

		private Integer find(java.util.Map<UUID, Entry> map, UUID key) {
			Entry entry = map.get(key);
			if (entry == null) {
				return null;
			}
			if (!this.clock.instant().isBefore(entry.at().plus(java.time.Duration.ofSeconds(60)))) {
				map.remove(key);
				return null;
			}
			return entry.id();
		}

		@Override
		public Integer entity(UUID key) {
			return find(this.entities, key);
		}

		@Override
		public Integer connection(UUID key) {
			return find(this.connections, key);
		}

		@Override
		public void remember(java.util.Map<UUID, Integer> newEntities, java.util.Map<UUID, Integer> newConnections) {
			Instant now = this.clock.instant();
			newEntities.forEach((key, id) -> this.entities.put(key, new Entry(id, now)));
			newConnections.forEach((key, id) -> this.connections.put(key, new Entry(id, now)));
		}

	}

	/** Whether another pointer message fits into the current second (a window by the injected clock). */
	synchronized boolean pointerAllowed(Instant now) {
		long second = now.getEpochSecond();
		if (second != this.windowSecond) {
			this.windowSecond = second;
			this.windowCount = 0;
		}
		if (this.windowCount >= POINTERS_PER_SECOND) {
			return false;
		}
		this.windowCount++;
		return true;
	}

	/** Whether another non-empty drag message fits into the current second; a counter of its own beside the pointer counter. */
	synchronized boolean dragAllowed(Instant now) {
		long second = now.getEpochSecond();
		if (second != this.dragWindowSecond) {
			this.dragWindowSecond = second;
			this.dragWindowCount = 0;
		}
		if (this.dragWindowCount >= DRAGS_PER_SECOND) {
			return false;
		}
		this.dragWindowCount++;
		return true;
	}

	/** Remembers that a drag was relayed and has not ended. */
	synchronized void dragRelayed() {
		this.dragging = true;
	}

	/** Whether a relayed drag was open; clears it, so a second end message finds none. */
	synchronized boolean dragEnded() {
		boolean was = this.dragging;
		this.dragging = false;
		return was;
	}

}
