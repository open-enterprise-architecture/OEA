package io.oea.app.diagram.collaboration;

import io.oea.app.diagram.Diagrams;
import io.oea.app.diagram.collaboration.DiagramState.Element;
import io.oea.app.diagram.collaboration.DiagramState.EntityElement;
import io.oea.app.metamodel.HistoryVisibility;
import io.oea.app.metamodel.OverrideAccessAudit;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.core.diagram.DiagramCheckpointStore;
import io.oea.core.diagram.DiagramVersionStore;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityVersionStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The comparison of a state of a diagram with the current state (design D3 of us-166-diagram-checkpoints): the differences of the
 * layout elements and of the entities and connections changed through the diagram or elsewhere, filtered per reader.
 */
@Service
public class DiagramComparisons {

	/** The most differences of a comparison. */
	public static final int MAX_DIFFERENCES = 20000;

	private static final Pattern VALUE = Pattern.compile("value:([0-9a-fA-F-]{36})");

	private final Diagrams diagrams;

	private final DiagramStates states;

	private final DiagramCheckpointStore checkpoints;

	private final DiagramVersionStore versions;

	private final EntityStore entityStore;

	private final EntityVersionStore names;

	private final PropertyAccess access;

	private final PermissionResolver permissions;

	private final HistoryVisibility visibility;

	private final OverrideAccessAudit overrideAudit;

	public DiagramComparisons(Diagrams diagrams, DiagramStates states, DiagramCheckpointStore checkpoints,
			DiagramVersionStore versions, EntityStore entityStore, EntityVersionStore names, PropertyAccess access,
			PermissionResolver permissions, HistoryVisibility visibility, OverrideAccessAudit overrideAudit) {
		this.diagrams = diagrams;
		this.states = states;
		this.checkpoints = checkpoints;
		this.versions = versions;
		this.entityStore = entityStore;
		this.names = names;
		this.access = access;
		this.permissions = permissions;
		this.visibility = visibility;
		this.overrideAudit = overrideAudit;
	}

	/** A state of the history: its position and what names it. */
	public record StateRef(long seq, UUID checkpointId, String checkpointName, Long versionId) {
	}

	/** One changed attribute; the values are JSON, {@code null} for none. */
	public record AttrDiff(String attribute, JsonNode oldValue, JsonNode newValue, boolean throughDiagram) {
	}

	/** A shape, edge, hierarchy line or note that differs. */
	public record LayoutDiff(String id, String kind, String change, String label, Integer entityId, boolean throughDiagram,
			ObjectNode old, ObjectNode current, List<AttrDiff> attributes) {

		int count() {
			return this.attributes.isEmpty() ? 1 : this.attributes.size();
		}

	}

	/** An entity or connection that differs. */
	public record EntityDiff(int id, String kind, String change, String name, boolean throughDiagram, List<AttrDiff> attributes) {

		int count() {
			return this.attributes.isEmpty() ? 1 : this.attributes.size();
		}

	}

	/** The differences between a state and the current state. */
	public record Comparison(long operationSeq, int differenceCount, List<LayoutDiff> shapes, List<LayoutDiff> edges,
			List<LayoutDiff> lines, List<LayoutDiff> notes, List<EntityDiff> entities) {
	}

	/**
	 * The state named by exactly one of the checkpoint and the version of the diagram.
	 *
	 * @throws InvalidRequestFieldException for none or both (400)
	 * @throws NoSuchElementException for an unknown one or one of another diagram (404)
	 */
	@Transactional(readOnly = true)
	public StateRef resolve(UUID diagramId, UUID checkpointId, Long versionId) {
		if ((checkpointId == null) == (versionId == null)) {
			throw new InvalidRequestFieldException("checkpointId", "Name exactly one of checkpointId and versionId.");
		}
		this.diagrams.get(diagramId);
		if (checkpointId != null) {
			DiagramCheckpointStore.Checkpoint checkpoint = this.checkpoints.find(diagramId, checkpointId)
				.orElseThrow(() -> new NoSuchElementException("checkpoint " + checkpointId));
			return new StateRef(checkpoint.operationSeq(), checkpointId, checkpoint.name(), null);
		}
		DiagramVersionStore.Version version = this.versions.find(diagramId, versionId)
			.orElseThrow(() -> new NoSuchElementException("version " + versionId));
		return new StateRef(version.lastSeq(), null, null, versionId);
	}

	/**
	 * Compares the state with the current state for the reader.
	 *
	 * @throws DiagramStateException {@code COMPARISON_TOO_LARGE} above 20,000 differences, {@code STATE_NOT_RECONSTRUCTABLE}
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Comparison compare(OeaPrincipal principal, UUID diagramId, UUID checkpointId, Long versionId) {
		StateRef ref = resolve(diagramId, checkpointId, versionId);
		DiagramState old = this.states.at(diagramId, ref.seq());
		DiagramState current = this.states.current(diagramId);
		Raw raw = diff(old, current);
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		Set<String> roles = new HashSet<>(this.permissions.roles(principal));
		Map<UUID, Set<Integer>> override = new HashMap<>();
		Map<Integer, Boolean> hidden = new HashMap<>();
		List<EntityDiff> entities = new ArrayList<>();
		for (EntityDiff entity : raw.entities()) {
			List<AttrDiff> attributes = new ArrayList<>();
			for (AttrDiff attribute : entity.attributes()) {
				Matcher matcher = VALUE.matcher(attribute.attribute());
				if (matcher.matches()) {
					UUID property = UUID.fromString(matcher.group(1));
					if (!snapshot.readableFor(property, entity.id())) {
						boolean hide = hidden.computeIfAbsent(entity.id(), (id) -> this.entityStore.find(id)
							.map((stored) -> this.visibility.hidden(roles, stored.metatypeId()))
							.orElse(false));
						if (hide) {
							continue;
						}
						JsonNode restricted = DiagramOperations.MAPPER.createObjectNode().put("restricted", true);
						attributes.add(new AttrDiff(attribute.attribute(), isNone(attribute.oldValue()) ? null : restricted,
								isNone(attribute.newValue()) ? null : restricted, attribute.throughDiagram()));
						continue;
					}
					if (snapshot.throughOverrideFor(property, entity.id())) {
						override.computeIfAbsent(property, (id) -> new LinkedHashSet<>()).add(entity.id());
					}
				}
				attributes.add(attribute);
			}
			if (attributes.isEmpty() && "changed".equals(entity.change())) {
				continue;
			}
			entities.add(new EntityDiff(entity.id(), entity.kind(), entity.change(), entity.name(), entity.throughDiagram(), attributes));
		}
		int count = entities.stream().mapToInt(EntityDiff::count).sum();
		count += raw.shapes().stream().mapToInt(LayoutDiff::count).sum() + raw.edges().stream().mapToInt(LayoutDiff::count).sum()
				+ raw.lines().stream().mapToInt(LayoutDiff::count).sum() + raw.notes().stream().mapToInt(LayoutDiff::count).sum();
		if (count > MAX_DIFFERENCES) {
			throw new DiagramStateException(DiagramStateException.Reason.COMPARISON_TOO_LARGE,
					"The state differs in more than " + MAX_DIFFERENCES + " attributes and elements.");
		}
		if (!override.isEmpty()) {
			Map<UUID, String> propertyNames = new HashMap<>();
			override.keySet().forEach((id) -> propertyNames.put(id, id.toString()));
			this.overrideAudit.append(principal, "collaboration", 0, "diagram", diagramId.toString(), propertyNames, override);
		}
		return new Comparison(ref.seq(), count, raw.shapes(), raw.edges(), raw.lines(), raw.notes(), entities);
	}

	private static boolean isNone(JsonNode node) {
		return node == null || node.isNull();
	}

	/** The differences before the filter per reader. */
	record Raw(List<LayoutDiff> shapes, List<LayoutDiff> edges, List<LayoutDiff> lines, List<LayoutDiff> notes,
			List<EntityDiff> entities) {
	}

	Raw diff(DiagramState old, DiagramState current) {
		Set<Integer> ids = new HashSet<>();
		for (DiagramState state : List.of(old, current)) {
			state.shapes.values().forEach((shape) -> ids.add(shape.get("entityId").asInt()));
			state.edges.values().forEach((edge) -> ids.add(edge.get("connectionId").asInt()));
		}
		Map<Integer, String> label = this.names.entityNames(ids);
		List<LayoutDiff> shapes = layout("shape", old.shapes, current.shapes, old::shapeShown, current::shapeShown, label);
		List<LayoutDiff> edges = layout("edge", old.edges, current.edges, old::edgeShown, current::edgeShown, label);
		List<LayoutDiff> lines = layout("hierarchy-line", old.lines, current.lines, (line) -> true, (line) -> true, label);
		List<LayoutDiff> notes = layout("note", old.notes, current.notes, (note) -> true, (note) -> true, label);
		List<EntityDiff> entities = new ArrayList<>();
		for (EntityElement entity : old.entities.values()) {
			String kind = entity.connection ? "connection" : "entity";
			if (!entity.active && entity.activeNow) {
				entities.add(new EntityDiff(entity.id, kind, "created", entity.name, true, List.of()));
			}
			else if (entity.active && !entity.activeNow) {
				entities.add(new EntityDiff(entity.id, kind, "deleted", entity.name, entity.deletedThrough, List.of()));
			}
			else if (entity.active) {
				List<AttrDiff> attributes = new ArrayList<>();
				for (var attribute : entity.attrs.entrySet()) {
					JsonNode was = attribute.getValue();
					JsonNode now = entity.current.get(attribute.getKey());
					if (!DiagramStates.same(was, now)) {
						attributes.add(new AttrDiff(attribute.getKey(), none(was), none(now),
								DiagramStates.same(now, entity.lastNew.get(attribute.getKey()))));
					}
				}
				for (var elsewhere : entity.elsewhere.entrySet()) {
					if (!DiagramStates.same(elsewhere.getValue()[0], elsewhere.getValue()[1])) {
						attributes.add(new AttrDiff(elsewhere.getKey(), none(elsewhere.getValue()[0]), none(elsewhere.getValue()[1]),
								false));
					}
				}
				if (!attributes.isEmpty()) {
					entities.add(new EntityDiff(entity.id, kind, "changed", entity.name,
							attributes.stream().anyMatch(AttrDiff::throughDiagram), attributes));
				}
			}
		}
		entities.sort(java.util.Comparator.comparingInt(EntityDiff::id));
		return new Raw(shapes, edges, lines, notes, entities);
	}

	private static JsonNode none(JsonNode node) {
		return isNone(node) ? null : node;
	}

	private static List<LayoutDiff> layout(String kind, Map<String, Element> before, Map<String, Element> now,
			Predicate<Element> shownBefore, Predicate<Element> shownNow, Map<Integer, String> labels) {
		List<LayoutDiff> result = new ArrayList<>();
		Set<String> ids = new LinkedHashSet<>(now.keySet());
		ids.addAll(before.keySet());
		for (String id : ids) {
			Element was = before.get(id);
			Element is = now.get(id);
			boolean shownWas = was != null && shownBefore.test(was);
			boolean shownIs = is != null && shownNow.test(is);
			if (!shownWas && !shownIs) {
				continue;
			}
			Element any = shownIs ? is : was;
			Integer entity = entityOf(kind, any);
			String text = label(kind, any, labels);
			if (shownWas && !shownIs) {
				result.add(new LayoutDiff(id, kind, "removed", text, entity, is == null, object(was), null, List.of()));
			}
			else if (!shownWas) {
				result.add(new LayoutDiff(id, kind, "added", text, entity, was == null, null, object(is), List.of()));
			}
			else {
				List<AttrDiff> attributes = new ArrayList<>();
				Set<String> names = new LinkedHashSet<>(was.attrs.keySet());
				names.addAll(is.attrs.keySet());
				for (String name : names) {
					if (!DiagramStates.same(was.get(name), is.get(name))) {
						attributes.add(new AttrDiff(name, was.get(name), is.get(name), true));
					}
				}
				if (!attributes.isEmpty()) {
					result.add(new LayoutDiff(id, kind, change(kind, attributes), text, entity, true, object(was), object(is),
							attributes));
				}
			}
		}
		return result;
	}

	private static String change(String kind, List<AttrDiff> attributes) {
		if (!"shape".equals(kind)) {
			return "changed";
		}
		boolean moved = false;
		boolean resized = false;
		boolean other = false;
		for (AttrDiff attribute : attributes) {
			switch (attribute.attribute()) {
				case "x", "y" -> moved = true;
				case "width", "height" -> resized = true;
				default -> other = true;
			}
		}
		if (other || (moved && resized)) {
			return "changed";
		}
		return moved ? "moved" : "resized";
	}

	private static Integer entityOf(String kind, Element element) {
		JsonNode id = "shape".equals(kind) ? element.get("entityId") : "edge".equals(kind) ? element.get("connectionId") : null;
		return (id == null) ? null : id.asInt();
	}

	private static String label(String kind, Element element, Map<Integer, String> labels) {
		Integer entity = entityOf(kind, element);
		if (entity != null) {
			return labels.get(entity);
		}
		return "note".equals(kind) ? element.get("text").asString() : null;
	}

	private static ObjectNode object(Element element) {
		ObjectNode node = DiagramOperations.MAPPER.createObjectNode();
		element.attrs.forEach(node::set);
		return node;
	}

}
