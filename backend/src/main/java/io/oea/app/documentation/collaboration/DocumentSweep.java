package io.oea.app.documentation.collaboration;

import io.oea.app.documentation.SharedChapters;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.core.documentation.DocumentTextStore;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;

/**
 * The periodic check of all document connections (US-178): liveness through ping frames, then the login session,
 * the read permission, the write permission and the document, so a participant whose access ended is disconnected
 * within 5 s; then the timers of the chapters (requests not answered, merges, windows of the versions).
 */
@Component
public class DocumentSweep {

	/** A connection that sent no frame (message or pong) for this long is closed. */
	static final Duration LIVENESS = Duration.ofSeconds(3);

	private static final Logger LOG = LoggerFactory.getLogger(DocumentSweep.class);

	private final DocumentSessions sessions;

	private final Sessions loginSessions;

	private final PermissionResolver permissions;

	private final Map<DocumentTextStore.Kind, SharedChapters> chapters = new EnumMap<>(
			DocumentTextStore.Kind.class);

	private final Clock clock;

	public DocumentSweep(DocumentSessions sessions, Sessions loginSessions, PermissionResolver permissions,
			List<SharedChapters> chapters, Clock clock) {
		this.sessions = sessions;
		this.loginSessions = loginSessions;
		this.permissions = permissions;
		chapters.forEach((one) -> this.chapters.put(one.kind(), one));
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${oea.collaboration.sweep-interval:PT1S}",
			initialDelayString = "${oea.collaboration.sweep-interval:PT1S}")
	public synchronized void sweep() {
		try {
			run();
		}
		catch (RuntimeException ex) {
			LOG.warn("Sweep of the document connections failed: {}", ex.toString());
		}
	}

	/** One run; public for the tests. */
	public synchronized void run() {
		Instant now = this.clock.instant();
		List<DocumentConnection> alive = new ArrayList<>();
		for (DocumentConnection connection : this.sessions.connections()) {
			if (!connection.lastFrame().plus(LIVENESS).isAfter(now)) {
				this.sessions.close(connection, new CloseStatus(CloseStatus.GOING_AWAY.getCode(), "timeout"));
			}
			else {
				alive.add(connection);
			}
		}
		for (DocumentConnection connection : alive) {
			ping(connection);
		}
		Set<UUID> active = new HashSet<>();
		for (DocumentConnection connection : alive) {
			if (connection.takeActivity()) {
				active.add(connection.principal().sessionId());
			}
		}
		if (!active.isEmpty()) {
			this.loginSessions.recordActivity(active);
		}
		Set<UUID> sessionIds = new HashSet<>();
		alive.forEach((connection) -> sessionIds.add(connection.principal().sessionId()));
		Set<UUID> ended = sessionIds.isEmpty() ? Set.of() : this.loginSessions.invalid(sessionIds);
		Map<SharedChapters.Ref, Boolean> exists = new HashMap<>();
		for (DocumentConnection connection : alive) {
			if (ended.contains(connection.principal().sessionId())) {
				this.sessions.close(connection, new CloseStatus(4401, "session-ended"));
				continue;
			}
			Set<String> granted = this.permissions.permissions(connection.principal());
			if (!granted.contains("entity:read")) {
				this.sessions.close(connection, new CloseStatus(4403, "access-withdrawn"));
				continue;
			}
			boolean present = exists.computeIfAbsent(connection.ref(),
					(ref) -> this.chapters.get(ref.kind()).exists(ref));
			if (!present) {
				this.sessions.close(connection, new CloseStatus(4404, "document-deleted"));
				continue;
			}
			this.sessions.setWritable(connection, granted.contains(connection.ref().writePermission()) && connection.principal().personId() != null);
		}
		this.sessions.timers();
	}

	private void ping(DocumentConnection connection) {
		try {
			connection.out().sendMessage(new PingMessage());
		}
		catch (IOException | RuntimeException ex) {
			LOG.debug("Ping of a document connection failed: {}", ex.toString());
			this.sessions.close(connection, new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "slow-consumer"));
		}
	}

}
