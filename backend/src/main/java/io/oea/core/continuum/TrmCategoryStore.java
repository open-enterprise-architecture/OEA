package io.oea.core.continuum;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads behind the technical reference model (ADR-051: SQL only in core; design D4 of us-115-trm-categories): the
 * tree of the active TRM categories with the numbers of their assignments and classified entities in a constant
 * number of statements, their assignments and their property values. Callers run in a transaction.
 */
@Repository
public class TrmCategoryStore {

	private final JdbcTemplate jdbc;

	public TrmCategoryStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The metatypes of the parts the tree reads, each an empty collection while its part is unset. */
	public record Types(Collection<UUID> categories, Collection<UUID> classifiedIn, Collection<UUID> accepted,
			Collection<UUID> deprecated) {
	}

	/** A category as stored, with the counts of its assignments and classified entities. */
	public record Node(int id, String name, String description, Integer parentId, int level, int version,
			int acceptedCount, int deprecatedCount, int classifiedCount) {
	}

	private static final String COUNTS = """
			LEFT JOIN (
			    SELECT c.source_entity_id AS sid,
			           count(*) FILTER (WHERE e.metatype_id = ANY(?)) AS accepted,
			           count(*) FILTER (WHERE e.metatype_id = ANY(?)) AS deprecated
			    FROM entity_connections c
			    JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL
			    JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL
			    WHERE e.metatype_id = ANY(?) OR e.metatype_id = ANY(?)
			    GROUP BY c.source_entity_id) a ON a.sid = cat.id
			LEFT JOIN (
			    SELECT c.target_entity_id AS tid, count(DISTINCT c.source_entity_id) AS n
			    FROM entity_connections c
			    JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL AND e.metatype_id = ANY(?)
			    JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL
			    GROUP BY c.target_entity_id) k ON k.tid = cat.id""";

	/**
	 * The active categories in tree order (depth first, siblings by name ignoring case, then ID), at most
	 * {@code limit}. A category whose parent is no active category counts as a top-level one.
	 */
	public List<Node> tree(Types types, int limit) {
		UUID[] categories = types.categories().toArray(UUID[]::new);
		if (categories.length == 0) {
			return List.of();
		}
		return this.jdbc.query("""
				WITH RECURSIVE cat(id, name, description, parent, version, level, path) AS (
				    SELECT e.id, e.name, e.description, e.parent_entity_id, e.version, 1,
				           ARRAY[ROW(lower(e.name), e.name, e.id)]
				    FROM entities e
				    WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(?)
				      AND (e.parent_entity_id IS NULL OR NOT EXISTS (
				          SELECT 1 FROM entities p
				          WHERE p.id = e.parent_entity_id AND p.deleted_at IS NULL AND p.metatype_id = ANY(?)))
				    UNION ALL
				    SELECT e.id, e.name, e.description, e.parent_entity_id, e.version, cat.level + 1,
				           cat.path || ROW(lower(e.name), e.name, e.id)
				    FROM entities e JOIN cat ON e.parent_entity_id = cat.id
				    WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(?) AND cat.level < 20)
				SELECT cat.id, cat.name, cat.description, cat.parent, cat.level, cat.version,
				       coalesce(a.accepted, 0), coalesce(a.deprecated, 0), coalesce(k.n, 0)
				FROM cat
				""" + COUNTS + """

				ORDER BY cat.path
				LIMIT ?""", (rs, n) -> node(rs), (Object) categories, (Object) categories, (Object) categories,
				(Object) types.accepted().toArray(UUID[]::new), (Object) types.deprecated().toArray(UUID[]::new),
				(Object) types.accepted().toArray(UUID[]::new), (Object) types.deprecated().toArray(UUID[]::new),
				(Object) types.classifiedIn().toArray(UUID[]::new), limit);
	}

	/** The active category with this ID with its counts, the level not computed ({@code 1}). */
	public Optional<Node> node(int id, Types types, int level) {
		UUID[] categories = types.categories().toArray(UUID[]::new);
		if (categories.length == 0) {
			return Optional.empty();
		}
		return this.jdbc.query("""
				SELECT cat.id, cat.name, cat.description, cat.parent_entity_id, ?::integer, cat.version,
				       coalesce(a.accepted, 0), coalesce(a.deprecated, 0), coalesce(k.n, 0)
				FROM entities cat
				""" + COUNTS + """

				WHERE cat.id = ? AND cat.deleted_at IS NULL AND cat.metatype_id = ANY(?)""", (rs, n) -> node(rs),
				level, (Object) types.accepted().toArray(UUID[]::new), (Object) types.deprecated().toArray(UUID[]::new),
				(Object) types.accepted().toArray(UUID[]::new), (Object) types.deprecated().toArray(UUID[]::new),
				(Object) types.classifiedIn().toArray(UUID[]::new), id, (Object) categories)
			.stream()
			.findFirst();
	}

	private static Node node(java.sql.ResultSet rs) throws java.sql.SQLException {
		int id = rs.getInt(1);
		String name = rs.getString(2);
		String description = rs.getString(3);
		int parent = rs.getInt(4);
		Integer parentId = rs.wasNull() ? null : parent;
		return new Node(id, name, description, parentId, rs.getInt(5),
				rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getInt(9));
	}

	/** An active assignment connection of a category to an active SBB. */
	public record Assignment(int connectionId, int connectionVersion, UUID metatypeId, int categoryId, int sbbId,
			String sbbName) {
	}

	/**
	 * The active connections of the metatypes from the categories to active entities, by category, then target name
	 * ignoring case, then target ID.
	 */
	public List<Assignment> assignments(Collection<Integer> categoryIds, Collection<UUID> connectionTypes) {
		if (categoryIds.isEmpty() || connectionTypes.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT e.id, e.version, e.metatype_id, c.source_entity_id, t.id, t.name
				FROM entity_connections c
				JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL AND e.metatype_id = ANY(?)
				JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL
				WHERE c.source_entity_id = ANY(?)
				ORDER BY c.source_entity_id, lower(t.name), t.name, t.id""",
				(rs, n) -> new Assignment(rs.getInt(1), rs.getInt(2), rs.getObject(3, UUID.class), rs.getInt(4),
						rs.getInt(5), rs.getString(6)),
				(Object) connectionTypes.toArray(UUID[]::new), (Object) categoryIds.toArray(Integer[]::new));
	}

	/** The dates of a date property by entity, for the entities that have one. */
	public Map<Integer, LocalDate> dates(UUID propertyDefId, Collection<Integer> entityIds) {
		Map<Integer, LocalDate> dates = new HashMap<>();
		if (propertyDefId == null || entityIds.isEmpty()) {
			return dates;
		}
		this.jdbc.query("""
				SELECT entity_id, value_date FROM entity_property_values
				WHERE property_def_id = ? AND entity_id = ANY(?) AND value_date IS NOT NULL""",
				(rs) -> {
					Date date = rs.getDate(2);
					dates.put(rs.getInt(1), date.toLocalDate());
				}, propertyDefId, (Object) entityIds.toArray(Integer[]::new));
		return dates;
	}

	/** The text of a text or string property by entity, for the entities that have one. */
	public Map<Integer, String> texts(UUID propertyDefId, Collection<Integer> entityIds) {
		Map<Integer, String> texts = new HashMap<>();
		if (propertyDefId == null || entityIds.isEmpty()) {
			return texts;
		}
		this.jdbc.query("""
				SELECT entity_id, value_text FROM entity_property_values
				WHERE property_def_id = ? AND entity_id = ANY(?) AND value_text IS NOT NULL""",
				(rs) -> {
					texts.put(rs.getInt(1), rs.getString(2));
				}, propertyDefId, (Object) entityIds.toArray(Integer[]::new));
		return texts;
	}

	/** The enum value of an enum property by entity, for the entities that have one. */
	public Map<Integer, String> enums(UUID propertyDefId, Collection<Integer> entityIds) {
		Map<Integer, String> values = new HashMap<>();
		if (propertyDefId == null || entityIds.isEmpty()) {
			return values;
		}
		this.jdbc.query("""
				SELECT entity_id, value_enum FROM entity_property_values
				WHERE property_def_id = ? AND entity_id = ANY(?) AND value_enum IS NOT NULL""",
				(rs) -> {
					values.put(rs.getInt(1), rs.getString(2));
				}, propertyDefId, (Object) entityIds.toArray(Integer[]::new));
		return values;
	}

}
