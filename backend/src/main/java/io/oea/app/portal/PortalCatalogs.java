package io.oea.app.portal;

import io.oea.app.catalog.CatalogExports;
import io.oea.app.catalog.CatalogQueries;
import io.oea.app.catalog.Catalogs;
import io.oea.app.security.OeaPrincipal;
import io.oea.core.catalog.CatalogStore;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shared catalogs of the web portal (design D1 of s9-portal-catalogs): the catalogs with
 * scope {@code instance}, and their query with the configured columns, default sort and default
 * join mode. The query is the catalog query, so columns, visibility and parameter checks are
 * the same; a personal catalog is answered as not existing, also for its creator.
 */
@Service
public class PortalCatalogs {

	private static final String INSTANCE = "instance";

	private final Catalogs catalogs;

	private final CatalogQueries queries;

	private final CatalogExports exports;

	private final CatalogStore store;

	private final PortalReleases releases;

	PortalCatalogs(Catalogs catalogs, CatalogQueries queries, CatalogStore store, CatalogExports exports,
			PortalReleases releases) {
		this.releases = releases;
		this.exports = exports;
		this.catalogs = catalogs;
		this.queries = queries;
		this.store = store;
	}

	/** An entity of a shared catalog by ID and name. */
	public record EntityName(int id, String name) {
	}

	/** One page of the entities of a shared catalog, by name, with the total of all pages. */
	public record EntityPage(List<EntityName> items, int page, int pageSize, int totalElements,
			int totalPages) {
	}

	/**
	 * The active entities of exactly the primary metatype of a shared catalog, by name regardless of
	 * case, then by ID, without a value of a property (design D2 of us-175-portal-frame). A
	 * personal or unknown catalog is answered with 404. {@code page} counts from 0, {@code pageSize}
	 * is 1 to 200, checked by the contract.
	 */
	@Transactional(readOnly = true)
	public EntityPage entities(OeaPrincipal principal, UUID id, int page, int pageSize) {
		this.releases.requireRepository();
		Catalogs.Catalog catalog = this.catalogs.get(principal, id);
		if (!INSTANCE.equals(catalog.scope())) {
			throw new NoSuchElementException("catalog " + id);
		}
		int total = this.store.countActiveEntities(catalog.primaryMetatypeId());
		List<EntityName> items = this.store.pageActiveEntities(catalog.primaryMetatypeId(), pageSize,
				(long) page * pageSize)
			.stream()
			.map((entity) -> new EntityName(entity.id(), entity.name()))
			.toList();
		return new EntityPage(items, page, pageSize, total, (total + pageSize - 1) / pageSize);
	}

	/** The catalogs with scope {@code instance}, ordered by name. */
	@Transactional(readOnly = true)
	public List<Catalogs.Catalog> list() {
		if (!this.releases.repository()) {
			return List.of();
		}
		return this.catalogs.listShared();
	}

	/** One page of a shared catalog; a personal or unknown catalog is answered with 404. */
	public CatalogQueries.Result query(OeaPrincipal principal, UUID id, int page, int pageSize, String sort) {
		return query(principal, id, page, pageSize, sort, null);
	}

	/**
	 * One page of a shared catalog, after the last row of the previous page with {@code cursor}
	 * (design D3 of s9-catalog-query-performance). The query runs in its own transaction with the
	 * time limit and is measured with channel {@code portal}.
	 */
	public CatalogQueries.Result query(OeaPrincipal principal, UUID id, int page, int pageSize, String sort,
			String cursor) {
		this.releases.requireRepository();
		Catalogs.Catalog catalog = this.catalogs.get(principal, id);
		if (!INSTANCE.equals(catalog.scope())) {
			throw new NoSuchElementException("catalog " + id);
		}
		return this.queries.query(principal, id,
				new CatalogQueries.Request(page, pageSize, sort, Map.of(), List.of(), null, null, cursor),
				CatalogQueries.Channel.PORTAL);
	}

	/**
	 * The file of a shared catalog (US-181, design D1 of us-181-catalog-csv-export): the configured columns, the
	 * default join modes and the sort of the request, the rows of all pages. A personal or unknown catalog is
	 * answered with 404.
	 */
	public CatalogExports.Export export(OeaPrincipal principal, UUID id, String sort, String locale) {
		this.releases.requireRepository();
		Catalogs.Catalog catalog = this.catalogs.get(principal, id);
		if (!INSTANCE.equals(catalog.scope())) {
			throw new NoSuchElementException("catalog " + id);
		}
		return this.exports.export(principal, id,
				new CatalogQueries.Request(0, 1, sort, Map.of(), List.of(), null, null, null),
				CatalogQueries.Channel.PORTAL, locale);
	}

}
