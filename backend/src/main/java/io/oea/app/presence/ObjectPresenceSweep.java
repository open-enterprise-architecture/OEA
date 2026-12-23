package io.oea.app.presence;

import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;

/**
 * The periodic check of all presence connections (design D2 of us-168-presence-and-concurrent-editing):
 * liveness through ping frames, then the login session, the read permission and the object, so a
 * participant whose access ended is disconnected at the next run, within 5 s of the withdrawal. The
 * objects are read once per kind and run, whatever the number of connections. It also relays the last
 * focus message that the limit of 10 per second held back, and withdraws the marker of a property that a
 * participant may not read any more. It reads and does not write, except that a {@code focus} message of a
 * participant counts as activity of its login session.
 */
@Component
public class ObjectPresenceSweep {

	/** A connection that sent no frame (message or pong) for this long is closed. */
	static final Duration LIVENESS = Duration.ofSeconds(3);

	private static final Logger LOG = LoggerFactory.getLogger(ObjectPresenceSweep.class);

	private final ObjectPresenceRegistry registry;

	private final Sessions sessions;

	private final PermissionResolver permissions;

	private final PresenceAccess access;

	private final Clock clock;

	public ObjectPresenceSweep(ObjectPresenceRegistry registry, Sessions sessions, PermissionResolver permissions,
			PresenceAccess access, Clock clock) {
		this.registry = registry;
		this.sessions = sessions;
		this.permissions = permissions;
		this.access = access;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${oea.presence.sweep-interval:PT1S}",
			initialDelayString = "${oea.presence.sweep-interval:PT1S}")
	public synchronized void sweep() {
		try {
			run();
		}
		catch (RuntimeException ex) {
			LOG.warn("Sweep of the presence connections failed: {}", ex.toString());
		}
	}

	private void run() {
		Instant now = this.clock.instant();
		List<PresenceConnection> alive = new ArrayList<>();
		for (PresenceConnection connection : this.registry.connections()) {
			if (!connection.lastFrame().plus(LIVENESS).isAfter(now)) {
				this.registry.close(connection, new CloseStatus(CloseStatus.GOING_AWAY.getCode(), "timeout"));
			}
			else {
				alive.add(connection);
			}
		}
		if (alive.isEmpty()) {
			// no transaction and no database connection while nobody is present
			return;
		}
		for (PresenceConnection connection : alive) {
			ping(connection);
		}
		// input counts as activity before the session is checked, so a participant at work keeps its session
		Set<UUID> active = new HashSet<>();
		for (PresenceConnection connection : alive) {
			if (connection.takeActivity()) {
				active.add(connection.principal().sessionId());
			}
		}
		if (!active.isEmpty()) {
			this.sessions.recordActivity(active);
		}
		Set<UUID> sessionIds = new HashSet<>();
		Set<ObjectKey> keys = new HashSet<>();
		for (PresenceConnection connection : alive) {
			sessionIds.add(connection.principal().sessionId());
			keys.add(connection.key());
		}
		Set<UUID> ended = this.sessions.invalid(sessionIds);
		PresenceAccess.Facts facts = this.access.load(keys);
		for (PresenceConnection connection : alive) {
			if (ended.contains(connection.principal().sessionId())) {
				this.registry.close(connection, new CloseStatus(4401, "session-ended"));
				continue;
			}
			Set<String> granted = this.permissions.permissions(connection.principal());
			switch (this.access.verdict(connection.key(), connection.principal(), granted, facts)) {
				case GONE -> this.registry.close(connection, new CloseStatus(4404, "object-deleted"));
				case DENIED -> this.registry.close(connection, new CloseStatus(4403, "access-withdrawn"));
				case ALLOWED -> relay(connection);
			}
		}
	}

	/** The focus the limit held back, and the markers whose property the recipient may not read any more. */
	private void relay(PresenceConnection connection) {
		if (!connection.key().carriesFocus()) {
			return;
		}
		synchronized (connection.focusLock()) {
			if (connection.takePending(this.clock.instant())) {
				this.registry.deliverFocus(connection);
			}
		}
		this.registry.reconcile(connection);
	}

	private void ping(PresenceConnection connection) {
		try {
			connection.out().sendMessage(new PingMessage());
		}
		catch (IOException | RuntimeException ex) {
			LOG.debug("Ping of a presence connection failed: {}", ex.toString());
			this.registry.close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "slow-consumer"));
		}
	}

}
