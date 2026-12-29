package io.oea.core.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.core.metamodel.MetamodelExportStore.MappingRow;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * The reads of the export of the metamodel (us-078-metamodel-export, design D2, D4, D9) against a migrated database on
 * the runtime role: what is read with its origin, what is left out (retired properties, the metatypes of a solution
 * extension, references that lead to them) and the order.
 */
class MetamodelExportStoreTests {

	private static final UUID INSTANCE = MetamodelConfigurationStore.INSTANCE;

	private static OeaDatabase postgres;

	private static JdbcTemplate owner;

	private static MetamodelExportStore store;

	private static long person;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		owner = new JdbcTemplate(new SingleConnectionDataSource(OeaDatabases.asSuperuser(postgres), true));
		store = new MetamodelExportStore(
				new JdbcTemplate(new SingleConnectionDataSource(OeaDatabases.asRole(postgres, "oea_app"), true)));
		person = owner.queryForObject("INSERT INTO persons (name, email) VALUES ('Kurt', ?) RETURNING id", Long.class,
				"kurt-" + UUID.randomUUID() + "@example.org");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void layersAndCategoriesCarryTheirOrigin() {
		UUID own = layer("Zeta Layer", 2, null);
		UUID imported = layer("alpha layer", 1, "togaf");
		UUID category = category("Cost", null);
		UUID packaged = category("Basics", "togaf");

		assertThat(store.layers()).filteredOn((row) -> row.id().equals(own) || row.id().equals(imported))
			.extracting("name", "scope", "packageId", "packageVersion")
			.containsExactly(org.assertj.core.groups.Tuple.tuple("alpha layer", "imported", "togaf", "1.0"),
					org.assertj.core.groups.Tuple.tuple("Zeta Layer", "organization", null, null));
		assertThat(store.categories()).filteredOn((row) -> row.id().equals(category) || row.id().equals(packaged))
			.extracting("name", "scope", "packageId")
			.containsExactly(org.assertj.core.groups.Tuple.tuple("Basics", "imported", "togaf"),
					org.assertj.core.groups.Tuple.tuple("Cost", "organization", null));
	}

	@Test
	void retiredPropertiesAndTheirValuesAndMappingsAreLeftOut() {
		UUID active = property("Active Status", "enum");
		UUID retired = property("Retired Status", "enum");
		UUID type = metatype("Mapped Kind", INSTANCE, "organization");
		enumValue(active, "planned", 1);
		enumValue(active, "active", 2);
		enumValue(retired, "gone", 1);
		mapping(type, active, "mandatory", "2026-01-01", "organization");
		mapping(type, retired, "optional", "2026-01-01", "organization");
		owner.update("UPDATE property_definitions SET retired_at = now() WHERE id = ?", retired);

		assertThat(store.properties()).extracting("id").contains(active).doesNotContain(retired);
		assertThat(store.enumValues()).filteredOn((row) -> row.propertyId().equals(active))
			.extracting("value")
			.containsExactly("planned", "active");
		assertThat(store.enumValues()).extracting("propertyId").doesNotContain(retired);
		assertThat(store.mappings()).filteredOn((row) -> row.metatypeId().equals(type))
			.extracting("propertyId")
			.containsExactly(active);
	}

	@Test
	void theMetatypesOfASolutionExtensionAndWhatReferencesOnlyThemAreLeftOut() {
		UUID element = metatype("Plain Element", INSTANCE, "organization");
		UUID connection = metatype("Plain Link", INSTANCE, "organization");
		UUID extension = metatype("Extension Cloud", extensionConfig(), "organization");
		UUID property = property("Extension Property", "string");
		owner.update("""
				INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id)
				VALUES (?, 'source', ?), (?, 'target', ?)""", connection, element, connection, extension);
		mapping(extension, property, "optional", "2026-01-01", "organization");
		UUID viewpoint = viewpoint("Extension Viewpoint", null);
		owner.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?), (?, ?)", viewpoint,
				element, viewpoint, extension);
		owner.update("INSERT INTO viewpoint_mappings (viewpoint_id, metatype_id, notation_element) VALUES (?, ?, 'x')",
				viewpoint, extension);
		UUID collection = collection("Extension Collection");
		owner.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES (?, ?), (?, ?)",
				collection, element, collection, extension);

		assertThat(store.metatypes()).extracting("id").contains(element, connection).doesNotContain(extension);
		assertThat(store.constraints()).filteredOn((row) -> row.metatypeId().equals(connection))
			.extracting("direction", "allowedMetatypeId")
			.containsExactly(org.assertj.core.groups.Tuple.tuple("source", element));
		assertThat(store.mappings()).extracting("metatypeId").doesNotContain(extension);
		assertThat(store.viewpointMetatypes()).filteredOn((row) -> row.ownerId().equals(viewpoint))
			.extracting("metatypeId")
			.containsExactly(element);
		assertThat(store.viewpointMappings()).extracting("viewpointId").doesNotContain(viewpoint);
		assertThat(store.collectionMetatypes()).filteredOn((row) -> row.ownerId().equals(collection))
			.extracting("metatypeId")
			.containsExactly(element);
	}

	@Test
	void mappingsCarryPastAndFutureEntriesAndTheTextFormOfTheirDefault() {
		UUID type = metatype("Dated Kind", INSTANCE, "organization");
		UUID status = property("Dated Status", "string");
		UUID count = property("Dated Count", "integer");
		UUID flag = property("Dated Flag", "boolean");
		UUID day = property("Dated Day", "date");
		UUID choice = property("Dated Choice", "enum");
		UUID reference = property("Dated Reference", "string");
		mapping(type, status, "optional", "2026-01-01", "organization");
		mapping(type, status, "mandatory", "2027-03-01", "organization");
		defaultOf(mapping(type, count, "optional", "2026-01-01", "organization"), "default_value_int", 42L);
		defaultOf(mapping(type, flag, "optional", "2026-01-01", "organization"), "default_value_bool", false);
		defaultOf(mapping(type, day, "optional", "2026-01-01", "organization"), "default_value_date",
				LocalDate.parse("2026-06-30"));
		defaultOf(mapping(type, choice, "optional", "2026-01-01", "organization"), "default_value_enum", "planned");
		defaultOf(mapping(type, reference, "optional", "2026-01-01", "organization"), "default_value_text", "No");
		mapping(type, property("Dated Plain", "string"), "warning", "2026-01-01", "imported");

		List<MappingRow> rows = store.mappings().stream().filter((row) -> row.metatypeId().equals(type)).toList();

		assertThat(rows).filteredOn((row) -> row.propertyId().equals(status))
			.extracting("validFrom", "necessity")
			.containsExactly(org.assertj.core.groups.Tuple.tuple(LocalDate.parse("2026-01-01"), "optional"),
					org.assertj.core.groups.Tuple.tuple(LocalDate.parse("2027-03-01"), "mandatory"));
		assertThat(defaultOf(rows, count)).isEqualTo("42");
		assertThat(defaultOf(rows, flag)).isEqualTo("false");
		assertThat(defaultOf(rows, day)).isEqualTo("2026-06-30");
		assertThat(defaultOf(rows, choice)).isEqualTo("planned");
		assertThat(defaultOf(rows, reference)).isEqualTo("No");
		assertThat(defaultOf(rows, status)).isNull();
		assertThat(rows).extracting("scope").contains("organization", "imported");
		// ordered by property ID, then start date
		assertThat(rows.stream().map((row) -> row.propertyId().toString()).toList()).isSorted();
	}

	@Test
	void aDefaultThatReferencesAnEntityIsNotRead() {
		UUID type = metatype("Reference Default Kind", INSTANCE, "organization");
		UUID property = property("Reference Default", "string");
		UUID id = mapping(type, property, "optional", "2026-01-01", "organization");
		// one of the six default columns is set at most; an entity reference is not exported
		owner.update("UPDATE metatype_property_mappings SET default_value_ref = 7 WHERE id = ?", id);

		assertThat(defaultOf(store.mappings().stream().filter((row) -> row.id().equals(id)).toList(), property))
			.isNull();
	}

	@Test
	void viewpointsCarryTheirOriginTypesMappingsAndSizes() {
		UUID element = metatype("Viewpoint Element", INSTANCE, "organization");
		UUID connection = metatype("Viewpoint Link", INSTANCE, "organization");
		UUID own = viewpoint("Own Viewpoint", null);
		UUID packaged = viewpoint("Packaged Viewpoint", "togaf");
		owner.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", own, element);
		owner.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES (?, ?)", own,
				connection);
		owner.update("""
				INSERT INTO viewpoint_mappings (viewpoint_id, metatype_id, notation_element, visual_hint)
				VALUES (?, ?, 'generic:Box', '#aabbcc')""", own, element);
		owner.update("""
				INSERT INTO viewpoint_sizes (viewpoint_id, metatype_id, width_pt, height_pt) VALUES (?, ?, 90, 30)""",
				own, element);
		owner.update("INSERT INTO viewpoint_sizes (viewpoint_id, metatype_id, length_pt) VALUES (?, ?, 120)", own,
				connection);

		assertThat(store.viewpoints()).filteredOn((row) -> row.id().equals(own) || row.id().equals(packaged))
			.extracting("name", "packageId", "defaultRouting", "askNewParent")
			.containsExactly(org.assertj.core.groups.Tuple.tuple("Own Viewpoint", null, "orthogonal", null),
					org.assertj.core.groups.Tuple.tuple("Packaged Viewpoint", "togaf", "orthogonal", null));
		assertThat(store.viewpointMetatypes()).filteredOn((row) -> row.ownerId().equals(own))
			.extracting("metatypeId")
			.containsExactly(element);
		assertThat(store.viewpointConnectionTypes()).filteredOn((row) -> row.ownerId().equals(own))
			.extracting("metatypeId")
			.containsExactly(connection);
		assertThat(store.viewpointMappings()).filteredOn((row) -> row.viewpointId().equals(own))
			.extracting("notationElement", "visualHint")
			.containsExactly(org.assertj.core.groups.Tuple.tuple("generic:Box", "#aabbcc"));
		assertThat(store.viewpointSizes()).filteredOn((row) -> row.viewpointId().equals(own))
			.extracting("width", "height", "length")
			.containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple(90, 30, null),
					org.assertj.core.groups.Tuple.tuple(null, null, 120));
	}

	@ParameterizedTest
	@CsvSource({ "metatype, name", "property_category, name", "property_def, label", "enum_value, label",
			"architecture_layer, name", "document_collection, description", "document_chapter, prompt" })
	void labelsOfTheMetamodelElementsAndTheDocumentCollectionsAreRead(String entityType, String field) {
		UUID id = UUID.randomUUID();
		owner.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
				VALUES (?, ?, 'de', ?, 'Text', 'organization')""", entityType, id, field);

		assertThat(store.labels()).filteredOn((row) -> row.entityId().equals(id))
			.extracting("locale", "entityType", "field", "value")
			.containsExactly(org.assertj.core.groups.Tuple.tuple("de", entityType, field, "Text"));
	}

	@Test
	void labelsKeepTheScopeAndThePackage() {
		UUID id = UUID.randomUUID();
		owner.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope, package_id)
				VALUES ('metatype', ?, 'de', 'name', 'Paket', 'imported', 'togaf')""", id);
		owner.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
				VALUES ('metatype', ?, 'de', 'name', 'Eigen', 'organization')""", id);

		assertThat(store.labels()).filteredOn((row) -> row.entityId().equals(id))
			.extracting("scope", "packageId", "value")
			.containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("imported", "togaf", "Paket"),
					org.assertj.core.groups.Tuple.tuple("organization", null, "Eigen"));
	}

	private static String defaultOf(List<MappingRow> rows, UUID property) {
		return rows.stream().filter((row) -> row.propertyId().equals(property)).findFirst().orElseThrow().defaultValue();
	}

	private static void defaultOf(UUID mapping, String column, Object value) {
		owner.update("UPDATE metatype_property_mappings SET " + column + " = ? WHERE id = ?", value, mapping);
	}

	private static UUID layer(String name, int order, String packageId) {
		UUID id = UUID.randomUUID();
		owner.update("""
				INSERT INTO architecture_layers (id, name, sort_order, scope, source_package_id, source_package_version)
				VALUES (?, ?, ?, ?, ?, ?)""", id, name, order, (packageId != null) ? "imported" : "organization",
				packageId, (packageId != null) ? "1.0" : null);
		return id;
	}

	private static UUID category(String name, String packageId) {
		UUID id = UUID.randomUUID();
		owner.update("""
				INSERT INTO property_categories (id, name, scope, source_package_id, source_package_version)
				VALUES (?, ?, ?, ?, ?)""", id, name, (packageId != null) ? "imported" : "organization", packageId,
				(packageId != null) ? "1.0" : null);
		return id;
	}

	private static UUID property(String name, String type) {
		UUID id = UUID.randomUUID();
		owner.update("""
				INSERT INTO property_definitions (id, name, sql_column_name, data_type) VALUES (?, ?, ?, ?)""", id,
				name, "p_" + id.toString().replace("-", "").substring(0, 20), type);
		return id;
	}

	private static void enumValue(UUID property, String value, int order) {
		owner.update("INSERT INTO property_enum_values (property_def_id, value, sort_order) VALUES (?, ?, ?)",
				property, value, order);
	}

	private static UUID metatype(String name, UUID config, String scope) {
		UUID id = UUID.randomUUID();
		owner.update("INSERT INTO metatypes (id, config_id, name, scope, is_connection) VALUES (?, ?, ?, ?, ?)", id,
				config, name, scope, name.endsWith("Link"));
		return id;
	}

	private static UUID mapping(UUID metatype, UUID property, String necessity, String validFrom, String scope) {
		UUID id = UUID.randomUUID();
		owner.update("""
				INSERT INTO metatype_property_mappings (id, metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, ?, ?, ?::date, ?)""", id, metatype, property, necessity, validFrom, scope);
		return id;
	}

	private static UUID viewpoint(String name, String packageId) {
		UUID id = UUID.randomUUID();
		owner.update("""
				INSERT INTO viewpoints (id, name, created_by, viewpoint_type, source_package_id, source_package_version)
				VALUES (?, ?, ?, ?, ?, ?)""", id, name, person, (packageId != null) ? "system-defined" : "user-defined",
				packageId, (packageId != null) ? "1.0" : null);
		return id;
	}

	private static UUID collection(String name) {
		UUID id = UUID.randomUUID();
		owner.update("INSERT INTO document_collections (id, name, base_locale) VALUES (?, ?, 'en')", id, name);
		return id;
	}

	private static UUID extensionConfig() {
		UUID solution = UUID.randomUUID();
		owner.update("INSERT INTO solutions (id, name, owner_id, created_by) VALUES (?, ?, ?, ?)", solution,
				"Extension " + solution, person, person);
		UUID config = UUID.randomUUID();
		owner.update("""
				INSERT INTO metamodel_configurations (id, scope, parent_id, solution_id, name)
				VALUES (?, 'solution', ?, ?, ?)""", config, INSTANCE, solution, "Extension " + config);
		return config;
	}

}
