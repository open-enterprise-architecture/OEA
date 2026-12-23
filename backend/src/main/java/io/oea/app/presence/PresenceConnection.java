package io.oea.app.presence;

import io.oea.app.shared.Participant;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.socket.WebSocketSession;

/**
 * One open presence connection of a participant: its identity, its send path, what it was told about the
 * others and the counters of its limits. The text a person types is never known here.
 */
final class PresenceConnection {

	/** Focus messages relayed per connection and second. */
	static final int FOCUS_PER_SECOND = 10;

	/** Invalid messages that close the connection. */
	static final int INVALID_LIMIT = 10;

	/** A snapshot of the access to properties is taken again when it is older than this. */
	static final Duration SNAPSHOT_AGE = Duration.ofSeconds(2);

	private final WebSocketSession raw;

	private final WebSocketSession out;

	private final ObjectKey key;

	private final OeaPrincipal principal;

	private final Participant participant;

	private final AtomicInteger invalid = new AtomicInteger();

	private final AtomicBoolean activity = new AtomicBoolean();

	private volatile Instant lastFrame;

	/** The field the person edits now; {@code null} for none. */
	private volatile String focus;

	/** What this connection was told about the focus of the others; the entries are replaced under the lock of this connection. */
	private final Map<UUID, String> told = new java.util.concurrent.ConcurrentHashMap<>();

	private PropertyAccess.Snapshot access;

	private Instant accessAt = Instant.MIN;

	private long windowSecond = Long.MIN_VALUE;

	private int windowCount;

	private volatile boolean pending;

	private final Object focusLock = new Object();

	PresenceConnection(WebSocketSession raw, WebSocketSession out, ObjectKey key, OeaPrincipal principal,
			Participant participant, Instant now) {
		this.raw = raw;
		this.out = out;
		this.key = key;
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

	ObjectKey key() {
		return this.key;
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

	/** Serializes the messages of this sender with the sweep that relays a pending one. */
	Object focusLock() {
		return this.focusLock;
	}

	String focus() {
		return this.focus;
	}

	void focus(String field) {
		this.focus = field;
	}

	Map<UUID, String> told() {
		return this.told;
	}

	/** The access to properties, taken again when older than {@link #SNAPSHOT_AGE}; call under the lock of this connection. */
	PropertyAccess.Snapshot access(Instant now, java.util.function.Supplier<PropertyAccess.Snapshot> fresh) {
		if (this.access == null || !this.accessAt.plus(SNAPSHOT_AGE).isAfter(now)) {
			this.access = fresh.get();
			this.accessAt = now;
		}
		return this.access;
	}

	/** Sets the access just taken at the join. */
	void access(Instant now, PropertyAccess.Snapshot snapshot) {
		this.access = snapshot;
		this.accessAt = now;
	}

	/**
	 * Whether another focus message fits into the current second (a window by the injected clock). A message
	 * beyond the limit is remembered as pending: the sweep relays the latest at the end of the second.
	 */
	synchronized boolean focusAllowed(Instant now) {
		long second = now.getEpochSecond();
		if (second != this.windowSecond) {
			this.windowSecond = second;
			this.windowCount = 0;
		}
		if (this.windowCount >= FOCUS_PER_SECOND) {
			this.pending = true;
			return false;
		}
		this.windowCount++;
		this.pending = false;
		return true;
	}

	/** Whether a message waits and its second is over; then it counts for the new second. */
	synchronized boolean takePending(Instant now) {
		if (!this.pending || now.getEpochSecond() == this.windowSecond) {
			return false;
		}
		this.windowSecond = now.getEpochSecond();
		this.windowCount = 1;
		this.pending = false;
		return true;
	}

	boolean pending() {
		return this.pending;
	}

}
