package io.oea.app.live;

import io.oea.app.security.OeaPrincipal;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One open event stream (design D4 of us-167-live-views). It holds at most one pending {@code changes}
 * event, to which later ones are merged, and the pending signals; a writer on a virtual thread of its
 * own writes them, so a slow consumer never delays the hub or other streams. A stream whose pending
 * event is not taken within {@link #PENDING_LIMIT} is closed by the sweep of the registry.
 */
final class EventStream {

	/** A comment line keeps proxies from closing an idle stream. */
	static final Duration HEARTBEAT = Duration.ofSeconds(15);

	/** How long a pending event may wait for a consumer that is not taking it. */
	static final Duration PENDING_LIMIT = Duration.ofSeconds(2);

	private static final Logger LOG = LoggerFactory.getLogger(EventStream.class);

	private final UUID id = UUID.randomUUID();

	private final OeaPrincipal principal;

	private final StreamOutput out;

	private final Clock clock;

	private final Executor writers;

	private final Runnable onClosed;

	private volatile Set<String> permissions;

	private ChangesPayload changes;

	private final Set<String> signals = new LinkedHashSet<>();

	private Instant pendingSince;

	private Instant lastQueued;

	private boolean writing;

	private boolean closed;

	private boolean endAfterWrite;

	EventStream(OeaPrincipal principal, Set<String> permissions, StreamOutput out, Clock clock, Executor writers,
			Runnable onClosed) {
		this.principal = principal;
		this.permissions = Set.copyOf(permissions);
		this.out = out;
		this.clock = clock;
		this.writers = writers;
		this.onClosed = onClosed;
		this.lastQueued = clock.instant();
	}

	UUID id() {
		return this.id;
	}

	OeaPrincipal principal() {
		return this.principal;
	}

	Set<String> permissions() {
		return this.permissions;
	}

	void permissions(Set<String> permissions) {
		this.permissions = Set.copyOf(permissions);
	}

	/** Queues hints; they are merged into the pending ones. */
	void offerChanges(ChangesPayload payload) {
		if (payload.isEmpty()) {
			return;
		}
		synchronized (this) {
			if (this.closed) {
				return;
			}
			if (this.changes == null) {
				this.changes = new ChangesPayload();
			}
			this.changes.merge(payload);
			queued();
		}
		kick();
	}

	/** Queues a ready event ({@code data} line without the prefix); the same event twice is sent once. */
	void offerSignal(String json) {
		synchronized (this) {
			if (this.closed) {
				return;
			}
			this.signals.add("data: " + json + "\n\n");
			queued();
		}
		kick();
	}

	/** Queues a last event and closes the stream after it was written. */
	void end(String json) {
		synchronized (this) {
			if (this.closed) {
				return;
			}
			// together with the mark, so that a running writer cannot end the stream before the event
			this.endAfterWrite = true;
			this.signals.add("data: " + json + "\n\n");
			queued();
		}
		kick();
	}

	/** Queues a comment line when nothing was queued for {@link #HEARTBEAT}. */
	void heartbeat(Instant now) {
		synchronized (this) {
			if (this.closed || now.isBefore(this.lastQueued.plus(HEARTBEAT))) {
				return;
			}
			this.signals.add(": keep-alive\n\n");
			queued();
		}
		kick();
	}

	/** Whether a pending event waited longer than the limit. */
	synchronized boolean stalled(Instant now) {
		return !this.closed && this.pendingSince != null && !now.isBefore(this.pendingSince.plus(PENDING_LIMIT));
	}

	private void queued() {
		Instant now = this.clock.instant();
		this.lastQueued = now;
		if (this.pendingSince == null) {
			this.pendingSince = now;
		}
	}

	private void kick() {
		synchronized (this) {
			if (this.writing || this.closed) {
				return;
			}
			this.writing = true;
		}
		try {
			this.writers.execute(this::drain);
		}
		catch (RuntimeException ex) {
			close();
		}
	}

	private void drain() {
		while (true) {
			String text;
			boolean last;
			synchronized (this) {
				if (this.closed) {
					return;
				}
				text = take();
				if (text == null) {
					this.writing = false;
					return;
				}
				last = this.endAfterWrite && this.signals.isEmpty() && this.changes == null;
			}
			try {
				this.out.write(text);
			}
			catch (IOException | RuntimeException ex) {
				LOG.debug("Writing to an event stream failed: {}", ex.toString());
				close();
				return;
			}
			if (last) {
				close();
				return;
			}
		}
	}

	/** Everything pending as one text, or null; the pending time restarts. */
	private String take() {
		if (this.signals.isEmpty() && this.changes == null) {
			this.pendingSince = null;
			return null;
		}
		StringBuilder text = new StringBuilder();
		this.signals.forEach(text::append);
		this.signals.clear();
		if (this.changes != null) {
			text.append("data: ").append(this.changes.json()).append("\n\n");
			this.changes = null;
		}
		this.pendingSince = null;
		return text.toString();
	}

	/** Closes the stream; the registry forgets it. Safe to call more than once. */
	void close() {
		synchronized (this) {
			if (this.closed) {
				return;
			}
			this.closed = true;
			this.signals.clear();
			this.changes = null;
		}
		this.onClosed.run();
		Thread.ofVirtual().name("event-stream-close").start(this.out::close);
	}

	synchronized boolean isClosed() {
		return this.closed;
	}

}
