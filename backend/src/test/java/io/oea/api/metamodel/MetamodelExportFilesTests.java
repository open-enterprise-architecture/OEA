package io.oea.api.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.api.generated.model.MetamodelExport;
import io.oea.app.metamodel.ContinuumModels;
import io.oea.app.metamodel.LineageModels;
import io.oea.app.metamodel.MetamodelExporter.Chapter;
import io.oea.app.metamodel.MetamodelExporter.CollectionTranslation;
import io.oea.app.metamodel.MetamodelExporter.DocumentCollection;
import io.oea.app.metamodel.MetamodelExporter.EnumValue;
import io.oea.app.metamodel.MetamodelExporter.Export;
import io.oea.app.metamodel.MetamodelExporter.Mapping;
import io.oea.app.metamodel.MetamodelExporter.Metatype;
import io.oea.app.metamodel.MetamodelExporter.Origin;
import io.oea.app.metamodel.MetamodelExporter.PackageRef;
import io.oea.app.metamodel.MetamodelExporter.Property;
import io.oea.app.metamodel.OrganizationModels;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The file of the export of the metamodel (us-078-metamodel-export, design D5, spec metamodel/metamodel-export
 * "Download of the metamodel"): the name with the date in UTC, the comment line, the same data in YAML and JSON, texts
 * that look like other values, the order of the keys and the optional fields that are left out.
 */
class MetamodelExportFilesTests {

	private static final UUID TYPE = UUID.fromString("00000000-0000-4000-8000-000000000001");

	private static final UUID PROPERTY = UUID.fromString("00000000-0000-4000-8000-000000000002");

	private static final Origin OWN = new Origin("organization", null);

	/** the time of the export and the date in the name: the last second and the first second of a UTC day */
	@ParameterizedTest
	@CsvSource({ "2026-12-29T23:59:59Z, 2026-12-29", "2026-12-30T00:00:00Z, 2026-12-30",
			"2026-12-29T00:00:00Z, 2026-12-29", "2026-12-28T23:59:59.999Z, 2026-12-28" })
	void theNameHasTheDateInUtc(String time, String date) {
		MetamodelExportFiles.File yaml = MetamodelExportFiles.file(export("yaml", Instant.parse(time)));
		MetamodelExportFiles.File json = MetamodelExportFiles.file(export("json", Instant.parse(time)));

		assertThat(yaml.filename()).isEqualTo("oea-metamodel-acme-corp-" + date + ".yaml");
		assertThat(json.filename()).isEqualTo("oea-metamodel-acme-corp-" + date + ".json");
		assertThat(yaml.contentType()).isEqualTo("application/yaml");
		assertThat(json.contentType()).isEqualTo("application/json");
	}

	@Test
	void theYamlStartsWithACommentNamingInstanceTimeAndVersion() {
		String yaml = text(MetamodelExportFiles.file(export("yaml", Instant.parse("2026-12-29T10:15:30Z"))));

		assertThat(yaml.lines().findFirst().orElseThrow()).isEqualTo(
				"# OEA metamodel export | instance: acme-corp | exported: 2026-12-29T10:15:30Z | oea-version: 1.2.3");
		assertThat(yaml).doesNotContain("---");
	}

	@Test
	void aLineBreakInTheVersionCannotEndTheComment() {
		Export export = new Export("yaml", "all", Instant.parse("2026-12-29T10:15:30Z"), "1.0\nevil: true",
				"acme-corp", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
				new OrganizationModels.Parts(null, null, null, null, null, null),
				new LineageModels.Parts(null, null, null, null, null), noContinuum(), List.of(), new TreeMap<>(),
				new TreeMap<>());

		String yaml = text(MetamodelExportFiles.file(export));

		assertThat(yaml.lines().filter((line) -> line.startsWith("#"))).hasSize(1);
		assertThat(yaml.lines().findFirst().orElseThrow()).endsWith("oea-version: 1.0 evil: true");
	}

	@Test
	void yamlAndJsonHoldTheSameData() {
		Export export = withTexts("yaml");

		JsonNode yaml = YAMLMapper.shared().readTree(MetamodelExportFiles.file(export).body());
		JsonNode json = JsonMapper.shared().readTree(MetamodelExportFiles.file(withTexts("json")).body());

		assertThat(yaml).isEqualTo(json);
		assertThat(yaml.path("metatypes").get(0).path("name").asString()).isEqualTo("No");
	}

	/** texts a YAML reader could take for a boolean, a number, a date, a comment or a mapping, and umlauts */
	@ParameterizedTest
	@ValueSource(strings = { "No", "yes", "on", "null", "~", "1.0", "010", "1e3", "0x1F", "2026-01-01",
			"2026-01-01T10:00:00Z", "#not a comment", "a: b", "- item", "\"quoted\"", "'single'", "line\nbreak",
			"tab\there", "Größe für Äpfel", " leading", "trailing ", "" })
	void textsStayTextsInYaml(String value) {
		Export export = withName(value);

		JsonNode yaml = YAMLMapper.shared().readTree(MetamodelExportFiles.file(export).body());
		JsonNode json = JsonMapper.shared().readTree(MetamodelExportFiles.file(withName(value, "json")).body());

		JsonNode name = yaml.path("metatypes").get(0).path("name");
		assertThat(name.isString()).as("read as a text: " + name).isTrue();
		assertThat(name.asString()).isEqualTo(value);
		assertThat(yaml).isEqualTo(json);
	}

	@Test
	void everyYamlStringIsQuoted() {
		String yaml = text(MetamodelExportFiles.file(withTexts("yaml")));

		assertThat(yaml).contains("value: \"1.0\"").contains("name: \"No\"").contains("defaultValue: \"2026-01-01\"");
		assertThat(yaml).doesNotContain("value: 1.0").doesNotContain("name: No\n");
	}

	@Test
	void numbersAndBooleansStayNumbersAndBooleans() {
		JsonNode yaml = YAMLMapper.shared().readTree(MetamodelExportFiles.file(withTexts("yaml")).body());

		JsonNode type = yaml.path("metatypes").get(0);
		assertThat(type.path("sortOrder").isInt()).isTrue();
		assertThat(type.path("isConnection").isBoolean()).isTrue();
		assertThat(type.path("propertyMappings").get(0).path("validFrom").asString()).isEqualTo("2026-01-01");
	}

	@Test
	void theKeysHaveTheOrderOfTheSchemaAndAbsentOptionalFieldsAreLeftOut() {
		JsonNode json = JsonMapper.shared().readTree(MetamodelExportFiles.file(withTexts("json")).body());

		assertThat(json.propertyNames()).containsExactly("format", "formatVersion", "exportedAt", "oeaVersion",
				"sourceInstance", "content", "packages", "architectureLayers", "propertyCategories",
				"propertyDefinitions", "metatypes", "viewpoints", "packageAdditions", "mandatoryConnections", "organizationModel",
				"lineageModel", "continuumModel", "documentCollections", "organizationI18nBundles", "i18nBundles");
		JsonNode type = json.path("metatypes").get(0);
		assertThat(type.propertyNames()).containsExactly("id", "name", "isConnection", "isComposition",
				"mentionableBeforeGoLive", "sortOrder", "scope", "connectionConstraints", "propertyMappings");
		assertThat(json.path("organizationModel").isObject()).isTrue();
		assertThat(json.path("organizationModel")).isEmpty();
	}

	@Test
	void withoutPackageLabelsTheBundleIsLeftOutAndEmptyListsArePresent() {
		Export export = new Export("json", "organization", Instant.parse("2026-12-29T10:15:30Z"), "1.2.3",
				"acme-corp", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
				new OrganizationModels.Parts(null, null, null, null, null, null),
				new LineageModels.Parts(null, null, null, null, null), noContinuum(), List.of(), null,
				new TreeMap<>());

		JsonNode json = JsonMapper.shared().readTree(MetamodelExportFiles.file(export).body());

		assertThat(json.has("i18nBundles")).isFalse();
		for (String list : List.of("packages", "architectureLayers", "propertyCategories", "propertyDefinitions",
				"metatypes", "viewpoints", "packageAdditions", "documentCollections")) {
			assertThat(json.path(list).isArray()).as(list).isTrue();
			assertThat(json.path(list)).as(list).isEmpty();
		}
		assertThat(json.path("organizationI18nBundles").isObject()).isTrue();
		assertThat(json.path("content").asString()).isEqualTo("organization");
	}

	@Test
	void theFileReadsBackIntoTheGeneratedModel() {
		Export export = withTexts("yaml");

		MetamodelExport fromYaml = YAMLMapper.shared()
			.readValue(MetamodelExportFiles.file(export).body(), MetamodelExport.class);
		MetamodelExport fromJson = JsonMapper.shared()
			.readValue(MetamodelExportFiles.file(withTexts("json")).body(), MetamodelExport.class);

		assertThat(fromYaml).isEqualTo(fromJson);
		assertThat(fromYaml.getFormat()).isEqualTo("oea-metamodel-export");
		assertThat(fromYaml.getFormatVersion()).isEqualTo("1.0");
		assertThat(fromYaml.getPackages()).extracting("packageId", "version").containsExactly(
				org.assertj.core.groups.Tuple.tuple("oea-starter-togaf-classic", "1.0.0"));
		assertThat(fromYaml.getDocumentCollections().get(0).getTranslations().get(0).getName()).isEqualTo("Größe");
		assertThat(fromYaml.getI18nBundles()).containsKey("de");
	}

	private static String text(MetamodelExportFiles.File file) {
		return new String(file.body(), StandardCharsets.UTF_8);
	}

	private static ContinuumModels.Parts noContinuum() {
		return new ContinuumModels.Parts(null, null, null, null, null, null, null, null, null, null, null, null, null,
				null, null, null, null, null, null, null, null, null, null, null, null, null);
	}

	private static Export export(String format, Instant time) {
		return new Export(format, "all", time, "1.2.3", "acme-corp", List.of(), List.of(), List.of(), List.of(),
				List.of(), List.of(), List.of(), List.of(), new OrganizationModels.Parts(null, null, null, null, null, null),
				new LineageModels.Parts(null, null, null, null, null), noContinuum(), List.of(), new TreeMap<>(),
				new TreeMap<>());
	}

	private static Export withName(String name) {
		return withName(name, "yaml");
	}

	private static Export withName(String name, String format) {
		Metatype type = new Metatype(TYPE, name, null, false, false, false, null, null, 3, List.of(), List.of(), OWN);
		return new Export(format, "all", Instant.parse("2026-12-29T10:15:30Z"), "1.2.3", "acme-corp", List.of(),
				List.of(), List.of(), List.of(), List.of(type), List.of(), List.of(), List.of(),
				new OrganizationModels.Parts(null, null, null, null, null, null),
				new LineageModels.Parts(null, null, null, null, null), noContinuum(), List.of(), new TreeMap<>(),
				new TreeMap<>());
	}

	private static Export withTexts(String format) {
		Property status = new Property(PROPERTY, "Status", "enum", null, null, null, null, null, null,
				List.of(new EnumValue(UUID.fromString("00000000-0000-4000-8000-000000000003"), "1.0", 1)), OWN);
		Mapping mapping = new Mapping(UUID.fromString("00000000-0000-4000-8000-000000000004"), PROPERTY, "optional",
				LocalDate.parse("2026-01-01"), 0, "2026-01-01");
		Metatype type = new Metatype(TYPE, "No", null, false, false, false, null, null, 3, List.of(), List.of(mapping),
				OWN);
		DocumentCollection collection = new DocumentCollection(UUID.fromString("00000000-0000-4000-8000-000000000005"),
				"Notes", "", "en", false, List.of(TYPE), List.of(new Chapter("intro", "Introduction", "", 0)),
				List.of(new CollectionTranslation("de", "Größe", null, List.of())));
		Map<String, Map<String, String>> labels = new TreeMap<>();
		labels.put("de", new TreeMap<>(Map.of("metatype." + TYPE + ".name", "Nein")));
		return new Export(format, "all", Instant.parse("2026-12-29T10:15:30Z"), "1.2.3", "acme-corp",
				List.of(new PackageRef("oea-starter-togaf-classic", "1.0.0", "OEA")), List.of(), List.of(), List.of(status),
				List.of(type), List.of(), List.of(), List.of(), new OrganizationModels.Parts(null, null, null, null, null, null),
				new LineageModels.Parts(null, null, null, null, null), noContinuum(), List.of(collection), labels,
				new TreeMap<>());
	}

}
