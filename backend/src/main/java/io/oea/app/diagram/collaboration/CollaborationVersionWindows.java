package io.oea.app.diagram.collaboration;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.app.shared.Versions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.diagram.CollaborationSettingsStore;
import io.oea.core.shared.RowVersions;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The windows of the versions per author of a diagram (design D7 of us-162-diagram-co-editing), a setting of SCR-038. */
@Service
public class CollaborationVersionWindows {

	public static final int IDLE_MIN = 1;

	public static final int IDLE_MAX = 60;

	public static final int MAX_MIN = 5;

	public static final int MAX_MAX = 240;

	private final CollaborationSettingsStore store;

	private final Versions versions;

	private final AuditWriter audit;

	private final Clock clock;

	public CollaborationVersionWindows(CollaborationSettingsStore store, Versions versions, AuditWriter audit,
			Clock clock) {
		this.store = store;
		this.versions = versions;
		this.audit = audit;
		this.clock = clock;
	}

	/** The windows in minutes with the version of the setting. */
	public record Windows(int idleMinutes, int maxMinutes, int version) {

		static Windows of(CollaborationSettingsStore.Settings settings) {
			return new Windows(settings.idleMinutes(), settings.maxMinutes(), settings.version());
		}

	}

	@Transactional(readOnly = true)
	public Windows view() {
		return Windows.of(this.store.get());
	}

	/**
	 * Sets the windows.
	 *
	 * @throws InvalidRequestFieldException for a window outside its range or a maximum below the idle window (400)
	 */
	@Transactional
	public Windows update(OeaPrincipal principal, Long expectedVersion, int idleMinutes,
			int maxMinutes) {
		this.versions.check(RowVersions.Row.COLLABORATION_VERSIONS, RowVersions.SINGLETON, "collaboration version settings",
				expectedVersion);
		if (idleMinutes < IDLE_MIN || idleMinutes > IDLE_MAX) {
			throw new InvalidRequestFieldException("idleMinutes", "The idle window is 1 to 60 minutes.");
		}
		if (maxMinutes < MAX_MIN || maxMinutes > MAX_MAX) {
			throw new InvalidRequestFieldException("maxMinutes", "The maximum window is 5 to 240 minutes.");
		}
		if (maxMinutes < idleMinutes) {
			throw new InvalidRequestFieldException("maxMinutes", "The maximum window is not below the idle window.");
		}
		CollaborationSettingsStore.Settings old = this.store.get();
		if (old.idleMinutes() == idleMinutes && old.maxMinutes() == maxMinutes) {
			return Windows.of(old);
		}
		CollaborationSettingsStore.Settings changed = this.store.update(idleMinutes, maxMinutes, this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("old", Map.of("idleMinutes", old.idleMinutes(), "maxMinutes", old.maxMinutes()));
		details.put("new", Map.of("idleMinutes", idleMinutes, "maxMinutes", maxMinutes));
		this.audit.append(new AuditEvent("settings.collaboration-versions-changed", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"settings", "collaboration-versions", details));
		return Windows.of(changed);
	}

}
