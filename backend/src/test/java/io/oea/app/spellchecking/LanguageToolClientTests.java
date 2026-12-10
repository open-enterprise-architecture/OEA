package io.oea.app.spellchecking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.app.spellchecking.LanguageToolClient.Match;
import io.oea.infrastructure.outbound.OutboundFailure;
import io.oea.infrastructure.outbound.OutboundFailure.Reason;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The mapping of the answer of a LanguageTool server (design D2 of us-082-spell-checking): the categories, the
 * limits of matches, suggestions and message, the matches outside the text and the invalid answers.
 */
class LanguageToolClientTests {

	/** issue type, category */
	@ParameterizedTest
	@CsvSource({ "misspelling, spelling", "style, style", "locale-violation, style", "typographical, style",
			"register, style", "whitespace, style", "grammar, grammar", "uncategorized, grammar",
			"non-conformance, grammar", "inconsistency, grammar", "duplication, grammar", "length, grammar",
			"other, grammar", "'', grammar" })
	void theIssueTypesMapToThreeCategories(String issueType, String category) {
		List<Match> matches = map(
				"{\"matches\":[{\"offset\":0,\"length\":3,\"message\":\"m\",\"replacements\":[],\"rule\":{\"issueType\":\""
						+ issueType + "\"}}]}",
				10);
		assertThat(matches).singleElement().satisfies((match) -> assertThat(match.category()).isEqualTo(category));
	}

	@Test
	void aMatchWithoutARuleIsGrammar() {
		assertThat(map("{\"matches\":[{\"offset\":0,\"length\":3,\"message\":\"m\"}]}", 10))
			.singleElement()
			.satisfies((match) -> assertThat(match.category()).isEqualTo("grammar"));
	}

	/** offset, length, text length, kept */
	@ParameterizedTest
	@CsvSource({ "0, 1, 10, true", "9, 1, 10, true", "0, 10, 10, true", "5, 5, 10, true", "9, 2, 10, false",
			"0, 11, 10, false", "10, 1, 10, false", "0, 0, 10, false", "-1, 2, 10, false", "3, -1, 10, false",
			"2147483647, 1, 10, false" })
	void aMatchOutsideTheTextOrWithoutLengthIsDropped(long offset, long length, int textLength, boolean kept) {
		List<Match> matches = map("{\"matches\":[{\"offset\":" + offset + ",\"length\":" + length
				+ ",\"message\":\"m\",\"replacements\":[],\"rule\":{\"issueType\":\"misspelling\"}}]}", textLength);
		assertThat(matches).hasSize(kept ? 1 : 0);
	}

	@Test
	void aMatchWithoutNumericOffsetOrLengthIsDropped() {
		assertThat(map("""
				{"matches":[{"offset":"1","length":2,"message":"m"},{"length":2,"message":"m"},
				{"offset":1,"length":2.5,"message":"m"},{"offset":1,"message":"m"}]}""", 10)).isEmpty();
	}

	/** matches of the server, kept */
	@ParameterizedTest
	@CsvSource({ "0, 0", "1, 1", "199, 199", "200, 200", "201, 200", "500, 200" })
	void atMost200MatchesAreKeptTheFirstByOffset(int count, int kept) {
		// in descending order of offset, so the sort decides which are kept
		String matches = IntStream.range(0, count)
			.map((i) -> count - 1 - i)
			.mapToObj((i) -> "{\"offset\":" + i + ",\"length\":1,\"message\":\"m\"}")
			.collect(Collectors.joining(","));
		List<Match> result = map("{\"matches\":[" + matches + "]}", 1000);
		assertThat(result).hasSize(kept);
		assertThat(result.stream().map(Match::offset).toList()).isSorted();
		if (count > 200) {
			assertThat(result.get(199).offset()).isEqualTo(199);
		}
	}

	/** suggestions of the server, kept */
	@ParameterizedTest
	@CsvSource({ "0, 0", "1, 1", "5, 5", "6, 5", "10, 5" })
	void atMostFiveSuggestionsAreKept(int count, int kept) {
		String replacements = IntStream.range(0, count)
			.mapToObj((i) -> "{\"value\":\"s" + i + "\"}")
			.collect(Collectors.joining(","));
		List<Match> result = map("{\"matches\":[{\"offset\":0,\"length\":1,\"message\":\"m\",\"replacements\":["
				+ replacements + "]}]}", 10);
		assertThat(result.get(0).suggestions()).hasSize(kept);
		if (count > 5) {
			assertThat(result.get(0).suggestions()).containsExactly("s0", "s1", "s2", "s3", "s4");
		}
	}

	/** length of the suggestion, kept */
	@ParameterizedTest
	@CsvSource({ "0, true", "1, true", "99, true", "100, true", "101, false", "300, false" })
	void aSuggestionOf100CharactersIsKeptAndOneOf101Dropped(int length, boolean kept) {
		List<Match> result = map("{\"matches\":[{\"offset\":0,\"length\":1,\"message\":\"m\",\"replacements\":"
				+ "[{\"value\":\"" + "a".repeat(length) + "\"},{\"value\":\"ok\"}]}]}", 10);
		assertThat(result.get(0).suggestions()).hasSize(kept ? 2 : 1).contains("ok");
	}

	@Test
	void aLongSuggestionDoesNotTakeThePlaceOfAShortOne() {
		String replacements = "{\"value\":\"" + "a".repeat(101) + "\"}," + IntStream.range(0, 5)
			.mapToObj((i) -> "{\"value\":\"s" + i + "\"}")
			.collect(Collectors.joining(","));
		List<Match> result = map("{\"matches\":[{\"offset\":0,\"length\":1,\"message\":\"m\",\"replacements\":["
				+ replacements + "]}]}", 10);
		assertThat(result.get(0).suggestions()).containsExactly("s0", "s1", "s2", "s3", "s4");
	}

	/** length of the message, length of the result */
	@ParameterizedTest
	@CsvSource({ "0, 0", "1, 1", "499, 499", "500, 500", "501, 500", "2000, 500" })
	void aMessageOf500CharactersIsKeptAndALongerOneCutTo500WithAnEllipsis(int length, int expected) {
		List<Match> result = map("{\"matches\":[{\"offset\":0,\"length\":1,\"message\":\"" + "a".repeat(length)
				+ "\"}]}", 10);
		String message = result.get(0).message();
		assertThat(message).hasSize(expected);
		assertThat(message.endsWith("…")).isEqualTo(length > 500);
	}

	@Test
	void aCutNeverSplitsASurrogatePair() {
		// the character at the cut position 499 is the second half of a pair
		String message = "a".repeat(498) + "😀" + "bbb";
		List<Match> result = map("{\"matches\":[{\"offset\":0,\"length\":1,\"message\":\"" + message + "\"}]}", 10);
		assertThat(result.get(0).message()).isEqualTo("a".repeat(498) + "…");
	}

	@Test
	void theOffsetsAreUtf16CodeUnitsWithUmlautsAndAnEmoji() {
		// "Ä 😀 Fehlr": Ä is one code unit, the emoji two; "Fehlr" starts at 5 in UTF-16 (and at 4 in code points)
		String text = "Ä 😀 Fehlr";
		assertThat(text.indexOf("Fehlr")).isEqualTo(5);
		List<Match> result = map("{\"matches\":[{\"offset\":5,\"length\":5,\"message\":\"m\","
				+ "\"replacements\":[{\"value\":\"Fehler\"}],\"rule\":{\"issueType\":\"misspelling\"}}]}",
				text.length());
		assertThat(result).singleElement().satisfies((match) -> {
			assertThat(text.substring(match.offset(), match.offset() + match.length())).isEqualTo("Fehlr");
			assertThat(match.suggestions()).containsExactly("Fehler");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "not json", "{", "[]", "null", "{\"software\":{}}", "{\"matches\":null}",
			"{\"matches\":{}}", "{\"matches\":\"x\"}" })
	void anAnswerWithoutAMatchesArrayIsInvalid(String body) {
		assertThatExceptionOfType(OutboundFailure.class)
			.isThrownBy(() -> LanguageToolClient.matches(body.getBytes(StandardCharsets.UTF_8), 10))
			.satisfies((ex) -> assertThat(ex.reason()).isEqualTo(Reason.INVALID_RESPONSE));
	}

	@Test
	void anEmptyMatchesArrayIsValid() {
		assertThat(map("{\"matches\":[]}", 10)).isEmpty();
	}

	private static List<Match> map(String json, int textLength) {
		return LanguageToolClient.matches(json.getBytes(StandardCharsets.UTF_8), textLength);
	}

}
