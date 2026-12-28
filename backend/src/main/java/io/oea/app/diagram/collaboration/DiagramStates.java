package io.oea.app.diagram.collaboration;

import io.oea.app.diagram.collaboration.DiagramState.Element;
import io.oea.app.diagram.collaboration.DiagramState.EntityElement;
import io.oea.core.diagram.DiagramEdgeStore;
import io.oea.core.diagram.DiagramHierarchyLineStore;
import io.oea.core.diagram.DiagramNoteStore;
import io.oea.core.diagram.DiagramOperationStore;
import io.oea.core.diagram.DiagramRestoreStore;
import io.oea.core.diagram.DiagramShapeStore;
import io.oea.core.entity.EntityHistoryStore;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityVersionStore;
import io.oea.core.entity.TypedValue;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.StringNode;

/**
 * Reconstructs the state of a diagram at a position of its operation log (design D2 of us-166-diagram-checkpoints): the current
 * state, with the old value of the earliest operation after the position set on each target and attribute. The rows after the
 * position are read in one ordered range scan of {@code diagram_operations_seq}, streamed; the cascade of a removal counts as
 * rows of its targets at the same position. A read-only service; the filter per reader is the business of the callers.
 */
@Service
public class DiagramStates {

	private static final Pattern VALUE = Pattern.compile("value:([0-9a-fA-F-]{36})");

	private static final JsonNode ABSENT = NullNode.getInstance();

	private final DiagramShapeStore shapes;

	private final DiagramEdgeStore edges;

	private final DiagramHierarchyLineStore lines;

	private final DiagramNoteStore notes;

	private final DiagramOperationStore log;

	private final DiagramRestoreStore restores;

	private final EntityStore entityStore;

	private final EntityHistoryStore history;

	private final EntityVersionStore versions;

	public DiagramStates(DiagramShapeStore shapes, DiagramEdgeStore edges, DiagramHierarchyLineStore lines,
			DiagramNoteStore notes, DiagramOperationStore log, DiagramRestoreStore restores, EntityStore entityStore,
			EntityHistoryStore history, EntityVersionStore versions) {
		this.shapes = shapes;
		this.edges = edges;
		this.lines = lines;
		this.notes = notes;
		this.log = log;
		this.restores = restores;
		this.entityStore = entityStore;
		this.history = history;
		this.versions = versions;
	}

	/** The position the log of the diagram is at now. */
	@Transactional(readOnly = true)
	public long head(UUID diagramId) {
		return this.restores.operationSeq(diagramId);
	}

	/** The state now, in the form of {@link #at}. */
	@Transactional(readOnly = true)
	public DiagramState current(UUID diagramId) {
		long head = this.restores.operationSeq(diagramId);
		DiagramState state = new DiagramState(head);
		load(state, diagramId);
		activity(state, diagramId, head, Map.of());
		return state;
	}

	/**
	 * The state at {@code seq}.
	 *
	 * @throws DiagramStateException with {@code STATE_NOT_RECONSTRUCTABLE} for a position below the one from which the log is
	 *         complete, or above the current one
	 */
	@Transactional(readOnly = true)
	public DiagramState at(UUID diagramId, long seq) {
		long head = this.restores.operationSeq(diagramId);
		if (seq < this.restores.reconstructableFrom(diagramId) || seq > head) {
			throw new DiagramStateException(DiagramStateException.Reason.STATE_NOT_RECONSTRUCTABLE,
					"The log of the diagram is complete from position " + this.restores.reconstructableFrom(diagramId) + ".");
		}
		if (seq == head) {
			return current(diagramId);
		}
		DiagramState state = new DiagramState(seq);
		load(state, diagramId);
		Overlay overlay = new Overlay();
		this.log.forEachAfter(diagramId, seq, overlay::accept);
		overlay.applyLayout(state);
		Map<Integer, EntityElement> entities = overlay.entities;
		activity(state, diagramId, seq, entities);
		for (EntityElement entity : entities.values()) {
			finish(state, entity, seq);
		}
		state.entities.putAll(entities);
		return state;
	}

	// ---- the current state -----------------------------------------------------------------------------------------------

	private void load(DiagramState state, UUID diagramId) {
		for (DiagramShapeStore.StoredShape shape : this.shapes.stored(diagramId)) {
			Element element = new Element(shape.id().toString());
			element.set("entityId", DiagramOperations.MAPPER.valueToTree(shape.entityId()));
			element.set("x", num(shape.x()));
			element.set("y", num(shape.y()));
			element.set("width", num(shape.width()));
			element.set("height", num(shape.height()));
			element.set("parentShapeId", (shape.parentShapeId() == null) ? null : new StringNode(shape.parentShapeId().toString()));
			element.set("collapsed", DiagramOperations.MAPPER.valueToTree(shape.collapsed()));
			element.set("orientation", new StringNode(shape.orientation()));
			state.shapes.put(element.id, element);
		}
		for (DiagramEdgeStore.StoredEdge edge : this.edges.stored(diagramId)) {
			Element element = new Element(edge.id().toString());
			element.set("connectionId", DiagramOperations.MAPPER.valueToTree(edge.connectionId()));
			element.set("sourceShapeId", new StringNode(edge.sourceShapeId().toString()));
			element.set("targetShapeId", new StringNode(edge.targetShapeId().toString()));
			element.set("points", points(edge.points()));
			element.set("routing", new StringNode(edge.routing()));
			state.edges.put(element.id, element);
		}
		for (DiagramHierarchyLineStore.Line line : this.lines.shown(diagramId)) {
			Element element = new Element(line.id().toString());
			element.set("parentShapeId", new StringNode(line.parentShapeId().toString()));
			element.set("childShapeId", new StringNode(line.childShapeId().toString()));
			state.lines.put(element.id, element);
		}
		for (DiagramNoteStore.StoredNote note : this.notes.stored(diagramId)) {
			Element element = new Element(note.id().toString());
			element.set("text", new StringNode(note.text()));
			element.set("color", new StringNode(note.color()));
			element.set("hiddenInExport", DiagramOperations.MAPPER.valueToTree(note.hiddenInExport()));
			element.set("x", num(note.x()));
			element.set("y", num(note.y()));
			element.set("width", num(note.width()));
			element.set("height", num(note.height()));
			element.set("z", DiagramOperations.MAPPER.valueToTree(note.z()));
			note.links().forEach((shape) -> element.set("link:" + shape, new StringNode(shape.toString())));
			state.notes.put(element.id, element);
		}
	}

	private static JsonNode num(java.math.BigDecimal value) {
		return DiagramOperations.MAPPER.valueToTree(value);
	}

	private static JsonNode points(List<DiagramEdgeStore.Point> points) {
		var array = DiagramOperations.MAPPER.createArrayNode();
		points.forEach((point) -> array.add(DiagramOperations.MAPPER.createObjectNode().put("x", point.x()).put("y", point.y())));
		return array;
	}

	/** Sets {@code entityActive} for the entities of the shapes and edges, and the entities touched. */
	private void activity(DiagramState state, UUID diagramId, long seq, Map<Integer, EntityElement> touched) {
		Set<Integer> ids = new HashSet<>();
		state.shapes.values().forEach((shape) -> ids.add(shape.get("entityId").asInt()));
		state.edges.values().forEach((edge) -> ids.add(edge.get("connectionId").asInt()));
		ids.addAll(touched.keySet());
		Map<Integer, Instant> deleted = this.restores.deletedAt(ids);
		Instant time = (seq >= this.restores.operationSeq(diagramId)) ? null : this.restores.timeOf(diagramId, seq);
		for (Integer id : ids) {
			EntityElement entity = touched.get(id);
			if (entity != null) {
				continue;
			}
			Instant when = deleted.get(id);
			state.entityActive.put(id, when == null || (time != null && !when.isBefore(time)));
		}
		for (EntityElement entity : touched.values()) {
			finishActive(state, entity, deleted.get(entity.id), time);
		}
	}

	private static void finishActive(DiagramState state, EntityElement entity, Instant deletedNow, Instant time) {
		if (entity.absentThrough()) {
			entity.active = false;
		}
		else if (entity.deletedThroughFirst) {
			entity.active = true;
		}
		else {
			entity.active = deletedNow == null || (time != null && !deletedNow.isBefore(time));
		}
		entity.activeNow = deletedNow == null;
		entity.deletedNowAt = deletedNow;
		state.entityActive.put(entity.id, entity.active);
	}

	// ---- the reconstruction ----------------------------------------------------------------------------------------------

	private final class Overlay {

		/** Per target the state before its first structural operation after the position, or {@link #ABSENT}. */
		final Map<String, JsonNode> structural = new HashMap<>();

		/** Per target and attribute the old value of its first operation after the position. */
		final Map<String, JsonNode> old = new HashMap<>();

		final Map<Integer, EntityElement> entities = new HashMap<>();

		void accept(DiagramOperationStore.Row row) {
			JsonNode oldValue = parse(row.oldValue());
			JsonNode newValue = parse(row.newValue());
			String type = row.targetType();
			if ("entity".equals(type) || "connection".equals(type)) {
				entity(row, oldValue, newValue);
				return;
			}
			String key = type + ":" + row.targetId();
			if (row.attribute() == null) {
				if (row.kind().endsWith(".add")) {
					this.structural.putIfAbsent(key, ABSENT);
				}
				else if (row.kind().endsWith(".remove")) {
					this.structural.putIfAbsent(key, (oldValue == null) ? ABSENT : oldValue);
					if (oldValue != null && oldValue.has("cascade")) {
						cascade(oldValue.get("cascade"));
					}
				}
				return;
			}
			this.old.putIfAbsent(key + "\u0000" + row.attribute(), (oldValue == null) ? ABSENT : oldValue);
		}

		private void cascade(JsonNode cascade) {
			for (JsonNode shape : cascade.path("shapes")) {
				this.structural.putIfAbsent("shape:" + shape.path("id").asString(), shape);
			}
			for (JsonNode edge : cascade.path("edges")) {
				this.structural.putIfAbsent("edge:" + edge.path("id").asString(), edge);
			}
			for (JsonNode line : cascade.path("lines")) {
				this.structural.putIfAbsent("line:" + line.path("id").asString(), line);
			}
			for (JsonNode link : cascade.path("noteLinks")) {
				String shape = link.path("shapeId").asString();
				this.old.putIfAbsent("note:" + link.path("noteId").asString() + "\u0000link:" + shape, new StringNode(shape));
			}
		}

		private void entity(DiagramOperationStore.Row row, JsonNode oldValue, JsonNode newValue) {
			int id = Integer.parseInt(row.targetId());
			EntityElement entity = this.entities.computeIfAbsent(id, (key) -> new EntityElement(key, "connection".equals(row.targetType())));
			if (row.entityVersion() != null) {
				entity.diagramVersions.add(row.entityVersion());
			}
			if (row.attribute() == null) {
				if (row.kind().endsWith(".create")) {
					if (!entity.structuralSeen) {
						entity.createdThrough = true;
						entity.structuralSeq = row.serverSeq();
					}
					entity.structuralSeen = true;
				}
				else if ("entity.undelete".equals(row.kind())) {
					if (!entity.structuralSeen) {
						entity.undeletedThroughFirst = true;
						entity.structuralSeq = row.serverSeq();
					}
					entity.structuralSeen = true;
				}
				else if ("entity.delete".equals(row.kind())) {
					if (!entity.structuralSeen) {
						entity.deletedThroughFirst = true;
						entity.structuralSeq = row.serverSeq();
					}
					entity.structuralSeen = true;
					entity.deletedThrough = true;
					if (oldValue != null && oldValue.hasNonNull("deletedAt")) {
						Instant at = Instant.parse(oldValue.get("deletedAt").asString());
						entity.loggedDeletions.add(at);
						if (entity.deletedAt == null) {
							entity.deletedAt = at;
						}
					}
				}
				return;
			}
			entity.attrs.putIfAbsent(row.attribute(), (oldValue == null) ? ABSENT : oldValue);
			entity.lastNew.put(row.attribute(), (newValue == null) ? ABSENT : newValue);
		}

		void applyLayout(DiagramState state) {
			for (Map.Entry<String, JsonNode> entry : this.structural.entrySet()) {
				int colon = entry.getKey().indexOf(':');
				String type = entry.getKey().substring(0, colon);
				String id = entry.getKey().substring(colon + 1);
				Map<String, Element> map = map(state, type);
				if (entry.getValue() == ABSENT) {
					map.remove(id);
				}
				else if (!map.containsKey(id)) {
					map.put(id, fromJson(id, entry.getValue()));
				}
			}
			for (Map.Entry<String, JsonNode> entry : this.old.entrySet()) {
				String[] parts = entry.getKey().split("\u0000", 2);
				int colon = parts[0].indexOf(':');
				Element element = map(state, parts[0].substring(0, colon)).get(parts[0].substring(colon + 1));
				if (element != null) {
					element.set(parts[1], (entry.getValue() == ABSENT) ? null : entry.getValue());
				}
			}
		}

	}

	private static Map<String, Element> map(DiagramState state, String type) {
		return switch (type) {
			case "shape" -> state.shapes;
			case "edge" -> state.edges;
			case "line" -> state.lines;
			default -> state.notes;
		};
	}

	/** An element from the JSON of a removal: the attributes, and the links of a note. */
	private static Element fromJson(String id, JsonNode json) {
		Element element = new Element(id);
		for (var field : json.properties()) {
			String name = field.getKey();
			if (name.equals("id") || name.equals("cascade") || name.equals("links")) {
				continue;
			}
			element.set(name, field.getValue());
		}
		for (JsonNode link : json.path("links")) {
			element.set("link:" + link.asString(), new StringNode(link.asString()));
		}
		return element;
	}

	/** The entity or connection at the position: the attributes the later operations touched, with the changes elsewhere. */
	private void finish(DiagramState state, EntityElement entity, long seq) {
		Optional<EntityStore.StoredEntity> stored = this.entityStore.find(entity.id);
		if (stored.isEmpty()) {
			return;
		}
		EntityStore.StoredEntity current = stored.get();
		entity.name = current.name();
		entity.version = current.version();
		Map<UUID, TypedValue> values = this.entityStore.values(entity.id);
		Set<String> attributes = new TreeSet<>(entity.attrs.keySet());
		for (String attribute : attributes) {
			entity.current.put(attribute, currentValue(current, values, attribute));
		}
		elsewhere(entity, current);
	}

	private static JsonNode currentValue(EntityStore.StoredEntity current, Map<UUID, TypedValue> values, String attribute) {
		String text = switch (attribute) {
			case "name" -> current.name();
			case "description" -> current.description();
			case "parent" -> (current.parentEntityId() == null) ? null : current.parentEntityId().toString();
			default -> {
				var matcher = VALUE.matcher(attribute);
				yield matcher.matches() ? DiagramOperations.text(values.get(UUID.fromString(matcher.group(1)))) : null;
			}
		};
		if (text == null || (text.isEmpty() && !attribute.equals("name"))) {
			return ABSENT;
		}
		return "parent".equals(attribute) ? DiagramOperations.MAPPER.valueToTree(Integer.parseInt(text)) : new StringNode(text);
	}

	/**
	 * The attributes changed by entity versions that no operation of this diagram wrote, after the first version of the diagram
	 * after the position: their value before the first such version and now.
	 */
	private void elsewhere(EntityElement entity, EntityStore.StoredEntity current) {
		if (entity.diagramVersions.isEmpty() || entity.absentThrough()) {
			return;
		}
		int first = entity.diagramVersions.stream().mapToInt(Integer::intValue).min().getAsInt();
		List<Integer> foreign = new ArrayList<>();
		for (int version = first + 1; version <= current.version(); version++) {
			if (!entity.diagramVersions.contains(version)) {
				foreign.add(version);
			}
		}
		if (foreign.isEmpty()) {
			return;
		}
		Map<Integer, List<EntityHistoryStore.ChangedField>> changes = this.history.changes(entity.id, foreign);
		Optional<EntityVersionStore.State> before = this.versions.state(entity.id, foreign.get(0) - 1);
		Map<UUID, TypedValue> values = this.entityStore.values(entity.id);
		for (var changed : changes.values()) {
			for (EntityHistoryStore.ChangedField field : changed) {
				String attribute = (field.propertyDefId() != null) ? "value:" + field.propertyDefId()
						: switch (field.systemField()) {
							case EntityVersionStore.NAME -> "name";
							case EntityVersionStore.DESCRIPTION -> "description";
							case EntityVersionStore.PARENT -> "parent";
							default -> null;
						};
				if (attribute == null || entity.attrs.containsKey(attribute) || entity.elsewhere.containsKey(attribute)) {
					continue;
				}
				JsonNode now = currentValue(current, values, attribute);
				JsonNode was = ABSENT;
				if (before.isPresent()) {
					was = oldValue(before.get(), attribute);
				}
				entity.elsewhere.put(attribute, new JsonNode[] { was, now });
			}
		}
	}

	private static JsonNode oldValue(EntityVersionStore.State state, String attribute) {
		String text;
		var matcher = VALUE.matcher(attribute);
		if (matcher.matches()) {
			text = DiagramOperations.text(state.values().get(UUID.fromString(matcher.group(1))));
		}
		else {
			text = state.systemFields().get(switch (attribute) {
				case "name" -> EntityVersionStore.NAME;
				case "description" -> EntityVersionStore.DESCRIPTION;
				default -> EntityVersionStore.PARENT;
			});
		}
		if (text == null || (text.isEmpty() && !attribute.equals("name"))) {
			return ABSENT;
		}
		return "parent".equals(attribute) ? DiagramOperations.MAPPER.valueToTree(Integer.parseInt(text)) : new StringNode(text);
	}

	private static JsonNode parse(String json) {
		return (json == null) ? null : DiagramOperations.MAPPER.readTree(json);
	}

	/** Whether two attribute values are the same: numbers by value, others by content; absent and null are the same. */
	public static boolean same(JsonNode a, JsonNode b) {
		boolean aNone = a == null || a.isNull();
		boolean bNone = b == null || b.isNull();
		if (aNone || bNone) {
			return aNone && bNone;
		}
		if (a.isNumber() && b.isNumber()) {
			return a.decimalValue().compareTo(b.decimalValue()) == 0;
		}
		if (a.isArray() && b.isArray()) {
			if (a.size() != b.size()) {
				return false;
			}
			for (int i = 0; i < a.size(); i++) {
				if (!same(a.get(i), b.get(i))) {
					return false;
				}
			}
			return true;
		}
		if (a.isObject() && b.isObject()) {
			Set<String> names = new HashSet<>();
			a.propertyNames().forEach(names::add);
			b.propertyNames().forEach(names::add);
			for (String name : names) {
				if (!same(a.get(name), b.get(name))) {
					return false;
				}
			}
			return true;
		}
		return a.equals(b);
	}

}
