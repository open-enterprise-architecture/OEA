package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/metamodel-file-import, requirement "Packages from the file", and task 3.6 of
 * us-033-metamodel-file-import: a package of the file is installed if the instance lacks it, brought to the version
 * of the file otherwise, and the losses of the preview equal those of the import. Each test makes its own package, so
 * that the order of the tests does not matter.
 */
class MetamodelFilePackageTests extends MetamodelFileImportBase {

	/** the ids of the elements of a made package */
	private record Pack(String id, UUID layer, UUID property, UUID type, UUID viewpoint) {
	}

	private ObjectNode head() {
		ObjectNode file = (ObjectNode) JsonMapper.shared().readTree(exported("json", "all"));
		for (String list : List.of("packages", "architectureLayers", "propertyCategories", "propertyDefinitions",
				"metatypes", "viewpoints", "packageAdditions", "documentCollections")) {
			((ArrayNode) file.get(list)).removeAll();
		}
		file.putObject("organizationModel");
		file.putObject("lineageModel");
		file.putObject("continuumModel");
		file.putObject("organizationI18nBundles");
		file.remove("i18nBundles");
		return file;
	}

	private static Pack pack(String suffix) {
		return new Pack("test-pack-" + suffix, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
				UUID.randomUUID());
	}

	/** a file with the package: a layer, a property, a type with the property mapped, and a viewpoint */
	private ObjectNode file(Pack pack, String version, boolean full) {
		ObjectNode file = head();
		file.withArray("packages").addObject().put("packageId", pack.id()).put("version", version).put("publisher",
				"Acme");
		if (full) {
			file.withArray("architectureLayers").addObject().put("id", pack.layer().toString())
				.put("name", "Layer " + pack.id()).put("sortOrder", 0).put("scope", "imported").put("packageId", pack.id());
		}
		ObjectNode property = file.withArray("propertyDefinitions").addObject();
		property.put("id", pack.property().toString()).put("name", "Prop " + pack.id()).put("dataType", "string")
			.put("scope", "imported").put("packageId", pack.id());
		property.putArray("enumValues");
		ObjectNode type = file.withArray("metatypes").addObject();
		type.put("id", pack.type().toString()).put("name", "Type " + pack.id()).put("isConnection", false)
			.put("isComposition", false).put("mentionableBeforeGoLive", false).put("sortOrder", 0)
			.put("scope", "imported").put("packageId", pack.id());
		if (full) {
			type.put("architectureLayerId", pack.layer().toString());
		}
		type.putArray("connectionConstraints");
		ArrayNode mappings = type.putArray("propertyMappings");
		if (full) {
			mappings.addObject().put("id", UUID.randomUUID().toString())
				.put("propertyDefinitionId", pack.property().toString()).put("necessity", "optional")
				.put("validFrom", "2026-01-01").put("sortOrder", 0);
		}
		if (full) {
			ObjectNode viewpoint = file.withArray("viewpoints").addObject();
			viewpoint.put("id", pack.viewpoint().toString()).put("name", "View " + pack.id()).put("notation", "generic")
				.put("scope", "imported").put("packageId", pack.id()).put("defaultRouting", "orthogonal");
			viewpoint.putArray("metatypeIds").add(pack.type().toString());
			viewpoint.putArray("connectionTypeIds");
			viewpoint.putArray("mappings");
			viewpoint.putArray("sizes");
		}
		return file;
	}

	private static byte[] bytes(JsonNode file) {
		return JsonMapper.shared().writeValueAsBytes(file);
	}

	private JsonNode previewOf(byte[] file) {
		return json(preview("file.json", file));
	}

	private int count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Integer.class, args);
	}

	private int entityWithValue(Pack pack) {
		int entity = this.jdbc.queryForObject(
				"INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id", Integer.class,
				pack.type(), "Entity " + UUID.randomUUID(), this.person);
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, 'v')",
				entity, pack.property());
		return entity;
	}

	// ── missing package ───────────────────────────────────────────────────────

	@Test
	void aMissingPackageIsInstalledReadOnlyAndTheTypesBasedOnItAreEditable() {
		String suffix = unique();
		Pack pack = pack(suffix);
		ObjectNode file = file(pack, "1.0.0", true);
		ObjectNode own = file.withArray("metatypes").addObject();
		own.put("id", UUID.randomUUID().toString()).put("name", "Own " + suffix).put("isConnection", false)
			.put("isComposition", false).put("mentionableBeforeGoLive", false).put("sortOrder", 0)
			.put("scope", "organization").put("baseMetatypeId", pack.type().toString());
		own.putArray("connectionConstraints");
		own.putArray("propertyMappings");
		byte[] bytes = bytes(file);

		JsonNode preview = previewOf(bytes);
		assertThat(preview.path("entries").get(0).path("kind").asString()).isEqualTo("package");
		JsonNode entry = entry(preview, "package:" + pack.id());
		assertThat(entry.path("status").asString()).isEqualTo("new");
		assertThat(entry.path("selected").asBoolean()).isTrue();
		assertThat(entry.path("version").asString()).isEqualTo("1.0.0");
		assertThat(entry.path("installedVersion").isNull()).isTrue();
		JsonNode ownEntry = entry(preview, "metatype:" + own.path("id").asString());
		assertThat(ownEntry.path("status").asString()).isEqualTo("new");
		assertThat(ownEntry.path("requires")).containsExactly(JsonMapper.shared().valueToTree("package:" + pack.id()));
		int types = count("SELECT count(*) FROM metatypes");
		assertThat(count("SELECT count(*) FROM metatypes WHERE source_package_id = ?", pack.id())).isZero();

		MvcTestResult result = importAll("file.json", bytes);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(count("SELECT count(*) FROM metatypes")).isEqualTo(types + 2);
		assertThat(this.jdbc.queryForObject("SELECT scope FROM metatypes WHERE id = ?", String.class, pack.type()))
			.isEqualTo("imported");
		assertThat(this.jdbc.queryForObject("SELECT scope FROM metatypes WHERE id = ?::uuid", String.class,
				own.path("id").asString())).isEqualTo("organization");
		assertThat(this.jdbc.queryForObject("SELECT viewpoint_type FROM viewpoints WHERE id = ?", String.class,
				pack.viewpoint())).isEqualTo("system-defined");
		JsonNode again = previewOf(bytes);
		assertThat(again.path("counts").path("new").asInt()).isZero();
		assertThat(again.path("counts").path("changed").asInt()).isZero();
		assertThat(this.jdbc.queryForObject("""
				SELECT publisher FROM metamodel_package_imports WHERE package_id = ?""", String.class, pack.id()))
			.isEqualTo("Acme");
	}

	@Test
	void theSameVersionLeavesThePackageUnchangedAndRecordsNoImport() {
		Pack pack = pack(unique());
		byte[] bytes = bytes(file(pack, "1.0.0", true));
		assertThat(importAll("file.json", bytes).getResponse().getStatus()).isEqualTo(200);
		int imports = count("SELECT count(*) FROM metamodel_package_imports WHERE package_id = ?", pack.id());

		JsonNode preview = previewOf(bytes);

		JsonNode entry = entry(preview, "package:" + pack.id());
		assertThat(entry.path("status").asString()).isEqualTo("unchanged");
		assertThat(entry.path("selected").asBoolean()).isFalse();
		assertThat(entry.path("losses").isNull()).isTrue();
		MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(),
				List.of("package:" + pack.id()));
		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(count("SELECT count(*) FROM metamodel_package_imports WHERE package_id = ?", pack.id()))
			.isEqualTo(imports);
	}

	// ── other version and losses ──────────────────────────────────────────────

	/** an older version without the property, the layer and the viewpoint: every loss of the preview happens */
	@Test
	void everyKindOfLossOfThePreviewEqualsWhatTheImportDeletes() {
		String suffix = unique();
		Pack pack = pack(suffix);
		assertThat(importAll("file.json", bytes(file(pack, "1.2.0", true))).getResponse().getStatus()).isEqualTo(200);
		entityWithValue(pack);
		entityWithValue(pack);
		UUID organizationProperty = property("Org Prop " + suffix, "string");
		mapping(pack.type(), organizationProperty, "optional", LocalDate.parse("2026-01-01"), "organization");
		this.jdbc.update("UPDATE metatypes SET reimport_organization_mappings = 'remove' WHERE id = ?", pack.type());
		this.jdbc.update("INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES (?, ?, ?, ?)",
				"Diagram " + suffix, pack.viewpoint(), this.person, this.person);
		this.jdbc.update("INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by, deleted_at, deleted_by) "
				+ "VALUES (?, ?, ?, ?, now(), ?)", "Deleted " + suffix, pack.viewpoint(), this.person, this.person,
				this.person);
		byte[] older = bytes(file(pack, "1.1.0", false));
		int events = count("SELECT count(*) FROM audit.events");
		int mappings = count("SELECT count(*) FROM metatype_property_mappings");

		JsonNode preview = previewOf(older);

		JsonNode entry = entry(preview, "package:" + pack.id());
		assertThat(entry.path("status").asString()).isEqualTo("changed");
		assertThat(entry.path("version").asString()).isEqualTo("1.1.0");
		assertThat(entry.path("installedVersion").asString()).isEqualTo("1.2.0");
		assertThat(entry.path("selected").asBoolean()).isTrue();
		JsonNode losses = entry.path("losses");
		assertThat(losses.path("entitiesWithRemovedValues").asInt()).isEqualTo(2);
		assertThat(losses.path("viewpointsDeleted").asInt()).isEqualTo(1);
		assertThat(losses.path("diagramsDeleted").asInt()).isEqualTo(1);
		assertThat(losses.path("organizationMappingsRemoved").asInt()).isEqualTo(1);
		assertThat(losses.path("layerAssignmentsCleared").asInt()).isEqualTo(1);
		// the preview wrote nothing and audited nothing
		assertThat(count("SELECT count(*) FROM audit.events")).isEqualTo(events);
		assertThat(count("SELECT count(*) FROM metatype_property_mappings")).isEqualTo(mappings);
		assertThat(count("SELECT count(*) FROM entity_property_values WHERE property_def_id = ?", pack.property()))
			.isEqualTo(2);

		MvcTestResult result = importFile("file.json", older, preview.path("fingerprint").asString(),
				List.of("package:" + pack.id()));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		JsonNode done = json(result);
		assertThat(done.path("entitiesWithRemovedValues").asInt()).isEqualTo(losses.path("entitiesWithRemovedValues").asInt());
		assertThat(done.path("viewpointsDeleted").asInt()).isEqualTo(losses.path("viewpointsDeleted").asInt());
		assertThat(done.path("diagramsDeleted").asInt()).isEqualTo(losses.path("diagramsDeleted").asInt());
		assertThat(count("SELECT count(*) FROM entity_property_values WHERE property_def_id = ?", pack.property()))
			.isZero();
		assertThat(count("SELECT count(*) FROM metatype_property_mappings WHERE metatype_id = ? AND scope = 'organization'",
				pack.type())).isZero();
		assertThat(this.jdbc.queryForObject("SELECT architecture_layer_id FROM metatypes WHERE id = ?", UUID.class,
				pack.type())).isNull();
		assertThat(this.jdbc.queryForObject("""
				SELECT details ->> 'layerAssignmentsCleared' FROM audit.events
				WHERE event_type = 'metamodel.package-imported' AND details ->> 'packageId' = ? ORDER BY id DESC LIMIT 1""",
				String.class, pack.id())).isEqualTo(String.valueOf(losses.path("layerAssignmentsCleared").asInt()));
		assertThat(this.jdbc.queryForObject("SELECT package_version FROM metamodel_package_imports WHERE package_id = ? "
				+ "ORDER BY imported_at DESC LIMIT 1", String.class, pack.id())).isEqualTo("1.1.0");
	}

	@Test
	void organizationMappingsAreKeptWhenTheReimportSettingKeepsThem() {
		String suffix = unique();
		Pack pack = pack(suffix);
		assertThat(importAll("file.json", bytes(file(pack, "1.2.0", true))).getResponse().getStatus()).isEqualTo(200);
		UUID organizationProperty = property("Kept Prop " + suffix, "string");
		mapping(pack.type(), organizationProperty, "optional", LocalDate.parse("2026-01-01"), "organization");
		byte[] other = bytes(file(pack, "1.3.0", true));

		JsonNode losses = entry(previewOf(other), "package:" + pack.id()).path("losses");
		assertThat(importAll("file.json", other).getResponse().getStatus()).isEqualTo(200);

		assertThat(losses.path("organizationMappingsRemoved").asInt()).isZero();
		assertThat(count("SELECT count(*) FROM metatype_property_mappings WHERE metatype_id = ? AND scope = 'organization'",
				pack.type())).isEqualTo(1);
	}

	// ── conflict ──────────────────────────────────────────────────────────────

	@Test
	void anOwnTypeWithTheNameOfAPackageTypeBlocksThePackageAndTheOtherEntriesCanBeChosen() {
		String suffix = unique();
		Pack pack = pack(suffix);
		metatype("Type " + pack.id(), false, null);
		ObjectNode file = file(pack, "1.0.0", true);
		ObjectNode own = file.withArray("metatypes").addObject();
		own.put("id", UUID.randomUUID().toString()).put("name", "Free " + suffix).put("isConnection", false)
			.put("isComposition", false).put("mentionableBeforeGoLive", false).put("sortOrder", 0)
			.put("scope", "organization");
		own.putArray("connectionConstraints");
		own.putArray("propertyMappings");
		byte[] bytes = bytes(file);

		JsonNode preview = previewOf(bytes);

		JsonNode entry = entry(preview, "package:" + pack.id());
		assertThat(entry.path("status").asString()).isEqualTo("blocked");
		assertThat(entry.path("reason").asString()).isEqualTo("conflict");
		assertThat(entry.path("message").asString()).contains("Type " + pack.id());
		MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(),
				List.of("metatype:" + own.path("id").asString()));
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(count("SELECT count(*) FROM metatypes WHERE source_package_id = ?", pack.id())).isZero();
	}

	@Test
	void aPackageMappingWithADefaultValueIsInvalid() {
		Pack pack = pack(unique());
		ObjectNode file = file(pack, "1.0.0", true);
		((ObjectNode) file.get("metatypes").get(0).get("propertyMappings").get(0)).put("defaultValue", "x");

		JsonNode entry = entry(previewOf(bytes(file)), "package:" + pack.id());

		assertThat(entry.path("status").asString()).isEqualTo("blocked");
		assertThat(entry.path("reason").asString()).isEqualTo("invalid");
	}

	// ── package file ──────────────────────────────────────────────────────────

	@Test
	void aMetamodelPackageAsYamlHasOneEntryAndImportsLikeTheSamePackageAsJson() throws Exception {
		String suffix = unique();
		byte[] shipped = new org.springframework.core.io.ClassPathResource("packages/oea-starter-bpmn.json")
			.getContentAsByteArray();
		ObjectNode json = (ObjectNode) JsonMapper.shared().readTree(shipped);
		json.put("packageId", "package-file-" + suffix);
		json.put("packageVersion", "1.0.0");
		// own names of the package, so that nothing conflicts with the installed packages
		JsonNode yamlTree = JsonMapper.shared().readTree(JsonMapper.shared().writeValueAsBytes(json));
		byte[] yaml = tools.jackson.dataformat.yaml.YAMLMapper.shared().writeValueAsBytes(yamlTree);

		JsonNode fromJson = json(preview("pack.json", JsonMapper.shared().writeValueAsBytes(json)));
		JsonNode fromYaml = json(preview("pack.yaml", yaml));

		assertThat(fromYaml.path("kind").asString()).isEqualTo("package");
		assertThat(fromYaml.path("entries")).hasSize(1);
		assertThat(fromYaml.path("entries")).isEqualTo(fromJson.path("entries"));
		assertThat(fromYaml.path("entries").get(0).path("kind").asString()).isEqualTo("package");
	}

	@Test
	void aPackageFileWithTheStrategyReplaceIsRejected() throws Exception {
		byte[] shipped = new org.springframework.core.io.ClassPathResource("packages/oea-starter-bpmn.json")
			.getContentAsByteArray();
		ObjectNode json = (ObjectNode) JsonMapper.shared().readTree(shipped);
		json.put("strategy", "replace");

		MvcTestResult result = preview("pack.json", JsonMapper.shared().writeValueAsBytes(json));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(422);
	}

	@Test
	void theTextOfAPackageNeedsNoUtf8Bom() {
		String yaml = "format: nothing";
		assertThat(preview("x.yaml", yaml.getBytes(StandardCharsets.UTF_8)).getResponse().getStatus()).isEqualTo(422);
	}

	// ── batch of packages (tasks 2.1 and 3.3) ─────────────────────────────────

	/** two packages of one file are installed with the one batch ID and the audit chain does not block */
	@Test
	void twoPackagesOfOneFileShareTheBatchAndAreRecordedOnceEach() {
		Pack first = pack(unique());
		Pack second = pack(unique());
		ObjectNode file = file(first, "1.0.0", true);
		ObjectNode other = file(second, "2.0.0", true);
		file.withArray("packages").add(other.withArray("packages").get(0));
		for (String list : List.of("propertyDefinitions", "metatypes", "viewpoints", "architectureLayers")) {
			file.withArray(list).addAll((ArrayNode) other.get(list));
		}

		MvcTestResult result = importAll("file.json", bytes(file));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		String batch = json(result).path("batchId").asString();
		assertThat(this.jdbc.queryForList("SELECT package_id FROM metamodel_package_imports WHERE batch_id = ?::uuid ORDER BY 1",
				String.class, batch)).containsExactlyInAnyOrder(first.id(), second.id());
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.package-imported' "
				+ "AND details ->> 'batchId' = ?", batch)).isEqualTo(2);
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-rejected' "
				+ "AND details ->> 'batchId' = ?", batch)).isZero();
	}

	@Test
	void theSamePackageTwiceInOneBatchIsRejectedByTheConstraint() {
		UUID batch = UUID.randomUUID();
		String sql = """
				INSERT INTO metamodel_package_imports (package_id, package_version, publisher, batch_id, imported_by_person_id,
				  metatypes_created, metatypes_updated) VALUES (?, '1.0.0', 'Acme', ?, ?, 0, 0)""";
		this.jdbc.update(sql, "batch-a", batch, this.person);
		this.jdbc.update(sql, "batch-b", batch, this.person);

		org.assertj.core.api.Assertions
			.assertThatThrownBy(() -> this.jdbc.update(sql, "batch-a", batch, this.person))
			.isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
		assertThat(count("SELECT count(*) FROM metamodel_package_imports WHERE batch_id = ?", batch)).isEqualTo(2);
	}

	/** a package that fails its check at import stops the whole import and the audit chain is not blocked */
	@Test
	void aFailingPackageStopsTheImportAndNothingOfTheOthersStays() {
		Pack good = pack(unique());
		Pack bad = pack(unique());
		ObjectNode file = file(good, "1.0.0", true);
		ObjectNode other = file(bad, "1.0.0", true);
		file.withArray("packages").add(other.withArray("packages").get(0));
		for (String list : List.of("propertyDefinitions", "metatypes", "viewpoints", "architectureLayers")) {
			file.withArray(list).addAll((ArrayNode) other.get(list));
		}
		byte[] bytes = bytes(file);
		JsonNode preview = previewOf(bytes);
		// an own type of the instance takes the name of a type of the second package after the preview
		UUID taker = metatype("Type " + bad.id(), false, null);
		int imports = count("SELECT count(*) FROM metamodel_package_imports");

		MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(),
				List.of("package:" + good.id(), "package:" + bad.id()));

		assertThat(result.getResponse().getStatus()).isIn(409, 422);
		assertThat(count("SELECT count(*) FROM metamodel_package_imports")).isEqualTo(imports);
		assertThat(count("SELECT count(*) FROM metatypes WHERE source_package_id = ?", good.id())).isZero();
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-rejected'")).isPositive();
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", taker);
	}

	/** the publisher of a package has at most 200 characters */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({ "200,200", "201,422" })
	void thePublisherOfAPackageHasAtMost200Characters(int length, int status) {
		Pack pack = pack(unique());
		ObjectNode file = file(pack, "1.0.0", true);
		((ObjectNode) file.withArray("packages").get(0)).put("publisher", "p".repeat(length));

		MvcTestResult result = preview("file.json", bytes(file));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 200) {
			assertThat(importAll("file.json", bytes(file)).getResponse().getStatus()).isEqualTo(200);
			assertThat(this.jdbc.queryForObject("SELECT publisher FROM metamodel_package_imports WHERE package_id = ?",
					String.class, pack.id())).hasSize(200);
		}
	}

}
