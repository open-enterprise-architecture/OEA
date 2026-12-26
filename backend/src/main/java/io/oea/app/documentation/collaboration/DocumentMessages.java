package io.oea.app.documentation.collaboration;

import io.oea.app.shared.Participant;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON messages of the session of a document (contract {@code DocumentationClientMessage} and
 * {@code DocumentationServerMessage}): strict parsing of what a client sends and the text of what the server sends.
 * The updates are Base64 and are never read.
 */
final class DocumentMessages {

	/** Subprotocol of the session. */
	static final String SUBPROTOCOL = "oea.documentation.v1";

	/** Number of the schema of the editor's nodes and marks. */
	static final int SCHEMA = 1;

	static final int MAX_FRAME_BYTES = 1_048_576;

	static final int MAX_UPDATE_BYTES = 524_288;

	static final int MAX_POSITION_BYTES = 256;

	static final int MAX_CONTENT_CHARACTERS = 100_000;

	/**
	 * A seed or a merge may fill a frame like a snapshot: a frame of 1 MiB leaves 784,896 bytes as Base64 after 2 KiB for
	 * the rest of the message.
	 */
	static final int MAX_SEED_BYTES = 784_896;

	static final long MAX_STATE_BYTES = 8L * 1024 * 1024;

	private static final JsonMapper MAPPER = JsonMapper.builder()
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
		.build();

	private static final Set<String> TYPES = Set.of("enter", "leave", "update", "seed", "merge", "text", "snapshot",
			"rename", "cursor", "pointer");

	private DocumentMessages() {
	}

	/** A parsed client message: the type, the chapter and the fields by name; the values are checked per type. */
	record In(String type, UUID chapter, JsonNode body) {

		long number(String field) {
			return this.body.get(field).asLong();
		}

		String string(String field) {
			JsonNode node = this.body.get(field);
			return (node == null || node.isNull()) ? null : node.asString();
		}

		boolean has(String field) {
			JsonNode node = this.body.get(field);
			return node != null && !node.isNull();
		}

		/** The decoded bytes of a Base64 field. */
		byte[] bytes(String field) {
			return Base64.getDecoder().decode(this.body.get(field).asString());
		}

	}

	static int bytes(String payload) {
		return payload.getBytes(StandardCharsets.UTF_8).length;
	}

	/** The message, or empty if it is malformed, of an unknown type, or has a field of the wrong kind. */
	static Optional<In> parse(String payload) {
		JsonNode root;
		try {
			root = MAPPER.readTree(payload);
		}
		catch (JacksonException ex) {
			return Optional.empty();
		}
		if (root == null || !root.isObject() || !root.path("type").isString()) {
			return Optional.empty();
		}
		String type = root.path("type").asString();
		if (!TYPES.contains(type)) {
			return Optional.empty();
		}
		UUID chapter = uuid(root.get("chapter"));
		if (chapter == null) {
			return Optional.empty();
		}
		boolean valid = switch (type) {
			case "enter" -> bool(root, "write") && integer(root, "schema", 1, 1_000_000)
					&& (!has(root, "epoch") || uuid(root.get("epoch")) != null)
					&& (!has(root, "seq") || integer(root, "seq", 0, Long.MAX_VALUE));
			case "leave" -> true;
			case "update" -> uuid(root.get("epoch")) != null && integer(root, "client", 0, 4_294_967_295L)
					&& integer(root, "counter", 1, Long.MAX_VALUE) && base64(root, "data", MAX_FRAME_BYTES);
			case "seed" -> integer(root, "version", 1, Long.MAX_VALUE) && integer(root, "client", 0, 4_294_967_295L)
					&& integer(root, "counter", 1, Long.MAX_VALUE) && base64(root, "data", MAX_FRAME_BYTES);
			case "merge" -> uuid(root.get("epoch")) != null && integer(root, "version", 1, Long.MAX_VALUE)
					&& integer(root, "client", 0, 4_294_967_295L) && integer(root, "counter", 1, Long.MAX_VALUE)
					&& base64(root, "data", MAX_FRAME_BYTES);
			case "text" -> uuid(root.get("epoch")) != null && integer(root, "seq", 0, Long.MAX_VALUE)
					&& root.path("content").isString();
			case "snapshot" -> uuid(root.get("epoch")) != null && integer(root, "seq", 0, Long.MAX_VALUE)
					&& base64(root, "data", (int) MAX_STATE_BYTES);
			case "rename" -> root.path("title").isString() && (!has(root, "alias") || root.path("alias").isString());
			case "cursor" -> base64(root, "anchor", MAX_POSITION_BYTES) && base64(root, "head", MAX_POSITION_BYTES);
			case "pointer" -> integer(root, "block", 0, 100_000) && fraction(root, "x") && fraction(root, "y")
					&& (!has(root, "position") || base64(root, "position", MAX_POSITION_BYTES));
			default -> false;
		};
		return valid ? Optional.of(new In(type, chapter, root)) : Optional.empty();
	}

	private static boolean has(JsonNode root, String field) {
		JsonNode node = root.get(field);
		return node != null && !node.isNull();
	}

	private static UUID uuid(JsonNode node) {
		if (node == null || !node.isString()) {
			return null;
		}
		try {
			return UUID.fromString(node.asString());
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private static boolean bool(JsonNode root, String field) {
		return root.path(field).isBoolean();
	}

	private static boolean integer(JsonNode root, String field, long min, long max) {
		JsonNode node = root.get(field);
		return node != null && node.isIntegralNumber() && node.canConvertToLong() && node.asLong() >= min
				&& node.asLong() <= max;
	}

	private static boolean fraction(JsonNode root, String field) {
		JsonNode node = root.get(field);
		return node != null && (node.isNull() || (node.isNumber() && node.asDouble() >= 0 && node.asDouble() <= 1));
	}

	private static boolean base64(JsonNode root, String field, int maxBytes) {
		JsonNode node = root.get(field);
		if (node == null || !node.isString()) {
			return false;
		}
		String text = node.asString();
		// a decoded size over the limit is refused before decoding
		if (text.length() > (maxBytes / 3 + 1) * 4L) {
			return false;
		}
		try {
			return Base64.getDecoder().decode(text).length <= maxBytes;
		}
		catch (IllegalArgumentException ex) {
			return false;
		}
	}

	// ------------------------------------------------------------------ server to client

	static ObjectNode node(String type) {
		ObjectNode node = MAPPER.createObjectNode();
		node.put("type", type);
		return node;
	}

	static String text(ObjectNode node) {
		return MAPPER.writeValueAsString(node);
	}

	static String b64(byte[] bytes) {
		return Base64.getEncoder().encodeToString(bytes);
	}

	static ObjectNode participant(Participant participant, boolean writer, UUID chapter) {
		ObjectNode node = MAPPER.createObjectNode();
		node.put("participantId", participant.participantId().toString());
		if (participant.personId() == null) {
			node.putNull("personId");
		}
		else {
			node.put("personId", participant.personId());
		}
		node.put("displayName", participant.displayName());
		node.put("colour", participant.colour());
		node.put("writer", writer);
		if (chapter == null) {
			node.putNull("chapter");
		}
		else {
			node.put("chapter", chapter.toString());
		}
		return node;
	}

	static String welcome(UUID self, List<ObjectNode> others) {
		ObjectNode node = node("welcome");
		node.put("participantId", self.toString());
		ArrayNode array = node.putArray("participants");
		others.forEach(array::add);
		return text(node);
	}

	static String joined(ObjectNode participant) {
		ObjectNode node = node("joined");
		node.set("participant", participant);
		return text(node);
	}

	static String left(UUID participantId) {
		ObjectNode node = node("left");
		node.put("participant", participantId.toString());
		return text(node);
	}

	static String placed(UUID participantId, UUID chapter) {
		ObjectNode node = node("placed");
		node.put("participantId", participantId.toString());
		node.put("chapter", chapter.toString());
		return text(node);
	}

}
