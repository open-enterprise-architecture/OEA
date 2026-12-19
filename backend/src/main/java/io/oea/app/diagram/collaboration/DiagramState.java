package io.oea.app.diagram.collaboration;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * The state of a diagram at a position of its operation log (design D2 of us-166-diagram-checkpoints): the layout elements as
 * attributes by ID, the entities and connections the log touched after the position, and what the later operations of the
 * diagram did to them. Attributes carry the JSON of the log; a missing or {@code null} value is an absent attribute.
 */
public final class DiagramState {

	/** A layout element with its attributes; notes hold their links as {@code link:<shapeId>}. */
	public static final class Element {

		public final String id;

		public final Map<String, JsonNode> attrs = new LinkedHashMap<>();

		Element(String id) {
			this.id = id;
		}

		/** A copy; attributes are immutable nodes. */
		Element copy() {
			Element copy = new Element(this.id);
			copy.attrs.putAll(this.attrs);
			return copy;
		}

		void set(String attribute, JsonNode value) {
			if (value == null || value.isNull()) {
				this.attrs.remove(attribute);
			}
			else {
				this.attrs.put(attribute, value);
			}
		}

		public JsonNode get(String attribute) {
			return this.attrs.get(attribute);
		}

	}

	/** An entity or connection the log touched after the position. */
	public static final class EntityElement {

		public final int id;

		public final boolean connection;

		/** Whether it existed and was active at the position. */
		public boolean active;

		/** Whether it is active now. */
		public boolean activeNow;

		public String name;

		/** The attributes at the position: {@code name}, {@code description}, {@code parent}, {@code value:<id>}. */
		public final Map<String, JsonNode> attrs = new LinkedHashMap<>();

		/** The attributes now. */
		public final Map<String, JsonNode> current = new LinkedHashMap<>();

		/** The new value of the last operation of this diagram on the attribute after the position ({@code null} value kept). */
		public final Map<String, JsonNode> lastNew = new LinkedHashMap<>();

		/** Created through the diagram after the position. */
		public boolean createdThrough;

		/** Deleted through the diagram after the position, with the time of that soft deletion. */
		public boolean deletedThrough;

		public Instant deletedAt;

		/** Whether the first operation of this diagram after the position that created or deleted it was a deletion. */
		public boolean deletedThroughFirst;

		/** Whether a creating or deleting operation was seen. */
		public boolean structuralSeen;

		/** Whether the first such operation was a restoration through this diagram (it was deleted at the position). */
		public boolean undeletedThroughFirst;

		/** The position of the first creating, deleting or restoring operation after the position. */
		public long structuralSeq;

		/** The times of the soft deletions that operations of this diagram logged after the position. */
		public final Set<Instant> loggedDeletions = new HashSet<>();

		/** Whether it is absent at the position because of an operation of this diagram: created, or restored since. */
		public boolean absentThrough() {
			return (this.createdThrough || this.undeletedThroughFirst) && !this.deletedThroughFirst;
		}

		/** The attributes changed by entity versions of other writers: the value before and now. */
		public final Map<String, JsonNode[]> elsewhere = new LinkedHashMap<>();

		/** Whether it is deleted now, and the time. */
		public Instant deletedNowAt;

		public int version;

		public int firstVersionAfter = Integer.MAX_VALUE;

		/** The entity versions the operations of this diagram wrote after the position. */
		public final Set<Integer> diagramVersions = new HashSet<>();

		EntityElement(int id, boolean connection) {
			this.id = id;
			this.connection = connection;
		}

	}

	public final long seq;

	public final Map<String, Element> shapes = new LinkedHashMap<>();

	public final Map<String, Element> edges = new LinkedHashMap<>();

	public final Map<String, Element> lines = new LinkedHashMap<>();

	public final Map<String, Element> notes = new LinkedHashMap<>();

	public final Map<Integer, EntityElement> entities = new HashMap<>();

	/** Whether the entity of the shape (by entity ID) was active at the position, for every entity of a shape or an edge. */
	public final Map<Integer, Boolean> entityActive = new HashMap<>();

	DiagramState(long seq) {
		this.seq = seq;
	}

	/** Whether the shape is shown: stored and its entity is active. */
	public boolean shapeShown(Element shape) {
		JsonNode entity = shape.get("entityId");
		return entity != null && this.entityActive.getOrDefault(entity.asInt(), true);
	}

	/** Whether the edge is shown: stored, its connection is active and both shapes are shown. */
	public boolean edgeShown(Element edge) {
		JsonNode connection = edge.get("connectionId");
		if (connection == null || !this.entityActive.getOrDefault(connection.asInt(), true)) {
			return false;
		}
		Element source = this.shapes.get(edge.get("sourceShapeId").asString());
		Element target = this.shapes.get(edge.get("targetShapeId").asString());
		return source != null && target != null && shapeShown(source) && shapeShown(target);
	}

}
