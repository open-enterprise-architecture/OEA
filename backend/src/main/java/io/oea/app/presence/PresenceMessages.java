package io.oea.app.presence;

import io.oea.app.shared.Participant;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON messages of the presence of an object (design D3 of us-168-presence-and-concurrent-editing):
 * strict parsing of what a participant sends and the text of what the server sends. Server messages are
 * built from validated values only, never from the client's text.
 */
final class PresenceMessages {

	/** Largest frame in bytes; a larger one closes the connection with 1009. */
	static final int MAX_FRAME_BYTES = 1_024;

	private static final Pattern FIELD = Pattern.compile(
			"name|description|value:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	private static final JsonMapper MAPPER = JsonMapper.builder()
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
		.build();

	private PresenceMessages() {
	}

	/** A valid {@code focus} message; {@code field} is null when the sender left the field. */
	record Focus(String field) {

		/** The property the field names, null for {@code name} and {@code description} and for none. */
		UUID propertyDefId() {
			return (this.field != null && this.field.startsWith("value:")) ? UUID.fromString(this.field.substring(6)) : null;
		}

	}

	/** The message, or empty if it is malformed, of an unknown type, with an unknown member or a field that is none of the three. */
	static Optional<Focus> parse(String payload) {
		JsonNode root;
		try {
			root = MAPPER.readTree(payload);
		}
		catch (JacksonException ex) {
			return Optional.empty();
		}
		if (root == null || !root.isObject() || !"focus".equals(root.path("type").isString() ? root.path("type").asString() : "")) {
			return Optional.empty();
		}
		Iterator<String> names = root.propertyNames().iterator();
		while (names.hasNext()) {
			String name = names.next();
			if (!"type".equals(name) && !"field".equals(name)) {
				return Optional.empty();
			}
		}
		JsonNode field = root.get("field");
		if (field == null) {
			return Optional.empty();
		}
		if (field.isNull()) {
			return Optional.of(new Focus(null));
		}
		if (!field.isString() || !FIELD.matcher(field.asString()).matches()) {
			return Optional.empty();
		}
		return Optional.of(new Focus(field.asString().toLowerCase(java.util.Locale.ROOT).startsWith("value:")
				? "value:" + field.asString().substring(6).toLowerCase(java.util.Locale.ROOT) : field.asString()));
	}

	static int bytes(String payload) {
		return payload.getBytes(StandardCharsets.UTF_8).length;
	}

	// Server to client

	/** A participant as the recipient may see it: {@code focus} is what the recipient was told, null for none. */
	static String participant(Participant participant, String focus) {
		return "{\"participantId\":\"" + participant.participantId() + "\",\"personId\":"
				+ ((participant.personId() == null) ? "null" : participant.personId()) + ",\"displayName\":"
				+ MAPPER.writeValueAsString(participant.displayName()) + ",\"colour\":" + participant.colour()
				+ ",\"focus\":" + ((focus == null) ? "null" : MAPPER.writeValueAsString(focus)) + "}";
	}

	static String welcome(String self, List<String> others) {
		return "{\"type\":\"welcome\",\"self\":" + self + ",\"participants\":[" + String.join(",", others) + "]}";
	}

	static String joined(String participant) {
		return "{\"type\":\"joined\",\"participant\":" + participant + "}";
	}

	static String left(UUID participantId) {
		return "{\"type\":\"left\",\"participantId\":\"" + participantId + "\"}";
	}

	static String focus(UUID participantId, String field) {
		return "{\"type\":\"focus\",\"participantId\":\"" + participantId + "\",\"field\":"
				+ ((field == null) ? "null" : MAPPER.writeValueAsString(field)) + "}";
	}

}
