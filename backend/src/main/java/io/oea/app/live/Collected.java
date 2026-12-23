package io.oea.app.live;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The changes of one transaction, or the merge of several committed ones (design D3 of us-167-live-views):
 * identifiers only. Per kind at most {@link #KEEP} identifiers are kept; the next one sets the mark that
 * anything of the kind may have changed, so a continuum import with thousands of audit events holds a few
 * hundred identifiers. Not thread-safe; its owner synchronizes.
 */
final class Collected {

	/** Identifiers listed in an event; one more of a kind makes the event say that anything may have changed. */
	static final int LIST_LIMIT = 200;

	/** Identifiers kept per kind: one beyond the limit is enough to know that it is exceeded. */
	static final int KEEP = LIST_LIMIT + 1;

	/** A changed catalog: the person who changed it (the owner of a personal one) and the scope if known. */
	record CatalogChange(Long actorPersonId, String scope) {
	}

	/** A changed dashboard: the person who changed it and whether its scope is {@code instance} after the change. */
	record DashboardChange(Long actorPersonId, boolean shared) {
	}

	private final Set<Integer> entities = new LinkedHashSet<>();

	private boolean entitiesOverflow;

	private final Map<UUID, CatalogChange> catalogs = new LinkedHashMap<>();

	private boolean catalogsOverflow;

	private final Map<UUID, DashboardChange> dashboards = new LinkedHashMap<>();

	private boolean dashboardsOverflow;

	private final Set<UUID> diagrams = new LinkedHashSet<>();

	private boolean diagramsOverflow;

	private final Set<UUID> solutions = new LinkedHashSet<>();

	private boolean solutionsOverflow;

	/** Entities whose delta changed: the other solutions with a delta of the entity are named as well. */
	private final Set<Integer> deltaEntities = new LinkedHashSet<>();

	private boolean deltaEntitiesOverflow;

	private boolean metamodelUpdated;

	private boolean accessChanged;

	private final Set<String> locales = new LinkedHashSet<>();

	void entity(int id) {
		if (!this.entities.contains(id)) {
			if (this.entities.size() >= KEEP) {
				this.entitiesOverflow = true;
			}
			else {
				this.entities.add(id);
			}
		}
	}

	void catalog(UUID id, Long actorPersonId, String scope) {
		CatalogChange known = this.catalogs.get(id);
		if (known != null) {
			this.catalogs.put(id, new CatalogChange(known.actorPersonId(), (scope != null) ? scope : known.scope()));
		}
		else if (this.catalogs.size() >= KEEP) {
			this.catalogsOverflow = true;
		}
		else {
			this.catalogs.put(id, new CatalogChange(actorPersonId, scope));
		}
	}

	void dashboard(UUID id, Long actorPersonId, boolean shared) {
		DashboardChange known = this.dashboards.get(id);
		if (known != null) {
			this.dashboards.put(id, new DashboardChange(known.actorPersonId(), known.shared() || shared));
		}
		else if (this.dashboards.size() >= KEEP) {
			this.dashboardsOverflow = true;
		}
		else {
			this.dashboards.put(id, new DashboardChange(actorPersonId, shared));
		}
	}

	/** A diagram was renamed, deleted or restored: the entities it shows change their usage. */
	void diagram(UUID id) {
		if (!this.diagrams.contains(id)) {
			if (this.diagrams.size() >= KEEP) {
				this.diagramsOverflow = true;
			}
			else {
				this.diagrams.add(id);
			}
		}
	}

	/** A solution changed (itself, its documents, its deltas or its go-live). */
	void solution(UUID id) {
		if (!this.solutions.contains(id)) {
			if (this.solutions.size() >= KEEP) {
				this.solutionsOverflow = true;
			}
			else {
				this.solutions.add(id);
			}
		}
	}

	/** The delta of an entity changed in a solution. */
	void deltaEntity(int id) {
		if (!this.deltaEntities.contains(id)) {
			if (this.deltaEntities.size() >= KEEP) {
				this.deltaEntitiesOverflow = true;
			}
			else {
				this.deltaEntities.add(id);
			}
		}
	}

	void metamodelUpdated() {
		this.metamodelUpdated = true;
	}

	void accessChanged() {
		this.accessChanged = true;
	}

	void labelsChanged(String locale) {
		if (locale != null && !locale.isBlank()) {
			this.locales.add(locale);
		}
	}

	/** Adds everything of the other collector. */
	void merge(Collected other) {
		other.entities.forEach(this::entity);
		this.entitiesOverflow |= other.entitiesOverflow;
		other.catalogs.forEach((id, change) -> catalog(id, change.actorPersonId(), change.scope()));
		this.catalogsOverflow |= other.catalogsOverflow;
		other.dashboards.forEach((id, change) -> dashboard(id, change.actorPersonId(), change.shared()));
		this.dashboardsOverflow |= other.dashboardsOverflow;
		other.diagrams.forEach(this::diagram);
		this.diagramsOverflow |= other.diagramsOverflow;
		other.solutions.forEach(this::solution);
		this.solutionsOverflow |= other.solutionsOverflow;
		other.deltaEntities.forEach(this::deltaEntity);
		this.deltaEntitiesOverflow |= other.deltaEntitiesOverflow;
		this.metamodelUpdated |= other.metamodelUpdated;
		this.accessChanged |= other.accessChanged;
		this.locales.addAll(other.locales);
	}

	boolean isEmpty() {
		return this.entities.isEmpty() && !this.entitiesOverflow && this.catalogs.isEmpty() && !this.catalogsOverflow
				&& this.dashboards.isEmpty() && !this.dashboardsOverflow && this.diagrams.isEmpty()
				&& !this.diagramsOverflow && this.solutions.isEmpty() && !this.solutionsOverflow
				&& this.deltaEntities.isEmpty() && !this.deltaEntitiesOverflow && !this.metamodelUpdated
				&& !this.accessChanged && this.locales.isEmpty();
	}

	Set<Integer> entities() {
		return this.entities;
	}

	Map<UUID, CatalogChange> catalogs() {
		return this.catalogs;
	}

	Map<UUID, DashboardChange> dashboards() {
		return this.dashboards;
	}

	/** Whether any kind exceeds the limit of a listing, so the event only says that anything may have changed. */
	boolean overflow() {
		return this.entitiesOverflow || this.catalogsOverflow || this.dashboardsOverflow
				|| this.entities.size() > LIST_LIMIT || this.catalogs.size() > LIST_LIMIT
				|| this.dashboards.size() > LIST_LIMIT;
	}

	boolean isMetamodelUpdated() {
		return this.metamodelUpdated;
	}

	boolean isAccessChanged() {
		return this.accessChanged;
	}

	Set<UUID> solutions() {
		return this.solutions;
	}

	boolean solutionsOverflow() {
		return this.solutionsOverflow;
	}

	Set<Integer> deltaEntities() {
		return this.deltaEntities;
	}

	boolean deltaEntitiesOverflow() {
		return this.deltaEntitiesOverflow;
	}

	Set<UUID> diagrams() {
		return this.diagrams;
	}

	boolean diagramsOverflow() {
		return this.diagramsOverflow;
	}

	Set<String> locales() {
		return this.locales;
	}

}
