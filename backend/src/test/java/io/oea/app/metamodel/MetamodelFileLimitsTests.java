package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The limits of the fields and lists of a metamodel file (task 3.4 of us-033-metamodel-file-import): for each limit the
 * last valid value is previewed and the first invalid one is rejected with 422 naming the field and its line.
 */
class MetamodelFileLimitsTests extends MetamodelFileImportBase {

	private ObjectNode tree() {
		return (ObjectNode) JsonMapper.shared().readTree(exported("json", "organization"));
	}

	private MvcTestResult preview(ObjectNode file) {
		return preview("limits.json", JsonMapper.shared().writeValueAsBytes(file));
	}

	private static ObjectNode add(ObjectNode file, String list) {
		return ((ArrayNode) file.get(list)).addObject();
	}

	private static ObjectNode type(ObjectNode file) {
		ObjectNode type = add(file, "metatypes");
		type.put("id", UUID.randomUUID().toString()).put("name", "T " + UUID.randomUUID()).put("isConnection", false)
			.put("isComposition", false).put("mentionableBeforeGoLive", false).put("sortOrder", 0)
			.put("scope", "organization");
		type.putArray("connectionConstraints");
		type.putArray("propertyMappings");
		return type;
	}

	private static String text(int length, String prefix) {
		return prefix + "x".repeat(length - prefix.length());
	}

	/** field, maximum: the pointer of the field starts with the list of the element */
	@ParameterizedTest
	@CsvSource({ "layer.name,100", "category.name,100", "property.name,100", "enumValue.value,100",
			"metatype.name,100", "metatype.abbreviation,10", "viewpoint.name,255", "viewpoint.description,1000",
			"collection.name,200", "collection.description,2000", "chapter.title,200", "chapter.prompt,2000",
			"chapter.chapterId,60", "mapping.defaultValue,2000", "translation.name,200",
			"translation.description,2000", "chapterTranslation.title,200", "chapterTranslation.prompt,2000" })
	void aFieldOfTheMaximumLengthIsPreviewedAndOneCharacterMoreIsRejected(String field, int maximum) {
		assertThat(preview(withField(field, maximum)).getResponse().getStatus()).isEqualTo(200);

		MvcTestResult tooLong = preview(withField(field, maximum + 1));

		assertThat(tooLong.getResponse().getStatus()).as(() -> content(tooLong)).isEqualTo(422);
		JsonNode problem = JsonMapper.shared().readTree(tooLong.getResponse().getContentAsByteArray());
		assertThat(problem.path("errors")).hasSize(1);
		assertThat(problem.path("errors").get(0).path("field").asString()).endsWith("/" + field.substring(field.indexOf('.') + 1));
		assertThat(problem.path("errors").get(0).path("line").isNumber()).isTrue();
	}

	private ObjectNode withField(String field, int length) {
		ObjectNode file = tree();
		String value = text(length, "");
		switch (field) {
			case "layer.name" -> add(file, "architectureLayers").put("id", UUID.randomUUID().toString())
				.put("name", value).put("sortOrder", 0).put("scope", "organization");
			case "category.name" -> add(file, "propertyCategories").put("id", UUID.randomUUID().toString())
				.put("name", value).put("sortOrder", 0).put("scope", "organization");
			case "property.name" -> property(file, value, "string");
			case "enumValue.value" -> ((ArrayNode) property(file, "Enum " + UUID.randomUUID(), "enum").get("enumValues"))
				.addObject().put("id", UUID.randomUUID().toString()).put("value", value).put("sortOrder", 0);
			case "metatype.name" -> type(file).put("name", value);
			case "metatype.abbreviation" -> type(file).put("abbreviation", value);
			case "viewpoint.name" -> viewpoint(file).put("name", value);
			case "viewpoint.description" -> viewpoint(file).put("description", value);
			case "collection.name" -> collection(file).put("name", value);
			case "collection.description" -> collection(file).put("description", value);
			case "chapter.title" -> chapter(file).put("title", value);
			case "chapter.prompt" -> chapter(file).put("prompt", value);
			case "chapter.chapterId" -> chapter(file).put("chapterId", value);
			case "mapping.defaultValue" -> {
				ObjectNode property = property(file, "Default " + UUID.randomUUID(), "string");
				ObjectNode mapped = type(file);
				((ArrayNode) mapped.get("propertyMappings")).addObject().put("id", UUID.randomUUID().toString())
					.put("propertyDefinitionId", property.path("id").asString()).put("necessity", "optional")
					.put("validFrom", "2026-01-01").put("sortOrder", 0).put("defaultValue", value);
			}
			case "translation.name" -> translation(file).put("name", value);
			case "translation.description" -> translation(file).put("description", value);
			case "chapterTranslation.title" -> chapterTranslation(file).put("title", value);
			case "chapterTranslation.prompt" -> chapterTranslation(file).put("prompt", value);
			default -> throw new IllegalArgumentException(field);
		}
		return file;
	}

	private static ObjectNode property(ObjectNode file, String name, String dataType) {
		ObjectNode property = add(file, "propertyDefinitions");
		property.put("id", UUID.randomUUID().toString()).put("name", name).put("dataType", dataType)
			.put("scope", "organization");
		property.putArray("enumValues");
		return property;
	}

	private ObjectNode viewpoint(ObjectNode file) {
		ObjectNode type = type(file);
		ObjectNode viewpoint = add(file, "viewpoints");
		viewpoint.put("id", UUID.randomUUID().toString()).put("name", "V " + UUID.randomUUID()).put("notation", "generic")
			.put("scope", "organization").put("defaultRouting", "orthogonal");
		viewpoint.putArray("metatypeIds").add(type.path("id").asString());
		viewpoint.putArray("connectionTypeIds");
		viewpoint.putArray("mappings");
		viewpoint.putArray("sizes");
		return viewpoint;
	}

	private static ObjectNode collection(ObjectNode file) {
		ObjectNode collection = add(file, "documentCollections");
		collection.put("id", UUID.randomUUID().toString()).put("name", "C " + UUID.randomUUID()).put("description", "")
			.put("baseLocale", "en").put("archived", false);
		collection.putArray("metatypeIds");
		collection.putArray("chapters");
		collection.putArray("translations");
		return collection;
	}

	private static ObjectNode chapter(ObjectNode file) {
		return ((ArrayNode) collection(file).get("chapters")).addObject().put("chapterId", "one").put("title", "One")
			.put("prompt", "p").put("position", 0);
	}

	private static ObjectNode translation(ObjectNode file) {
		ObjectNode translation = ((ArrayNode) collection(file).get("translations")).addObject().put("locale", "de");
		translation.putArray("chapters");
		return translation;
	}

	private static ObjectNode chapterTranslation(ObjectNode file) {
		ObjectNode collection = collection(file);
		((ArrayNode) collection.get("chapters")).addObject().put("chapterId", "one").put("title", "One")
			.put("prompt", "p").put("position", 0);
		ObjectNode translation = ((ArrayNode) collection.get("translations")).addObject().put("locale", "de");
		translation.putArray("chapters");
		return ((ArrayNode) translation.get("chapters")).addObject().put("chapterId", "one");
	}

	/** a label of the organization has at most 200 characters, a locale is one of the four */
	@ParameterizedTest
	@CsvSource({ "200,200", "201,422" })
	void aLabelHasAtMost200Characters(int length, int status) {
		ObjectNode file = tree();
		ObjectNode type = type(file);
		ObjectNode bundles = (ObjectNode) file.get("organizationI18nBundles");
		if (bundles == null) {
			bundles = file.putObject("organizationI18nBundles");
		}
		bundles.withObject("/de").put("metatype." + type.path("id").asString() + ".name", text(length, ""));

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
	}

	/** the head of an export and nothing else */
	private ObjectNode empty() {
		ObjectNode file = tree();
		for (String list : java.util.List.of("packages", "architectureLayers", "propertyCategories", "propertyDefinitions",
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

	private static void categories(ObjectNode file, int count) {
		ArrayNode categories = (ArrayNode) file.get("propertyCategories");
		for (int i = 0; i < count; i++) {
			categories.addObject().put("id", UUID.randomUUID().toString()).put("name", "Bulk " + i).put("sortOrder", 0)
				.put("scope", "organization");
		}
	}

	private static void layers(ObjectNode file, int count) {
		ArrayNode layers = (ArrayNode) file.get("architectureLayers");
		for (int i = 0; i < count; i++) {
			layers.addObject().put("id", UUID.randomUUID().toString()).put("name", "Bulk Layer " + i).put("sortOrder", i)
				.put("scope", "organization");
		}
	}

	/** per list 10,000 elements are accepted and 10,001 rejected */
	@ParameterizedTest
	@CsvSource({ "10000,200", "10001,422" })
	void aListHasAtMost10000Elements(int count, int status) {
		ObjectNode file = empty();
		categories(file, count);

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		if (status == 422) {
			assertThat(content(result)).contains("/propertyCategories");
		}
	}

	/** the list of layers has at most 20 elements in the file */
	@ParameterizedTest
	@CsvSource({ "20,200", "21,422" })
	void aFileHasAtMost20Layers(int count, int status) {
		ObjectNode file = empty();
		layers(file, count);

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
	}

	/** a file of 10,000 entries is previewed and one of 10,001 is rejected */
	@ParameterizedTest
	@CsvSource({ "0,200", "1,422" })
	void aFileHasAtMost10000Entries(int layers, int status) {
		ObjectNode file = empty();
		categories(file, 10_000);
		layers(file, layers);

		MvcTestResult result = preview(file);

		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		if (status == 422) {
			assertThat(content(result)).contains("TOO_MANY_ENTRIES");
		}
	}

}
