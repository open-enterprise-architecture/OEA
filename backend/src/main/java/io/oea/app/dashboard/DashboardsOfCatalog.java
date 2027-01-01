package io.oea.app.dashboard;

import io.oea.app.catalog.CatalogDashboards;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.audit.AuditWriter;
import io.oea.core.dashboard.DashboardStore;
import io.oea.core.dashboard.DashboardStore.StoredDashboard;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The dashboards with a widget on a catalog (design D2 and D3 of us-184-delete-catalog), with the rules of
 * {@link Dashboards}: who sees a dashboard and who deletes it.
 */
@Component
class DashboardsOfCatalog implements CatalogDashboards {

	private final DashboardStore store;

	private final PermissionResolver permissions;

	private final AuditWriter audit;

	DashboardsOfCatalog(DashboardStore store, PermissionResolver permissions, AuditWriter audit) {
		this.store = store;
		this.permissions = permissions;
		this.audit = audit;
	}

	@Override
	public Use of(OeaPrincipal principal, UUID catalogId) {
		long personId = Dashboards.person(principal);
		Set<String> granted = this.permissions.permissions(principal);
		boolean administrator = granted.contains(Dashboards.ADMIN_PERMISSION);
		boolean manager = granted.contains(Dashboards.MANAGE_PERMISSION);
		List<ShownBy> seen = new ArrayList<>();
		int others = 0;
		for (StoredDashboard stored : this.store.showingCatalog(catalogId)) {
			if (new Dashboards.Access(stored.scope(), stored.ownerId()).readable(personId, administrator)) {
				seen.add(new ShownBy(stored.id(), stored.name(), stored.scope(), stored.ownerId(), stored.ownerName(),
						Dashboards.canEdit(stored, personId, manager)));
			}
			else {
				others++;
			}
		}
		return new Use(List.copyOf(seen), others);
	}

	@Override
	public void lock(Collection<UUID> ids) {
		this.store.lock(ids);
	}

	@Override
	public void delete(OeaPrincipal principal, Set<UUID> ids) {
		for (StoredDashboard stored : this.store.findAll(ids)) {
			this.store.delete(stored.id());
			this.audit.append(Dashboards.event("dashboard.deleted", principal, stored.id(), Map.of("dashboardId",
					stored.id().toString(), "scope", stored.scope(), "cause", "catalog-deleted")));
		}
	}

}
