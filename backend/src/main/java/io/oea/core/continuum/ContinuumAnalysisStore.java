package io.oea.core.continuum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads behind the conformance analysis of the Enterprise Continuum (design D1 to D6 of us-118-abb-coverage;
 * ADR-051: SQL only in core). Every method is one statement, so that the number of statements of a request does not
 * depend on the number of ABBs or entities. {@code retired} is the set of entity IDs a scope removes (elements and
 * connections, see {@code PlateauContentStore.retiredIn}); an empty set is the whole repository. Deleted entities
 * and connections are never read. Callers run in a transaction.
 */
@Repository
public class ContinuumAnalysisStore {

	private final JdbcTemplate jdbc;

	public ContinuumAnalysisStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The texts of enum values by ID; an unknown ID is left out. */
	public Map<UUID, String> enumValues(Collection<UUID> ids) {
		Map<UUID, String> texts = new LinkedHashMap<>();
		if (ids.isEmpty()) {
			return texts;
		}
		this.jdbc.query("SELECT id, value FROM property_enum_values WHERE id = ANY(?)",
				(rs) -> {
					texts.put(rs.getObject(1, UUID.class), rs.getString(2));
				}, (Object) ids.toArray(UUID[]::new));
		return texts;
	}

	/** An ABB of a scope as stored: the level and the architecture status are not yet checked for visibility. */
	public record Abb(int id, String name, UUID metatypeId, String metatypeName, String abbreviation, UUID levelId,
			String level, String status) {
	}

	private static final String ABB_COLUMNS = """
			SELECT e.id, e.name, e.metatype_id, m.name, m.abbreviation, ev.id, lv.value_enum, ags.value_enum
			FROM entities e
			JOIN metatypes m ON m.id = e.metatype_id
			LEFT JOIN entity_property_values lv ON lv.entity_id = e.id AND lv.property_def_id = ?
			LEFT JOIN property_enum_values ev ON ev.property_def_id = ? AND ev.value = lv.value_enum
			LEFT JOIN entity_property_values ags ON ags.entity_id = e.id AND ags.property_def_id = ?
			WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(?) AND e.id <> ALL(?)""";

	/** The active ABBs of the scope by name (ignoring case), then ID; one query. */
	public List<Abb> abbs(Collection<UUID> abbTypes, Collection<Integer> retired, UUID levelProperty,
			UUID statusProperty) {
		if (abbTypes.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query(ABB_COLUMNS + " ORDER BY lower(e.name), e.id", ContinuumAnalysisStore::abb,
				levelProperty, levelProperty, statusProperty, (Object) abbTypes.toArray(UUID[]::new),
				(Object) retired.toArray(Integer[]::new));
	}

	/** One active ABB of the scope, or empty. */
	public java.util.Optional<Abb> abb(int id, Collection<UUID> abbTypes, Collection<Integer> retired,
			UUID levelProperty, UUID statusProperty) {
		if (abbTypes.isEmpty()) {
			return java.util.Optional.empty();
		}
		return this.jdbc
			.query(ABB_COLUMNS + " AND e.id = ?", ContinuumAnalysisStore::abb, levelProperty, levelProperty,
					statusProperty, (Object) abbTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new),
					id)
			.stream()
			.findFirst();
	}

	/** The statement of {@link #counts}: three aggregates over the connections by target (design D6). */
	public static final String COUNTS_SQL = """
				WITH conforming AS (
				    SELECT c.target_entity_id AS abb, count(DISTINCT c.source_entity_id) AS n
				    FROM entity_connections c
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				         AND ce.id <> ALL(?)
				    JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(?)
				    WHERE c.target_entity_id = ANY(?)
				    GROUP BY c.target_entity_id),
				implementing AS (
				    SELECT DISTINCT c.target_entity_id AS abb, c.source_entity_id AS sbb
				    FROM entity_connections c
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				         AND ce.id <> ALL(?)
				    JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(?)
				    WHERE c.target_entity_id = ANY(?)),
				implementing_count AS (SELECT abb, count(*) AS n FROM implementing GROUP BY abb),
				via AS (
				    SELECT i.abb, count(DISTINCT c.source_entity_id) AS n
				    FROM implementing i
				    JOIN entity_connections c ON c.target_entity_id = i.sbb
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				         AND ce.id <> ALL(?)
				    JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(?)
				    GROUP BY i.abb)
				SELECT a.id, coalesce(cf.n, 0), coalesce(ic.n, 0), coalesce(v.n, 0)
				FROM unnest(?::int[]) AS a(id)
				LEFT JOIN conforming cf ON cf.abb = a.id
				LEFT JOIN implementing_count ic ON ic.abb = a.id
				LEFT JOIN via v ON v.abb = a.id""";

	/** The three counts of an ABB. */
	public record Counts(int conforming, int implementing, int viaSbb) {

		public static final Counts NONE = new Counts(0, 0, 0);

	}

	/**
	 * The counts of the ABBs (design D1): the distinct active entities that conform to an ABB, the distinct active
	 * entities that implement it, and the distinct active entities that are an instance of one of these; the
	 * connections are active, of the metatypes (and their subtypes) given, and so are both ends. An empty set of
	 * metatypes counts nothing. One statement with three aggregates.
	 */
	public Map<Integer, Counts> counts(Collection<Integer> abbIds, Collection<UUID> conformsTypes,
			Collection<UUID> implementsTypes, Collection<UUID> instanceOfTypes, Collection<Integer> retired) {
		Map<Integer, Counts> counts = new LinkedHashMap<>();
		if (abbIds.isEmpty()) {
			return counts;
		}
		this.jdbc.query(COUNTS_SQL, (rs) -> {
			counts.put(rs.getInt(1), new Counts(rs.getInt(2), rs.getInt(3), rs.getInt(4)));
		}, (Object) conformsTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new),
				(Object) retired.toArray(Integer[]::new), (Object) abbIds.toArray(Integer[]::new),
				(Object) implementsTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new),
				(Object) retired.toArray(Integer[]::new), (Object) abbIds.toArray(Integer[]::new),
				(Object) instanceOfTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new),
				(Object) retired.toArray(Integer[]::new), array(abbIds));
		return counts;
	}

	/** An entity named by ID and name. */
	public record Ref(int entityId, String name) {
	}

	/**
	 * The implementing SBBs of each ABB: the first {@code limit} by name (ignoring case), then ID, of the distinct
	 * active entities that are the source of an active implements connection to it; one query.
	 */
	public Map<Integer, List<Ref>> implementing(Collection<Integer> abbIds, Collection<UUID> implementsTypes,
			Collection<Integer> retired, int limit) {
		Map<Integer, List<Ref>> result = new LinkedHashMap<>();
		if (abbIds.isEmpty() || implementsTypes.isEmpty()) {
			return result;
		}
		this.jdbc.query("""
				SELECT abb, sbb, name FROM (
				    SELECT x.abb, x.sbb, x.name, row_number() OVER (PARTITION BY x.abb ORDER BY lower(x.name), x.sbb) AS rn
				    FROM (SELECT DISTINCT c.target_entity_id AS abb, s.id AS sbb, s.name AS name
				          FROM entity_connections c
				          JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				               AND ce.id <> ALL(?)
				          JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(?)
				          WHERE c.target_entity_id = ANY(?)) x) y
				WHERE rn <= ? ORDER BY abb, rn""", (rs) -> {
			result.computeIfAbsent(rs.getInt(1), (key) -> new ArrayList<>()).add(new Ref(rs.getInt(2), rs.getString(3)));
		}, (Object) implementsTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new),
				(Object) retired.toArray(Integer[]::new), (Object) abbIds.toArray(Integer[]::new), limit);
		return result;
	}

	/** An implementing SBB of the detail with its stored status and its active instances. */
	public record Sbb(int id, String name, String status, int instanceCount) {
	}

	/** At most {@code limit} rows of a list and the number of all. */
	public record Listed<T>(List<T> items, int count) {
	}

	/**
	 * The implementing SBBs of the ABB by name, then ID, at most {@code limit}, with the stored value of the status
	 * property and the number of active entities that are an instance of each (a count of the scope).
	 */
	public Listed<Sbb> implementingDetail(int abbId, Collection<UUID> implementsTypes, Collection<UUID> instanceOfTypes,
			UUID statusProperty, Collection<Integer> retired, int limit) {
		List<Object[]> rows = new ArrayList<>();
		if (implementsTypes.isEmpty()) {
			return new Listed<>(List.of(), 0);
		}
		int[] total = { 0 };
		this.jdbc.query("""
				SELECT s.id, s.name, v.value_enum, count(*) OVER (),
				       (SELECT count(DISTINCT ic.source_entity_id)
				        FROM entity_connections ic
				        JOIN entities ice ON ice.id = ic.entity_id AND ice.deleted_at IS NULL
				             AND ice.metatype_id = ANY(?) AND ice.id <> ALL(?)
				        JOIN entities i ON i.id = ic.source_entity_id AND i.deleted_at IS NULL AND i.id <> ALL(?)
				        WHERE ic.target_entity_id = s.id)
				FROM (SELECT DISTINCT c.source_entity_id AS sbb
				      FROM entity_connections c
				      JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				           AND ce.id <> ALL(?)
				      WHERE c.target_entity_id = ?) d
				JOIN entities s ON s.id = d.sbb AND s.deleted_at IS NULL AND s.id <> ALL(?)
				LEFT JOIN entity_property_values v ON v.entity_id = s.id AND v.property_def_id = ?
				ORDER BY lower(s.name), s.id LIMIT ?""", (rs) -> {
			total[0] = rs.getInt(4);
			rows.add(new Object[] { rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(5) });
		}, (Object) instanceOfTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new),
				(Object) retired.toArray(Integer[]::new), (Object) implementsTypes.toArray(UUID[]::new),
				(Object) retired.toArray(Integer[]::new), abbId, (Object) retired.toArray(Integer[]::new),
				statusProperty, limit);
		List<Sbb> items = rows.stream()
			.map((row) -> new Sbb((Integer) row[0], (String) row[1], (String) row[2], (Integer) row[3]))
			.toList();
		return new Listed<>(items, total[0]);
	}

	/** A conforming entity or an entity via SBB of the detail, with the implementing SBBs it is an instance of. */
	public record Member(int id, String name, java.util.UUID metatypeId, String metatypeName, String abbreviation,
			List<Ref> via, int viaCount) {
	}

	/** The conforming entities of the ABB by name (ignoring case), then ID, at most {@code limit}, with their number. */
	public Listed<Member> conformingDetail(int abbId, Collection<UUID> conformsTypes, Collection<Integer> retired,
			int limit) {
		if (conformsTypes.isEmpty()) {
			return new Listed<>(List.of(), 0);
		}
		List<Member> items = new ArrayList<>();
		int[] total = { 0 };
		this.jdbc.query("""
				SELECT s.id, s.name, s.metatype_id, m.name, m.abbreviation, count(*) OVER ()
				FROM (SELECT DISTINCT c.source_entity_id AS src
				      FROM entity_connections c
				      JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				           AND ce.id <> ALL(?)
				      WHERE c.target_entity_id = ?) d
				JOIN entities s ON s.id = d.src AND s.deleted_at IS NULL AND s.id <> ALL(?)
				JOIN metatypes m ON m.id = s.metatype_id
				ORDER BY lower(s.name), s.id LIMIT ?""", (rs) -> {
			total[0] = rs.getInt(6);
			items.add(new Member(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
					rs.getString(5), List.of(), 0));
		}, (Object) conformsTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new), abbId,
				(Object) retired.toArray(Integer[]::new), limit);
		return new Listed<>(items, total[0]);
	}

	/**
	 * The entities via SBB of the ABB by name (ignoring case), then ID, at most {@code limit}, with their number; each
	 * with the implementing SBBs it is an instance of (the first {@code viaLimit} by name, and their number).
	 */
	public Listed<Member> instancesDetail(int abbId, Collection<UUID> implementsTypes,
			Collection<UUID> instanceOfTypes, Collection<Integer> retired, int limit, int viaLimit) {
		if (implementsTypes.isEmpty() || instanceOfTypes.isEmpty()) {
			return new Listed<>(List.of(), 0);
		}
		List<Member> items = new ArrayList<>();
		int[] total = { 0 };
		this.jdbc.query("""
				WITH implementing AS (
				    SELECT DISTINCT s.id AS sbb, s.name AS name
				    FROM entity_connections c
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				         AND ce.id <> ALL(?)
				    JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(?)
				    WHERE c.target_entity_id = ?),
				uses AS (
				    SELECT DISTINCT c.source_entity_id AS src, i.sbb, i.name AS sbb_name
				    FROM implementing i
				    JOIN entity_connections c ON c.target_entity_id = i.sbb
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				         AND ce.id <> ALL(?)),
				grouped AS (
				    SELECT u.src, array_agg(u.sbb ORDER BY lower(u.sbb_name), u.sbb) AS ids,
				           array_agg(u.sbb_name ORDER BY lower(u.sbb_name), u.sbb) AS names
				    FROM uses u GROUP BY u.src)
				SELECT s.id, s.name, s.metatype_id, m.name, m.abbreviation, g.ids, g.names, count(*) OVER ()
				FROM grouped g
				JOIN entities s ON s.id = g.src AND s.deleted_at IS NULL AND s.id <> ALL(?)
				JOIN metatypes m ON m.id = s.metatype_id
				ORDER BY lower(s.name), s.id LIMIT ?""", (rs) -> {
			total[0] = rs.getInt(8);
			Integer[] ids = (Integer[]) rs.getArray(6).getArray();
			String[] names = (String[]) rs.getArray(7).getArray();
			List<Ref> via = new ArrayList<>();
			for (int i = 0; i < Math.min(ids.length, viaLimit); i++) {
				via.add(new Ref(ids[i], names[i]));
			}
			items.add(new Member(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
					rs.getString(5), List.copyOf(via), ids.length));
		}, (Object) implementsTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new),
				(Object) retired.toArray(Integer[]::new), abbId, (Object) instanceOfTypes.toArray(UUID[]::new),
				(Object) retired.toArray(Integer[]::new), (Object) retired.toArray(Integer[]::new), limit);
		return new Listed<>(items, total[0]);
	}

	/** The statement of {@link #uses} (design D4, D6). */
	public static final String USES_SQL = """
				SELECT c.source_entity_id, s.name, s.metatype_id, sm.name, sm.abbreviation, t.id, t.name, v.value_enum
				FROM entity_connections c
				JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(?)
				     AND ce.id <> ALL(?)
				JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(?)
				JOIN metatypes sm ON sm.id = s.metatype_id
				JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL AND t.id <> ALL(?)
				LEFT JOIN entity_property_values v ON v.entity_id = t.id AND v.property_def_id = ?
				WHERE v.value_enum = ANY(?) OR t.id = ANY(?)""";

	/** An entity that uses a product: the source of an instance-of connection to an active entity with a status value. */
	public record Use(int sourceId, String sourceName, UUID sourceMetatypeId, String sourceMetatypeName,
			String sourceAbbreviation, int productId, String productName, String value) {
	}

	/**
	 * The instance-of uses of the scope (design D4): active connections of the metatypes between active entities
	 * where the target has one of the stored {@code values} of the status property, or is one of {@code plannedTargets}
	 * (whose planned value the caller applies); the value is the stored one. One query.
	 */
	public List<Use> uses(Collection<UUID> instanceOfTypes, Collection<Integer> retired, UUID statusProperty,
			Collection<String> values, Collection<Integer> plannedTargets) {
		if (instanceOfTypes.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query(USES_SQL,
				(rs, n) -> new Use(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
						rs.getString(5), rs.getInt(6), rs.getString(7), rs.getString(8)),
				(Object) instanceOfTypes.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new),
				(Object) retired.toArray(Integer[]::new), (Object) retired.toArray(Integer[]::new), statusProperty,
				(Object) values.toArray(String[]::new), (Object) plannedTargets.toArray(Integer[]::new));
	}

	/**
	 * The coverage of target ABBs for a blueprint (design D8): per ABB whether an active entity conforms to it or is
	 * an instance of an implementing SBB, in the scope; the ABBs themselves need not be active in the scope, an ABB
	 * retired in it is never covered. One statement.
	 */
	public java.util.Set<Integer> covered(Collection<Integer> abbIds, Collection<UUID> conformsTypes,
			Collection<UUID> implementsTypes, Collection<UUID> instanceOfTypes, Collection<Integer> retired) {
		Map<Integer, Counts> counts = counts(abbIds.stream().filter((id) -> !retired.contains(id)).toList(),
				conformsTypes, implementsTypes, instanceOfTypes, retired);
		java.util.Set<Integer> covered = new java.util.HashSet<>();
		counts.forEach((id, count) -> {
			if (count.conforming() + count.viaSbb() > 0) {
				covered.add(id);
			}
		});
		return covered;
	}

	private static Object array(Collection<Integer> ids) {
		return "{" + String.join(",", ids.stream().map(String::valueOf).toList()) + "}";
	}

	private static Abb abb(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new Abb(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5),
				rs.getObject(6, UUID.class), rs.getString(7), rs.getString(8));
	}

}
