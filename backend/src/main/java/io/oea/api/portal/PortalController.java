package io.oea.api.portal;

import io.oea.api.catalog.CatalogExportResponse;
import io.oea.api.catalog.CatalogMarks;
import io.oea.api.ContractViolationResponse;
import io.oea.api.catalog.CatalogQueryMapping;
import io.oea.api.EntityViewMapper;
import io.oea.api.IfMatch;
import io.oea.api.dashboard.DashboardMapping;
import io.oea.api.generated.PortalApi;
import io.oea.api.generated.model.PortalReleaseSettings;
import io.oea.api.generated.model.CatalogQueryResult;
import io.oea.api.generated.model.CatalogSummary;
import io.oea.api.generated.model.DashboardConfig;
import io.oea.api.generated.model.DashboardSummary;
import io.oea.api.diagram.DiagramController;
import io.oea.api.entity.EntityDocumentationController;
import io.oea.api.generated.model.DeltaEntityName;
import io.oea.api.generated.model.DiagramView;
import io.oea.api.generated.model.DocumentChapter;
import io.oea.api.generated.model.EntityConnectionPage;
import io.oea.api.generated.model.EntityDetails;
import io.oea.api.generated.model.EntityDocument;
import io.oea.api.generated.model.EntityDocumentList;
import io.oea.api.generated.model.EntityName;
import io.oea.api.generated.model.EntityNameList;
import io.oea.api.generated.model.PortalEntityNameQuery;
import io.oea.api.generated.model.WidgetData;
import io.oea.app.dashboard.DashboardData;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.PortalCatalogEntityPage;
import io.oea.api.generated.model.PortalDiagramPage;
import io.oea.api.generated.model.PortalDiagramSummary;
import io.oea.api.generated.model.PortalTreeFolder;
import io.oea.api.generated.model.PortalTreeItem;
import io.oea.app.portal.PortalCatalogs;
import io.oea.app.portal.PortalReleases;
import io.oea.app.portal.PortalTree;
import io.oea.app.portal.PortalDashboards;
import io.oea.app.portal.PortalDiagrams;
import io.oea.app.solution.EntityMentions;
import io.oea.app.portal.PortalEntities;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import io.oea.api.generated.model.EntityHistoryResponse;
import io.oea.api.generated.model.EntityVersionDiff;
import io.oea.api.generated.model.EntityVersionState;
import io.oea.api.generated.model.LineageResult;
import io.oea.app.history.EntityHistory;
import io.oea.app.lineage.Lineages;
import io.oea.app.portal.PortalLineage;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * The shared catalogs of the web portal (SCR-050; design D2 of s9-portal-catalogs). The query
 * answers exactly like the catalog query. The dashboards (US-061; design D1 of
 * us-061-portal-dashboards) and the entity view (SCR-051; us-071-portal-entity-view) are read-only; the other portal
 * operations stay planned.
 */
@RestController
public class PortalController implements PortalApi {

	private final PortalCatalogs catalogs;

	private final PortalDashboards dashboards;

	private final CatalogMarks blocks;

	private final PortalEntities entities;

	private final PortalDiagrams diagrams;

	private final PortalLineage lineage;

	private final PortalTree tree;

	private final PortalReleases releases;

	public PortalController(PortalCatalogs catalogs, PortalDashboards dashboards, CatalogMarks blocks,
			PortalEntities entities, PortalDiagrams diagrams, PortalLineage lineage, PortalTree tree,
			PortalReleases releases) {
		this.releases = releases;
		this.tree = tree;
		this.lineage = lineage;
		this.diagrams = diagrams;
		this.entities = entities;
		this.blocks = blocks;
		this.catalogs = catalogs;
		this.dashboards = dashboards;
	}

	@Override
	public ResponseEntity<PortalReleaseSettings> getPortalReleaseSettings() {
		return releaseResponse(this.releases.view());
	}

	@Override
	public ResponseEntity<PortalReleaseSettings> updatePortalReleaseSettings(String ifMatch,
			PortalReleaseSettings request) {
		return releaseResponse(this.releases.update(principal(), IfMatch.expectedVersion(ifMatch),
				request.getRepositoryReleased(), request.getNotesReleased()));
	}

	private static ResponseEntity<PortalReleaseSettings> releaseResponse(PortalReleases.Setting setting) {
		return ResponseEntity.ok()
			.eTag(IfMatch.etag(setting.version()))
			.body(new PortalReleaseSettings(setting.repositoryReleased(), setting.notesReleased())
				.version(setting.version()));
	}

	@Override
	public ResponseEntity<List<CatalogSummary>> listPortalCatalogs() {
		return ResponseEntity.ok(this.catalogs.list().stream().map(CatalogQueryMapping::summary).toList());
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.PortalTree> getPortalTree() {
		PortalTreeFolder root = this.tree.read(principal()).map(PortalController::folder).orElse(null);
		return ResponseEntity.ok(new io.oea.api.generated.model.PortalTree(root));
	}

	@Override
	public ResponseEntity<PortalCatalogEntityPage> listPortalCatalogEntities(UUID id, Integer page, Integer pageSize) {
		PortalCatalogs.EntityPage result = this.catalogs.entities(principal(), id, (page != null) ? page : 0,
				(pageSize != null) ? pageSize : 50);
		return ResponseEntity.ok(new PortalCatalogEntityPage(
				result.items().stream().map((entity) -> new EntityName(entity.id(), entity.name())).toList(),
				new PageMeta(result.page(), result.pageSize(), result.totalElements(), result.totalPages())));
	}

	@Override
	@ContractViolationResponse(title = "Invalid query", detail = "The paging, sort or cursor parameters are invalid.")
	public ResponseEntity<CatalogQueryResult> queryPortalCatalog(UUID id, Integer page, Integer pageSize, String sort,
			String cursor) {
		return ResponseEntity
			.ok(CatalogQueryMapping.result(this.catalogs.query(principal(), id, page, pageSize, sort, cursor),
					this.blocks.of(principal())));
	}

	@Override
	@ContractViolationResponse(title = "Invalid export", detail = "The sort or locale parameters are invalid.")
	public ResponseEntity<org.springframework.core.io.Resource> exportPortalCatalog(UUID id, String sort,
			String locale) {
		return CatalogExportResponse.of(this.catalogs.export(principal(), id, sort, locale));
	}

	@Override
	public ResponseEntity<PortalDiagramPage> listPortalDiagrams(Integer page, Integer pageSize) {
		PortalDiagrams.Page result = this.diagrams.list((page != null) ? page : 0, (pageSize != null) ? pageSize : 50);
		return ResponseEntity.ok(new PortalDiagramPage(result.items()
			.stream()
			.map((diagram) -> new PortalDiagramSummary(diagram.id(), diagram.name(), diagram.viewpointName())
				.description(diagram.description()))
			.toList(),
				new PageMeta(result.page(), result.pageSize(), Math.toIntExact(result.totalElements()),
						result.totalPages())));
	}

	@Override
	public ResponseEntity<List<DashboardSummary>> listPortalDashboards() {
		return ResponseEntity.ok(this.dashboards.list(principal()).stream().map(DashboardMapping::summary).toList());
	}

	@Override
	public ResponseEntity<DashboardConfig> getPortalDashboard(UUID id) {
		return ResponseEntity.ok(DashboardMapping.config(this.dashboards.get(principal(), id)));
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.DashboardData> getPortalDashboardData(UUID id) {
		DashboardData.Result result = this.dashboards.data(principal(), id);
		return ResponseEntity.ok(new io.oea.api.generated.model.DashboardData(result.dashboardId(),
				result.widgets().stream().map((widget) -> DashboardMapping.widgetData(widget, this.blocks.of(principal()))).toList(),
				result.generatedAt().atOffset(ZoneOffset.UTC)));
	}

	@Override
	public ResponseEntity<WidgetData> getPortalDashboardWidgetData(UUID id, UUID widgetId, Integer page) {
		return ResponseEntity.ok(DashboardMapping.widgetData(
				this.dashboards.widget(principal(), id, widgetId, (page != null) ? page : 0), this.blocks.of(principal())));
	}

	@Override
	public ResponseEntity<EntityDetails> getPortalEntityDetail(Integer id) {
		return ResponseEntity.ok(EntityViewMapper.details(this.entities.details(principal(), id)));
	}

	@Override
	public ResponseEntity<EntityConnectionPage> listPortalEntityConnections(Integer id, UUID metatypeId,
			String direction, Integer page, Integer pageSize, String cursor) {
		boolean outgoing = EntityViewMapper.outgoing(direction);
		return ResponseEntity.ok(EntityViewMapper.connectionPage(this.entities.connections(principal(), id,
				metatypeId, outgoing, (page != null) ? page : 0, (pageSize != null) ? pageSize : 50, cursor)));
	}

	@Override
	public ResponseEntity<EntityDocumentList> listPortalEntityDocuments(Integer id, String locale) {
		return ResponseEntity.ok(EntityDocumentationController
			.list(this.entities.documents(id, EntityDocumentationController.locale(locale)), true));
	}

	@Override
	public ResponseEntity<EntityDocument> getPortalEntityDocument(Integer id, UUID collectionId, String locale) {
		return ResponseEntity.ok(EntityDocumentationController
			.documentBody(this.entities.document(id, collectionId, EntityDocumentationController.locale(locale)), true));
	}

	@Override
	public ResponseEntity<DocumentChapter> getPortalDocumentChapter(Integer id, UUID collectionId, UUID chapterId,
			String locale) {
		return ResponseEntity.ok(EntityDocumentationController.chapterBody(
				this.entities.chapter(id, collectionId, chapterId, EntityDocumentationController.locale(locale))));
	}

	@Override
	public ResponseEntity<EntityNameList> resolvePortalEntityNames(PortalEntityNameQuery query) {
		EntityMentions.Names names = this.entities.names(query.getIds(), query.getDeltaIds());
		return ResponseEntity.ok(new EntityNameList(
				names.entities().stream().map((entity) -> new EntityName(entity.id(), entity.name())).toList(),
				names.deltas()
					.stream()
					.map((delta) -> new DeltaEntityName(delta.deltaId(), delta.name(), delta.entityId()))
					.toList()));
	}

	@Override
	public ResponseEntity<DiagramView> getPortalDiagramView(UUID id) {
		return ResponseEntity.ok(DiagramController.viewBody(this.diagrams.view(principal(), id)));
	}

	@Override
	public ResponseEntity<EntityHistoryResponse> getPortalEntityHistory(Integer id, OffsetDateTime from,
			OffsetDateTime to, Long actorId, Integer page, Integer pageSize, String cursor) {
		EntityHistory.Page result = this.entities.history(principal(), id,
				new EntityHistory.Query((from != null) ? from.toInstant() : null, (to != null) ? to.toInstant() : null,
						actorId, (page != null) ? page : 0, (pageSize != null) ? pageSize : 50, cursor));
		return ResponseEntity.ok(EntityViewMapper.history(result, List.of(), true));
	}

	@Override
	public ResponseEntity<EntityVersionState> getPortalEntityVersion(Integer id, Integer version) {
		return ResponseEntity.ok(EntityViewMapper.versionState(this.entities.version(principal(), id, version)));
	}

	@Override
	public ResponseEntity<EntityVersionDiff> comparePortalEntityVersions(Integer id, Integer from, Integer to) {
		return ResponseEntity.ok(EntityViewMapper.versionDiff(this.entities.compare(principal(), id, from, to)));
	}

	@Override
	public ResponseEntity<LineageResult> queryPortalLineage(Integer id, String direction, Integer maxDepth) {
		Lineages.Direction walk = EntityViewMapper.lineageDirection(direction);
		return ResponseEntity.ok(EntityViewMapper
			.lineage(this.lineage.query(principal(), id, walk, (maxDepth != null) ? maxDepth : 50)));
	}

	private static PortalTreeFolder folder(PortalTree.Folder folder) {
		return new PortalTreeFolder(folder.id(), folder.name(),
				folder.items().stream().map(PortalController::item).toList(),
				folder.folders().stream().map(PortalController::folder).toList());
	}

	private static PortalTreeItem item(PortalTree.Item item) {
		return switch (item.type()) {
			case PortalTree.CATALOG -> new PortalTreeItem(item.id(), PortalTreeItem.TypeEnum.CATALOG, item.name())
				.catalogId(item.catalogId());
			case PortalTree.DIAGRAM -> new PortalTreeItem(item.id(), PortalTreeItem.TypeEnum.DIAGRAM, item.name())
				.diagramId(item.diagramId());
			case PortalTree.DASHBOARD -> new PortalTreeItem(item.id(), PortalTreeItem.TypeEnum.DASHBOARD,
					item.name())
				.dashboardId(item.dashboardId());
			default -> new PortalTreeItem(item.id(), PortalTreeItem.TypeEnum.ENTITY, item.name())
				.entityId(item.entityId());
		};
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
