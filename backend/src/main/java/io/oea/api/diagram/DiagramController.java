package io.oea.api.diagram;

import io.oea.api.IfMatch;
import io.oea.api.ContractViolationResponse;
import io.oea.api.generated.DiagramsApi;
import io.oea.api.generated.model.DeletedDiagram;
import io.oea.api.generated.model.DeletedDiagramPage;
import io.oea.api.generated.model.Diagram;
import io.oea.api.generated.model.DiagramCreate;
import io.oea.api.generated.model.DiagramConnectionOffer;
import io.oea.api.generated.model.DiagramConnectionOfferList;
import io.oea.api.generated.model.DiagramConnectionQuery;
import io.oea.api.generated.model.DiagramEdge;
import io.oea.api.generated.model.DiagramEdgeRouting;
import io.oea.api.generated.model.DiagramEdgeConnection;
import io.oea.api.generated.model.DiagramPoint;
import io.oea.api.generated.model.DiagramChildConnection;
import io.oea.api.generated.model.DiagramEntity;
import io.oea.api.generated.model.DiagramEntityChild;
import io.oea.api.generated.model.DiagramEntityChildList;
import io.oea.api.generated.model.DiagramHierarchyLine;
import io.oea.api.generated.model.DiagramEntityDetails;
import io.oea.api.generated.model.DiagramEntityField;
import io.oea.api.generated.model.DiagramEntityPage;
import io.oea.api.generated.model.DiagramPage;
import io.oea.api.generated.model.DiagramShape;
import io.oea.api.generated.model.DiagramShapeOrientation;
import io.oea.api.generated.model.DiagramShapeEntity;
import io.oea.api.generated.model.DiagramView;
import io.oea.api.generated.model.DiagramViewWrite;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.api.generated.model.DiagramUpdate;
import io.oea.api.generated.model.DiagramViewpoint;
import io.oea.api.generated.model.DiagramViewpointChanged;
import io.oea.api.generated.model.DiagramViewpointWrite;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.PrincipalRef;
import io.oea.api.generated.model.ViewpointNotation;
import io.oea.api.entity.EntityBatchController;
import io.oea.api.metamodel.ViewpointController;
import io.oea.app.diagram.Diagrams;
import io.oea.app.metamodel.PropertyVisibility;
import io.oea.config.security.ConditionsEnforcedByHandler;
import io.oea.app.diagramview.DiagramViews;
import io.oea.api.EntityViewMapper;
import io.oea.audit.AuditEvent;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.config.security.OeaAuthentication;
import java.net.URI;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/** Diagrams as objects (US-074, SCR-067; design D2 and D8 of us-074-diagrams). */
@RestController
public class DiagramController implements DiagramsApi {

	/** Path of the diagram collection. */
	public static final String DIAGRAMS_PATH = "/api/v1/diagrams";


	private final Diagrams diagrams;

	private final DiagramViews views;

	private final PropertyVisibility visibility;

	private final io.oea.app.diagram.collaboration.DiagramOperations operations;

	private final io.oea.app.diagram.collaboration.PresenceRegistry registry;

	public DiagramController(Diagrams diagrams, DiagramViews views, PropertyVisibility visibility,
			io.oea.app.diagram.collaboration.DiagramOperations operations,
			io.oea.app.diagram.collaboration.PresenceRegistry registry) {
		this.operations = operations;
		this.registry = registry;
		this.diagrams = diagrams;
		this.views = views;
		this.visibility = visibility;
	}

	@Override
	public ResponseEntity<DiagramPage> listDiagrams(String q, Integer page, Integer pageSize, String cursor) {
		Diagrams.Page result = this.diagrams.list(new Diagrams.Query(q, page(page), size(pageSize), cursor), false);
		return ResponseEntity.ok(new DiagramPage(result.items().stream().map(DiagramController::diagram).toList(),
				meta(result), result.nextCursor()));
	}

	@Override
	public ResponseEntity<DeletedDiagramPage> listDeletedDiagrams(String q, Integer page, Integer pageSize,
			String cursor) {
		Diagrams.Page result = this.diagrams.list(new Diagrams.Query(q, page(page), size(pageSize), cursor), true);
		return ResponseEntity.ok(new DeletedDiagramPage(
				result.items().stream().map(DiagramController::deleted).toList(), meta(result), result.nextCursor()));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid diagram", detail = "Some fields are invalid.")
	public ResponseEntity<Diagram> createDiagram(DiagramCreate request) {
		Diagram created = diagram(this.diagrams.create(principal(), request.getName(), request.getDescription(),
				request.getViewpointId()));
		return ResponseEntity.created(URI.create(DIAGRAMS_PATH + "/" + created.getId()))
			.eTag(etag(created.getVersion()))
			.body(created);
	}

	@Override
	public ResponseEntity<Diagram> getDiagram(UUID id) {
		return versioned(diagram(this.diagrams.get(id)));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid diagram", detail = "Some fields are invalid.")
	public ResponseEntity<Diagram> updateDiagram(UUID id, String ifMatch, DiagramUpdate request) {
		return versioned(diagram(this.diagrams.update(principal(), id, request.getName(), request.getDescription(),
				IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<DiagramViewpointChanged> changeDiagramViewpoint(UUID id, String ifMatch,
			DiagramViewpointWrite request) {
		Diagrams.ViewpointChange changed = this.diagrams.changeViewpoint(principal(), id, request.getViewpointId(),
				IfMatch.expectedVersion(ifMatch));
		Diagram diagram = diagram(changed.diagram());
		// every open session reads the view again (design D11 of us-162-diagram-co-editing)
		this.registry.resync(id);
		return ResponseEntity.ok()
			.eTag(etag(diagram.getVersion()))
			.body(new DiagramViewpointChanged(diagram.getId(), diagram.getName(), diagram.getDescription(),
					diagram.getViewpoint(), diagram.getVersion(), diagram.getCreatedBy(), diagram.getCreatedAt(),
					diagram.getUpdatedAt(), changed.conflictCount()));
	}

	@Override
	public ResponseEntity<Void> deleteDiagram(UUID id, String ifMatch) {
		this.diagrams.delete(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<Diagram> restoreDiagram(UUID id, String ifMatch) {
		return versioned(diagram(this.diagrams.restore(principal(), id, IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<DiagramView> getDiagramView(UUID id) {
		return view(this.views.view(principal(), id));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "PropertyVisibility.requireScopeAssignment: a new connection of a scoping type "
			+ "needs visibility-scope:assign, and DiagramViews.requireRemoval: removed connections need entity:delete; "
			+ "the whole save is rejected before the version check and every 422",
			probeRole = "integration-writer", probePath = "/api/v1/views/diagrams/00000000-0000-4000-8000-0000000d1a01",
			probeBody = """
					{"shapes": [], "newConnections": [{"key": "00000000-0000-4000-8000-0000000c0e01",
					 "metatypeId": "00000000-0000-4000-8000-0000000c0de1"}]}""")
	public ResponseEntity<DiagramView> saveDiagramView(UUID id, String ifMatch, DiagramViewWrite request,
			String xAgentId, String xAgentRun) {
		List<DiagramViews.ShapeInput> shapes = request.getShapes()
			.stream()
			.map((shape) -> new DiagramViews.ShapeInput(shape.getId(), shape.getEntityId(), shape.getNewEntityKey(),
					shape.getX(), shape.getY(), shape.getWidth(), shape.getHeight(), shape.getParentShapeId(),
					Boolean.TRUE.equals(shape.getCollapsed()),
						(shape.getOrientation() == null) ? "horizontal" : shape.getOrientation().getValue()))
			.toList();
		List<DiagramViews.NewEntityInput> newEntities = (request.getNewEntities() == null) ? List.of()
				: request.getNewEntities()
					.stream()
					.map((entity) -> new DiagramViews.NewEntityInput(entity.getKey(), entity.getMetatypeId(),
							entity.getName(), entity.getDescription(), properties(entity.getProperties()),
							entity.getParentEntityId(), entity.getParentNewEntityKey()))
					.toList();
		List<DiagramViews.EntityUpdateInput> updates = (request.getEntityUpdates() == null) ? List.of()
				: request.getEntityUpdates()
					.stream()
					.map((update) -> new DiagramViews.EntityUpdateInput(update.getEntityId(),
							update.getExpectedVersion(), update.getName(), update.getDescription(),
							properties(update.getProperties())))
					.toList();
		List<DiagramViews.EdgeInput> edges = (request.getEdges() == null) ? List.of()
				: request.getEdges()
					.stream()
					.map((edge) -> new DiagramViews.EdgeInput(edge.getId(), edge.getConnectionId(),
							edge.getNewConnectionKey(), edge.getSourceShapeId(), edge.getTargetShapeId(),
							edge.getPoints()
								.stream()
								.map((point) -> new DiagramViews.Point(point.getX(), point.getY()))
								.toList(),
							edge.getRouting().getValue()))
					.toList();
		List<DiagramViews.NewConnectionInput> newConnections = (request.getNewConnections() == null) ? List.of()
				: request.getNewConnections()
					.stream()
					.map((connection) -> new DiagramViews.NewConnectionInput(connection.getKey(),
							connection.getMetatypeId(), connection.getName(), connection.getDescription(),
							properties(connection.getProperties()), connection.getSourceShapeId(),
							connection.getSourceEdgeConnectionId(), connection.getTargetEntityId(),
							connection.getTargetNewEntityKey()))
					.toList();
		List<DiagramViews.RemovedConnectionInput> removed = (request.getRemovedConnections() == null) ? List.of()
				: request.getRemovedConnections()
					.stream()
					.map((connection) -> new DiagramViews.RemovedConnectionInput(connection.getConnectionId(),
							connection.getExpectedVersion()))
					.toList();
		List<DiagramViews.LineInput> lines = (request.getHierarchyLines() == null) ? List.of()
				: request.getHierarchyLines()
					.stream()
					.map((line) -> new DiagramViews.LineInput(line.getId(), line.getParentShapeId(),
							line.getChildShapeId()))
					.toList();
		List<DiagramViews.ParentChangeInput> parentChanges = (request.getParentChanges() == null) ? List.of()
				: request.getParentChanges()
					.stream()
					.map((change) -> new DiagramViews.ParentChangeInput(change.getEntityId(),
							change.getExpectedVersion(), change.getParentEntityId(), change.getParentNewEntityKey()))
					.toList();
		// the 400 for more decimals comes first, then the 403 of a scoping connection type, then the service
		this.views.checkNumbers(shapes, edges);
		this.visibility.requireScopeAssignment(principal(),
				newConnections.stream().map(DiagramViews.NewConnectionInput::metatypeId).toList());
		this.views.requireRemoval(principal(), removed);
		return view(this.operations.save(principal(), id, IfMatch.expectedVersion(ifMatch),
				new DiagramViews.Candidate(shapes, newEntities, updates, edges, newConnections, lines, parentChanges, removed),
				new AuditEvent.Agent(EntityBatchController.informational(xAgentId),
						EntityBatchController.informational(xAgentRun))));
	}

	@Override
	public ResponseEntity<DiagramConnectionOfferList> findDiagramConnections(UUID id,
			DiagramConnectionQuery request) {
		DiagramViews.Offers offers = this.views.connections(id, request.getEntityIds(), request.getShownEntityIds());
		return ResponseEntity.ok(new DiagramConnectionOfferList(offers.items()
			.stream()
			.map((offer) -> new DiagramConnectionOffer(
					new DiagramEdgeConnection(offer.connectionId(), offer.name(), offer.metatypeId(), offer.imported()),
					offer.sourceEntityId(), offer.targetEntityId()))
			.toList(), offers.truncated()));
	}

	@Override
	public ResponseEntity<DiagramEntityPage> searchDiagramEntities(UUID id, String q, String match, UUID metatypeId,
			Integer page, Integer pageSize) {
		if (match != null && !"contains".equals(match) && !"exact".equals(match)) {
			throw new InvalidRequestFieldException("match", "The match is contains or exact.");
		}
		return entityPage(this.views.search(id, q, "exact".equals(match), metatypeId, page(page), size(pageSize)));
	}

	private static ResponseEntity<DiagramEntityPage> entityPage(DiagramViews.EntityPage result) {
		return ResponseEntity.ok(new DiagramEntityPage(result.items()
			.stream()
			.map((found) -> new DiagramEntity(found.id(), found.name(),
					new MetatypeSummary().id(found.metatype().id())
						.name(found.metatype().name())
						.abbreviation(found.metatype().abbreviation()),
					found.childCount(), found.parentEntityId()).imported(found.imported()))
			.toList(), new PageMeta(result.page(), result.pageSize(), Math.toIntExact(result.totalElements()),
					result.totalPages())));
	}

	@Override
	public ResponseEntity<DiagramEntityChildList> listDiagramEntityChildren(UUID id, Integer entityId) {
		DiagramViews.Children children = this.views.children(id, entityId);
		return ResponseEntity.ok(new DiagramEntityChildList(children.items()
			.stream()
			.map((child) -> new DiagramEntityChild(
					new DiagramShapeEntity(child.id(), child.name(), child.metatypeId(), child.childCount(),
							child.parentEntityId(), child.imported()),
					child.allowed(),
					(child.compositionConnection() == null) ? null
							: new DiagramChildConnection(new DiagramEdgeConnection(child.compositionConnection().id(),
									child.compositionConnection().name(), child.compositionConnection().metatypeId(),
									child.compositionConnection().imported()),
									child.compositionConnection().allowed())))
			.toList(), children.truncated()));
	}

	@Override
	public ResponseEntity<DiagramEntityDetails> getDiagramEntityDetails(UUID id, Integer entityId) {
		DiagramViews.Details details = this.views.details(principal(), id, entityId);
		return ResponseEntity.ok(new DiagramEntityDetails(details.id(), details.name(), details.description(),
				new MetatypeSummary().id(details.metatypeId())
					.name(details.metatypeName())
					.abbreviation(details.metatypeAbbreviation()),
				details.version(), EntityViewMapper.sourcePackage(details.sourcePackage()), details.nameWritable(),
				details.properties().stream().map(EntityViewMapper::value).toList(),
				details.fields()
					.stream()
					.map((field) -> new DiagramEntityField(field.propertyDefId(), field.readable(), field.writable()))
					.toList(),
				details.missingMandatory(), details.missingConnections()).assignments(assignments(details.assignments())));
	}

	@Override
	public ResponseEntity<DiagramEntityPage> searchDiagramReferenceTargets(UUID id, UUID propertyDefId, String part,
			UUID connectionMetatypeId, String q, Integer page, Integer pageSize) {
		return entityPage(this.views.referenceTargets(id, propertyDefId, part, connectionMetatypeId, q, page(page),
				size(pageSize)));
	}

	private static List<io.oea.app.entity.EntityInput.PropertyInput> properties(
			List<io.oea.api.generated.model.PropertyWriteValue> properties) {
		return (properties == null) ? List.of()
				: properties.stream()
					.map((property) -> new io.oea.app.entity.EntityInput.PropertyInput(property.getPropertyDefId(),
							property.getValue()))
					.toList();
	}

	private static ResponseEntity<DiagramView> view(DiagramViews.View view) {
		return ResponseEntity.ok().eTag(etag(view.diagram().version())).body(viewBody(view));
	}

	/** The view as the contract has it; shared with the portal (us-071-portal-entity-documentation). */
	public static DiagramView viewBody(DiagramViews.View view) {
		Diagram diagram = diagram(view.diagram());
		return (new DiagramView(view.notes()
						.stream()
						.map((note) -> new io.oea.api.generated.model.DiagramNote(note.id(), note.text(),
								io.oea.api.generated.model.DiagramNote.ColorEnum.fromValue(note.color()),
								note.hiddenInExport(), note.x(), note.y(), note.width(), note.height(), note.z(),
								note.linkedShapeIds(), new io.oea.api.generated.model.EntityHistoryActor(note.createdById(),
										note.createdByName()),
								note.createdAt().atOffset(java.time.ZoneOffset.UTC),
								new io.oea.api.generated.model.EntityHistoryActor(note.updatedById(), note.updatedByName()),
								note.updatedAt().atOffset(java.time.ZoneOffset.UTC)))
						.toList(), view.operationSeq(), diagram, ViewpointController.viewpoint(view.viewpoint()),
					view.shapes()
						.stream()
						.map((shape) -> new DiagramShape(shape.id(),
								new DiagramShapeEntity(shape.entityId(), shape.entityName(), shape.metatypeId(),
										shape.childCount(), shape.parentEntityId(), shape.imported()),
								shape.parentShapeId(), shape.x(), shape.y(), shape.width(), shape.height(),
								shape.collapsed(), shape.collection(), DiagramShapeOrientation.fromValue(shape.orientation()), shape.missingMandatory(), shape.conflict())
							.assignments(assignments(shape.assignments())))
						.toList(),
					view.edges()
						.stream()
						.map((edge) -> new DiagramEdge(edge.id(),
								new DiagramEdgeConnection(edge.connectionId(), edge.connectionName(),
										edge.metatypeId(), edge.imported()),
								edge.sourceShapeId(), edge.targetShapeId(),
								edge.points().stream().map((point) -> new DiagramPoint(point.x(), point.y())).toList(),
								DiagramEdgeRouting.fromValue(edge.routing()), edge.missingMandatory(), edge.conflict(), edge.nConnectionCount(),
								edge.nConnections()
									.stream()
									.map((count) -> new io.oea.api.generated.model.DiagramNConnectionCount(
											count.metatypeId(), count.metatypeName(), count.count()))
									.toList()))
						.toList(),
					view.hierarchyLines()
						.stream()
						.map((line) -> new DiagramHierarchyLine(line.id(), line.parentShapeId(), line.childShapeId()))
						.toList(),
					view.askNewParent(), view.conflictCount()));
	}

	private static io.oea.api.generated.model.DiagramAssignments assignments(DiagramViews.Assignments assignments) {
		if (assignments == null) {
			return null;
		}
		return new io.oea.api.generated.model.DiagramAssignments(assignmentItems(assignments.orgUnits()),
				assignmentItems(assignments.roles()), assignmentItems(assignments.persons()),
				assignmentItems(assignments.realizedBy()));
	}

	private static List<io.oea.api.generated.model.DiagramAssignment> assignmentItems(
			List<DiagramViews.Assignment> items) {
		return items.stream()
			.map((item) -> new io.oea.api.generated.model.DiagramAssignment(item.connectionId(),
					item.connectionVersion(), item.entityId(), item.name()))
			.toList();
	}

	private static PageMeta meta(Diagrams.Page result) {
		return new PageMeta(result.page(), result.pageSize(), Math.toIntExact(result.totalElements()),
				result.totalPages());
	}

	private static int page(Integer page) {
		return (page != null) ? page : 0;
	}

	private static int size(Integer pageSize) {
		return (pageSize != null) ? pageSize : 50;
	}

	private static ResponseEntity<Diagram> versioned(Diagram diagram) {
		return ResponseEntity.ok().eTag(etag(diagram.getVersion())).body(diagram);
	}

	private static Diagram diagram(Diagrams.Diagram row) {
		return new Diagram(row.id(), row.name(), row.description(),
				new DiagramViewpoint(row.viewpoint().id(), row.viewpoint().name(),
						ViewpointNotation.fromValue(row.viewpoint().notation())),
				row.version(), principalRef(row.createdBy()), row.createdAt().atOffset(ZoneOffset.UTC),
				row.updatedAt().atOffset(ZoneOffset.UTC));
	}

	private static DeletedDiagram deleted(Diagrams.Diagram row) {
		return new DeletedDiagram(row.id(), row.name(), row.description(),
				new DiagramViewpoint(row.viewpoint().id(), row.viewpoint().name(),
						ViewpointNotation.fromValue(row.viewpoint().notation())),
				row.version(), principalRef(row.createdBy()), row.createdAt().atOffset(ZoneOffset.UTC),
				row.updatedAt().atOffset(ZoneOffset.UTC), row.deletedAt().atOffset(ZoneOffset.UTC),
				principalRef(row.deletedBy()));
	}

	private static PrincipalRef principalRef(Diagrams.Actor actor) {
		return new PrincipalRef(actor.serviceAccount() ? PrincipalRef.PrincipalTypeEnum.SERVICE_ACCOUNT
				: PrincipalRef.PrincipalTypeEnum.PERSON, actor.name()).id(Math.toIntExact(actor.id()));
	}

	private static String etag(Integer version) {
		return "\"" + version + "\"";
	}


	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
