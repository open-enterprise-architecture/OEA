package io.oea.app.documentation.collaboration;

import io.oea.app.documentation.SharedChapters;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.shared.Participant;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.socket.WebSocketSession;

/** One open connection to a document: identity, send path, the chapters it has open and the counters of its limits. */
final class DocumentConnection {

	/** Updates accepted per connection and second. */
	static final int UPDATES_PER_SECOND = 20;

	/** Cursor and pointer messages relayed per connection and second. */
	static final int PRESENCE_PER_SECOND = 30;

	static final int INVALID_LIMIT = 10;

	private final WebSocketSession raw;

	private final WebSocketSession out;

	private final SharedChapters.Ref ref;

	private final OeaPrincipal principal;

	private final Participant participant;

	/** The chapters this connection has open; true for a writer. */
	private final Map<UUID, Boolean> seats = new ConcurrentHashMap<>();

	private final AtomicInteger invalid = new AtomicInteger();

	private final AtomicBoolean activity = new AtomicBoolean();

	private volatile Instant lastFrame;

	private volatile boolean canWrite;

	/** Started without user input: its messages are no activity of the login session. */
	private final boolean background;

	private long updateSecond = Long.MIN_VALUE;

	private int updateCount;

	private long presenceSecond = Long.MIN_VALUE;

	private int presenceCount;

	DocumentConnection(WebSocketSession raw, WebSocketSession out, SharedChapters.Ref ref, OeaPrincipal principal,
			Participant participant, boolean canWrite, boolean background, Instant now) {
		this.raw = raw;
		this.out = out;
		this.ref = ref;
		this.principal = principal;
		this.participant = participant;
		this.canWrite = canWrite;
		this.background = background;
		this.lastFrame = now;
	}

	WebSocketSession raw() {
		return this.raw;
	}

	WebSocketSession out() {
		return this.out;
	}

	SharedChapters.Ref ref() {
		return this.ref;
	}

	OeaPrincipal principal() {
		return this.principal;
	}

	Participant participant() {
		return this.participant;
	}

	Object identity() {
		return (this.principal.personId() != null) ? this.principal.personId() : this.principal.systemAdminAccountId();
	}

	Map<UUID, Boolean> seats() {
		return this.seats;
	}

	Instant lastFrame() {
		return this.lastFrame;
	}

	void received(Instant now) {
		this.lastFrame = now;
	}

	boolean invalidMessage() {
		return this.invalid.incrementAndGet() >= INVALID_LIMIT;
	}

	/** Marks a message of the person as activity of the login session, unless the connection is a background one. */
	void active() {
		if (!this.background) {
			this.activity.set(true);
		}
	}

	boolean background() {
		return this.background;
	}

	boolean takeActivity() {
		return this.activity.getAndSet(false);
	}

	boolean canWrite() {
		return this.canWrite;
	}

	void canWrite(boolean canWrite) {
		this.canWrite = canWrite;
	}

	/** Whether another update fits into the current second (fixed windows by the injected clock). */
	synchronized boolean updateAllowed(Instant now) {
		long second = now.getEpochSecond();
		if (second != this.updateSecond) {
			this.updateSecond = second;
			this.updateCount = 0;
		}
		return ++this.updateCount <= UPDATES_PER_SECOND;
	}

	synchronized boolean presenceAllowed(Instant now) {
		long second = now.getEpochSecond();
		if (second != this.presenceSecond) {
			this.presenceSecond = second;
			this.presenceCount = 0;
		}
		return ++this.presenceCount <= PRESENCE_PER_SECOND;
	}

}
