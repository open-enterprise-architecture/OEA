package io.oea.core.metamodel;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads and writes of the import of a metamodel file that the stores of the editing services do not offer
 * (change us-033-metamodel-file-import, design D3, D6, D7): what the export leaves out (retired property definitions,
 * the metatypes of solution extensions, versions), the counts of the losses of a package, and the writes of the own
 * content with explicit positions and without the checks of the screen, which the importer makes on the merged
 * result.
 */
@Repository
public class MetamodelFileStore {

	private final JdbcTemplate jdbc;

	public MetamodelFileStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** An element with its ID and name. */
	public record Named(UUID id, String name) {
	}

	/** The retired property definitions: their IDs and names stay taken. */
	public List<Named> retiredProperties() {
		return this.jdbc.query("SELECT id, name FROM property_definitions WHERE retired_at IS NOT NULL",
				(rs, n) -> new Named(rs.getObject(1, UUID.class), rs.getString(2)));
	}

	/** The metatypes of the solution extensions. */
	public List<Named> extensionMetatypes() {
		return this.jdbc.query("SELECT id, name FROM metatypes WHERE config_id <> ?",
				(rs, n) -> new Named(rs.getObject(1, UUID.class), rs.getString(2)), MetamodelConfigurationStore.INSTANCE);
	}

	/** The base type of each metatype of a solution extension that has one. */
	public Map<UUID, UUID> extensionBases() {
		Map<UUID, UUID> bases = new HashMap<>();
		this.jdbc.query("SELECT id, base_metatype_id FROM metatypes WHERE config_id <> ? AND base_metatype_id IS NOT NULL",
				(rs) -> {
					bases.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
				}, MetamodelConfigurationStore.INSTANCE);
		return bases;
	}

	/** The active mappings (latest {@code valid_from} not after the date) of the metatypes of solution extensions. */
	public Map<UUID, Map<UUID, String>> extensionActiveMappings(LocalDate date) {
		Map<UUID, Map<UUID, String>> own = new HashMap<>();
		this.jdbc.query("""
				SELECT DISTINCT ON (p.metatype_id, p.property_def_id) p.metatype_id, p.property_def_id, p.necessity
				FROM metatype_property_mappings p JOIN metatypes m ON m.id = p.metatype_id AND m.config_id <> ?
				WHERE p.valid_from <= ?
				ORDER BY p.metatype_id, p.property_def_id, p.valid_from DESC""", (rs) -> {
			own.computeIfAbsent(rs.getObject(1, UUID.class), (k) -> new HashMap<>())
				.put(rs.getObject(2, UUID.class), rs.getString(3));
		}, MetamodelConfigurationStore.INSTANCE, Date.valueOf(date));
		return own;
	}

	/**
	 * The versions of the elements that have one, by {@code <kind>:<id>} with the kinds {@code metatype},
	 * {@code propertyDefinition}, {@code propertyCategory}, {@code architectureLayer}, {@code viewpoint} and
	 * {@code documentCollection}.
	 */
	public Map<String, Long> versions() {
		Map<String, Long> versions = new HashMap<>();
		versionsOf(versions, "metatype", "SELECT id, version FROM metatypes WHERE config_id = '"
				+ MetamodelConfigurationStore.INSTANCE + "'");
		versionsOf(versions, "propertyDefinition", "SELECT id, version FROM property_definitions");
		versionsOf(versions, "propertyCategory", "SELECT id, version FROM property_categories");
		versionsOf(versions, "architectureLayer", "SELECT id, version FROM architecture_layers");
		versionsOf(versions, "viewpoint", "SELECT id, version FROM viewpoints");
		versionsOf(versions, "documentCollection", "SELECT id, version FROM document_collections");
		return versions;
	}

	private void versionsOf(Map<String, Long> versions, String kind, String sql) {
		this.jdbc.query(sql, (rs) -> {
			versions.put(kind + ":" + rs.getObject(1, UUID.class), rs.getLong(2));
		});
	}

	/** The IDs among the given ones that exist in the table; the tables of the elements that get new IDs. */
	public Set<UUID> existing(Table table, Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Set.of();
		}
		return new HashSet<>(this.jdbc.queryForList(
				"SELECT id FROM " + table.table + " WHERE id = ANY (?::uuid[])", UUID.class, array(ids)));
	}

	/** The tables whose IDs a file value, mapping or chapter can collide with. */
	public enum Table {

		ENUM_VALUES("property_enum_values"), MAPPINGS("metatype_property_mappings"),
		CHAPTER_TEMPLATES("document_chapter_templates");

		private final String table;

		Table(String table) {
			this.table = table;
		}

	}

	/** The number of rows of the organization on the metatypes: their mappings that a re-import can remove. */
	public int organizationMappingCount(Collection<UUID> metatypeIds) {
		if (metatypeIds.isEmpty()) {
			return 0;
		}
		Integer count = this.jdbc.queryForObject("""
				SELECT count(*) FROM metatype_property_mappings
				WHERE scope = 'organization' AND metatype_id = ANY (?::uuid[])""", Integer.class, array(metatypeIds));
		return (count != null) ? count : 0;
	}

	/** Gives the elements placeholder names (their IDs), so that renames and swaps meet no unique index. */
	public void releaseNames(String kind, Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return;
		}
		String table = switch (kind) {
			case "architectureLayer" -> "architecture_layers";
			case "propertyCategory" -> "property_categories";
			case "propertyDefinition" -> "property_definitions";
			case "metatype" -> "metatypes";
			case "viewpoint" -> "viewpoints";
			case "documentCollection" -> "document_collections";
			default -> throw new IllegalArgumentException(kind);
		};
		this.jdbc.update("UPDATE " + table + " SET name = id::text WHERE id = ANY (?::uuid[])", array(ids));
	}

	// ── layers ────────────────────────────────────────────────────────────────

	/** Stores a new organization layer with its position. */
	public void insertLayer(UUID id, String name, int sortOrder, long personId, Instant now) {
		this.jdbc.update("""
				INSERT INTO architecture_layers (id, name, sort_order, scope, created_at, created_by, updated_at, updated_by)
				VALUES (?, ?, ?, 'organization', ?, ?, ?, ?)""", id, name, sortOrder, Timestamp.from(now), personId,
				Timestamp.from(now), personId);
	}

	/** Writes name and position of an organization layer and raises its version. */
	public void updateLayer(UUID id, String name, int sortOrder, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE architecture_layers SET name = ?, sort_order = ?, version = version + 1, updated_at = ?,
				       updated_by = ? WHERE id = ?""", name, sortOrder, Timestamp.from(now), personId, id);
	}

	/**
	 * Numbers the layers densely: the layers in {@code positions} take that position, every other keeps its own, and
	 * a tie is broken by the written layers first, then by name and ID.
	 */
	public void renumberLayers(Map<UUID, Integer> positions) {
		List<UUID> ids = List.copyOf(positions.keySet());
		this.jdbc.update("""
				WITH keyed AS (
				    SELECT l.id, coalesce(p.position, l.sort_order) AS position, (p.position IS NULL) AS untouched,
				           lower(l.name) AS name
				    FROM architecture_layers l
				    LEFT JOIN (SELECT unnest(?::uuid[]) AS id, unnest(?::int[]) AS position) p ON p.id = l.id),
				ranked AS (
				    SELECT id, row_number() OVER (ORDER BY position, untouched, name, id) - 1 AS position FROM keyed)
				UPDATE architecture_layers t SET sort_order = r.position
				FROM ranked r WHERE t.id = r.id AND t.sort_order <> r.position""",
				array(ids),
				"{" + String.join(",", ids.stream().map((id) -> String.valueOf(positions.get(id))).toList()) + "}");
	}

	// ── enumeration values ────────────────────────────────────────────────────

	public void updateEnumValueOrder(UUID id, int sortOrder) {
		this.jdbc.update("UPDATE property_enum_values SET sort_order = ? WHERE id = ?", sortOrder, id);
	}

	// ── mappings ──────────────────────────────────────────────────────────────

	/** Updates necessity, order and, if given, the default value of an entry of the organization or of a type of it. */
	public void updateMapping(UUID id, String necessity, int sortOrder, PropertyMappingStore.DefaultValue value,
			boolean setDefault) {
		this.jdbc.update("""
				UPDATE metatype_property_mappings SET necessity = ?, sort_order = ?,
				    default_value_text = CASE WHEN ? THEN ? ELSE default_value_text END,
				    default_value_int = CASE WHEN ? THEN ? ELSE default_value_int END,
				    default_value_bool = CASE WHEN ? THEN ? ELSE default_value_bool END,
				    default_value_date = CASE WHEN ? THEN ? ELSE default_value_date END,
				    default_value_enum = CASE WHEN ? THEN ? ELSE default_value_enum END
				WHERE id = ?""", necessity, sortOrder, setDefault, setDefault ? value.text() : null, setDefault,
				setDefault ? value.integer() : null, setDefault, setDefault ? value.bool() : null, setDefault,
				(setDefault && value.date() != null) ? Date.valueOf(value.date()) : null, setDefault,
				setDefault ? value.enumValue() : null, id);
		if (setDefault) {
			// the other default columns follow the one that is set (at most one is allowed)
			this.jdbc.update("""
					UPDATE metatype_property_mappings SET
					    default_value_text = CASE WHEN ? THEN default_value_text END,
					    default_value_int = CASE WHEN ? THEN default_value_int END,
					    default_value_bool = CASE WHEN ? THEN default_value_bool END,
					    default_value_date = CASE WHEN ? THEN default_value_date END,
					    default_value_enum = CASE WHEN ? THEN default_value_enum END,
					    default_value_ref = NULL
					WHERE id = ?""", value.text() != null, value.integer() != null, value.bool() != null,
					value.date() != null, value.enumValue() != null, id);
		}
	}

	/** The row of the entry of the metatype for the property and date: its ID, scope and whether it is in effect. */
	public record MappingRef(UUID id, String scope, boolean applied) {
	}

	public MappingRef mapping(UUID metatypeId, UUID propertyDefId, LocalDate validFrom) {
		return this.jdbc.query("""
				SELECT id, scope, effective_applied_at IS NOT NULL FROM metatype_property_mappings
				WHERE metatype_id = ? AND property_def_id = ? AND valid_from = ?""",
				(rs, n) -> new MappingRef(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3)), metatypeId,
				propertyDefId, Date.valueOf(validFrom))
			.stream()
			.findFirst()
			.orElse(null);
	}

	/** Marks the entry as in effect now, if it is not yet. */
	public void applyMapping(UUID id, Instant now) {
		this.jdbc.update("UPDATE metatype_property_mappings SET effective_applied_at = ? WHERE id = ? AND effective_applied_at IS NULL",
				Timestamp.from(now), id);
	}

	// ── metatypes ─────────────────────────────────────────────────────────────

	/** Sets the composition mark of the metatype. */
	public void setComposition(UUID id, boolean composition) {
		this.jdbc.update("UPDATE metatypes SET is_composition = ? WHERE id = ?", composition, id);
	}

	// ── document collections ──────────────────────────────────────────────────

	/** Writes the base locale of the collection; the texts come with it. */
	public void updateBaseLocale(UUID id, String baseLocale) {
		this.jdbc.update("UPDATE document_collections SET base_locale = ? WHERE id = ?", baseLocale, id);
	}

	/** The IDs of the collections including the archived ones; their number is limited. */
	public int collectionCount() {
		Integer count = this.jdbc.queryForObject("SELECT count(*) FROM document_collections", Integer.class);
		return (count != null) ? count : 0;
	}

	private static String array(Collection<UUID> ids) {
		return "{" + String.join(",", ids.stream().map(UUID::toString).toList()) + "}";
	}

}
