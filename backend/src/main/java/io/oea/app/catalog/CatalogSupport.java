package io.oea.app.catalog;

import io.oea.app.catalog.Catalogs.Catalog;
import io.oea.app.catalog.Catalogs.Column;
import io.oea.app.catalog.Catalogs.Endpoint;
import io.oea.app.catalog.Catalogs.FilterExpression;
import io.oea.app.catalog.Catalogs.Join;
import io.oea.app.catalog.Catalogs.JoinModeOverride;
import io.oea.app.catalog.Catalogs.SavedFilter;
import io.oea.app.catalog.Catalogs.SavedView;
import io.oea.app.catalog.Catalogs.SavedViewInput;
import io.oea.app.catalog.Catalogs.SystemField;
import io.oea.app.catalog.Catalogs.ViewSort;
import io.oea.app.metamodel.AllowedConnections;
import io.oea.app.metamodel.PackageImporter;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.PermissionResolver;
import io.oea.app.shared.StaleVersionException;
import io.oea.core.catalog.CatalogQueryStore;
import io.oea.core.catalog.CatalogStore;
import io.oea.core.catalog.CatalogStore.StoredCatalog;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The helpers the catalog classes share: the mapping of a stored catalog with the availability of its
 * columns, joins, filters and views, the writable catalog and the checks of columns and filter
 * expressions. It has no transaction of its own; it runs in the one of its caller.
 */
@Component
class CatalogSupport {

	private final CatalogStore store;

	private final CatalogQueryStore queries;

	private final PermissionResolver permissions;

	private final AllowedConnections connections;

	private final CatalogColumns columns;

	private final Clock clock;

	CatalogSupport(CatalogStore store, CatalogQueryStore queries, PermissionResolver permissions,
			AllowedConnections connections, CatalogColumns columns, Clock clock) {
		this.store = store;
		this.queries = queries;
		this.permissions = permissions;
		this.connections = connections;
		this.columns = columns;
		this.clock = clock;
	}

	/**
	 * An expression checked against the columns of the query (design D2 of
	 * us-051-catalog-filters), with its value normalized: a list for {@code in} and {@code notIn},
	 * else a string or, for {@code isNull} and {@code isNotNull}, none. 422 names the field under
	 * {@code at}.
	 */
	static FilterExpression check(Map<String, CatalogColumns.Filterable> filterable,
			FilterExpression expression, String at) {
		CatalogColumns.Filterable column = (expression.attributePath() != null)
				? filterable.get(expression.attributePath()) : null;
		if (column == null) {
			throw InvalidCatalogException.invalid(at + ".attributePath", "The catalog shows no such column.");
		}
		boolean list = "in".equals(expression.operator()) || "notIn".equals(expression.operator());
		List<String> values = new ArrayList<>();
		Object value = expression.value();
		if (list && value instanceof List<?> items) {
			for (Object item : items) {
				if (!(item instanceof String text) || text.indexOf(',') >= 0) {
					throw InvalidCatalogException.invalid(at + ".value",
							"The values are strings without commas, as the query separates them by commas.");
				}
				values.add(text.strip());
			}
		}
		else if (value instanceof List<?>) {
			throw InvalidCatalogException.invalid(at + ".value", "Only in and notIn take a list of values.");
		}
		else if (list && value != null) {
			throw InvalidCatalogException.invalid(at + ".value", "The operator takes a list of values.");
		}
		else if (value instanceof String || value instanceof Number || value instanceof Boolean) {
			values.add(String.valueOf(value));
		}
		else if (value != null) {
			throw InvalidCatalogException.invalid(at + ".value", "The value is a string.");
		}
		if ((expression.attributePath() + ":" + expression.operator() + ":" + String.join(",", values))
			.length() > FilterRules.MAX_FILTER_LENGTH) {
			throw InvalidCatalogException.invalid(at + ".value",
					"The expression has at most 2000 characters as a query filter.");
		}
		try {
			FilterRules.condition(column.column(), expression.operator(), values);
		}
		catch (FilterRules.InvalidFilterException ex) {
			throw InvalidCatalogException.invalid(at + "." + ex.part().field(), ex.getMessage());
		}
		return new FilterExpression(expression.attributePath(), expression.operator(),
				list ? List.copyOf(values) : values.isEmpty() ? null : values.get(0));
	}

	/**
	 * Checks the view state against the columns of the catalog (design D2 of us-053-saved-views):
	 * columns, join mode overrides, filters on the view's columns and join columns, the sort on a
	 * sortable column of the view or of a join in rows mode. Returns the normalized filters; 422
	 * names the field.
	 */
	static List<FilterExpression> checkState(CatalogColumns.ViewColumns available, SavedViewInput view) {
		List<String> columnOrder = view.columnOrder();
		if (columnOrder.isEmpty() || columnOrder.size() > Catalogs.MAX_VIEW_COLUMNS) {
			throw InvalidCatalogException.invalid("columnOrder", "A view shows 1 to 100 columns.");
		}
		Map<String, CatalogColumns.Filterable> filterable = new LinkedHashMap<>();
		for (int i = 0; i < columnOrder.size(); i++) {
			CatalogColumns.Resolved column = available.primary().get(columnOrder.get(i));
			if (column == null || filterable.containsKey(columnOrder.get(i))) {
				throw InvalidCatalogException.invalid("columnOrder[" + i + "]",
						"The catalog shows no such column, or the view lists it twice.");
			}
			filterable.put(columnOrder.get(i), new CatalogColumns.Filterable(column, null));
		}
		Map<UUID, String> modes = new LinkedHashMap<>();
		available.joins().forEach((joinId, join) -> modes.put(joinId, join.defaultMode()));
		Set<UUID> overridden = new HashSet<>();
		for (int i = 0; i < view.joinModeOverrides().size(); i++) {
			JoinModeOverride override = view.joinModeOverrides().get(i);
			if (override.joinDefinitionId() == null || !available.joins().containsKey(override.joinDefinitionId())
					|| !overridden.add(override.joinDefinitionId())) {
				throw InvalidCatalogException.invalid("joinModeOverrides[" + i + "].joinDefinitionId",
						"The catalog has no such join, or the view lists it twice.");
			}
			if (!"rows".equals(override.joinMode()) && !"aggregate".equals(override.joinMode())) {
				throw InvalidCatalogException.invalid("joinModeOverrides[" + i + "].joinMode",
						"The join mode is rows or aggregate.");
			}
			modes.put(override.joinDefinitionId(), override.joinMode());
		}
		available.joins().forEach((joinId, join) -> join.columns()
			.forEach((key, column) -> filterable.put(joinId + "." + key, new CatalogColumns.Filterable(column, joinId))));
		if (!"and".equals(view.filterMode()) && !"or".equals(view.filterMode())) {
			throw InvalidCatalogException.invalid("filterMode", "The filter mode is and or or.");
		}
		if (view.filters().size() > FilterRules.MAX_FILTERS) {
			throw InvalidCatalogException.invalid("filters", "A view has at most 20 filters.");
		}
		List<FilterExpression> filters = new ArrayList<>();
		for (int i = 0; i < view.filters().size(); i++) {
			filters.add(check(filterable, view.filters().get(i), "filters[" + i + "]"));
		}
		ViewSort sort = view.sort();
		if (sort != null) {
			CatalogColumns.Filterable column = (sort.column() != null) ? filterable.get(sort.column()) : null;
			boolean sortable = column != null && column.column().result().sortable()
					&& (column.joinId() == null || "rows".equals(modes.get(column.joinId())));
			if (!sortable || (!"asc".equals(sort.direction()) && !"desc".equals(sort.direction()))) {
				throw InvalidCatalogException.invalid("sort",
						"The sort names a sortable column of the view or of a join in rows mode, asc or desc.");
			}
		}
		return List.copyOf(filters);
	}

	/**
	 * The catalog if the principal may change it (design D3 of us-047-configure-columns). Without
	 * {@code catalog:manage}, only one's own personal catalog can be changed and every other ID is
	 * answered with 403, so that other personal catalogs stay hidden; with it, an unknown ID and
	 * another person's personal catalog are answered with 404. The catalog stays locked until the
	 * transaction ends, so that concurrent changes of the configuration do not overwrite each other.
	 */
	StoredCatalog writable(OeaPrincipal principal, UUID id, Long expectedVersion) {
		long personId = person(principal);
		boolean manager = this.permissions.permissions(principal).contains(Catalogs.MANAGE_PERMISSION);
		StoredCatalog stored = this.store.findForUpdate(id).orElse(null);
		boolean own = stored != null && "personal".equals(stored.scope()) && stored.createdById() == personId;
		boolean visible = stored != null && ("instance".equals(stored.scope()) || own);
		if (!manager && !own) {
			throw new PermissionDeniedException();
		}
		if (!visible) {
			throw new NoSuchElementException("catalog " + id);
		}
		if (stored.version() != expectedVersion) {
			throw new StaleVersionException("catalog", stored.version());
		}
		return stored;
	}

	/**
	 * Whether the target metatype is reachable from the primary one through the connection
	 * metatype in the direction, by its allowed endpoints (BR-03).
	 */
	boolean reachable(UUID primary, UUID connection, String direction, UUID target) {
		List<AllowedConnections.Option> options;
		try {
			options = this.connections.between(primary, target);
		}
		catch (NoSuchElementException ex) {
			return false;
		}
		return options.stream()
			.filter((option) -> option.connection().id().equals(connection))
			.anyMatch((option) -> switch (direction) {
				case "outbound" -> option.direction() != AllowedConnections.Direction.TARGET_TO_SOURCE;
				case "inbound" -> option.direction() != AllowedConnections.Direction.SOURCE_TO_TARGET;
				default -> true;
			});
	}

	static ArrayNode array(String json) {
		JsonNode node = (json != null) ? JsonMapper.shared().readTree(json) : null;
		return (node instanceof ArrayNode array) ? array : JsonMapper.shared().createArrayNode();
	}

	static ArrayNode columnsJson(List<Column> columns) {
		ArrayNode json = JsonMapper.shared().createArrayNode();
		for (Column column : columns) {
			ObjectNode node = json.addObject();
			if (column.endpoint() != null) {
				node.put("endpoint", column.endpoint().key());
			}
			if (column.field() != null) {
				node.put("field", column.field().key());
			}
			else {
				node.put("propertyDefId", column.propertyDefId().toString());
			}
			node.put("displayLabel", column.displayLabel());
			node.put("visible", column.visible());
			node.put("sortable", column.sortable());
			node.put("defaultSortDirection", column.defaultSortDirection());
		}
		return json;
	}

	/**
	 * Checks a column list in the order of design D2 of us-047-configure-columns, for the
	 * metatype; {@code at} prefixes the invalid fields. Returns it with trimmed labels. Columns of
	 * the source or target are allowed only if {@code endpoints} (a connection catalog, BR-11).
	 */
	List<Column> validateColumns(UUID metatypeId, List<Column> columns, String at0, int max, boolean defaultSort,
			boolean endpoints) {
		if (columns.size() > max) {
			throw InvalidCatalogException.invalid(at0, "At most " + max + " columns are allowed.");
		}
		LocalDate today = LocalDate.now(this.clock);
		Set<UUID> available = this.queries.availableProperties(metatypeId, today).keySet();
		Map<Endpoint, Set<UUID>> offered = new EnumMap<>(Endpoint.class);
		Set<String> seen = new HashSet<>();
		List<Column> checked = new ArrayList<>();
		int defaults = 0;
		for (int i = 0; i < columns.size(); i++) {
			Column column = columns.get(i);
			String at = at0 + "[" + i + "]";
			if ((column.field() == null) == (column.propertyDefId() == null)) {
				throw InvalidCatalogException.invalid(at, "A column names either a field or a property.");
			}
			if (column.endpoint() != null && !endpoints) {
				throw InvalidCatalogException.invalid(at + ".endpoint",
						"Only a catalog of a connection type shows attributes of source and target.");
			}
			Set<UUID> properties = (column.endpoint() == null) ? available
					: offered.computeIfAbsent(column.endpoint(),
							(side) -> this.queries.endpointProperties(metatypeId, side.key(), today).keySet());
			if (column.propertyDefId() != null && !properties.contains(column.propertyDefId())) {
				throw InvalidCatalogException.invalid(at + ".propertyDefId",
						(column.endpoint() == null) ? "The property is not a public property of the entity type."
								: "The property is not a public property of an allowed " + column.endpoint().key()
										+ " of the connection type.");
			}
			String attribute = ((column.endpoint() != null) ? column.endpoint().key() + "." : "")
					+ ((column.field() != null) ? column.field().key() : column.propertyDefId().toString());
			if (!seen.add(attribute)) {
				throw InvalidCatalogException.invalid(at, "The attribute is listed twice.");
			}
			String label = (column.displayLabel() != null && !column.displayLabel().isBlank())
					? column.displayLabel().strip() : null;
			if (label != null && label.length() > Catalogs.LABEL_MAX_LENGTH) {
				throw InvalidCatalogException.invalid(at + ".displayLabel", "A label has at most 100 characters.");
			}
			String direction = column.defaultSortDirection();
			if (direction != null && !"asc".equals(direction) && !"desc".equals(direction)) {
				throw InvalidCatalogException.invalid(at + ".defaultSortDirection", "The direction is asc or desc.");
			}
			if (direction != null && !defaultSort) {
				throw InvalidCatalogException.invalid(at + ".defaultSortDirection",
						"The default sort belongs to the columns of the catalog.");
			}
			if (direction != null) {
				defaults++;
			}
			checked.add(new Column(column.field(), column.propertyDefId(), label, column.visible(), column.sortable(),
					direction, true, column.endpoint()));
		}
		if (!checked.isEmpty() && checked.stream().noneMatch(Column::visible)) {
			throw InvalidCatalogException.invalid(at0, "At least one column must be visible.");
		}
		if (defaults > 1) {
			throw InvalidCatalogException.invalid(at0, "At most one column has a default sort.");
		}
		return checked;
	}

	Catalog catalog(StoredCatalog stored) {
		LocalDate today = LocalDate.now(this.clock);
		List<Column> columns = columns(array(stored.columnsJson()), stored.primaryMetatypeId(), today);
		List<Join> joins = new ArrayList<>();
		for (JsonNode node : array(stored.joinsJson())) {
			UUID connection = UUID.fromString(node.path("connectionMetatypeId").asString());
			UUID target = UUID.fromString(node.path("targetMetatypeId").asString());
			String direction = node.path("joinDirection").asString();
			boolean metatypes = this.store.isConnection(connection, PackageImporter.INSTANCE_CONFIGURATION).orElse(false)
					&& this.store.metatypeExists(target, PackageImporter.INSTANCE_CONFIGURATION)
					&& reachable(stored.primaryMetatypeId(), connection, direction, target);
			List<Column> targetColumns = columns((node.get("targetColumns") instanceof ArrayNode array) ? array
					: JsonMapper.shared().createArrayNode(), target, today);
			boolean shown = targetColumns.stream().anyMatch((column) -> column.visible() && column.available());
			joins.add(new Join(UUID.fromString(node.path("id").asString()), node.path("name").asString(), connection,
					direction, target, targetColumns,
					node.hasNonNull("defaultJoinMode") ? node.get("defaultJoinMode").asString() : null,
					metatypes && shown));
		}
		ArrayNode filters = array(stored.savedFiltersJson());
		Set<String> keys = filters.isEmpty() ? Set.of()
				: this.columns.filterable(stored.primaryMetatypeId(), columns, joins).keySet();
		List<SavedFilter> savedFilters = new ArrayList<>();
		for (JsonNode node : filters) {
			List<FilterExpression> expressions = expressions(node.path("expressions"));
			savedFilters.add(new SavedFilter(UUID.fromString(node.path("id").asString()), node.path("name").asString(),
					node.hasNonNull("description") ? node.get("description").asString() : null,
					node.path("logicalOperator").asString("and"), List.copyOf(expressions),
					expressions.stream().allMatch((expression) -> keys.contains(expression.attributePath()))));
		}
		ArrayNode views = array(stored.savedViewsJson());
		CatalogColumns.ViewColumns viewColumns = views.isEmpty() ? null
				: this.columns.viewColumns(stored.primaryMetatypeId(), columns, joins, stored.defaultJoinMode());
		List<SavedView> savedViews = new ArrayList<>();
		for (JsonNode node : views) {
			SavedViewInput view = view(node);
			boolean available;
			try {
				checkState(viewColumns, view);
				available = true;
			}
			catch (InvalidCatalogException ex) {
				available = false;
			}
			savedViews.add(new SavedView(UUID.fromString(node.path("id").asString()), view.name(), view.description(),
					view.columnOrder(), view.filters(), view.filterMode(), view.joinModeOverrides(), view.sort(),
					view.isDefault(), available));
		}
		return new Catalog(stored.id(), stored.name(), stored.description(), stored.primaryMetatypeId(),
				stored.primaryMetatypeName(), stored.defaultJoinMode(), stored.scope(), stored.createdById(),
				stored.createdByName(), stored.createdAt(), stored.lastModifiedAt(), List.copyOf(columns),
				List.copyOf(joins), List.copyOf(savedFilters), List.copyOf(savedViews), stored.version());
	}

	/** A stored view without ID and availability. */
	private static SavedViewInput view(JsonNode node) {
		List<String> columnOrder = new ArrayList<>();
		node.path("columnOrder").forEach((key) -> columnOrder.add(key.asString()));
		List<JoinModeOverride> overrides = new ArrayList<>();
		node.path("joinModeOverrides")
			.forEach((override) -> overrides.add(new JoinModeOverride(
					UUID.fromString(override.path("joinDefinitionId").asString()), override.path("joinMode").asString())));
		JsonNode sort = node.get("sort");
		return new SavedViewInput(node.path("name").asString(),
				node.hasNonNull("description") ? node.get("description").asString() : null, List.copyOf(columnOrder),
				expressions(node.path("filters")), node.path("filterMode").asString("and"), List.copyOf(overrides),
				(sort != null && sort.isObject())
						? new ViewSort(sort.path("column").asString(), sort.path("direction").asString()) : null,
				node.path("isDefault").asBoolean(false));
	}

	/** Stored filter expressions, with a list value for {@code in} and {@code notIn}. */
	private static List<FilterExpression> expressions(JsonNode json) {
		List<FilterExpression> expressions = new ArrayList<>();
		for (JsonNode expression : json) {
			JsonNode value = expression.get("value");
			Object parsed = null;
			if (value instanceof ArrayNode array) {
				List<String> values = new ArrayList<>();
				array.forEach((item) -> values.add(item.asString()));
				parsed = List.copyOf(values);
			}
			else if (value != null && !value.isNull()) {
				parsed = value.asString();
			}
			expressions.add(new FilterExpression(expression.path("attributePath").asString(),
					expression.path("operator").asString(), parsed));
		}
		return List.copyOf(expressions);
	}

	static ArrayNode expressionsJson(List<FilterExpression> expressions) {
		ArrayNode json = JsonMapper.shared().createArrayNode();
		for (FilterExpression expression : expressions) {
			ObjectNode item = json.addObject();
			item.put("attributePath", expression.attributePath());
			item.put("operator", expression.operator());
			if (expression.value() instanceof List<?> list) {
				ArrayNode values = item.putArray("value");
				list.forEach((value) -> values.add((String) value));
			}
			else if (expression.value() != null) {
				item.put("value", (String) expression.value());
			}
		}
		return json;
	}

	/** Stored columns with their availability for the metatype. */
	private List<Column> columns(ArrayNode json, UUID metatypeId, LocalDate today) {
		List<Column> columns = new ArrayList<>();
		Map<String, Set<UUID>> available = new HashMap<>();
		for (JsonNode node : json) {
			UUID property = node.hasNonNull("propertyDefId") ? UUID.fromString(node.get("propertyDefId").asString())
					: null;
			Endpoint endpoint = Endpoint.ofKey(node.path("endpoint").asString(null));
			boolean shown = property == null || available
				.computeIfAbsent((endpoint != null) ? endpoint.key() : "",
						(side) -> side.isEmpty() ? this.queries.availableProperties(metatypeId, today).keySet()
								: this.queries.endpointProperties(metatypeId, side, today).keySet())
				.contains(property);
			columns.add(new Column(SystemField.ofKey(node.path("field").asString(null)), property,
					node.hasNonNull("displayLabel") ? node.get("displayLabel").asString() : null,
					node.path("visible").asBoolean(true), node.path("sortable").asBoolean(true),
					node.hasNonNull("defaultSortDirection") ? node.get("defaultSortDirection").asString() : null,
					shown, endpoint));
		}
		return columns;
	}

	/** Catalogs belong to persons; other principals hold no permission for them (ADR-032). */
	static long person(OeaPrincipal principal) {
		if (principal.type() != OeaPrincipal.Type.PERSON || principal.personId() == null) {
			throw new PermissionDeniedException();
		}
		return principal.personId();
	}

}
