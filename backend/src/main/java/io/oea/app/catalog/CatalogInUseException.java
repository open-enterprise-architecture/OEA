package io.oea.app.catalog;

import io.oea.app.shared.ConflictException;

/** A dashboard shows the catalog, so it is not deleted (design D2 of us-184-delete-catalog). Nothing was deleted. */
public class CatalogInUseException extends ConflictException {

	private final transient CatalogDashboards.Use use;

	CatalogInUseException(CatalogDashboards.Use use) {
		super("A dashboard shows the catalog, so it cannot be deleted.");
		this.use = use;
	}

	public CatalogDashboards.Use use() {
		return this.use;
	}

	@Override
	public String type() {
		return "catalog-in-use";
	}

	@Override
	public String title() {
		return "Catalog in use";
	}

}
