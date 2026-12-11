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
		Map<Integer, Related> related = new LinkedHashMap<>();
		if (sources.isEmpty() || connectionTypes.isEmpty()) {
			return related;
		}
		Map<Integer, List<Ref>> items = new LinkedHashMap<>();
		Map<Integer, Integer> counts = new LinkedHashMap<>();
		this.jdbc.query("""
				SELECT source, target, name, cnt FROM (
				    SELECT c.source_entity_id AS source, t.id AS target, t.name AS name,
				           row_number() OVER (PARTITION BY c.source_entity_id ORDER BY t.name, t.id) AS rn,
				           count(*) OVER (PARTITION BY c.source_entity_id) AS cnt
				    FROM entity_connections c
				    JOIN entities e ON e.id = c.entity_id AND e.deleted_at IS NULL
				    JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL
				    WHERE c.source_entity_id = ANY(?) AND e.metatype_id = ANY(?)) x
				WHERE rn <= ?
				ORDER BY source, rn""", (rs) -> {
			int source = rs.getInt(1);
			items.computeIfAbsent(source, (key) -> new ArrayList<>()).add(new Ref(rs.getInt(2), rs.getString(3)));
			counts.put(source, rs.getInt(4));
		}, (Object) sources.toArray(Integer[]::new), (Object) connectionTypes.toArray(UUID[]::new), limit);
		items.forEach((source, refs) -> related.put(source, new Related(List.copyOf(refs), counts.get(source))));
		return related;
	}

	/** The filters of a library page. */
	public record Filter(Collection<UUID> abbTypes, Collection<UUID> sbbTypes, boolean abb, boolean sbb,
			UUID levelProperty, boolean levelReadable, String levelValue, boolean levelNone, String name,
			String afterName, Integer afterId) {
	}

	/** A building block of the library as stored; the level and the status are as stored, not yet checked for visibility. */
	public record Block(int id, String name, UUID metatypeId, String metatypeName, String abbreviation, boolean abb,
			UUID levelId, String level, String governanceStatus) {
	}

	/**
	 * One page of the active building blocks by name (ignoring case) and then ID: {@code limit} rows after the position.
	 * The level and the status are read without a check of visibility; the filter by level counts a
	 * level the reader may not read as empty ({@link Filter#levelReadable}).
	 */
	public List<Block> blocks(Filter filter, UUID governanceProperty, int limit) {
		List<UUID> types = new ArrayList<>();
		if (filter.abb()) {
			types.addAll(filter.abbTypes());
		}
		if (filter.sbb()) {
			types.addAll(filter.sbbTypes());
		}
		if (types.isEmpty()) {
			return List.of();
		}
		List<Object> args = new ArrayList<>();
		StringBuilder sql = new StringBuilder("""
				SELECT e.id, e.name, e.metatype_id, m.name, m.abbreviation, e.metatype_id = ANY(?),
				       ev.id, lv.value_enum, gs.value_enum
				FROM entities e
				JOIN metatypes m ON m.id = e.metatype_id
				LEFT JOIN entity_property_values lv ON lv.entity_id = e.id AND lv.property_def_id = ?
				LEFT JOIN property_enum_values ev ON ev.property_def_id = ? AND ev.value = lv.value_enum
				LEFT JOIN entity_property_values gs ON gs.entity_id = e.id AND gs.property_def_id = ?
				WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(?)""");
		args.add((Object) filter.abbTypes().toArray(UUID[]::new));
		args.add(filter.levelProperty());
		args.add(filter.levelProperty());
		args.add(governanceProperty);
		args.add((Object) types.toArray(UUID[]::new));
		if (filter.name() != null && !filter.name().isEmpty()) {
			sql.append(" AND strpos(lower(e.name), lower(?)) > 0");
			args.add(filter.name());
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
						rs.getString(5), rs.getBoolean(6), rs.getObject(7, UUID.class), rs.getString(8),
						rs.getString(9)),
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
