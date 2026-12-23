package io.oea.app.live;

import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * The periodic check of all event streams (design D4 of us-167-live-views): a stream whose login session
 * ended gets {@code session_ended} and is closed; a stream whose principal holds other permissions than at
 * the last run gets {@code access_changed}, and the hub uses the new permissions from then on. The check
 * reads and does not write: it neither touches a session nor refreshes it, so an open stream is no
 * activity. A withdrawn permission so ends the hints within 5 seconds (REQ-203 AC4).
 */
@Component
public class LiveSweep {

	private static final Logger LOG = LoggerFactory.getLogger(LiveSweep.class);

	private final EventStreams streams;

	private final Sessions sessions;

	private final PermissionResolver permissions;

	public LiveSweep(EventStreams streams, Sessions sessions, PermissionResolver permissions) {
		this.streams = streams;
		this.sessions = sessions;
		this.permissions = permissions;
	}

	@Scheduled(fixedDelayString = "${oea.sse.sweep-interval:PT1S}", initialDelayString = "${oea.sse.sweep-interval:PT1S}")
	public synchronized void sweep() {
		try {
			run();
		}
		catch (RuntimeException ex) {
			LOG.warn("Sweep of the event streams failed: {}", ex.toString());
		}
	}

	void run() {
		List<EventStream> open = this.streams.streams();
		if (open.isEmpty()) {
			// no transaction and no database connection while nobody is connected
			return;
		}
		Set<UUID> sessionIds = new HashSet<>();
		open.forEach((stream) -> sessionIds.add(stream.principal().sessionId()));
		Map<UUID, String> ended = this.sessions.endReasons(sessionIds);
		JsonMapper json = JsonMapper.shared();
		for (EventStream stream : open) {
			try {
				check(stream, ended.get(stream.principal().sessionId()), json);
			}
			catch (RuntimeException ex) {
				// one stream must not keep the others from losing their access
				LOG.warn("Check of an event stream failed: {}", ex.toString());
			}
		}
	}

	private void check(EventStream stream, String reason, JsonMapper json) {
		if (reason != null) {
			stream.end(json
				.writeValueAsString(Map.of("type", "session_ended", "reason", reason, "purgeLocalData", true)));
			return;
		}
		Set<String> granted = this.permissions.permissions(stream.principal());
		if (!granted.equals(stream.permissions())) {
			stream.permissions(granted);
			boolean purge = this.permissions.roles(stream.principal()).isEmpty();
			stream.offerSignal(json.writeValueAsString(Map.of("type", "access_changed", "purgeLocalData", purge)));
		}
	}

}
