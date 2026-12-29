package io.oea.core.metamodel;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads of the export of the metamodel configuration (change us-078-metamodel-export, design D2, D4, D9): the
 * instance configuration with the origin of every element, in a fixed order (named elements by lower-case name, then
 * ID; lists of IDs by the text of the ID). The reads leave out what the export does not carry: retired property
 * definitions, the metatypes of solution extensions and everything that refers only to them, the visibility of
 * properties, and persons, creators and times of change. A caller that wants one state of the metamodel reads in one
 * transaction with the isolation {@code REPEATABLE READ}.
 */
@Repository
public class MetamodelExportStore {

	/** The entity types of the labels of the elements of the metamodel in {@code i18n_entries}. */
	private static final String LABELED = "('metatype', 'property_category', 'property_def', 'enum_value', "
			+ "'architecture_layer', 'document_collection', 'document_chapter')";

	private final JdbcTemplate jdbc;

	public MetamodelExportStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** An architecture layer; {@code packageId} and {@code packageVersion} are set for {@code imported} content. */
	public record LayerRow(UUID id, String name, int sortOrder, String scope, String packageId,
			String packageVersion) {
	}

	/** A property category. */
	public record CategoryRow(UUID id, String name, String description, int sortOrder, String scope, String packageId,
			String packageVersion) {
	}

	/** A property definition that is not retired. */
	public record PropertyRow(UUID id, String name, String dataType, UUID categoryId, UUID refMetatypeId,
			Integer maxLength, BigDecimal minValue, BigDecimal maxValue, String pattern, String scope,
			String packageId, String packageVersion) {
	}

	/** An enumeration value of a property definition that is not retired. */
	public record EnumValueRow(UUID propertyId, UUID id, String value, int sortOrder) {
	}

	/** A metatype of the instance configuration. */
	public record MetatypeRow(UUID id, String name, String abbreviation, boolean connection, boolean composition,
			boolean mentionableBeforeGoLive, UUID layerId, UUID baseId, int sortOrder, String scope, String packageId,
			String packageVersion) {
	}

	/** An allowed source or target of a connection metatype. */
	public record ConstraintRow(UUID metatypeId, String direction, UUID allowedMetatypeId) {
	}

	/**
	 * An entry of the mappings of a metatype. {@code defaultValue} is the text form of the default (text, number,
	 * {@code true} or {@code false}, date as {@code yyyy-mm-dd}, enumeration value) or {@code null}; a default that
	 * refers to an entity is not read.
	 */
	public record MappingRow(UUID metatypeId, UUID id, UUID propertyId, String necessity, LocalDate validFrom,
			int sortOrder, String scope, String defaultValue) {
	}

	/** A viewpoint; {@code packageId} is set for a system-defined one. */
	public record ViewpointRow(UUID id, String name, String description, String notation, String packageId,
			String packageVersion, Boolean askNewParent, String defaultRouting) {
	}

	/** A metatype assigned to a viewpoint (as element or connection type) or to a document collection ({@code ownerId}). */
	public record AssignmentRow(UUID ownerId, UUID metatypeId) {
	}

	/** The notation mapping of a viewpoint. */
	public record ViewpointMappingRow(UUID viewpointId, UUID metatypeId, String notationElement, String visualHint) {
	}

	/** The default size of a shape of a viewpoint. */
	public record ViewpointSizeRow(UUID viewpointId, UUID metatypeId, Integer width, Integer height, Integer length) {
	}

	/** A label in {@code i18n_entries}; {@code packageId} is set for the scope {@code imported}. */
	public record LabelRow(String locale, String entityType, UUID entityId, String field, String value, String scope,
			String packageId) {
	}

	/** The layers, by lower-case name, then ID. */
	public List<LayerRow> layers() {
		return this.jdbc.query("""
				SELECT id, name, sort_order, scope, source_package_id, source_package_version
				FROM architecture_layers ORDER BY lower(name), id::text""", (rs, n) -> new LayerRow(uuid(rs, 1),
				rs.getString(2), rs.getInt(3), rs.getString(4), rs.getString(5), rs.getString(6)));
	}

	/** The property categories, by lower-case name, then ID. */
	public List<CategoryRow> categories() {
		return this.jdbc.query("""
				SELECT id, name, description, sort_order, scope, source_package_id, source_package_version
				FROM property_categories ORDER BY lower(name), id::text""", (rs, n) -> new CategoryRow(uuid(rs, 1),
				rs.getString(2), rs.getString(3), rs.getInt(4), rs.getString(5), rs.getString(6), rs.getString(7)));
	}

	/** The property definitions that are not retired, by lower-case name, then ID. */
	public List<PropertyRow> properties() {
		return this.jdbc.query("""
				SELECT id, name, data_type, category_id, ref_metatype_id, max_length, min_value, max_value, pattern,
				       scope, source_package_id, source_package_version
				FROM property_definitions WHERE retired_at IS NULL ORDER BY lower(name), id::text""",
				(rs, n) -> new PropertyRow(uuid(rs, 1), rs.getString(2), rs.getString(3), uuid(rs, 4), uuid(rs, 5),
						rs.getObject(6, Integer.class), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getString(9),
						rs.getString(10), rs.getString(11), rs.getString(12)));
	}

	/** The enumeration values of the property definitions that are not retired, by sort order, then value. */
	public List<EnumValueRow> enumValues() {
		return this.jdbc.query("""
				SELECT v.property_def_id, v.id, v.value, v.sort_order
				FROM property_enum_values v JOIN property_definitions d ON d.id = v.property_def_id
				WHERE d.retired_at IS NULL
				ORDER BY v.property_def_id::text, v.sort_order, v.value, v.id::text""",
				(rs, n) -> new EnumValueRow(uuid(rs, 1), uuid(rs, 2), rs.getString(3), rs.getInt(4)));
	}

	/** The metatypes of the instance configuration, by lower-case name, then ID. */
	public List<MetatypeRow> metatypes() {
		return this.jdbc.query("""
				SELECT id, name, abbreviation, is_connection, is_composition, mentionable_before_go_live,
				       architecture_layer_id, base_metatype_id, sort_order, scope, source_package_id,
				       source_package_version
				FROM metatypes WHERE config_id = ? ORDER BY lower(name), id::text""",
				(rs, n) -> new MetatypeRow(uuid(rs, 1), rs.getString(2), rs.getString(3), rs.getBoolean(4),
						rs.getBoolean(5), rs.getBoolean(6), uuid(rs, 7), uuid(rs, 8), rs.getInt(9), rs.getString(10),
						rs.getString(11), rs.getString(12)),
				MetamodelConfigurationStore.INSTANCE);
	}

	/** The connection constraints between metatypes of the instance configuration, by metatype, direction, ID. */
	public List<ConstraintRow> constraints() {
		return this.jdbc.query("""
				SELECT c.metatype_id, c.direction, c.allowed_metatype_id
				FROM metatype_connection_constraints c
				JOIN metatypes m ON m.id = c.metatype_id AND m.config_id = ?
				JOIN metatypes a ON a.id = c.allowed_metatype_id AND a.config_id = ?
				ORDER BY c.metatype_id::text, c.direction, c.allowed_metatype_id::text""",
				(rs, n) -> new ConstraintRow(uuid(rs, 1), rs.getString(2), uuid(rs, 3)),
				MetamodelConfigurationStore.INSTANCE, MetamodelConfigurationStore.INSTANCE);
	}

	/** The mappings of the metatypes of the instance configuration, by metatype, property ID and start date. */
	public List<MappingRow> mappings() {
		return this.jdbc.query("""
				SELECT p.metatype_id, p.id, p.property_def_id, p.necessity, p.valid_from, p.sort_order, p.scope,
				       p.default_value_text, p.default_value_int, p.default_value_bool, p.default_value_date,
				       p.default_value_enum
				FROM metatype_property_mappings p
				JOIN metatypes m ON m.id = p.metatype_id AND m.config_id = ?
				JOIN property_definitions d ON d.id = p.property_def_id AND d.retired_at IS NULL
				ORDER BY p.metatype_id::text, p.property_def_id::text, p.valid_from""",
				(rs, n) -> new MappingRow(uuid(rs, 1), uuid(rs, 2), uuid(rs, 3), rs.getString(4),
						rs.getObject(5, LocalDate.class), rs.getInt(6), rs.getString(7), defaultValue(rs)),
				MetamodelConfigurationStore.INSTANCE);
	}

	/** The viewpoints, by lower-case name, then ID. */
	public List<ViewpointRow> viewpoints() {
		return this.jdbc.query("""
				SELECT id, name, description, notation, source_package_id, source_package_version, ask_new_parent,
				       default_routing
				FROM viewpoints ORDER BY lower(name), id::text""",
				(rs, n) -> new ViewpointRow(uuid(rs, 1), rs.getString(2), rs.getString(3), rs.getString(4),
						rs.getString(5), rs.getString(6), rs.getObject(7, Boolean.class), rs.getString(8)));
	}

	/** The element metatypes allowed in the viewpoints, by viewpoint and metatype ID. */
	public List<AssignmentRow> viewpointMetatypes() {
		return assigned("viewpoint_metatypes", "viewpoint_id");
	}

	/** The connection metatypes allowed in the viewpoints, by viewpoint and metatype ID. */
	public List<AssignmentRow> viewpointConnectionTypes() {
		return assigned("viewpoint_connection_types", "viewpoint_id");
	}

	private List<AssignmentRow> assigned(String table, String owner) {
		return this.jdbc.query("SELECT t." + owner + ", t.metatype_id FROM " + table + " t JOIN metatypes m ON m.id = "
				+ "t.metatype_id AND m.config_id = ? ORDER BY t." + owner + "::text, t.metatype_id::text",
				(rs, n) -> new AssignmentRow(uuid(rs, 1), uuid(rs, 2)), MetamodelConfigurationStore.INSTANCE);
	}

	/** The notation mappings of the viewpoints, by viewpoint and metatype ID. */
	public List<ViewpointMappingRow> viewpointMappings() {
		return this.jdbc.query("""
				SELECT x.viewpoint_id, x.metatype_id, x.notation_element, x.visual_hint FROM viewpoint_mappings x
				JOIN metatypes m ON m.id = x.metatype_id AND m.config_id = ?
				ORDER BY x.viewpoint_id::text, x.metatype_id::text""",
				(rs, n) -> new ViewpointMappingRow(uuid(rs, 1), uuid(rs, 2), rs.getString(3), rs.getString(4)),
				MetamodelConfigurationStore.INSTANCE);
	}

	/** The default sizes of the viewpoints, by viewpoint and metatype ID. */
	public List<ViewpointSizeRow> viewpointSizes() {
		return this.jdbc.query("""
				SELECT s.viewpoint_id, s.metatype_id, s.width_pt, s.height_pt, s.length_pt FROM viewpoint_sizes s
				JOIN metatypes m ON m.id = s.metatype_id AND m.config_id = ?
				ORDER BY s.viewpoint_id::text, s.metatype_id::text""",
				(rs, n) -> new ViewpointSizeRow(uuid(rs, 1), uuid(rs, 2), rs.getObject(3, Integer.class),
						rs.getObject(4, Integer.class), rs.getObject(5, Integer.class)),
				MetamodelConfigurationStore.INSTANCE);
	}

	/** The IDs of the metatypes the document collections are assigned to, by collection and metatype ID. */
	public List<AssignmentRow> collectionMetatypes() {
		return assigned("document_collection_metatypes", "collection_id");
	}

	/**
	 * All labels of the metamodel elements and of the document collections with their chapters, by locale, element
	 * type, ID and field.
	 */
	public List<LabelRow> labels() {
		return this.jdbc.query("SELECT locale, entity_type, entity_id, field, value, scope, package_id FROM i18n_entries"
				+ " WHERE entity_type IN " + LABELED + " ORDER BY locale, entity_type, entity_id::text, field, scope",
				(rs, n) -> new LabelRow(rs.getString(1), rs.getString(2), uuid(rs, 3), rs.getString(4),
						rs.getString(5), rs.getString(6), rs.getString(7)));
	}

	private static String defaultValue(ResultSet rs) throws SQLException {
		String text = rs.getString(8);
		if (text != null) {
			return text;
		}
		Long integer = rs.getObject(9, Long.class);
		if (integer != null) {
			return integer.toString();
		}
		Boolean bool = rs.getObject(10, Boolean.class);
		if (bool != null) {
			return bool.toString();
		}
		LocalDate date = rs.getObject(11, LocalDate.class);
		return (date != null) ? date.toString() : rs.getString(12);
	}

	private static UUID uuid(ResultSet rs, int column) throws SQLException {
		return rs.getObject(column, UUID.class);
	}

}
