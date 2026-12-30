package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/viewpoint-exchange, requirement "Safe reading of a viewpoint file", and task 2.2 of
 * us-079-viewpoint-exchange: the safe reader, the format and its version, the limits of the lists with both sides of
 * each boundary, the errors with line and field, and the hints between the two imports. The file is read by the
 * preview, which reads it as the import does; the size limit of the uploads is in {@code RequestSizeLimitTests}.
 */
class ViewpointFileReadingTests extends ViewpointFileBase {

	private ObjectNode file() {
		UUID element = type("Reading Zone " + unique(), false);
		UUID id = vp("Reading " + unique(), List.of(element), List.of());
		return tree(exportedVp(id, "json"));
	}

	private MvcTestResult preview(ObjectNode file) {
		return previewVp(json(file));
	}

	private static JsonNode problem(MvcTestResult result) {
		return JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
	}

	private void assertRejected(MvcTestResult result, String code) {
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(422);
		JsonNode problem = problem(result);
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:invalid-metamodel-file");
		assertThat(problem.path("errors")).anySatisfy((error) -> assertThat(error.path("code").asString()).isEqualTo(code));
	}

	// ── safe reading ──────────────────────────────────────────────────────────

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "YAML_TAG|format: !!java.lang.ProcessBuilder oea-viewpoint-export\n",
			"YAML_ANCHOR|format: &a oea-viewpoint-export\n", "YAML_ALIAS|format: *a\n",
			"YAML_MERGE_KEY|<<: {a: b}\n" })
	void unsafeYamlIsRejectedWithin2SecondsAndNothingIsStored(String code, String yaml) {
		int viewpoints = viewpointCount();
		String text = ("YAML_ALIAS".equals(code) ? "base: &a [1, 2]\n" : "") + yaml;

		MvcTestResult result = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2),
				() -> previewVp(text.getBytes(StandardCharsets.UTF_8)));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(422);
		assertThat(content(result)).contains("\"line\"");
		assertThat(viewpointCount()).isEqualTo(viewpoints);
	}

	@Test
	void nestedAliasesAreRejectedWithin2Seconds() {
		StringBuilder bomb = new StringBuilder("a: &a [x, x, x]\n");
		for (char c = 'b'; c < 'h'; c++) {
			char before = (char) (c - 1);
			bomb.append(c).append(": &").append(c).append(" [*").append(before).append(", *").append(before).append("]\n");
		}

		MvcTestResult result = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2),
				() -> previewVp(bomb.toString().getBytes(StandardCharsets.UTF_8)));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
	}

	@Test
	void aSyntaxErrorIsRejectedWithItsLine() {
		MvcTestResult result = previewVp("format: oea-viewpoint-export\nviewpoint: [unclosed\n".getBytes(StandardCharsets.UTF_8));

		assertRejected(result, "SYNTAX_ERROR");
		assertThat(problem(result).path("errors").get(0).path("line").asInt()).isPositive();
	}

	@Test
	void aFileThatIsNotAnObjectIsRejected() {
		MvcTestResult result = previewVp("- a\n- b\n".getBytes(StandardCharsets.UTF_8));

		assertRejected(result, "INVALID_VALUE");
	}

	// ── format and version ────────────────────────────────────────────────────

	@ParameterizedTest
	@CsvSource({ "1.0,200", "2.0,422", "0.9,422", "1,422" })
	void onlyTheFormatVersion1Point0IsRead(String version, int status) {
		ObjectNode file = file();
		file.put("formatVersion", version);

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 422) {
			assertRejected(result, "UNSUPPORTED_FORMAT_VERSION");
			assertThat(problem(result).path("errors").get(0).path("message").asString()).contains(version);
			assertThat(problem(result).path("errors").get(0).path("field").asString()).isEqualTo("/formatVersion");
		}
	}

	@Test
	void aFileWithoutAFormatVersionIsRejected() {
		ObjectNode file = file();
		file.remove("formatVersion");

		assertRejected(preview(file), "UNSUPPORTED_FORMAT_VERSION");
	}

	@Test
	void anUnknownFormatIsRejected() {
		ObjectNode file = file();
		file.put("format", "something-else");

		assertRejected(preview(file), "UNKNOWN_FILE");
	}

	@Test
	void aMetamodelExportIsRejectedWithTheHintToImportItOnTheTabImport() {
		MvcTestResult result = previewVp(exported("json", "organization"));

		assertRejected(result, "UNKNOWN_FILE");
		assertThat(problem(result).path("errors").get(0).path("message").asString()).contains("tab \"Import\"");
	}

	@Test
	void theMetamodelImportRejectsAViewpointFileAndNamesTheImportOfAViewpoint() {
		MvcTestResult result = preview(this.admin, "viewpoint.json", json(file()));

		assertRejected(result, "UNKNOWN_FILE");
		assertThat(problem(result).path("errors").get(0).path("message").asString()).contains("Import viewpoint");
		MvcTestResult imported = importFile("viewpoint.json", json(file()), "a".repeat(64), List.of("viewpoint"));
		assertThat(imported.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(imported)).contains("Import viewpoint");
	}

	// ── the limits of the lists ───────────────────────────────────────────────

	/** the most types in the list of the file: 1000 are read, 1001 are rejected */
	@ParameterizedTest
	@CsvSource({ "1000,200", "1001,422" })
	void aFileListsAtMost1000Types(int count, int status) {
		ObjectNode file = file();
		ArrayNode types = (ArrayNode) file.get("metatypes");
		while (types.size() < count) {
			types.addObject().put("id", UUID.randomUUID().toString()).put("name", "Unused " + types.size())
				.put("isConnection", false).put("scope", "organization");
		}

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(problem(result).path("errors").get(0).path("field").asString()).isEqualTo("/metatypes");
		}
	}

	/** at most 500 element type IDs and at most 500 connection type IDs */
	@ParameterizedTest
	@CsvSource({ "metatypeIds,500,200", "metatypeIds,501,422", "connectionTypeIds,500,200", "connectionTypeIds,501,422" })
	void aViewpointAllowsAtMost500TypesPerKind(String list, int count, int status) {
		ObjectNode file = file();
		ArrayNode ids = (ArrayNode) file.path("viewpoint").get(list);
		while (ids.size() < count) {
			ids.add(UUID.randomUUID().toString());
		}

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(problem(result).path("errors").get(0).path("field").asString()).isEqualTo("/viewpoint/" + list);
		}
	}

	/** at most 1000 mappings and at most 1000 sizes */
	@ParameterizedTest
	@CsvSource({ "mappings,1000,200", "mappings,1001,422", "sizes,1000,200", "sizes,1001,422" })
	void aViewpointHasAtMost1000MappingsAndSizes(String list, int count, int status) {
		ObjectNode file = file();
		ArrayNode lines = (ArrayNode) file.path("viewpoint").get(list);
		while (lines.size() < count) {
			ObjectNode line = lines.addObject().put("metatypeId", UUID.randomUUID().toString());
			if (list.equals("mappings")) {
				line.put("notationElement", "generic:Box");
			}
		}

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(problem(result).path("errors").get(0).path("field").asString()).isEqualTo("/viewpoint/" + list);
		}
	}

	/** at most 100 errors are listed: 100 are all of them, 101 are cut */
	@ParameterizedTest
	@CsvSource({ "100,100,false", "101,100,true" })
	void atMost100ErrorsAreListedWithTheirLine(int violations, int listed, boolean truncated) {
		ObjectNode file = file();
		ArrayNode mappings = (ArrayNode) file.path("viewpoint").get("mappings");
		for (int i = 0; i < violations; i++) {
			mappings.addObject().put("metatypeId", UUID.randomUUID().toString());
		}

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		JsonNode errors = problem(result);
		assertThat(errors.path("errors")).hasSize(listed);
		assertThat(errors.path("truncated").asBoolean()).isEqualTo(truncated);
		assertThat(errors.path("errors").get(0).path("field").asString()).startsWith("/viewpoint/mappings/");
	}

	@Test
	void theErrorsOfAYamlFileNameTheLineOfTheValue() {
		UUID id = vp("Lines " + unique(), List.of(type("Line Zone " + unique(), false)), List.of());
		String yaml = new String(exportedVp(id, "yaml"), StandardCharsets.UTF_8).replace("notation: \"generic\"",
				"notation: \"visio\"");

		MvcTestResult result = previewVp(yaml.getBytes(StandardCharsets.UTF_8));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		JsonNode error = problem(result).path("errors").get(0);
		assertThat(error.path("field").asString()).contains("notation");
		int line = error.path("line").asInt();
		assertThat(yaml.lines().skip(line - 1).findFirst().orElse("")).contains("visio");
	}

	// ── the types of the file ─────────────────────────────────────────────────

	@ParameterizedTest
	@CsvSource({ "/metatypes", "/packages", "/viewpoint/metatypeIds", "/viewpoint/connectionTypeIds",
			"/viewpoint/mappings", "/viewpoint/sizes" })
	void anEmptyItemOfAListIsRejected(String list) {
		ObjectNode file = file();
		ArrayNode items = (ArrayNode) file.at(list);
		items.addNull();

		MvcTestResult result = preview(file);

		assertRejected(result, "INVALID_VALUE");
		assertThat(problem(result).path("errors").get(0).path("field").asString())
			.isEqualTo(list + "/" + (items.size() - 1));
	}

	@Test
	void aTypeListedTwiceIsRejected() {
		ObjectNode file = file();
		ArrayNode types = (ArrayNode) file.get("metatypes");
		types.add(types.get(0).deepCopy());

		MvcTestResult result = preview(file);

		assertRejected(result, "DUPLICATE_ID");
		assertThat(problem(result).path("errors").get(0).path("field").asString()).isEqualTo("/metatypes/1");
	}

	@Test
	void aTypeWhoseKindContradictsItsUseIsRejected() {
		ObjectNode file = file();
		((ObjectNode) file.get("metatypes").get(0)).put("isConnection", true);

		MvcTestResult result = preview(file);

		assertRejected(result, "INVALID_VALUE");
		assertThat(problem(result).path("errors").get(0).path("field").asString()).isEqualTo("/metatypes/0/isConnection");
	}

	@Test
	void anIdUsedAsElementAndAsConnectionTypeIsRejected() {
		ObjectNode file = file();
		String id = file.path("viewpoint").path("metatypeIds").get(0).asString();
		((ArrayNode) file.path("viewpoint").get("connectionTypeIds")).add(id);

		assertRejected(preview(file), "INVALID_VALUE");
	}

	@Test
	void aFileWithoutTheListOfTypesIsRejectedAsABrokenContract() {
		ObjectNode file = file();
		file.remove("metatypes");

		assertRejected(preview(file), "CONTRACT_VIOLATION");
	}

	private int viewpointCount() {
		return this.jdbc.queryForObject("SELECT count(*) FROM viewpoints", Integer.class);
	}

}
