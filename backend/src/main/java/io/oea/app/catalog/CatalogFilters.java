package io.oea.app.catalog;

import io.oea.app.catalog.Catalogs.Catalog;
import io.oea.app.catalog.Catalogs.FilterExpression;
import io.oea.app.catalog.Catalogs.SavedFilterInput;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.catalog.CatalogStore;
import io.oea.core.catalog.CatalogStore.StoredCatalog;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Saving and removing the filters of a catalog (US-052, design D4 of us-051-catalog-filters). */
@Service
public class CatalogFilters {

	private final CatalogStore store;

	private final AuditWriter audit;

	private final CatalogColumns columns;

	private final CatalogSupport support;

	private final Clock clock;

	CatalogFilters(CatalogStore store, AuditWriter audit, CatalogColumns columns, CatalogSupport support, Clock clock) {
		this.store = store;
		this.audit = audit;
		this.columns = columns;
		this.support = support;
		this.clock = clock;
	}

	/**
	 * Saves a filter (US-052, design D4 of us-051-catalog-filters); permissions as for
	 * {@link CatalogColumnSettings#updateColumns}. Order: name, description, operator, expressions (each against the
	 * columns of the query, design D2), the name's uniqueness, the limit of
	 * {@value Catalogs#MAX_SAVED_FILTERS} filters.
	 */
	@Transactional
	public Catalog addFilter(OeaPrincipal principal, UUID id, Long expectedVersion, SavedFilterInput input) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		String name = (input.name() != null) ? input.name().strip() : "";
		if (name.isEmpty() || name.length() > Catalogs.FILTER_NAME_MAX_LENGTH
				|| name.chars().anyMatch(Character::isISOControl)) {
			throw InvalidCatalogException.invalid("name",
					"The name must have 1 to 100 characters and no control characters.");
		}
		String description = (input.description() != null && !input.description().isBlank())
				? input.description().strip() : null;
		if (description != null && (description.length() > Catalogs.DESCRIPTION_MAX_LENGTH || description.indexOf(0) >= 0)) {
			throw InvalidCatalogException.invalid("description",
					"The description must have at most 1000 characters and no NUL character.");
		}
		String operator = input.logicalOperator();
		if (!"and".equals(operator) && !"or".equals(operator)) {
			throw InvalidCatalogException.invalid("logicalOperator", "The operator is and or or.");
		}
		List<FilterExpression> expressions = (input.expressions() != null) ? input.expressions() : List.of();
		if (expressions.isEmpty() || expressions.size() > FilterRules.MAX_FILTERS) {
			throw InvalidCatalogException.invalid("expressions", "A saved filter has 1 to 20 expressions.");
		}
		Catalog catalog = this.support.catalog(stored);
		Map<String, CatalogColumns.Filterable> filterable = this.columns.filterable(catalog.primaryMetatypeId(),
				catalog.columns(), catalog.joins());
		List<FilterExpression> checked = new ArrayList<>();
		for (int i = 0; i < expressions.size(); i++) {
			checked.add(CatalogSupport.check(filterable, expressions.get(i), "expressions[" + i + "]"));
		}
		ArrayNode filters = CatalogSupport.array(stored.savedFiltersJson());
		for (JsonNode filter : filters) {
			if (filter.path("name").asString("").strip().equalsIgnoreCase(name)) {
				throw InvalidCatalogException.invalid("name", "A saved filter of the catalog already has this name.");
			}
		}
		if (filters.size() >= Catalogs.MAX_SAVED_FILTERS) {
			throw InvalidCatalogException.invalid("savedFilters", "A catalog has at most 50 saved filters.");
		}
		UUID filterId = UUID.randomUUID();
		ObjectNode node = filters.addObject();
		node.put("id", filterId.toString());
		node.put("name", name);
		node.put("description", description);
		node.put("logicalOperator", operator);
		node.set("expressions", CatalogSupport.expressionsJson(checked));
		this.store.updateSavedFilters(id, filters.toString(), personId, this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("filterId", filterId.toString());
		details.put("name", name);
		details.put("logicalOperator", operator);
		details.put("expressions", checked.size());
		this.audit.append(new AuditEvent("catalog.filter-added", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "catalog", id.toString(),
				details));
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

	/** Removes a saved filter; permissions as for {@link #addFilter}, 404 for an unknown filter. */
	@Transactional
	public Catalog removeFilter(OeaPrincipal principal, UUID id, UUID filterId, Long expectedVersion) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		ArrayNode filters = CatalogSupport.array(stored.savedFiltersJson());
		int index = -1;
		for (int i = 0; i < filters.size(); i++) {
			if (filterId.toString().equals(filters.get(i).path("id").asString(null))) {
				index = i;
			}
		}
		if (index < 0) {
			throw new NoSuchElementException("saved filter " + filterId);
		}
		String name = filters.get(index).path("name").asString("");
		filters.remove(index);
		this.store.updateSavedFilters(id, filters.toString(), personId, this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("filterId", filterId.toString());
		details.put("name", name);
		this.audit.append(new AuditEvent("catalog.filter-removed", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"catalog", id.toString(), details));
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

}
