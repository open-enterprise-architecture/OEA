package io.oea.app.continuum;

import io.oea.app.shared.ContinuumPackageReader;
import io.oea.app.shared.ContinuumPackageRejectedException;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.shared.ContinuumPackageReader.Format;
import io.oea.app.shared.ContinuumPackageReader.Parsed;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec continuum/content-packages: reading of JSON and YAML, structure limits (design D2 of us-112). */
class ContinuumPackageReaderTests {

	private final ContinuumPackageReader reader = new ContinuumPackageReader(10 * 1024 * 1024);

	private Parsed json(String text) {
		try {
			return this.reader.read(text.getBytes(StandardCharsets.UTF_8), Format.JSON);
		}
		catch (ContinuumPackageRejectedException ex) {
			return new Parsed(null, ex.getErrors());
		}
	}

	private Parsed yaml(String text) {
		try {
			return this.reader.read(text.getBytes(StandardCharsets.UTF_8), Format.YAML);
		}
		catch (ContinuumPackageRejectedException ex) {
			return new Parsed(null, ex.getErrors());
		}
	}

	private static List<String> codes(Parsed parsed) {
		return parsed.errors().stream().map((error) -> error.code()).toList();
	}

	@Test
	void jsonAndYamlOfTheSamePackageReadAlike() {
		Parsed fromJson = json("{\"a\": {\"b\": [1, \"x\"]}}");
		Parsed fromYaml = yaml("a:\n  b:\n    - 1\n    - x\n");
		assertThat(fromJson.errors()).isEmpty();
		assertThat(fromYaml.errors()).isEmpty();
		assertThat(fromYaml.root().get("a").get("b").items()).hasSize(2);
		assertThat(fromJson.root().get("a").get("b").items().get(1).scalar())
			.isEqualTo(fromYaml.root().get("a").get("b").items().get(1).scalar());
	}

	@Test
	void syntaxErrorNamesLineAndColumn() {
		Parsed parsed = json("{\n  \"a\": [1,\n  }");
		assertThat(codes(parsed)).containsExactly("SYNTAX_ERROR");
		assertThat(parsed.errors().get(0).line()).isEqualTo(3);
		assertThat(parsed.errors().get(0).message()).contains("column");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			a: &x 1\\nb: 2                | YAML_ANCHOR
			a: &x 1\\nb: *x               | YAML_ANCHOR
			a: !!str 1                    | YAML_TAG
			a: &x {b: 1}\\nc:\\n  <<: *x  | YAML_ANCHOR
			a: 1\\na: 2                   | DUPLICATE_KEY
			""")
	void forbiddenYamlConstructs(String text, String code) {
		Parsed parsed = yaml(text.replace("\\n", "\n"));
		assertThat(codes(parsed)).contains(code);
		assertThat(parsed.errors().get(0).line()).isPositive();
	}

	@Test
	void duplicateKeyInJson() {
		assertThat(codes(json("{\"a\": 1,\n \"a\": 2}"))).containsExactly("DUPLICATE_KEY");
	}

	@ParameterizedTest
	@CsvSource({ "20,false", "21,true" })
	void nestingDepth(int depth, boolean rejected) {
		String text = "[".repeat(depth) + "]".repeat(depth);
		assertThat(codes(json(text)).contains("NESTING_TOO_DEEP")).isEqualTo(rejected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "a.json", "a.JSON", "a.yaml", "a.yml", "a.YML" })
	void supportedFileTypes(String name) {
		assertThat(ContinuumPackageReader.format(name)).isNotNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "a.txt", "a", "a.json.txt", "a.xml" })
	void unsupportedFileTypes(String name) {
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> ContinuumPackageReader.format(name))
			.isInstanceOf(ContinuumPackageRejectedException.class)
			.satisfies((ex) -> assertThat(((ContinuumPackageRejectedException) ex).getErrors().get(0).code())
				.isEqualTo("UNSUPPORTED_FILE_TYPE"));
	}

	@Test
	void largeYamlBelowTheLimitIsRead() {
		StringBuilder text = new StringBuilder("items:\n");
		while (text.length() < 3 * 1024 * 1024) {
			text.append("  - \"entry of the list with some text\"\n");
		}
		Parsed parsed = yaml(text.toString());
		assertThat(parsed.errors()).isEmpty();
	}

	@Test
	void yamlAboveTheCodePointLimitIsRejected() {
		ContinuumPackageReader small = new ContinuumPackageReader(1024);
		StringBuilder text = new StringBuilder("items:\n");
		while (text.length() <= 1025) {
			text.append("  - x\n");
		}
		assertThat(org.assertj.core.api.Assertions
			.catchThrowable(() -> small.read(text.toString().getBytes(StandardCharsets.UTF_8), Format.YAML)))
			.isInstanceOf(ContinuumPackageRejectedException.class);
		StringBuilder exact = new StringBuilder("a: ");
		while (exact.length() < 1024) {
			exact.append('x');
		}
		assertThat(small.read(exact.toString().getBytes(StandardCharsets.UTF_8), Format.YAML).errors()).isEmpty();
	}

}
