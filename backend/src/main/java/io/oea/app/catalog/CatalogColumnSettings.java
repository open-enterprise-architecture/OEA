package io.oea.app.catalog;

import io.oea.app.catalog.Catalogs.Catalog;
import io.oea.app.catalog.Catalogs.Column;
import io.oea.app.metamodel.PackageImporter;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.catalog.CatalogStore;
import io.oea.core.catalog.CatalogStore.StoredCatalog;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Configuring the columns of a catalog (US-047, design D2, D3 of us-047-configure-columns). */
@Service
public class CatalogColumnSettings {

	private final CatalogStore store;

	private final AuditWriter audit;

	private final CatalogSupport support;

	private final Clock clock;

	CatalogColumnSettings(CatalogStore store, AuditWriter audit, CatalogSupport support, Clock clock) {
		this.store = store;
		this.audit = audit;
		this.support = support;
		this.clock = clock;
	}

	/**
	 * Replaces the columns of the catalog (design D2, D3 of us-047-configure-columns). Without
	 * {@code catalog:manage}, only one's own personal catalog can be changed and every other ID is
	 * answered with 403, so that other personal catalogs stay hidden; with it, an unknown ID and
	 * another person's personal catalog are answered with 404.
	 */
	@Transactional
	public Catalog updateColumns(OeaPrincipal principal, UUID id, Long expectedVersion, List<Column> columns) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		List<Column> checked = this.support.validateColumns(stored.primaryMetatypeId(), (columns != null) ? columns : List.of(), "columns",
				Catalogs.MAX_COLUMNS, true, this.store.isConnection(stored.primaryMetatypeId(),
						PackageImporter.INSTANCE_CONFIGURATION).orElse(false));
		this.store.updateColumns(id, CatalogSupport.columnsJson(checked).toString(), personId, this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("columns", checked.size());
		details.put("visibleColumns", checked.stream().filter(Column::visible).count());
		this.audit.append(new AuditEvent("catalog.columns-changed", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"catalog", id.toString(), details));
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

}
