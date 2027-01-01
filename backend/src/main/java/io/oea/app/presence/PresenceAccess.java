package io.oea.app.presence;

import io.oea.app.catalog.Catalogs;
import io.oea.app.dashboard.Dashboards;
import io.oea.app.entitydetails.EntityViews;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.solution.SolutionEntityDetails;
import io.oea.app.portal.PortalReleases;
import io.oea.app.solution.Solutions;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who may have an object open (design D2 of us-168-presence-and-concurrent-editing): the read rule of the
 * REST reads of the object in the client or in the web portal, whichever the principal can use. The same
 * rule decides the handshake and the sweep; the sweep loads the facts of all objects held with one query
 * per kind of object, whatever the number of connections.
 */
@Component
public class PresenceAccess {

	static final String READ = "entity:read";

	static final String PORTAL = "portal:read";

	static final String ADMIN = "settings:manage";

	private final EntityViews entities;

	private final Solutions solutions;

	private final SolutionEntityDetails solutionEntities;

	private final Catalogs catalogs;

	private final Dashboards dashboards;

	private final PortalReleases releases;

	public PresenceAccess(EntityViews entities, Solutions solutions, SolutionEntityDetails solutionEntities,
			Catalogs catalogs, Dashboards dashboards, PortalReleases releases) {
		this.releases = releases;
		this.entities = entities;
		this.solutions = solutions;
		this.solutionEntities = solutionEntities;
		this.catalogs = catalogs;
		this.dashboards = dashboards;
	}

	/** The answer for one connection and one object. */
	public enum Verdict {

		/** The person may have the object open. */
		ALLOWED,
		/** The object does not exist (any more) or is deleted: every connection ends with 4404. */
		GONE,
		/** The object exists but this person may not read it: only this connection ends with 4403. */
		DENIED

	}

	/** What the database says about the objects held, loaded once per sweep run. */
	public record Facts(Set<Integer> entities, Set<UUID> solutions, Map<UUID, Catalogs.Access> catalogs,
			Map<UUID, Dashboards.Access> dashboards, boolean released) {
	}

	/** The facts of the objects, one query per kind of object that occurs. */
	@Transactional(readOnly = true)
	public Facts load(Collection<ObjectKey> keys) {
		Set<Integer> entities = new HashSet<>();
		Set<UUID> solutions = new HashSet<>();
		Set<UUID> catalogs = new HashSet<>();
		Set<UUID> dashboards = new HashSet<>();
		for (ObjectKey key : keys) {
			switch (key.room()) {
				case ENTITY -> entities.add(key.number());
				case SOLUTION_ENTITY -> {
					entities.add(key.number());
					solutions.add(key.id());
				}
				case CATALOG -> catalogs.add(key.id());
				case DASHBOARD -> dashboards.add(key.id());
			}
		}
		return new Facts(this.entities.active(entities), this.solutions.existing(solutions),
				this.catalogs.access(catalogs), this.dashboards.access(dashboards), this.releases.repository());
	}

	/** Decides by the permissions {@code granted} and the facts; no query. */
	public Verdict verdict(ObjectKey key, OeaPrincipal principal, Set<String> granted, Facts facts) {
		boolean client = granted.contains(READ);
		// the portal shows nothing of a repository that is not released for it
		boolean portal = granted.contains(PORTAL) && facts.released();
		Long person = principal.personId();
		switch (key.room()) {
			case ENTITY -> {
				if (!facts.entities().contains(key.number())) {
					return Verdict.GONE;
				}
				return (client || portal) ? Verdict.ALLOWED : Verdict.DENIED;
			}
			case SOLUTION_ENTITY -> {
				if (!facts.solutions().contains(key.id()) || !facts.entities().contains(key.number())) {
					return Verdict.GONE;
				}
				return client ? Verdict.ALLOWED : Verdict.DENIED;
			}
			case CATALOG -> {
				Catalogs.Access catalog = facts.catalogs().get(key.id());
				if (catalog == null) {
					return Verdict.GONE;
				}
				// getCatalog needs entity:read, the web portal reads through portal:read
				return (client && catalog.readable(person, false) || portal && catalog.readable(person, true))
						? Verdict.ALLOWED : Verdict.DENIED;
			}
			case DASHBOARD -> {
				Dashboards.Access dashboard = facts.dashboards().get(key.id());
				if (dashboard == null) {
					return Verdict.GONE;
				}
				// getDashboardConfig needs entity:read (settings:manage reads others' personal ones), the portal portal:read
				return (client && dashboard.readable(person, granted.contains(ADMIN))
						|| portal && dashboard.readable(person, false)) ? Verdict.ALLOWED : Verdict.DENIED;
			}
		}
		return Verdict.DENIED;
	}

	/**
	 * Whether the principal may join now. For an entity in the state of a solution the entity must also be in
	 * the content of the solution by the rule of {@code getSolutionEntityDetails}; the sweep does not check
	 * that again (design D2).
	 */
	@Transactional(readOnly = true)
	public boolean mayJoin(ObjectKey key, OeaPrincipal principal, Set<String> granted) {
		Facts facts = load(java.util.List.of(key));
		if (verdict(key, principal, granted, facts) != Verdict.ALLOWED) {
			return false;
		}
		if (key.room() != ObjectKey.Room.SOLUTION_ENTITY) {
			return true;
		}
		return this.solutionEntities.inContent(key.id(), key.number());
	}

}
