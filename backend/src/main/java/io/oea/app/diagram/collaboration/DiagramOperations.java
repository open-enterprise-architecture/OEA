package io.oea.app.diagram.collaboration;

import io.oea.app.shared.Participant;

import io.oea.app.deletion.EntityDeletions;
import io.oea.app.diagram.Diagrams;
import io.oea.app.diagram.collaboration.OperationParser.Operation;
import io.oea.app.diagram.collaboration.OperationParser.Rejection;
import io.oea.app.diagramview.DiagramViewException;
import io.oea.app.diagramview.DiagramViews;
import io.oea.app.diagramview.DiagramViews.Candidate;
import io.oea.app.entity.EntityBlockedException;
import io.oea.app.entity.EntityInput;
import io.oea.app.entity.EntityVersionConflictException;
import io.oea.app.entity.ImportedReadOnlyException;
import io.oea.app.history.StaleEntityVersionException;
import io.oea.app.metamodel.PropertyVisibility;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.diagram.DiagramEdgeStore;
import io.oea.core.diagram.DiagramEdgeStore.StoredEdge;
import io.oea.core.diagram.DiagramHierarchyLineStore;
import io.oea.core.diagram.DiagramNoteStore;
import io.oea.core.diagram.DiagramNoteStore.StoredNote;
import io.oea.core.diagram.DiagramOperationStore;
import io.oea.core.diagram.DiagramRestoreStore;
import io.oea.core.diagram.DiagramShapeStore;
import io.oea.core.diagram.DiagramShapeStore.StoredShape;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityVersionStore;
import io.oea.core.entity.TypedValue;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The operations of the collaboration session (design D1 to D6, D9 of us-162-diagram-co-editing): each operation or batch is
 * parsed, checked against the current state with the validators of the layout save ({@link DiagramViews#apply}), applied in one
 * transaction under the row lock of the diagram and the sequencer, numbered gap-free, logged with its old values, assigned to the
 * versions per author and audited. A rejected message changes nothing.
 */
@Service
public class DiagramOperations {

	public static final JsonMapper MAPPER = JsonMapper.builder()
		.enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
		.build();

	private static final Logger LOG = LoggerFactory.getLogger(DiagramOperations.class);

	/** The most shapes, edges and lines of a diagram (the counts of {@code saveDiagramView}). */
	static final int MAX_SHAPES = 2000;

	static final int MAX_EDGES = 4000;

	static final int MAX_LINES = 4000;

	/** The most notes of a diagram and links of a note (change us-165-diagram-notes-and-threads D1). */
	static final int MAX_NOTES = 500;

	static final int MAX_NOTE_LINKS = 20;

	/** The most operations in a batch. */
	public static final int MAX_BATCH = 500;

	private static final String WRITE = "entity:write";

	private static final String DELETE = "entity:delete";

	private final Diagrams diagrams;

	private final DiagramViews views;

	private final DiagramShapeStore shapes;

	private final DiagramHierarchyLineStore lines;

	private final DiagramEdgeStore edges;

	private final DiagramNoteStore notes;

	private final CommentThreads threads;

	private final DiagramOperationStore log;

	private final DiagramVersions versions;

	private final EntityStore entityStore;

	private final EntityDeletions deletions;

	private final PropertyVisibility visibility;

	private final PermissionResolver permissions;

	private final CollaborationValueTokens tokens;

	private final DiagramSequencer sequencer;

	private final AuditWriter audit;

	private final Clock clock;

	private final TransactionTemplate transaction;

	private final EntityVersionStore entityVersions;

	private final DiagramRestoreStore restoreStore;

	public DiagramOperations(Diagrams diagrams, DiagramViews views, DiagramShapeStore shapes,
			DiagramHierarchyLineStore lines, DiagramEdgeStore edges, DiagramNoteStore notes, CommentThreads threads, DiagramOperationStore log,
			DiagramVersions versions, EntityStore entityStore,
			EntityDeletions deletions, PropertyVisibility visibility, PermissionResolver permissions,
			CollaborationValueTokens tokens, DiagramSequencer sequencer, AuditWriter audit, Clock clock,
			PlatformTransactionManager transactions, EntityVersionStore entityVersions, DiagramRestoreStore restoreStore) {
		this.entityVersions = entityVersions;
		this.restoreStore = restoreStore;
		this.diagrams = diagrams;
		this.views = views;
		this.shapes = shapes;
		this.lines = lines;
		this.edges = edges;
		this.notes = notes;
		this.threads = threads;
		this.log = log;
		this.versions = versions;
		this.entityStore = entityStore;
		this.deletions = deletions;
		this.visibility = visibility;
		this.permissions = permissions;
		this.tokens = tokens;
		this.sequencer = sequencer;
		this.audit = audit;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactions);
	}

	/** The IDs the server named for keys of earlier messages of one connection. */
	public interface Keys {

		Integer entity(UUID key);

		Integer connection(UUID key);

		void remember(Map<UUID, Integer> entities, Map<UUID, Integer> connections);

	}

	/** The outcome of a message. */
	public sealed interface Outcome permits Accepted, Rejected {
	}

	/** An applied message: {@code applied} per operation in order, {@code old} the old values per operation. */
	public record Accepted(long firstSeq, long lastSeq, long diagramVersion, List<ObjectNode> old,
			Map<String, Integer> created, List<AppliedOp> applied) implements Outcome {
	}

	/** An applied operation as the others receive it; {@code entityId} is the entity of a value operation (or 0). */
	public record AppliedOp(long serverSeq, long diagramVersion, ObjectNode op, int entityId, long personId) {
	}

	/** A rejected message; {@code person} names who removed or changed the target. */
	public record Rejected(String code, String target, Integer index, String message, String person)
			implements Outcome {
	}

	/** A logged attribute of one operation. */
	private record Attr(String attribute, JsonNode oldValue, JsonNode newValue) {
	}

	/** What the build of the candidate knows of one operation. */
	private static final class Planned {

		final Operation op;

		final List<Attr> attrs = new ArrayList<>();

		String targetType;

		String targetId;

		Integer objectId;

		ObjectNode old = MAPPER.createObjectNode();

		ObjectNode extra = MAPPER.createObjectNode();

		/** A link operation that changes nothing: acknowledged, not logged. */
		boolean noop;

		UUID entityKey;

		UUID connectionKey;

		/** Only of a save through the API: the kind, and the JSON of the logged operation. */
		String kind;

		ObjectNode json = MAPPER.createObjectNode();

		Planned(Operation op) {
			this.op = op;
		}

	}

	/** The state of the layout while a message is built. */
	private static final class State {

		final LinkedHashMap<UUID, DiagramViews.ShapeInput> shapes = new LinkedHashMap<>();

		final LinkedHashMap<UUID, DiagramViews.EdgeInput> edges = new LinkedHashMap<>();

		final LinkedHashMap<UUID, DiagramViews.LineInput> lines = new LinkedHashMap<>();

		final Map<UUID, Integer> shapeOp = new HashMap<>();

		final Map<UUID, Integer> edgeOp = new HashMap<>();

		final Map<UUID, Integer> lineOp = new HashMap<>();

		final List<DiagramViews.NewEntityInput> newEntities = new ArrayList<>();

		final List<Integer> newEntityOp = new ArrayList<>();

		final List<DiagramViews.NewConnectionInput> newConnections = new ArrayList<>();

		final List<Integer> newConnectionOp = new ArrayList<>();

		final Map<Integer, Update> updates = new LinkedHashMap<>();

		final List<DiagramViews.ParentChangeInput> parents = new ArrayList<>();

		final List<Integer> parentOp = new ArrayList<>();

		final List<Planned> deletes = new ArrayList<>();

		final Map<UUID, Integer> batchEntityKeys = new HashMap<>();

		final Map<UUID, Integer> batchConnectionKeys = new HashMap<>();

		final Set<UUID> removedShapes = new HashSet<>();

		/** The notes while the message is built, in drawing order; empty unless an operation touches notes or removes a shape. */
		final LinkedHashMap<UUID, NoteState> notes = new LinkedHashMap<>();

		/** The notes as stored before the message. */
		final Map<UUID, NoteState> notesBefore = new HashMap<>();

		boolean notesLoaded;

		/** A restore of a state (change us-166-diagram-checkpoints D5): an add may re-use the ID of a removed element. */
		boolean internal;

		/** A restore reads the entities of its operations once: the entities, their kind and their stored values. */
		Map<Integer, EntityStore.StoredEntity> entityCache;

		Map<Integer, io.oea.core.diagram.DiagramShapeStore.EntityRef> refCache;

		Map<Integer, Map<UUID, io.oea.core.entity.TypedValue>> valueCache;

	}

	/** A note while a message is built: its attributes and all its links (those of hidden shapes included). */
	private static final class NoteState {

		final UUID id;

		String text;

		String color;

		boolean hiddenInExport;

		BigDecimal x;

		BigDecimal y;

		BigDecimal width;

		BigDecimal height;

		int z;

		final LinkedHashSet<UUID> links;

		NoteState(UUID id, String text, String color, boolean hiddenInExport, BigDecimal x, BigDecimal y, BigDecimal width,
				BigDecimal height, int z, Set<UUID> links) {
			this.id = id;
			this.text = text;
			this.color = color;
			this.hiddenInExport = hiddenInExport;
			this.x = x;
			this.y = y;
			this.width = width;
			this.height = height;
			this.z = z;
			this.links = new LinkedHashSet<>(links);
		}

		static NoteState of(StoredNote note) {
			return new NoteState(note.id(), note.text(), note.color(), note.hiddenInExport(), note.x(), note.y(), note.width(),
					note.height(), note.z(), note.links());
		}

		boolean sameFields(NoteState other) {
			return this.text.equals(other.text) && this.color.equals(other.color) && this.hiddenInExport == other.hiddenInExport
					&& this.x.compareTo(other.x) == 0 && this.y.compareTo(other.y) == 0
					&& this.width.compareTo(other.width) == 0 && this.height.compareTo(other.height) == 0 && this.z == other.z;
		}

		ObjectNode json(boolean withLinks) {
			ObjectNode node = MAPPER.createObjectNode();
			node.put("text", this.text).put("color", this.color).put("hiddenInExport", this.hiddenInExport);
			node.put("x", this.x).put("y", this.y).put("width", this.width).put("height", this.height).put("z", this.z);
			if (withLinks) {
				var array = node.putArray("links");
				this.links.forEach((link) -> array.add(link.toString()));
			}
			return node;
		}

	}

	/** The pending write of one entity: the accumulated name, description and values with the operation that started it. */
	private static final class Update {

		final int entityId;

		final int version;

		final int firstOp;

		String name;

		String description;

		final LinkedHashMap<UUID, String> values = new LinkedHashMap<>();

		Update(int entityId, int version, int firstOp) {
			this.entityId = entityId;
			this.version = version;
			this.firstOp = firstOp;
		}

	}

	/**
	 * Applies the message of a participant. The check of the permissions comes before the lock; the transaction, the numbers
	 * and the {@code afterCommit} hand-over (the {@code ack} and the {@code applied} messages) run under the sequencer.
	 */
	public Outcome submit(OeaPrincipal principal, UUID sessionId, UUID diagramId, List<JsonNode> nodes, Keys keys,
			Consumer<Accepted> afterCommit) {
		List<Operation> ops = new ArrayList<>();
		try {
			for (int i = 0; i < nodes.size(); i++) {
				ops.add(OperationParser.parse(nodes.get(i), i));
			}
			checkPermissions(principal, ops);
		}
		catch (Rejection rejection) {
			return rejected(rejection);
		}
		catch (PermissionDeniedException ex) {
			return new Rejected("forbidden", ops.isEmpty() ? null : ops.get(0).target(), 0, "Permission denied.", null);
		}
		return this.sequencer.run(diagramId, () -> {
			try {
				List<UUID> moved = new ArrayList<>();
				Accepted accepted = this.transaction.execute((status) -> apply(principal, sessionId, diagramId, ops, keys, moved, false));
				consumeTokens(ops);
				afterCommit.accept(accepted);
				this.threads.publishMoved(diagramId, moved);
				return accepted;
			}
			catch (Rejection rejection) {
				return rejected(rejection);
			}
			catch (RuntimeException ex) {
				return map(ex, ops);
			}
		});
	}

	private void consumeTokens(List<Operation> ops) {
		for (Operation op : ops) {
			if (op.has("valueRef") && op.json().get("valueRef").isString()) {
				this.tokens.consume(op.json().get("valueRef").asString());
			}
		}
	}

	private static Rejected rejected(Rejection rejection) {
		return new Rejected(rejection.code(), rejection.target(), rejection.index(), rejection.getMessage(), personOf(rejection));
	}

	private static String personOf(Rejection rejection) {
		return rejection.person();
	}

	/** The permissions of D3 step 2 that need no state. */
	private void checkPermissions(OeaPrincipal principal, List<Operation> ops) {
		if (principal.personId() == null) {
			throw new PermissionDeniedException();
		}
		Set<String> granted = this.permissions.permissions(principal);
		if (!granted.contains(WRITE)) {
			throw new PermissionDeniedException();
		}
		for (Operation op : ops) {
			if ("entity.delete".equals(op.kind()) && op.undoOf() == null && !granted.contains(DELETE)) {
				throw new Rejection("forbidden", op.index(), op.target(), "Deleting needs entity:delete.");
			}
			if ("connection.create".equals(op.kind())) {
				try {
					this.visibility.requireScopeAssignment(principal, List.of(op.uuid("metatypeId")));
				}
				catch (PermissionDeniedException ex) {
					throw new Rejection("forbidden", op.index(), op.target(), "Scoping connections need visibility-scope:assign.");
				}
			}
		}
	}

	private Rejected map(RuntimeException ex, List<Operation> ops) {
		String target = ops.isEmpty() ? null : ops.get(0).target();
		if (ex instanceof DiagramViewException view) {
			if (view.getReason() == DiagramViewException.Reason.CONFLICTS) {
				return new Rejected("diagram-conflicts", target, 0, view.getMessage(), null);
			}
			var issue = view.getIssues().isEmpty() ? null : view.getIssues().get(0);
			int index = (issue == null) ? 0 : indexOf(issue.field(), ops);
			String code = (view.getReason() == DiagramViewException.Reason.INVALID_REQUEST || issue == null) ? "invalid"
					: issue.code();
			return new Rejected(code, targetAt(ops, index), index, view.getMessage(), null);
		}
		if (ex instanceof PermissionDeniedException) {
			return new Rejected("forbidden", target, 0, "Permission denied.", null);
		}
		if (ex instanceof EntityVersionConflictException || ex instanceof StaleEntityVersionException) {
			return new Rejected("entity-version-conflict", target, 0, ex.getMessage(), null);
		}
		if (ex instanceof EntityBlockedException) {
			return new Rejected("entity-blocked", target, 0, ex.getMessage(), null);
		}
		if (ex instanceof ImportedReadOnlyException) {
			return new Rejected("IMPORTED_READ_ONLY", target, 0, ex.getMessage(), null);
		}
		if (ex instanceof io.oea.app.entity.MandatoryConnectionException) {
			return new Rejected(io.oea.app.entity.MandatoryConnectionException.CODE, target, 0, ex.getMessage(), null);
		}
		if (ex instanceof io.oea.app.entity.AtomicBatchFailedException batch) {
			var issue = batch.getErrors().get(0);
			int index = indexOf(issue.field(), ops);
			return new Rejected(issue.code(), targetAt(ops, index), index, issue.message(), null);
		}
		if (ex instanceof NoSuchElementException) {
			return new Rejected("deleted", target, 0, "The diagram or an entity does not exist.", null);
		}
		LOG.warn("An operation of a collaboration session failed: {}", ex.toString(), ex);
		return new Rejected("internal", target, 0, "The operation could not be applied.", null);
	}

	/** The operation a path of the candidate points at; the paths carry the position in the lists built from the operations. */
	private static int indexOf(String field, List<Operation> ops) {
		Operation first = ops.isEmpty() ? null : ops.get(0);
		if (first == null) {
			return 0;
		}
		Integer mapped = MAPPED.get();
		return (mapped == null) ? 0 : mapped;
	}

	private static String targetAt(List<Operation> ops, int index) {
		return (index >= 0 && index < ops.size()) ? ops.get(index).target() : null;
	}

	/** The index found for the last issue path (set by {@link #apply} while it maps the issues). */
	private static final ThreadLocal<Integer> MAPPED = new ThreadLocal<>();

	// ---- the transaction -------------------------------------------------------------------------------------------

	private Accepted apply(OeaPrincipal principal, UUID sessionId, UUID diagramId, List<Operation> ops, Keys keys,
			List<UUID> moved, boolean internal) {
		MAPPED.remove();
		Diagrams.Diagram diagram = this.diagrams.lockCurrent(diagramId);
		State state = new State();
		state.internal = internal;
		if (internal) {
			Set<Integer> targets = new HashSet<>();
			for (Operation op : ops) {
				if (op.kind().startsWith("entity.") && !op.kind().equals("entity.create")) {
					targets.add(Integer.parseInt(op.target()));
				}
			}
			state.entityCache = this.entityStore.findAll(targets);
			state.refCache = this.shapes.entities(targets);
			state.valueCache = this.entityStore.valuesOf(targets);
		}
		for (StoredShape shape : this.shapes.stored(diagramId)) {
			if (!shape.hidden()) {
				state.shapes.put(shape.id(), new DiagramViews.ShapeInput(shape.id(), shape.entityId(), null, shape.x(),
						shape.y(), shape.width(), shape.height(), shape.parentShapeId(), shape.collapsed(),
						shape.orientation()));
			}
		}
		for (StoredEdge edge : this.edges.stored(diagramId)) {
			if (!edge.hidden()) {
				state.edges.put(edge.id(), new DiagramViews.EdgeInput(edge.id(), edge.connectionId(), null,
						edge.sourceShapeId(), edge.targetShapeId(), edge.points()
							.stream()
							.map((point) -> new DiagramViews.Point(point.x(), point.y()))
							.toList(), edge.routing()));
			}
		}
		for (DiagramHierarchyLineStore.Line line : this.lines.shown(diagramId)) {
			state.lines.put(line.id(), new DiagramViews.LineInput(line.id(), line.parentShapeId(), line.childShapeId()));
		}
		if (ops.stream().anyMatch((op) -> op.kind().startsWith("note.") || "shape.remove".equals(op.kind()))) {
			state.notesLoaded = true;
			for (StoredNote note : this.notes.stored(diagramId)) {
				state.notes.put(note.id(), NoteState.of(note));
				state.notesBefore.put(note.id(), NoteState.of(note));
			}
		}
		List<Planned> planned = new ArrayList<>();
		for (Operation op : ops) {
			Planned plan = new Planned(op);
			planned.add(plan);
			plan(principal, sessionId, diagramId, state, plan, keys);
		}
		undoChecks(principal, diagramId, planned);
		boolean notesOnly = ops.stream().allMatch((op) -> op.kind().startsWith("note."));
		DiagramViews.Applied applied;
		if (notesOnly) {
			// notes touch no shape, edge, entity or connection: no layout check, but the lock and the version of the diagram
			int version = planned.stream().allMatch((plan) -> plan.noop) ? diagram.version()
					: this.diagrams.layoutSaved(principal, diagramId);
			applied = new DiagramViews.Applied(Map.of(), Map.of(), version, null, null, 0, List.of(), List.of(), List.of(),
					List.of(), Map.of(), List.of(), List.of());
		}
		else {
			Candidate candidate = candidate(state);
			boolean removalsOnly = ops.stream()
				.allMatch((op) -> "shape.remove".equals(op.kind()) || "edge.remove".equals(op.kind()));
			try {
				applied = this.views.apply(principal, diagram, candidate,
						state.internal ? DiagramViews.Mode.RESTORE : DiagramViews.Mode.SESSION, removalsOnly,
						new AuditEvent.Agent(null, null));
			}
			catch (DiagramViewException ex) {
				MAPPED.set(opOfIssue(ex, state, candidate));
				throw ex;
			}
			catch (io.oea.app.entity.AtomicBatchFailedException ex) {
				MAPPED.set(0);
				throw ex;
			}
		}
		moved.addAll(detach(diagramId, applied));
		writeNotes(principal, diagramId, state);
		return finish(principal, diagramId, diagram, planned, state, applied, keys);
	}

	/** Sets the last position of the threads of the shapes and edges the write removed (design D5 of us-165). */
	private List<UUID> detach(UUID diagramId, DiagramViews.Applied applied) {
		if (applied.storedShapes().isEmpty() && applied.storedEdges().isEmpty()) {
			return List.of();
		}
		Set<UUID> keptShapes = new HashSet<>();
		applied.shapeWrites().forEach((write) -> keptShapes.add(write.id()));
		Set<UUID> keptEdges = new HashSet<>();
		applied.edgeWrites().forEach((write) -> keptEdges.add(write.id()));
		return this.threads.detach(diagramId, applied.storedShapes(), applied.storedEdges(), keptShapes, keptEdges);
	}

	private static int opOfIssue(DiagramViewException ex, State state, Candidate candidate) {
		if (ex.getIssues().isEmpty()) {
			return 0;
		}
		String field = ex.getIssues().get(0).field();
		java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("^(\\w+)\\[(\\d+)]").matcher(field);
		if (!matcher.find()) {
			return 0;
		}
		int i = Integer.parseInt(matcher.group(2));
		Integer op = switch (matcher.group(1)) {
			case "shapes" -> (i < candidate.shapes().size()) ? state.shapeOp.get(candidate.shapes().get(i).id()) : null;
			case "edges" -> (i < candidate.edges().size()) ? state.edgeOp.get(candidate.edges().get(i).id()) : null;
			case "hierarchyLines" -> (i < candidate.lines().size()) ? state.lineOp.get(candidate.lines().get(i).id()) : null;
			case "newEntities" -> (i < state.newEntityOp.size()) ? state.newEntityOp.get(i) : null;
			case "newConnections" -> (i < state.newConnectionOp.size()) ? state.newConnectionOp.get(i) : null;
			case "entityUpdates" -> (i < candidate.updates().size())
					? state.updates.get(candidate.updates().get(i).entityId()).firstOp : null;
			case "parentChanges" -> (i < state.parentOp.size()) ? state.parentOp.get(i) : null;
			default -> null;
		};
		return (op == null) ? 0 : op;
	}

	private Candidate candidate(State state) {
		List<DiagramViews.EntityUpdateInput> updates = new ArrayList<>();
		for (Update update : state.updates.values()) {
			List<EntityInput.PropertyInput> properties = new ArrayList<>();
			update.values.forEach((id, value) -> properties.add(new EntityInput.PropertyInput(id, value)));
			updates.add(new DiagramViews.EntityUpdateInput(update.entityId, update.version, update.name,
					update.description, properties));
		}
		return new Candidate(List.copyOf(state.shapes.values()), List.copyOf(state.newEntities), updates,
				List.copyOf(state.edges.values()), List.copyOf(state.newConnections), List.copyOf(state.lines.values()),
				List.copyOf(state.parents), List.of());
	}

	// ---- the build of the candidate from the operations ---------------------------------------------------------------

	private void plan(OeaPrincipal principal, UUID sessionId, UUID diagramId, State state, Planned plan, Keys keys) {
		Operation op = plan.op;
		switch (op.kind()) {
			case "shape.add" -> shapeAdd(diagramId, state, plan, keys);
			case "shape.set" -> shapeSet(diagramId, state, plan);
			case "shape.remove" -> shapeRemove(diagramId, state, plan);
			case "edge.add" -> edgeAdd(diagramId, state, plan, keys);
			case "edge.set" -> edgeSet(diagramId, state, plan);
			case "edge.remove" -> edgeRemove(diagramId, state, plan);
			case "line.add" -> lineAdd(diagramId, state, plan);
			case "line.remove" -> lineRemove(diagramId, state, plan);
			case "note.add" -> noteAdd(diagramId, state, plan);
			case "note.set" -> noteSet(diagramId, state, plan);
			case "note.remove" -> noteRemove(diagramId, state, plan);
			case "note.link" -> noteLink(diagramId, state, plan, true);
			case "note.unlink" -> noteLink(diagramId, state, plan, false);
			case "entity.create" -> entityCreate(principal, sessionId, diagramId, state, plan, keys);
			case "connection.create" -> connectionCreate(principal, sessionId, diagramId, state, plan, keys);
			case "entity.set" -> entitySet(principal, sessionId, diagramId, state, plan);
			case "entity.parent" -> entityParent(state, plan, keys);
			default -> entityDelete(diagramId, state, plan);
		}
	}

	/** A target that is gone: removed (naming who removed it) or never there. */
	private Rejection gone(UUID diagramId, Planned plan, String type, String id) {
		Operation op = plan.op;
		Optional<DiagramOperationStore.Remover> remover = this.log.removedBy(diagramId, type, id);
		if (remover.isPresent()) {
			if (op.undoOf() != null) {
				return new Rejection("undo-superseded", op.index(), op.target(), "The target was removed.", remover.get().name());
			}
			return new Rejection("deleted", op.index(), op.target(), "The target was removed.", remover.get().name());
		}
		return OperationParser.invalid(op.index(), op.target(), "The target is unknown.");
	}

	private void shapeAdd(UUID diagramId, State state, Planned plan, Keys keys) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "shape";
		plan.targetId = op.target();
		if (state.shapes.containsKey(id)) {
			throw OperationParser.invalid(op.index(), op.target(), "The shape exists.");
		}
		Optional<DiagramOperationStore.Remover> remover = this.log.removedBy(diagramId, "shape", op.target());
		if (remover.isPresent() && op.undoOf() == null && !state.internal) {
			throw new Rejection("deleted", op.index(), op.target(), "The shape was removed.", remover.get().name());
		}
		if (state.shapes.size() >= MAX_SHAPES) {
			throw new Rejection("limit", op.index(), op.target(), "A diagram has at most 2000 shapes.");
		}
		Integer entityId = op.integer("entityId");
		UUID key = op.uuid("newEntityKey");
		if (key != null && !state.batchEntityKeys.containsKey(key)) {
			Integer known = keys.entity(key);
			if (known == null && !batchHasEntityKey(state, key)) {
				throw OperationParser.invalid(op.index(), op.target(), "The key is unknown.");
			}
			if (known != null) {
				entityId = known;
				key = null;
			}
		}
		DiagramViews.ShapeInput shape = new DiagramViews.ShapeInput(id, entityId, key, op.decimal("x"), op.decimal("y"),
				op.decimal("width"), op.decimal("height"), op.uuid("parentShapeId"),
				op.has("collapsed") && op.json().get("collapsed").asBoolean(),
				(op.string("orientation") == null) ? "horizontal" : op.string("orientation"));
		List<Map.Entry<UUID, DiagramViews.ShapeInput>> entries = new ArrayList<>(state.shapes.entrySet());
		int position = entries.size();
		if (op.has("after")) {
			UUID after = op.uuid("after");
			position = 0;
			if (after != null) {
				position = -1;
				for (int i = 0; i < entries.size(); i++) {
					if (entries.get(i).getKey().equals(after)) {
						position = i + 1;
					}
				}
				if (position < 0) {
					throw OperationParser.invalid(op.index(), op.target(), "The shape named by after is unknown.");
				}
			}
		}
		entries.add(position, Map.entry(id, shape));
		state.shapes.clear();
		entries.forEach((entry) -> state.shapes.put(entry.getKey(), entry.getValue()));
		state.shapeOp.put(id, op.index());
		plan.attrs.add(new Attr(null, null, shapeJson(shape)));
	}

	private static boolean batchHasEntityKey(State state, UUID key) {
		return state.newEntities.stream().anyMatch((entity) -> entity.key().equals(key));
	}

	private void shapeSet(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "shape";
		plan.targetId = op.target();
		DiagramViews.ShapeInput shape = state.shapes.get(id);
		if (shape == null) {
			throw gone(diagramId, plan, "shape", op.target());
		}
		BigDecimal x = shape.x();
		BigDecimal y = shape.y();
		BigDecimal width = shape.width();
		BigDecimal height = shape.height();
		UUID parent = shape.parentShapeId();
		boolean collapsed = shape.collapsed();
		String orientation = shape.orientation();
		if (op.has("x")) {
			plan.attrs.add(new Attr("x", number(shape.x()), number(op.decimal("x"))));
			x = op.decimal("x");
		}
		if (op.has("y")) {
			plan.attrs.add(new Attr("y", number(shape.y()), number(op.decimal("y"))));
			y = op.decimal("y");
		}
		if (op.has("width")) {
			plan.attrs.add(new Attr("width", number(shape.width()), number(op.decimal("width"))));
			width = op.decimal("width");
		}
		if (op.has("height")) {
			plan.attrs.add(new Attr("height", number(shape.height()), number(op.decimal("height"))));
			height = op.decimal("height");
		}
		if (op.has("parentShapeId")) {
			plan.attrs.add(new Attr("parentShapeId", text(shape.parentShapeId()), text(op.uuid("parentShapeId"))));
			parent = op.uuid("parentShapeId");
		}
		if (op.has("collapsed")) {
			plan.attrs.add(new Attr("collapsed", MAPPER.valueToTree(shape.collapsed()),
					MAPPER.valueToTree(op.json().get("collapsed").asBoolean())));
			collapsed = op.json().get("collapsed").asBoolean();
		}
		if (op.has("orientation")) {
			plan.attrs.add(new Attr("orientation", MAPPER.valueToTree(shape.orientation()),
					MAPPER.valueToTree(op.string("orientation"))));
			orientation = op.string("orientation");
		}
		DiagramViews.ShapeInput changed = new DiagramViews.ShapeInput(id, shape.entityId(), shape.newEntityKey(), x, y,
				width, height, parent, collapsed, orientation);
		if (op.has("after")) {
			List<Map.Entry<UUID, DiagramViews.ShapeInput>> entries = new ArrayList<>(state.shapes.entrySet());
			int old = -1;
			for (int i = 0; i < entries.size(); i++) {
				if (entries.get(i).getKey().equals(id)) {
					old = i;
				}
			}
			Map.Entry<UUID, DiagramViews.ShapeInput> moved = Map.entry(id, changed);
			entries.remove(old);
			UUID after = op.uuid("after");
			int position = 0;
			if (after != null) {
				position = -1;
				for (int i = 0; i < entries.size(); i++) {
					if (entries.get(i).getKey().equals(after)) {
						position = i + 1;
					}
				}
				if (position < 0) {
					throw OperationParser.invalid(op.index(), op.target(), "The shape named by after is unknown.");
				}
			}
			entries.add(position, moved);
			plan.attrs.add(new Attr("after", text((old > 0) ? entries.get(Math.max(0, old - 1)).getKey() : null), text(after)));
			state.shapes.clear();
			entries.forEach((entry) -> state.shapes.put(entry.getKey(), entry.getValue()));
		}
		else {
			state.shapes.put(id, changed);
		}
		state.shapeOp.put(id, op.index());
	}

	private void shapeRemove(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "shape";
		plan.targetId = op.target();
		DiagramViews.ShapeInput shape = state.shapes.get(id);
		if (shape == null) {
			throw gone(diagramId, plan, "shape", op.target());
		}
		plan.old = shapeJson(shape);
		Set<UUID> removed = new HashSet<>();
		removed.add(id);
		boolean grown = true;
		while (grown) {
			grown = false;
			for (DiagramViews.ShapeInput other : state.shapes.values()) {
				if (!removed.contains(other.id()) && other.parentShapeId() != null && removed.contains(other.parentShapeId())) {
					removed.add(other.id());
					grown = true;
				}
			}
		}
		var shapesNode = MAPPER.createArrayNode();
		var edgesNode = MAPPER.createArrayNode();
		var linesNode = MAPPER.createArrayNode();
		for (UUID gone : removed) {
			if (!gone.equals(id)) {
				shapesNode.add(shapeJson(state.shapes.get(gone)).put("id", gone.toString()));
			}
			state.shapes.remove(gone);
			state.removedShapes.add(gone);
		}
		for (DiagramViews.EdgeInput edge : new ArrayList<>(state.edges.values())) {
			if (removed.contains(edge.sourceShapeId()) || removed.contains(edge.targetShapeId())) {
				edgesNode.add(edgeJson(edge).put("id", edge.id().toString()));
				state.edges.remove(edge.id());
			}
		}
		for (DiagramViews.LineInput line : new ArrayList<>(state.lines.values())) {
			if (removed.contains(line.parentShapeId()) || removed.contains(line.childShapeId())) {
				linesNode.add(MAPPER.createObjectNode()
					.put("id", line.id().toString())
					.put("parentShapeId", line.parentShapeId().toString())
					.put("childShapeId", line.childShapeId().toString()));
				state.lines.remove(line.id());
			}
		}
		var noteLinksNode = MAPPER.createArrayNode();
		for (NoteState note : state.notes.values()) {
			for (UUID removedShape : removed) {
				if (note.links.remove(removedShape)) {
					noteLinksNode.add(MAPPER.createObjectNode()
						.put("noteId", note.id.toString())
						.put("shapeId", removedShape.toString()));
				}
			}
		}
		plan.extra.set("cascade", MAPPER.createObjectNode().set("shapes", shapesNode));
		((ObjectNode) plan.extra.get("cascade")).set("edges", edgesNode);
		((ObjectNode) plan.extra.get("cascade")).set("lines", linesNode);
		((ObjectNode) plan.extra.get("cascade")).set("noteLinks", noteLinksNode);
		plan.old.set("cascade", plan.extra.get("cascade"));
	}

	private void edgeAdd(UUID diagramId, State state, Planned plan, Keys keys) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "edge";
		plan.targetId = op.target();
		if (state.edges.containsKey(id)) {
			throw OperationParser.invalid(op.index(), op.target(), "The edge exists.");
		}
		Optional<DiagramOperationStore.Remover> remover = this.log.removedBy(diagramId, "edge", op.target());
		if (remover.isPresent() && op.undoOf() == null && !state.internal) {
			throw new Rejection("deleted", op.index(), op.target(), "The edge was removed.", remover.get().name());
		}
		if (state.edges.size() >= MAX_EDGES) {
			throw new Rejection("limit", op.index(), op.target(), "A diagram has at most 4000 edges.");
		}
		for (String field : new String[] { "sourceShapeId", "targetShapeId" }) {
			UUID shape = op.uuid(field);
			if (!state.shapes.containsKey(shape) && state.removedShapes.contains(shape)
					|| (!state.shapes.containsKey(shape) && this.log.removedBy(diagramId, "shape", shape.toString()).isPresent())) {
				Optional<DiagramOperationStore.Remover> gone = this.log.removedBy(diagramId, "shape", shape.toString());
				throw new Rejection("deleted", op.index(), op.target(), "A shape of the edge was removed.",
						gone.map(DiagramOperationStore.Remover::name).orElse(null));
			}
		}
		Integer connectionId = op.integer("connectionId");
		UUID key = op.uuid("newConnectionKey");
		if (key != null && !state.batchConnectionKeys.containsKey(key) && state.newConnections.stream().noneMatch((c) -> c.key().equals(op.uuid("newConnectionKey")))) {
			Integer known = keys.connection(key);
			if (known == null) {
				throw OperationParser.invalid(op.index(), op.target(), "The key is unknown.");
			}
			connectionId = known;
			key = null;
		}
		state.edges.put(id, new DiagramViews.EdgeInput(id, connectionId, key, op.uuid("sourceShapeId"),
				op.uuid("targetShapeId"), points(op), op.string("routing")));
		state.edgeOp.put(id, op.index());
	}

	private void edgeSet(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "edge";
		plan.targetId = op.target();
		DiagramViews.EdgeInput edge = state.edges.get(id);
		if (edge == null) {
			throw gone(diagramId, plan, "edge", op.target());
		}
		List<DiagramViews.Point> points = op.has("points") ? points(op) : edge.points();
		String routing = op.has("routing") ? op.string("routing") : edge.routing();
		if (op.has("points")) {
			plan.attrs.add(new Attr("points", pointsJson(edge.points()), pointsJson(points)));
		}
		if (op.has("routing")) {
			plan.attrs.add(new Attr("routing", MAPPER.valueToTree(edge.routing()), MAPPER.valueToTree(routing)));
		}
		state.edges.put(id, new DiagramViews.EdgeInput(id, edge.connectionId(), edge.newConnectionKey(),
				edge.sourceShapeId(), edge.targetShapeId(), points, routing));
		state.edgeOp.put(id, op.index());
	}

	private void edgeRemove(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "edge";
		plan.targetId = op.target();
		DiagramViews.EdgeInput edge = state.edges.get(id);
		if (edge == null) {
			throw gone(diagramId, plan, "edge", op.target());
		}
		plan.old = edgeJson(edge);
		state.edges.remove(id);
	}

	private void lineAdd(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "line";
		plan.targetId = op.target();
		if (state.lines.containsKey(id)) {
			throw OperationParser.invalid(op.index(), op.target(), "The line exists.");
		}
		Optional<DiagramOperationStore.Remover> remover = this.log.removedBy(diagramId, "line", op.target());
		if (remover.isPresent() && op.undoOf() == null && !state.internal) {
			throw new Rejection("deleted", op.index(), op.target(), "The line was removed.", remover.get().name());
		}
		if (state.lines.size() >= MAX_LINES) {
			throw new Rejection("limit", op.index(), op.target(), "A diagram has at most 4000 hierarchy lines.");
		}
		state.lines.put(id, new DiagramViews.LineInput(id, op.uuid("parentShapeId"), op.uuid("childShapeId")));
		state.lineOp.put(id, op.index());
	}

	private void lineRemove(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "line";
		plan.targetId = op.target();
		DiagramViews.LineInput line = state.lines.get(id);
		if (line == null) {
			throw gone(diagramId, plan, "line", op.target());
		}
		plan.old = MAPPER.createObjectNode()
			.put("parentShapeId", line.parentShapeId().toString())
			.put("childShapeId", line.childShapeId().toString());
		state.lines.remove(id);
	}

	// ---- sticky notes (change us-165-diagram-notes-and-threads D1) -------------------------------------------------------

	private void noteAdd(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "note";
		plan.targetId = op.target();
		if (state.notes.containsKey(id)) {
			throw OperationParser.invalid(op.index(), op.target(), "The note exists.");
		}
		Optional<DiagramOperationStore.Remover> remover = this.log.removedBy(diagramId, "note", op.target());
		if (remover.isPresent() && op.undoOf() == null && !state.internal) {
			throw new Rejection("deleted", op.index(), op.target(), "The note was removed.", remover.get().name());
		}
		if (state.notes.size() >= MAX_NOTES) {
			throw new Rejection("limit", op.index(), op.target(), "A diagram has at most 500 notes.");
		}
		int z = op.has("z") ? op.integer("z")
				: Math.min(OperationParser.MAX_Z, state.notes.values().stream().mapToInt((note) -> note.z + 1).max().orElse(0));
		NoteState note = new NoteState(id, op.string("text"), op.has("color") ? op.string("color") : "yellow",
				op.has("hiddenInExport") && op.json().get("hiddenInExport").asBoolean(), op.decimal("x"), op.decimal("y"),
				op.decimal("width"), op.decimal("height"), z, Set.of());
		state.notes.put(id, note);
		plan.extra.put("z", z).put("color", note.color).put("hiddenInExport", note.hiddenInExport);
		plan.attrs.add(new Attr(null, null, note.json(false)));
	}

	private void noteSet(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "note";
		plan.targetId = op.target();
		NoteState note = state.notes.get(id);
		if (note == null) {
			throw gone(diagramId, plan, "note", op.target());
		}
		if (op.has("text")) {
			plan.attrs.add(new Attr("text", MAPPER.valueToTree(note.text), MAPPER.valueToTree(op.string("text"))));
			note.text = op.string("text");
		}
		if (op.has("color")) {
			plan.attrs.add(new Attr("color", MAPPER.valueToTree(note.color), MAPPER.valueToTree(op.string("color"))));
			note.color = op.string("color");
		}
		if (op.has("hiddenInExport")) {
			boolean value = op.json().get("hiddenInExport").asBoolean();
			plan.attrs.add(new Attr("hiddenInExport", MAPPER.valueToTree(note.hiddenInExport), MAPPER.valueToTree(value)));
			note.hiddenInExport = value;
		}
		if (op.has("x")) {
			plan.attrs.add(new Attr("x", number(note.x), number(op.decimal("x"))));
			note.x = op.decimal("x");
		}
		if (op.has("y")) {
			plan.attrs.add(new Attr("y", number(note.y), number(op.decimal("y"))));
			note.y = op.decimal("y");
		}
		if (op.has("width")) {
			plan.attrs.add(new Attr("width", number(note.width), number(op.decimal("width"))));
			note.width = op.decimal("width");
		}
		if (op.has("height")) {
			plan.attrs.add(new Attr("height", number(note.height), number(op.decimal("height"))));
			note.height = op.decimal("height");
		}
		if (op.has("z")) {
			plan.attrs.add(new Attr("z", MAPPER.valueToTree(note.z), MAPPER.valueToTree(op.integer("z"))));
			note.z = op.integer("z");
		}
	}

	private void noteRemove(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		plan.targetType = "note";
		plan.targetId = op.target();
		NoteState note = state.notes.get(id);
		if (note == null) {
			throw gone(diagramId, plan, "note", op.target());
		}
		plan.old = note.json(true);
		state.notes.remove(id);
	}

	private void noteLink(UUID diagramId, State state, Planned plan, boolean link) {
		Operation op = plan.op;
		UUID id = UUID.fromString(op.target());
		UUID shape = op.uuid("shapeId");
		plan.targetType = "note";
		plan.targetId = op.target();
		NoteState note = state.notes.get(id);
		if (note == null) {
			throw gone(diagramId, plan, "note", op.target());
		}
		String attribute = "link:" + shape;
		if (link) {
			if (!state.shapes.containsKey(shape)) {
				Optional<DiagramOperationStore.Remover> remover = this.log.removedBy(diagramId, "shape", shape.toString());
				if (remover.isPresent()) {
					throw new Rejection("deleted", op.index(), op.target(), "The shape was removed.", remover.get().name());
				}
				throw OperationParser.invalid(op.index(), op.target(), "The shape is not shown in the diagram.");
			}
			if (note.links.contains(shape)) {
				plan.noop = true;
				return;
			}
			if (note.links.size() >= MAX_NOTE_LINKS) {
				throw new Rejection("limit", op.index(), op.target(), "A note has at most 20 links.");
			}
			note.links.add(shape);
			plan.attrs.add(new Attr(attribute, null, MAPPER.valueToTree(shape.toString())));
		}
		else {
			if (!note.links.remove(shape)) {
				plan.noop = true;
				return;
			}
			plan.attrs.add(new Attr(attribute, MAPPER.valueToTree(shape.toString()), null));
		}
	}

	/** Writes the difference between the notes as stored and as the message left them. */
	private void writeNotes(OeaPrincipal principal, UUID diagramId, State state) {
		if (!state.notesLoaded) {
			return;
		}
		var now = this.clock.instant();
		List<DiagramNoteStore.NoteWrite> inserts = new ArrayList<>();
		List<DiagramNoteStore.NoteWrite> updates = new ArrayList<>();
		List<DiagramNoteStore.Link> added = new ArrayList<>();
		List<DiagramNoteStore.Link> removed = new ArrayList<>();
		for (NoteState note : state.notes.values()) {
			NoteState before = state.notesBefore.get(note.id);
			var write = new DiagramNoteStore.NoteWrite(note.id, note.text, note.color, note.hiddenInExport, note.x, note.y,
					note.width, note.height, note.z, principal.personId(), now);
			if (before == null) {
				inserts.add(write);
				note.links.forEach((shape) -> added.add(new DiagramNoteStore.Link(note.id, shape)));
				continue;
			}
			if (!before.sameFields(note)) {
				updates.add(write);
			}
			note.links.stream()
				.filter((shape) -> !before.links.contains(shape))
				.forEach((shape) -> added.add(new DiagramNoteStore.Link(note.id, shape)));
			before.links.stream()
				.filter((shape) -> !note.links.contains(shape))
				.forEach((shape) -> removed.add(new DiagramNoteStore.Link(note.id, shape)));
		}
		List<UUID> deleted = state.notesBefore.keySet().stream().filter((id) -> !state.notes.containsKey(id)).toList();
		this.notes.delete(diagramId, deleted);
		this.notes.insert(diagramId, inserts);
		this.notes.update(diagramId, updates);
		this.notes.removeLinks(removed);
		this.notes.addLinks(added);
	}

	private void entityCreate(OeaPrincipal principal, UUID sessionId, UUID diagramId, State state, Planned plan, Keys keys) {
		Operation op = plan.op;
		UUID key = op.uuid("newEntityKey");
		plan.targetType = "entity";
		plan.entityKey = key;
		Integer parentId = op.integer("parentEntityId");
		UUID parentKey = op.uuid("parentNewEntityKey");
		if (parentKey != null && !batchHasEntityKey(state, parentKey)) {
			Integer known = keys.entity(parentKey);
			if (known == null) {
				throw OperationParser.invalid(op.index(), op.target(), "The key of the parent is unknown.");
			}
			parentId = known;
			parentKey = null;
		}
		state.newEntities.add(new DiagramViews.NewEntityInput(key, op.uuid("metatypeId"), op.string("name"),
				op.string("description"), values(principal, sessionId, diagramId, op), parentId, parentKey));
		state.newEntityOp.add(op.index());
		state.batchEntityKeys.put(key, -1);
		plan.attrs.add(new Attr(null, null, createdJson(op)));
	}

	private void connectionCreate(OeaPrincipal principal, UUID sessionId, UUID diagramId, State state, Planned plan, Keys keys) {
		Operation op = plan.op;
		UUID key = op.uuid("newConnectionKey");
		plan.targetType = "connection";
		plan.connectionKey = key;
		Integer targetId = op.integer("targetEntityId");
		UUID targetKey = op.uuid("targetNewEntityKey");
		if (targetKey != null && !batchHasEntityKey(state, targetKey)) {
			Integer known = keys.entity(targetKey);
			if (known == null) {
				throw OperationParser.invalid(op.index(), op.target(), "The key of the target is unknown.");
			}
			targetId = known;
			targetKey = null;
		}
		state.newConnections.add(new DiagramViews.NewConnectionInput(key, op.uuid("metatypeId"), op.string("name"),
				op.string("description"), values(principal, sessionId, diagramId, op), op.uuid("sourceShapeId"),
				op.integer("sourceEdgeConnectionId"), targetId, targetKey));
		state.newConnectionOp.add(op.index());
		state.batchConnectionKeys.put(key, -1);
		plan.attrs.add(new Attr(null, null, createdJson(op)));
	}

	private void entitySet(OeaPrincipal principal, UUID sessionId, UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		int entityId = Integer.parseInt(op.target());
		plan.targetId = op.target();
		plan.objectId = entityId;
		Optional<EntityStore.StoredEntity> stored = (state.entityCache != null)
				? Optional.ofNullable(state.entityCache.get(entityId)) : this.entityStore.find(entityId);
		if (stored.isEmpty()) {
			throw OperationParser.invalid(op.index(), op.target(), "The entity is unknown.");
		}
		EntityStore.StoredEntity entity = stored.get();
		if (entity.deleted()) {
			throw gone(diagramId, plan, "entity", op.target());
		}
		var ref = (state.refCache != null) ? state.refCache.get(entityId) : this.shapes.entities(List.of(entityId)).get(entityId);
		plan.targetType = (ref != null && ref.connection()) ? "connection" : "entity";
		Update update = state.updates.computeIfAbsent(entityId, (id) -> new Update(id, entity.version(), op.index()));
		String attribute = op.string("attribute");
		switch (attribute) {
			case "name" -> {
				plan.attrs.add(new Attr("name", MAPPER.valueToTree((update.name != null) ? update.name : entity.name()),
						MAPPER.valueToTree(op.string("value"))));
				update.name = op.string("value");
			}
			case "description" -> {
				String old = (update.description != null) ? update.description : entity.description();
				plan.attrs.add(new Attr("description", (old == null) ? null : MAPPER.valueToTree(old),
						(op.string("value") == null) ? null : MAPPER.valueToTree(op.string("value"))));
				update.description = (op.string("value") == null) ? "" : op.string("value");
			}
			default -> {
				UUID property = op.valueProperty();
				String value = valueText(principal, sessionId, diagramId, op, property);
				String old = update.values.containsKey(property) ? update.values.get(property)
						: text(((state.valueCache != null) ? state.valueCache.get(entityId) : this.entityStore.values(entityId))
							.get(property));
				plan.attrs.add(new Attr(attribute, (old == null || old.isEmpty()) ? null : MAPPER.valueToTree(old),
						value.isEmpty() ? null : MAPPER.valueToTree(value)));
				update.values.put(property, value);
			}
		}
	}

	private void entityParent(State state, Planned plan, Keys keys) {
		Operation op = plan.op;
		int entityId = Integer.parseInt(op.target());
		plan.targetType = "entity";
		plan.targetId = op.target();
		plan.objectId = entityId;
		EntityStore.StoredEntity entity = this.entityStore.find(entityId)
			.orElseThrow(() -> OperationParser.invalid(op.index(), op.target(), "The entity is unknown."));
		if (entity.deleted()) {
			throw new Rejection("deleted", op.index(), op.target(), "The entity is deleted.");
		}
		Integer parent = op.integer("parentEntityId");
		UUID parentKey = op.uuid("parentNewEntityKey");
		if (parentKey != null && !batchHasEntityKey(state, parentKey)) {
			Integer known = keys.entity(parentKey);
			if (known == null) {
				throw OperationParser.invalid(op.index(), op.target(), "The key of the parent is unknown.");
			}
			parent = known;
			parentKey = null;
		}
		plan.attrs.add(new Attr("parent", (entity.parentEntityId() == null) ? null : MAPPER.valueToTree(entity.parentEntityId()),
				(parent == null) ? null : MAPPER.valueToTree(parent)));
		state.parents.add(new DiagramViews.ParentChangeInput(entityId, entity.version(), parent, parentKey));
		state.parentOp.add(op.index());
	}

	private void entityDelete(UUID diagramId, State state, Planned plan) {
		Operation op = plan.op;
		int entityId = Integer.parseInt(op.target());
		plan.targetId = op.target();
		plan.objectId = entityId;
		Optional<EntityStore.StoredEntity> stored = this.entityStore.find(entityId);
		if (stored.isEmpty()) {
			throw OperationParser.invalid(op.index(), op.target(), "The entity is unknown.");
		}
		if (stored.get().deleted()) {
			throw gone(diagramId, plan, "entity", op.target());
		}
		var ref = this.shapes.entities(List.of(entityId)).get(entityId);
		plan.targetType = (ref != null && ref.connection()) ? "connection" : "entity";
		plan.old.put("name", stored.get().name()).put("version", stored.get().version());
		state.deletes.add(plan);
	}

	/** The text of the value of an {@code entity.set} or of a value of a create; a {@code valueRef} is resolved. */
	private String valueText(OeaPrincipal principal, UUID sessionId, UUID diagramId, Operation op, UUID property) {
		String ref = op.string("valueRef");
		if (ref != null) {
			CollaborationValueTokens.Binding binding = new CollaborationValueTokens.Binding(principal.personId(), sessionId,
					diagramId, Integer.parseInt(op.target()), property);
			return this.tokens.peek(ref, binding)
				.orElseThrow(() -> new Rejection("value-ref-invalid", op.index(), op.target(), "The value token is not valid."));
		}
		String value = op.string("value");
		return (value == null) ? "" : value;
	}

	private List<EntityInput.PropertyInput> values(OeaPrincipal principal, UUID sessionId, UUID diagramId, Operation op) {
		List<EntityInput.PropertyInput> values = new ArrayList<>();
		JsonNode array = op.json().get("values");
		if (array != null) {
			for (JsonNode node : array) {
				if (node.has("valueRef")) {
					throw new Rejection("value-ref-invalid", op.index(), op.target(), "A new entity takes no value token.");
				}
				values.add(new EntityInput.PropertyInput(UUID.fromString(node.get("propertyDefId").asString()),
						node.has("value") && !node.get("value").isNull() ? node.get("value").asString() : ""));
			}
		}
		return values;
	}

	// ---- undo (D9) --------------------------------------------------------------------------------------------------------

	private void undoChecks(OeaPrincipal principal, UUID diagramId, List<Planned> planned) {
		java.util.OptionalLong barrier = planned.stream().anyMatch((plan) -> plan.op.undoOf() != null)
				? this.restoreStore.latestBarrier(diagramId) : java.util.OptionalLong.empty();
		for (Planned plan : planned) {
			Operation op = plan.op;
			if (op.undoOf() == null || plan.noop) {
				continue;
			}
			// a restore cannot be undone, and no undo reaches back across it (design D5 of us-166-diagram-checkpoints)
			if (barrier.isPresent() && op.undoOf() <= barrier.getAsLong()) {
				throw new Rejection("not-undoable", op.index(), op.target(), "This change cannot be undone.");
			}
			List<DiagramOperationStore.Row> undone = this.log.operation(diagramId, op.undoOf());
			if (undone.isEmpty() || undone.get(0).personId() != principal.personId()
					|| "entity.delete".equals(undone.get(0).kind())) {
				throw new Rejection("not-undoable", op.index(), op.target(), "This change cannot be undone.");
			}
			if ("entity.delete".equals(op.kind())) {
				boolean creation = undone.stream()
					.anyMatch((row) -> ("entity.create".equals(row.kind()) || "connection.create".equals(row.kind()))
							&& Objects.equals(row.targetId(), op.target()));
				if (!creation) {
					throw new Rejection("not-undoable", op.index(), op.target(), "This change cannot be undone.");
				}
				continue;
			}
			if (plan.targetType == null || plan.targetId == null) {
				continue;
			}
			List<String> attributes = plan.attrs.isEmpty() ? java.util.Collections.singletonList((String) null)
					: plan.attrs.stream().map(Attr::attribute).toList();
			for (String attribute : attributes) {
				Optional<String> other = this.log.changedByOtherSince(diagramId, plan.targetType, plan.targetId, attribute,
						op.undoOf(), principal.personId());
				if (other.isPresent()) {
					throw new Rejection("undo-superseded", op.index(), op.target(), "Changed since by another person.",
							other.get());
				}
			}
		}
	}

	/** The references that make the undo of a creation refuse (design D9, items 1 to 5 and the blocks of the deletion). */
	private void creationUndoChecks(OeaPrincipal principal, UUID diagramId, Planned plan) {
		int entityId = Integer.parseInt(plan.op.target());
		Optional<DiagramOperationStore.Reference> other = this.log.referencedByOthers(entityId, principal.personId());
		if (other.isPresent()) {
			throw new Rejection("undo-superseded", plan.op.index(), plan.op.target(), "Changed since by another person.",
					other.get().person());
		}
		// rule 6 of the design (decision recorded in its Implementation Notes): an active solution with changes on the entity
		// counts like any other use ({@code undo-superseded}); an open issue is refused by the deletion itself ({@code entity-blocked})
		if (!this.deletions.preview(principal, entityId).solutions().isEmpty()) {
			throw new Rejection("undo-superseded", plan.op.index(), plan.op.target(), "Used by an active solution.", null);
		}
	}

	// ---- after the apply ------------------------------------------------------------------------------------------------

	private Accepted finish(OeaPrincipal principal, UUID diagramId, Diagrams.Diagram diagram, List<Planned> planned,
			State state, DiagramViews.Applied applied, Keys keys) {
		Map<UUID, Integer> createdEntities = applied.createdEntities();
		Map<UUID, Integer> createdConnections = applied.createdConnections();
		Map<Integer, List<Integer>> deletedBy = new HashMap<>();
		for (Planned plan : state.deletes) {
			int id = Integer.parseInt(plan.op.target());
			if (plan.op.undoOf() != null) {
				creationUndoChecks(principal, diagramId, plan);
			}
			Map<String, Object> extra = (plan.op.undoOf() == null)
					? (state.internal ? Map.<String, Object>of("reason", "diagram-restore", "diagramId", diagramId.toString())
							: Map.<String, Object>of())
					: Map.of("undoOf", plan.op.undoOf(), "reason", "undo-of-creation");
			List<Integer> deleted = this.deletions.delete(principal, id, expectedVersion(plan), extra,
					state.deletes.stream().map((other) -> Integer.parseInt(other.op.target())).toList());
			deletedBy.put(plan.op.index(), deleted);
		}
		int logged = (int) planned.stream().filter((plan) -> !plan.noop).count();
		if (logged == 0) {
			// only no-op links: acknowledged with the current numbers, nothing logged, versioned or audited
			long current = this.log.current(diagramId);
			List<ObjectNode> none = planned.stream().map((plan) -> MAPPER.createObjectNode()).toList();
			return new Accepted(current, current, applied.version(), none, new LinkedHashMap<>(), List.of());
		}
		long first = this.log.reserve(diagramId, logged);
		DiagramVersions.Touch touch = this.versions.begin(diagramId, principal.personId());
		// the versions of the entities the operations change, read once after the write
		Set<Integer> versionOf = new HashSet<>(createdEntities.values());
		versionOf.addAll(createdConnections.values());
		Map<Integer, Long> firstSeqOf = new LinkedHashMap<>();
		long counted = first;
		for (Planned plan : planned) {
			if (plan.noop) {
				continue;
			}
			long at = counted++;
			if (plan.op.kind().equals("entity.set") || plan.op.kind().equals("entity.parent")) {
				versionOf.add(Integer.parseInt(plan.op.target()));
			}
			if (state.internal && plan.objectId != null && !plan.op.layoutKind()) {
				firstSeqOf.putIfAbsent(plan.objectId, at);
			}
		}
		Map<Integer, EntityStore.StoredEntity> versionsAfter = this.entityStore.findAll(versionOf);
		if (state.internal) {
			touch.prepare(firstSeqOf);
		}
		Map<Integer, Instant> deletedAtOf = this.restoreStore.deletedAt(state.deletes.stream()
			.map((plan) -> Integer.parseInt(plan.op.target()))
			.toList());
		List<DiagramOperationStore.Row> rows = new ArrayList<>();
		List<ObjectNode> old = new ArrayList<>();
		List<AppliedOp> appliedOps = new ArrayList<>();
		Map<String, Integer> created = new LinkedHashMap<>();
		var now = this.clock.instant();
		long diagramVersion = applied.version();
		long next = first;
		for (int i = 0; i < planned.size(); i++) {
			Planned plan = planned.get(i);
			if (plan.noop) {
				old.add(MAPPER.createObjectNode());
				continue;
			}
			long seq = next++;
			ObjectNode op = (ObjectNode) plan.op.json().deepCopy();
			if (op.has("valueRef") && !plan.attrs.isEmpty()) {
				// the others receive the value itself, filtered per reader; the token stays between the sender and the server
				op.remove("valueRef");
				var uploaded = plan.attrs.get(0).newValue();
				op.set("value", (uploaded == null) ? MAPPER.nullNode() : uploaded);
			}
			int entityOfOp = 0;
			Integer entityVersion = null;
			if (plan.entityKey != null) {
				int id = createdEntities.get(plan.entityKey);
				plan.targetId = Integer.toString(id);
				plan.objectId = id;
				op.set("created", MAPPER.createObjectNode().put("entityId", id));
				created.put(plan.entityKey.toString(), id);
				entityOfOp = id;
				entityVersion = Optional.ofNullable(versionsAfter.get(id)).map(EntityStore.StoredEntity::version).orElse(null);
			}
			else if (plan.connectionKey != null) {
				int id = createdConnections.get(plan.connectionKey);
				plan.targetId = Integer.toString(id);
				plan.objectId = id;
				op.set("created", MAPPER.createObjectNode().put("connectionId", id));
				created.put(plan.connectionKey.toString(), id);
				entityOfOp = id;
				entityVersion = Optional.ofNullable(versionsAfter.get(id)).map(EntityStore.StoredEntity::version).orElse(null);
			}
			else if (plan.op.kind().equals("entity.set") || plan.op.kind().equals("entity.parent")) {
				entityOfOp = Integer.parseInt(plan.op.target());
				entityVersion = Optional.ofNullable(versionsAfter.get(entityOfOp)).map(EntityStore.StoredEntity::version).orElse(null);
			}
			else if (plan.op.kind().equals("entity.delete")) {
				List<Integer> deleted = deletedBy.get(plan.op.index());
				var list = MAPPER.createArrayNode();
				deleted.forEach(list::add);
				op.set("deleted", list);
				plan.old.set("deleted", list);
				// the time of the soft deletion tells a later deletion elsewhere apart (design D7 of us-166-diagram-checkpoints)
				Instant deletedAt = deletedAtOf.get(Integer.parseInt(plan.op.target()));
				if (deletedAt != null) {
					plan.old.put("deletedAt", deletedAt.toString());
				}
			}
			if (plan.extra.has("cascade")) {
				op.set("cascade", plan.extra.get("cascade"));
			}
			if ("note.add".equals(plan.op.kind())) {
				// the others draw the note as the server stored it
				op.setAll(plan.extra);
			}
			op.put("serverSeq", seq);
			long versionId = touch.of(plan.op.layoutKind() ? null : plan.objectId, seq);
			List<Attr> attrs = plan.attrs.isEmpty() ? List.of(new Attr(null, plan.old.isEmpty() ? null : plan.old, null))
					: plan.attrs;
			for (Attr attr : attrs) {
				rows.add(new DiagramOperationStore.Row(seq, plan.op.kind(), plan.targetType, plan.targetId, attr.attribute(),
						json(attr.oldValue()), json(attr.newValue()), entityVersion, principal.personId(), now, versionId,
						plan.op.undoOf()));
			}
			ObjectNode oldNode = MAPPER.createObjectNode();
			for (Attr attr : plan.attrs) {
				oldNode.set((attr.attribute() == null) ? "value" : attr.attribute(), attr.oldValue());
			}
			plan.old.properties().forEach((entry) -> oldNode.set(entry.getKey(), entry.getValue()));
			old.add(oldNode);
			appliedOps.add(new AppliedOp(seq, diagramVersion, op, entityOfOp, principal.personId()));
			if (plan.op.layoutKind()) {
				audit(principal, diagramId, seq, plan);
			}
		}
		this.log.append(diagramId, rows);
		touch.flush();
		keys.remember(createdEntities, createdConnections);
		return new Accepted(first, first + logged - 1, diagramVersion, old, created, appliedOps);
	}

	private static Long expectedVersion(Planned plan) {
		Integer version = plan.op.integer("expectedVersion");
		return (version == null) ? (long) plan.old.path("version").asInt() : version.longValue();
	}

	private void audit(OeaPrincipal principal, UUID diagramId, long seq, Planned plan) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("diagramId", diagramId.toString());
		details.put("serverSeq", seq);
		details.put("kind", plan.op.kind());
		details.put("target", plan.targetId);
		details.put("attributes", plan.attrs.stream().map(Attr::attribute).filter(Objects::nonNull).toList());
		if (plan.op.undoOf() != null) {
			details.put("undoOf", plan.op.undoOf());
		}
		this.audit.append(new AuditEvent("diagram.operation-applied", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "diagram",
				diagramId.toString(), details));
	}

	// ---- the restore of a state (change us-166-diagram-checkpoints D5) -------------------------------------------------

	/** An entity or connection the restore deletes softly no more: it is restored with the version read under the lock. */
	public record Undelete(int entityId, long version) {
	}

	/** The outcome of a restore: its positions, the number of rows it wrote and the threads that moved. */
	public record RestoreApplied(long firstSeq, long lastSeq, int rows, long diagramVersion, List<UUID> moved) {
	}

	private static final Keys NO_KEYS = new Keys() {

		@Override
		public Integer entity(UUID key) {
			return null;
		}

		@Override
		public Integer connection(UUID key) {
			return null;
		}

		@Override
		public void remember(Map<UUID, Integer> entities, Map<UUID, Integer> connections) {
		}

	};

	/**
	 * Applies the planned operations of a restore as operations of the person: the versions of the person are closed
	 * ({@code restore}) first and at the end, the entities to restore come back, then the operations run through the checks of
	 * the operation path with the relaxations of a restore (no limit of 500, an add may re-use a removed ID, the soft deletions
	 * after the layout with the reason {@code diagram-restore}). The caller holds the sequencer and runs in a transaction; an
	 * operation the path refuses throws {@link DiagramStateException} {@code RESTORE_FAILED} and the caller rolls back.
	 */
	@org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
	public RestoreApplied applyRestore(OeaPrincipal principal, UUID diagramId, List<Undelete> undeletes, List<JsonNode> nodes) {
		this.versions.closeForRestore(diagramId, principal.personId());
		long start = this.log.current(diagramId);
		Map<Integer, Instant> deletedAt = this.restoreStore.deletedAt(undeletes.stream().map(Undelete::entityId).toList());
		for (Undelete undelete : undeletes) {
			try {
				this.deletions.undelete(principal, undelete.entityId(), undelete.version(),
						Map.of("reason", "diagram-restore", "diagramId", diagramId.toString()));
			}
			catch (RuntimeException ex) {
				throw failed(Integer.toString(undelete.entityId()), ex);
			}
		}
		List<Operation> ops = new ArrayList<>();
		List<UUID> moved = new ArrayList<>();
		Accepted accepted = null;
		try {
			for (int i = 0; i < nodes.size(); i++) {
				ops.add(OperationParser.parse(nodes.get(i), i));
			}
			if (!ops.isEmpty()) {
				accepted = apply(principal, null, diagramId, ops, NO_KEYS, moved, true);
			}
		}
		catch (Rejection rejection) {
			throw new DiagramStateException(DiagramStateException.Reason.RESTORE_FAILED,
					"The operation path refused " + rejection.target() + ": " + rejection.getMessage(), rejection.target(),
					rejection.code());
		}
		catch (RuntimeException ex) {
			Rejected rejected = map(ex, ops);
			throw new DiagramStateException(DiagramStateException.Reason.RESTORE_FAILED,
					"The operation path refused " + rejected.target() + ": " + rejected.message(), rejected.target(), rejected.code());
		}
		long first = (accepted == null) ? 0 : accepted.firstSeq();
		long last = (accepted == null) ? 0 : accepted.lastSeq();
		long version = (accepted == null) ? this.diagrams.lockCurrent(diagramId).version() : accepted.diagramVersion();
		if (!undeletes.isEmpty()) {
			long reserved = this.log.reserve(diagramId, undeletes.size());
			DiagramVersions.Touch touch = this.versions.begin(diagramId, principal.personId());
			List<DiagramOperationStore.Row> rows = new ArrayList<>();
			var now = this.clock.instant();
			long seq = reserved;
			for (Undelete undelete : undeletes) {
				ObjectNode old = MAPPER.createObjectNode();
				Instant was = deletedAt.get(undelete.entityId());
				if (was != null) {
					old.put("deletedAt", was.toString());
				}
				var ref = this.shapes.entities(List.of(undelete.entityId())).get(undelete.entityId());
				Integer entityVersion = this.entityStore.find(undelete.entityId()).map(EntityStore.StoredEntity::version).orElse(null);
				rows.add(new DiagramOperationStore.Row(seq, "entity.undelete", (ref != null && ref.connection()) ? "connection" : "entity",
						Integer.toString(undelete.entityId()), null, json(old), null, entityVersion, principal.personId(), now,
						touch.of(undelete.entityId(), seq), null));
				seq++;
			}
			this.log.append(diagramId, rows);
			touch.flush();
			first = (accepted == null) ? reserved : Math.min(first, reserved);
			last = seq - 1;
		}
		this.versions.closeForRestore(diagramId, principal.personId());
		if (accepted == null && undeletes.isEmpty()) {
			first = start;
			last = start;
		}
		return new RestoreApplied(first, last, 0, version, moved);
	}

	private DiagramStateException failed(String target, RuntimeException ex) {
		LOG.debug("A restore could not restore {}: {}", target, ex.toString());
		return new DiagramStateException(DiagramStateException.Reason.RESTORE_FAILED,
				"The restore of " + target + " was refused: " + ex.getMessage(), target, ex.getClass().getSimpleName());
	}

	// ---- the save through the API (design D4) -------------------------------------------------------------------------

	private PresenceRegistry registry;

	private AppliedFilter filter;

	/** Wired after construction: the registry and the filter depend on nothing of the operations. */
	@org.springframework.beans.factory.annotation.Autowired
	void connections(PresenceRegistry registry, AppliedFilter filter) {
		this.registry = registry;
		this.filter = filter;
	}

	/**
	 * Saves the layout of the API ({@code saveDiagramView}) under the sequencer of the diagram: the accepted save is logged as
	 * operations of its principal and reaches the open sessions in order (design D4 of us-162-diagram-co-editing); its audit
	 * stays {@code diagram.layout-saved}.
	 */
	public DiagramViews.View save(OeaPrincipal principal, UUID diagramId, Long expectedVersion, Candidate candidate,
			AuditEvent.Agent agent) {
		return this.sequencer.run(diagramId, () -> {
			List<AppliedOp> pending = new ArrayList<>();
			List<UUID> moved = new ArrayList<>();
			DiagramViews.View view = this.views.save(principal, diagramId, expectedVersion, candidate, agent, (applied) -> {
				pending.addAll(logSave(principal, diagramId, candidate, applied));
				moved.addAll(detach(diagramId, applied));
			});
			publish(principal, diagramId, pending);
			this.threads.publishMoved(diagramId, moved);
			return view;
		});
	}

	/** Sends the operations to the open sessions of the diagram, in the order of their numbers. */
	private void publish(OeaPrincipal principal, UUID diagramId, List<AppliedOp> pending) {
		if (pending.isEmpty() || this.registry == null) {
			return;
		}
		Participant author = new Participant(UUID.randomUUID(), principal.personId(), principal.displayName(), 0);
		for (AppliedOp applied : pending) {
			this.registry.broadcast(diagramId, (recipient) -> CollaborationMessages.applied(author, applied,
					this.filter.forRecipient(recipient.principal(), diagramId, applied)));
		}
	}

	private List<AppliedOp> logSave(OeaPrincipal principal, UUID diagramId, Candidate candidate, DiagramViews.Applied applied) {
		List<Planned> logged = new ArrayList<>();
		Map<UUID, StoredShape> storedShapes = new HashMap<>();
		applied.storedShapes().forEach((shape) -> storedShapes.put(shape.id(), shape));
		Set<UUID> kept = new HashSet<>();
		for (var write : applied.shapeWrites()) {
			kept.add(write.id());
			StoredShape before = storedShapes.get(write.id());
			if (before == null || before.hidden()) {
				Planned plan = saved("shape.add", "shape", write.id().toString());
				plan.attrs.add(new Attr(null, null, shapeJson(write)));
				plan.json.setAll(shapeJson(write));
				logged.add(plan);
				continue;
			}
			Planned plan = saved("shape.set", "shape", write.id().toString());
			compare(plan, "x", before.x(), write.x());
			compare(plan, "y", before.y(), write.y());
			compare(plan, "width", before.width(), write.width());
			compare(plan, "height", before.height(), write.height());
			if (!Objects.equals(before.parentShapeId(), write.parentShapeId())) {
				plan.attrs.add(new Attr("parentShapeId", text(before.parentShapeId()), text(write.parentShapeId())));
				plan.json.set("parentShapeId", text(write.parentShapeId()));
			}
			if (before.collapsed() != write.collapsed()) {
				plan.attrs.add(new Attr("collapsed", MAPPER.valueToTree(before.collapsed()), MAPPER.valueToTree(write.collapsed())));
				plan.json.put("collapsed", write.collapsed());
			}
			if (!Objects.equals(before.orientation(), write.orientation())) {
				plan.attrs.add(new Attr("orientation", MAPPER.valueToTree(before.orientation()), MAPPER.valueToTree(write.orientation())));
				plan.json.put("orientation", write.orientation());
			}
			if (!plan.attrs.isEmpty()) {
				logged.add(plan);
			}
		}
		for (StoredShape before : applied.storedShapes()) {
			if (!before.hidden() && !kept.contains(before.id())) {
				Planned plan = saved("shape.remove", "shape", before.id().toString());
				plan.old = storedShapeJson(before);
				// the nested shapes, edges and lines are logged as removals of their own; the note links go with the shape
				ObjectNode cascade = MAPPER.createObjectNode();
				cascade.putArray("shapes");
				cascade.putArray("edges");
				cascade.putArray("lines");
				var links = cascade.putArray("noteLinks");
				applied.removedNoteLinks()
					.stream()
					.filter((link) -> link.shapeId().equals(before.id()))
					.forEach((link) -> links.add(MAPPER.createObjectNode()
						.put("noteId", link.noteId().toString())
						.put("shapeId", link.shapeId().toString())));
				plan.old.set("cascade", cascade);
				logged.add(plan);
			}
		}
		Map<UUID, StoredEdge> storedEdges = new HashMap<>();
		applied.storedEdges().forEach((edge) -> storedEdges.put(edge.id(), edge));
		Set<UUID> keptEdges = new HashSet<>();
		for (var write : applied.edgeWrites()) {
			keptEdges.add(write.id());
			StoredEdge before = storedEdges.get(write.id());
			List<DiagramViews.Point> points = write.points().stream().map((p) -> new DiagramViews.Point(p.x(), p.y())).toList();
			if (before == null) {
				Planned plan = saved("edge.add", "edge", write.id().toString());
				plan.json.put("connectionId", write.connectionId());
				plan.json.put("sourceShapeId", write.sourceShapeId().toString());
				plan.json.put("targetShapeId", write.targetShapeId().toString());
				plan.json.set("points", pointsJson(points));
				plan.json.put("routing", write.routing());
				plan.attrs.add(new Attr(null, null, plan.json.deepCopy()));
				logged.add(plan);
			}
			else {
				List<DiagramViews.Point> was = before.points().stream().map((p) -> new DiagramViews.Point(p.x(), p.y())).toList();
				boolean pointsChanged = !pointsJson(was).equals(pointsJson(points));
				boolean routingChanged = !before.routing().equals(write.routing());
				if (pointsChanged || routingChanged) {
					Planned plan = saved("edge.set", "edge", write.id().toString());
					if (pointsChanged) {
						plan.attrs.add(new Attr("points", pointsJson(was), pointsJson(points)));
						plan.json.set("points", pointsJson(points));
					}
					if (routingChanged) {
						plan.attrs.add(new Attr("routing", MAPPER.valueToTree(before.routing()), MAPPER.valueToTree(write.routing())));
						plan.json.put("routing", write.routing());
					}
					logged.add(plan);
				}
			}
		}
		for (StoredEdge before : applied.storedEdges()) {
			if (!before.hidden() && !keptEdges.contains(before.id())) {
				Planned plan = saved("edge.remove", "edge", before.id().toString());
				plan.old = MAPPER.createObjectNode();
				plan.old.put("connectionId", before.connectionId());
				plan.old.put("sourceShapeId", before.sourceShapeId().toString());
				plan.old.put("targetShapeId", before.targetShapeId().toString());
				plan.old.set("points", pointsJson(before.points().stream().map((p) -> new DiagramViews.Point(p.x(), p.y())).toList()));
				plan.old.put("routing", before.routing());
				logged.add(plan);
			}
		}
		Set<UUID> candidateLines = new HashSet<>();
		candidate.lines().forEach((line) -> candidateLines.add(line.id()));
		Set<UUID> storedLines = new HashSet<>();
		for (DiagramHierarchyLineStore.Line before : applied.storedLines()) {
			storedLines.add(before.id());
			if (!candidateLines.contains(before.id())) {
				Planned plan = saved("line.remove", "line", before.id().toString());
				plan.old = MAPPER.createObjectNode()
					.put("parentShapeId", before.parentShapeId().toString())
					.put("childShapeId", before.childShapeId().toString());
				logged.add(plan);
			}
		}
		for (DiagramViews.LineInput line : candidate.lines()) {
			if (!storedLines.contains(line.id())) {
				Planned plan = saved("line.add", "line", line.id().toString());
				plan.json.put("parentShapeId", line.parentShapeId().toString()).put("childShapeId", line.childShapeId().toString());
				plan.attrs.add(new Attr(null, null, plan.json.deepCopy()));
				logged.add(plan);
			}
		}
		for (var entry : applied.createdEntities().entrySet()) {
			Planned plan = saved("entity.create", "entity", entry.getValue().toString());
			plan.objectId = entry.getValue();
			plan.attrs.add(new Attr(null, null, MAPPER.createObjectNode()));
			logged.add(plan);
		}
		for (var entry : applied.createdConnections().entrySet()) {
			Planned plan = saved("connection.create", "connection", entry.getValue().toString());
			plan.objectId = entry.getValue();
			plan.attrs.add(new Attr(null, null, MAPPER.createObjectNode()));
			logged.add(plan);
		}
		for (var update : candidate.updates()) {
			Planned plan = saved("entity.set", "entity", Integer.toString(update.entityId()));
			plan.objectId = update.entityId();
			// the state the entity had at the version the save read: the old values of the operations (design D7)
			Optional<EntityVersionStore.State> before = this.entityVersions.state(update.entityId(), update.expectedVersion());
			if (update.name() != null) {
				plan.attrs.add(new Attr("name", before.map((state) -> oldText(state.systemFields().get(EntityVersionStore.NAME)))
					.orElse(null), MAPPER.valueToTree(update.name())));
			}
			if (update.description() != null) {
				plan.attrs.add(new Attr("description",
						before.map((state) -> oldText(state.systemFields().get(EntityVersionStore.DESCRIPTION))).orElse(null),
						MAPPER.valueToTree(update.description())));
			}
			update.properties().forEach((property) -> plan.attrs.add(new Attr("value:" + property.propertyDefId(),
					before.map((state) -> oldText(text(state.values().get(property.propertyDefId())))).orElse(null),
					property.value().isEmpty() ? null : MAPPER.valueToTree(property.value()))));
			logged.add(plan);
		}
		for (var change : candidate.parentChanges()) {
			Planned plan = saved("entity.parent", "entity", Integer.toString(change.entityId()));
			plan.objectId = change.entityId();
			String was = this.entityVersions.state(change.entityId(), change.expectedVersion())
				.map((state) -> state.systemFields().get(EntityVersionStore.PARENT))
				.orElse(null);
			plan.attrs.add(new Attr("parent", (was == null) ? null : MAPPER.valueToTree(Integer.parseInt(was)),
					(change.parentEntityId() == null) ? null : MAPPER.valueToTree(change.parentEntityId())));
			logged.add(plan);
		}
		for (var removal : candidate.removed()) {
			Planned plan = saved("entity.delete", "connection", Integer.toString(removal.connectionId()));
			plan.objectId = removal.connectionId();
			plan.old.put("name", this.entityStore.find(removal.connectionId()).map(EntityStore.StoredEntity::name).orElse(null))
				.put("version", removal.expectedVersion());
			plan.old.putArray("deleted").add(removal.connectionId());
			Instant deletedAt = this.restoreStore.deletedAt(List.of(removal.connectionId())).get(removal.connectionId());
			if (deletedAt != null) {
				plan.old.put("deletedAt", deletedAt.toString());
			}
			plan.json.putArray("deleted").add(removal.connectionId());
			logged.add(plan);
		}
		if (logged.isEmpty()) {
			return List.of();
		}
		long first = this.log.reserve(diagramId, logged.size());
		DiagramVersions.Touch touch = this.versions.begin(diagramId, principal.personId());
		var now = this.clock.instant();
		List<DiagramOperationStore.Row> rows = new ArrayList<>();
		List<AppliedOp> result = new ArrayList<>();
		for (int i = 0; i < logged.size(); i++) {
			Planned plan = logged.get(i);
			long seq = first + i;
			long versionId = touch.of(plan.kind.startsWith("shape.") || plan.kind.startsWith("edge.")
					|| plan.kind.startsWith("line.") ? null : plan.objectId, seq);
			Integer entityVersion = (plan.objectId == null) ? null
					: this.entityStore.find(plan.objectId).map(EntityStore.StoredEntity::version).orElse(null);
			List<Attr> attrs = plan.attrs.isEmpty() ? List.of(new Attr(null, plan.old.isEmpty() ? null : plan.old, null))
					: plan.attrs;
			for (Attr attr : attrs) {
				rows.add(new DiagramOperationStore.Row(seq, plan.kind, plan.targetType, plan.targetId, attr.attribute(),
						json(attr.oldValue()), json(attr.newValue()), entityVersion, principal.personId(), now, versionId, null));
			}
			ObjectNode op = MAPPER.createObjectNode().put("kind", plan.kind).put("target", plan.targetId);
			op.setAll(plan.json);
			op.put("serverSeq", seq);
			int entityId = (plan.objectId == null) ? 0 : plan.objectId;
			if (plan.kind.equals("entity.set") && plan.attrs.size() == 1) {
				op.put("attribute", plan.attrs.get(0).attribute());
				op.set("value", plan.attrs.get(0).newValue());
			}
			result.add(new AppliedOp(seq, applied.version(), op, entityId, principal.personId()));
		}
		this.log.append(diagramId, rows);
		touch.flush();
		return result;
	}

	private static JsonNode oldText(String value) {
		return (value == null || value.isEmpty()) ? null : MAPPER.valueToTree(value);
	}

	private static ObjectNode storedShapeJson(StoredShape shape) {
		ObjectNode node = MAPPER.createObjectNode();
		node.put("entityId", shape.entityId());
		node.put("x", shape.x()).put("y", shape.y()).put("width", shape.width()).put("height", shape.height());
		node.put("parentShapeId", (shape.parentShapeId() == null) ? null : shape.parentShapeId().toString());
		node.put("collapsed", shape.collapsed()).put("orientation", shape.orientation());
		return node;
	}

	private static Planned saved(String kind, String targetType, String targetId) {
		Planned plan = new Planned(null);
		plan.kind = kind;
		plan.targetType = targetType;
		plan.targetId = targetId;
		return plan;
	}

	private static void compare(Planned plan, String attribute, BigDecimal before, BigDecimal after) {
		if (before.compareTo(after) != 0) {
			plan.attrs.add(new Attr(attribute, number(before), number(after)));
			plan.json.put(attribute, after);
		}
	}

	private static ObjectNode shapeJson(DiagramShapeStore.ShapeWrite shape) {
		ObjectNode node = MAPPER.createObjectNode();
		node.put("entityId", shape.entityId());
		node.put("x", shape.x()).put("y", shape.y()).put("width", shape.width()).put("height", shape.height());
		node.put("parentShapeId", (shape.parentShapeId() == null) ? null : shape.parentShapeId().toString());
		node.put("collapsed", shape.collapsed()).put("orientation", shape.orientation());
		return node;
	}

	// ---- JSON helpers --------------------------------------------------------------------------------------------------

	private static JsonNode number(BigDecimal value) {
		return MAPPER.valueToTree(value);
	}

	private static JsonNode text(UUID value) {
		return (value == null) ? null : MAPPER.valueToTree(value.toString());
	}

	static String text(TypedValue value) {
		if (value == null) {
			return null;
		}
		if (value.text() != null) {
			return value.text();
		}
		if (value.integer() != null) {
			return value.integer().toString();
		}
		if (value.bool() != null) {
			return value.bool().toString();
		}
		if (value.date() != null) {
			return value.date().toString();
		}
		if (value.reference() != null) {
			return value.reference().toString();
		}
		return value.enumValue();
	}

	private static String json(JsonNode node) {
		return (node == null || node.isNull()) ? null : MAPPER.writeValueAsString(node);
	}

	private static ObjectNode shapeJson(DiagramViews.ShapeInput shape) {
		ObjectNode node = MAPPER.createObjectNode();
		if (shape.entityId() != null) {
			node.put("entityId", shape.entityId());
		}
		node.put("x", shape.x()).put("y", shape.y()).put("width", shape.width()).put("height", shape.height());
		node.put("parentShapeId", (shape.parentShapeId() == null) ? null : shape.parentShapeId().toString());
		node.put("collapsed", shape.collapsed()).put("orientation", shape.orientation());
		return node;
	}

	private static ObjectNode edgeJson(DiagramViews.EdgeInput edge) {
		ObjectNode node = MAPPER.createObjectNode();
		if (edge.connectionId() != null) {
			node.put("connectionId", edge.connectionId());
		}
		node.put("sourceShapeId", edge.sourceShapeId().toString()).put("targetShapeId", edge.targetShapeId().toString());
		node.set("points", pointsJson(edge.points()));
		node.put("routing", edge.routing());
		return node;
	}

	private static JsonNode pointsJson(List<DiagramViews.Point> points) {
		var array = MAPPER.createArrayNode();
		points.forEach((point) -> array.add(MAPPER.createObjectNode().put("x", point.x()).put("y", point.y())));
		return array;
	}

	private static List<DiagramViews.Point> points(Operation op) {
		List<DiagramViews.Point> points = new ArrayList<>();
		JsonNode array = op.json().get("points");
		if (array != null) {
			for (JsonNode point : array) {
				points.add(new DiagramViews.Point(point.get("x").decimalValue(), point.get("y").decimalValue()));
			}
		}
		return points;
	}

	private static JsonNode createdJson(Operation op) {
		ObjectNode node = MAPPER.createObjectNode();
		for (String field : new String[] { "metatypeId", "name", "description", "parentEntityId" }) {
			if (op.has(field)) {
				node.set(field, op.json().get(field));
			}
		}
		return node;
	}

}
