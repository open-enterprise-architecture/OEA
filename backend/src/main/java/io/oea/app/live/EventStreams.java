package io.oea.app.live;

import io.oea.app.security.OeaPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * The open event streams of this instance, in memory, with the limits of design D4 of us-167-live-views:
 * at most {@link #PER_SESSION} per login session and {@link LiveProperties#maxStreams()} per instance.
 * Writers run on virtual threads. The streams are closed first when the application context closes, so
 * the graceful shutdown of the web server does not wait for them.
 */
@Component
public class EventStreams {

	/** Streams per login session. */
	public static final int PER_SESSION = 10;

	/** Result of {@link #reserve}. */
	public enum Admission {

		ADMITTED, SESSION_LIMIT, INSTANCE_LIMIT

	}

	/** A reserved place; it becomes a stream with {@link #attach} or is given back with {@link #release}. */
	public static final class Reservation {

		private final UUID sessionId;

		private boolean open = true;

		private Reservation(UUID sessionId) {
			this.sessionId = sessionId;
		}

	}

	/** The outcome of {@link #reserve}: a reservation or the reason it was refused. */
	public record Reserved(Admission admission, Reservation reservation) {
	}

	private final LiveProperties properties;

	private final Clock clock;

	private final Executor writers;

	private final List<EventStream> streams = new CopyOnWriteArrayList<>();

	private final Map<UUID, Integer> perSession = new HashMap<>();

	private int total;

	@Autowired
	public EventStreams(LiveProperties properties, Clock clock) {
		this(properties, clock, Executors.newVirtualThreadPerTaskExecutor());
	}

	EventStreams(LiveProperties properties, Clock clock, Executor writers) {
		this.properties = properties;
		this.clock = clock;
		this.writers = writers;
	}

	/** Reserves a place for the session; the session limit is checked before the instance limit. */
	public synchronized Reserved reserve(UUID sessionId) {
		if (this.perSession.getOrDefault(sessionId, 0) >= PER_SESSION) {
			return new Reserved(Admission.SESSION_LIMIT, null);
		}
		if (this.total >= this.properties.maxStreams()) {
			return new Reserved(Admission.INSTANCE_LIMIT, null);
		}
		this.perSession.merge(sessionId, 1, Integer::sum);
		this.total++;
		return new Reserved(Admission.ADMITTED, new Reservation(sessionId));
	}

	/** Gives a reservation back that was not used. */
	public synchronized void release(Reservation reservation) {
		if (reservation.open) {
			reservation.open = false;
			this.total--;
			this.perSession.computeIfPresent(reservation.sessionId, (id, count) -> (count <= 1) ? null : count - 1);
		}
	}

	/** Turns the reservation into an open stream. */
	EventStream attach(Reservation reservation, OeaPrincipal principal, Set<String> permissions,
			StreamOutput output) {
		EventStream stream = new EventStream(principal, permissions, output, this.clock, this.writers,
				() -> forget(reservation));
		this.streams.add(stream);
		return stream;
	}

	private void forget(Reservation reservation) {
		release(reservation);
		this.streams.removeIf(EventStream::isClosed);
	}

	/** The open streams. */
	List<EventStream> streams() {
		return new ArrayList<>(this.streams);
	}

	/** The number of open streams. */
	public synchronized int size() {
		return this.total;
	}

	/** Heartbeats and closing of streams that do not take their events; no database access. */
	void maintain(Instant now) {
		for (EventStream stream : this.streams) {
			if (stream.stalled(now)) {
				stream.close();
			}
			else {
				stream.heartbeat(now);
			}
		}
	}

	/** Closes every stream; clients reconnect. */
	@EventListener(ContextClosedEvent.class)
	void closeAll() {
		for (EventStream stream : this.streams) {
			stream.close();
		}
	}

}
