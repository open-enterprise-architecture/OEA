package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Task 3.7 of us-033-metamodel-file-import: an export imported again restores the own content completely. Own content
 * of every kind is built, exported, deleted and imported from the file; the export of the result equals the first one
 * apart from the head, in YAML and JSON and for both contents.
 */
class MetamodelFileRoundTripTests extends MetamodelFileImportBase {

	/** The ids of what a test built, so that it can delete it. */
	private record Own(List<UUID> metatypes, List<UUID> properties, List<UUID> categories, List<UUID> layers,
			List<UUID> viewpoints, List<UUID> collections, UUID additionMapping) {
	}

	private Own build(String suffix) {
		UUID application = idOf("metatypes", "Application Component");
		UUID status = idOf("property_definitions", "Status");
		UUID layer = layer("Own Layer " + suffix, 90);
		renumberLayers();
		UUID category = category("Own Category " + suffix, 90);
		UUID text = property("Own Text " + suffix, "string");
		this.jdbc.update("UPDATE property_definitions SET category_id = ?, max_length = 80, pattern = '^[a-z]+$' WHERE id = ?",
				category, text);
		UUID choice = property("Own Choice " + suffix, "enum");
		UUID first = enumValue(choice, "alpha " + suffix, 1);
		UUID second = enumValue(choice, "beta " + suffix, 2);
		UUID number = property("Own Number " + suffix, "integer");
		this.jdbc.update("UPDATE property_definitions SET min_value = 1, max_value = 99 WHERE id = ?", number);
		UUID base = metatype("Own Base " + suffix, false, null);
		UUID type = metatype("Own Type " + suffix, false, application);
		this.jdbc.update("UPDATE metatypes SET architecture_layer_id = ?, abbreviation = 'OT', sort_order = 5 WHERE id = ?",
				layer, type);
		UUID link = metatype("Own Link " + suffix, true, null);
		this.jdbc.update("INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id) "
				+ "VALUES (?, 'source', ?), (?, 'target', ?)", link, application, link, type);
		mapping(type, text, "mandatory", LocalDate.parse("2026-01-01"), "organization");
		UUID withDefault = mapping(type, choice, "optional", LocalDate.parse("2026-02-01"), "organization");
		this.jdbc.update("UPDATE metatype_property_mappings SET default_value_enum = ? WHERE id = ?", "alpha " + suffix,
				withDefault);
		mapping(type, number, "warning", LocalDate.parse("2999-01-01"), "organization");
		// a property of its own: the type is based on Application Component and may not map the same one
		UUID added = property("Own Addition " + suffix, "integer");
		UUID addition = mapping(application, added, "optional", LocalDate.parse("2026-03-01"), "organization");
		UUID viewpoint = viewpoint("Own Viewpoint " + suffix);
		this.jdbc.update("UPDATE viewpoints SET description = 'Shows it', ask_new_parent = true WHERE id = ?", viewpoint);
		this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?), (?, ?)", viewpoint,
				type, viewpoint, application);
		this.jdbc.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES (?, ?)", viewpoint,
				link);
		this.jdbc.update("INSERT INTO viewpoint_mappings (viewpoint_id, metatype_id, notation_element) "
				+ "VALUES (?, ?, 'generic:Box')", viewpoint, type);
		this.jdbc.update("INSERT INTO viewpoint_sizes (viewpoint_id, metatype_id, width_pt, height_pt) VALUES (?, ?, 120, 40)",
				viewpoint, type);
		UUID collection = collection("Own Notes " + suffix, "en", false);
		this.jdbc.update("UPDATE document_collections SET description = 'For all' WHERE id = ?", collection);
		this.jdbc.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES (?, ?)",
				collection, type);
		UUID chapter = chapter(collection, "intro", "Intro", "Write the intro", 0);
		chapter(collection, "end", "End", "Write the end", 1);
		UUID archived = collection("Own Old Notes " + suffix, "de", true);
		label("document_collection", collection, "de", "name", "Eigene Notizen " + suffix);
		label("document_chapter", chapter, "fr", "prompt", "Ecrire");
		label("metatype", type, "de", "name", "Eigener Typ " + suffix);
		label("property_def", text, "de", "label", "Eigener Text " + suffix);
		label("enum_value", first, "de", "label", "Erster " + suffix);
		label("property_category", category, "de", "name", "Eigene Kategorie " + suffix);
		label("architecture_layer", layer, "de", "name", "Eigene Ebene " + suffix);
		label("metatype", application, "de", "name", "Eigene Komponente " + suffix);
		return new Own(List.of(type, link, base), List.of(text, choice, number, added), List.of(category), List.of(layer),
				List.of(viewpoint), List.of(collection, archived), addition);
	}

	private void remove(Own own) {
		own.collections().forEach((id) -> {
			this.jdbc.update("DELETE FROM i18n_entries WHERE entity_id IN (SELECT id FROM document_chapter_templates WHERE collection_id = ?)", id);
			this.jdbc.update("DELETE FROM document_collections WHERE id = ?", id);
		});
		own.viewpoints().forEach((id) -> this.jdbc.update("DELETE FROM viewpoints WHERE id = ?", id));
		this.jdbc.update("DELETE FROM metatype_property_mappings WHERE id = ?", own.additionMapping());
		own.metatypes().forEach((id) -> {
			this.jdbc.update("DELETE FROM metatype_property_mappings WHERE metatype_id = ?", id);
			this.jdbc.update("DELETE FROM metatype_connection_constraints WHERE metatype_id = ?", id);
		});
		own.metatypes().reversed().forEach((id) -> this.jdbc.update("DELETE FROM metatypes WHERE id = ?", id));
		own.properties().forEach((id) -> {
			this.jdbc.update("DELETE FROM property_enum_values WHERE property_def_id = ?", id);
			this.jdbc.update("DELETE FROM property_definitions WHERE id = ?", id);
		});
		own.categories().forEach((id) -> this.jdbc.update("DELETE FROM property_categories WHERE id = ?", id));
		own.layers().forEach((id) -> this.jdbc.update("DELETE FROM architecture_layers WHERE id = ?", id));
		renumberLayers();
		this.jdbc.update("DELETE FROM i18n_entries WHERE scope = 'organization' AND entity_id NOT IN (SELECT id FROM metatypes "
				+ "UNION SELECT id FROM property_definitions UNION SELECT id FROM property_enum_values UNION SELECT id "
				+ "FROM property_categories UNION SELECT id FROM architecture_layers UNION SELECT id FROM document_collections "
				+ "UNION SELECT id FROM document_chapter_templates)");
	}

	/** the file without the head: the time of the export and the line that names it */
	private static JsonNode withoutHead(byte[] file, boolean yaml) {
		JsonNode tree = yaml ? yaml(file) : JsonMapper.shared().readTree(file);
		((ObjectNode) tree).remove("exportedAt");
		return tree;
	}

	@ParameterizedTest
	@CsvSource({ "yaml,all", "json,all", "yaml,organization", "json,organization" })
	void anExportImportedAgainRestoresTheOwnContentCompletely(String format, String content) {
		Own own = build(unique());
		try {
			byte[] file = exported(format, content);
			JsonNode before = withoutHead(file, "yaml".equals(format));
			String name = "export." + format;

			// the file and the instance agree: nothing to import
			JsonNode same = json(preview(name, file));
			assertThat(same.path("counts").path("new").asInt()).isZero();
			assertThat(same.path("counts").path("changed").asInt()).isZero();
			assertThat(same.path("counts").path("blocked").asInt()).isZero();

			remove(own);
			JsonNode gone = json(preview(name, file));
			assertThat(gone.path("counts").path("blocked").asInt()).as(gone.toString()).isZero();
			assertThat(gone.path("counts").path("new").asInt()).isPositive();

			MvcTestResult result = importAll(name, file);
			assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);

			JsonNode after = withoutHead(exported(format, content), "yaml".equals(format));
			assertThat(difference(before, after)).isEmpty();
			JsonNode again = json(preview(name, file));
			assertThat(again.path("counts").path("new").asInt()).isZero();
			assertThat(again.path("counts").path("changed").asInt()).isZero();
		}
		finally {
			remove(own);
		}
	}

	/** the first elements that differ, by section and ID, or an empty text */
	private static String difference(JsonNode expected, JsonNode actual) {
		StringBuilder result = new StringBuilder();
		java.util.Set<String> names = new java.util.TreeSet<>();
		expected.propertyNames().forEach(names::add);
		actual.propertyNames().forEach(names::add);
		for (String name : names) {
			JsonNode left = expected.path(name);
			JsonNode right = actual.path(name);
			if (left.equals(right)) {
				continue;
			}
			if (left.isArray() && right.isArray()) {
				for (int i = 0; i < Math.max(left.size(), right.size()); i++) {
					if (!left.path(i).equals(right.path(i))) {
						result.append(name).append('[').append(i).append("] expected ").append(left.path(i))
							.append(" but was ").append(right.path(i)).append('\n');
						break;
					}
				}
			}
			else {
				result.append(name).append(" expected ").append(left).append(" but was ").append(right).append('\n');
			}
		}
		return result.toString();
	}

}
