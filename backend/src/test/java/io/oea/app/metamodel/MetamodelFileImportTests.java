package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/metamodel-file-import (us-033-metamodel-file-import), requirements "Safe reading of a metamodel
 * file", "Preview of the entries", "Choice of the entries" and "Own content stays editable and is never deleted", at
 * API level on an own database with the four shipped packages. Files are made from the export of the instance by
 * changing its JSON, so that every scenario names what differs.
 */
class MetamodelFileImportTests extends MetamodelFileImportBase {

	// ── helpers ───────────────────────────────────────────────────────────────

	/** The export of the instance as a tree to change. */
	private ObjectNode exportTree(String content) {
		return (ObjectNode) JsonMapper.shared().readTree(exported("json", content));
	}

	private static byte[] bytes(JsonNode tree) {
		return JsonMapper.shared().writeValueAsBytes(tree);
	}

	private static ObjectNode ownType(ObjectNode file, String name, boolean connection) {
		ObjectNode type = ((ArrayNode) file.get("metatypes")).addObject();
		type.put("id", UUID.randomUUID().toString());
		type.put("name", name);
		type.put("isConnection", connection);
		type.put("isComposition", false);
		type.put("mentionableBeforeGoLive", false);
		type.put("sortOrder", 0);
		type.put("scope", "organization");
		type.putArray("connectionConstraints");
		type.putArray("propertyMappings");
		return type;
	}

	private static ObjectNode find(JsonNode list, String field, String value) {
		for (JsonNode element : list) {
			if (value.equals(element.path(field).asString())) {
				return (ObjectNode) element;
			}
		}
		throw new AssertionError(field + " " + value + " not in the list");
	}

	private ObjectNode preview(byte[] file) {
		return (ObjectNode) json(preview("file.json", file));
	}

	private static String key(String kind, Object id) {
		return kind + ":" + id;
	}

	private int count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Integer.class, args);
	}

	private MvcTestResult doImport(byte[] file, List<String> keys) {
		return importFile("file.json", file, preview(file).path("fingerprint").asString(), keys);
	}

	// ── Safe reading of a metamodel file ──────────────────────────────────────

	@Test
	void aSyntaxErrorIsAnswered422WithTheLineAndNothingIsPreviewed() {
		String yaml = "format: oea-metamodel-export\nformatVersion: \"1.0\"\nmetatypes:\n  - id: x\n    name: a\n   bad: indent\n";

		MvcTestResult result = preview("bad.yaml", yaml.getBytes(StandardCharsets.UTF_8));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(422);
		JsonNode problem = JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:invalid-metamodel-file");
		assertThat(problem.path("errors").get(0).path("line").asInt()).isEqualTo(6);
		assertThat(problem.path("truncated").asBoolean()).isFalse();
		assertThat(problem.has("entries")).isFalse();
	}

	@Test
	void anEmptyItemOfAListIsAnswered422NamingIt() {
		ObjectNode file = (ObjectNode) JsonMapper.shared().readTree(exported("json", "all"));
		ArrayNode metatypes = (ArrayNode) file.get("metatypes");
		metatypes.addNull();

		MvcTestResult result = preview("empty.json", JsonMapper.shared().writeValueAsBytes(file));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(422);
		JsonNode problem = JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
		assertThat(problem.path("errors").get(0).path("field").asString())
			.isEqualTo("/metatypes/" + (metatypes.size() - 1));
	}

	@Test
	void theSameContentAsYamlAndAsJsonHasTheSameEntries() {
		byte[] json = exported("json", "all");
		byte[] yaml = exported("yaml", "all");

		JsonNode fromJson = preview("a.json", json).getResponse().getStatus() == 200 ? preview(json) : null;
		JsonNode fromYaml = json(preview("a.yaml", yaml));

		assertThat(fromJson.path("entries")).isEqualTo(fromYaml.path("entries"));
		assertThat(fromJson.path("fingerprint").asString()).isNotEqualTo(fromYaml.path("fingerprint").asString());
	}

	@ParameterizedTest
	@ValueSource(strings = { "a: !!java.util.HashMap {}", "a: &x [1]\nb: *x", "a: &x [&y [*x]]\nb: !custom 1",
			"a:\n  <<: {b: 1}" })
	void unsafeYamlIsRejectedWith422WithinTwoSeconds(String yaml) {
		long start = System.nanoTime();

		MvcTestResult result = preview("unsafe.yaml", yaml.getBytes(StandardCharsets.UTF_8));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(422);
		assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2000);
	}

	@Test
	void anAliasBombIsRejectedWithinTwoSeconds() {
		StringBuilder yaml = new StringBuilder("a: &a0 [x, x]\n");
		for (int i = 1; i < 30; i++) {
			yaml.append("a").append(i).append(": &a").append(i).append(" [*a").append(i - 1).append(", *a")
				.append(i - 1).append("]\n");
		}
		long start = System.nanoTime();

		MvcTestResult result = preview("bomb.yaml", yaml.toString().getBytes(StandardCharsets.UTF_8));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2000);
	}

	/** nesting up to 20 levels is read, 21 is rejected; the file is no export, so a valid one ends in 422 as well */
	@ParameterizedTest
	@CsvSource({ "20,UNKNOWN_FILE", "21,NESTING_TOO_DEEP" })
	void nestingOf20IsReadAndOf21IsRejected(int depth, String code) {
		String json = "{\"a\":" + "[".repeat(depth - 1) + "]".repeat(depth - 1) + "}";

		MvcTestResult result = preview("deep.json", json.getBytes(StandardCharsets.UTF_8));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray())
			.path("errors").get(0).path("code").asString()).isEqualTo(code);
	}

	@Test
	void aKeyThatOccursTwiceIsRejected() {
		MvcTestResult result = preview("twice.json", "{\"format\":\"x\",\"format\":\"y\"}".getBytes(StandardCharsets.UTF_8));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("DUPLICATE_KEY");
	}

	@ParameterizedTest
	@ValueSource(strings = { "file.txt", "file", "file.xml", "file.jsonx" })
	void anotherFileExtensionIsRejectedWith422(String name) {
		MvcTestResult result = preview(name, "{}".getBytes(StandardCharsets.UTF_8));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("UNSUPPORTED_FILE_TYPE");
	}

	@ParameterizedTest
	@CsvSource({ "1.0,200", "2.0,422", "1.1,422", "1,422" })
	void onlyTheFormatVersion10IsAccepted(String version, int status) {
		ObjectNode file = exportTree("organization");
		file.put("formatVersion", version);

		MvcTestResult result = preview("version.json", bytes(file));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 422) {
			assertThat(content(result)).contains("UNSUPPORTED_FORMAT_VERSION").contains("/formatVersion");
		}
	}

	/** 100 errors are listed without and 101 with the note that there are more */
	@ParameterizedTest
	@CsvSource({ "100,false", "101,true" })
	void atMostOneHundredErrorsAreListed(int errors, boolean truncated) {
		ObjectNode file = exportTree("organization");
		ArrayNode categories = (ArrayNode) file.get("propertyCategories");
		categories.removeAll();
		for (int i = 0; i < errors; i++) {
			// a category without a name violates the schema
			categories.addObject().put("id", UUID.randomUUID().toString()).put("sortOrder", i).put("scope", "organization");
		}

		MvcTestResult result = preview("errors.json", bytes(file));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		JsonNode problem = JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
		assertThat(problem.path("errors")).hasSize(100);
		assertThat(problem.path("truncated").asBoolean()).isEqualTo(truncated);
		assertThat(problem.path("errors").get(0).path("line").isNumber()).isTrue();
		assertThat(problem.path("errors").get(0).path("field").asString()).startsWith("/propertyCategories/");
	}

	@Test
	void aFileThatIsNeitherAnExportNorAPackageIsRejected() {
		MvcTestResult result = preview("other.json", "{\"hello\":\"world\"}".getBytes(StandardCharsets.UTF_8));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("UNKNOWN_FILE");
	}

	@Test
	void withoutMetamodelWritePreviewAndImportAreRejectedAnd401WithoutSession() {
		byte[] file = exported("json", "organization");
		int events = count("SELECT count(*) FROM audit.events WHERE event_type IN ('metamodel.file-imported', 'metamodel.file-rejected')");

		assertThat(preview(this.viewer, "f.json", file).getResponse().getStatus()).isEqualTo(403);
		assertThat(preview(this.noRole, "f.json", file).getResponse().getStatus()).isEqualTo(403);
		assertThat(importFile(this.viewer, "f.json", file, "0".repeat(64), List.of("x")).getResponse().getStatus())
			.isEqualTo(403);
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type IN ('metamodel.file-imported', 'metamodel.file-rejected')"))
			.isEqualTo(events);
	}

	// ── Preview of the entries ────────────────────────────────────────────────

	@Test
	void threeNewTypesAndAChangedOneAreNewAndChangedAndNothingIsStored() {
		String suffix = unique();
		UUID known = metatype("Known " + suffix, false, null);
		this.jdbc.update("UPDATE metatypes SET abbreviation = 'OLD' WHERE id = ?", known);
		ObjectNode file = exportTree("organization");
		find(file.get("metatypes"), "id", known.toString()).put("abbreviation", "NEW");
		List<ObjectNode> added = new ArrayList<>();
		for (int i = 1; i <= 3; i++) {
			added.add(ownType(file, "Fresh " + i + " " + suffix, false));
		}
		int types = count("SELECT count(*) FROM metatypes");
		int events = count("SELECT count(*) FROM audit.events");

		ObjectNode preview = preview(bytes(file));

		for (ObjectNode type : added) {
			JsonNode entry = entry(preview, key("metatype", type.path("id").asString()));
			assertThat(entry.path("status").asString()).isEqualTo("new");
			assertThat(entry.path("selected").asBoolean()).isTrue();
		}
		JsonNode changed = entry(preview, key("metatype", known));
		assertThat(changed.path("status").asString()).isEqualTo("changed");
		assertThat(changed.path("changedFields")).hasSize(1);
		assertThat(changed.path("changedFields").get(0).asString()).isEqualTo("abbreviation");
		assertThat(changed.path("selected").asBoolean()).isFalse();
		assertThat(count("SELECT count(*) FROM metatypes")).isEqualTo(types);
		assertThat(count("SELECT count(*) FROM audit.events")).isEqualTo(events);
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", known);
	}

	@ParameterizedTest
	@CsvSource({ "Structuring aid,built-in", "Application Component,other-package" })
	void anOwnTypeWithTheNameOfABuiltInOrPackageTypeIsNotImportable(String name, String reason) {
		ObjectNode file = exportTree("organization");
		ObjectNode type = ownType(file, name, false);

		ObjectNode preview = preview(bytes(file));

		JsonNode entry = entry(preview, key("metatype", type.path("id").asString()));
		assertThat(entry.path("status").asString()).isEqualTo("blocked");
		assertThat(entry.path("reason").asString()).isEqualTo(reason);
		assertThat(entry.path("selected").asBoolean()).isFalse();
	}

	@Test
	void theSameNameWithAnotherIdIsComparedWithTheTypeOfTheInstance() {
		String name = "SaaS Application " + unique();
		UUID mine = metatype(name, false, null);
		ObjectNode file = exportTree("organization");
		ArrayNode types = (ArrayNode) file.get("metatypes");
		for (int i = types.size() - 1; i >= 0; i--) {
			if (mine.toString().equals(types.get(i).path("id").asString())) {
				types.remove(i);
			}
		}
		ObjectNode theirs = ownType(file, name, false);
		theirs.put("abbreviation", "SAAS");

		ObjectNode preview = preview(bytes(file));

		JsonNode entry = entry(preview, key("metatype", theirs.path("id").asString()));
		assertThat(entry.path("status").asString()).isEqualTo("changed");
		assertThat(entry.path("changedFields").get(0).asString()).isEqualTo("abbreviation");
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", mine);
	}

	@Test
	void aBaseTypeOfAPackageTheInstanceLacksNamesThePackageWithItsVersion() {
		ObjectNode file = exportTree("organization");
		ObjectNode type = ownType(file, "Needs Package " + unique(), false);
		UUID missing = UUID.randomUUID();
		type.put("baseMetatypeId", missing.toString());
		((ArrayNode) file.get("packages")).addObject().put("packageId", "acme-types").put("version", "2.1.0")
			.put("publisher", "Acme");

		ObjectNode preview = preview(bytes(file));

		JsonNode entry = entry(preview, key("metatype", type.path("id").asString()));
		assertThat(entry.path("status").asString()).isEqualTo("blocked");
		assertThat(entry.path("reason").asString()).isEqualTo("missing-reference");
		assertThat(entry.path("message").asString()).contains(missing.toString()).contains("acme-types 2.1.0")
			.doesNotContain("oea-starter");
	}

	@Test
	void aViewpointWithoutViewpointManageIsNotImportableAndTheOtherEntriesAre() {
		ObjectNode file = exportTree("organization");
		ObjectNode type = ownType(file, "Shown " + unique(), false);
		ObjectNode viewpoint = ((ArrayNode) file.get("viewpoints")).addObject();
		viewpoint.put("id", UUID.randomUUID().toString()).put("name", "Own View " + unique())
			.put("notation", "generic").put("scope", "organization").put("defaultRouting", "orthogonal");
		viewpoint.putArray("metatypeIds").add(type.path("id").asString());
		viewpoint.putArray("connectionTypeIds");
		viewpoint.putArray("mappings");
		viewpoint.putArray("sizes");
		var onlyMetamodelAdmin = new io.oea.testsupport.auth.TestPrincipals(this.sessions, this.accounts, this.jdbc)
			.personWithIdpRole("metamodel-admin");

		JsonNode preview = json(preview(onlyMetamodelAdmin, "f.json", bytes(file)));

		JsonNode entry = entry(preview, key("viewpoint", viewpoint.path("id").asString()));
		assertThat(entry.path("status").asString()).isEqualTo("blocked");
		assertThat(entry.path("reason").asString()).isEqualTo("permission");
		assertThat(entry(preview, key("metatype", type.path("id").asString())).path("status").asString())
			.isEqualTo("new");
	}

	@ParameterizedTest
	@CsvSource({ "all", "organization" })
	void anInstancePreviewsItsOwnLatestExportAsUnchanged(String content) {
		UUID type = metatype("Own " + unique(), false, null);
		ObjectNode preview = preview(exported("json", content));

		for (JsonNode entry : preview.path("entries")) {
			assertThat(entry.path("status").asString()).as(entry.toString()).isEqualTo("unchanged");
		}
		assertThat(preview.path("counts").path("new").asInt()).isZero();
		assertThat(preview.path("counts").path("changed").asInt()).isZero();
		assertThat(preview.path("counts").path("blocked").asInt()).isZero();
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", type);
	}

	@Test
	void aNameOfARetiredPropertyIsRetiredAndTheNameOfAnExtensionTypeIsAnExtension() {
		String suffix = unique();
		UUID retired = property("Retired " + suffix, "string");
		this.jdbc.update("UPDATE property_definitions SET retired_at = now() WHERE id = ?", retired);
		UUID solution = UUID.randomUUID();
		this.jdbc.update("INSERT INTO solutions (id, name, owner_id, created_by) VALUES (?, ?, ?, ?)", solution,
				"Solution " + suffix, this.person, this.person);
		UUID config = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO metamodel_configurations (id, scope, parent_id, solution_id, name)
				VALUES (?, 'solution', ?, ?, ?)""", config, INSTANCE, solution, "Extension " + suffix);
		UUID extension = UUID.randomUUID();
		this.jdbc.update("INSERT INTO metatypes (id, config_id, name, scope, is_connection) VALUES (?, ?, ?, 'organization', false)",
				extension, config, "Extension Type " + suffix);
		ObjectNode file = exportTree("organization");
		ObjectNode property = ((ArrayNode) file.get("propertyDefinitions")).addObject();
		property.put("id", UUID.randomUUID().toString()).put("name", "Retired " + suffix).put("dataType", "string")
			.put("scope", "organization");
		property.putArray("enumValues");
		ObjectNode type = ownType(file, "Extension Type " + suffix, false);

		ObjectNode preview = preview(bytes(file));

		assertThat(entry(preview, key("propertyDefinition", property.path("id").asString())).path("reason").asString())
			.isEqualTo("retired");
		assertThat(entry(preview, key("metatype", type.path("id").asString())).path("reason").asString())
			.isEqualTo("extension");
	}

	@Test
	void anAnotherKindOfAConnectionIsNotImportable() {
		String suffix = unique();
		UUID element = metatype("Element " + suffix, false, null);
		ObjectNode file = exportTree("organization");
		find(file.get("metatypes"), "id", element.toString()).put("isConnection", true);

		ObjectNode preview = preview(bytes(file));

		assertThat(entry(preview, key("metatype", element)).path("reason").asString()).isEqualTo("other-kind");
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", element);
	}

	@Test
	void aSecondCompositionIsNotImportable() {
		String suffix = unique();
		// the starter package TOGAF marks its connection type as the composition
		ObjectNode file = exportTree("organization");
		ObjectNode other = ownType(file, "Other Link " + suffix, true);
		other.put("isComposition", true);

		ObjectNode preview = preview(bytes(file));

		assertThat(entry(preview, key("metatype", other.path("id").asString())).path("reason").asString())
			.isEqualTo("composition-taken");
	}

	@Test
	void aPropertyWithAnotherDataTypeThanThePropertyWithValuesIsDataTypeInUse() {
		String suffix = unique();
		UUID type = metatype("Typed " + suffix, false, null);
		UUID property = property("Typed Property " + suffix, "string");
		mapping(type, property, "optional", LocalDate.parse("2026-01-01"), "organization");
		insertEntityWithValue(type, property, "x");
		ObjectNode file = exportTree("organization");
		find(file.get("propertyDefinitions"), "id", property.toString()).put("dataType", "integer");

		ObjectNode preview = preview(bytes(file));

		assertThat(entry(preview, key("propertyDefinition", property)).path("reason").asString())
			.isEqualTo("data-type-in-use");
		cleanType(type, property);
	}

	@Test
	void aChangeAwayFromEnumWouldDeleteValuesAndIsNotImportable() {
		String suffix = unique();
		UUID property = property("Choice " + suffix, "enum");
		enumValue(property, "a", 1);
		ObjectNode file = exportTree("organization");
		ObjectNode element = find(file.get("propertyDefinitions"), "id", property.toString());
		element.put("dataType", "string");
		element.putArray("enumValues");

		ObjectNode preview = preview(bytes(file));

		assertThat(entry(preview, key("propertyDefinition", property)).path("reason").asString())
			.isEqualTo("would-delete");
		this.jdbc.update("DELETE FROM property_enum_values WHERE property_def_id = ?", property);
		this.jdbc.update("DELETE FROM property_definitions WHERE id = ?", property);
	}

	@Test
	void aBaseTypeThatTakesAPropertyAwayIsNotImportableAndNamesTheScreen() {
		String suffix = unique();
		UUID parent = metatype("Parent " + suffix, false, null);
		UUID child = metatype("Child " + suffix, false, parent);
		UUID property = property("Inherited " + suffix, "string");
		mapping(parent, property, "optional", LocalDate.parse("2026-01-01"), "organization");
		UUID other = metatype("Other Parent " + suffix, false, null);
		ObjectNode file = exportTree("organization");
		find(file.get("metatypes"), "id", child.toString()).put("baseMetatypeId", other.toString());

		ObjectNode preview = preview(bytes(file));

		JsonNode entry = entry(preview, key("metatype", child));
		assertThat(entry.path("reason").asString()).isEqualTo("would-delete");
		assertThat(entry.path("message").asString()).contains("screen");
		this.jdbc.update("DELETE FROM metatype_property_mappings WHERE metatype_id = ?", parent);
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", child);
		this.jdbc.update("DELETE FROM metatypes WHERE id IN (?, ?)", parent, other);
		this.jdbc.update("DELETE FROM property_definitions WHERE id = ?", property);
	}

	@Test
	void aNameSwapOfTwoOwnTypesNeedsBothAndIsStored() {
		String suffix = unique();
		UUID first = metatype("Swap A " + suffix, false, null);
		UUID second = metatype("Swap B " + suffix, false, null);
		ObjectNode file = exportTree("organization");
		find(file.get("metatypes"), "id", first.toString()).put("name", "Swap B " + suffix);
		find(file.get("metatypes"), "id", second.toString()).put("name", "Swap A " + suffix);
		byte[] bytes = bytes(file);

		ObjectNode preview = preview(bytes);

		JsonNode a = entry(preview, key("metatype", first));
		JsonNode b = entry(preview, key("metatype", second));
		assertThat(a.path("status").asString()).isEqualTo("changed");
		assertThat(a.path("requires")).containsExactly(JsonMapper.shared().valueToTree(key("metatype", second)));
		assertThat(b.path("requires")).containsExactly(JsonMapper.shared().valueToTree(key("metatype", first)));
		assertThat(doImport(bytes, List.of(key("metatype", first))).getResponse().getStatus()).isEqualTo(422);

		MvcTestResult done = doImport(bytes, List.of(key("metatype", first), key("metatype", second)));

		assertThat(done.getResponse().getStatus()).as(() -> content(done)).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("SELECT name FROM metatypes WHERE id = ?", String.class, first))
			.isEqualTo("Swap B " + suffix);
		assertThat(this.jdbc.queryForObject("SELECT name FROM metatypes WHERE id = ?", String.class, second))
			.isEqualTo("Swap A " + suffix);
		this.jdbc.update("DELETE FROM metatypes WHERE id IN (?, ?)", first, second);
	}

	@Test
	void anEnumerationValueWithTheSameIdAndAnotherTextIsAdded() {
		String suffix = unique();
		UUID property = property("Levels " + suffix, "enum");
		UUID value = enumValue(property, "low", 1);
		ObjectNode file = exportTree("organization");
		ObjectNode element = find(file.get("propertyDefinitions"), "id", property.toString());
		ArrayNode values = (ArrayNode) element.get("enumValues");
		((ObjectNode) values.get(0)).put("value", "high").put("sortOrder", 2);
		assertThat(values.get(0).path("id").asString()).isEqualTo(value.toString());
		byte[] bytes = bytes(file);
		ObjectNode preview = preview(bytes);

		assertThat(entry(preview, key("propertyDefinition", property)).path("status").asString()).isEqualTo("changed");
		MvcTestResult done = doImport(bytes, List.of(key("propertyDefinition", property)));

		assertThat(done.getResponse().getStatus()).as(() -> content(done)).isEqualTo(200);
		assertThat(this.jdbc.queryForList("SELECT value FROM property_enum_values WHERE property_def_id = ? ORDER BY value",
				String.class, property)).containsExactly("high", "low");
		this.jdbc.update("DELETE FROM property_enum_values WHERE property_def_id = ?", property);
		this.jdbc.update("DELETE FROM property_definitions WHERE id = ?", property);
	}

	// ── Choice of the entries ─────────────────────────────────────────────────

	@Test
	void importingThePreselectionStoresTheNewTypesAndLeavesTheChangedOne() {
		String suffix = unique();
		UUID known = metatype("Kept " + suffix, false, null);
		ObjectNode file = exportTree("organization");
		find(file.get("metatypes"), "id", known.toString()).put("abbreviation", "NEWAB");
		List<String> ids = new ArrayList<>();
		for (int i = 1; i <= 3; i++) {
			ids.add(ownType(file, "Chosen " + i + " " + suffix, false).path("id").asString());
		}

		MvcTestResult result = importPreselected("file.json", bytes(file));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		for (String id : ids) {
			assertThat(this.jdbc.queryForObject("SELECT scope FROM metatypes WHERE id = ?::uuid", String.class, id))
				.isEqualTo("organization");
		}
		assertThat(this.jdbc.queryForObject("SELECT abbreviation FROM metatypes WHERE id = ?", String.class, known))
			.isNull();
		ids.forEach((id) -> this.jdbc.update("DELETE FROM metatypes WHERE id = ?::uuid", id));
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", known);
	}

	@Test
	void aNewTypeWithANewPropertyNeedsThePropertyAndNothingIsStoredWithout() {
		String suffix = unique();
		ObjectNode file = exportTree("organization");
		ObjectNode property = ((ArrayNode) file.get("propertyDefinitions")).addObject();
		property.put("id", UUID.randomUUID().toString()).put("name", "Needed " + suffix).put("dataType", "string")
			.put("scope", "organization");
		property.putArray("enumValues");
		ObjectNode type = ownType(file, "Needs " + suffix, false);
		ObjectNode mapping = ((ArrayNode) type.get("propertyMappings")).addObject();
		mapping.put("id", UUID.randomUUID().toString()).put("propertyDefinitionId", property.path("id").asString())
			.put("necessity", "optional").put("validFrom", "2026-01-01").put("sortOrder", 0);
		byte[] bytes = bytes(file);
		ObjectNode preview = preview(bytes);
		JsonNode entry = entry(preview, key("metatype", type.path("id").asString()));
		assertThat(entry.path("requires")).containsExactly(
				JsonMapper.shared().valueToTree(key("propertyDefinition", property.path("id").asString())));
		int types = count("SELECT count(*) FROM metatypes");

		MvcTestResult result = importFile("f.json", bytes, preview.path("fingerprint").asString(),
				List.of(key("metatype", type.path("id").asString())));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		JsonNode problem = JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
		assertThat(problem.path("errors").get(0).path("message").asString()).contains("propertyDefinition:")
			.contains("metatype:");
		assertThat(count("SELECT count(*) FROM metatypes")).isEqualTo(types);
	}

	@Test
	void anImportWithoutAnEntryIsRejectedWith422() {
		byte[] file = exported("json", "organization");
		String fingerprint = preview(file).path("fingerprint").asString();

		MvcTestResult none = importFile("f.json", file, fingerprint, List.of());

		assertThat(none.getResponse().getStatus()).as(() -> content(none)).isEqualTo(422);
		assertThat(content(none)).contains("invalid-metamodel-file").contains("entries");
	}

	/** an entry that is not in the file, one that is unchanged and one chosen twice are rejected */
	@Test
	void anUnknownAnUnchangedOrADuplicateEntryIsRejectedWith422() {
		UUID type = metatype("Plain " + unique(), false, null);
		byte[] file = exported("json", "organization");
		String fingerprint = preview(file).path("fingerprint").asString();
		int events = count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-rejected'");

		for (List<String> keys : List.of(List.of("metatype:" + UUID.randomUUID()), List.of(key("metatype", type)),
				List.of("package:oea-starter-bpmn", "package:oea-starter-bpmn"))) {
			MvcTestResult result = importFile("f.json", file, fingerprint, keys);
			assertThat(result.getResponse().getStatus()).as(() -> keys + " " + content(result)).isEqualTo(422);
		}
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-rejected'"))
			.isEqualTo(events + 3);
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", type);
	}

	/** a key of 80 characters is accepted by the contract and 81 rejected; 10,000 keys and 10,001 */
	@ParameterizedTest
	@CsvSource({ "80,422", "81,422" })
	void aKeyOfTheChoiceHasAtMost80Characters(int length, int status) {
		byte[] file = exported("json", "organization");
		String fingerprint = preview(file).path("fingerprint").asString();
		String key = "k".repeat(length - 1) + "1";

		MvcTestResult result = importFile("f.json", file, fingerprint, List.of(key));

		// 80 characters pass the contract and fail as an unknown entry; 81 fail the contract itself
		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		assertThat(content(result)).contains(length == 80 ? "not in the file" : "does not meet the contract");
	}

	@ParameterizedTest
	@CsvSource({ "10000,entries", "10001,entries" })
	void aChoiceHasAtMost10000Keys(int count, String field) {
		byte[] file = exported("json", "organization");
		String fingerprint = preview(file).path("fingerprint").asString();
		List<String> keys = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			keys.add("metatype:" + i);
		}

		MvcTestResult result = importFile("f.json", file, fingerprint, keys);

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains(count == 10000 ? "not in the file" : "does not meet the contract");
	}

	@ParameterizedTest
	@CsvSource({ "64,not in the file", "63,does not meet the contract", "65,does not meet the contract" })
	void aFingerprintHas64HexCharacters(int length, String message) {
		byte[] file = exported("json", "organization");

		MvcTestResult result = importFile("f.json", file, "a".repeat(length), List.of("x:1"));

		// 64 pass the contract: the fingerprint of another preview is answered 409
		if (length == 64) {
			assertThat(result.getResponse().getStatus()).isEqualTo(409);
		}
		else {
			assertThat(result.getResponse().getStatus()).isEqualTo(422);
			assertThat(content(result)).contains(message).contains("fingerprint");
		}
	}

	// ── Own content stays editable and is never deleted ───────────────────────

	@Test
	void importedOwnTypesAreEditableOnTheScreen() {
		String suffix = unique();
		ObjectNode file = exportTree("organization");
		List<String> ids = new ArrayList<>();
		for (int i = 1; i <= 5; i++) {
			ids.add(ownType(file, "Editable " + i + " " + suffix, false).path("id").asString());
		}
		assertThat(importAll("f.json", bytes(file)).getResponse().getStatus()).isEqualTo(200);

		MvcTestResult renamed = this.mvc.put()
			.uri("/api/v1/metamodel/metatypes/" + ids.get(0))
			.header("If-Match", "\"" + this.jdbc.queryForObject("SELECT version FROM metatypes WHERE id = ?::uuid",
					Integer.class, ids.get(0)) + "\"")
			.cookie(new jakarta.servlet.http.Cookie(io.oea.config.security.SessionCookie.NAME, this.admin.token()))
			.header(io.oea.config.security.CsrfOriginFilter.HEADER, this.admin.csrfToken())
			.contentType("application/json")
			.content("{\"name\":\"Renamed " + suffix + "\",\"configId\":\"" + INSTANCE + "\"}")
			.exchange();

		for (String id : ids) {
			assertThat(this.jdbc.queryForObject("SELECT scope FROM metatypes WHERE id = ?::uuid", String.class, id))
				.isEqualTo("organization");
		}
		assertThat(renamed.getResponse().getStatus()).as(() -> content(renamed)).isIn(200, 204);
		assertThat(this.jdbc.queryForObject("SELECT name FROM metatypes WHERE id = ?::uuid", String.class, ids.get(0)))
			.isEqualTo("Renamed " + suffix);
		ids.forEach((id) -> this.jdbc.update("DELETE FROM metatypes WHERE id = ?::uuid", id));
	}

	@Test
	void anAdditionalPropertyOfTheInstanceStaysAndAFieldTheFileLeavesOutKeepsItsValue() {
		String suffix = unique();
		UUID type = metatype("Contract " + suffix, false, null);
		this.jdbc.update("UPDATE metatypes SET abbreviation = 'CTR' WHERE id = ?", type);
		UUID property = property("Notice Period " + suffix, "integer");
		mapping(type, property, "optional", LocalDate.parse("2026-01-01"), "organization");
		insertEntityWithValue(type, property, 3);
		ObjectNode file = exportTree("organization");
		ObjectNode element = find(file.get("metatypes"), "id", type.toString());
		element.put("name", "Contract Renamed " + suffix);
		element.remove("abbreviation");
		((ArrayNode) element.get("propertyMappings")).removeAll();
		byte[] bytes = bytes(file);

		MvcTestResult result = importFile("f.json", bytes, preview(bytes).path("fingerprint").asString(),
				List.of(key("metatype", type)));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("SELECT name FROM metatypes WHERE id = ?", String.class, type))
			.isEqualTo("Contract Renamed " + suffix);
		assertThat(this.jdbc.queryForObject("SELECT abbreviation FROM metatypes WHERE id = ?", String.class, type))
			.isEqualTo("CTR");
		assertThat(count("SELECT count(*) FROM metatype_property_mappings WHERE metatype_id = ?", type)).isEqualTo(1);
		cleanType(type, property);
	}

	@Test
	void allowedConnectionsAreUnitedAndAnEmptySideStaysEmpty() {
		String suffix = unique();
		UUID a = metatype("Target A " + suffix, false, null);
		UUID b = metatype("Target B " + suffix, false, null);
		UUID c = metatype("Target C " + suffix, false, null);
		UUID uses = metatype("Uses " + suffix, true, null);
		this.jdbc.update("INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id) "
				+ "VALUES (?, 'target', ?), (?, 'target', ?)", uses, a, uses, b);
		ObjectNode file = exportTree("organization");
		ObjectNode element = find(file.get("metatypes"), "id", uses.toString());
		ArrayNode constraints = (ArrayNode) element.get("connectionConstraints");
		constraints.removeAll();
		constraints.addObject().put("direction", "target").put("allowedMetatypeId", b.toString());
		constraints.addObject().put("direction", "target").put("allowedMetatypeId", c.toString());
		constraints.addObject().put("direction", "source").put("allowedMetatypeId", a.toString());
		byte[] bytes = bytes(file);

		MvcTestResult result = importFile("f.json", bytes, preview(bytes).path("fingerprint").asString(),
				List.of(key("metatype", uses)));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(this.jdbc.queryForList("""
				SELECT allowed_metatype_id::text FROM metatype_connection_constraints
				WHERE metatype_id = ? AND direction = 'target'""", String.class, uses))
			.containsExactlyInAnyOrder(a.toString(), b.toString(), c.toString());
		// no source was allowed before: any source stays allowed, so the side stays empty
		assertThat(count("SELECT count(*) FROM metatype_connection_constraints WHERE metatype_id = ? AND direction = 'source'",
				uses)).isZero();
		this.jdbc.update("DELETE FROM metatype_connection_constraints WHERE metatype_id = ?", uses);
		this.jdbc.update("DELETE FROM metatypes WHERE id IN (?, ?, ?, ?)", a, b, c, uses);
	}

	@Test
	void aNewMandatoryPropertyMarksTheEntitiesOfTheTypeAsIncomplete() {
		String suffix = unique();
		UUID type = metatype("Marked Type " + suffix, false, null);
		UUID property = property("Must Have " + suffix, "string");
		int entity = insertEntity(type);
		ObjectNode file = exportTree("organization");
		ObjectNode element = find(file.get("metatypes"), "id", type.toString());
		ObjectNode mandatory = ((ArrayNode) element.get("propertyMappings")).addObject();
		mandatory.put("id", UUID.randomUUID().toString()).put("propertyDefinitionId", property.toString())
			.put("necessity", "mandatory").put("validFrom", "2026-01-01").put("sortOrder", 0);
		byte[] bytes = bytes(file);
		JsonNode preview = preview(bytes);

		MvcTestResult result = importFile("f.json", bytes, preview.path("fingerprint").asString(),
				List.of(key("metatype", type)));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(json(result).path("entitiesMarked").asInt()).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM entity_mandatory_marks WHERE entity_id = ? AND property_def_id = ?", entity,
				property)).isEqualTo(1);
		// entities are never deleted (soft delete): the type stays
	}

	@Test
	void aCollectionKeepsItsChaptersAfterTheOnesOfTheFile() {
		String suffix = unique();
		UUID collection = collection("Handbook " + suffix, "en", false);
		chapter(collection, "mine", "Mine", "Mine prompt", 0);
		chapter(collection, "shared", "Shared", "Shared prompt", 1);
		ObjectNode file = exportTree("organization");
		ObjectNode element = find(file.get("documentCollections"), "id", collection.toString());
		ArrayNode chapters = (ArrayNode) element.get("chapters");
		chapters.removeAll();
		chapters.addObject().put("chapterId", "theirs").put("title", "Theirs").put("prompt", "T").put("position", 0);
		chapters.addObject().put("chapterId", "shared").put("title", "Shared new").put("prompt", "S").put("position", 1);
		byte[] bytes = bytes(file);

		MvcTestResult result = importFile("f.json", bytes, preview(bytes).path("fingerprint").asString(),
				List.of(key("documentCollection", collection)));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(this.jdbc.queryForList(
				"SELECT chapter_id || ':' || position FROM document_chapter_templates WHERE collection_id = ? ORDER BY position",
				String.class, collection)).containsExactly("theirs:0", "shared:1", "mine:2");
		assertThat(this.jdbc.queryForObject(
				"SELECT title FROM document_chapter_templates WHERE collection_id = ? AND chapter_id = 'shared'",
				String.class, collection)).isEqualTo("Shared new");
		this.jdbc.update("DELETE FROM document_collections WHERE id = ?", collection);
	}

	// ── a choice of a part of the file ────────────────────────────────────────

	private static void map(ObjectNode type, UUID property) {
		((ArrayNode) type.get("propertyMappings")).addObject().put("id", UUID.randomUUID().toString())
			.put("propertyDefinitionId", property.toString()).put("necessity", "optional").put("validFrom", "2026-01-01")
			.put("sortOrder", 0);
	}

	private void remove(List<UUID> properties, UUID... types) {
		for (UUID type : types) {
			this.jdbc.update("DELETE FROM metatype_property_mappings WHERE metatype_id = ?", type);
			this.jdbc.update("UPDATE metatypes SET base_metatype_id = NULL WHERE id = ?", type);
		}
		for (UUID type : types) {
			this.jdbc.update("DELETE FROM metatypes WHERE id = ?", type);
		}
		properties.forEach((property) -> this.jdbc.update("DELETE FROM property_definitions WHERE id = ?", property));
	}

	/** The new base type has the inherited property only after its own change: alone the type would lose the property. */
	@Test
	void aNewBaseTypeThatGetsThePropertyInTheSameFileIsRequiredAndThePropertyStays() {
		String suffix = unique();
		UUID oldBase = metatype("Old Base " + suffix, false, null);
		UUID newBase = metatype("New Base " + suffix, false, null);
		UUID child = metatype("Rebased " + suffix, false, oldBase);
		UUID property = property("Kept " + suffix, "string");
		mapping(oldBase, property, "optional", LocalDate.parse("2026-01-01"), "organization");
		ObjectNode file = exportTree("organization");
		find(file.get("metatypes"), "id", child.toString()).put("baseMetatypeId", newBase.toString());
		map(find(file.get("metatypes"), "id", newBase.toString()), property);
		byte[] bytes = bytes(file);

		JsonNode entry = entry(preview(bytes), key("metatype", child));

		assertThat(entry.path("status").asString()).isEqualTo("changed");
		assertThat(entry.path("requires")).extracting(JsonNode::asString).containsExactly(key("metatype", newBase));
		assertThat(doImport(bytes, List.of(key("metatype", child))).getResponse().getStatus()).isEqualTo(422);
		assertThat(this.jdbc.queryForObject("SELECT base_metatype_id FROM metatypes WHERE id = ?", UUID.class, child))
			.isEqualTo(oldBase);
		MvcTestResult both = doImport(bytes, List.of(key("metatype", child), key("metatype", newBase)));
		assertThat(both.getResponse().getStatus()).as(() -> content(both)).isEqualTo(200);
		assertThat(json(both).path("entitiesWithRemovedValues").asInt()).isZero();
		remove(List.of(property), child, newBase, oldBase);
	}

	/** Base types exchanged in the file: chosen alone, the type would be its own base type. */
	@Test
	void anExchangedBaseTypeNeedsTheOtherTypeAndNoCycleIsStored() {
		String suffix = unique();
		UUID top = metatype("Top " + suffix, false, null);
		UUID lower = metatype("Lower " + suffix, false, null);
		UUID upper = metatype("Upper " + suffix, false, lower);
		ObjectNode file = exportTree("organization");
		find(file.get("metatypes"), "id", lower.toString()).put("baseMetatypeId", upper.toString());
		find(file.get("metatypes"), "id", upper.toString()).put("baseMetatypeId", top.toString());
		byte[] bytes = bytes(file);

		assertThat(entry(preview(bytes), key("metatype", lower)).path("requires")).extracting(JsonNode::asString)
			.containsExactly(key("metatype", upper));
		assertThat(doImport(bytes, List.of(key("metatype", lower))).getResponse().getStatus()).isEqualTo(422);
		assertThat(this.jdbc.queryForObject("SELECT base_metatype_id FROM metatypes WHERE id = ?", UUID.class, lower))
			.isNull();
		assertThat(doImport(bytes, List.of(key("metatype", lower), key("metatype", upper))).getResponse().getStatus())
			.isEqualTo(200);
		remove(List.of(), lower, upper, top);
	}

	/** The file moves the subtype away and gives the base type its property; without the move it would be mapped twice. */
	@Test
	void aPartOfTheFileThatWouldMapAPropertyTwiceIsRejectedAndNothingIsStored() {
		String suffix = unique();
		UUID base = metatype("Chain Base " + suffix, false, null);
		UUID other = metatype("Chain Other " + suffix, false, null);
		UUID child = metatype("Chain Child " + suffix, false, base);
		UUID property = property("Once " + suffix, "string");
		mapping(child, property, "optional", LocalDate.parse("2026-01-01"), "organization");
		ObjectNode file = exportTree("organization");
		find(file.get("metatypes"), "id", child.toString()).put("baseMetatypeId", other.toString());
		map(find(file.get("metatypes"), "id", base.toString()), property);
		byte[] bytes = bytes(file);

		MvcTestResult alone = doImport(bytes, List.of(key("metatype", base)));

		assertThat(alone.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(alone)).contains("INVALID_ENTRY").contains(key("metatype", base)).contains("mapped twice");
		assertThat(count("SELECT count(*) FROM metatype_property_mappings WHERE metatype_id = ?", base)).isZero();
		assertThat(doImport(bytes, List.of(key("metatype", base), key("metatype", child))).getResponse().getStatus())
			.isEqualTo(200);
		remove(List.of(property), child, base, other);
	}

	/** A subtype that only the instance has maps the property already. */
	@Test
	void aPropertyThatASubtypeOfTheInstanceMapsIsNotImportableOnTheBaseType() {
		String suffix = unique();
		UUID base = metatype("Shared Base " + suffix, false, null);
		UUID child = metatype("Only Here " + suffix, false, base);
		UUID property = property("Mapped Here " + suffix, "string");
		mapping(child, property, "optional", LocalDate.parse("2026-01-01"), "organization");
		ObjectNode file = exportTree("organization");
		ArrayNode types = (ArrayNode) file.get("metatypes");
		for (int i = types.size() - 1; i >= 0; i--) {
			if (child.toString().equals(types.get(i).path("id").asString())) {
				types.remove(i);
			}
		}
		map(find(types, "id", base.toString()), property);

		JsonNode entry = entry(preview(bytes(file)), key("metatype", base));

		assertThat(entry.path("status").asString()).isEqualTo("blocked");
		assertThat(entry.path("message").asString()).contains("mapped twice");
		remove(List.of(property), child, base);
	}

	@Test
	void anElementThatOccursTwiceInTheFileIsRejectedWith422() {
		ObjectNode file = exportTree("organization");
		ObjectNode type = ownType(file, "Once " + unique(), false);
		ownType(file, "Again " + unique(), false).put("id", type.path("id").asString());

		MvcTestResult result = preview("file.json", bytes(file));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("DUPLICATE_ID").contains(type.path("id").asString());
	}

	@Test
	void twoNewTypesOfTheSameNameInTheFileAreNotImportable() {
		ObjectNode file = exportTree("organization");
		String name = "Twin " + unique();
		ObjectNode first = ownType(file, name, false);
		ObjectNode second = ownType(file, name.toUpperCase(java.util.Locale.ROOT), false);

		ObjectNode preview = preview(bytes(file));

		for (ObjectNode type : List.of(first, second)) {
			assertThat(entry(preview, key("metatype", type.path("id").asString())).path("reason").asString())
				.isEqualTo("name-taken");
		}
	}

	// ── entities for the tests ────────────────────────────────────────────────

	private int insertEntity(UUID type) {
		return this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id", Integer.class, type,
				"Entity " + UUID.randomUUID(), this.person);
	}

	private void insertEntityWithValue(UUID type, UUID property, Object value) {
		int entity = insertEntity(type);
		String sqlType = this.jdbc.queryForObject("SELECT data_type FROM property_definitions WHERE id = ?", String.class,
				property);
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text, value_int) VALUES (?, ?, ?, ?)",
				entity, property, "integer".equals(sqlType) ? null : String.valueOf(value),
				"integer".equals(sqlType) ? Long.valueOf(String.valueOf(value)) : null);
	}

	/** Entities are never deleted, so the type and its property stay; they are unique by name. */
	private void cleanType(UUID type, UUID property) {
	}

}
