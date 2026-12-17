package io.oea.app.diagram.collaboration;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON messages of the collaboration session (design D2 of us-161-collaboration-presence): strict
 * parsing of what a participant sends and the text of what the server sends. Server messages are
 * built from validated values only, never from the client's text.
 */
final class CollaborationMessages {

	/** Largest frame in bytes; a larger one closes the connection with 1009. */
	static final int MAX_FRAME_BYTES = 4096;

	static final int MAX_SHAPES = 100;

	static final BigDecimal MAX_COORDINATE = new BigDecimal("100000");

	private static final Pattern UUID_FORM = Pattern
		.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	private static final JsonMapper MAPPER = JsonMapper.builder()
		.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
		.build();

	private CollaborationMessages() {
	}

	/** A valid message of a participant. */
	sealed interface Incoming permits Pointer, Selection {
	}

	/** The pointer of the sender; {@code x} and {@code y} are both null when it left the canvas. */
	record Pointer(BigDecimal x, BigDecimal y) implements Incoming {
	}

	record Selection(List<UUID> shapeIds) implements Incoming {
	}

	/** The message, or empty if it is malformed, of an unknown type or outside the limits. */
	static Optional<Incoming> parse(String payload) {
		JsonNode root;
		try {
			root = MAPPER.readTree(payload);
		}
		catch (JacksonException ex) {
			return Optional.empty();
		}
		if (root == null || !root.isObject()) {
			return Optional.empty();
		}
		String type = root.path("type").isString() ? root.path("type").asString() : "";
		return switch (type) {
			case "pointer" -> pointer(root);
			case "selection" -> selection(root);
			default -> Optional.empty();
		};
	}

	private static Optional<Incoming> pointer(JsonNode root) {
		JsonNode x = root.get("x");
		JsonNode y = root.get("y");
		if (x == null || y == null) {
			return Optional.empty();
		}
		if (x.isNull() && y.isNull()) {
			return Optional.of(new Pointer(null, null));
		}
		if (!x.isNumber() || !y.isNumber()) {
			return Optional.empty();
		}
		BigDecimal px = x.decimalValue();
		BigDecimal py = y.decimalValue();
		if (!coordinate(px) || !coordinate(py)) {
			return Optional.empty();
		}
		return Optional.of(new Pointer(px, py));
	}

	/** Within ±100000 with at most two decimals. */
	private static boolean coordinate(BigDecimal value) {
		return value.abs().compareTo(MAX_COORDINATE) <= 0 && value.stripTrailingZeros().scale() <= 2;
	}

	private static Optional<Incoming> selection(JsonNode root) {
		JsonNode ids = root.get("shapeIds");
		if (ids == null || !ids.isArray() || ids.size() > MAX_SHAPES) {
			return Optional.empty();
		}
		List<UUID> shapes = new ArrayList<>();
		for (JsonNode id : ids) {
			if (!id.isString() || !UUID_FORM.matcher(id.asString()).matches()) {
				return Optional.empty();
			}
			shapes.add(UUID.fromString(id.asString()));
		}
		return Optional.of(new Selection(List.copyOf(shapes)));
	}

	static int bytes(String payload) {
		return payload.getBytes(StandardCharsets.UTF_8).length;
	}

	// Server to client

	static String welcome(Participant self, List<Participant> others) {
		StringBuilder text = new StringBuilder("{\"type\":\"welcome\",\"self\":").append(participant(self))
			.append(",\"participants\":[");
		for (int i = 0; i < others.size(); i++) {
			text.append((i == 0) ? "" : ",").append(participant(others.get(i)));
		}
		return text.append("]}").toString();
	}

	static String joined(Participant participant) {
		return "{\"type\":\"joined\",\"participant\":" + participant(participant) + "}";
	}

	static String left(UUID participantId) {
		return "{\"type\":\"left\",\"participantId\":\"" + participantId + "\"}";
	}

	static String pointer(UUID participantId, Pointer pointer) {
		return "{\"type\":\"pointer\",\"participantId\":\"" + participantId + "\",\"x\":" + number(pointer.x())
				+ ",\"y\":" + number(pointer.y()) + "}";
	}

	static String selection(UUID participantId, List<UUID> shapeIds) {
		StringBuilder text = new StringBuilder("{\"type\":\"selection\",\"participantId\":\"").append(participantId)
			.append("\",\"shapeIds\":[");
		for (int i = 0; i < shapeIds.size(); i++) {
			text.append((i == 0) ? "" : ",").append('"').append(shapeIds.get(i)).append('"');
		}
		return text.append("]}").toString();
	}

	private static String participant(Participant participant) {
		return "{\"participantId\":\"" + participant.participantId() + "\",\"personId\":"
				+ ((participant.personId() == null) ? "null" : participant.personId()) + ",\"displayName\":"
				+ MAPPER.writeValueAsString(participant.displayName()) + ",\"colour\":" + participant.colour() + "}";
	}

	private static String number(BigDecimal value) {
		return (value == null) ? "null" : value.stripTrailingZeros().toPlainString();
	}

}
