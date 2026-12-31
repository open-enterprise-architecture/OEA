package io.oea.app.audit;

import io.oea.core.audit.AuditLogStore;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Cursors to the next page of the audit log (design D2 of us-182-read-audit-log): the time and ID of
 * the last row of a page with the fingerprint of the filters and the page size, as base64url of a
 * compact JSON document. The values only position the next page and reach the database as
 * parameters, so no signature is needed.
 */
final class AuditCursors {

	/** The longest cursor the contract accepts. */
	static final int MAX_LENGTH = 2000;

	private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

	private AuditCursors() {
	}

	static String fingerprint(List<String> parts) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			for (String part : parts) {
				String text = (part != null) ? part : "";
				digest.update((text.length() + ":" + text + ";").getBytes(StandardCharsets.UTF_8));
			}
			return ENCODER.encodeToString(digest.digest());
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

	static String encode(String fingerprint, AuditLogStore.Position position) {
		ObjectNode json = JsonMapper.shared().createObjectNode();
		json.put("f", fingerprint);
		json.put("t", position.occurredAt().toString());
		json.put("i", position.id());
		return ENCODER.encodeToString(JsonMapper.shared().writeValueAsBytes(json));
	}

	/** The position of a cursor issued for the query with the fingerprint; empty for any other cursor. */
	static Optional<AuditLogStore.Position> decode(String cursor, String fingerprint) {
		if (cursor == null || cursor.length() > MAX_LENGTH) {
			return Optional.empty();
		}
		try {
			JsonNode json = JsonMapper.shared().readTree(Base64.getUrlDecoder().decode(cursor));
			if (json == null || !fingerprint.equals(json.path("f").asString(null)) || !json.path("t").isString()
					|| !json.path("i").isNumber()) {
				return Optional.empty();
			}
			return Optional.of(new AuditLogStore.Position(Instant.parse(json.path("t").asString()),
					json.path("i").asLong()));
		}
		catch (IllegalArgumentException | JacksonException | DateTimeParseException ex) {
			return Optional.empty();
		}
	}

}
