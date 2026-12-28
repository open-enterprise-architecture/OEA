package io.oea.app.diagram.collaboration;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * The strict parsing of one operation of a participant (design D2, D3 step 1 of us-162-diagram-co-editing): the kind, the
 * required attributes with their types and the limits of {@code saveDiagramView}. Anything else is {@code invalid}.
 */
final class OperationParser {

	static final BigDecimal MAX_COORDINATE = new BigDecimal("100000");

	static final BigDecimal MAX_SIZE = new BigDecimal("10000");

	static final int MAX_POINTS = 50;

	static final int MAX_NAME = 255;

	static final int MAX_DESCRIPTION = 2000;

	static final Set<String> KINDS = Set.of("shape.add", "shape.set", "shape.remove", "edge.add", "edge.set",
			"edge.remove", "line.add", "line.remove", "entity.create", "connection.create", "entity.set", "entity.parent",
			"entity.delete", "note.add", "note.set", "note.remove", "note.link", "note.unlink");

	static final int MAX_NOTE_TEXT = 4000;

	static final int MAX_Z = 100000;

	static final Set<String> NOTE_COLORS = Set.of("yellow", "blue", "green", "pink", "grey");

	private static final Set<String> NOTE_SET_FIELDS = Set.of("kind", "target", "undoOf", "text", "color", "hiddenInExport",
			"x", "y", "width", "height", "z");

	private static final Pattern UUID_FORM = Pattern
		.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	private static final Pattern VALUE_ATTRIBUTE = Pattern.compile("value:([0-9a-fA-F-]{36})");

	private OperationParser() {
	}

	/** An operation that cannot be applied: the code, and the text for the person. */
	static final class Rejection extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final String code;

		private final int index;

		private final String target;

		private final String person;

		Rejection(String code, int index, String target, String message) {
			this(code, index, target, message, null);
		}

		Rejection(String code, int index, String target, String message, String person) {
			super(message);
			this.code = code;
			this.index = index;
			this.target = target;
			this.person = person;
		}

		String person() {
			return this.person;
		}

		String code() {
			return this.code;
		}

		int index() {
			return this.index;
		}

		String target() {
			return this.target;
		}

	}

	/** A parsed operation: the JSON as sent, with the target kind and ID already read. */
	record Operation(int index, String kind, JsonNode json, String target, Long undoOf) {

		UUID uuid(String field) {
			JsonNode node = this.json.get(field);
			return (node == null || node.isNull()) ? null : UUID.fromString(node.asString());
		}

		Integer integer(String field) {
			JsonNode node = this.json.get(field);
			return (node == null || node.isNull()) ? null : node.asInt();
		}

		boolean has(String field) {
			return this.json.has(field);
		}

		BigDecimal decimal(String field) {
			JsonNode node = this.json.get(field);
			return (node == null || node.isNull()) ? null : node.decimalValue();
		}

		String string(String field) {
			JsonNode node = this.json.get(field);
			return (node == null || node.isNull()) ? null : node.asString();
		}

		boolean layoutKind() {
			return this.kind.startsWith("shape.") || this.kind.startsWith("edge.") || this.kind.startsWith("line.")
					|| this.kind.startsWith("note.");
		}

		/** The property of an {@code entity.set} of a value, or {@code null} for name and description. */
		UUID valueProperty() {
			String attribute = string("attribute");
			if (attribute == null) {
				return null;
			}
			var matcher = VALUE_ATTRIBUTE.matcher(attribute);
			return matcher.matches() ? UUID.fromString(matcher.group(1)) : null;
		}

	}

	static Operation parse(JsonNode json, int index) {
		if (json == null || !json.isObject()) {
			throw invalid(index, null, "The operation is no object.");
		}
		String kind = text(json.get("kind"));
		if (kind == null || !KINDS.contains(kind)) {
			throw invalid(index, null, "The kind of the operation is unknown.");
		}
		String target = text(json.get("target"));
		JsonNode undo = json.get("undoOf");
		Long undoOf = null;
		if (undo != null && !undo.isNull()) {
			if (!undo.isIntegralNumber() || undo.asLong() < 1) {
				throw invalid(index, target, "undoOf is no server sequence number.");
			}
			undoOf = undo.asLong();
		}
		Operation op = new Operation(index, kind, json, target, undoOf);
		switch (kind) {
			case "shape.add" -> shapeAdd(op);
			case "shape.set" -> shapeSet(op);
			case "shape.remove", "edge.remove", "line.remove" -> uuidTarget(op);
			case "edge.add" -> edgeAdd(op);
			case "edge.set" -> {
				uuidTarget(op);
				points(op, false);
				routing(op, false);
				if (!op.has("points") && !op.has("routing")) {
					throw invalid(op.index(), op.target(), "points or routing is required.");
				}
			}
			case "line.add" -> {
				uuidTarget(op);
				requireUuid(op, "parentShapeId");
				requireUuid(op, "childShapeId");
			}
			case "note.add" -> noteAdd(op);
			case "note.set" -> noteSet(op);
			case "note.remove" -> uuidTarget(op);
			case "note.link", "note.unlink" -> {
				uuidTarget(op);
				requireUuid(op, "shapeId");
			}
			case "entity.create" -> entityCreate(op);
			case "connection.create" -> connectionCreate(op);
			case "entity.set" -> entitySet(op);
			case "entity.parent" -> {
				intTarget(op);
				parent(op);
			}
			default -> {
				intTarget(op);
				JsonNode version = json.get("expectedVersion");
				if (version != null && !version.isNull() && !version.isIntegralNumber()) {
					throw invalid(index, target, "expectedVersion is no number.");
				}
			}
		}
		return op;
	}

	private static void noteAdd(Operation op) {
		uuidTarget(op);
		noteText(op, true);
		for (String field : new String[] { "x", "y" }) {
			position(op, field, true);
		}
		for (String field : new String[] { "width", "height" }) {
			size(op, field, true);
		}
		noteOptionals(op);
	}

	private static void noteSet(Operation op) {
		uuidTarget(op);
		for (var entry : op.json().properties()) {
			if (!NOTE_SET_FIELDS.contains(entry.getKey())) {
				throw invalid(op.index(), op.target(), "note.set does not know the field " + entry.getKey() + ".");
			}
		}
		boolean any = noteText(op, false);
		for (String field : new String[] { "x", "y" }) {
			any |= position(op, field, false);
		}
		for (String field : new String[] { "width", "height" }) {
			any |= size(op, field, false);
		}
		any |= noteOptionals(op);
		if (!any) {
			throw invalid(op.index(), op.target(), "note.set names no attribute.");
		}
	}

	private static boolean noteText(Operation op, boolean required) {
		JsonNode node = op.json().get("text");
		if (node == null) {
			if (required) {
				throw invalid(op.index(), op.target(), "The text is required.");
			}
			return false;
		}
		if (!node.isString() || !validNoteText(node.asString())) {
			throw invalid(op.index(), op.target(), "The text of a note has 1 to 4000 characters and is not only white space.");
		}
		return true;
	}

	/** A note text: 1 to 4000 code points, not only white space. */
	static boolean validNoteText(String text) {
		int length = text.codePointCount(0, text.length());
		return length >= 1 && length <= MAX_NOTE_TEXT && !text.isBlank();
	}

	private static boolean noteOptionals(Operation op) {
		boolean any = false;
		if (op.has("color")) {
			JsonNode node = op.json().get("color");
			if (!node.isString() || !NOTE_COLORS.contains(node.asString())) {
				throw invalid(op.index(), op.target(), "The colour is yellow, blue, green, pink or grey.");
			}
			any = true;
		}
		if (op.has("hiddenInExport")) {
			if (!op.json().get("hiddenInExport").isBoolean()) {
				throw invalid(op.index(), op.target(), "hiddenInExport is no boolean.");
			}
			any = true;
		}
		if (op.has("z")) {
			JsonNode node = op.json().get("z");
			if (!node.isIntegralNumber() || node.asLong() < 0 || node.asLong() > MAX_Z) {
				throw invalid(op.index(), op.target(), "z is a number from 0 to 100000.");
			}
			any = true;
		}
		return any;
	}

	private static void shapeAdd(Operation op) {
		uuidTarget(op);
		exactlyOne(op, "entityId", "newEntityKey");
		optionalKey(op, "entityId");
		optionalUuid(op, "newEntityKey");
		for (String field : new String[] { "x", "y" }) {
			position(op, field, true);
		}
		for (String field : new String[] { "width", "height" }) {
			size(op, field, true);
		}
		shapeOptionals(op);
	}

	private static void shapeSet(Operation op) {
		uuidTarget(op);
		boolean any = false;
		for (String field : new String[] { "x", "y" }) {
			any |= position(op, field, false);
		}
		for (String field : new String[] { "width", "height" }) {
			any |= size(op, field, false);
		}
		any |= shapeOptionals(op);
		if (!any) {
			throw invalid(op.index(), op.target(), "shape.set names no attribute.");
		}
	}

	private static boolean shapeOptionals(Operation op) {
		boolean any = false;
		if (op.has("parentShapeId")) {
			nullableUuid(op, "parentShapeId");
			any = true;
		}
		if (op.has("after")) {
			nullableUuid(op, "after");
			any = true;
		}
		if (op.has("collapsed")) {
			if (!op.json().get("collapsed").isBoolean()) {
				throw invalid(op.index(), op.target(), "collapsed is no boolean.");
			}
			any = true;
		}
		if (op.has("orientation")) {
			String orientation = op.string("orientation");
			if (!"horizontal".equals(orientation) && !"vertical".equals(orientation)) {
				throw invalid(op.index(), op.target(), "orientation is horizontal or vertical.");
			}
			any = true;
		}
		return any;
	}

	private static void edgeAdd(Operation op) {
		uuidTarget(op);
		exactlyOne(op, "connectionId", "newConnectionKey");
		optionalKey(op, "connectionId");
		optionalUuid(op, "newConnectionKey");
		requireUuid(op, "sourceShapeId");
		requireUuid(op, "targetShapeId");
		points(op, false);
		routing(op, true);
	}

	/** The course of an edge (US-122): one of the three values. */
	private static void routing(Operation op, boolean required) {
		if ((required || op.has("routing")) && !isRouting(op.json().get("routing"))) {
			throw invalid(op.index(), op.target(), "routing is straight, curved or orthogonal.");
		}
	}

	static boolean isRouting(JsonNode node) {
		return node != null && node.isString()
				&& ("straight".equals(node.asString()) || "curved".equals(node.asString())
						|| "orthogonal".equals(node.asString()));
	}

	private static void entityCreate(Operation op) {
		requireUuid(op, "newEntityKey");
		requireUuid(op, "metatypeId");
		name(op, true);
		description(op);
		values(op);
		if (op.has("parentEntityId") && op.has("parentNewEntityKey")) {
			throw invalid(op.index(), op.target(), "An entity has one parent.");
		}
		optionalKey(op, "parentEntityId");
		optionalUuid(op, "parentNewEntityKey");
	}

	private static void connectionCreate(Operation op) {
		requireUuid(op, "newConnectionKey");
		requireUuid(op, "metatypeId");
		name(op, false);
		description(op);
		values(op);
		optionalUuid(op, "sourceShapeId");
		optionalKey(op, "sourceEdgeConnectionId");
		optionalKey(op, "targetEntityId");
		optionalUuid(op, "targetNewEntityKey");
		if (op.has("targetEntityId") && op.has("targetNewEntityKey")) {
			throw invalid(op.index(), op.target(), "A connection has one target.");
		}
		if (op.has("sourceShapeId") && op.has("sourceEdgeConnectionId")) {
			throw invalid(op.index(), op.target(), "A connection has one source.");
		}
	}

	private static void entitySet(Operation op) {
		intTarget(op);
		String attribute = op.string("attribute");
		boolean value = op.has("value");
		boolean ref = op.has("valueRef");
		if (attribute == null || value == ref) {
			throw invalid(op.index(), op.target(), "entity.set names an attribute and a value or a valueRef.");
		}
		if ("name".equals(attribute)) {
			if (ref || op.string("value") == null) {
				throw invalid(op.index(), op.target(), "The name is a text.");
			}
			if (op.string("value").length() > MAX_NAME) {
				throw invalid(op.index(), op.target(), "The name has at most 255 characters.");
			}
		}
		else if ("description".equals(attribute)) {
			String text = ref ? null : op.string("value");
			if (text != null && text.length() > MAX_DESCRIPTION) {
				throw invalid(op.index(), op.target(), "The description has at most 2000 characters.");
			}
		}
		else if (op.valueProperty() == null) {
			throw invalid(op.index(), op.target(), "The attribute is name, description or value:<propertyDefId>.");
		}
		if (value && op.json().get("value") != null && !op.json().get("value").isNull() && !op.json().get("value").isString()) {
			throw invalid(op.index(), op.target(), "A value is a text.");
		}
		if (ref && !op.json().get("valueRef").isString()) {
			throw invalid(op.index(), op.target(), "A valueRef is a text.");
		}
	}

	private static void parent(Operation op) {
		if (op.has("parentEntityId") && op.has("parentNewEntityKey")) {
			throw invalid(op.index(), op.target(), "An entity has one parent.");
		}
		optionalKey(op, "parentEntityId");
		optionalUuid(op, "parentNewEntityKey");
	}

	private static void values(Operation op) {
		JsonNode values = op.json().get("values");
		if (values == null) {
			return;
		}
		if (!values.isArray()) {
			throw invalid(op.index(), op.target(), "values is no list.");
		}
		for (JsonNode value : values) {
			if (!value.isObject() || !value.has("propertyDefId") || !uuidText(value.get("propertyDefId"))) {
				throw invalid(op.index(), op.target(), "A value names its propertyDefId.");
			}
			JsonNode text = value.get("value");
			JsonNode ref = value.get("valueRef");
			if ((text != null && !text.isNull() && !text.isString()) || (ref != null && !ref.isString())
					|| (ref != null && text != null && !text.isNull())) {
				throw invalid(op.index(), op.target(), "A value is a text or a valueRef.");
			}
		}
	}

	private static void name(Operation op, boolean required) {
		JsonNode name = op.json().get("name");
		if (name == null) {
			if (required) {
				throw invalid(op.index(), op.target(), "The name is required.");
			}
			return;
		}
		if (!name.isString() || name.asString().length() > MAX_NAME) {
			throw invalid(op.index(), op.target(), "The name is a text of at most 255 characters.");
		}
	}

	private static void description(Operation op) {
		JsonNode description = op.json().get("description");
		if (description == null || description.isNull()) {
			return;
		}
		if (!description.isString() || description.asString().length() > MAX_DESCRIPTION) {
			throw invalid(op.index(), op.target(), "The description is a text of at most 2000 characters.");
		}
	}

	private static void points(Operation op, boolean required) {
		JsonNode points = op.json().get("points");
		if (points == null) {
			if (required) {
				throw invalid(op.index(), op.target(), "points is required.");
			}
			return;
		}
		if (!points.isArray() || points.size() > MAX_POINTS) {
			throw invalid(op.index(), op.target(), "An edge has at most 50 points.");
		}
		for (JsonNode point : points) {
			if (!point.isObject() || !coordinate(point.get("x")) || !coordinate(point.get("y"))) {
				throw invalid(op.index(), op.target(), "A point has x and y within 100000 with two decimals.");
			}
		}
	}

	private static boolean position(Operation op, String field, boolean required) {
		JsonNode node = op.json().get(field);
		if (node == null) {
			if (required) {
				throw invalid(op.index(), op.target(), field + " is required.");
			}
			return false;
		}
		if (!coordinate(node)) {
			throw invalid(op.index(), op.target(), field + " is within 100000 with two decimals.");
		}
		return true;
	}

	private static boolean size(Operation op, String field, boolean required) {
		JsonNode node = op.json().get(field);
		if (node == null) {
			if (required) {
				throw invalid(op.index(), op.target(), field + " is required.");
			}
			return false;
		}
		if (node.isNull() || !node.isNumber()) {
			throw invalid(op.index(), op.target(), field + " is a number.");
		}
		BigDecimal value = node.decimalValue();
		if (value.compareTo(BigDecimal.ONE) < 0 || value.compareTo(MAX_SIZE) > 0 || value.stripTrailingZeros().scale() > 2) {
			throw invalid(op.index(), op.target(), field + " is 1 to 10000 with two decimals.");
		}
		return true;
	}

	private static boolean coordinate(JsonNode node) {
		if (node == null || node.isNull() || !node.isNumber()) {
			return false;
		}
		BigDecimal value = node.decimalValue();
		return value.abs().compareTo(MAX_COORDINATE) <= 0 && value.stripTrailingZeros().scale() <= 2;
	}

	private static void exactlyOne(Operation op, String first, String second) {
		if (op.has(first) == op.has(second)) {
			throw invalid(op.index(), op.target(), "Exactly one of " + first + " and " + second + " is named.");
		}
	}

	private static void uuidTarget(Operation op) {
		if (op.target() == null || !UUID_FORM.matcher(op.target()).matches()) {
			throw invalid(op.index(), op.target(), "The target is a UUID.");
		}
	}

	private static void intTarget(Operation op) {
		if (op.target() == null || !op.target().matches("[0-9]{1,9}")) {
			throw invalid(op.index(), op.target(), "The target is an entity number.");
		}
	}

	private static void requireUuid(Operation op, String field) {
		if (!op.has(field) || !uuidText(op.json().get(field))) {
			throw invalid(op.index(), op.target(), field + " is a UUID.");
		}
	}

	private static void optionalUuid(Operation op, String field) {
		if (op.has(field) && !uuidText(op.json().get(field))) {
			throw invalid(op.index(), op.target(), field + " is a UUID.");
		}
	}

	private static void nullableUuid(Operation op, String field) {
		JsonNode node = op.json().get(field);
		if (!node.isNull() && !uuidText(node)) {
			throw invalid(op.index(), op.target(), field + " is a UUID or null.");
		}
	}

	private static void optionalKey(Operation op, String field) {
		JsonNode node = op.json().get(field);
		if (node != null && !(node.isIntegralNumber() && node.asLong() >= 1 && node.asLong() <= Integer.MAX_VALUE)
				&& !(node.isNull() && ("parentEntityId".equals(field)))) {
			throw invalid(op.index(), op.target(), field + " is an entity number.");
		}
	}

	private static boolean uuidText(JsonNode node) {
		return node != null && node.isString() && UUID_FORM.matcher(node.asString()).matches();
	}

	private static String text(JsonNode node) {
		return (node == null || !node.isString()) ? null : node.asString();
	}

	static Rejection invalid(int index, String target, String message) {
		return new Rejection("invalid", index, target, message);
	}

}
