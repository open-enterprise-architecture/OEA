package io.oea.app.diagram.collaboration;

import io.oea.app.deletion.EntityDeletions;
import io.oea.app.diagram.Diagrams;
import io.oea.app.diagram.collaboration.DiagramComparisons.AttrDiff;
import io.oea.app.diagram.collaboration.DiagramComparisons.LayoutDiff;
import io.oea.app.diagram.collaboration.DiagramState.Element;
import io.oea.app.diagram.collaboration.DiagramState.EntityElement;
import io.oea.app.entity.EntityBlocks;
import io.oea.app.entity.ImportedEntities;
import io.oea.app.metamodel.HistoryVisibility;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.metamodel.PropertyVisibility;
import io.oea.app.metamodel.Viewpoints;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.diagram.DiagramRestoreStore;
import io.oea.core.entity.EntityStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The restore of a state of a diagram (design D4, D5 of us-166-diagram-checkpoints): the planner computes from the
 * reconstruction the operations that turn the current state into the state, with what is skipped and why; the preview shows the
 * plan and changes nothing; the restore plans again under the sequencer and the row lock, compares the digest with the one of the
 * preview and applies the plan as operations of the person through the operation path.
 */
@Service
public class DiagramRestores {

	/** The most operation log rows of a restore. */
	public static final int MAX_ROWS = 5000;

	private static final Pattern VALUE = Pattern.compile("value:([0-9a-fA-F-]{36})");

	private final Diagrams diagrams;

	private final DiagramStates states;

	private final DiagramComparisons comparisons;

	private final DiagramOperations operations;

	private final DiagramSequencer sequencer;

	private final PermissionResolver permissions;

	private final PropertyAccess access;

	private final PropertyVisibility visibility;

	private final HistoryVisibility historyVisibility;

	private final ImportedEntities imported;

	private final EntityBlocks blocks;

	private final EntityStore entityStore;

	private final EntityDeletions deletions;

	private final Viewpoints viewpoints;

	private final DiagramRestoreStore store;

	private final PresenceRegistry registry;

	private final CommentThreads threads;

	private final AuditWriter audit;

	private final Clock clock;

	private final TransactionTemplate transaction;

	public DiagramRestores(Diagrams diagrams, DiagramStates states, DiagramComparisons comparisons, DiagramOperations operations,
			DiagramSequencer sequencer, PermissionResolver permissions, PropertyAccess access, PropertyVisibility visibility,
			HistoryVisibility historyVisibility, ImportedEntities imported, EntityBlocks blocks, EntityStore entityStore,
			EntityDeletions deletions, Viewpoints viewpoints, DiagramRestoreStore store, PresenceRegistry registry,
			CommentThreads threads, AuditWriter audit, Clock clock, PlatformTransactionManager transactions) {
		this.diagrams = diagrams;
		this.states = states;
		this.comparisons = comparisons;
		this.operations = operations;
		this.sequencer = sequencer;
		this.permissions = permissions;
		this.access = access;
		this.visibility = visibility;
		this.historyVisibility = historyVisibility;
		this.imported = imported;
		this.blocks = blocks;
		this.entityStore = entityStore;
		this.deletions = deletions;
		this.viewpoints = viewpoints;
		this.store = store;
		this.registry = registry;
		this.threads = threads;
		this.audit = audit;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactions);
	}

	/** An item the restore leaves as it is, with the reason. */
	public record Skipped(String reason, Integer entityId, String name, String attribute) {
	}

	/** An attribute reset: the value now and the value after the restore. */
	public record Reset(int entityId, String name, String kind, String attribute, JsonNode currentValue, JsonNode restoredValue) {
	}

	/** An entity or connection deleted softly or restored. */
	public record EntityRef(int entityId, String name, String kind) {
	}

	/** The layout elements of one kind the restore brings back, removes or changes. */
	public record LayoutCount(String kind, int added, int removed, int changed) {
	}

	/** The diagram another readable diagram shows. */
	public record OtherDiagram(UUID id, String name) {
	}

	/** The preview of a restore. */
	public record Preview(long diagramVersion, String previewDigest, int operationCount, List<LayoutCount> layout,
			List<LayoutDiff> layoutElements, List<Reset> attributes, List<EntityRef> deletions, List<EntityRef> restorations,
			List<OtherDiagram> otherDiagrams, int otherDiagramCount, List<Skipped> skipped) {
	}

	/** The outcome of a restore. */
	public record Result(long diagramVersion, Long firstSeq, Long lastSeq, int operationCount, List<Skipped> skipped) {
	}

	/** The plan: what the restore does and what it leaves. */
	static final class Plan {

		final List<ObjectNode> ops = new ArrayList<>();

		final List<DiagramOperations.Undelete> undeletes = new ArrayList<>();

		final List<Skipped> skipped = new ArrayList<>();

		final List<Reset> attributes = new ArrayList<>();

		final List<EntityRef> deletions = new ArrayList<>();

		final List<EntityRef> restorations = new ArrayList<>();

		final Map<String, int[]> layout = new LinkedHashMap<>();

		final Set<Integer> concerned = new LinkedHashSet<>();

		List<LayoutDiff> layoutElements = List.of();

		int rows;

		String digest;

		void count(String kind, int index) {
			this.layout.computeIfAbsent(kind, (key) -> new int[3])[index]++;
		}

	}

	// ---- preview and restore ---------------------------------------------------------------------------------------------

	/**
	 * Plans the restore of the state and changes nothing.
	 *
	 * @throws PermissionDeniedException for a principal that is no person (403)
	 * @throws DiagramStateException {@code RESTORE_TOO_LARGE} above 5,000 operation log rows, {@code STATE_NOT_RECONSTRUCTABLE}
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Preview preview(OeaPrincipal principal, UUID diagramId, UUID checkpointId, Long versionId) {
		requirePerson(principal);
		DiagramComparisons.StateRef ref = this.comparisons.resolve(diagramId, checkpointId, versionId);
		Diagrams.Diagram diagram = this.diagrams.get(diagramId);
		Plan plan = plan(principal, diagram, ref);
		if (plan.rows > MAX_ROWS) {
			throw tooLarge();
		}
		List<DiagramRestoreStore.OtherDiagram> others = this.store.diagramsShowing(diagramId, plan.concerned);
		return new Preview(diagram.version(), plan.digest, plan.rows,
				plan.layout.entrySet().stream().map((e) -> new LayoutCount(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2])).toList(),
				plan.layoutElements, filtered(principal, plan.attributes), plan.deletions, plan.restorations,
				others.stream().limit(100).map((d) -> new OtherDiagram(d.id(), d.name())).toList(), others.size(), plan.skipped);
	}

	/**
	 * Restores the state in one transaction as operations of the person.
	 *
	 * @param expectedVersion the {@code diagramVersion} of the preview (412 when stale)
	 * @param previewDigest the digest of the preview (409 {@code RESTORE_PREVIEW_OUTDATED} when the plan differs)
	 */
	public Result restore(OeaPrincipal principal, UUID diagramId, UUID checkpointId, Long versionId, long expectedVersion,
			String previewDigest) {
		requirePerson(principal);
		DiagramComparisons.StateRef ref = this.comparisons.resolve(diagramId, checkpointId, versionId);
		return this.sequencer.run(diagramId, () -> {
			Applied applied = this.transaction.execute((status) -> {
				Diagrams.Diagram diagram = this.diagrams.lockForLayout(diagramId, expectedVersion);
				Plan plan = plan(principal, diagram, ref);
				if (plan.rows > MAX_ROWS) {
					throw tooLarge();
				}
				if (previewDigest == null || !plan.digest.equals(previewDigest)) {
					throw new DiagramStateException(DiagramStateException.Reason.RESTORE_PREVIEW_OUTDATED,
							"The diagram changed since the preview.");
				}
				if (plan.rows == 0) {
					return new Applied(new Result(diagram.version(), null, null, 0, plan.skipped), List.of(), 0);
				}
				DiagramOperations.RestoreApplied done = this.operations.applyRestore(principal, diagramId, plan.undeletes,
						new ArrayList<>(plan.ops));
				int version = this.diagrams.layoutSaved(principal, diagramId);
				this.store.insert(new DiagramRestoreStore.Restore(UUID.randomUUID(), diagramId, principal.personId(),
						this.clock.instant(), ref.seq(), ref.checkpointId(), ref.checkpointName(), ref.versionId(), done.firstSeq(),
						done.lastSeq(), plan.rows), DiagramOperations.MAPPER.writeValueAsString(plan.skipped));
				audit(principal, diagramId, ref, plan, done);
				return new Applied(new Result(version, done.firstSeq(), done.lastSeq(), plan.rows, plan.skipped), done.moved(),
						done.lastSeq());
			});
			if (applied.lastSeq() > 0) {
				this.registry.restored(diagramId, applied.lastSeq(), principal.personId(), principal.displayName(),
						ref.checkpointName(), ref.versionId());
				this.threads.publishMoved(diagramId, applied.moved());
			}
			return applied.result();
		});
	}

	private record Applied(Result result, List<UUID> moved, long lastSeq) {
	}

	private static void requirePerson(OeaPrincipal principal) {
		// only persons: the local system admin account and service accounts are refused
		if (principal.type() != OeaPrincipal.Type.PERSON || principal.personId() == null) {
			throw new PermissionDeniedException();
		}
	}

	private static DiagramStateException tooLarge() {
		return new DiagramStateException(DiagramStateException.Reason.RESTORE_TOO_LARGE,
				"This state differs in more than " + MAX_ROWS + " changes and cannot be restored at once.");
	}

	private void audit(OeaPrincipal principal, UUID diagramId, DiagramComparisons.StateRef ref, Plan plan,
			DiagramOperations.RestoreApplied done) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("diagramId", diagramId.toString());
		if (ref.checkpointId() != null) {
			details.put("checkpointId", ref.checkpointId().toString());
			details.put("checkpointName", ref.checkpointName());
		}
		else {
			details.put("versionId", ref.versionId());
		}
		details.put("restoredSeq", ref.seq());
		details.put("operationCount", plan.rows);
		details.put("firstSeq", done.firstSeq());
		details.put("lastSeq", done.lastSeq());
		details.put("skipped", plan.skipped.stream().map((skip) -> {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("reason", skip.reason());
			item.put("entityId", skip.entityId());
			item.put("attribute", skip.attribute());
			return item;
		}).toList());
		this.audit.append(new AuditEvent("diagram.state-restored", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "diagram", diagramId.toString(),
				details));
	}

	/** The attribute resets for the reader: a value that may not be read is restricted, one that every role hides is left out. */
	private List<Reset> filtered(OeaPrincipal principal, List<Reset> resets) {
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		Set<String> roles = new HashSet<>(this.permissions.roles(principal));
		List<Reset> result = new ArrayList<>();
		for (Reset reset : resets) {
			Matcher matcher = VALUE.matcher(reset.attribute());
			if (matcher.matches() && !snapshot.readableFor(UUID.fromString(matcher.group(1)), reset.entityId())) {
				boolean hide = this.entityStore.find(reset.entityId())
					.map((stored) -> this.historyVisibility.hidden(roles, stored.metatypeId()))
					.orElse(false);
				if (hide) {
					continue;
				}
				JsonNode restricted = DiagramOperations.MAPPER.createObjectNode().put("restricted", true);
				result.add(new Reset(reset.entityId(), reset.name(), reset.kind(), reset.attribute(),
						isNone(reset.currentValue()) ? null : restricted, isNone(reset.restoredValue()) ? null : restricted));
				continue;
			}
			result.add(reset);
		}
		return result;
	}

	private static boolean isNone(JsonNode node) {
		return node == null || node.isNull();
	}

	// ---- the planner -----------------------------------------------------------------------------------------------------

	Plan plan(OeaPrincipal principal, Diagrams.Diagram diagram, DiagramComparisons.StateRef ref) {
		UUID diagramId = diagram.id();
		DiagramState old = this.states.at(diagramId, ref.seq());
		DiagramState cur = this.states.current(diagramId);
		Plan plan = new Plan();
		Set<String> granted = this.permissions.permissions(principal);
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		Viewpoints.Viewpoint viewpoint = this.viewpoints.get(diagram.viewpoint().id());
		Set<UUID> allowedTypes = new HashSet<>();
		viewpoint.metatypes().forEach((type) -> allowedTypes.add(type.id()));
		Set<UUID> allowedConnections = new HashSet<>();
		viewpoint.connectionTypes().forEach((type) -> allowedConnections.add(type.id()));

		// the entities and connections the restore touches and those the layout refers to
		Set<Integer> referenced = new HashSet<>(old.entities.keySet());
		for (DiagramState state : List.of(old, cur)) {
			state.shapes.values().forEach((shape) -> referenced.add(shape.get("entityId").asInt()));
			state.edges.values().forEach((edge) -> referenced.add(edge.get("connectionId").asInt()));
		}
		Map<Integer, java.time.Instant> inactiveNow = this.store.deletedAt(referenced);
		Lookups lookups = lookups(old.entities.keySet());

		// ---- entities and connections: restorations, soft deletions, resets
		Set<Integer> restored = new LinkedHashSet<>();
		Set<Integer> deleted = new LinkedHashSet<>();
		List<EntityElement> touched = new ArrayList<>(old.entities.values());
		touched.sort(Comparator.comparingInt((EntityElement e) -> e.id));

		List<EntityElement> toRestore = new ArrayList<>();
		for (EntityElement entity : touched) {
			if (entity.deletedThrough && entity.active && !entity.activeNow) {
				toRestore.add(entity);
			}
		}
		toRestore.sort(Comparator.comparingLong((EntityElement e) -> e.structuralSeq).reversed());
		List<EntityElement> connectionsToRestore = new ArrayList<>();
		for (EntityElement entity : toRestore) {
			if (entity.connection) {
				connectionsToRestore.add(entity);
				continue;
			}
			restoreDecision(plan, principal, granted, lookups, entity, restored, inactiveNow);
		}
		for (EntityElement entity : connectionsToRestore) {
			Optional<int[]> endpoints = this.entityStore.connectionEndpoints(entity.id);
			boolean endpointsActive = endpoints.isPresent() && endpointActive(endpoints.get()[0], restored, inactiveNow)
					&& endpointActive(endpoints.get()[1], restored, inactiveNow);
			if (!endpointsActive) {
				plan.skipped.add(new Skipped("deleted-elsewhere", entity.id, entity.name, null));
				continue;
			}
			restoreDecision(plan, principal, granted, lookups, entity, restored, inactiveNow);
		}

		// created through the diagram and active now: deleted softly unless used elsewhere
		List<EntityElement> created = new ArrayList<>();
		for (EntityElement entity : touched) {
			if (entity.absentThrough() && entity.activeNow) {
				created.add(entity);
			}
		}
		Set<Integer> deleting = new HashSet<>();
		Map<Integer, String> reasons = new HashMap<>();
		for (EntityElement entity : created) {
			deleting.add(entity.id);
		}
		boolean changed = true;
		while (changed) {
			changed = false;
			for (EntityElement entity : created) {
				if (!deleting.contains(entity.id)) {
					continue;
				}
				String reason = deleteReason(diagramId, principal, granted, lookups, entity, deleting);
				if (reason != null) {
					deleting.remove(entity.id);
					reasons.put(entity.id, reason);
					changed = true;
				}
			}
		}
		created.sort(Comparator.comparingLong((EntityElement e) -> e.structuralSeq).reversed());
		for (EntityElement entity : created) {
			if (deleting.contains(entity.id)) {
				deleted.add(entity.id);
				ObjectNode op = DiagramOperations.MAPPER.createObjectNode().put("kind", "entity.delete").put("target", Integer.toString(entity.id));
				op.put("expectedVersion", entity.version);
				plan.ops.add(op);
				plan.rows++;
				plan.deletions.add(new EntityRef(entity.id, entity.name, entity.connection ? "connection" : "entity"));
				plan.concerned.add(entity.id);
			}
			else {
				plan.skipped.add(new Skipped(reasons.get(entity.id), entity.id, entity.name, null));
			}
		}

		// attribute resets
		List<ObjectNode> resets = new ArrayList<>();
		for (EntityElement entity : touched) {
			boolean eligible = entity.active && (entity.activeNow || restored.contains(entity.id));
			if (!eligible) {
				continue;
			}
			String kind = entity.connection ? "connection" : "entity";
			for (var attribute : entity.attrs.entrySet()) {
				JsonNode was = attribute.getValue();
				JsonNode now = entity.current.get(attribute.getKey());
				if (DiagramStates.same(was, now)) {
					continue;
				}
				if (!DiagramStates.same(now, entity.lastNew.get(attribute.getKey()))) {
					plan.skipped.add(new Skipped("changed-elsewhere", entity.id, entity.name, attribute.getKey()));
					plan.concerned.add(entity.id);
					continue;
				}
				String reason = resetReason(snapshot, lookups, entity, attribute.getKey());
				if (reason != null) {
					plan.skipped.add(new Skipped(reason, entity.id, entity.name, attribute.getKey()));
					continue;
				}
				resets.add(resetOp(entity, attribute.getKey(), was));
				plan.rows++;
				plan.attributes.add(new Reset(entity.id, entity.name, kind, attribute.getKey(), none(now), none(was)));
				plan.concerned.add(entity.id);
			}
			for (var elsewhere : entity.elsewhere.entrySet()) {
				if (!DiagramStates.same(elsewhere.getValue()[0], elsewhere.getValue()[1])) {
					plan.skipped.add(new Skipped("changed-elsewhere", entity.id, entity.name, elsewhere.getKey()));
					plan.concerned.add(entity.id);
				}
			}
		}
		for (EntityElement entity : toRestore) {
			if (restored.contains(entity.id)) {
				plan.concerned.add(entity.id);
			}
		}

		// ---- the layout
		layout(plan, old, cur, restored, inactiveNow, allowedTypes, allowedConnections, resets);

		// the soft deletions come after the layout, the resets before them
		plan.ops.addAll(plan.ops.size() - plan.deletions.size(), resets);
		plan.rows += plan.undeletes.size();
		plan.layoutElements = layoutElements(old, cur);
		plan.digest = digest(plan);
		return plan;
	}

	/** The entities among the touched ones that are imported or have an open issue, read once for the whole plan. */
	private record Lookups(Set<Integer> imported, Set<Integer> blocked) {
	}

	private Lookups lookups(Collection<Integer> ids) {
		return new Lookups(new HashSet<>(this.imported.origins(ids).keySet()), new HashSet<>(this.blocks.blocked(ids)));
	}

	private boolean endpointActive(int id, Set<Integer> restored, Map<Integer, java.time.Instant> inactiveNow) {
		return restored.contains(id) || !inactiveNow.containsKey(id);
	}

	private void restoreDecision(Plan plan, OeaPrincipal principal, Set<String> granted, Lookups lookups, EntityElement entity,
			Set<Integer> restored, Map<Integer, java.time.Instant> inactiveNow) {
		String kind = entity.connection ? "connection" : "entity";
		if (entity.deletedNowAt == null || !entity.loggedDeletions.contains(entity.deletedNowAt)) {
			plan.skipped.add(new Skipped("deleted-elsewhere", entity.id, entity.name, null));
			return;
		}
		String reason = null;
		if (lookups.imported().contains(entity.id)) {
			reason = "read-only";
		}
		else if (!granted.contains("entity:restore") || scopingDenied(principal, entity)) {
			reason = "forbidden-restore";
		}
		if (reason != null) {
			plan.skipped.add(new Skipped(reason, entity.id, entity.name, null));
			return;
		}
		restored.add(entity.id);
		plan.undeletes.add(new DiagramOperations.Undelete(entity.id, entity.version));
		plan.restorations.add(new EntityRef(entity.id, entity.name, kind));
		plan.concerned.add(entity.id);
	}

	private boolean scopingDenied(OeaPrincipal principal, EntityElement entity) {
		if (!entity.connection) {
			return false;
		}
		try {
			this.entityStore.find(entity.id)
				.ifPresent((stored) -> this.visibility.requireScopeAssignment(principal, List.of(stored.metatypeId())));
			return false;
		}
		catch (PermissionDeniedException ex) {
			return true;
		}
	}

	/** Why a created entity or connection is not deleted, or {@code null} when it is. */
	private String deleteReason(UUID diagramId, OeaPrincipal principal, Set<String> granted, Lookups lookups, EntityElement entity, Set<Integer> deleting) {
		if (lookups.imported().contains(entity.id)) {
			return "read-only";
		}
		if (!granted.contains("entity:delete") || scopingDenied(principal, entity)) {
			return "forbidden-delete";
		}
		if (lookups.blocked().contains(entity.id)) {
			return "blocked";
		}
		if (foreignVersion(entity) || this.store.usedElsewhere(diagramId, entity.id, deleting)) {
			return "used-elsewhere";
		}
		try {
			if (!this.deletions.preview(principal, entity.id).solutions().isEmpty()) {
				return "used-elsewhere";
			}
		}
		catch (RuntimeException ex) {
			return "read-only";
		}
		return null;
	}

	/** Whether an entity version after the first of this diagram was written by someone else. */
	private static boolean foreignVersion(EntityElement entity) {
		if (entity.diagramVersions.isEmpty()) {
			return false;
		}
		int first = entity.diagramVersions.stream().mapToInt(Integer::intValue).min().getAsInt();
		for (int version = first + 1; version <= entity.version; version++) {
			if (!entity.diagramVersions.contains(version)) {
				return true;
			}
		}
		return false;
	}

	private String resetReason(PropertyAccess.Snapshot snapshot, Lookups lookups, EntityElement entity, String attribute) {
		if (lookups.imported().contains(entity.id)) {
			return "read-only";
		}
		Matcher matcher = VALUE.matcher(attribute);
		if (matcher.matches()) {
			UUID property = UUID.fromString(matcher.group(1));
			if (snapshot.restricted(property)) {
				boolean writable = snapshot.connectionScoped(property) ? snapshot.writableFor(property, entity.id)
						: snapshot.writable(property);
				if (!writable) {
					return "forbidden-property";
				}
			}
		}
		if (lookups.blocked().contains(entity.id)) {
			return "blocked";
		}
		return null;
	}

	private static ObjectNode resetOp(EntityElement entity, String attribute, JsonNode value) {
		ObjectNode op = DiagramOperations.MAPPER.createObjectNode();
		if ("parent".equals(attribute)) {
			op.put("kind", "entity.parent").put("target", Integer.toString(entity.id));
			if (!isNone(value)) {
				op.put("parentEntityId", value.asInt());
			}
			return op;
		}
		op.put("kind", "entity.set").put("target", Integer.toString(entity.id)).put("attribute", attribute);
		if (isNone(value)) {
			op.putNull("value");
		}
		else {
			op.put("value", value.asString());
		}
		return op;
	}

	private static JsonNode none(JsonNode node) {
		return isNone(node) ? null : node;
	}

	// ---- the layout ------------------------------------------------------------------------------------------------------

	private void layout(Plan plan, DiagramState old, DiagramState cur, Set<Integer> restored,
			Map<Integer, java.time.Instant> inactiveNow, Set<UUID> allowedTypes, Set<UUID> allowedConnections,
			List<ObjectNode> resets) {
		Set<Integer> deleting = new HashSet<>();
		plan.deletions.forEach((entity) -> deleting.add(entity.entityId()));
		java.util.function.IntPredicate shownDuring = (entity) -> !inactiveNow.containsKey(entity) || restored.contains(entity);
		java.util.function.IntPredicate activeAfter = (entity) -> shownDuring.test(entity) && !deleting.contains(entity);

		List<ObjectNode> leaves = new ArrayList<>();
		List<ObjectNode> adds = new ArrayList<>();
		List<ObjectNode> sets = new ArrayList<>();
		List<ObjectNode> removals = new ArrayList<>();
		List<ObjectNode> late = new ArrayList<>();

		// shapes
		List<String> order = new ArrayList<>();
		cur.shapes.forEach((id, shape) -> {
			if (shownDuring.test(shape.get("entityId").asInt())) {
				order.add(id);
			}
		});
		Set<String> finalShapes = new LinkedHashSet<>(order);
		Set<String> removeShapes = new LinkedHashSet<>();
		List<Element> addShapes = new ArrayList<>();
		Set<String> allShapes = new LinkedHashSet<>(cur.shapes.keySet());
		allShapes.addAll(old.shapes.keySet());
		for (String id : allShapes) {
			Element was = old.shapes.get(id);
			Element is = cur.shapes.get(id);
			boolean target = was != null && old.shapeShown(was);
			if (target) {
				int entity = was.get("entityId").asInt();
				if (!activeAfter.test(entity)) {
					continue;
				}
				if (is == null) {
					addShapes.add(was);
				}
				else if (shownDuring.test(is.get("entityId").asInt())) {
					ObjectNode op = diffOp("shape.set", id, was, is, Set.of("entityId"));
					if (op != null) {
						sets.add(op);
						plan.count("shape", 2);
						plan.rows += op.size() - 2;
					}
				}
			}
			else if (is != null && shownDuring.test(is.get("entityId").asInt())) {
				removeShapes.add(id);
			}
		}
		// the parent before the child; a shape whose container is not there is a dependent of a skipped one
		addShapes.sort(Comparator.comparingInt((Element shape) -> depth(old, shape)));
		Set<String> added = new LinkedHashSet<>();
		for (Element shape : addShapes) {
			JsonNode parent = shape.get("parentShapeId");
			String parentId = (parent == null) ? null : parent.asString();
			int entity = shape.get("entityId").asInt();
			if (parentId != null && !finalShapes.contains(parentId) && !added.contains(parentId)) {
				continue;
			}
			if (!allowed(entity, allowedTypes)) {
				plan.skipped.add(new Skipped("not-in-viewpoint", entity, nameOf(entity), null));
				continue;
			}
			ObjectNode op = DiagramOperations.MAPPER.createObjectNode().put("kind", "shape.add").put("target", shape.id);
			shape.attrs.forEach((name, value) -> op.set(name, value));
			int index = -1;
			for (int i = 0; i < order.size() && index < 0; i++) {
				Element other = old.shapes.get(order.get(i));
				if (other != null && other.get("parentShapeId") != null && other.get("parentShapeId").asString().equals(shape.id)) {
					index = i;
				}
			}
			if (index >= 0) {
				op.put("after", (index == 0) ? null : order.get(index - 1));
				order.add(index, shape.id);
			}
			else {
				order.add(shape.id);
			}
			finalShapes.add(shape.id);
			added.add(shape.id);
			adds.add(op);
			plan.count("shape", 0);
			plan.rows++;
		}
		Set<String> topRemovals = new LinkedHashSet<>();
		for (String id : removeShapes) {
			boolean nested = false;
			Element current = cur.shapes.get(id);
			String parent = (current.get("parentShapeId") == null) ? null : current.get("parentShapeId").asString();
			while (parent != null && !nested) {
				nested = removeShapes.contains(parent);
				Element up = cur.shapes.get(parent);
				parent = (up == null || up.get("parentShapeId") == null) ? null : up.get("parentShapeId").asString();
			}
			if (!nested) {
				topRemovals.add(id);
			}
		}
		for (String id : removeShapes) {
			plan.count("shape", 1);
			plan.rows++;
			if (topRemovals.contains(id)) {
				removals.add(DiagramOperations.MAPPER.createObjectNode().put("kind", "shape.remove").put("target", id));
			}
			finalShapes.remove(id);
		}

		// edges
		Set<String> allEdges = new LinkedHashSet<>(cur.edges.keySet());
		allEdges.addAll(old.edges.keySet());
		for (String id : allEdges) {
			Element was = old.edges.get(id);
			Element is = cur.edges.get(id);
			boolean target = was != null && old.edgeShown(was);
			if (target) {
				int connection = was.get("connectionId").asInt();
				if (!activeAfter.test(connection)) {
					continue;
				}
				String source = was.get("sourceShapeId").asString();
				String targetShape = was.get("targetShapeId").asString();
				if (!finalShapes.contains(source) || !finalShapes.contains(targetShape)) {
					continue;
				}
				if (is == null) {
					UUID type = this.entityStore.find(connection).map(EntityStore.StoredEntity::metatypeId).orElse(null);
					if (type != null && !allowedConnections.contains(type)) {
						plan.skipped.add(new Skipped("not-in-viewpoint", connection, nameOf(connection), null));
						continue;
					}
					ObjectNode op = DiagramOperations.MAPPER.createObjectNode().put("kind", "edge.add").put("target", id);
					was.attrs.forEach((name, value) -> op.set(name, value));
					late.add(op);
					plan.count("edge", 0);
					plan.rows++;
				}
				else if (shownDuring.test(is.get("connectionId").asInt())
						&& !DiagramStates.same(was.get("points"), is.get("points"))) {
					late.add(DiagramOperations.MAPPER.createObjectNode()
						.put("kind", "edge.set")
						.put("target", id)
						.set("points", was.get("points")));
					plan.count("edge", 2);
					plan.rows++;
				}
			}
			else if (is != null && shownDuring.test(is.get("connectionId").asInt())
					&& cur.shapes.containsKey(is.get("sourceShapeId").asString())
					&& cur.shapes.containsKey(is.get("targetShapeId").asString())) {
				leaves.add(DiagramOperations.MAPPER.createObjectNode().put("kind", "edge.remove").put("target", id));
				plan.count("edge", 1);
				plan.rows++;
			}
		}

		// hierarchy lines
		Set<String> allLines = new LinkedHashSet<>(cur.lines.keySet());
		allLines.addAll(old.lines.keySet());
		for (String id : allLines) {
			Element was = old.lines.get(id);
			Element is = cur.lines.get(id);
			if (was != null && is == null) {
				String parent = was.get("parentShapeId").asString();
				String child = was.get("childShapeId").asString();
				if (finalShapes.contains(parent) && finalShapes.contains(child)) {
					ObjectNode op = DiagramOperations.MAPPER.createObjectNode().put("kind", "line.add").put("target", id);
					op.put("parentShapeId", parent).put("childShapeId", child);
					late.add(op);
					plan.count("hierarchy-line", 0);
					plan.rows++;
				}
			}
			else if (was == null && is != null) {
				leaves.add(DiagramOperations.MAPPER.createObjectNode().put("kind", "line.remove").put("target", id));
				plan.count("hierarchy-line", 1);
				plan.rows++;
			}
		}

		// notes and their links
		Set<String> allNotes = new LinkedHashSet<>(cur.notes.keySet());
		allNotes.addAll(old.notes.keySet());
		for (String id : allNotes) {
			Element was = old.notes.get(id);
			Element is = cur.notes.get(id);
			if (was == null) {
				leaves.add(DiagramOperations.MAPPER.createObjectNode().put("kind", "note.remove").put("target", id));
				plan.count("note", 1);
				plan.rows++;
				continue;
			}
			if (is == null) {
				ObjectNode op = DiagramOperations.MAPPER.createObjectNode().put("kind", "note.add").put("target", id);
				was.attrs.forEach((name, value) -> {
					if (!name.startsWith("link:")) {
						op.set(name, value);
					}
				});
				adds.add(op);
				plan.count("note", 0);
				plan.rows++;
			}
			else {
				ObjectNode op = diffOp("note.set", id, was, is, linkNames(was, is));
				if (op != null) {
					sets.add(op);
					plan.count("note", 2);
					plan.rows += op.size() - 2;
				}
			}
			Set<String> wasLinks = links(was);
			Set<String> isLinks = (is == null) ? Set.of() : links(is);
			for (String shape : wasLinks) {
				if (!isLinks.contains(shape) && finalShapes.contains(shape)) {
					late.add(DiagramOperations.MAPPER.createObjectNode()
						.put("kind", "note.link")
						.put("target", id)
						.put("shapeId", shape));
					plan.count("note-link", 0);
					plan.rows++;
				}
			}
			for (String shape : isLinks) {
				if (!wasLinks.contains(shape)) {
					leaves.add(DiagramOperations.MAPPER.createObjectNode()
						.put("kind", "note.unlink")
						.put("target", id)
						.put("shapeId", shape));
					plan.count("note-link", 1);
					plan.rows++;
				}
			}
		}
		// the order of design D4: leaves go first, then the shapes come back and change, then the rest is removed and added
		List<ObjectNode> shapeAdds = adds.stream().filter((op) -> "shape.add".equals(op.get("kind").asString())).toList();
		List<ObjectNode> noteAdds = adds.stream().filter((op) -> "note.add".equals(op.get("kind").asString())).toList();
		List<ObjectNode> shapeSets = sets.stream().filter((op) -> "shape.set".equals(op.get("kind").asString())).toList();
		List<ObjectNode> noteSets = sets.stream().filter((op) -> "note.set".equals(op.get("kind").asString())).toList();
		plan.ops.addAll(leaves);
		plan.ops.addAll(shapeAdds);
		plan.ops.addAll(shapeSets);
		plan.ops.addAll(removals);
		plan.ops.addAll(late);
		plan.ops.addAll(noteAdds);
		plan.ops.addAll(noteSets);
		// the note links need their notes
		plan.ops.sort(new LinkLast());
	}

	/** Keeps the order but puts {@code note.link} after the notes they belong to. */
	private static final class LinkLast implements Comparator<ObjectNode> {

		@Override
		public int compare(ObjectNode a, ObjectNode b) {
			return Integer.compare(rank(a), rank(b));
		}

		private static int rank(ObjectNode op) {
			return "note.link".equals(op.get("kind").asString()) ? 1 : 0;
		}

	}

	private static Set<String> linkNames(Element was, Element is) {
		Set<String> names = new HashSet<>();
		was.attrs.keySet().stream().filter((name) -> name.startsWith("link:")).forEach(names::add);
		is.attrs.keySet().stream().filter((name) -> name.startsWith("link:")).forEach(names::add);
		return names;
	}

	private static Set<String> links(Element note) {
		Set<String> links = new LinkedHashSet<>();
		note.attrs.keySet().stream().filter((name) -> name.startsWith("link:")).forEach((name) -> links.add(name.substring(5)));
		return links;
	}

	/** An operation that sets the attributes that differ ({@code null} when none), except the ones named. */
	private static ObjectNode diffOp(String kind, String id, Element was, Element is, Set<String> except) {
		ObjectNode op = DiagramOperations.MAPPER.createObjectNode().put("kind", kind).put("target", id);
		boolean any = false;
		Set<String> names = new LinkedHashSet<>(was.attrs.keySet());
		names.addAll(is.attrs.keySet());
		for (String name : names) {
			if (except.contains(name)) {
				continue;
			}
			if (!DiagramStates.same(was.get(name), is.get(name))) {
				op.set(name, (was.get(name) == null) ? DiagramOperations.MAPPER.nullNode() : was.get(name));
				any = true;
			}
		}
		return any ? op : null;
	}

	private static int depth(DiagramState state, Element shape) {
		int depth = 0;
		JsonNode parent = shape.get("parentShapeId");
		while (parent != null && depth < 100) {
			Element up = state.shapes.get(parent.asString());
			parent = (up == null) ? null : up.get("parentShapeId");
			depth++;
		}
		return depth;
	}

	private boolean allowed(int entity, Set<UUID> allowedTypes) {
		return this.entityStore.find(entity).map((stored) -> allowedTypes.contains(stored.metatypeId())).orElse(false);
	}

	private String nameOf(int entity) {
		return this.entityStore.find(entity).map(EntityStore.StoredEntity::name).orElse(Integer.toString(entity));
	}

	private List<LayoutDiff> layoutElements(DiagramState old, DiagramState cur) {
		DiagramComparisons.Raw raw = this.comparisons.diff(old, cur);
		List<LayoutDiff> all = new ArrayList<>(raw.shapes());
		all.addAll(raw.edges());
		all.addAll(raw.lines());
		all.addAll(raw.notes());
		return all;
	}

	private static String digest(Plan plan) {
		try {
			MessageDigest sha = MessageDigest.getInstance("SHA-256");
			for (ObjectNode op : plan.ops) {
				sha.update(DiagramOperations.MAPPER.writeValueAsString(op).getBytes(StandardCharsets.UTF_8));
				sha.update((byte) '\n');
			}
			for (DiagramOperations.Undelete undelete : plan.undeletes) {
				sha.update(("undelete:" + undelete.entityId() + ":" + undelete.version() + "\n").getBytes(StandardCharsets.UTF_8));
			}
			for (Skipped skip : plan.skipped) {
				sha.update(("skip:" + skip.reason() + ":" + skip.entityId() + ":" + skip.attribute() + "\n")
					.getBytes(StandardCharsets.UTF_8));
			}
			return HexFormat.of().formatHex(sha.digest());
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
