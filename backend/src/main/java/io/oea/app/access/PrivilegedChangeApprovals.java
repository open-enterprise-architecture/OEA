package io.oea.app.access;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.app.shared.Versions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.access.ApprovalStore;
import io.oea.core.shared.RowVersions;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The setting "four-eyes approval" (US-150 AC1, AC6; REQ-194 AC8; design D1 of us-150-four-eyes-approval): the
 * switch, the timeout of new requests, the rule of two administrators and the cancellation of the pending requests
 * when it is switched off.
 */
@Service
public class PrivilegedChangeApprovals {

	/** The fewest administrators that allow switching the setting on. */
	static final int MINIMUM_ADMINISTRATORS = 2;

	private final ApprovalStore store;

	private final ApprovalRequests requests;

	private final Versions versions;

	private final AuditWriter audit;

	private final Clock clock;

	/** The setting; {@code cancelledCount} is the number of requests the change cancelled. */
	public record View(boolean enabled, int timeoutDays, int version, int pendingCount, int cancelledCount) {
	}

	public PrivilegedChangeApprovals(ApprovalStore store, ApprovalRequests requests, Versions versions,
			AuditWriter audit, Clock clock) {
		this.store = store;
		this.requests = requests;
		this.versions = versions;
		this.audit = audit;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public View view() {
		return view(0);
	}

	private View view(int cancelled) {
		ApprovalStore.Setting setting = this.store.setting();
		return new View(setting.enabled(), setting.timeoutDays(), setting.version(), this.store.pendingCount(), cancelled);
	}

	/**
	 * Changes the setting. The row of the settings is locked by the version check, so a change of D2 waits for it and
	 * no request survives a switch-off.
	 *
	 * @throws ApprovalNeedsTwoAdministratorsException when switching on with fewer than two administrators
	 */
	@Transactional
	public View update(OeaPrincipal principal, Long expectedVersion, boolean enabled, int timeoutDays) {
		this.versions.check(RowVersions.Row.PRIVILEGED_CHANGE_APPROVAL, RowVersions.SINGLETON,
				"privileged-change approval setting", expectedVersion);
		ApprovalStore.Setting old = this.store.setting();
		if (old.enabled() == enabled && old.timeoutDays() == timeoutDays) {
			return view(0);
		}
		if (enabled && !old.enabled()) {
			int administrators = this.store.administratorIds(this.clock.instant()).size();
			if (administrators < MINIMUM_ADMINISTRATORS) {
				throw new ApprovalNeedsTwoAdministratorsException(administrators);
			}
		}
		if (this.store.updateSetting(enabled, timeoutDays, this.clock.instant(), principal.personId(),
				principal.systemAdminAccountId()) != 1) {
			throw new IllegalStateException("the instance has no settings yet");
		}
		int cancelled = (old.enabled() && !enabled) ? this.requests.cancelAllPending(principal) : 0;
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("old", Map.of("enabled", old.enabled(), "timeoutDays", old.timeoutDays()));
		details.put("new", Map.of("enabled", enabled, "timeoutDays", timeoutDays));
		details.put("cancelledCount", cancelled);
		this.audit.append(new AuditEvent("settings.privileged-change-approval-changed", AuditEvent.Category.SECURITY,
				AuditEvent.Severity.HIGH, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"settings", "privileged-change-approval", details));
		return view(cancelled);
	}

}
