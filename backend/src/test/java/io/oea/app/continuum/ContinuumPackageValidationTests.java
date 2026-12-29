package io.oea.app.continuum;

import io.oea.app.shared.ContinuumPackageReader;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.shared.ContinuumPackageReader.Format;
import io.oea.app.shared.ContinuumPackageReader.Parsed;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Spec continuum/content-packages: stage A schema and consistency, limits on both sides (design D1 of us-112). */
class ContinuumPackageValidationTests {

	private static final String ID_A = "00000000-0000-4000-8000-00000000000a";

	private static final String ID_B = "00000000-0000-4000-8000-00000000000b";

	private record Result(ContinuumContentParser.Errors errors, ContinuumContent.Content content) {

		List<String> codes() {
			return this.errors.list().stream().map((error) -> error.code()).toList();
		}

		List<String> fields() {
			return this.errors.list().stream().map((error) -> error.field()).toList();
		}

	}

	private static String element(String id, String part, String name) {
		return "{\"id\": \"" + id + "\", \"part\": \"" + part + "\", \"name\": \"" + name + "\"}";
	}

	private static String pkg(String id, String version, String name, String publisher, String elements,
			String connections) {
		return "{\"formatVersion\": \"1\", \"kind\": \"continuum-content\", \"packageId\": \"" + id
				+ "\", \"packageVersion\": \"" + version + "\", \"name\": \"" + name + "\", \"publisher\": \""
				+ publisher + "\", \"elements\": [" + elements + "], \"connections\": [" + connections + "]}";
	}

	private static String valid(String elements, String connections) {
		return pkg("mini", "1.0.0", "Mini", "OEA", elements, connections);
	}

	private static Result check(String text) {
		Parsed parsed = new ContinuumPackageReader(10_000_000).read(text.getBytes(StandardCharsets.UTF_8),
				Format.JSON);
		ContinuumContentParser.Errors errors = new ContinuumContentParser.Errors(parsed);
		ContinuumContent.Content content = ContinuumContentParser.parse(parsed, errors);
		return new Result(errors, content);
	}

	private static String uuid(int n) {
		return new UUID(0x1000L, n).toString();
	}

	private static String abbs(int count) {
		return IntStream.range(0, count)
			.mapToObj((n) -> element(uuid(n), "abb", "ABB " + n))
			.collect(Collectors.joining(","));
	}

	@Test
	void validPackage() {
		Result result = check(valid(element(ID_A, "abb", "A"), ""));
		assertThat(result.errors().list()).isEmpty();
		assertThat(result.content()).isNotNull();
	}

	@ParameterizedTest
	@CsvSource({ "5000,0", "5001,1" })
	void elementCount(int count, int errors) {
		assertThat(check(valid(abbs(count), "")).errors().list()).hasSize(errors);
	}

	@ParameterizedTest
	@CsvSource({ "20000,0", "20001,1" })
	void connectionCount(int count, int errors) {
		String connections = IntStream.range(0, count)
			.mapToObj((n) -> "{\"id\": \"" + uuid(100000 + n) + "\", \"part\": \"relatedTo\", \"sourceId\": \"" + ID_A
					+ "\", \"targetId\": \"" + ID_B + "\"}")
			.collect(Collectors.joining(","));
		Result result = check(valid(element(ID_A, "abb", "A") + "," + element(ID_B, "abb", "B"), connections));
		assertThat(result.errors().list().stream().filter((e) -> e.field().equals("/connections")).count())
			.isEqualTo(errors);
	}

	@ParameterizedTest
	@CsvSource({ "255,true", "256,false" })
	void elementNameLength(int length, boolean accepted) {
		assertThat(check(valid(element(ID_A, "abb", "x".repeat(length)), "")).errors().isEmpty()).isEqualTo(accepted);
	}

	@Test
	void emptyElementName() {
		assertThat(check(valid(element(ID_A, "abb", ""), "")).errors().isEmpty()).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "2000,true", "2001,false" })
	void elementDescriptionLength(int length, boolean accepted) {
		String element = "{\"id\": \"" + ID_A + "\", \"part\": \"abb\", \"name\": \"A\", \"description\": \""
				+ "d".repeat(length) + "\"}";
		assertThat(check(valid(element, "")).errors().isEmpty()).isEqualTo(accepted);
	}

	@ParameterizedTest
	@CsvSource({ "200,true", "201,false" })
	void packageNameLength(int length, boolean accepted) {
		assertThat(check(pkg("mini", "1.0.0", "n".repeat(length), "OEA", element(ID_A, "abb", "A"), ""))
			.errors()
			.isEmpty()).isEqualTo(accepted);
	}

	@ParameterizedTest
	@CsvSource({ "200,true", "201,false" })
	void publisherLength(int length, boolean accepted) {
		assertThat(check(pkg("mini", "1.0.0", "Mini", "p".repeat(length), element(ID_A, "abb", "A"), ""))
			.errors()
			.isEmpty()).isEqualTo(accepted);
	}

	@ParameterizedTest
	@CsvSource({ "ab,true", "a,false", "a-,true", "-a,false", "A1,false", "a_b,false" })
	void packageIdLowerBoundAndCharacters(String id, boolean accepted) {
		assertThat(check(pkg(id, "1.0.0", "Mini", "OEA", element(ID_A, "abb", "A"), "")).errors().isEmpty())
			.isEqualTo(accepted);
	}

	@ParameterizedTest
	@CsvSource({ "63,true", "64,false" })
	void packageIdUpperBound(int length, boolean accepted) {
		assertThat(check(pkg("a".repeat(length), "1.0.0", "Mini", "OEA", element(ID_A, "abb", "A"), "")).errors()
			.isEmpty()).isEqualTo(accepted);
	}

	@ParameterizedTest
	@CsvSource({ "32,true", "33,false" })
	void versionLength(int length, boolean accepted) {
		assertThat(check(pkg("mini", "1".repeat(length), "Mini", "OEA", element(ID_A, "abb", "A"), "")).errors()
			.isEmpty()).isEqualTo(accepted);
	}

	@Test
	void emptyVersion() {
		assertThat(check(pkg("mini", "", "Mini", "OEA", element(ID_A, "abb", "A"), "")).errors().isEmpty()).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "100,true", "101,false" })
	void valueCount(int count, boolean accepted) {
		String values = IntStream.range(0, count)
			.mapToObj((n) -> "\"k" + n + "\": \"v\"")
			.collect(Collectors.joining(","));
		String element = "{\"id\": \"" + ID_A + "\", \"part\": \"abb\", \"name\": \"A\", \"values\": {" + values + "}}";
		assertThat(check(valid(element, "")).errors().isEmpty()).isEqualTo(accepted);
	}

	@ParameterizedTest
	@CsvSource({ "2000,true", "2001,false" })
	void sourceLength(int length, boolean accepted) {
		String text = valid(element(ID_A, "abb", "A"), "").replace("\"elements\"",
				"\"source\": \"" + "s".repeat(length) + "\", \"elements\"");
		assertThat(check(text).errors().isEmpty()).isEqualTo(accepted);
	}

	@Test
	void duplicateId() {
		Result result = check(valid(element(ID_A, "abb", "A") + "," + element(ID_A, "abb", "B"), ""));
		assertThat(result.codes()).isNotEmpty();
	}

	@Test
	void unknownReferences() {
		String parent = "{\"id\": \"" + ID_A + "\", \"part\": \"trmCategory\", \"name\": \"A\", \"parentId\": \"" + ID_B
				+ "\"}";
		assertThat(check(valid(parent, "")).fields()).contains("/elements/0/parentId");
		String connection = "{\"id\": \"" + uuid(9) + "\", \"part\": \"relatedTo\", \"sourceId\": \"" + ID_A
				+ "\", \"targetId\": \"" + ID_B + "\"}";
		assertThat(check(valid(element(ID_A, "abb", "A"), connection)).fields()).contains("/connections/0/targetId");
		String source = "{\"id\": \"" + uuid(9) + "\", \"part\": \"relatedTo\", \"sourceId\": \"" + ID_B
				+ "\", \"targetId\": \"" + ID_A + "\"}";
		assertThat(check(valid(element(ID_A, "abb", "A"), source)).fields()).contains("/connections/0/sourceId");
	}

	@Test
	void parentOnABuildingBlock() {
		String child = "{\"id\": \"" + ID_B + "\", \"part\": \"abb\", \"name\": \"B\", \"parentId\": \"" + ID_A + "\"}";
		assertThat(check(valid(element(ID_A, "abb", "A") + "," + child, "")).fields())
			.contains("/elements/1/parentId");
	}

	@Test
	void unknownPartAndMissingFields() {
		assertThat(check(valid(element(ID_A, "widget", "A"), "")).fields()).contains("/elements/0/part");
		assertThat(check(valid("{\"part\": \"abb\", \"name\": \"A\"}", "")).fields()).contains("/elements/0/id");
		assertThat(check(valid("{\"id\": \"not-a-uuid\", \"part\": \"abb\", \"name\": \"A\"}", "")).fields())
			.contains("/elements/0/id");
	}

	@Test
	void errorListIsCappedAtOneHundred() {
		String elements = IntStream.range(0, 150)
			.mapToObj((n) -> element(uuid(n), "widget", "W" + n))
			.collect(Collectors.joining(","));
		Result result = check(valid(elements, ""));
		assertThat(result.errors().list()).hasSize(100);
		assertThat(result.errors().truncated()).isTrue();
		Result exact = check(valid(IntStream.range(0, 100)
			.mapToObj((n) -> element(uuid(n), "widget", "W" + n))
			.collect(Collectors.joining(",")), ""));
		assertThat(exact.errors().list()).hasSize(100);
		assertThat(exact.errors().truncated()).isFalse();
	}

}
