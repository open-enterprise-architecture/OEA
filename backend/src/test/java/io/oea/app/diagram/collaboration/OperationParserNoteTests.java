package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parsing of the note operations, boundary by boundary (spec diagram/collaboration "Sticky notes as co-edited elements" and
 * "Limits of notes"; task 2.2 of us-165-diagram-notes-and-threads).
 */
class OperationParserNoteTests {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String ID = UUID.randomUUID().toString();

	private static OperationParser.Operation parse(String json) {
		return OperationParser.parse(JSON.readTree(json), 0);
	}

	private static String add(String extra) {
		return "{\"kind\":\"note.add\",\"target\":\"" + ID + "\",\"x\":1,\"y\":2,\"width\":100,\"height\":50" + extra + "}";
	}

	private static String set(String fields) {
		return "{\"kind\":\"note.set\",\"target\":\"" + ID + "\"" + fields + "}";
	}

	private static void accepted(String json) {
		assertThatCode(() -> parse(json)).doesNotThrowAnyException();
	}

	private static void rejected(String json) {
		assertThatThrownBy(() -> parse(json)).isInstanceOf(OperationParser.Rejection.class)
			.extracting(e -> ((OperationParser.Rejection) e).code())
			.isEqualTo("invalid");
	}

	private static String text(String body) {
		return ",\"text\":\"" + body + "\"";
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 2, 4000 })
	void textOfUpToFourThousandCodePointsIsAccepted(int length) {
		accepted(add(text("a".repeat(length))));
		accepted(set(text("a".repeat(length))));
	}

	@Test
	void textOfFourThousandEmojiIsAcceptedAndOneMoreRejected() {
		accepted(add(text("😀".repeat(4000))));
		rejected(add(text("😀".repeat(4001))));
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 4001 })
	void textOutsideOneToFourThousandIsRejected(int length) {
		rejected(add(text("a".repeat(length))));
		rejected(set(text("a".repeat(length))));
	}

	@Test
	void textOfWhiteSpaceOnlyOrWithoutTextOrNotAStringIsRejected() {
		rejected(add(text("   ")));
		rejected(add(text("\\n\\t ")));
		rejected(add(",\"text\":5"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "yellow", "blue", "green", "pink", "grey" })
	void eachOfTheFiveColoursIsAccepted(String colour) {
		accepted(add(text("x") + ",\"color\":\"" + colour + "\""));
		accepted(set(",\"color\":\"" + colour + "\""));
	}

	@ParameterizedTest
	@ValueSource(strings = { "orange", "", "Yellow", "1" })
	void anotherColourIsRejected(String colour) {
		rejected(add(text("x") + ",\"color\":\"" + colour + "\""));
		rejected(set(",\"color\":\"" + colour + "\""));
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false" })
	void hiddenInExportAcceptsBooleans(String value) {
		accepted(set(",\"hiddenInExport\":" + value));
	}

	@ParameterizedTest
	@ValueSource(strings = { "\"true\"", "1", "null" })
	void hiddenInExportRejectsOtherTypes(String value) {
		rejected(set(",\"hiddenInExport\":" + value));
	}

	@ParameterizedTest
	@CsvSource({ "0,true", "100000,true", "-1,false", "100001,false" })
	void zIsBetweenZeroAndOneHundredThousand(String z, boolean valid) {
		String json = set(",\"z\":" + z);
		if (valid) {
			accepted(json);
		}
		else {
			rejected(json);
		}
	}

	@ParameterizedTest
	@CsvSource({ "100000,true", "100000.01,false", "-100000,true", "-100000.01,false", "0.01,true" })
	void positionBoundaries(String value, boolean valid) {
		String json = set(",\"x\":" + value);
		String y = set(",\"y\":" + value);
		if (valid) {
			accepted(json);
			accepted(y);
		}
		else {
			rejected(json);
			rejected(y);
		}
	}

	@ParameterizedTest
	@CsvSource({ "1,true", "0.99,false", "10000,true", "10000.01,false", "0,false", "-5,false" })
	void sizeBoundaries(String value, boolean valid) {
		String json = set(",\"width\":" + value);
		String height = set(",\"height\":" + value);
		if (valid) {
			accepted(json);
			accepted(height);
		}
		else {
			rejected(json);
			rejected(height);
		}
	}

	@Test
	void noteAddNeedsTextPositionAndSize() {
		accepted(add(text("x")));
		rejected(add("").replace("\"x\":1,", ""));
		rejected("{\"kind\":\"note.add\",\"target\":\"" + ID + "\",\"x\":1,\"y\":2,\"width\":100,\"height\":50}");
		rejected("{\"kind\":\"note.add\",\"target\":\"not-a-uuid\",\"x\":1,\"y\":2,\"width\":100,\"height\":50,\"text\":\"a\"}");
	}

	@Test
	void noteSetNeedsAnAttributeAndKnowsOnlyItsFields() {
		accepted(set(",\"x\":5"));
		rejected(set(""));
		rejected(set(",\"author\":\"x\""));
		rejected(set(",\"linkedShapeIds\":[]"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "note.link", "note.unlink" })
	void linkAndUnlinkNeedAShapeId(String kind) {
		accepted("{\"kind\":\"" + kind + "\",\"target\":\"" + ID + "\",\"shapeId\":\"" + UUID.randomUUID() + "\"}");
		rejected("{\"kind\":\"" + kind + "\",\"target\":\"" + ID + "\"}");
		rejected("{\"kind\":\"" + kind + "\",\"target\":\"" + ID + "\",\"shapeId\":\"nope\"}");
	}

	@Test
	void removeNeedsAUuidTargetAndNoteKindsAreLayoutKinds() {
		accepted("{\"kind\":\"note.remove\",\"target\":\"" + ID + "\"}");
		rejected("{\"kind\":\"note.remove\",\"target\":\"7\"}");
		assertThat(parse("{\"kind\":\"note.remove\",\"target\":\"" + ID + "\"}").kind()).startsWith("note.");
		rejected("{\"kind\":\"note.bogus\",\"target\":\"" + ID + "\"}");
	}

}
