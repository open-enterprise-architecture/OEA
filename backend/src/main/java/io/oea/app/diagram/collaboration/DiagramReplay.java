package io.oea.app.diagram.collaboration;

import io.oea.app.diagram.collaboration.DiagramOperations.Accepted;
import io.oea.app.diagram.collaboration.DiagramOperations.Rejected;
import io.oea.app.diagram.collaboration.OperationParser.Operation;
import io.oea.app.diagram.collaboration.OperationParser.Rejection;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.core.diagram.DiagramEdgeStore;
import io.oea.core.diagram.DiagramHierarchyLineStore;
import io.oea.core.diagram.DiagramNoteStore;
import io.oea.core.diagram.DiagramOperationStore;
import io.oea.core.diagram.DiagramReplayStore;
import io.oea.core.diagram.DiagramReplayStore.LogRow;
import io.oea.core.diagram.DiagramReplayStore.OutsideChange;
import io.oea.core.diagram.DiagramShapeStore;
import io.oea.core.diagram.DiagramShapeStore.StoredShape;
import io.oea.core.entity.EntityStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The replay of the changes a participant made without connection (design D4 of us-164-offline-diagram-editing). The groups
 * (per element, dependent groups merged) are checked against what other persons changed since the base: one group at a time is
 * applied whole through the path of an {@code ops} batch, or reported as a conflict and not applied (online wins). The reads of
 * the check are a fixed number of statements per message, whatever the number of groups.
 */
@Service
public class DiagramReplay {

	/** The most operations of a replay message, as of a batch. */
	public static final int MAX_OPERATIONS = DiagramOperations.MAX_BATCH;

	private static final String WRITE = "entity:write";

	private final DiagramOperations operations;

	private final DiagramSequencer sequencer;

	private final DiagramOperationStore log;

	private final DiagramReplayStore store;

	private final DiagramShapeStore shapes;

	private final DiagramEdgeStore edges;

	private final DiagramHierarchyLineStore lines;

	private final DiagramNoteStore notes;

	private final EntityStore entityStore;

	private final PermissionResolver permissions;

	private final PropertyAccess access;

	public DiagramReplay(DiagramOperations operations, DiagramSequencer sequencer, DiagramOperationStore log,
			DiagramReplayStore store, DiagramShapeStore shapes, DiagramEdgeStore edges, DiagramHierarchyLineStore lines,
			DiagramNoteStore notes, EntityStore entityStore, PermissionResolver permissions, PropertyAccess access) {
		this.operations = operations;
		this.sequencer = sequencer;
		this.log = log;
		this.store = store;
		this.shapes = shapes;
		this.edges = edges;
		this.lines = lines;
		this.notes = notes;
		this.entityStore = entityStore;
		this.permissions = permissions;
		this.access = access;
	}

	/** The result of a group: {@code outcome} is {@code applied}, {@code conflict} or {@code rejected}. */
	public record GroupResult(int index, String outcome, Long serverSeq, Map<String, Integer> created, String person,
			String code, ObjectNode current) {
	}

	/** A replay that passed the limits: the parsed operations per group. */
	record Valid(List<List<Operation>> groups, int operations) {
	}

	/** A replay that was refused before anything was checked; {@code counts} is true for an invalid message. */
	record Refused(Rejected rejected, boolean counts) {
	}

	/** Step 1 and 2 of D4: the permission, and the limits of the message. Returns {@link Valid} or {@link Refused}. */
	Object validate(OeaPrincipal principal, UUID diagramId, long baseSeq, List<List<JsonNode>> groups) {
		if (principal.personId() == null || !this.permissions.permissions(principal).contains(WRITE)) {
			return new Refused(new Rejected("forbidden", null, 0, "Permission denied.", null), false);
		}
		long current = this.log.current(diagramId);
		if (baseSeq < 0 || baseSeq > current) {
			return new Refused(new Rejected("invalid", null, null, "baseSeq is from 0 to the sequence number of the diagram.",
					null), true);
		}
		return parse(groups);
	}

	/** Every operation as valid as in an {@code ops} batch, {@code undoOf} on an {@code entity.delete} only, 500 in all. */
	static Object parse(List<List<JsonNode>> groups) {
		List<List<Operation>> parsed = new ArrayList<>();
		int total = 0;
		for (List<JsonNode> group : groups) {
			List<Operation> ops = new ArrayList<>();
			for (JsonNode node : group) {
				try {
					Operation op = OperationParser.parse(node, ops.size());
					if (op.undoOf() != null && !"entity.delete".equals(op.kind())) {
						throw OperationParser.invalid(op.index(), op.target(), "undoOf is allowed on entity.delete only.");
					}
					ops.add(op);
				}
				catch (Rejection rejection) {
					return new Refused(new Rejected("invalid", rejection.target(), rejection.index(), rejection.getMessage(),
							null), true);
				}
				total++;
			}
			parsed.add(ops);
		}
		if (total > MAX_OPERATIONS) {
			return new Refused(new Rejected("invalid", null, null, "A replay has at most 500 operations.", null), true);
		}
		return new Valid(parsed, total);
	}

	// ---- the check and the apply -------------------------------------------------------------------------------------

	/** What the check knows of the elements another person changed: the last such change per element. */
	private record Hit(String person, Instant at) {
	}

	/** What a group touches: the elements a change of another person conflicts with, and the shapes it refers to. */
	private record Elements(Set<String> elements, Set<String> shapeRefs, Set<Integer> objects) {
	}

	/** The state the check reads once per message. */
	static final class Snapshot {

		final Map<UUID, StoredShape> shapes = new HashMap<>();

		final Map<UUID, DiagramEdgeStore.StoredEdge> edges = new HashMap<>();

		final Set<UUID> lines = new HashSet<>();

		final Map<UUID, DiagramNoteStore.StoredNote> notes = new HashMap<>();

		/** The entity of a shape, also of a removed one (from the log). */
		final Map<String, Integer> shapeEntity = new HashMap<>();

		final Map<String, Integer> edgeConnection = new HashMap<>();

		final Map<String, Hit> changed = new HashMap<>();

		final Set<String> removedShapes = new HashSet<>();

		final Map<Integer, Hit> outside = new HashMap<>();

	}

	/** Applies the replay under the sequencer of the diagram; {@code afterCommit} hands over the {@code applied} messages. */
	List<GroupResult> apply(OeaPrincipal principal, UUID sessionId, UUID diagramId, long baseSeq, List<List<Operation>> groups,
			DiagramOperations.Keys keys, Consumer<Accepted> afterCommit) {
		return this.sequencer.run(diagramId, () -> doApply(principal, sessionId, diagramId, baseSeq, groups, keys, afterCommit));
	}

	/** The state the check read and the groups with what they touch. */
	record Checked(Snapshot snapshot, List<Prepared> groups) {
	}

	private List<GroupResult> doApply(OeaPrincipal principal, UUID sessionId, UUID diagramId, long baseSeq,
			List<List<Operation>> groups, DiagramOperations.Keys keys, Consumer<Accepted> afterCommit) {
		Checked checked = check(principal, diagramId, baseSeq, groups);
		Snapshot snapshot = checked.snapshot();
		List<Prepared> prepared = checked.groups();
		List<GroupResult> results = new ArrayList<>();
		for (int g = 0; g < prepared.size(); g++) {
			Prepared group = prepared.get(g);
			Map<String, Integer> created = new LinkedHashMap<>(group.created);
			if (group.ops.isEmpty()) {
				results.add(new GroupResult(g, "applied", group.seq, created, null, null, null));
				continue;
			}
			// the undo of a creation is decided by its own checks (used by another person: undo-superseded)
			boolean undo = group.ops.stream().anyMatch((op) -> "entity.delete".equals(op.kind()) && op.undoOf() != null);
			Hit hit = undo ? null : conflict(group.touched, snapshot);
			if (hit != null) {
				results.add(new GroupResult(g, "conflict", null, null, hit.person(), null,
						current(principal, group.ops, snapshot)));
				continue;
			}
			List<JsonNode> nodes = group.ops.stream().map(Operation::json).toList();
			DiagramOperations.Outcome outcome = this.operations.submit(principal, sessionId, diagramId, nodes, keys,
					afterCommit);
			if (outcome instanceof Accepted accepted) {
				created.putAll(accepted.created());
				results.add(new GroupResult(g, "applied", accepted.firstSeq(), created, null, null, null));
			}
			else if (outcome instanceof Rejected rejected) {
				results.add(new GroupResult(g, "rejected", null, null, rejected.person(), rejected.code(), null));
			}
		}
		return results;
	}

	/** The reads of the check: a fixed number of statements whatever the number of groups. */
	Checked check(OeaPrincipal principal, UUID diagramId, long baseSeq, List<List<Operation>> groups) {
		long person = principal.personId();
		Snapshot snapshot = new Snapshot();
		for (StoredShape shape : this.shapes.stored(diagramId)) {
			snapshot.shapes.put(shape.id(), shape);
			snapshot.shapeEntity.put(shape.id().toString(), shape.entityId());
		}
		for (var edge : this.edges.stored(diagramId)) {
			snapshot.edges.put(edge.id(), edge);
			snapshot.edgeConnection.put(edge.id().toString(), edge.connectionId());
		}
		this.lines.shown(diagramId).forEach((line) -> snapshot.lines.add(line.id()));
		this.notes.stored(diagramId).forEach((note) -> snapshot.notes.put(note.id(), note));
		readOthers(snapshot, this.store.changedByOthers(diagramId, baseSeq, person));

		// operations already applied before the loss (an add or a removal of the same person)
		Set<String> layoutTargets = new LinkedHashSet<>();
		for (List<Operation> group : groups) {
			for (Operation op : group) {
				if (op.layoutKind() && (op.kind().endsWith(".add") || op.kind().endsWith(".remove"))) {
					layoutTargets.add(op.target());
				}
			}
		}
		Map<String, Long> ownAdded = new HashMap<>();
		Map<String, Long> ownRemoved = new HashMap<>();
		for (var row : this.store.ownLayoutRows(diagramId, person, layoutTargets)) {
			(row.kind().endsWith(".add") ? ownAdded : ownRemoved).merge(row.kind() + ":" + row.targetId(), row.serverSeq(),
					Math::max);
		}
		Map<UUID, Integer> existingEntities = new HashMap<>();
		Map<UUID, Integer> existingConnections = new HashMap<>();
		List<Prepared> prepared = new ArrayList<>();
		for (int g = 0; g < groups.size(); g++) {
			prepared.add(prepare(groups.get(g), snapshot, ownAdded, ownRemoved, existingEntities, existingConnections));
		}
		Set<Integer> objects = new HashSet<>();
		for (Prepared group : prepared) {
			group.ops = rewrite(group.ops, existingEntities, existingConnections);
			group.touched = elements(group.ops, snapshot);
			objects.addAll(group.touched.objects());
		}
		Instant base = this.store.baseTime(diagramId, baseSeq);
		for (OutsideChange change : this.store.changedOutside(objects, person, base)) {
			snapshot.outside.merge(change.entityId(), new Hit(change.person(), change.at()),
					(a, b) -> a.at().isAfter(b.at()) ? a : b);
		}

		return new Checked(snapshot, prepared);
	}

	/** One group during the check: the operations still to apply, what the already applied ones named. */
	static final class Prepared {

		List<Operation> ops;

		Elements touched;

		final Map<String, Integer> created = new LinkedHashMap<>();

		Long seq;

		Prepared(List<Operation> ops) {
			this.ops = ops;
		}

	}

	private Prepared prepare(List<Operation> ops, Snapshot snapshot, Map<String, Long> ownAdded, Map<String, Long> ownRemoved,
			Map<UUID, Integer> existingEntities, Map<UUID, Integer> existingConnections) {
		List<Operation> remaining = new ArrayList<>();
		Prepared group = new Prepared(remaining);
		List<Operation> creations = new ArrayList<>();
		boolean anySkipped = false;
		for (Operation op : ops) {
			String key = op.kind() + ":" + op.target();
			boolean skip = false;
			switch (op.kind()) {
				case "shape.add" -> skip = ownAdded.containsKey(key) && snapshot.shapes.containsKey(UUID.fromString(op.target()))
						&& !snapshot.shapes.get(UUID.fromString(op.target())).hidden();
				case "edge.add" -> skip = ownAdded.containsKey(key) && snapshot.edges.containsKey(UUID.fromString(op.target()));
				case "line.add" -> skip = ownAdded.containsKey(key) && snapshot.lines.contains(UUID.fromString(op.target()));
				case "shape.remove" -> skip = ownRemoved.containsKey(key) && !snapshot.shapes.containsKey(UUID.fromString(op.target()));
				case "edge.remove" -> skip = ownRemoved.containsKey(key) && !snapshot.edges.containsKey(UUID.fromString(op.target()));
				case "line.remove" -> skip = ownRemoved.containsKey(key) && !snapshot.lines.contains(UUID.fromString(op.target()));
				case "note.add" -> skip = ownAdded.containsKey(key) && snapshot.notes.containsKey(UUID.fromString(op.target()));
				case "note.remove" -> skip = ownRemoved.containsKey(key) && !snapshot.notes.containsKey(UUID.fromString(op.target()));
				default -> {
				}
			}
			if (!skip) {
				remaining.add(op);
				if ("entity.create".equals(op.kind()) || "connection.create".equals(op.kind())) {
					creations.add(op);
				}
				continue;
			}
			anySkipped = true;
			Long seq = ownAdded.containsKey(key) ? ownAdded.get(key) : ownRemoved.get(key);
			group.seq = (group.seq == null) ? seq : Math.min(group.seq, seq);
			if ("shape.add".equals(op.kind()) && op.uuid("newEntityKey") != null) {
				existingEntities.put(op.uuid("newEntityKey"), snapshot.shapes.get(UUID.fromString(op.target())).entityId());
			}
			if ("edge.add".equals(op.kind()) && op.uuid("newConnectionKey") != null) {
				existingConnections.put(op.uuid("newConnectionKey"), snapshot.edges.get(UUID.fromString(op.target())).connectionId());
			}
		}
		if (anySkipped) {
			// the creations bound to a skipped add are skipped too, with the existing IDs
			for (Operation op : creations) {
				UUID entityKey = op.uuid("newEntityKey");
				UUID connectionKey = op.uuid("newConnectionKey");
				if (entityKey != null && existingEntities.containsKey(entityKey)) {
					remaining.remove(op);
					group.created.put(entityKey.toString(), existingEntities.get(entityKey));
				}
				else if (connectionKey != null && existingConnections.containsKey(connectionKey)) {
					remaining.remove(op);
					group.created.put(connectionKey.toString(), existingConnections.get(connectionKey));
				}
			}
		}
		return group;
	}

	/** The operations with the keys of already applied creations replaced by the existing IDs, as new nodes. */
	private static List<Operation> rewrite(List<Operation> ops, Map<UUID, Integer> entities, Map<UUID, Integer> connections) {
		if (entities.isEmpty() && connections.isEmpty()) {
			return ops;
		}
		List<Operation> rewritten = new ArrayList<>();
		for (Operation op : ops) {
			ObjectNode node = (ObjectNode) op.json().deepCopy();
			replace(node, "newEntityKey", "entityId", entities);
			replace(node, "parentNewEntityKey", "parentEntityId", entities);
			replace(node, "targetNewEntityKey", "targetEntityId", entities);
			replace(node, "newConnectionKey", "connectionId", connections);
			if ("entity.create".equals(op.kind()) || "connection.create".equals(op.kind())) {
				// the key of the creation itself stays
				if (op.json().has("newEntityKey")) {
					node.set("newEntityKey", op.json().get("newEntityKey"));
				}
				if (op.json().has("newConnectionKey")) {
					node.set("newConnectionKey", op.json().get("newConnectionKey"));
				}
			}
			rewritten.add(new Operation(rewritten.size(), op.kind(), node, op.target(), op.undoOf()));
		}
		return rewritten;
	}

	private static void replace(ObjectNode node, String key, String id, Map<UUID, Integer> known) {
		JsonNode value = node.get(key);
		if (value != null && value.isString()) {
			Integer existing = known.get(UUID.fromString(value.asString()));
			if (existing != null) {
				node.remove(key);
				node.put(id, existing);
			}
		}
	}

	// ---- the rows of other persons -----------------------------------------------------------------------------------

	private static void readOthers(Snapshot snapshot, List<LogRow> rows) {
		// what the removals name first, so that later rows find the entity of a removed shape
		for (LogRow row : rows) {
			JsonNode old = parse(row.oldValue());
			if (old == null) {
				continue;
			}
			switch (row.kind()) {
				case "shape.remove" -> {
					putEntity(snapshot, row.targetId(), old);
					JsonNode cascade = old.path("cascade");
					for (JsonNode shape : cascade.path("shapes")) {
						putEntity(snapshot, shape.path("id").asString(), shape);
					}
					for (JsonNode edge : cascade.path("edges")) {
						if (edge.has("connectionId")) {
							snapshot.edgeConnection.putIfAbsent(edge.path("id").asString(), edge.path("connectionId").asInt());
						}
					}
				}
				case "edge.remove" -> {
					if (old.has("connectionId")) {
						snapshot.edgeConnection.putIfAbsent(row.targetId(), old.path("connectionId").asInt());
					}
				}
				default -> {
				}
			}
		}
		for (LogRow row : rows) {
			Hit hit = new Hit(row.person(), row.appliedAt());
			JsonNode old = parse(row.oldValue());
			switch (row.targetType()) {
				case "shape" -> {
					changed(snapshot, "shape:" + row.targetId(), hit);
					entityOf(snapshot, row.targetId(), hit);
					if ("shape.remove".equals(row.kind()) && old != null) {
						snapshot.removedShapes.add(row.targetId());
						for (JsonNode shape : old.path("cascade").path("shapes")) {
							String id = shape.path("id").asString();
							snapshot.removedShapes.add(id);
							changed(snapshot, "shape:" + id, hit);
							entityOf(snapshot, id, hit);
						}
						for (JsonNode edge : old.path("cascade").path("edges")) {
							String id = edge.path("id").asString();
							changed(snapshot, "edge:" + id, hit);
							if (edge.has("connectionId")) {
								changed(snapshot, "object:" + edge.path("connectionId").asInt(), hit);
							}
						}
						for (JsonNode line : old.path("cascade").path("lines")) {
							changed(snapshot, "line:" + line.path("id").asString(), hit);
						}
					}
					else if ("shape.remove".equals(row.kind())) {
						snapshot.removedShapes.add(row.targetId());
					}
				}
				case "edge" -> {
					changed(snapshot, "edge:" + row.targetId(), hit);
					Integer connection = snapshot.edgeConnection.get(row.targetId());
					if (connection != null) {
						changed(snapshot, "object:" + connection, hit);
					}
				}
				case "line" -> changed(snapshot, "line:" + row.targetId(), hit);
				case "note" -> changed(snapshot, "note:" + row.targetId(), hit);
				default -> {
					changed(snapshot, "object:" + row.targetId(), hit);
					if ("entity.delete".equals(row.kind()) && old != null) {
						for (JsonNode id : old.path("deleted")) {
							changed(snapshot, "object:" + id.asInt(), hit);
						}
					}
				}
			}
		}
	}

	private static void putEntity(Snapshot snapshot, String shapeId, JsonNode shape) {
		if (shape.has("entityId")) {
			snapshot.shapeEntity.putIfAbsent(shapeId, shape.path("entityId").asInt());
		}
	}

	private static void entityOf(Snapshot snapshot, String shapeId, Hit hit) {
		Integer entity = snapshot.shapeEntity.get(shapeId);
		if (entity != null) {
			changed(snapshot, "object:" + entity, hit);
		}
	}

	private static void changed(Snapshot snapshot, String element, Hit hit) {
		snapshot.changed.merge(element, hit, (a, b) -> b.at().isBefore(a.at()) ? a : b);
	}

	private static JsonNode parse(String json) {
		return (json == null) ? null : DiagramOperations.MAPPER.readTree(json);
	}

	// ---- the elements of a group ---------------------------------------------------------------------------------------

	private static Elements elements(List<Operation> ops, Snapshot snapshot) {
		Set<String> elements = new LinkedHashSet<>();
		Set<String> shapeRefs = new LinkedHashSet<>();
		Set<Integer> objects = new LinkedHashSet<>();
		for (Operation op : ops) {
			switch (op.kind()) {
				case "shape.add" -> {
					object(elements, objects, op.integer("entityId"));
					ref(shapeRefs, op.string("parentShapeId"));
				}
				case "shape.set", "shape.remove" -> {
					elements.add("shape:" + op.target());
					object(elements, objects, snapshot.shapeEntity.get(op.target()));
					ref(shapeRefs, op.string("parentShapeId"));
				}
				case "edge.add" -> {
					object(elements, objects, op.integer("connectionId"));
					ref(shapeRefs, op.string("sourceShapeId"));
					ref(shapeRefs, op.string("targetShapeId"));
				}
				case "edge.set", "edge.remove" -> {
					elements.add("edge:" + op.target());
					object(elements, objects, snapshot.edgeConnection.get(op.target()));
				}
				case "line.add" -> {
					ref(shapeRefs, op.string("parentShapeId"));
					ref(shapeRefs, op.string("childShapeId"));
				}
				case "line.remove" -> elements.add("line:" + op.target());
			case "note.add", "note.set", "note.remove", "note.link", "note.unlink" -> {
				elements.add("note:" + op.target());
				if ("note.link".equals(op.kind())) {
					ref(shapeRefs, op.string("shapeId"));
				}
			}
				case "entity.set", "entity.parent", "entity.delete" -> object(elements, objects, Integer.parseInt(op.target()));
				default -> {
				}
			}
		}
		return new Elements(elements, shapeRefs, objects);
	}

	private static void object(Set<String> elements, Set<Integer> objects, Integer id) {
		if (id != null) {
			elements.add("object:" + id);
			objects.add(id);
		}
	}

	private static void ref(Set<String> refs, String shape) {
		if (shape != null) {
			refs.add(shape);
		}
	}

	/** The last other person who changed or removed an element of the group since the base, or {@code null}. */
	private static Hit conflict(Elements group, Snapshot snapshot) {
		Hit last = null;
		for (String element : group.elements()) {
			last = later(last, snapshot.changed.get(element));
		}
		for (String shape : group.shapeRefs()) {
			if (snapshot.removedShapes.contains(shape)) {
				last = later(last, snapshot.changed.get("shape:" + shape));
				if (last == null) {
					last = new Hit(null, Instant.EPOCH);
				}
			}
		}
		for (Integer object : group.objects()) {
			last = later(last, snapshot.outside.get(object));
		}
		return last;
	}

	private static Hit later(Hit a, Hit b) {
		if (b == null) {
			return a;
		}
		return (a == null || b.at().isAfter(a.at())) ? b : a;
	}

	// ---- the current values of a conflict --------------------------------------------------------------------------------

	private ObjectNode current(OeaPrincipal principal, List<Operation> ops, Snapshot snapshot) {
		ObjectNode current = DiagramOperations.MAPPER.createObjectNode();
		Set<Integer> entityIds = new HashSet<>();
		for (Operation op : ops) {
			if (op.kind().startsWith("entity.") && !"entity.create".equals(op.kind())) {
				entityIds.add(Integer.parseInt(op.target()));
			}
		}
		Map<Integer, DiagramReplayStore.CurrentEntity> entities = this.store.entities(entityIds);
		PropertyAccess.Snapshot readable = null;
		for (Operation op : ops) {
			switch (op.kind()) {
				case "shape.set", "shape.remove" -> {
					StoredShape shape = snapshot.shapes.get(UUID.fromString(op.target()));
					String key = "shape:" + op.target();
					if (shape == null || shape.hidden() || snapshot.removedShapes.contains(op.target())) {
						current.putNull(key);
					}
					else {
						ObjectNode node = current.putObject(key);
						node.put("x", shape.x()).put("y", shape.y()).put("width", shape.width()).put("height", shape.height());
						node.put("parentShapeId", (shape.parentShapeId() == null) ? null : shape.parentShapeId().toString());
						node.put("collapsed", shape.collapsed()).put("orientation", shape.orientation());
					}
				}
				case "edge.set", "edge.remove" -> {
					var edge = snapshot.edges.get(UUID.fromString(op.target()));
					String key = "edge:" + op.target();
					if (edge == null || edge.hidden()) {
						current.putNull(key);
					}
					else {
						ObjectNode node = current.putObject(key);
						node.put("routing", edge.routing());
						ArrayNode points = node.putArray("points");
						edge.points().forEach((point) -> points.add(DiagramOperations.MAPPER.createObjectNode()
							.put("x", point.x())
							.put("y", point.y())));
					}
				}
				case "line.remove" -> {
					if (!snapshot.lines.contains(UUID.fromString(op.target()))) {
						current.putNull("line:" + op.target());
					}
				}
				case "note.add", "note.set", "note.remove", "note.link", "note.unlink" -> {
					DiagramNoteStore.StoredNote note = snapshot.notes.get(UUID.fromString(op.target()));
					String key = "note:" + op.target();
					if (note == null) {
						current.putNull(key);
					}
					else {
						ObjectNode node = current.putObject(key);
						node.put("text", note.text()).put("color", note.color()).put("hiddenInExport", note.hiddenInExport());
						node.put("x", note.x()).put("y", note.y()).put("width", note.width()).put("height", note.height());
						node.put("z", note.z());
						ArrayNode links = node.putArray("links");
						note.links().forEach((link) -> links.add(link.toString()));
					}
				}
				case "entity.set", "entity.parent", "entity.delete" -> {
					int id = Integer.parseInt(op.target());
					String key = "entity:" + id;
					var entity = entities.get(id);
					if (entity == null || entity.deleted()) {
						current.putNull(key);
						break;
					}
					ObjectNode node = current.has(key) ? (ObjectNode) current.get(key) : current.putObject(key);
					String attribute = "entity.set".equals(op.kind()) ? op.string("attribute") : null;
					if (attribute == null || "name".equals(attribute)) {
						node.put("name", entity.name());
					}
					if ("description".equals(attribute)) {
						node.put("description", entity.description());
					}
					if (attribute != null && attribute.startsWith("value:")) {
						UUID property = op.valueProperty();
						if (readable == null) {
							readable = this.access.of(principal);
						}
						if (!readable.readableFor(property, id)) {
							node.set(attribute, DiagramOperations.MAPPER.createObjectNode().put("restricted", true));
						}
						else {
							var value = this.entityStore.values(id).get(property);
							node.set(attribute, (value == null) ? DiagramOperations.MAPPER.nullNode()
									: DiagramOperations.MAPPER.valueToTree(valueText(value)));
						}
					}
				}
				default -> {
				}
			}
		}
		return current;
	}

	private static String valueText(io.oea.core.entity.TypedValue value) {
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

}
