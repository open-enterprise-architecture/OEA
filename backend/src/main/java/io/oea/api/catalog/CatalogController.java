package io.oea.api.catalog;

import io.oea.api.ContractViolationResponse;
import io.oea.api.IfMatch;
import io.oea.api.generated.CatalogsApi;
import io.oea.api.generated.model.Catalog;
import io.oea.api.generated.model.CatalogColumn;
import io.oea.api.generated.model.CatalogColumnConfig;
import io.oea.api.generated.model.CatalogColumnsUpdate;
import io.oea.api.generated.model.CatalogUpdate;
import io.oea.api.generated.model.CatalogSystemField;
import io.oea.api.generated.model.CatalogCreate;
import io.oea.api.generated.model.CatalogFilterExpression;
import io.oea.api.generated.model.CatalogFilterMode;
import io.oea.api.generated.model.CatalogFilterOperator;
import io.oea.api.generated.model.CatalogJoinDefinition;
import io.oea.api.generated.model.CatalogJoinInput;
import io.oea.api.generated.model.CatalogJoinModeOverride;
import io.oea.api.generated.model.CatalogJoinResult;
import io.oea.api.generated.model.CatalogQueryJoin;
import io.oea.api.generated.model.CatalogQueryResult;
import io.oea.api.generated.model.CatalogRow;
import io.oea.api.generated.model.CatalogSavedFilter;
import io.oea.api.generated.model.CatalogSavedFilterInput;
import io.oea.api.generated.model.CatalogSavedView;
import io.oea.api.generated.model.CatalogSavedViewInput;
import io.oea.api.generated.model.CatalogScope;
import io.oea.api.generated.model.CatalogSort;
import io.oea.api.generated.model.CatalogSummary;
import io.oea.api.generated.model.JoinMode;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.PrincipalRef;
import io.oea.app.catalog.CatalogColumnSettings;
import io.oea.app.catalog.CatalogExports;
import io.oea.app.catalog.CatalogFilters;
import io.oea.app.catalog.CatalogJoins;
import io.oea.app.catalog.CatalogQueries;
import io.oea.app.catalog.CatalogViews;
import io.oea.app.catalog.Catalogs;
import io.oea.api.catalog.CatalogMarks;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.ConditionsEnforcedByHandler;
import io.oea.config.security.OeaAuthentication;
import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.propertyeditors.CustomCollectionEditor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.RestController;

/**
 * Creating, listing and reading catalogs (US-046, design D3–D5 of us-046-create-catalog) and the
 * catalog query (US-049, design D1–D4 of us-049-show-catalog-data), with its configuration:
 * columns (US-047), joins (US-048), saved filters (US-052) and saved views (US-053).
 */
@RestController
public class CatalogController implements CatalogsApi {

	/** Path of the catalog collection. */
	public static final String CATALOGS_PATH = "/api/v1/catalogs";

	/** A view body the probe of the handler-enforced condition sends. */
	private static final String PROBE_VIEW = """
			{"name": "Probe", "columnOrder": ["name"], "isDefault": false}""";

	/** A join body the probe of the handler-enforced condition sends. */
	private static final String PROBE_JOIN = """
			{"name": "Probe", "connectionMetatypeId": "00000000-0000-0000-0000-000000000000",
			 "joinDirection": "outbound", "targetMetatypeId": "00000000-0000-0000-0000-000000000000",
			 "targetColumns": [{"field": "name"}]}""";

	private final Catalogs catalogs;

	private final CatalogColumnSettings columnSettings;

	private final CatalogJoins joins;

	private final CatalogFilters filters;

	private final CatalogViews views;

	private final CatalogQueries queries;

	private final CatalogExports exports;

	private final CatalogMarks blocks;

	public CatalogController(Catalogs catalogs, CatalogColumnSettings columnSettings, CatalogJoins joins,
			CatalogFilters filters, CatalogViews views, CatalogQueries queries, CatalogMarks blocks,
			CatalogExports exports) {
		this.exports = exports;
		this.blocks = blocks;
		this.catalogs = catalogs;
		this.columnSettings = columnSettings;
		this.joins = joins;
		this.filters = filters;
		this.views = views;
		this.queries = queries;
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid catalog", detail = "Some fields are invalid.")
	@ConditionsEnforcedByHandler(value = "Catalogs.create requires catalog:manage for scope=instance",
			probeRole = "viewer", probeBody = """
					{"name": "Probe", "primaryMetatypeId": "00000000-0000-0000-0000-000000000000", "scope": "instance"}""")
	public ResponseEntity<Catalog> createCatalog(CatalogCreate request) {
		Catalogs.Catalog created = this.catalogs.create(principal(),
				new Catalogs.NewCatalog(request.getName(), request.getDescription(), request.getPrimaryMetatypeId(),
						Catalogs.Scope.valueOf(request.getScope().name()),
						(request.getDefaultJoinMode() != null)
								? Catalogs.JoinMode.valueOf(request.getDefaultJoinMode().name()) : null));
		return ResponseEntity.created(URI.create(CATALOGS_PATH + "/" + created.id())).body(catalog(created));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid catalog", detail = "Some fields are invalid.")
	@ConditionsEnforcedByHandler(value = "Catalogs.update requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = """
					{"name": "Renamed", "description": "", "scope": "personal"}""",
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000")
	public ResponseEntity<Catalog> updateCatalog(UUID id, String ifMatch, CatalogUpdate update) {
		return versioned(this.catalogs.update(principal(), id, IfMatch.expectedVersion(ifMatch), update.getName(),
				update.getDescription(), Catalogs.Scope.valueOf(update.getScope().name())));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "Catalogs.delete requires catalog:manage for a shared catalog and "
			+ "dashboard:manage for a shared dashboard deleted with it; a personal catalog is deleted by its creator only",
			probeRole = "viewer", probeBody = "{}", probePath = "/api/v1/catalogs/00000000-0000-4000-8000-0000000c0001")
	public ResponseEntity<Void> deleteCatalog(UUID id, String ifMatch, Set<UUID> deleteDashboard) {
		this.catalogs.delete(principal(), id, IfMatch.expectedVersion(ifMatch),
				(deleteDashboard != null) ? Set.copyOf(deleteDashboard) : Set.of());
		return ResponseEntity.noContent().build();
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid catalog", detail = "Some fields are invalid.")
	@ConditionsEnforcedByHandler(value = "CatalogColumnSettings.updateColumns requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = """
					{"columns": [{"field": "name"}]}""",
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/columns")
	public ResponseEntity<Catalog> updateCatalogColumns(UUID id, String ifMatch, CatalogColumnsUpdate update) {
		return versioned(this.columnSettings.updateColumns(principal(), id, IfMatch.expectedVersion(ifMatch),
				update.getColumns().stream().map(CatalogController::column).toList()));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid catalog", detail = "Some fields are invalid.")
	@ConditionsEnforcedByHandler(value = "CatalogJoins.addJoin requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = PROBE_JOIN,
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/joins")
	public ResponseEntity<Catalog> addCatalogJoin(UUID id, String ifMatch, CatalogJoinInput input) {
		return created(id, this.joins.addJoin(principal(), id, IfMatch.expectedVersion(ifMatch), join(input)));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid catalog", detail = "Some fields are invalid.")
	@ConditionsEnforcedByHandler(value = "CatalogJoins.updateJoin requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = PROBE_JOIN,
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/joins/"
					+ "00000000-0000-0000-0000-000000000000")
	public ResponseEntity<Catalog> updateCatalogJoin(UUID id, UUID joinId, String ifMatch, CatalogJoinInput input) {
		return versioned(this.joins.updateJoin(principal(), id, joinId, IfMatch.expectedVersion(ifMatch), join(input)));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "CatalogJoins.removeJoin requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = "{}",
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/joins/"
					+ "00000000-0000-0000-0000-000000000000")
	public ResponseEntity<Catalog> removeCatalogJoin(UUID id, UUID joinId, String ifMatch) {
		return versioned(this.joins.removeJoin(principal(), id, joinId, IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid catalog", detail = "Some fields are invalid.")
	@ConditionsEnforcedByHandler(value = "CatalogFilters.addFilter requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = """
					{"name": "Probe", "logicalOperator": "and",
					 "expressions": [{"attributePath": "name", "operator": "isNotNull"}]}""",
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/filters")
	public ResponseEntity<Catalog> addCatalogFilter(UUID id, String ifMatch, CatalogSavedFilterInput input) {
		Catalogs.Catalog changed = this.filters.addFilter(principal(), id, IfMatch.expectedVersion(ifMatch),
				new Catalogs.SavedFilterInput(input.getName(), input.getDescription(),
						(input.getLogicalOperator() != null) ? input.getLogicalOperator().getValue() : null,
						(input.getExpressions() != null) ? input.getExpressions()
							.stream()
							.map((expression) -> new Catalogs.FilterExpression(expression.getAttributePath(),
									(expression.getOperator() != null) ? expression.getOperator().getValue() : null,
									expression.getValue()))
							.toList() : List.of()));
		return created(id, changed);
	}

	@Override
	@ConditionsEnforcedByHandler(value = "CatalogFilters.removeFilter requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = "{}",
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/filters/"
					+ "00000000-0000-0000-0000-000000000000")
	public ResponseEntity<Catalog> removeCatalogFilter(UUID id, UUID filterId, String ifMatch) {
		return versioned(this.filters.removeFilter(principal(), id, filterId, IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid catalog", detail = "Some fields are invalid.")
	@ConditionsEnforcedByHandler(value = "CatalogViews.addView requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = PROBE_VIEW,
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/views")
	public ResponseEntity<Catalog> addCatalogView(UUID id, String ifMatch, CatalogSavedViewInput input) {
		return created(id, this.views.addView(principal(), id, IfMatch.expectedVersion(ifMatch), view(input)));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid catalog", detail = "Some fields are invalid.")
	@ConditionsEnforcedByHandler(value = "CatalogViews.updateView requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = PROBE_VIEW,
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/views/"
					+ "00000000-0000-0000-0000-000000000000")
	public ResponseEntity<Catalog> updateCatalogView(UUID id, UUID viewId, String ifMatch, CatalogSavedViewInput input) {
		return versioned(this.views.updateView(principal(), id, viewId, IfMatch.expectedVersion(ifMatch), view(input)));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "CatalogViews.removeView requires catalog:manage for scope=instance; "
			+ "without it only one's own personal catalog", probeRole = "viewer", probeBody = "{}",
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/views/"
					+ "00000000-0000-0000-0000-000000000000")
	public ResponseEntity<Catalog> removeCatalogView(UUID id, UUID viewId, String ifMatch) {
		return versioned(this.views.removeView(principal(), id, viewId, IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<List<CatalogSummary>> listCatalogs() {
		return ResponseEntity
			.ok(this.catalogs.list(principal()).stream().map(CatalogQueryMapping::summary).toList());
	}

	@Override
	public ResponseEntity<Catalog> getCatalog(UUID id) {
		return versioned(this.catalogs.get(principal(), id));
	}

	@Override
	@ContractViolationResponse(title = "Invalid query",
			detail = "The paging, sort, join mode, filter or cursor parameters are invalid.")
	@ConditionsEnforcedByHandler(value = "CatalogController.queryCatalog requires entity:restore for includeDeleted=true; "
			+ "checked before the catalog is looked up, so an unknown catalog answers 403 as well", probeRole = "viewer",
			probeBody = "{}",
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/query?includeDeleted=true")
	public ResponseEntity<CatalogQueryResult> queryCatalog(UUID id, Integer page, Integer pageSize, String sort,
			String cursor, Map<String, JoinMode> joinMode, List<String> filter, String filterMode, UUID view,
			Boolean includeDeleted) {
		boolean deleted = Boolean.TRUE.equals(includeDeleted);
		if (deleted) {
			this.catalogs.requireRestore(principal());
		}
		return ResponseEntity.ok(CatalogQueryMapping.result(this.queries.query(principal(), id,
				new CatalogQueries.Request(page, pageSize, sort, joinModes(joinMode),
						(filter != null) ? filter : List.of(), filterMode, view, cursor, deleted),
				CatalogQueries.Channel.CATALOG), this.blocks.of(principal())));
	}

	@Override
	@ContractViolationResponse(title = "Invalid export",
			detail = "The sort, join mode, filter, view or locale parameters are invalid.")
	@ConditionsEnforcedByHandler(value = "CatalogController.exportCatalog requires entity:restore for includeDeleted=true; "
			+ "checked before the catalog is looked up, so an unknown catalog answers 403 as well", probeRole = "viewer",
			probeBody = "{}",
			probePath = "/api/v1/catalogs/00000000-0000-0000-0000-000000000000/export?includeDeleted=true")
	public ResponseEntity<Resource> exportCatalog(UUID id, String sort, Map<String, JoinMode> joinMode,
			List<String> filter, String filterMode, UUID view, Boolean includeDeleted, String locale) {
		boolean deleted = Boolean.TRUE.equals(includeDeleted);
		if (deleted) {
			this.catalogs.requireRestore(principal());
		}
		return CatalogExportResponse.of(this.exports.export(principal(), id,
				new CatalogQueries.Request(0, 1, sort, joinModes(joinMode), (filter != null) ? filter : List.of(),
						filterMode, view, null, deleted),
				CatalogQueries.Channel.CATALOG, locale));
	}

	/**
	 * The join modes of the request. The generated interface binds the deep-object parameter as
	 * a map of all query parameters with text values, so only the keys {@code joinMode[...]} are
	 * taken, as text; the service checks them (design D1 of us-048-catalog-joins).
	 */
	@SuppressWarnings("unchecked")
	static Map<String, String> joinModes(Map<String, ?> parameters) {
		Map<String, String> modes = new LinkedHashMap<>();
		if (parameters != null) {
			for (Map.Entry<String, ?> entry : ((Map<String, Object>) parameters).entrySet()) {
				String key = entry.getKey();
				if (key.startsWith("joinMode[") && key.endsWith("]")) {
					modes.put(key.substring("joinMode[".length(), key.length() - 1), String.valueOf(entry.getValue()));
				}
			}
		}
		return modes;
	}

	/**
	 * Binds every {@code filter} parameter as one entry, as sent. Without it, a single parameter
	 * is split at its commas, which belong to the value of {@code in} and {@code notIn}; the
	 * contract limits (20 filters of at most 2000 characters) would then count the values.
	 */
	@InitBinder("filter")
	void bindFiltersAsSent(WebDataBinder binder) {
		binder.registerCustomEditor(List.class, new CustomCollectionEditor(List.class));
	}

	private static Catalogs.SavedViewInput view(CatalogSavedViewInput input) {
		return new Catalogs.SavedViewInput(input.getName(), input.getDescription(),
				(input.getColumnOrder() != null) ? input.getColumnOrder() : List.of(),
				(input.getFilters() != null) ? input.getFilters().stream().map(CatalogController::expression).toList()
						: List.of(),
				(input.getFilterMode() != null) ? input.getFilterMode().getValue() : null,
				(input.getJoinModeOverrides() != null) ? input.getJoinModeOverrides()
					.stream()
					.map((override) -> new Catalogs.JoinModeOverride(override.getJoinDefinitionId(),
							(override.getJoinMode() != null) ? override.getJoinMode().getValue() : null))
					.toList() : List.of(),
				(input.getSort() != null) ? new Catalogs.ViewSort(input.getSort().getColumn(),
						(input.getSort().getDirection() != null) ? input.getSort().getDirection().getValue() : null)
						: null,
				Boolean.TRUE.equals(input.getIsDefault()));
	}

	private static Catalogs.FilterExpression expression(CatalogFilterExpression expression) {
		return new Catalogs.FilterExpression(expression.getAttributePath(),
				(expression.getOperator() != null) ? expression.getOperator().getValue() : null, expression.getValue());
	}

	private static CatalogFilterExpression expression(Catalogs.FilterExpression expression) {
		return new CatalogFilterExpression(expression.attributePath(), CatalogFilterOperator.fromValue(expression.operator()))
			.value(expression.value());
	}

	private static CatalogSavedView savedView(Catalogs.SavedView view) {
		return new CatalogSavedView(view.name(), List.copyOf(view.columnOrder()), view.isDefault(), view.id(),
				view.available())
			.description(view.description())
			.filters(view.filters().stream().map(CatalogController::expression).toList())
			.filterMode(CatalogFilterMode.fromValue(view.filterMode()))
			.joinModeOverrides(view.joinModeOverrides()
				.stream()
				.map((override) -> new CatalogJoinModeOverride(override.joinDefinitionId(),
						JoinMode.fromValue(override.joinMode())))
				.toList())
			.sort((view.sort() != null) ? new CatalogSort(view.sort().column(),
					CatalogSort.DirectionEnum.fromValue(view.sort().direction())) : null);
	}

	private static CatalogSavedFilter savedFilter(Catalogs.SavedFilter filter) {
		return new CatalogSavedFilter(filter.name(), CatalogFilterMode.fromValue(filter.logicalOperator()),
				filter.expressions()
					.stream()
					.map((expression) -> new CatalogFilterExpression(expression.attributePath(),
							CatalogFilterOperator.fromValue(expression.operator()))
						.value(expression.value()))
					.toList(),
				filter.id(), filter.available())
			.description(filter.description());
	}

	private static Catalogs.JoinInput join(CatalogJoinInput input) {
		return new Catalogs.JoinInput(input.getName(), input.getConnectionMetatypeId(),
				(input.getJoinDirection() != null) ? input.getJoinDirection().getValue() : null,
				input.getTargetMetatypeId(),
				(input.getTargetColumns() != null)
						? input.getTargetColumns().stream().map(CatalogController::column).toList() : List.of(),
				(input.getDefaultJoinMode() != null) ? input.getDefaultJoinMode().getValue() : null);
	}

	private static CatalogJoinDefinition join(Catalogs.Join join) {
		return new CatalogJoinDefinition()
			.id(join.id())
			.name(join.name())
			.connectionMetatypeId(join.connectionMetatypeId())
			.joinDirection(CatalogJoinDefinition.JoinDirectionEnum.fromValue(join.direction()))
			.targetMetatypeId(join.targetMetatypeId())
			.targetColumns(join.targetColumns().stream().map(CatalogController::column).toList())
			.defaultJoinMode((join.defaultJoinMode() != null) ? JoinMode.fromValue(join.defaultJoinMode()) : null)
			.available(join.available());
	}

	private static Catalog catalog(Catalogs.Catalog catalog) {
		return new Catalog().id(catalog.id())
			.name(catalog.name())
			.primaryMetatypeId(catalog.primaryMetatypeId())
			.primaryMetatypeName(catalog.primaryMetatypeName())
			.scope(CatalogScope.fromValue(catalog.scope()))
			.createdBy(CatalogQueryMapping.creator(catalog))
			.createdAt(time(catalog.createdAt()))
			.version(catalog.version())
			.description(catalog.description())
			.defaultJoinMode(JoinMode.fromValue(catalog.defaultJoinMode()))
			.lastModifiedAt(time(catalog.lastModifiedAt()))
			.columns(catalog.columns().stream().map(CatalogController::column).toList())
			.joinDefinitions(catalog.joins().stream().map(CatalogController::join).toList())
			.savedFilters(catalog.savedFilters().stream().map(CatalogController::savedFilter).toList())
			.savedViews(catalog.savedViews().stream().map(CatalogController::savedView).toList());
	}

	private static ResponseEntity<Catalog> versioned(Catalogs.Catalog catalog) {
		return ResponseEntity.ok().eTag(IfMatch.etag(catalog.version())).body(catalog(catalog));
	}

	private static ResponseEntity<Catalog> created(UUID id, Catalogs.Catalog catalog) {
		return ResponseEntity.created(URI.create(CATALOGS_PATH + "/" + id))
			.eTag(IfMatch.etag(catalog.version()))
			.body(catalog(catalog));
	}

	private static CatalogColumnConfig column(Catalogs.Column column) {
		return new CatalogColumnConfig()
			.endpoint((column.endpoint() != null) ? CatalogColumnConfig.EndpointEnum.fromValue(column.endpoint().key())
					: null)
			.field((column.field() != null) ? CatalogSystemField.fromValue(column.field().key()) : null)
			.propertyDefId(column.propertyDefId())
			.displayLabel(column.displayLabel())
			.visible(column.visible())
			.sortable(column.sortable())
			.defaultSortDirection((column.defaultSortDirection() != null)
					? CatalogColumnConfig.DefaultSortDirectionEnum.fromValue(column.defaultSortDirection()) : null)
			.available(column.available());
	}

	private static Catalogs.Column column(CatalogColumnConfig config) {
		return new Catalogs.Column(
				(config.getField() != null) ? Catalogs.SystemField.ofKey(config.getField().getValue()) : null,
				config.getPropertyDefId(), config.getDisplayLabel(), !Boolean.FALSE.equals(config.getVisible()),
				!Boolean.FALSE.equals(config.getSortable()),
				(config.getDefaultSortDirection() != null) ? config.getDefaultSortDirection().getValue() : null, true,
				(config.getEndpoint() != null) ? Catalogs.Endpoint.ofKey(config.getEndpoint().getValue()) : null);
	}

	private static OffsetDateTime time(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
