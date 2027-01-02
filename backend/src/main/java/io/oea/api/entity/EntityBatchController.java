package io.oea.api.entity;

import io.oea.api.IfMatch;
import io.oea.api.BatchValidationErrors;
import io.oea.api.ContractViolationResponse;
import io.oea.api.generated.EntitiesWriteApi;
import io.oea.api.generated.model.BatchWriteItemResult;
import io.oea.api.generated.model.BatchWriteRequest;
import io.oea.api.generated.model.BatchWriteResponse;
import io.oea.api.generated.model.BatchWriteResponseSummary;
import io.oea.api.generated.model.ConnectionDetail;
import io.oea.api.generated.model.ConnectionEndpoint;
import io.oea.api.generated.model.ConnectionWrite;
import io.oea.api.generated.model.DeletedEntity;
import io.oea.api.generated.model.DeletedEntityPage;
import io.oea.api.generated.model.DeletedEntityRef;
import io.oea.api.generated.model.EntityCreate;
import io.oea.api.generated.model.EntityCreateConnection;
import io.oea.api.generated.model.EntityCreated;
import io.oea.api.generated.model.EntityDeletionPreview;
import io.oea.api.generated.model.EntityDeletionResult;
import io.oea.api.generated.model.EntityDeletionSolution;
import io.oea.api.generated.model.EntityDeletionTarget;
import io.oea.api.generated.model.EntityNotRestored;
import io.oea.api.generated.model.EntityUndeleteResult;
import io.oea.api.generated.model.EntityParentResult;
import io.oea.api.generated.model.EntityParentResultComposition;
import io.oea.api.generated.model.EntityParentUpdate;
import io.oea.api.generated.model.EntityPatch;
import io.oea.api.generated.model.EntityPatchResult;
import io.oea.api.generated.model.EntityWrite;
import io.oea.api.generated.model.StructuringAid;
import io.oea.api.generated.model.StructuringAidCreate;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.PrincipalRef;
import io.oea.app.entity.ConnectionInput;
import io.oea.app.entity.ConnectionRejectedException;
import io.oea.app.entity.EntityBatch;
import io.oea.app.deletion.DeletedEntities;
import io.oea.app.deletion.EntityDeletions;
import io.oea.app.entity.EntityInput;
import io.oea.app.entity.EntityPatches;
import io.oea.app.entity.EntityUndeletion;
import io.oea.app.entity.Issue;
import io.oea.app.hierarchy.EntityHierarchy;
import io.oea.app.metamodel.PropertyVisibility;
import io.oea.app.security.OeaPrincipal;
import io.oea.audit.AuditEvent;
import io.oea.config.security.ConditionsEnforcedByHandler;
import io.oea.config.security.OeaAuthentication;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/** The batch write of entities (US-141 AC1, design D4 of us-141-entity-batch-upsert). */
@RestController
public class EntityBatchController implements EntitiesWriteApi {

	/** Path of the batch write. */
	public static final String BATCH_PATH = "/api/v1/entities/batch";

	private static final int AGENT_FIELD_MAX_LENGTH = 100;

	private final EntityBatch batch;

	private final PropertyVisibility visibility;

	private final EntityHierarchy hierarchy;

	private final EntityDeletions deletions;

	private final DeletedEntities deletedEntities;

	private final EntityPatches patches;

	public EntityBatchController(EntityBatch batch, PropertyVisibility visibility, EntityHierarchy hierarchy,
			EntityDeletions deletions, DeletedEntities deletedEntities, EntityPatches patches) {
		this.patches = patches;
		this.deletedEntities = deletedEntities;
		this.batch = batch;
		this.visibility = visibility;
		this.hierarchy = hierarchy;
		this.deletions = deletions;
	}

	/** Creates one entity with its connections (US-069, design D1 of us-069-capture-entity-in-catalog). */
	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.BATCH_ERRORS, status = 422,
			title = "Entity not created", detail = "The request does not meet the contract; nothing was written.")
	@ConditionsEnforcedByHandler(value = "PropertyVisibility.requireScopeAssignment: a connection of a scoping type "
			+ "needs visibility-scope:assign; checked before anything is written", probeRole = "integration-writer",
			probeBody = """
					{"metatypeId": "00000000-0000-4000-8000-0000000c0de2", "name": "Probe", "connections": [
					 {"connectionMetatypeId": "00000000-0000-4000-8000-0000000c0de1", "direction": "outgoing",
					  "entityId": 1}]}""")
	public ResponseEntity<EntityCreated> createEntity(EntityCreate request, String xAgentId, String xAgentRun) {
		List<EntityCreateConnection> connections = (request.getConnections() != null) ? request.getConnections()
				: List.of();
		this.visibility.requireScopeAssignment(principal(),
				connections.stream().map(EntityCreateConnection::getConnectionMetatypeId).toList());
		List<EntityInput.PropertyInput> properties = (request.getProperties() != null) ? request.getProperties()
			.stream()
			.map((property) -> new EntityInput.PropertyInput(property.getPropertyDefId(), property.getValue()))
			.toList() : List.of();
		EntityBatch.Created created = this.batch.create(principal(),
				new EntityInput(request.getName(), request.getMetatypeId(), null, request.getDescription(), null, null,
						null, properties),
				connections.stream()
					.map((connection) -> new EntityBatch.EndConnection(connection.getConnectionMetatypeId(),
							connection.getDirection() == EntityCreateConnection.DirectionEnum.OUTGOING,
							connection.getEntityId()))
					.toList(),
				new AuditEvent.Agent(informational(xAgentId), informational(xAgentRun)));
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(new EntityCreated(created.entityId(), created.version(),
					created.warnings().stream().map(BatchValidationErrors::validationError).toList()));
	}

	/** Changes the sent fields of one entity (US-174, design D1 of us-174-edit-in-properties-panel). */
	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.BATCH_ERRORS, status = 422,
			title = "Entity not changed", detail = "The request does not meet the contract; nothing was changed.")
	public ResponseEntity<EntityPatchResult> patchEntity(Integer id, String ifMatch, EntityPatch request,
			String xAgentId, String xAgentRun) {
		long expected = IfMatch.expectedVersion(ifMatch);
		List<EntityInput.PropertyInput> properties = (request.getProperties() != null) ? request.getProperties()
			.stream()
			.map((property) -> new EntityInput.PropertyInput(property.getPropertyDefId(), property.getValue()))
			.toList() : List.of();
		EntityPatches.Result result = this.patches.patch(principal(), id,
				new EntityPatches.Patch(request.getName(), request.getDescription(), properties), expected,
				new AuditEvent.Agent(informational(xAgentId), informational(xAgentRun)));
		return ResponseEntity.ok()
			.eTag(IfMatch.etag(result.version()))
			.body(new EntityPatchResult(result.id(), result.version(), result.changed(),
					result.warnings().stream().map(BatchValidationErrors::validationError).toList()));
	}

	/** The deleted entities, newest deletion first (REQ-159, design D1 of s17-deleted-entities). */
	@Override
	public ResponseEntity<DeletedEntityPage> listDeletedEntities(String q, UUID metatypeId, Integer page,
			Integer pageSize, String cursor) {
		DeletedEntities.Page result = this.deletedEntities.list(new DeletedEntities.Query(q, metatypeId,
				(page != null) ? page : 0, (pageSize != null) ? pageSize : 50, cursor));
		return ResponseEntity.ok(new DeletedEntityPage(result.items().stream().map(EntityBatchController::deleted).toList(),
				new PageMeta(result.page(), result.pageSize(), Math.toIntExact(result.totalElements()),
						result.totalPages()),
				result.nextCursor()));
	}

	private static DeletedEntity deleted(DeletedEntities.Entry entry) {
		DeletedEntity item = new DeletedEntity(entry.id(), entry.name(),
				new MetatypeSummary().id(entry.metatypeId()).name(entry.metatypeName())
					.abbreviation(entry.metatypeAbbreviation()),
				entry.connection(), entry.version(), entry.deletedAt().atOffset(ZoneOffset.UTC), ref(entry.deletedWith()));
		if (entry.source() != null) {
			item.source(ref(entry.source()));
		}
		if (entry.target() != null) {
			item.target(ref(entry.target()));
		}
		if (entry.deletedBy() != null) {
			item.deletedBy(new PrincipalRef(entry.deletedBy().serviceAccount()
					? PrincipalRef.PrincipalTypeEnum.SERVICE_ACCOUNT : PrincipalRef.PrincipalTypeEnum.PERSON,
					entry.deletedBy().name()).id(Math.toIntExact(entry.deletedBy().id())));
		}
		return item;
	}

	private static DeletedEntityRef ref(DeletedEntities.Ref ref) {
		return (ref != null) ? new DeletedEntityRef(ref.id(), ref.name()) : null;
	}

	/** What deleting an entity would do (REQ-146, design D2 of s17-entity-delete). */
	@Override
	public ResponseEntity<EntityDeletionPreview> previewEntityDeletion(Integer id) {
		EntityDeletions.Preview preview = this.deletions.preview(principal(), id);
		return ResponseEntity.ok(new EntityDeletionPreview()
			.entity(new EntityDeletionTarget().id(preview.entityId()).name(preview.name()).version(preview.version()))
			.childCount(preview.childCount())
			.connectionCount(preview.connectionCount())
			.solutions(preview.solutions()
				.stream()
				.map((solution) -> new EntityDeletionSolution().id(solution.id())
					.name(solution.name())
					.deltaCount(solution.deltaCount()))
				.toList()));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "PropertyVisibility.requireScopeAssignment in EntityDeletions.delete: a "
			+ "connection of a scoping type in the deleted set needs visibility-scope:assign; checked before the "
			+ "open-issue block and before anything is written", probeRole = "enterprise-architect",
			probePath = "/api/v1/entities/2000000001", probeBody = "{}")
	public ResponseEntity<EntityDeletionResult> deleteEntity(Integer id, String ifMatch) {
		return ResponseEntity.ok(new EntityDeletionResult()
			.deleted(this.deletions.delete(principal(), id, IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "PropertyVisibility.requireScopeAssignment in EntityUndeletion.restore: a "
			+ "connection of a scoping type in the restored set needs visibility-scope:assign; checked before "
			+ "anything is written", probeRole = "enterprise-architect",
			probePath = "/api/v1/entities/2000000002/undelete", probeBody = "{}")
	public ResponseEntity<EntityUndeleteResult> restoreDeletedEntity(Integer id, String ifMatch) {
		EntityUndeletion.Result result = this.deletions.undelete(principal(), id,
				IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.ok(new EntityUndeleteResult().restored(result.restored())
			.movedToTopLevel(result.movedToTopLevel())
			.notRestored(result.notRestored()
				.stream()
				.map((entry) -> new EntityNotRestored().entityId(entry.entityId())
					.reason(EntityNotRestored.ReasonEnum.fromValue(entry.reason())))
				.toList()));
	}

	/** The parent of an element entity (US-135, design D2 and D3 of us-135-component-hierarchy). */
	@Override
	public ResponseEntity<EntityParentResult> setEntityParent(Integer id, String ifMatch,
			EntityParentUpdate request) {
		EntityHierarchy.ParentResult result = this.hierarchy.setParent(principal(), id, request.getParentEntityId(),
				IfMatch.expectedVersion(ifMatch));
		EntityHierarchy.Composition composition = result.composition();
		return ResponseEntity.ok(new EntityParentResult(result.entityId(), result.version(), result.parentEntityId(),
				new EntityParentResultComposition(composition.created(), composition.connectionId(),
						EntityParentResultComposition.ReasonEnum.fromValue(composition.reason())),
				result.removedConnectionId()));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid structuring aid",
			detail = "Some fields do not meet the contract.")
	public ResponseEntity<StructuringAid> createStructuringAid(StructuringAidCreate request) {
		EntityHierarchy.StructuringAid aid = this.hierarchy.createStructuringAid(principal(), request.getName(),
				request.getDescription(), request.getParentEntityId());
		return ResponseEntity.created(java.net.URI.create("/api/v1/structuring-aids/" + aid.id()))
			.body(new StructuringAid(aid.id(), aid.name(), aid.description(), aid.parentEntityId(), aid.version()));
	}

	@Override
	public ResponseEntity<Void> deleteStructuringAid(Integer id, String ifMatch) {
		this.hierarchy.deleteStructuringAid(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.BATCH_ERRORS, status = 422,
			title = "Batch rejected", detail = "The batch does not meet the contract; no item was processed.")
	@ConditionsEnforcedByHandler(value = "PropertyVisibility.requireScopeAssignment: a connection of a scoping type "
			+ "needs visibility-scope:assign; the whole batch is rejected", probeRole = "integration-writer",
			probeBody = """
					{"connections": [{"connectionMetatypeId": "00000000-0000-4000-8000-0000000c0de1",
					 "sourceId": 1, "targetId": 2}]}""")
	public ResponseEntity<BatchWriteResponse> batchWriteEntities(BatchWriteRequest request, Boolean dryRun,
			String xAgentId, String xAgentRun) {
		EntityBatch.Strategy strategy = switch (request.getStrategy()) {
			case UPSERT -> EntityBatch.Strategy.UPSERT;
			case CREATE_ONLY -> EntityBatch.Strategy.CREATE_ONLY;
			case SKIP_EXISTING -> EntityBatch.Strategy.SKIP_EXISTING;
		};
		boolean atomic = Boolean.TRUE.equals(request.getAtomic());
		if (request.getConnections() != null) {
			this.visibility.requireScopeAssignment(principal(),
					request.getConnections().stream().map(ConnectionWrite::getConnectionMetatypeId).toList());
		}
		List<EntityInput> entities = (request.getEntities() != null)
				? request.getEntities().stream().map(EntityBatchController::input).toList() : List.of();
		List<ConnectionInput> connections = (request.getConnections() != null)
				? request.getConnections().stream().map(EntityBatchController::connection).toList() : List.of();
		EntityBatch.Result result = this.batch.write(principal(), new EntityBatch.Request(entities, connections,
				Boolean.TRUE.equals(dryRun), strategy, atomic,
				new AuditEvent.Agent(informational(xAgentId), informational(xAgentRun))));
		BatchWriteResponseSummary summary = new BatchWriteResponseSummary()
			.created((int) result.count(EntityBatch.ItemStatus.CREATED))
			.updated((int) result.count(EntityBatch.ItemStatus.UPDATED))
			.unchanged((int) result.count(EntityBatch.ItemStatus.UNCHANGED))
			.skipped((int) result.count(EntityBatch.ItemStatus.SKIPPED))
			.errors((int) result.count(EntityBatch.ItemStatus.ERROR));
		return ResponseEntity.ok(new BatchWriteResponse(request.getStrategy().getValue(), atomic, Boolean.TRUE.equals(dryRun),
				result.count(EntityBatch.ItemStatus.ERROR) == 0, summary,
				result.items().stream().map(EntityBatchController::item).toList()));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.BATCH_ERRORS, status = 422,
			title = "Connection rejected", detail = "The connection does not meet the contract; nothing was written.")
	@ConditionsEnforcedByHandler(value = "PropertyVisibility.requireScopeAssignment: a connection of a scoping type "
			+ "needs visibility-scope:assign", probeRole = "integration-writer", probeBody = """
					{"connectionMetatypeId": "00000000-0000-4000-8000-0000000c0de1", "sourceId": 1, "targetId": 2}""")
	public ResponseEntity<ConnectionDetail> createConnection(ConnectionWrite request) {
		this.visibility.requireScopeAssignment(principal(), List.of(request.getConnectionMetatypeId()));
		EntityBatch.ItemResult result = this.batch.createConnection(principal(), connection(request),
				new AuditEvent.Agent(null, null));
		if (result.status() == EntityBatch.ItemStatus.ERROR) {
			throw new ConnectionRejectedException(result.errors());
		}
		EntityBatch.Connection connection = this.batch.connection(result.entityId()).orElseThrow();
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(new ConnectionDetail(connection.id(), connection.name(), summary(connection.metatype()),
					connection.version(), endpoint(connection.source()), endpoint(connection.target()))
				.externalId(connection.externalId()));
	}

	private static ConnectionEndpoint endpoint(EntityBatch.ConnectionEnd end) {
		return new ConnectionEndpoint(end.id(), end.name(), summary(end.metatype()));
	}

	private static MetatypeSummary summary(EntityBatch.MetatypeName metatype) {
		return new MetatypeSummary(metatype.id(), metatype.name(),
				(metatype.abbreviation() != null) ? metatype.abbreviation() : "");
	}

	private static ConnectionInput connection(ConnectionWrite connection) {
		List<EntityInput.PropertyInput> properties = (connection.getProperties() != null) ? connection.getProperties()
			.stream()
			.map((property) -> new EntityInput.PropertyInput(property.getPropertyDefId(), property.getValue()))
			.toList() : List.of();
		return new ConnectionInput(new EntityInput(connection.getName(), connection.getConnectionMetatypeId(),
				connection.getExternalId(), connection.getDescription(), null, null, null, properties),
				connection.getSourceId(), connection.getSourceExternalId(), connection.getTargetId(),
				connection.getTargetExternalId());
	}

	private static EntityInput input(EntityWrite entity) {
		List<EntityInput.PropertyInput> properties = (entity.getProperties() != null) ? entity.getProperties()
			.stream()
			.map((property) -> new EntityInput.PropertyInput(property.getPropertyDefId(), property.getValue()))
			.toList() : List.of();
		return new EntityInput(entity.getName(), entity.getMetatypeId(), entity.getExternalId(),
				entity.getDescription(), entity.getIsLogical(), entity.getLifecycle(), entity.getParentId(),
				properties);
	}

	private static BatchWriteItemResult item(EntityBatch.ItemResult item) {
		BatchWriteItemResult result = new BatchWriteItemResult(item.index(),
				BatchWriteItemResult.StatusEnum.fromValue(item.status().name().toLowerCase(Locale.ROOT)))
			.itemType(item.connection() ? BatchWriteItemResult.ItemTypeEnum.CONNECTION
					: BatchWriteItemResult.ItemTypeEnum.ENTITY)
			.id(item.entityId())
			.externalId(item.externalId())
			.restored(item.restored())
			.errors(item.errors().stream().map(BatchValidationErrors::validationError).toList())
			.warnings(item.warnings().stream().map(BatchValidationErrors::validationError).toList());
		if (!item.errors().isEmpty()) {
			result.error(item.errors().stream().map(Issue::message).collect(Collectors.joining(" ")));
		}
		return result;
	}

	/**
	 * ADR-033 §7: agent headers are informational only; control characters are removed and the
	 * value is limited to 100 characters.
	 */
	public static String informational(String header) {
		if (header == null) {
			return null;
		}
		String cleaned = header.replaceAll("\\p{Cntrl}", "").strip();
		if (cleaned.isEmpty()) {
			return null;
		}
		return (cleaned.length() > AGENT_FIELD_MAX_LENGTH) ? cleaned.substring(0, AGENT_FIELD_MAX_LENGTH) : cleaned;
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
