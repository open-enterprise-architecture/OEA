package io.oea.app.diagram.collaboration;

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

}
