package io.oea.app.entity;

import io.oea.app.metamodel.MandatoryConnectionRules.Active;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.audit.AuditEvent;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityStore.StoredEntity;
import io.oea.core.entity.MetatypeRuleStore;
import io.oea.core.entity.TypedValue;
import io.oea.core.metamodel.BuiltInMetatypes;
import io.oea.core.metamodel.MetatypeStore;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The batch write of entities and connections (design D4; REQ-153, REQ-154, US-141 AC1, AC2;
 * design D3 of us-036-connection-metatypes): limits, strategies by {@code externalId}, duplicates
 * within the batch, and atomicity. Connections are written after the entities, so that their
 * endpoints may name entities of the same batch. With {@code atomic=false} every item runs in its
 * own transaction; with {@code atomic=true} all items are checked first and written in one
 * transaction, or none. A dry run writes the items in one transaction that is always rolled back
 * (us-141-batch-dry-run).
 */
@Service
public class EntityBatch {

	private final MetatypeRuleStore ruleStore;

	private final MetatypeStore metatypes;

	private final EntityStore store;

	private final EntityWriter writer;

	private final Clock clock;

	private final EntityBatchProperties properties;

	private final TransactionTemplate transaction;

	private final PropertyWriteAccess writeAccess;

	private final EntityBlocks blocks;

	private final EntityUndeletion undeletion;

	private final PermissionResolver permissions;

	private final ContinuumRules continuumRules;

	private final ImportedEntities imported;

	private final MandatoryConnections mandatory;

	public EntityBatch(MetatypeRuleStore ruleStore, MetatypeStore metatypes, EntityStore store, EntityWriter writer, Clock clock,
			EntityBatchProperties properties, PlatformTransactionManager transactionManager, PropertyWriteAccess writeAccess,
			EntityBlocks blocks, EntityUndeletion undeletion, PermissionResolver permissions,
			ContinuumRules continuumRules, ImportedEntities imported, MandatoryConnections mandatory) {
		this.mandatory = mandatory;
		this.imported = imported;
		this.continuumRules = continuumRules;
		this.undeletion = undeletion;
		this.permissions = permissions;
		this.blocks = blocks;
		this.writeAccess = writeAccess;
		this.ruleStore = ruleStore;
		this.metatypes = metatypes;
		this.store = store;
		this.writer = writer;
		this.clock = clock;
		this.properties = properties;
		this.transaction = new TransactionTemplate(transactionManager);
		this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public enum Strategy {

		UPSERT, CREATE_ONLY, SKIP_EXISTING

	}

	/** A batch request; with {@code dryRun} nothing is kept (US-141 AC3). */
	public record Request(List<EntityInput> entities, List<ConnectionInput> connections, boolean dryRun,
			Strategy strategy, boolean atomic, AuditEvent.Agent agent) {

		public Request {
			entities = (entities != null) ? List.copyOf(entities) : List.of();
			connections = (connections != null) ? List.copyOf(connections) : List.of();
		}

	}

	public enum ItemStatus {

		CREATED, UPDATED, UNCHANGED, SKIPPED, ERROR

	}

	/**
	 * The result of an item; {@code connection} marks an item of {@code connections}, {@code restored}
	 * an upsert that restored the deleted entity of its external ID first (#70).
	 */
	public record ItemResult(int index, ItemStatus status, Integer entityId, String externalId, List<Issue> errors,
			List<Issue> warnings, boolean connection, boolean restored) {

		public ItemResult(int index, ItemStatus status, Integer entityId, String externalId, List<Issue> errors,
				List<Issue> warnings) {
			this(index, status, entityId, externalId, errors, warnings, false, false);
		}

		public ItemResult(int index, ItemStatus status, Integer entityId, String externalId, List<Issue> errors,
				List<Issue> warnings, boolean connection) {
			this(index, status, entityId, externalId, errors, warnings, connection, false);
		}

		static ItemResult error(int index, String externalId, List<Issue> errors, List<Issue> warnings) {
			return new ItemResult(index, ItemStatus.ERROR, null, externalId, List.copyOf(errors),
					List.copyOf(warnings));
		}

		ItemResult asConnection() {
			// the connection metatype is named connectionMetatypeId in the contract
			List<Issue> renamed = this.errors.stream()
				.map((issue) -> "metatypeId".equals(issue.field())
						? new Issue("connectionMetatypeId", issue.code(), issue.message()) : issue)
				.toList();
			return new ItemResult(this.index, this.status, this.entityId, this.externalId, renamed, this.warnings,
					true, this.restored);
		}

		/** The result without the ID of an entity that a dry run created and rolled back. */
		ItemResult withoutIdOfCreated() {
			return (this.status != ItemStatus.CREATED) ? this : new ItemResult(this.index, this.status, null,
					this.externalId, this.errors, this.warnings, this.connection, this.restored);
		}

		ItemResult withRestored() {
			return new ItemResult(this.index, this.status, this.entityId, this.externalId, this.errors,
					this.warnings, this.connection, true);
		}

	}

	public record Result(UUID batchId, List<ItemResult> items) {

		public long count(ItemStatus status) {
			return this.items.stream().filter((item) -> item.status() == status).count();
		}

	}

	/** Runs the write of one item in its transaction. */
	private interface ItemTransaction {

		<T> T run(Supplier<T> work);

	}

	/** An item checked and locked, ready to be written; or its final result. */
	private record Prepared(int index, StoredEntity existing, Map<UUID, TypedValue> stored,
			EntityValidator.Checked checked, ItemResult result, boolean restored) {

		Prepared(int index, StoredEntity existing, Map<UUID, TypedValue> stored, EntityValidator.Checked checked,
				ItemResult result) {
			this(index, existing, stored, checked, result, false);
		}

	}

	/**
	 * Whether the writer may restore the deleted entity of an external ID ({@code entity:restore}),
	 * and what the restore needs: the principal and the batch ID for the audit (#70, design D4 of
	 * s17-entity-delete).
	 */
	private record Restoring(OeaPrincipal principal, boolean allowed, UUID batchId) {
	}

	private Restoring restoring(OeaPrincipal principal, EntityWriter.WriteContext context) {
		return new Restoring(principal, this.permissions.permissions(principal).contains("entity:restore"),
				context.batchId());
	}

	/**
	 * Writes the batch.
	 *
	 * @throws BatchRejectedException if the batch as a whole is not accepted (nothing written)
	 * @throws AtomicBatchFailedException if an atomic batch has a faulty item (nothing written)
	 */
	public Result write(OeaPrincipal principal, Request request) {
		if (request.entities().size() > this.properties.maxItems()
				|| request.connections().size() > this.properties.maxItems()) {
			throw new BatchRejectedException("batch-too-large", "A batch may contain at most "
					+ this.properties.maxItems() + " entities and " + this.properties.maxItems() + " connections.");
		}
		List<EntityInput> named = new ArrayList<>(request.entities());
		request.connections().forEach((connection) -> named.add(connection.entity()));
		PropertyAccess.Snapshot access = this.writeAccess.require(principal, named);
		Map<Integer, ItemResult> duplicates = duplicates(request.entities());
		Map<Integer, ItemResult> connectionDuplicates = duplicates(
				request.connections().stream().map(ConnectionInput::entity).toList());
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock)).forWriter(PropertyWriteAccess.writer(access));
		if (request.dryRun()) {
			EntityWriter.WriteContext dryRun = EntityWriter.WriteContext.ofDryRun(request.agent());
			return new Result(dryRun.batchId(),
					tryOut(principal, request, rules, duplicates, connectionDuplicates, dryRun));
		}
		EntityWriter.WriteContext context = new EntityWriter.WriteContext(UUID.randomUUID(), request.agent());
		List<ItemResult> results = request.atomic()
				? writeAtomically(principal, request, rules, duplicates, connectionDuplicates, context)
				: writeEach(principal, request, rules, duplicates, connectionDuplicates, context);
		return new Result(context.batchId(), results);
	}

	/**
	 * Creates new entities in the transaction of the caller (design D3 of us-074-diagram-canvas): the
	 * steps of an atomic batch create with one batch ID, so that version, history and the
	 * {@code entity.created} events are those of a batch. A mandatory property without value is a
	 * warning {@code MANDATORY_MISSING}, so the entity is created incomplete; every other rule
	 * applies as in the batch. All faulty inputs are collected before anything is written; a failure
	 * leaves nothing behind.
	 *
	 * @return one result per input, in order, each {@code CREATED} with the ID of the new entity
	 * @throws IllegalTransactionStateException without a surrounding transaction
	 * @throws AtomicBatchFailedException with the issues of all faulty inputs, paths {@code entities[i]...}
	 * @throws io.oea.app.security.PermissionDeniedException for a restricted property the principal may not write
	 */
	public Result createInTransaction(OeaPrincipal principal, List<EntityInput> inputs, AuditEvent.Agent agent) {
		return createInTransaction(principal, inputs, new EntityWriter.WriteContext(UUID.randomUUID(), agent), null);
	}

	/**
	 * As {@link #createInTransaction(OeaPrincipal, List, AuditEvent.Agent)} with the batch ID and agent of the caller's
	 * {@code context}, and, for a content package import, the {@code packageWrite} whose origin the created entities
	 * get (design D6 of us-112-continuum-content-import); {@code null} writes own entities.
	 */
	public Result createInTransaction(OeaPrincipal principal, List<EntityInput> inputs,
			EntityWriter.WriteContext context, PackageWrite packageWrite) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalTransactionStateException("The entities are created in the transaction of the caller.");
		}
		PropertyAccess.Snapshot access = this.writeAccess.require(principal, inputs);
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock))
			.forWriter(PropertyWriteAccess.writer(access));
		List<EntityValidator.Checked> checked = new ArrayList<>();
		List<Issue> errors = new ArrayList<>();
		for (int i = 0; i < inputs.size(); i++) {
			EntityInput input = inputs.get(i);
			List<Issue> issues = new ArrayList<>();
			if (BuiltInMetatypes.STRUCTURING_AID.equals(input.metatypeId())) {
				issues.add(new Issue("metatypeId", "METATYPE_NOT_ALLOWED",
						"Structuring aids are created with their own operation."));
				checked.add(null);
			}
			else {
				EntityValidator.Checked item = EntityValidator.check(input, rules, null, Map.of(), this.store::isActive,
						false, EntityValidator.Necessity.WARN);
				issues.addAll(item.errors());
				checked.add(item);
			}
			String path = "entities[" + i + "]";
			issues.forEach((issue) -> errors.add(issue.within(path)));
		}
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
		List<ItemResult> results = new ArrayList<>();
		for (int i = 0; i < inputs.size(); i++) {
			EntityWriter.Written written = this.writer.write(principal, checked.get(i), null, Map.of(), context);
			results.add(new ItemResult(i, ItemStatus.CREATED, written.entityId(), inputs.get(i).externalId(),
					List.of(), checked.get(i).warnings()));
		}
		markOrigin(results, packageWrite);
		return new Result(context.batchId(), results);
	}

	/**
	 * Creates new connections in the transaction of the caller (design D3 step 4 of
	 * us-074-diagram-connections): the connection steps of an atomic batch create with one batch ID,
	 * so that endpoint checks, the name "Source → Target" of a blank name, version, history and the
	 * {@code entity.created} events are those of a batch connection. A mandatory property without
	 * value is a warning {@code MANDATORY_MISSING}, so the connection is created incomplete. The
	 * endpoints are named by entity ID and must exist at this point. All faulty inputs are collected
	 * before anything is written.
	 *
	 * @return one result per input, in order, each {@code CREATED} with the ID of the new connection
	 * @throws IllegalTransactionStateException without a surrounding transaction
	 * @throws AtomicBatchFailedException with the issues of all faulty inputs, paths {@code connections[i]...}
	 * @throws io.oea.app.security.PermissionDeniedException for a restricted property the principal may not write
	 */
	public Result createConnectionsInTransaction(OeaPrincipal principal, List<ConnectionInput> inputs,
			AuditEvent.Agent agent) {
		return createConnectionsInTransaction(principal, inputs, new EntityWriter.WriteContext(UUID.randomUUID(), agent),
				null);
	}

	/**
	 * As {@link #createConnectionsInTransaction(OeaPrincipal, List, AuditEvent.Agent)} with the batch ID and agent of the
	 * caller's {@code context} and the {@code packageWrite} of a content package import (design D6 of
	 * us-112-continuum-content-import), whose origin the created connections get; {@code null} writes own connections.
	 */
	public Result createConnectionsInTransaction(OeaPrincipal principal, List<ConnectionInput> inputs,
			EntityWriter.WriteContext context, PackageWrite packageWrite) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalTransactionStateException("The connections are created in the transaction of the caller.");
		}
		if (inputs.isEmpty()) {
			return new Result(context.batchId(), List.of());
		}
		PropertyAccess.Snapshot access = this.writeAccess.require(principal,
				inputs.stream().map(ConnectionInput::entity).toList());
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock))
			.forWriter(PropertyWriteAccess.writer(access));
		List<PreparedConnection> prepared = new ArrayList<>();
		List<Issue> errors = new ArrayList<>();
		for (int i = 0; i < inputs.size(); i++) {
			PreparedConnection item = prepareConnection(i, inputs.get(i), Strategy.CREATE_ONLY, rules, Map.of(),
					EntityValidator.Necessity.WARN);
			prepared.add(item);
			if (item.result() != null && item.result().status() == ItemStatus.ERROR) {
				String path = "connections[" + i + "]";
				item.result().errors().forEach((error) -> errors.add(error.within(path)));
			}
		}
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
		List<ItemResult> results = new ArrayList<>();
		for (int i = 0; i < inputs.size(); i++) {
			if (i > 0) {
				// the earlier connections of this save are written now: a refinement may close a cycle with them
				int index = i;
				refinementViolation(rules, inputs.get(i).entity().metatypeId(), prepared.get(i).endpoints())
					.ifPresent((violation) -> {
						throw new AtomicBatchFailedException(List.of(new Issue("connections[" + index + "].targetId",
								violation.code(), violation.message())));
					});
			}
			results.add(writeConnection(principal, inputs.get(i), prepared.get(i), context));
		}
		markOrigin(results, packageWrite);
		return new Result(context.batchId(), results);
	}

	/** Sets or moves the origin of the written entities when the write is a content package import. */
	private void markOrigin(List<ItemResult> results, PackageWrite packageWrite) {
		if (packageWrite != null) {
			this.store.markOrigin(results.stream().map(ItemResult::entityId).toList(), packageWrite.origin());
		}
	}

	/** A connection of {@link #create}; {@code outgoing} when the new entity is its source. */
	public record EndConnection(UUID metatypeId, boolean outgoing, int entityId) {
	}

	/** The entity created by {@link #create}. */
	public record Created(int entityId, int version, List<Issue> warnings) {
	}

	/**
	 * Creates one entity and its connections to existing entities in a transaction of its own, with one batch ID (design
	 * D1 of us-069-capture-entity-in-catalog): the checks, rules and audit of an atomic batch. Mandatory values and
	 * connections are required. Nothing is written when a check fails.
	 *
	 * @throws AtomicBatchFailedException with the issues, paths {@code name}, {@code properties[i]...},
	 *     {@code connections} and {@code connections[i]...}
	 * @throws io.oea.app.security.PermissionDeniedException for a restricted property the principal may not write
	 */
	public Created create(OeaPrincipal principal, EntityInput input, List<EndConnection> connections,
			AuditEvent.Agent agent) {
		PropertyAccess.Snapshot access = this.writeAccess.require(principal, List.of(input));
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock))
			.forWriter(PropertyWriteAccess.writer(access));
		if (BuiltInMetatypes.STRUCTURING_AID.equals(input.metatypeId())) {
			throw new AtomicBatchFailedException(List.of(new Issue("metatypeId", "METATYPE_NOT_ALLOWED",
					"Structuring aids are created with their own operation.")));
		}
		EntityWriter.WriteContext context = new EntityWriter.WriteContext(UUID.randomUUID(), agent);
		return this.transaction.execute((status) -> {
			EntityValidator.Checked checked = EntityValidator.check(input, rules, null, Map.of(), this.store::isActive);
			if (!checked.valid()) {
				throw new AtomicBatchFailedException(checked.errors());
			}
			EntityWriter.Written written = this.writer.write(principal, checked, null, Map.of(), context);
			List<Issue> errors = new ArrayList<>();
			for (int i = 0; i < connections.size(); i++) {
				EndConnection connection = connections.get(i);
				int source = connection.outgoing() ? written.entityId() : connection.entityId();
				int target = connection.outgoing() ? connection.entityId() : written.entityId();
				ConnectionInput end = new ConnectionInput(new EntityInput(null, connection.metatypeId(), null, null, null,
						null, null, List.of()), source, null, target, null);
				PreparedConnection prepared = prepareConnection(i, end, Strategy.CREATE_ONLY, rules, Map.of());
				if (prepared.result() == null) {
					writeConnection(principal, end, prepared, context);
					continue;
				}
				String path = "connections[" + i + "]";
				String other = connection.outgoing() ? "targetId" : "sourceId";
				prepared.result().errors().forEach((issue) -> errors.add(new Issue(other.equals(issue.field())
						? "entityId" : issue.field().startsWith("properties") ? issue.field() : "connectionMetatypeId",
						issue.code(), issue.message()).within(path)));
			}
			if (!errors.isEmpty()) {
				throw new AtomicBatchFailedException(errors);
			}
			requireMandatoryConnections(Map.of(written.entityId(), "connections"));
			return new Created(written.entityId(), written.version(), checked.warnings());
		});
	}

	/** A connection of {@link #createWithConnections} from the new entity to the entity {@code targetId}. */
	public record NewConnection(UUID metatypeId, int targetId) {
	}

	/** The new entity and its connections, in the order of the request. */
	public record CreatedWithConnections(int entityId, int version, List<Integer> connectionIds) {
	}

	/**
	 * Creates one entity and the connections from it in the transaction of the caller, with one batch
	 * ID (design D9 of us-107-continuum-building-blocks): the checks, rules and audit of an atomic batch.
	 * A mandatory property without value is an error. The targets must be active; the connection
	 * metatype must allow the entity as source and the target as target, and the refinement rules of
	 * the continuum apply. Nothing is written when a check fails.
	 *
	 * @throws IllegalTransactionStateException without a surrounding transaction
	 * @throws AtomicBatchFailedException with the issues, paths {@code name}, {@code properties[i]...} and
	 *     {@code connections[i].targetId}
	 * @throws io.oea.app.security.PermissionDeniedException for a restricted property the principal may not write
	 */
	public CreatedWithConnections createWithConnections(OeaPrincipal principal, EntityInput input,
			List<NewConnection> connections, AuditEvent.Agent agent) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalTransactionStateException("The entity is created in the transaction of the caller.");
		}
		PropertyAccess.Snapshot access = this.writeAccess.require(principal, List.of(input));
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock))
			.forWriter(PropertyWriteAccess.writer(access));
		EntityWriter.WriteContext context = new EntityWriter.WriteContext(UUID.randomUUID(), agent);
		List<Issue> errors = new ArrayList<>();
		EntityValidator.Checked entity = EntityValidator.check(input, rules, null, Map.of(), this.store::isActive, false,
				EntityValidator.Necessity.ENFORCE);
		errors.addAll(entity.errors());
		List<EntityValidator.Checked> checkedConnections = new ArrayList<>();
		for (int i = 0; i < connections.size(); i++) {
			NewConnection connection = connections.get(i);
			String path = "connections[" + i + "]";
			MetatypeRules.Metatype metatype = rules.metatype(connection.metatypeId());
			EntityStore.Endpoint target = this.store.endpoint(connection.targetId()).filter((found) -> !found.deleted())
				.orElse(null);
			if (metatype == null || !metatype.connection()) {
				errors.add(new Issue(path + ".connectionMetatypeId", "METATYPE_NOT_CONNECTION",
						"The metatype is not a connection type."));
				checkedConnections.add(null);
				continue;
			}
			if (target == null) {
				errors.add(new Issue(path + ".targetId", "TARGET_NOT_FOUND", "No active entity is the target."));
				checkedConnections.add(null);
				continue;
			}
			if (!rules.allows(metatype, true, input.metatypeId())) {
				errors.add(new Issue(path + ".sourceId", "SOURCE_NOT_ALLOWED",
						"The connection type does not allow this source."));
			}
			if (!rules.allows(metatype, false, target.metatypeId())) {
				errors.add(new Issue(path + ".targetId", "TARGET_NOT_ALLOWED",
						"The connection type does not allow this target."));
			}
			String name = input.name() + " → " + target.name();
			EntityValidator.Checked checked = EntityValidator.check(
					new EntityInput((name.length() > EntityValidator.NAME_MAX_LENGTH)
							? name.substring(0, EntityValidator.NAME_MAX_LENGTH) : name, connection.metatypeId(), null,
							null, null, null, null, List.of()),
					rules, null, Map.of(), this.store::isActive, true, EntityValidator.Necessity.ENFORCE);
			checked.errors().forEach((issue) -> errors.add(issue.within(path)));
			checkedConnections.add(checked);
		}
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
		EntityWriter.Written written = this.writer.write(principal, entity, null, Map.of(), context);
		List<Integer> ids = new ArrayList<>();
		for (int i = 0; i < connections.size(); i++) {
			NewConnection connection = connections.get(i);
			int index = i;
			this.continuumRules.check(rules, connection.metatypeId(), written.entityId(), connection.targetId())
				.ifPresent((violation) -> {
					throw new AtomicBatchFailedException(List.of(new Issue("connections[" + index + "].targetId",
							violation.code(), violation.message())));
				});
			ids.add(this.writer.write(principal, checkedConnections.get(i), null, Map.of(), context,
					new EntityWriter.Endpoints(written.entityId(), connection.targetId())).entityId());
		}
		requireMandatoryConnections(Map.of(written.entityId(), "connections"));
		return new CreatedWithConnections(written.entityId(), written.version(), List.copyOf(ids));
	}

	/**
	 * A change of an existing entity with the version the client read (design D2 of
	 * us-074-diagram-entity-details). A {@code null} name, description or property list leaves the
	 * field unchanged; an empty property value removes the value.
	 */
	public record EntityUpdate(int entityId, int expectedVersion, String name, String description,
			List<EntityInput.PropertyInput> properties) {

		public EntityUpdate {
			properties = (properties != null) ? List.copyOf(properties) : List.of();
		}

	}

	/**
	 * Updates existing entities in the transaction of the caller, each with the version the client
	 * read (issue #69): the steps of an atomic batch update with one batch ID, so that version,
	 * history and the {@code entity.updated} events are those of a batch update. Mandatory
	 * properties are required, so an incomplete entity must be completed when it is changed. The
	 * order of the answers is: 403 for a restricted property, 422 for a deleted entity, 409 for a
	 * stale version, 409 for an open issue, 422 for the values. An update without an effective
	 * change leaves the entity as it is, its version is still checked. Nothing is written on a
	 * failure.
	 *
	 * @return one result per update, in order, each {@code UPDATED} or {@code UNCHANGED}
	 * @throws IllegalTransactionStateException without a surrounding transaction
	 * @throws io.oea.app.security.PermissionDeniedException for a restricted property the principal may not write
	 * @throws AtomicBatchFailedException with the issues of all faulty updates, paths {@code entityUpdates[i]...}
	 * @throws EntityVersionConflictException naming every entity with another version
	 * @throws EntityBlockedException for an entity with an open issue of a solution
	 */
	public Result updateInTransaction(OeaPrincipal principal, List<EntityUpdate> updates, AuditEvent.Agent agent) {
		return updateInTransaction(principal, updates, List.of(), agent);
	}

	/**
	 * As {@link #updateInTransaction(OeaPrincipal, List, AuditEvent.Agent)} for a content package import (design D4 and
	 * D6 of us-112-continuum-content-import): with the batch ID of the caller's {@code context}, the locked fields of an
	 * entity whose origin has the package ID of {@code packageWrite} may change (an entity of another package and an own
	 * entity answer {@code IMPORTED_READ_ONLY} as before), a mandatory property of the organization that has no value is
	 * a warning, and the origin of every updated entity, changed or not, moves to the version of the package.
	 */
	public Result updateInTransaction(OeaPrincipal principal, List<EntityUpdate> updates,
			EntityWriter.WriteContext context, PackageWrite packageWrite) {
		Result result = updateInTransaction(principal, updates, List.of(), context, packageWrite);
		markOrigin(result.items(), packageWrite);
		return result;
	}

	/**
	 * Requires the mandatory connections of entities changed in the transaction of the caller, after the connections of
	 * the same step are written (design D3 of us-189-mandatory-connections). {@link #updateInTransaction} leaves this to
	 * its caller, who knows when that is.
	 *
	 * @param fields the field of the request that names each entity
	 * @throws AtomicBatchFailedException with {@code MANDATORY_CONNECTION_MISSING} per missing connection
	 */
	public void requireMandatoryConnections(Map<Integer, String> fields) {
		List<Issue> missing = this.mandatory.issues(fields);
		if (!missing.isEmpty()) {
			throw new AtomicBatchFailedException(missing);
		}
	}

	/** The version of an entity whose parent a diagram save changes (design D3 of us-074-diagram-nesting). */
	public record ParentTouch(int entityId, int expectedVersion, Integer parentEntityId, boolean newParent) {

		/** A touch whose new parent is not known: it counts as a change of the parent. */
		public ParentTouch(int entityId, int expectedVersion) {
			this(entityId, expectedVersion, null, true);
		}

	}

	/**
	 * As {@link #updateInTransaction(OeaPrincipal, List, AuditEvent.Agent)}, and the entities whose
	 * parent the caller changes (a diagram save with {@code parentChanges}) are locked, checked for
	 * deletion, version and open issues together with the updated ones: the order of the answers
	 * stays, each stale entity is named once ({@code entityUpdates[i]} first, else
	 * {@code parentChanges[i]}), and the entities are locked in ascending ID order. The parents
	 * themselves are written by the caller.
	 */
	public Result updateInTransaction(OeaPrincipal principal, List<EntityUpdate> updates,
			List<ParentTouch> parentTouches, AuditEvent.Agent agent) {
		return updateInTransaction(principal, updates, parentTouches, Locks.NONE, agent);
	}

	/**
	 * Further rows a diagram save takes before its first audit event (design D10 of us-174-edit-in-properties-panel):
	 * the existing parents it sets ({@code parents}, locked for a change with the updated entities, in ascending ID
	 * order) and the automatic composition connections it removes with a parent change ({@code removedConnections},
	 * locked for a deletion). The save would otherwise take these locks after the {@code entity.updated} events, while a
	 * write of the same rows waits for the audit chain. No version, deletion or block is checked for them; the later
	 * locks of the same rows return at once.
	 */
	public record Locks(List<Integer> parents, List<Integer> removedConnections) {

		/** No further locks. */
		public static final Locks NONE = new Locks(List.of(), List.of());

		public Locks {
			parents = List.copyOf(parents);
			removedConnections = List.copyOf(removedConnections);
		}

		boolean isEmpty() {
			return this.parents.isEmpty() && this.removedConnections.isEmpty();
		}

	}

	/**
	 * As {@link #updateInTransaction(OeaPrincipal, List, List, AuditEvent.Agent)} with {@link Locks} taken together with
	 * the entities; it locks them also when there is nothing to update.
	 */
	public Result updateInTransaction(OeaPrincipal principal, List<EntityUpdate> updates,
			List<ParentTouch> parentTouches, Locks locks, AuditEvent.Agent agent) {
		return updateInTransaction(principal, updates, parentTouches, locks,
				new EntityWriter.WriteContext(UUID.randomUUID(), agent), null);
	}

	private Result updateInTransaction(OeaPrincipal principal, List<EntityUpdate> updates,
			List<ParentTouch> parentTouches, EntityWriter.WriteContext context, PackageWrite packageWrite) {
		return updateInTransaction(principal, updates, parentTouches, Locks.NONE, context, packageWrite);
	}

	private Result updateInTransaction(OeaPrincipal principal, List<EntityUpdate> updates,
			List<ParentTouch> parentTouches, Locks locks, EntityWriter.WriteContext context,
			PackageWrite packageWrite) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalTransactionStateException("The entities are updated in the transaction of the caller.");
		}
		if (updates.isEmpty() && parentTouches.isEmpty()) {
			if (!locks.isEmpty()) {
				lockBeforeWrite(List.of(), locks);
			}
			return new Result(context.batchId(), List.of());
		}
		PropertyAccess.Snapshot access = null;
		if (!updates.isEmpty()) {
			access = this.writeAccess.snapshot(principal);
			for (EntityUpdate update : updates) {
				this.writeAccess.require(access, update.properties(), update.entityId());
			}
		}
		// lock in ascending ID order, so that two saves cannot wait for each other
		Map<Integer, StoredEntity> locked = new HashMap<>();
		List<Integer> primary = java.util.stream.Stream
			.concat(updates.stream().map(EntityUpdate::entityId), parentTouches.stream().map(ParentTouch::entityId))
			.distinct()
			.toList();
		lockBeforeWrite(primary, locks).forEach((id, entity) -> {
			if (primary.contains(id) && !entity.deleted()) {
				locked.put(id, entity);
			}
		});
		List<Issue> errors = new ArrayList<>();
		for (int i = 0; i < updates.size(); i++) {
			if (!locked.containsKey(updates.get(i).entityId())) {
				errors.add(new Issue("entityUpdates[" + i + "].entityId", "ENTITY_NOT_FOUND",
						"The entity does not exist or is deleted."));
			}
		}
		for (int i = 0; i < parentTouches.size(); i++) {
			if (!locked.containsKey(parentTouches.get(i).entityId())) {
				errors.add(new Issue("parentChanges[" + i + "].entityId", "ENTITY_NOT_FOUND",
						"The entity does not exist or is deleted."));
			}
		}
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
		checkImported(access, updates, parentTouches, locked, packageWrite);
		List<EntityVersionConflictException.Conflict> conflicts = new ArrayList<>();
		Set<Integer> named = new HashSet<>();
		for (int i = 0; i < updates.size(); i++) {
			StoredEntity entity = locked.get(updates.get(i).entityId());
			if (entity.version() != updates.get(i).expectedVersion() && named.add(entity.id())) {
				conflicts.add(new EntityVersionConflictException.Conflict(i, entity.id(), entity.version()));
			}
		}
		for (int i = 0; i < parentTouches.size(); i++) {
			StoredEntity entity = locked.get(parentTouches.get(i).entityId());
			if (entity.version() != parentTouches.get(i).expectedVersion() && named.add(entity.id())) {
				conflicts.add(new EntityVersionConflictException.Conflict(i, entity.id(), entity.version(),
						"parentChanges[" + i + "]"));
			}
		}
		if (!conflicts.isEmpty()) {
			throw new EntityVersionConflictException(conflicts);
		}
		this.blocks.check(principal, locked.keySet());
		if (updates.isEmpty()) {
			return new Result(context.batchId(), List.of());
		}
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock))
			.forWriter(PropertyWriteAccess.writer(access));
		List<EntityValidator.Checked> checked = new ArrayList<>();
		List<Map<UUID, TypedValue>> stored = new ArrayList<>();
		Map<Integer, Map<UUID, TypedValue>> storedValues = this.store
			.valuesOf(updates.stream().map(EntityUpdate::entityId).distinct().toList());
		for (int i = 0; i < updates.size(); i++) {
			EntityUpdate update = updates.get(i);
			StoredEntity existing = locked.get(update.entityId());
			Map<UUID, TypedValue> values = storedValues.get(existing.id());
			stored.add(values);
			List<Issue> issues = new ArrayList<>();
			if (BuiltInMetatypes.STRUCTURING_AID.equals(existing.metatypeId())) {
				issues.add(new Issue("metatypeId", "METATYPE_NOT_ALLOWED",
						"Structuring aids are changed with their own operation."));
				checked.add(null);
			}
			else {
				EntityInput input = new EntityInput((update.name() != null) ? update.name() : existing.name(),
						existing.metatypeId(), null, update.description(), null, null, null, update.properties());
				MetatypeRules.Metatype current = rules.metatype(existing.metatypeId());
				EntityValidator.Checked item = EntityValidator.check(input, rules, existing, values,
						this.store::isActive, current != null && current.connection(),
						(packageWrite != null) ? EntityValidator.Necessity.WARN : EntityValidator.Necessity.ENFORCE);
				issues.addAll(item.errors());
				checked.add(item);
			}
			String path = "entityUpdates[" + i + "]";
			issues.forEach((issue) -> errors.add(issue.within(path)));
		}
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
		List<ItemResult> results = new ArrayList<>();
		List<EntityWriter.Written> writes = writeUpdates(principal, updates, locked, checked, stored, context);
		for (int i = 0; i < updates.size(); i++) {
			EntityWriter.Written written = writes.get(i);
			results.add(new ItemResult(i,
					(written.status() == EntityWriter.Status.UPDATED) ? ItemStatus.UPDATED : ItemStatus.UNCHANGED,
					written.entityId(), null, List.of(), checked.get(i).warnings()));
		}
		return new Result(context.batchId(), results);
	}

	/**
	 * Takes the locks of a write before its first audit event: the entities and the existing parents together for a
	 * change in ascending ID order, then the connections a parent change removes for a deletion.
	 *
	 * @return the locked entities by ID, the parents included
	 */
	private Map<Integer, StoredEntity> lockBeforeWrite(List<Integer> entityIds, Locks locks) {
		Map<Integer, StoredEntity> found = this.store.lockById(java.util.stream.Stream
			.concat(entityIds.stream(), locks.parents().stream())
			.distinct()
			.toList());
		this.store.lockAllForDeletion(locks.removedConnections());
		return found;
	}

	/**
	 * Writes the updates; the entities that appear once go as one batch, an entity named twice is written in turn after
	 * them (the second write reads the stored values of the first).
	 */
	private List<EntityWriter.Written> writeUpdates(OeaPrincipal principal, List<EntityUpdate> updates,
			Map<Integer, StoredEntity> locked, List<EntityValidator.Checked> checked, List<Map<UUID, TypedValue>> stored,
			EntityWriter.WriteContext context) {
		Set<Integer> seen = new HashSet<>();
		boolean distinct = updates.stream().allMatch((update) -> seen.add(update.entityId()));
		List<EntityWriter.Written> writes = new ArrayList<>();
		if (distinct && context.restore() == null) {
			List<EntityWriter.UpdateItem> items = new ArrayList<>();
			for (int i = 0; i < updates.size(); i++) {
				items.add(new EntityWriter.UpdateItem(checked.get(i), locked.get(updates.get(i).entityId()), stored.get(i)));
			}
			return this.writer.writeAll(principal, items, context);
		}
		for (int i = 0; i < updates.size(); i++) {
			writes.add(this.writer.write(principal, checked.get(i), locked.get(updates.get(i).entityId()), stored.get(i),
					context));
		}
		return writes;
	}

	/**
	 * Rejects an update that changes a locked field of an imported entity or connection, and a parent
	 * change of an imported entity (design D5 of us-108-sbb-governance-protection): 422 naming
	 * {@code entityUpdates[i]} or {@code parentChanges[i]}, before the answers for stale versions and open
	 * issues. An update of organization-own values only, and an unchanged parent, pass.
	 */
	private void checkImported(PropertyAccess.Snapshot access, List<EntityUpdate> updates,
			List<ParentTouch> parentTouches, Map<Integer, StoredEntity> locked, PackageWrite packageWrite) {
		Map<Integer, EntityStore.Origin> origins = new HashMap<>(this.imported.origins(locked.keySet()));
		// a content package import changes the content of its own package
		origins.values().removeIf((origin) -> PackageWrite.owns(packageWrite, origin));
		if (origins.isEmpty()) {
			return;
		}
		List<Issue> errors = new ArrayList<>();
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock))
			.forWriter(PropertyWriteAccess.writer(access));
		for (int i = 0; i < updates.size(); i++) {
			EntityUpdate update = updates.get(i);
			StoredEntity existing = locked.get(update.entityId());
			EntityStore.Origin origin = origins.get(existing.id());
			if (origin == null || BuiltInMetatypes.STRUCTURING_AID.equals(existing.metatypeId())) {
				continue;
			}
			EntityInput input = new EntityInput((update.name() != null) ? update.name() : existing.name(),
					existing.metatypeId(), null, update.description(), null, null, null, update.properties());
			MetatypeRules.Metatype current = rules.metatype(existing.metatypeId());
			Map<UUID, TypedValue> values = this.store.values(existing.id());
			EntityValidator.Checked checked = EntityValidator.check(input, rules, existing, values,
					this.store::isActive, current != null && current.connection(), EntityValidator.Necessity.ENFORCE);
			if (checked.fields() == null) {
				continue;
			}
			List<ImportedEntities.Locked> lockedFields = this.imported.lockedChanges(existing, checked, values, rules);
			if (!lockedFields.isEmpty()) {
				errors.add(new Issue("entityUpdates[" + i + "].entityId", ImportedReadOnlyException.CODE,
						this.imported.message(existing.id(), origin, lockedFields)));
			}
		}
		for (int i = 0; i < parentTouches.size(); i++) {
			ParentTouch touch = parentTouches.get(i);
			StoredEntity existing = locked.get(touch.entityId());
			EntityStore.Origin origin = origins.get(existing.id());
			if (origin != null && (touch.newParent()
					|| !java.util.Objects.equals(existing.parentEntityId(), touch.parentEntityId()))) {
				errors.add(new Issue("parentChanges[" + i + "].entityId", ImportedReadOnlyException.CODE,
						this.imported.message(existing.id(), origin, List.of())));
			}
		}
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
	}

	/**
	 * Writes every item as {@link #writeEach} in one transaction and rolls it back, so that the answer
	 * follows from the same checks and the same state as the real write, connections to new entities and
	 * refinement cycles within the batch included (us-141-batch-dry-run D1). A savepoint per item keeps the
	 * transaction usable when another request takes an external ID at the same time. The IDs of entities
	 * that would be created are left out: they do not exist after the rollback.
	 */
	private List<ItemResult> tryOut(OeaPrincipal principal, Request request, MetatypeRules rules,
			Map<Integer, ItemResult> duplicates, Map<Integer, ItemResult> connectionDuplicates,
			EntityWriter.WriteContext context) {
		return this.transaction.execute((status) -> {
			status.setRollbackOnly();
			return writeEach(principal, request, rules, duplicates, connectionDuplicates, context,
					new ItemTransaction() {

						@Override
						public <T> T run(Supplier<T> work) {
							return EntityBatch.this.store.inSavepoint(work);
						}

					}).stream().map(ItemResult::withoutIdOfCreated).toList();
		});
	}

	private List<ItemResult> writeEach(OeaPrincipal principal, Request request, MetatypeRules rules,
			Map<Integer, ItemResult> duplicates, Map<Integer, ItemResult> connectionDuplicates,
			EntityWriter.WriteContext context) {
		return writeEach(principal, request, rules, duplicates, connectionDuplicates, context,
				new ItemTransaction() {

					@Override
					public <T> T run(Supplier<T> work) {
						return EntityBatch.this.transaction.execute((status) -> work.get());
					}

				});
	}

	/** Writes the items in turn, each through {@code unit}, which decides about its transaction. */
	private List<ItemResult> writeEach(OeaPrincipal principal, Request request, MetatypeRules rules,
			Map<Integer, ItemResult> duplicates, Map<Integer, ItemResult> connectionDuplicates,
			EntityWriter.WriteContext context, ItemTransaction unit) {
		Items items = new Items(principal, request, rules, context, restoring(principal, context));
		List<Active> mandatoryRules = this.mandatory.rules();
		ItemResult[] entities = new ItemResult[request.entities().size()];
		ItemResult[] connections = new ItemResult[request.connections().size()];
		// entities whose mandatory connection can only come from this batch, with the connections in question
		Map<Integer, Set<Integer>> aside = new java.util.TreeMap<>();
		for (int i = 0; i < entities.length; i++) {
			if (duplicates.containsKey(i)) {
				entities[i] = duplicates.get(i);
				continue;
			}
			EntityInput input = request.entities().get(i);
			List<Active> needed = mandatoryRules.stream().filter((rule) -> rule.appliesTo(input.metatypeId())).toList();
			try {
				entities[i] = entity(items, i, unit, needed);
			}
			catch (MissingConnections ex) {
				Set<Integer> candidates = candidates(request, input.externalId(), ex.entityId, needed);
				candidates.removeAll(connectionDuplicates.keySet());
				if (candidates.isEmpty()) {
					entities[i] = ItemResult.error(i, input.externalId(), ex.issues.get(0), List.of());
				}
				else {
					aside.put(i, candidates);
				}
			}
		}
		if (!aside.isEmpty()) {
			writeTogether(items, unit, mandatoryRules, aside, entities, connections);
		}
		for (int i = 0; i < connections.length; i++) {
			if (connections[i] == null) {
				connections[i] = connectionDuplicates.containsKey(i) ? connectionDuplicates.get(i).asConnection()
						: connection(items, i, unit);
			}
		}
		List<ItemResult> results = new ArrayList<>(List.of(entities));
		results.addAll(List.of(connections));
		return results;
	}

	/** What the items of a batch without {@code atomic} share. */
	private record Items(OeaPrincipal principal, Request request, MetatypeRules rules,
			EntityWriter.WriteContext context, Restoring restoring) {
	}

	/** Ends the unit of an item or a group whose entities lack a mandatory connection, so that nothing of it stays. */
	private static final class MissingConnections extends RuntimeException {

		/** The entity of a single item that exists already, or {@code null}. */
		private final Integer entityId;

		/** The issues by the index of the item; of a single item at 0. */
		private final Map<Integer, List<Issue>> issues;

		MissingConnections(Integer entityId, Map<Integer, List<Issue>> issues) {
			super(null, null, false, false);
			this.entityId = entityId;
			this.issues = issues;
		}

	}

	/**
	 * Writes the entity of one item in its unit.
	 *
	 * @param needed the rules of its metatype; the ones that the entity does not meet end the unit
	 * @throws MissingConnections after the unit was rolled back
	 */
	private ItemResult entity(Items items, int index, ItemTransaction unit, List<Active> needed) {
		EntityInput input = items.request().entities().get(index);
		try {
			return unit.run(() -> {
				Prepared prepared = prepare(index, input, items.request().strategy(), items.rules(), items.restoring());
				if (prepared.result() != null) {
					return prepared.result();
				}
				Integer id = (prepared.existing() != null) ? prepared.existing().id() : null;
				List<Issue> missing = (id == null) ? needed.stream().map(MandatoryConnections::issue).toList()
						: this.mandatory.gaps(needed, List.of(id), List.of())
							.stream()
							.map((gap) -> gap.issue("connections"))
							.toList();
				if (!missing.isEmpty()) {
					throw new MissingConnections(id, Map.of(0, missing));
				}
				return write(items.principal(), input, prepared, items.context());
			});
		}
		catch (DuplicateKeyException ex) {
			return ItemResult.error(index, input.externalId(), List.of(concurrentWrite()), List.of());
		}
	}

	private ItemResult connection(Items items, int index, ItemTransaction unit) {
		ConnectionInput input = items.request().connections().get(index);
		try {
			return unit.run(() -> {
				PreparedConnection prepared = prepareConnection(index, input, items.request().strategy(), items.rules(),
						Map.of(), EntityValidator.Necessity.ENFORCE, items.restoring());
				return (prepared.result() != null) ? prepared.result()
						: writeConnection(items.principal(), input, prepared, items.context());
			});
		}
		catch (DuplicateKeyException ex) {
			return ItemResult.error(index, input.entity().externalId(), List.of(concurrentWrite()), List.of())
				.asConnection();
		}
	}

	/** The connections of the batch that could fulfil a rule for the entity: type and own end fit. */
	private static Set<Integer> candidates(Request request, String externalId, Integer entityId, List<Active> needed) {
		Set<Integer> found = new java.util.TreeSet<>();
		for (int i = 0; i < request.connections().size(); i++) {
			ConnectionInput connection = request.connections().get(i);
			for (Active rule : needed) {
				boolean outgoing = rule.search().outgoing();
				Integer id = outgoing ? connection.sourceId() : connection.targetId();
				String external = outgoing ? connection.sourceExternalId() : connection.targetExternalId();
				if (rule.search().connectionTypes().contains(connection.entity().metatypeId())
						&& ((id != null && id.equals(entityId)) || (externalId != null && externalId.equals(external)))) {
					found.add(i);
				}
			}
		}
		return found;
	}

	/**
	 * Writes the entities put aside and their possible connections in one unit, so that an entity without its mandatory
	 * connection never stays (design D4 of us-189-mandatory-connections). Each item runs behind a savepoint. The entities
	 * that still lack a connection become errors and the group is written again without them.
	 */
	private void writeTogether(Items items, ItemTransaction unit, List<Active> mandatoryRules,
			Map<Integer, Set<Integer>> aside, ItemResult[] entities, ItemResult[] connections) {
		ItemTransaction savepoint = new ItemTransaction() {

			@Override
			public <T> T run(Supplier<T> work) {
				return EntityBatch.this.store.inSavepoint(work);
			}

		};
		Set<Integer> together = new java.util.TreeSet<>();
		aside.values().forEach(together::addAll);
		Map<Integer, List<Issue>> failed = new HashMap<>();
		boolean complete = false;
		while (!complete) {
			try {
				unit.run(() -> {
					lockTogether(items.request(), aside.keySet(), together);
					aside.keySet().stream().filter((i) -> !failed.containsKey(i))
						.forEach((i) -> entities[i] = entity(items, i, savepoint, List.of()));
					together.forEach((i) -> connections[i] = connection(items, i, savepoint));
					Map<Integer, List<Issue>> missing = missing(mandatoryRules, aside.keySet(), failed.keySet(), entities);
					if (!missing.isEmpty()) {
						throw new MissingConnections(null, missing);
					}
					return null;
				});
				complete = true;
			}
			catch (MissingConnections ex) {
				failed.putAll(ex.issues);
			}
		}
		failed.forEach((i, issues) -> entities[i] = ItemResult.error(i, items.request().entities().get(i).externalId(),
				issues, List.of()));
	}

	/** Locks the existing entities and connections in one order before the first audit event of the group. */
	private void lockTogether(Request request, Set<Integer> entities, Set<Integer> connections) {
		java.util.stream.Stream
			.concat(entities.stream().map((i) -> request.entities().get(i).externalId()),
					connections.stream().map((i) -> request.connections().get(i).entity().externalId()))
			.filter(java.util.Objects::nonNull)
			.distinct()
			.sorted()
			.forEach(this.store::lockByExternalId);
	}

	/**
	 * The entities of the group that lack a connection, and those that lack one once the new ones among them are gone,
	 * and so on: a chain of entities that need each other fails in one round.
	 */
	private Map<Integer, List<Issue>> missing(List<Active> mandatoryRules, Set<Integer> aside, Set<Integer> failed,
			ItemResult[] entities) {
		Map<Integer, Integer> written = new HashMap<>();
		for (int i : aside) {
			if (!failed.contains(i) && entities[i].status() != ItemStatus.ERROR
					&& entities[i].status() != ItemStatus.SKIPPED) {
				written.put(entities[i].entityId(), i);
			}
		}
		Map<Integer, List<Issue>> missing = new HashMap<>();
		Set<Integer> gone = new HashSet<>();
		boolean grown = true;
		while (grown) {
			grown = false;
			for (MandatoryConnections.Gap gap : this.mandatory.gaps(mandatoryRules, written.keySet(), gone)) {
				int index = written.get(gap.entityId());
				if (!missing.containsKey(index)) {
					grown = true;
				}
				missing.computeIfAbsent(index, (key) -> new ArrayList<>()).add(gap.issue("connections"));
			}
			missing.keySet()
				.stream()
				.filter((i) -> entities[i].status() == ItemStatus.CREATED)
				.forEach((i) -> gone.add(entities[i].entityId()));
			written.values().removeAll(missing.keySet());
		}
		return missing;
	}

	/**
	 * Creates one connection in its own transaction (createConnection, us-036-connection-metatypes
	 * D3); an existing external ID is an error as with {@code create-only}.
	 */
	public ItemResult createConnection(OeaPrincipal principal, ConnectionInput input, AuditEvent.Agent agent) {
		PropertyAccess.Snapshot access = this.writeAccess.require(principal, List.of(input.entity()));
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock)).forWriter(PropertyWriteAccess.writer(access));
		EntityWriter.WriteContext context = new EntityWriter.WriteContext(UUID.randomUUID(), agent);
		try {
			return this.transaction.execute((status) -> {
				PreparedConnection prepared = prepareConnection(0, input, Strategy.CREATE_ONLY, rules, Map.of());
				return (prepared.result() != null) ? prepared.result()
						: writeConnection(principal, input, prepared, context);
			});
		}
		catch (DuplicateKeyException ex) {
			return ItemResult.error(0, input.entity().externalId(), List.of(concurrentWrite()), List.of())
				.asConnection();
		}
	}

	private List<ItemResult> writeAtomically(OeaPrincipal principal, Request request, MetatypeRules rules,
			Map<Integer, ItemResult> duplicates, Map<Integer, ItemResult> connectionDuplicates,
			EntityWriter.WriteContext context) {
		Restoring restoring = restoring(principal, context);
		return this.transaction.execute((status) -> {
			List<Prepared> prepared = new ArrayList<>();
			Set<Integer> restoredConnections = new HashSet<>();
			List<Issue> errors = new ArrayList<>();
			for (int i = 0; i < request.entities().size(); i++) {
				Prepared item = duplicates.containsKey(i) ? new Prepared(i, null, Map.of(), null, duplicates.get(i))
						: prepare(i, request.entities().get(i), request.strategy(), rules, restoring);
				prepared.add(item);
				if (item.result() != null && item.result().status() == ItemStatus.ERROR) {
					String path = "entities[" + i + "]";
					item.result().errors().forEach((error) -> errors.add(error.within(path)));
				}
			}
			// connections may name the entities of this batch that are about to be created
			Map<String, Pending> pending = new HashMap<>();
			for (Prepared item : prepared) {
				if (item.result() == null && item.existing() == null && item.checked().fields().externalId() != null) {
					pending.put(item.checked().fields().externalId(),
							new Pending(item.checked().fields().metatypeId(), item.checked().fields().name()));
				}
			}
			for (int i = 0; i < request.connections().size(); i++) {
				ConnectionInput connection = request.connections().get(i);
				PreparedConnection checked = connectionDuplicates.containsKey(i) ? null
						: prepareConnection(i, connection, request.strategy(), rules, pending,
								EntityValidator.Necessity.ENFORCE, restoring);
				if (checked != null && checked.prepared() != null && checked.prepared().restored()) {
					restoredConnections.add(i);
				}
				ItemResult result = (checked == null) ? connectionDuplicates.get(i) : checked.result();
				if (checked != null && result == null && checked.prepared().existing() == null
						&& connection.entity().externalId() != null) {
					// a later connection may start or end at this one (T-relationship, ADR-010)
					EntityStore.Fields fields = checked.prepared().checked().fields();
					pending.put(fields.externalId(), new Pending(fields.metatypeId(), fields.name()));
				}
				if (result != null && result.status() == ItemStatus.ERROR) {
					String path = "connections[" + i + "]";
					result.asConnection().errors().forEach((error) -> errors.add(error.within(path)));
				}
			}
			if (!errors.isEmpty()) {
				throw new AtomicBatchFailedException(errors);
			}
			List<ItemResult> results = new ArrayList<>();
			for (Prepared item : prepared) {
				EntityInput input = request.entities().get(item.index());
				try {
					results.add((item.result() != null) ? item.result() : write(principal, input, item, context));
				}
				catch (DuplicateKeyException ex) {
					throw new AtomicBatchFailedException(
							List.of(concurrentWrite().within("entities[" + item.index() + "]")));
				}
			}
			for (int i = 0; i < request.connections().size(); i++) {
				ConnectionInput input = request.connections().get(i);
				PreparedConnection item = prepareConnection(i, input, request.strategy(), rules, Map.of());
				if (item.result() != null && item.result().status() == ItemStatus.ERROR) {
					String path = "connections[" + i + "]";
					throw new AtomicBatchFailedException(
							item.result().errors().stream().map((error) -> error.within(path)).toList());
				}
				try {
					ItemResult written = (item.result() != null) ? item.result()
							: writeConnection(principal, input, item, context);
					results.add(restoredConnections.contains(i) ? written.withRestored() : written);
				}
				catch (DuplicateKeyException ex) {
					throw new AtomicBatchFailedException(List.of(concurrentWrite().within("connections[" + i + "]")));
				}
			}
			Map<Integer, String> changed = new HashMap<>();
			for (int i = 0; i < prepared.size(); i++) {
				if (results.get(i).status() != ItemStatus.SKIPPED) {
					changed.put(results.get(i).entityId(), "entities[" + i + "].connections");
				}
			}
			requireMandatoryConnections(changed);
			return results;
		});
	}

	private Prepared prepare(int index, EntityInput input, Strategy strategy, MetatypeRules rules,
			Restoring restoring) {
		if (BuiltInMetatypes.STRUCTURING_AID.equals(input.metatypeId())) {
			// structuring aids are written by their own operation only (US-136)
			return finished(index, ItemResult.error(index, input.externalId(), List.of(new Issue("metatypeId",
					"METATYPE_NOT_ALLOWED", "Structuring aids are created with their own operation.")), List.of()));
		}
		StoredEntity existing = (input.externalId() != null)
				? this.store.lockByExternalId(input.externalId()).orElse(null) : null;
		Map<UUID, TypedValue> stored = Map.of();
		boolean restore = false;
		if (existing != null) {
			if (existing.deleted()) {
				if (!mayRestore(strategy, restoring)) {
					return finished(index, ItemResult.error(index, input.externalId(), List.of(new Issue("externalId",
							"EXTERNAL_ID_DELETED", "The external ID belongs to a deleted entity.")), List.of()));
				}
				restore = true;
			}
			if (strategy == Strategy.CREATE_ONLY) {
				return finished(index, ItemResult.error(index, input.externalId(), List.of(new Issue("externalId",
						"EXTERNAL_ID_EXISTS", "An entity with this external ID exists.")), List.of()));
			}
			if (strategy == Strategy.SKIP_EXISTING) {
				return finished(index, new ItemResult(index, ItemStatus.SKIPPED, existing.id(), input.externalId(),
						List.of(), List.of()));
			}
			EntityStore.Origin origin = this.imported.origins(List.of(existing.id())).get(existing.id());
			if (origin != null) {
				// an imported entity is neither undeleted nor changed in a locked field; checked before the open issues
				List<ImportedEntities.Locked> lockedFields = restore ? List.of()
						: lockedOf(input, rules, existing);
				if (restore || !lockedFields.isEmpty()) {
					return finished(index, ItemResult.error(index, input.externalId(), List.of(new Issue(
							"externalId", ImportedReadOnlyException.CODE,
							this.imported.message(existing.id(), origin, lockedFields))), List.of()));
				}
			}
			if (!this.blocks.blocked(List.of(existing.id())).isEmpty()) {
				// written only by resolving its open issues (US-153 AC1; design D3 of us-153-open-issues)
				return finished(index, ItemResult.error(index, input.externalId(), List.of(new Issue("externalId",
						"OPEN_ISSUES", "The entity has open issues of a solution; resolve them first.")), List.of()));
			}
			stored = this.store.values(existing.id());
		}
		EntityValidator.Checked checked = EntityValidator.check(input, rules, existing, stored, this.store::isActive);
		if (!checked.valid()) {
			return finished(index, ItemResult.error(index, input.externalId(), checked.errors(), checked.warnings()));
		}
		if (restore) {
			// the item is valid: restore the deleted entity with its cascade, then update it (#70)
			try {
				this.undeletion.restore(restoring.principal(), existing.id(), restoring.batchId());
			}
			catch (ImportedReadOnlyException ex) {
				return finished(index, ItemResult.error(index, input.externalId(), List.of(new Issue("externalId",
						ImportedReadOnlyException.CODE, ex.getMessage())), List.of()));
			}
			existing = this.store.find(existing.id()).orElseThrow();
			stored = this.store.values(existing.id());
		}
		return new Prepared(index, existing, stored, checked, null, restore);
	}

	/** The locked fields an upsert of an imported entity would change; empty when its input is not valid (the item then fails on that). */
	private List<ImportedEntities.Locked> lockedOf(EntityInput input, MetatypeRules rules, StoredEntity existing) {
		Map<UUID, TypedValue> values = this.store.values(existing.id());
		EntityValidator.Checked checked = EntityValidator.check(input, rules, existing, values, this.store::isActive);
		return (checked.fields() == null) ? List.of() : this.imported.lockedChanges(existing, checked, values, rules);
	}

	/** Only an {@code upsert} of a writer with {@code entity:restore} restores the entity of a deleted external ID. */
	private static boolean mayRestore(Strategy strategy, Restoring restoring) {
		return strategy == Strategy.UPSERT && restoring != null && restoring.allowed();
	}

	private ItemResult write(OeaPrincipal principal, EntityInput input, Prepared prepared,
			EntityWriter.WriteContext context) {
		EntityWriter.Written written = this.writer.write(principal, prepared.checked(), prepared.existing(),
				prepared.stored(), context);
		ItemStatus status = switch (written.status()) {
			case CREATED -> ItemStatus.CREATED;
			case UPDATED -> ItemStatus.UPDATED;
			case UNCHANGED -> ItemStatus.UNCHANGED;
		};
		return new ItemResult(prepared.index(), status, written.entityId(), input.externalId(), List.of(),
				prepared.checked().warnings(), false, prepared.restored());
	}

	/** A metatype as named in answers: ID, name and abbreviation. */
	public record MetatypeName(UUID id, String name, String abbreviation) {
	}

	/** An endpoint of a written connection. */
	public record ConnectionEnd(int id, String name, MetatypeName metatype) {
	}

	/** A written connection with its endpoints (answer of createConnection). */
	public record Connection(int id, String name, MetatypeName metatype, String externalId, int version,
			ConnectionEnd source, ConnectionEnd target) {
	}

	/** The connection with this ID and its endpoints, or empty. */
	public java.util.Optional<Connection> connection(int id) {
		return this.store.connection(id).map((row) -> new Connection(row.id(), row.name(), metatypeName(row.metatypeId()),
				row.externalId(), row.version(), end(row.source()), end(row.target())));
	}

	private ConnectionEnd end(EntityStore.Endpoint endpoint) {
		return new ConnectionEnd(endpoint.id(), endpoint.name(), metatypeName(endpoint.metatypeId()));
	}

	private MetatypeName metatypeName(UUID id) {
		MetatypeStore.NameRow row = this.metatypes.nameAndAbbreviation(id);
		return new MetatypeName(id, row.name(), row.abbreviation());
	}

	/** An entity of an atomic batch that is valid and not yet written: a possible endpoint. */
	private record Pending(UUID metatypeId, String name) {
	}

	/** An endpoint as found: an existing entity, or a pending one without ID. */
	private record Resolved(Integer id, UUID metatypeId, String name) {
	}

	/** A connection checked and locked, with its endpoints; or its final result. */
	private record PreparedConnection(Prepared prepared, EntityWriter.Endpoints endpoints, ItemResult result) {
	}

	/** Checks a connection: strategy, endpoints, the connection metatype and its properties. */
	private PreparedConnection prepareConnection(int index, ConnectionInput input, Strategy strategy,
			MetatypeRules rules, Map<String, Pending> pending) {
		return prepareConnection(index, input, strategy, rules, pending, EntityValidator.Necessity.ENFORCE, null);
	}

	private PreparedConnection prepareConnection(int index, ConnectionInput input, Strategy strategy,
			MetatypeRules rules, Map<String, Pending> pending, EntityValidator.Necessity necessity) {
		return prepareConnection(index, input, strategy, rules, pending, necessity, null);
	}

	private PreparedConnection prepareConnection(int index, ConnectionInput input, Strategy strategy,
			MetatypeRules rules, Map<String, Pending> pending, EntityValidator.Necessity necessity,
			Restoring restoring) {
		String externalId = input.entity().externalId();
		StoredEntity existing = (externalId != null) ? this.store.lockByExternalId(externalId).orElse(null) : null;
		Map<UUID, TypedValue> stored = Map.of();
		boolean restore = false;
		if (existing != null) {
			if (existing.deleted()) {
				if (!mayRestore(strategy, restoring)) {
					return connectionResult(ItemResult.error(index, externalId, List.of(new Issue("externalId",
							"EXTERNAL_ID_DELETED", "The external ID belongs to a deleted entity.")), List.of()));
				}
				restore = true;
			}
			if (strategy == Strategy.CREATE_ONLY) {
				return connectionResult(ItemResult.error(index, externalId, List.of(new Issue("externalId",
						"EXTERNAL_ID_EXISTS", "An entity with this external ID exists.")), List.of()));
			}
			if (strategy == Strategy.SKIP_EXISTING) {
				return connectionResult(new ItemResult(index, ItemStatus.SKIPPED, existing.id(), externalId, List.of(),
						List.of()));
			}
			EntityStore.Origin origin = this.imported.origins(List.of(existing.id())).get(existing.id());
			if (restore && origin != null) {
				return connectionResult(ItemResult.error(index, externalId, List.of(new Issue("externalId",
						ImportedReadOnlyException.CODE, this.imported.message(existing.id(), origin, List.of()))),
						List.of()));
			}
			stored = this.store.values(existing.id());
		}
		List<Issue> errors = new ArrayList<>();
		Resolved source = resolve("source", input.sourceId(), input.sourceExternalId(), pending, errors);
		Resolved target = resolve("target", input.targetId(), input.targetExternalId(), pending, errors);
		MetatypeRules.Metatype metatype = rules.metatype(input.entity().metatypeId());
		if (metatype != null && metatype.connection()) {
			if (source != null && !rules.allows(metatype, true, source.metatypeId())) {
				errors.add(new Issue(endpointField("source", input.sourceId()), "SOURCE_NOT_ALLOWED",
						"The connection type does not allow this source."));
			}
			if (target != null && !rules.allows(metatype, false, target.metatypeId())) {
				errors.add(new Issue(endpointField("target", input.targetId()), "TARGET_NOT_ALLOWED",
						"The connection type does not allow this target."));
			}
			// a connection at a connection that itself connects connections would be depth two (ADR-010, US-064 AC4)
			if (existing == null && source != null && source.id() != null && this.store.connectsConnection(source.id())) {
				errors.add(new Issue(endpointField("source", input.sourceId()), "CONNECTION_DEPTH_EXCEEDED",
						"The source is a connection at a connection; connections of connections go one level deep."));
			}
			if (existing == null && target != null && target.id() != null && this.store.connectsConnection(target.id())) {
				errors.add(new Issue(endpointField("target", input.targetId()), "CONNECTION_DEPTH_EXCEEDED",
						"The target is a connection at a connection; connections of connections go one level deep."));
			}
		}
		if (existing != null && source != null && target != null) {
			int[] endpoints = this.store.connectionEndpoints(existing.id()).orElse(null);
			if (endpoints == null || !Integer.valueOf(endpoints[0]).equals(source.id())
					|| !Integer.valueOf(endpoints[1]).equals(target.id())) {
				errors.add(new Issue("source", "ENDPOINT_CHANGE_NOT_SUPPORTED",
						"The source and target of an existing connection cannot change."));
			}
		}
		if (errors.isEmpty() && metatype != null && metatype.connection() && source != null && target != null
				&& source.id() != null && target.id() != null && (existing == null || restore)) {
			// the refinement rules of the continuum (us-107-continuum-building-blocks D4)
			this.continuumRules.check(rules, metatype.id(), source.id(), target.id())
				.ifPresent((violation) -> errors.add(new Issue(endpointField("target", input.targetId()),
						violation.code(), violation.message())));
		}
		EntityInput entity = input.entity();
		if (entity.name() == null || entity.name().isBlank()) {
			// a connection without a name is named after its endpoints (us-036-connection-metatypes D4)
			String name = (existing != null) ? existing.name()
					: (source != null && target != null) ? source.name() + " → " + target.name() : "connection";
			entity = new EntityInput(name.length() > EntityValidator.NAME_MAX_LENGTH
					? name.substring(0, EntityValidator.NAME_MAX_LENGTH) : name, entity.metatypeId(),
					entity.externalId(), entity.description(), entity.logical(), entity.lifecycle(), entity.parentId(),
					entity.properties());
		}
		EntityValidator.Checked checked = EntityValidator.check(entity, rules, existing, stored, this.store::isActive,
				true, necessity);
		errors.addAll(checked.errors());
		if (existing != null && !restore && checked.fields() != null) {
			EntityStore.Origin origin = this.imported.origins(List.of(existing.id())).get(existing.id());
			List<ImportedEntities.Locked> lockedFields = (origin == null) ? List.of()
					: this.imported.lockedChanges(existing, checked, stored, rules);
			if (!lockedFields.isEmpty()) {
				// the protection comes first: an imported connection is not changed in a locked field
				return connectionResult(ItemResult.error(index, externalId, List.of(new Issue("externalId",
						ImportedReadOnlyException.CODE, this.imported.message(existing.id(), origin, lockedFields))),
						List.of()));
			}
		}
		if (!errors.isEmpty()) {
			return connectionResult(ItemResult.error(index, externalId, errors, checked.warnings()));
		}
		EntityWriter.Endpoints endpoints = (source.id() != null && target.id() != null)
				? new EntityWriter.Endpoints(source.id(), target.id()) : null;
		if (restore) {
			// the endpoints are active and unchanged: restore the deleted connection, then update it (#70)
			try {
				this.undeletion.restore(restoring.principal(), existing.id(), restoring.batchId());
			}
			catch (ConnectionNotRestorableException ex) {
				return connectionResult(ItemResult.error(index, externalId, List.of(new Issue("externalId",
						"EXTERNAL_ID_DELETED", "The external ID belongs to a deleted entity.")), List.of()));
			}
			catch (ImportedReadOnlyException ex) {
				return connectionResult(ItemResult.error(index, externalId, List.of(new Issue("externalId",
						ImportedReadOnlyException.CODE, ex.getMessage())), List.of()));
			}
			existing = this.store.find(existing.id()).orElseThrow();
		}
		return new PreparedConnection(new Prepared(index, existing, stored, checked, null, restore), endpoints, null);
	}

	private java.util.Optional<ContinuumRules.Violation> refinementViolation(MetatypeRules rules, UUID metatypeId,
			EntityWriter.Endpoints endpoints) {
		return (endpoints == null) ? java.util.Optional.empty()
				: this.continuumRules.check(rules, metatypeId, endpoints.sourceId(), endpoints.targetId());
	}

	/** Finds an endpoint by ID or external ID, also among the pending entities of an atomic batch. */
	private Resolved resolve(String role, Integer id, String externalId, Map<String, Pending> pending,
			List<Issue> errors) {
		String code = role.toUpperCase(java.util.Locale.ROOT);
		boolean byExternalId = externalId != null && !externalId.isBlank();
		if (id == null && !byExternalId) {
			errors.add(new Issue(role, code + "_REQUIRED", "The connection needs a " + role + "."));
			return null;
		}
		if (id != null && byExternalId) {
			errors.add(new Issue(role, code + "_AMBIGUOUS",
					"Name the " + role + " either by ID or by external ID, not both."));
			return null;
		}
		java.util.Optional<EntityStore.Endpoint> found = (id != null) ? this.store.endpoint(id)
				: this.store.endpointByExternalId(externalId);
		if (found.isPresent() && !found.get().deleted()) {
			return new Resolved(found.get().id(), found.get().metatypeId(), found.get().name());
		}
		if (found.isEmpty() && byExternalId && pending.containsKey(externalId)) {
			Pending entity = pending.get(externalId);
			return new Resolved(null, entity.metatypeId(), entity.name());
		}
		errors.add(new Issue(endpointField(role, id), code + "_NOT_FOUND", "No active entity is the " + role + "."));
		return null;
	}

	private static String endpointField(String role, Integer id) {
		return (id != null) ? role + "Id" : role + "ExternalId";
	}

	private static PreparedConnection connectionResult(ItemResult result) {
		return new PreparedConnection(null, null, result.asConnection());
	}

	private ItemResult writeConnection(OeaPrincipal principal, ConnectionInput input, PreparedConnection prepared,
			EntityWriter.WriteContext context) {
		EntityWriter.Written written = this.writer.write(principal, prepared.prepared().checked(),
				prepared.prepared().existing(), prepared.prepared().stored(), context, prepared.endpoints());
		ItemStatus status = switch (written.status()) {
			case CREATED -> ItemStatus.CREATED;
			case UPDATED -> ItemStatus.UPDATED;
			case UNCHANGED -> ItemStatus.UNCHANGED;
		};
		return new ItemResult(prepared.prepared().index(), status, written.entityId(), input.entity().externalId(),
				List.of(), prepared.prepared().checked().warnings(), true, prepared.prepared().restored());
	}

	/** Later occurrences of an external ID within the batch (design D4). */
	private static Map<Integer, ItemResult> duplicates(List<EntityInput> entities) {
		Map<String, Integer> first = new HashMap<>();
		Map<Integer, ItemResult> duplicates = new HashMap<>();
		for (int i = 0; i < entities.size(); i++) {
			String externalId = entities.get(i).externalId();
			if (externalId != null && first.putIfAbsent(externalId, i) != null) {
				duplicates.put(i, ItemResult.error(i, externalId, List.of(new Issue("externalId",
						"DUPLICATE_EXTERNAL_ID", "The external ID occurs earlier in the batch (item "
								+ first.get(externalId) + ").")),
						List.of()));
			}
		}
		return duplicates;
	}

	private static Prepared finished(int index, ItemResult result) {
		return new Prepared(index, null, Map.of(), null, result);
	}

	private static Issue concurrentWrite() {
		return new Issue("externalId", "CONCURRENT_WRITE",
				"Another request created an entity with this external ID at the same time; retry the item.");
	}

}
