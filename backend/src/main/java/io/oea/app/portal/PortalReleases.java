package io.oea.app.portal;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.app.shared.Versions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.portal.PortalReleaseStore;
import io.oea.core.portal.PortalReleaseStore.Release;
import io.oea.core.shared.RowVersions;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The release of the repository for the web portal (change us-186-portal-release), a setting of SCR-038. Every portal
 * service asks it first: without the release a list is empty and an object is answered as not existing.
 */
@Service
public class PortalReleases {

	private final PortalReleaseStore store;

	private final Versions versions;

	private final AuditWriter audit;

	private final Clock clock;

	PortalReleases(PortalReleaseStore store, Versions versions, AuditWriter audit, Clock clock) {
		this.store = store;
		this.versions = versions;
		this.audit = audit;
		this.clock = clock;
	}

	/** The setting with its version. */
	public record Setting(boolean repositoryReleased, boolean notesReleased, int version) {

		static Setting of(Release release) {
			return new Setting(release.repository(), release.notes(), release.version());
		}

	}

	@Transactional(readOnly = true)
	public Setting view() {
		return Setting.of(this.store.get());
	}

	/** Sets both switches; a write that changes nothing keeps the version and audits nothing. */
	@Transactional
	public Setting update(OeaPrincipal principal, Long expectedVersion, boolean repositoryReleased,
			boolean notesReleased) {
		this.versions.check(RowVersions.Row.PORTAL_RELEASE, RowVersions.SINGLETON, "portal release settings",
				expectedVersion);
		Release old = this.store.get();
		if (old.repository() == repositoryReleased && old.notes() == notesReleased) {
			return Setting.of(old);
		}
		Release changed = this.store.update(repositoryReleased, notesReleased, this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("old", Map.of("repositoryReleased", old.repository(), "notesReleased", old.notes()));
		details.put("new", Map.of("repositoryReleased", repositoryReleased, "notesReleased", notesReleased));
		this.audit.append(new AuditEvent("settings.portal-release-changed", AuditEvent.Category.SECURITY,
				AuditEvent.Severity.HIGH, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"settings", "portal-release", details));
		return Setting.of(changed);
	}

	/** Whether the portal shows the repository. */
	public boolean repository() {
		return this.store.get().repository();
	}

	/** Whether the portal shows the notes of the diagrams. */
	boolean notes() {
		return this.store.get().notesShown();
	}

	/**
	 * For an object of the repository.
	 *
	 * @throws NoSuchElementException while the repository is not released (404, as for an unknown object)
	 */
	void requireRepository() {
		if (!repository()) {
			throw new NoSuchElementException("not released for the portal");
		}
	}

}
