package io.oea.app.diagram.collaboration;

import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.core.diagram.DiagramStore;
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
 * The periodic check of all collaboration connections (design D5 of us-161-collaboration-presence):
 * liveness through ping frames, then the login session, the read permission and the diagram, so a
 * participant whose access ended is disconnected at the next run, within 5 s of the withdrawal. It
 * reads and does not write, except that input of a participant counts as activity of its login session.
 */
@Component
public class CollaborationSweep {

	/** A connection that sent no frame (message or pong) for this long is closed. */
	static final Duration LIVENESS = Duration.ofSeconds(3);

	private static final String READ = "entity:read";

	private static final String WRITE = "entity:write";

	private static final Logger LOG = LoggerFactory.getLogger(CollaborationSweep.class);

	private final PresenceRegistry registry;

	private final Sessions sessions;

	private final PermissionResolver permissions;

	private final DiagramStore diagrams;

	private final Clock clock;

	private final DiagramVersions versions;

	private final CollaborationValueTokens tokens;

	public CollaborationSweep(PresenceRegistry registry, Sessions sessions, PermissionResolver permissions,
			DiagramStore diagrams, Clock clock, DiagramVersions versions, CollaborationValueTokens tokens) {
		this.versions = versions;
		this.tokens = tokens;
		this.registry = registry;
		this.sessions = sessions;
		this.permissions = permissions;
		this.diagrams = diagrams;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${oea.collaboration.sweep-interval:PT1S}",
			initialDelayString = "${oea.collaboration.sweep-interval:PT1S}")
	public synchronized void sweep() {
		try {
			run();
		}
		catch (RuntimeException ex) {
			LOG.warn("Sweep of the collaboration connections failed: {}", ex.toString());
		}
	}

	private void run() {
		this.tokens.dropExpired();
		Instant now = this.clock.instant();
		List<CollaborationConnection> alive = new ArrayList<>();
		for (CollaborationConnection connection : this.registry.connections()) {
			if (!connection.lastFrame().plus(LIVENESS).isAfter(now)) {
				this.registry.close(connection, new CloseStatus(CloseStatus.GOING_AWAY.getCode(), "timeout"));
			}
			else {
				alive.add(connection);
			}
		}
		if (alive.isEmpty()) {
			// no transaction and no database connection while nobody collaborates
			return;
		}
		for (CollaborationConnection connection : alive) {
			ping(connection);
		}
		// the versions per author whose idle or maximum window ended close (design D7 of us-162-diagram-co-editing)
		this.versions.closeDue();
		// input counts as activity before the session is checked, so a participant at work keeps its session
		Set<UUID> active = new HashSet<>();
		for (CollaborationConnection connection : alive) {
			if (connection.takeActivity()) {
				active.add(connection.principal().sessionId());
			}
		}
		if (!active.isEmpty()) {
			this.sessions.recordActivity(active);
		}
		Set<UUID> sessionIds = new HashSet<>();
		Set<UUID> diagramIds = new HashSet<>();
		for (CollaborationConnection connection : alive) {
			sessionIds.add(connection.principal().sessionId());
			diagramIds.add(connection.diagramId());
		}
		Set<UUID> ended = this.sessions.invalid(sessionIds);
		Set<UUID> existing = this.diagrams.existingActive(diagramIds);
		for (CollaborationConnection connection : alive) {
			if (ended.contains(connection.principal().sessionId())) {
				this.registry.close(connection, new CloseStatus(4401, "session-ended"));
			}
			else {
				Set<String> granted = this.permissions.permissions(connection.principal());
				if (!granted.contains(READ)) {
					this.registry.close(connection, new CloseStatus(4403, "access-withdrawn"));
				}
				else if (!existing.contains(connection.diagramId())) {
					this.registry.close(connection, new CloseStatus(4404, "diagram-deleted"));
				}
				else {
					// the end of write access within 5 s, and its return (design D10 of us-162-diagram-co-editing)
					boolean canEdit = connection.principal().personId() != null && granted.contains(WRITE);
					if (canEdit != connection.canEdit()) {
						connection.canEdit(canEdit);
						this.registry.send(connection, CollaborationMessages.access(canEdit));
					}
				}
			}
		}
	}

	private void ping(CollaborationConnection connection) {
		try {
			connection.out().sendMessage(new PingMessage());
		}
		catch (IOException | RuntimeException ex) {
			LOG.debug("Ping of a collaboration connection failed: {}", ex.toString());
			this.registry.close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "slow-consumer"));
		}
	}

}
