package io.oea.app.catalog;

import io.oea.app.security.OeaPrincipal;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The dashboards with a widget on a catalog, which keep it from being deleted (design D2 and D3 of
 * us-184-delete-catalog). The feature {@code dashboard} implements it, because it depends on the catalogs and not
 * the other way round. Every method runs in the transaction of its caller.
 */
public interface CatalogDashboards {

	/** The most dashboards an answer lists and a deletion takes along. */
	int MAX_LISTED = 100;

	/** A dashboard the caller sees, and whether the caller may delete it. */
	record ShownBy(UUID id, String name, String scope, long ownerId, String ownerName, boolean canDelete) {
	}

	/**
	 * The dashboards that show a catalog: those the caller sees, by name, and the number of personal dashboards of
	 * other persons the caller does not see.
	 */
	record Use(List<ShownBy> dashboards, int otherPersonal) {

		public boolean isEmpty() {
			return this.dashboards.isEmpty() && this.otherPersonal == 0;
		}

	}

	/** The dashboards that show the catalog now. */
	Use of(OeaPrincipal principal, UUID catalogId);

	/** Locks the dashboards until the transaction ends, in the order of their IDs; unknown IDs are ignored. */
	void lock(Collection<UUID> ids);

	/** Deletes the locked dashboards with their widgets and audits each of them. */
	void delete(OeaPrincipal principal, Set<UUID> ids);

}
