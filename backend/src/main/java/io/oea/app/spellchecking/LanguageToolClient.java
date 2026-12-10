package io.oea.app.spellchecking;

import io.oea.infrastructure.outbound.OutboundFailure;
import io.oea.infrastructure.outbound.OutboundFailure.Reason;
import io.oea.infrastructure.outbound.OutboundHttp;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.apache.hc.core5.http.ContentType;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The client of a LanguageTool server (design D2 and D4 of us-082-spell-checking): posts the text as a form to
 * {@code /v2/check} through the outbound request controls and maps the answer to the narrow list of matches.
 * Neither the text nor the answer is logged.
 */
@Component
class LanguageToolClient {

	/** At most this many matches are kept. */
	static final int MAX_MATCHES = 200;

	/** At most this many suggestions of a match are kept. */
	static final int MAX_SUGGESTIONS = 5;

	/** A longer suggestion is dropped. */
	static final int MAX_SUGGESTION_LENGTH = 100;

	/** A longer message is cut with an ellipsis. */
	static final int MAX_MESSAGE_LENGTH = 500;

	private static final ContentType FORM = ContentType.create("application/x-www-form-urlencoded",
			StandardCharsets.UTF_8);

	private final OutboundHttp outbound;

	LanguageToolClient(OutboundHttp outbound) {
		this.outbound = outbound;
	}

	/** One match; offset and length are UTF-16 code units of the checked text. */
	record Match(int offset, int length, String category, String message, List<String> suggestions) {
	}

	/**
	 * Checks the text at the server.
	 * @throws OutboundFailure with the reason of a refusal, a failure or an answer that is no valid result
	 */
	List<Match> check(String serverUrl, List<String> allowedHosts, String text, String language) {
		String base = serverUrl.endsWith("/") ? serverUrl.substring(0, serverUrl.length() - 1) : serverUrl;
		String form = "text=" + URLEncoder.encode(text, StandardCharsets.UTF_8) + "&language="
				+ URLEncoder.encode(language, StandardCharsets.UTF_8) + "&level=default";
		byte[] answer = this.outbound.post(URI.create(base + "/v2/check"), FORM, form.getBytes(StandardCharsets.UTF_8),
				allowedHosts, "application/json");
		return matches(answer, text.length());
	}

	/** Maps the answer of the server; {@code textLength} bounds the matches. */
	static List<Match> matches(byte[] answer, int textLength) {
		JsonNode root;
		try {
			root = JsonMapper.shared().readTree(answer);
		}
		catch (JacksonException ex) {
			throw new OutboundFailure(Reason.INVALID_RESPONSE);
		}
		JsonNode array = (root != null) ? root.get("matches") : null;
		if (array == null || !array.isArray()) {
			throw new OutboundFailure(Reason.INVALID_RESPONSE);
		}
		List<Match> matches = new ArrayList<>();
		for (JsonNode node : array) {
			Match match = match(node, textLength);
			if (match != null) {
				matches.add(match);
			}
		}
		matches.sort(Comparator.comparingInt(Match::offset));
		return (matches.size() > MAX_MATCHES) ? List.copyOf(matches.subList(0, MAX_MATCHES)) : List.copyOf(matches);
	}

	private static Match match(JsonNode node, int textLength) {
		JsonNode offsetNode = node.get("offset");
		JsonNode lengthNode = node.get("length");
		if (offsetNode == null || lengthNode == null || !offsetNode.isIntegralNumber() || !lengthNode.isIntegralNumber()
				|| !offsetNode.canConvertToInt() || !lengthNode.canConvertToInt()) {
			return null;
		}
		int offset = offsetNode.asInt();
		int length = lengthNode.asInt();
		if (offset < 0 || length < 1 || (long) offset + length > textLength) {
			return null;
		}
		String message = node.path("message").isString() ? node.get("message").asString() : "";
		List<String> suggestions = new ArrayList<>();
		for (JsonNode replacement : node.path("replacements")) {
			JsonNode value = replacement.get("value");
			if (value != null && value.isString() && value.asString().length() <= MAX_SUGGESTION_LENGTH
					&& suggestions.size() < MAX_SUGGESTIONS) {
				suggestions.add(value.asString());
			}
		}
		return new Match(offset, length, category(node.path("rule").path("issueType").asString("")), cut(message),
				List.copyOf(suggestions));
	}

	/** {@code misspelling} is spelling; the typographic issue types are style; everything else is grammar. */
	static String category(String issueType) {
		return switch (issueType.toLowerCase(Locale.ROOT)) {
			case "misspelling" -> "spelling";
			case "style", "locale-violation", "typographical", "register", "whitespace" -> "style";
			default -> "grammar";
		};
	}

	private static String cut(String message) {
		if (message.length() <= MAX_MESSAGE_LENGTH) {
			return message;
		}
		int end = MAX_MESSAGE_LENGTH - 1;
		if (Character.isHighSurrogate(message.charAt(end - 1))) {
			end--;
		}
		return message.substring(0, end) + "…";
	}

}
