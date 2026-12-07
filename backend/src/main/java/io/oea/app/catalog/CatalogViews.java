package io.oea.app.catalog;

import io.oea.app.catalog.Catalogs.Catalog;
import io.oea.app.catalog.Catalogs.FilterExpression;
import io.oea.app.catalog.Catalogs.JoinModeOverride;
import io.oea.app.catalog.Catalogs.SavedViewInput;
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
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Saving and removing the views of a catalog (US-053, design D2, D3 of us-053-saved-views). */
@Service
public class CatalogViews {

	private final CatalogStore store;

	private final AuditWriter audit;

	private final CatalogColumns columns;

	private final CatalogSupport support;

	private final Clock clock;

	CatalogViews(CatalogStore store, AuditWriter audit, CatalogColumns columns, CatalogSupport support, Clock clock) {
		this.store = store;
		this.audit = audit;
		this.columns = columns;
		this.support = support;
		this.clock = clock;
	}

	/**
	 * Saves a view (US-053, design D2 and D3 of us-053-saved-views); permissions as for
	 * {@link CatalogColumnSettings#updateColumns}. With {@code isDefault}, every other view loses its default (BR-06).
	 */
	@Transactional
	public Catalog addView(OeaPrincipal principal, UUID id, Long expectedVersion, SavedViewInput input) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		ArrayNode views = CatalogSupport.array(stored.savedViewsJson());
		UUID viewId = UUID.randomUUID();
		SavedViewInput checked = checkView(stored, views, input, null);
		if (views.size() >= Catalogs.MAX_SAVED_VIEWS) {
			throw InvalidCatalogException.invalid("savedViews", "A catalog has at most 20 views.");
		}
		views.add(viewJson(viewId, checked));
		writeViews(principal, "catalog.view-added", stored, views, viewId, checked, personId);
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

	/** Replaces a view and keeps its ID; validation as for {@link #addView}, 404 for an unknown view. */
	@Transactional
	public Catalog updateView(OeaPrincipal principal, UUID id, UUID viewId, Long expectedVersion, SavedViewInput input) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		ArrayNode views = CatalogSupport.array(stored.savedViewsJson());
		int index = indexOfView(views, viewId);
		SavedViewInput checked = checkView(stored, views, input, viewId);
		views.set(index, viewJson(viewId, checked));
		writeViews(principal, "catalog.view-changed", stored, views, viewId, checked, personId);
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

	/** Removes a view; the catalog then has no default if it was the default. 404 for an unknown view. */
	@Transactional
	public Catalog removeView(OeaPrincipal principal, UUID id, UUID viewId, Long expectedVersion) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		ArrayNode views = CatalogSupport.array(stored.savedViewsJson());
		int index = indexOfView(views, viewId);
		String name = views.get(index).path("name").asString("");
		views.remove(index);
		this.store.updateSavedViews(id, views.toString(), personId, this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("viewId", viewId.toString());
		details.put("name", name);
		this.audit.append(new AuditEvent("catalog.view-removed", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "catalog", id.toString(),
				details));
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

	/** Stores the views, clearing every other default for a default view, and audits the change. */
	private void writeViews(OeaPrincipal principal, String action, StoredCatalog stored, ArrayNode views, UUID viewId,
			SavedViewInput view, long personId) {
		if (view.isDefault()) {
			for (JsonNode node : views) {
				if (!viewId.toString().equals(node.path("id").asString(null))) {
					((ObjectNode) node).put("isDefault", false);
				}
			}
		}
		this.store.updateSavedViews(stored.id(), views.toString(), personId, this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("viewId", viewId.toString());
		details.put("name", view.name());
		details.put("isDefault", view.isDefault());
		details.put("columns", view.columnOrder().size());
		details.put("filters", view.filters().size());
		this.audit.append(new AuditEvent(action, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "catalog",
				stored.id().toString(), details));
	}

	/**
	 * Checks a view in the order of design D2 of us-053-saved-views: name (unique except for the
	 * view {@code self}), description, then the view state ({@link CatalogSupport#checkState}). Returns it with
	 * the trimmed name and description and the normalized filters.
	 */
	private SavedViewInput checkView(StoredCatalog stored, ArrayNode views, SavedViewInput input, UUID self) {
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
		for (JsonNode view : views) {
			if (!view.path("id").asString("").equals(String.valueOf(self))
					&& view.path("name").asString("").strip().equalsIgnoreCase(name)) {
				throw InvalidCatalogException.invalid("name", "A view of the catalog already has this name.");
			}
		}
		Catalog catalog = this.support.catalog(stored);
		SavedViewInput normalized = new SavedViewInput(name, description,
				(input.columnOrder() != null) ? List.copyOf(input.columnOrder()) : List.of(),
				(input.filters() != null) ? input.filters() : List.of(),
				(input.filterMode() != null) ? input.filterMode() : "and",
				(input.joinModeOverrides() != null) ? List.copyOf(input.joinModeOverrides()) : List.of(), input.sort(),
				input.isDefault());
		List<FilterExpression> filters = CatalogSupport.checkState(this.columns.viewColumns(catalog.primaryMetatypeId(),
				catalog.columns(), catalog.joins(), catalog.defaultJoinMode()), normalized);
		return new SavedViewInput(name, description, normalized.columnOrder(), filters, normalized.filterMode(),
				normalized.joinModeOverrides(), normalized.sort(), normalized.isDefault());
	}

	private static ObjectNode viewJson(UUID id, SavedViewInput view) {
		ObjectNode node = JsonMapper.shared().createObjectNode();
		node.put("id", id.toString());
		node.put("name", view.name());
		node.put("description", view.description());
		ArrayNode columns = node.putArray("columnOrder");
		view.columnOrder().forEach(columns::add);
		node.set("filters", CatalogSupport.expressionsJson(view.filters()));
		node.put("filterMode", view.filterMode());
		ArrayNode overrides = node.putArray("joinModeOverrides");
		for (JoinModeOverride override : view.joinModeOverrides()) {
			overrides.addObject()
				.put("joinDefinitionId", override.joinDefinitionId().toString())
				.put("joinMode", override.joinMode());
		}
		if (view.sort() != null) {
			node.putObject("sort").put("column", view.sort().column()).put("direction", view.sort().direction());
		}
		else {
			node.putNull("sort");
		}
		node.put("isDefault", view.isDefault());
		return node;
	}

	private static int indexOfView(ArrayNode views, UUID viewId) {
		for (int i = 0; i < views.size(); i++) {
			if (viewId.toString().equals(views.get(i).path("id").asString(null))) {
				return i;
			}
		}
		throw new NoSuchElementException("saved view " + viewId);
	}

}
