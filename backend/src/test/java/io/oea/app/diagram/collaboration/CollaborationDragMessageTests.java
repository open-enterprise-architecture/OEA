package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Spec diagram/collaboration-session, requirement "Drag positions" (US-163, design D1 of us-163-live-shape-movement): the parsing of a
 * {@code drag} message with both sides of every limit.
 */
class CollaborationDragMessageTests {

	private static final String ID = "3f2c1c3e-0000-4000-8000-000000000001";

	private static String shape(String x, String y, String width, String height) {
		return "{\"id\":\"" + ID + "\",\"x\":" + x + ",\"y\":" + y + ",\"width\":" + width + ",\"height\":" + height + "}";
	}

	private static String drag(String... shapes) {
		return "{\"type\":\"drag\",\"shapes\":[" + String.join(",", shapes) + "]}";
	}

	private static String dragOf(int count) {
		List<String> shapes = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			shapes.add("{\"id\":\"" + UUID.randomUUID() + "\",\"x\":1,\"y\":2,\"width\":3,\"height\":4}");
		}
		return drag(shapes.toArray(String[]::new));
	}

	private static boolean valid(String payload) {
		return CollaborationMessages.parse(payload).isPresent();
	}

	@Test
	void aShapeIsReadWithItsValues() {
		var parsed = CollaborationMessages.parse(drag(shape("12.34", "-5", "100", "40.5")));
		assertThat(parsed).get().isInstanceOf(CollaborationMessages.Drag.class);
		var shapes = ((CollaborationMessages.Drag) parsed.get()).shapes();
		assertThat(shapes).hasSize(1);
		assertThat(shapes.getFirst().id()).hasToString(ID);
		assertThat(shapes.getFirst().x()).isEqualByComparingTo("12.34");
		assertThat(shapes.getFirst().y()).isEqualByComparingTo("-5");
		assertThat(shapes.getFirst().width()).isEqualByComparingTo("100");
		assertThat(shapes.getFirst().height()).isEqualByComparingTo(new BigDecimal("40.5"));
	}

	@Test
	void anEmptyListIsTheEndOfTheDrag() {
		var parsed = CollaborationMessages.parse("{\"type\":\"drag\",\"shapes\":[]}");
		assertThat(parsed).get().isInstanceOf(CollaborationMessages.Drag.class);
		assertThat(((CollaborationMessages.Drag) parsed.get()).end()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 99, 100 })
	void upTo100ShapesAreValid(int count) {
		assertThat(valid(dragOf(count))).isTrue();
	}

	@Test
	void aListOf101ShapesIsInvalid() {
		assertThat(valid(dragOf(101))).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"type\":\"drag\"}", "{\"type\":\"drag\",\"shapes\":null}", "{\"type\":\"drag\",\"shapes\":{}}",
			"{\"type\":\"drag\",\"shapes\":\"x\"}", "{\"type\":\"drag\",\"shapes\":[1]}", "{\"type\":\"drag\",\"shapes\":[[]]}" })
	void aMissingOrMalformedShapesListIsInvalid(String payload) {
		assertThat(valid(payload)).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "-100000", "100000", "0", "12.34", "12.340", "1e2", "-0.01" })
	void coordinatesWithinTheLimitsAreValid(String value) {
		assertThat(valid(drag(shape(value, "0", "1", "1")))).as("x " + value).isTrue();
		assertThat(valid(drag(shape("0", value, "1", "1")))).as("y " + value).isTrue();
	}

	@ParameterizedTest
	@CsvSource({ "-100000.01", "100000.01", "12.345", "1e6", "\"1\"", "null" })
	void coordinatesBeyondTheLimitsAreInvalid(String value) {
		assertThat(valid(drag(shape(value, "0", "1", "1")))).as("x " + value).isFalse();
		assertThat(valid(drag(shape("0", value, "1", "1")))).as("y " + value).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "1", "10000", "12.34", "9999.99", "1.01" })
	void sizesWithinTheLimitsAreValid(String value) {
		assertThat(valid(drag(shape("0", "0", value, "1")))).as("width " + value).isTrue();
		assertThat(valid(drag(shape("0", "0", "1", value)))).as("height " + value).isTrue();
	}

	@ParameterizedTest
	@CsvSource({ "0.99", "10000.01", "0", "-1", "12.345", "\"5\"", "null" })
	void sizesBeyondTheLimitsAreInvalid(String value) {
		assertThat(valid(drag(shape("0", "0", value, "1")))).as("width " + value).isFalse();
		assertThat(valid(drag(shape("0", "0", "1", value)))).as("height " + value).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"id\":\"not-a-uuid\",\"x\":1,\"y\":2,\"width\":3,\"height\":4}",
			"{\"id\":7,\"x\":1,\"y\":2,\"width\":3,\"height\":4}", "{\"x\":1,\"y\":2,\"width\":3,\"height\":4}",
			"{\"id\":\"3f2c1c3e-0000-4000-8000-000000000001\",\"y\":2,\"width\":3,\"height\":4}",
			"{\"id\":\"3f2c1c3e-0000-4000-8000-000000000001\",\"x\":1,\"width\":3,\"height\":4}",
			"{\"id\":\"3f2c1c3e-0000-4000-8000-000000000001\",\"x\":1,\"y\":2,\"height\":4}",
			"{\"id\":\"3f2c1c3e-0000-4000-8000-000000000001\",\"x\":1,\"y\":2,\"width\":3}" })
	void aNonUuidIdAndAMissingFieldAreInvalid(String shape) {
		assertThat(valid(drag(shape))).isFalse();
	}

	@Test
	void oneInvalidShapeInvalidatesTheMessage() {
		assertThat(valid(drag(shape("1", "2", "3", "4"), shape("100000.01", "2", "3", "4")))).isFalse();
	}

	@Test
	void theRelayIsBuiltFromTheValidatedValues() {
		UUID participant = UUID.randomUUID();
		var shapes = ((CollaborationMessages.Drag) CollaborationMessages.parse(drag(shape("1e2", "12.340", "3", "4"))).get())
			.shapes();
		assertThat(CollaborationMessages.drag(participant, shapes)).isEqualTo("{\"type\":\"drag\",\"participantId\":\""
				+ participant + "\",\"shapes\":[{\"id\":\"" + ID + "\",\"x\":100,\"y\":12.34,\"width\":3,\"height\":4}]}");
		assertThat(CollaborationMessages.drag(participant, List.of()))
			.isEqualTo("{\"type\":\"drag\",\"participantId\":\"" + participant + "\",\"shapes\":[]}");
	}

}
