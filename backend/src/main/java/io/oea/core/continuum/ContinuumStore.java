package io.oea.core.continuum;

import io.oea.core.entity.EntityHierarchyStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads behind the continuum rules and the building block library (ADR-051: SQL only in core;
 * design D4 and D5 of us-107-continuum-building-blocks). Callers run in a transaction.
 */
@Repository
public class ContinuumStore {

	/** The first key of the advisory locks of the TRM assignments, apart from the single key of the hierarchy. */
	private static final int TRM_LOCK_CLASS = 11501;

	private final JdbcTemplate jdbc;

	private final EntityHierarchyStore hierarchy;

	public ContinuumStore(JdbcTemplate jdbc, EntityHierarchyStore hierarchy) {
		this.jdbc = jdbc;
		this.hierarchy = hierarchy;
	}

	/**
	 * Takes the advisory lock of the entity hierarchy for the rest of the transaction, so that two
	 * concurrent writes that each add one half of a refinement cycle run one after the other (design
	 * D4 and the risks of us-107-continuum-building-blocks); one lock for both, so that the order of
	 * locks cannot differ between a parent change and a refinement.
	 */
	public void lockRefinements() {
		this.hierarchy.lock();
	}

	/**
	 * Takes the advisory lock of the assignments of one TRM category for the rest of the transaction, so that two
	 * concurrent writes of assignments from the same category run one after the other (design D3 of
	 * us-115-trm-categories); a lock per category, taken before the assignments are read.
	 */
	public void lockAssignments(int categoryId) {
		this.jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", (rs) -> null, TRM_LOCK_CLASS, categoryId);
	}

	/**
	 * The number of active connections of the metatypes from the source, to the target when it is given and to any
	 * active entity otherwise.
	 */
	public int countActiveFrom(int sourceId, Collection<UUID> connectionTypes, Integer targetId) {
		if (connectionTypes.isEmpty()) {
			return 0;
		}
		return this.jdbc.queryForObject("""
				SELECT count(*)
				FROM entity_connections c
				JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL AND e.metatype_id = ANY(?)
				JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL
				WHERE c.source_entity_id = ? AND (?::integer IS NULL OR c.target_entity_id = ?::integer)""",
				Integer.class, (Object) connectionTypes.toArray(UUID[]::new), sourceId, targetId, targetId);
	}

	/** An active connection of the walk: its ID, its source and its active target. */
	public record Successor(int connectionId, int sourceId, int targetId) {
	}

	/**
	 * The active connections of the metatypes from any of the sources to an active entity, by source and
	 * then connection: the next level of a search along the refinements, one query per level.
	 */
	public List<Successor> activeFrom(Collection<Integer> sourceIds, Collection<UUID> connectionTypes) {
		if (connectionTypes.isEmpty() || sourceIds.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT e.id, c.source_entity_id, t.id
				FROM entity_connections c
				JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL
				JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL
				WHERE c.source_entity_id = ANY(?) AND e.metatype_id = ANY(?)
				ORDER BY c.source_entity_id, e.id""",
				(rs, n) -> new Successor(rs.getInt(1), rs.getInt(2), rs.getInt(3)),
				(Object) sourceIds.toArray(Integer[]::new), (Object) connectionTypes.toArray(UUID[]::new));
	}

	/** A product an entity uses: the active target of its active instance-of connection, with its metatype. */
	public record Use(int sourceId, int targetId, String targetName, UUID metatypeId, String metatypeName,
			String abbreviation) {
	}

	/**
	 * The products with the prohibited governance status that the active entities among {@code sourceIds}
	 * use through an active connection of an instance-of metatype to an active entity (design D1 of
	 * us-108-sbb-governance-protection), by source, then target name regardless of case, then ID; one
	 * query for all sources.
	 */
	public List<Use> prohibitedUses(Collection<Integer> sourceIds, Collection<UUID> instanceOfTypes,
			UUID statusProperty, String prohibitedValue) {
		if (sourceIds.isEmpty() || instanceOfTypes.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT c.source_entity_id, t.id, t.name, t.metatype_id, m.name, m.abbreviation
				FROM entity_connections c
				JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL AND e.metatype_id = ANY(?)
				JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL
				JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL
				JOIN metatypes m ON m.id = t.metatype_id
				JOIN entity_property_values v ON v.entity_id = t.id AND v.property_def_id = ? AND v.value_enum = ?
				WHERE c.source_entity_id = ANY(?)
				ORDER BY c.source_entity_id, lower(t.name), t.name, t.id""",
				(rs, n) -> new Use(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getObject(4, UUID.class),
						rs.getString(5), rs.getString(6)),
				(Object) instanceOfTypes.toArray(UUID[]::new), statusProperty, prohibitedValue,
				(Object) sourceIds.toArray(Integer[]::new));
	}

	/**
	 * The TRM categories in which the active entities among {@code ids} deviate from the standard (design D5 of
	 * us-115-trm-categories), as {@link Use} with the category as target, by entity, then category name regardless
	 * of case, then ID; one query for all entities. An entity deviates in a category when it is the source of an
	 * active classified-in connection to the active category, the category is the source of an active connection of
	 * the preferred-standard or accepted-alternative metatypes, and the entity is the source of an active
	 * instance-of connection to an active entity that is no target of such a connection of the category.
	 */
	public List<Use> trmDeviations(Collection<Integer> ids, Collection<UUID> classifiedInTypes,
			Collection<UUID> instanceOfTypes, Collection<UUID> standardTypes) {
		if (ids.isEmpty() || classifiedInTypes.isEmpty() || instanceOfTypes.isEmpty() || standardTypes.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT c.source_entity_id, cat.id, cat.name, cat.metatype_id, m.name, m.abbreviation
				FROM entity_connections c
				JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				JOIN entities src ON src.id = c.source_entity_id AND src.deleted_at IS NULL
				JOIN entities cat ON cat.id = c.target_entity_id AND cat.deleted_at IS NULL
				JOIN metatypes m ON m.id = cat.metatype_id
				WHERE c.source_entity_id = ANY(?)
				  AND EXISTS (
				      SELECT 1 FROM entity_connections a
				      JOIN entities ae ON ae.id = a.entity_id AND ae.deleted_at IS NULL AND ae.metatype_id = ANY(?)
				      JOIN entities at ON at.id = a.target_entity_id AND at.deleted_at IS NULL
				      WHERE a.source_entity_id = cat.id)
				  AND EXISTS (
				      SELECT 1 FROM entity_connections i
				      JOIN entities ie ON ie.id = i.entity_id AND ie.deleted_at IS NULL AND ie.metatype_id = ANY(?)
				      JOIN entities it ON it.id = i.target_entity_id AND it.deleted_at IS NULL
				      WHERE i.source_entity_id = src.id
				        AND NOT EXISTS (
				            SELECT 1 FROM entity_connections a
				            JOIN entities ae ON ae.id = a.entity_id AND ae.deleted_at IS NULL AND ae.metatype_id = ANY(?)
				            WHERE a.source_entity_id = cat.id AND a.target_entity_id = it.id))
				ORDER BY c.source_entity_id, lower(cat.name), cat.name, cat.id""",
				(rs, n) -> new Use(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getObject(4, UUID.class),
						rs.getString(5), rs.getString(6)),
				(Object) classifiedInTypes.toArray(UUID[]::new), (Object) ids.toArray(Integer[]::new),
				(Object) standardTypes.toArray(UUID[]::new), (Object) instanceOfTypes.toArray(UUID[]::new),
				(Object) standardTypes.toArray(UUID[]::new));
	}

	/**
	 * The active entities among {@code ids} of the SBB metatypes that are the source of no active connection of an
	 * implements metatype to an active entity (design D3 of us-108-sbb-governance-protection).
	 */
	public java.util.Set<Integer> withoutImplements(Collection<Integer> ids, Collection<UUID> sbbTypes,
			Collection<UUID> implementsTypes) {
		if (ids.isEmpty() || sbbTypes.isEmpty() || implementsTypes.isEmpty()) {
			return java.util.Set.of();
		}
		return new java.util.HashSet<>(this.jdbc.queryForList("""
				SELECT e.id FROM entities e
				WHERE e.id = ANY(?) AND e.deleted_at IS NULL AND e.metatype_id = ANY(?)
				  AND NOT EXISTS (
				      SELECT 1 FROM entity_connections c
				      JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				      JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL
				      WHERE c.source_entity_id = e.id)""", Integer.class, (Object) ids.toArray(Integer[]::new),
				(Object) sbbTypes.toArray(UUID[]::new), (Object) implementsTypes.toArray(UUID[]::new)));
	}

	/**
	 * The active entities among {@code ids} of the reference architecture metatypes that are the source of no
	 * active connection of a composed-of metatype to an active entity of the ABB or pattern metatypes (design D6
	 * of us-109-patterns-reference-architectures).
	 */
	public java.util.Set<Integer> withoutComposition(Collection<Integer> ids, Collection<UUID> referenceTypes,
			Collection<UUID> composedOfTypes, Collection<UUID> targetTypes) {
		if (ids.isEmpty() || referenceTypes.isEmpty() || composedOfTypes.isEmpty()) {
			return java.util.Set.of();
		}
		return new java.util.HashSet<>(this.jdbc.queryForList("""
				SELECT e.id FROM entities e
				WHERE e.id = ANY(?) AND e.deleted_at IS NULL AND e.metatype_id = ANY(?)
				  AND NOT EXISTS (
				      SELECT 1 FROM entity_connections c
				      JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				      JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL AND t.metatype_id = ANY(?)
				      WHERE c.source_entity_id = e.id)""", Integer.class, (Object) ids.toArray(Integer[]::new),
				(Object) referenceTypes.toArray(UUID[]::new), (Object) composedOfTypes.toArray(UUID[]::new),
				(Object) targetTypes.toArray(UUID[]::new)));
	}

	/** An entity as the blueprint of a plateau: its name, whether it is deleted, its metatype and its status value. */
	public record BlueprintRow(int id, String name, boolean deleted, UUID metatypeId, String status) {
	}

	/**
	 * The entities with these IDs, deleted ones too, with the stored value of the enum property (design D7 of
	 * us-109-patterns-reference-architectures): one query for all of them; an ID that names no entity is left out.
	 */
	public Map<Integer, BlueprintRow> blueprints(Collection<Integer> ids, UUID statusProperty) {
		Map<Integer, BlueprintRow> rows = new LinkedHashMap<>();
		if (ids.isEmpty()) {
			return rows;
		}
		this.jdbc.query("""
				SELECT e.id, e.name, e.deleted_at IS NOT NULL, e.metatype_id, v.value_enum
				FROM entities e
				LEFT JOIN entity_property_values v ON v.entity_id = e.id AND v.property_def_id = ?
				WHERE e.id = ANY(?)""", (rs) -> {
			rows.put(rs.getInt(1), new BlueprintRow(rs.getInt(1), rs.getString(2), rs.getBoolean(3),
					rs.getObject(4, UUID.class), rs.getString(5)));
		}, statusProperty, (Object) ids.toArray(Integer[]::new));
		return rows;
	}

	/** The name of an entity, or {@code null}. */
	public String name(int entityId) {
		return this.jdbc.queryForList("SELECT name FROM entities WHERE id = ?", String.class, entityId)
			.stream()
			.findFirst()
			.orElse(null);
	}

	/** An entity named by ID and name. */
	public record Ref(int entityId, String name) {
	}

	/** The related entities of a source: the first ones by name, and how many there are. */
	public record Related(List<Ref> items, int count) {
	}

	/**
	 * The active targets of the active connections of the given metatypes from each source, at most
	 * {@code limit} per source by name and then ID, with their number.
	 */
	public Map<Integer, Related> related(Collection<Integer> sources, Collection<UUID> connectionTypes, int limit) {
		return related(sources, connectionTypes, null, false, limit);
	}

	/**
	 * As {@link #related(Collection, Collection, int)}, restricted to targets of the given metatypes when
	 * {@code targetTypes} is not {@code null}; with {@code bothDirections} also the sources of the connections that
	 * point at a source, each other entity once (design D6 of us-109-patterns-reference-architectures).
	 */
	public Map<Integer, Related> related(Collection<Integer> sources, Collection<UUID> connectionTypes,
			Collection<UUID> targetTypes, boolean bothDirections, int limit) {
		Map<Integer, Related> related = new LinkedHashMap<>();
		if (sources.isEmpty() || connectionTypes.isEmpty()) {
			return related;
		}
		Map<Integer, List<Ref>> items = new LinkedHashMap<>();
		Map<Integer, Integer> counts = new LinkedHashMap<>();
		List<Object> args = new ArrayList<>();
		String forward = """
				SELECT c.source_entity_id AS source, t.id AS target, t.name AS name
				FROM entity_connections c
				JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL
				JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL
				WHERE c.source_entity_id = ANY(?) AND e.metatype_id = ANY(?)"""
				+ ((targetTypes != null) ? " AND t.metatype_id = ANY(?)" : "");
		args.add((Object) sources.toArray(Integer[]::new));
		args.add((Object) connectionTypes.toArray(UUID[]::new));
		if (targetTypes != null) {
			args.add((Object) targetTypes.toArray(UUID[]::new));
		}
		String union = forward;
		if (bothDirections) {
			union += """
					 UNION
					SELECT c.target_entity_id AS source, s.id AS target, s.name AS name
					FROM entity_connections c
					JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL
					JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL
					WHERE c.target_entity_id = ANY(?) AND e.metatype_id = ANY(?)"""
					+ ((targetTypes != null) ? " AND s.metatype_id = ANY(?)" : "");
			args.add((Object) sources.toArray(Integer[]::new));
			args.add((Object) connectionTypes.toArray(UUID[]::new));
			if (targetTypes != null) {
				args.add((Object) targetTypes.toArray(UUID[]::new));
			}
		}
		args.add(limit);
		String sql = "SELECT source, target, name, cnt FROM ("
				+ " SELECT source, target, name, row_number() OVER (PARTITION BY source ORDER BY name, target) AS rn,"
				+ " count(*) OVER (PARTITION BY source) AS cnt"
				+ " FROM (SELECT DISTINCT source, target, name FROM (" + union + ") d) u) x"
				+ " WHERE rn <= ? ORDER BY source, rn";
		this.jdbc.query(sql, (rs) -> {
			int source = rs.getInt(1);
			items.computeIfAbsent(source, (key) -> new ArrayList<>()).add(new Ref(rs.getInt(2), rs.getString(3)));
			counts.put(source, rs.getInt(4));
		}, args.toArray());
		items.forEach((source, refs) -> related.put(source, new Related(List.copyOf(refs), counts.get(source))));
		return related;
	}

	/**
	 * The filters of a library page: the metatypes of each kind (an empty set for a kind whose part is unset), the
	 * kinds wanted, the level, the name and the position; {@code approvedValue} keeps
	 * the building blocks whose architecture governance status has this value ({@code null} for no filter).
	 */
	public record Filter(Collection<UUID> abbTypes, Collection<UUID> sbbTypes, Collection<UUID> patternTypes,
			Collection<UUID> referenceTypes, Collection<String> kinds, UUID levelProperty, boolean levelReadable,
			String levelValue, boolean levelNone, String name, String afterName, Integer afterId,
			String approvedValue) {
	}

	/**
	 * A building block of the library as stored; {@code kind} is {@code abb}, {@code sbb}, {@code pattern} or
	 * {@code referenceArchitecture}. The level and the statuses are as stored, not yet checked for visibility.
	 */
	public record Block(int id, String name, UUID metatypeId, String metatypeName, String abbreviation, String kind,
			UUID levelId, String level, String governanceStatus, String architectureStatus) {
	}

	/**
	 * One page of the active building blocks by name (ignoring case) and then ID: {@code limit} rows after the position.
	 * The level and the statuses are read without a check of visibility; the filter by level counts a
	 * level the reader may not read as empty ({@link Filter#levelReadable}).
	 */
	public List<Block> blocks(Filter filter, UUID governanceProperty, UUID architectureProperty, int limit) {
		List<UUID> types = new ArrayList<>();
		if (filter.kinds().contains("abb")) {
			types.addAll(filter.abbTypes());
		}
		if (filter.kinds().contains("sbb")) {
			types.addAll(filter.sbbTypes());
		}
		if (filter.kinds().contains("pattern")) {
			types.addAll(filter.patternTypes());
		}
		if (filter.kinds().contains("referenceArchitecture")) {
			types.addAll(filter.referenceTypes());
		}
		if (types.isEmpty()) {
			return List.of();
		}
		List<Object> args = new ArrayList<>();
		StringBuilder sql = new StringBuilder("""
				SELECT e.id, e.name, e.metatype_id, m.name, m.abbreviation,
				       CASE WHEN e.metatype_id = ANY(?) THEN 'abb' WHEN e.metatype_id = ANY(?) THEN 'sbb'
				            WHEN e.metatype_id = ANY(?) THEN 'pattern' ELSE 'referenceArchitecture' END,
				       ev.id, lv.value_enum, gs.value_enum, ags.value_enum
				FROM entities e
				JOIN metatypes m ON m.id = e.metatype_id
				LEFT JOIN entity_property_values lv ON lv.entity_id = e.id AND lv.property_def_id = ?
				LEFT JOIN property_enum_values ev ON ev.property_def_id = ? AND ev.value = lv.value_enum
				LEFT JOIN entity_property_values gs ON gs.entity_id = e.id AND gs.property_def_id = ?
				LEFT JOIN entity_property_values ags ON ags.entity_id = e.id AND ags.property_def_id = ?
				WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(?)""");
		args.add((Object) filter.abbTypes().toArray(UUID[]::new));
		args.add((Object) filter.sbbTypes().toArray(UUID[]::new));
		args.add((Object) filter.patternTypes().toArray(UUID[]::new));
		args.add(filter.levelProperty());
		args.add(filter.levelProperty());
		args.add(governanceProperty);
		args.add(architectureProperty);
		args.add((Object) types.toArray(UUID[]::new));
		if (filter.name() != null && !filter.name().isEmpty()) {
			sql.append(" AND strpos(lower(e.name), lower(?)) > 0");
			args.add(filter.name());
		}
		if (filter.approvedValue() != null) {
			sql.append(" AND ags.value_enum = ?");
			args.add(filter.approvedValue());
		}
		if (filter.levelNone()) {
			sql.append(filter.levelReadable() ? " AND lv.value_enum IS NULL" : "");
		}
		else if (filter.levelValue() != null) {
			sql.append(filter.levelReadable() ? " AND lv.value_enum = ?" : " AND false");
			if (filter.levelReadable()) {
				args.add(filter.levelValue());
			}
		}
		if (filter.afterName() != null) {
			sql.append(" AND (lower(e.name), e.name, e.id) > (lower(?), ?, ?)");
			args.add(filter.afterName());
			args.add(filter.afterName());
			args.add(filter.afterId());
		}
		sql.append(" ORDER BY lower(e.name), e.name, e.id LIMIT ?");
		args.add(limit);
		return this.jdbc.query(sql.toString(),
				(rs, n) -> new Block(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
						rs.getString(5), rs.getString(6), rs.getObject(7, UUID.class), rs.getString(8),
						rs.getString(9), rs.getString(10)),
				args.toArray());
	}

	/** The ID of the value of the enum property, or {@code null}. */
	public UUID enumValueId(UUID propertyDefId, String value) {
		return this.jdbc
			.queryForList("SELECT id FROM property_enum_values WHERE property_def_id = ? AND value = ?", UUID.class,
					propertyDefId, value)
			.stream()
			.findFirst()
			.orElse(null);
	}

	/** The text of the value with this ID of the enum property, or {@code null}. */
	public String enumValueText(UUID propertyDefId, UUID valueId) {
		return this.jdbc
			.queryForList("SELECT value FROM property_enum_values WHERE property_def_id = ? AND id = ?", String.class,
					propertyDefId, valueId)
			.stream()
			.findFirst()
			.orElse(null);
	}

	/** Whether the entity is an active entity of one of the metatypes. */
	public boolean isActiveOf(int entityId, Collection<UUID> metatypes) {
		if (metatypes.isEmpty()) {
			return false;
		}
		return Boolean.TRUE.equals(this.jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM entities WHERE id = ? AND deleted_at IS NULL AND metatype_id = ANY(?))",
				Boolean.class, entityId, (Object) metatypes.toArray(UUID[]::new)));
	}

}
