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

	// ---------------------------------------------------------------------------------------------------------
	// Technology diversity and the TRM kinds of the drift (change us-120-technology-diversity, D1 to D3)

	/**
	 * The metatypes (with their subtypes) a diversity statement reads, each an empty collection while its part is
	 * unset: the categories, the classified-in and instance-of connections, the preferred-standard connections and
	 * the metatypes of entities that are never counted as classified (the categories and the building blocks).
	 */
	public record DiversityTypes(Collection<UUID> categories, Collection<UUID> classifiedIn,
			Collection<UUID> instanceOf, Collection<UUID> preferred, Collection<UUID> excluded) {
	}

	/** A TRM category with the counts of its subtree. */
	public record CategoryRow(int id, String name, Integer parentId, int level, boolean leaf, int sbbCount,
			int entityCount, Integer preferredId, String preferredName) {
	}

	/** The categories (the part of {@link #DIVERSITY_SQL} shared by the list and the detail). */
	private static final String CATEGORY_TREE = """
			WITH RECURSIVE cat(id, name, parent, level, path) AS (
			    SELECT e.id, e.name, NULL::integer, 1, ARRAY[ROW(lower(e.name), e.name, e.id)]
			    FROM entities e
			    WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(:categories) AND e.id <> ALL(:retired)
			      AND (e.parent_entity_id IS NULL OR NOT EXISTS (
			          SELECT 1 FROM entities p
			          WHERE p.id = e.parent_entity_id AND p.deleted_at IS NULL AND p.metatype_id = ANY(:categories)
			            AND p.id <> ALL(:retired)))
			    UNION ALL
			    SELECT e.id, e.name, cat.id, cat.level + 1, cat.path || ROW(lower(e.name), e.name, e.id)
			    FROM entities e JOIN cat ON e.parent_entity_id = cat.id
			    WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(:categories) AND e.id <> ALL(:retired)
			      AND cat.level < 20),
			pairs(anc, des) AS (
			    SELECT id, id FROM cat
			    UNION ALL
			    SELECT p.anc, c.id FROM pairs p JOIN cat c ON c.parent = p.des),
			cls AS (
			    SELECT DISTINCT c.source_entity_id AS ent, c.target_entity_id AS cat
			    FROM entity_connections c
			    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(:classifiedIn)
			         AND ce.id <> ALL(:retired)
			    JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(:retired)
			         AND s.metatype_id <> ALL(:excluded)
			    WHERE c.target_entity_id IN (SELECT id FROM cat)),
			used AS (
			    SELECT DISTINCT c.source_entity_id AS ent, c.target_entity_id AS sbb
			    FROM entity_connections c
			    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(:instanceOf)
			         AND ce.id <> ALL(:retired)
			    JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL AND t.id <> ALL(:retired)
			    WHERE c.source_entity_id IN (SELECT ent FROM cls))""";

	private static final String DIVERSITY_SQL = CATEGORY_TREE + """

			SELECT cat.id, cat.name, cat.parent, cat.level,
			       NOT EXISTS (SELECT 1 FROM cat k WHERE k.parent = cat.id),
			       (SELECT count(DISTINCT u.sbb) FROM pairs p JOIN cls ON cls.cat = p.des JOIN used u ON u.ent = cls.ent
			        WHERE p.anc = cat.id),
			       (SELECT count(DISTINCT cls.ent) FROM pairs p JOIN cls ON cls.cat = p.des WHERE p.anc = cat.id),
			       ps.id, ps.name
			FROM cat
			LEFT JOIN LATERAL (
			    SELECT t.id, t.name
			    FROM entity_connections c
			    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(:preferred)
			         AND ce.id <> ALL(:retired)
			    JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL AND t.id <> ALL(:retired)
			    WHERE c.source_entity_id = cat.id
			    ORDER BY lower(t.name), t.id LIMIT 1) ps ON true
			ORDER BY cat.path""";

	/**
	 * The active categories of the scope in tree order (depth first, siblings by name ignoring case, then ID) with
	 * the numbers of the distinct SBBs in use and of the distinct classified entities in the category or one of its
	 * subcategories, and the preferred standard of the category itself (design D1). One statement; a category whose
	 * parent is no active category of the scope counts as a top-level one.
	 */
	public List<CategoryRow> diversity(DiversityTypes types, Collection<Integer> retired) {
		if (types.categories().isEmpty()) {
			return List.of();
		}
		Sql sql = sql(DIVERSITY_SQL, diversityParameters(types, retired));
		return this.jdbc.query(sql.text(), (rs, n) -> {
			int parent = rs.getInt(3);
			Integer parentId = rs.wasNull() ? null : parent;
			int preferred = rs.getInt(8);
			Integer preferredId = rs.wasNull() ? null : preferred;
			return new CategoryRow(rs.getInt(1), rs.getString(2), parentId, rs.getInt(4), rs.getBoolean(5),
					rs.getInt(6), rs.getInt(7), preferredId, rs.getString(9));
		}, sql.args());
	}

	/** The name of an active category of the scope, or empty. */
	public java.util.Optional<String> category(int id, Collection<UUID> categories, Collection<Integer> retired) {
		if (categories.isEmpty()) {
			return java.util.Optional.empty();
		}
		return this.jdbc.queryForList("""
				SELECT name FROM entities
				WHERE id = ? AND deleted_at IS NULL AND metatype_id = ANY(?) AND id <> ALL(?)""", String.class, id,
				(Object) categories.toArray(UUID[]::new), (Object) retired.toArray(Integer[]::new))
			.stream()
			.findFirst();
	}

	/** An entity of the detail with the categories of the subtree it is classified in. */
	public record DiversityEntity(int id, String name, UUID metatypeId, String metatypeName, String abbreviation,
			List<Ref> categories, int categoryCount) {
	}

	/** An SBB in use in a category with its status as stored, its role in the category and its entities. */
	public record DiversitySbb(int id, String name, String status, String role, int entityCount,
			List<DiversityEntity> entities) {
	}

	/**
	 * The SBBs in use in the subtree of the category: the first {@code sbbLimit} by number of entities descending,
	 * then name, with the first {@code entityLimit} entities of each (by name, then ID) and the number of all SBBs in
	 * {@code Listed.count()}. {@code roles} maps the connection metatypes to their role (preferred, accepted,
	 * deprecated). One statement.
	 */
	public Listed<DiversitySbb> diversitySbbs(int categoryId, DiversityTypes types, Map<UUID, String> roles,
			UUID statusProperty, Collection<Integer> retired, int sbbLimit, int entityLimit, int categoryLimit) {
		Map<String, Object> parameters = diversityParameters(types, retired);
		parameters.put("category", categoryId);
		parameters.put("status", statusProperty);
		parameters.put("sbbLimit", sbbLimit);
		parameters.put("entityLimit", entityLimit);
		parameters.put("preferredRole", rolesOf(roles, "preferred").toArray(UUID[]::new));
		parameters.put("acceptedRole", rolesOf(roles, "accepted").toArray(UUID[]::new));
		parameters.put("deprecatedRole", rolesOf(roles, "deprecated").toArray(UUID[]::new));
		Sql sql = sql("""
				WITH RECURSIVE sub(id) AS (
				    SELECT e.id FROM entities e
				    WHERE e.id = :category AND e.deleted_at IS NULL AND e.metatype_id = ANY(:categories)
				      AND e.id <> ALL(:retired)
				    UNION ALL
				    SELECT e.id FROM entities e JOIN sub ON e.parent_entity_id = sub.id
				    WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(:categories) AND e.id <> ALL(:retired)),
				cls AS (
				    SELECT DISTINCT c.source_entity_id AS ent, c.target_entity_id AS cat
				    FROM entity_connections c
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL
				         AND ce.metatype_id = ANY(:classifiedIn) AND ce.id <> ALL(:retired)
				    JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(:retired)
				         AND s.metatype_id <> ALL(:excluded)
				    WHERE c.target_entity_id IN (SELECT id FROM sub)),
				used AS (
				    SELECT DISTINCT c.source_entity_id AS ent, c.target_entity_id AS sbb
				    FROM entity_connections c
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL
				         AND ce.metatype_id = ANY(:instanceOf) AND ce.id <> ALL(:retired)
				    JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL AND t.id <> ALL(:retired)
				    WHERE c.source_entity_id IN (SELECT ent FROM cls)),
				counted AS (
				    SELECT u.sbb, count(DISTINCT u.ent) AS n FROM used u GROUP BY u.sbb),
				ranked AS (
				    SELECT k.sbb, k.n, t.name,
				           row_number() OVER (ORDER BY k.n DESC, lower(t.name), t.id) AS rn, count(*) OVER () AS total
				    FROM counted k JOIN entities t ON t.id = k.sbb),
				top AS (SELECT * FROM ranked WHERE rn <= :sbbLimit),
				ents AS (
				    SELECT u.sbb, u.ent, row_number() OVER (PARTITION BY u.sbb ORDER BY lower(e.name), e.id) AS rn
				    FROM used u JOIN top ON top.sbb = u.sbb JOIN entities e ON e.id = u.ent)
				SELECT top.sbb, top.name, v.value_enum, top.n, top.total,
				       (SELECT CASE WHEN ce.metatype_id = ANY(:preferredRole) THEN 'preferred'
				                    WHEN ce.metatype_id = ANY(:acceptedRole) THEN 'accepted'
				                    WHEN ce.metatype_id = ANY(:deprecatedRole) THEN 'deprecated' END
				        FROM entity_connections c
				        JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.id <> ALL(:retired)
				             AND (ce.metatype_id = ANY(:preferredRole) OR ce.metatype_id = ANY(:acceptedRole)
				                  OR ce.metatype_id = ANY(:deprecatedRole))
				        WHERE c.source_entity_id = :category AND c.target_entity_id = top.sbb
				        ORDER BY CASE WHEN ce.metatype_id = ANY(:preferredRole) THEN 0
				                      WHEN ce.metatype_id = ANY(:acceptedRole) THEN 1 ELSE 2 END LIMIT 1),
				       e.id, e.name, e.metatype_id, m.name, m.abbreviation,
				       (SELECT array_agg(k.id ORDER BY lower(k.name), k.id) FROM cls JOIN entities k ON k.id = cls.cat
				        WHERE cls.ent = e.id),
				       (SELECT array_agg(k.name ORDER BY lower(k.name), k.id) FROM cls JOIN entities k ON k.id = cls.cat
				        WHERE cls.ent = e.id)
				FROM top
				LEFT JOIN entity_property_values v ON v.entity_id = top.sbb AND v.property_def_id = :status
				LEFT JOIN ents ON ents.sbb = top.sbb AND ents.rn <= :entityLimit
				LEFT JOIN entities e ON e.id = ents.ent
				LEFT JOIN metatypes m ON m.id = e.metatype_id
				ORDER BY top.rn, ents.rn""", parameters);
		Map<Integer, Object[]> sbbs = new LinkedHashMap<>();
		Map<Integer, List<DiversityEntity>> entities = new LinkedHashMap<>();
		int[] total = { 0 };
		this.jdbc.query(sql.text(), (rs) -> {
			int sbb = rs.getInt(1);
			total[0] = rs.getInt(5);
			sbbs.putIfAbsent(sbb, new Object[] { rs.getString(2), rs.getString(3), rs.getInt(4), rs.getString(6) });
			List<DiversityEntity> list = entities.computeIfAbsent(sbb, (key) -> new ArrayList<>());
			int entity = rs.getInt(7);
			if (!rs.wasNull()) {
				list.add(diversityEntity(rs, entity, 8, categoryLimit));
			}
		}, sql.args());
		List<DiversitySbb> items = new ArrayList<>();
		sbbs.forEach((id, row) -> items.add(new DiversitySbb(id, (String) row[0], (String) row[1],
				(row[3] != null) ? (String) row[3] : "not-listed", (Integer) row[2], List.copyOf(entities.get(id)))));
		return new Listed<>(items, total[0]);
	}

	/**
	 * The classified entities of the subtree without product (design D2, D3): by name, then ID, at most {@code limit}
	 * with their number, each with the categories of the subtree it is classified in.
	 */
	public Listed<DiversityEntity> withoutProductIn(int categoryId, DiversityTypes types, Collection<Integer> retired,
			int limit, int categoryLimit) {
		Map<String, Object> parameters = diversityParameters(types, retired);
		parameters.put("category", categoryId);
		parameters.put("limit", limit);
		Sql sql = sql("""
				WITH RECURSIVE sub(id) AS (
				    SELECT e.id FROM entities e
				    WHERE e.id = :category AND e.deleted_at IS NULL AND e.metatype_id = ANY(:categories)
				      AND e.id <> ALL(:retired)
				    UNION ALL
				    SELECT e.id FROM entities e JOIN sub ON e.parent_entity_id = sub.id
				    WHERE e.deleted_at IS NULL AND e.metatype_id = ANY(:categories) AND e.id <> ALL(:retired)),
				cls AS (
				    SELECT DISTINCT c.source_entity_id AS ent, c.target_entity_id AS cat
				    FROM entity_connections c
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL
				         AND ce.metatype_id = ANY(:classifiedIn) AND ce.id <> ALL(:retired)
				    JOIN entities s ON s.id = c.source_entity_id AND s.deleted_at IS NULL AND s.id <> ALL(:retired)
				         AND s.metatype_id <> ALL(:excluded)
				    WHERE c.target_entity_id IN (SELECT id FROM sub))
				SELECT e.id, e.name, e.metatype_id, m.name, m.abbreviation,
				       (SELECT array_agg(k.id ORDER BY lower(k.name), k.id) FROM cls JOIN entities k ON k.id = cls.cat
				        WHERE cls.ent = e.id),
				       (SELECT array_agg(k.name ORDER BY lower(k.name), k.id) FROM cls JOIN entities k ON k.id = cls.cat
				        WHERE cls.ent = e.id),
				       count(*) OVER ()
				FROM (SELECT DISTINCT ent FROM cls) d
				JOIN entities e ON e.id = d.ent
				JOIN metatypes m ON m.id = e.metatype_id
				WHERE NOT EXISTS (
				    SELECT 1 FROM entity_connections c
				    JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL
				         AND ce.metatype_id = ANY(:instanceOf) AND ce.id <> ALL(:retired)
				    JOIN entities t ON t.id = c.target_entity_id AND t.deleted_at IS NULL AND t.id <> ALL(:retired)
				    WHERE c.source_entity_id = e.id)
				ORDER BY lower(e.name), e.id LIMIT :limit""", parameters);
		List<DiversityEntity> items = new ArrayList<>();
		int[] total = { 0 };
		this.jdbc.query(sql.text(), (rs) -> {
			total[0] = rs.getInt(8);
			items.add(diversityEntity(rs, rs.getInt(1), 2, categoryLimit));
		}, sql.args());
		return new Listed<>(items, total[0]);
	}

	/** An entity read from the columns name, metatype ID, metatype name, abbreviation, category IDs and names. */
	private static DiversityEntity diversityEntity(java.sql.ResultSet rs, int id, int column, int categoryLimit)
			throws java.sql.SQLException {
		Integer[] ids = (Integer[]) rs.getArray(column + 4).getArray();
		String[] names = (String[]) rs.getArray(column + 5).getArray();
		List<Ref> categories = new ArrayList<>();
		for (int i = 0; i < Math.min(ids.length, categoryLimit); i++) {
			categories.add(new Ref(ids[i], names[i]));
		}
		return new DiversityEntity(id, rs.getString(column), rs.getObject(column + 1, UUID.class),
				rs.getString(column + 2), rs.getString(column + 3), List.copyOf(categories), ids.length);
	}

	private static Collection<UUID> rolesOf(Map<UUID, String> roles, String role) {
		return roles.entrySet().stream().filter((entry) -> entry.getValue().equals(role)).map(Map.Entry::getKey).toList();
	}

	private static Map<String, Object> diversityParameters(DiversityTypes types, Collection<Integer> retired) {
		Map<String, Object> parameters = new java.util.HashMap<>();
		parameters.put("categories", types.categories().toArray(UUID[]::new));
		parameters.put("classifiedIn", types.classifiedIn().toArray(UUID[]::new));
		parameters.put("instanceOf", types.instanceOf().toArray(UUID[]::new));
		parameters.put("preferred", types.preferred().toArray(UUID[]::new));
		parameters.put("excluded", types.excluded().toArray(UUID[]::new));
		parameters.put("retired", retired.toArray(Integer[]::new));
		return parameters;
	}

	/** A statement with its positional arguments, built from named parameters. */
	private record Sql(String text, Object[] args) {
	}

	private static final java.util.regex.Pattern NAMED = java.util.regex.Pattern.compile("(?<!:):([a-zA-Z]+)");

	/** Replaces {@code :name} by {@code ?} and lists the arguments in the order of their use. */
	private static Sql sql(String template, Map<String, Object> parameters) {
		java.util.regex.Matcher matcher = NAMED.matcher(template);
		StringBuilder text = new StringBuilder();
		List<Object> args = new ArrayList<>();
		while (matcher.find()) {
			String name = matcher.group(1);
			if (!parameters.containsKey(name)) {
				throw new IllegalStateException("no value for :" + name);
			}
			args.add(parameters.get(name));
			matcher.appendReplacement(text, "?");
		}
		matcher.appendTail(text);
		return new Sql(text.toString(), args.toArray());
	}

	/** An entity that deviates from the TRM standard, or is classified without product, in a category. */
	public record TrmUse(int sourceId, String sourceName, UUID sourceMetatypeId, String sourceMetatypeName,
			String sourceAbbreviation, int categoryId, String categoryName) {
	}

	/**
	 * The TRM deviations of the scope (design D3): the conditions of {@code ContinuumStore.trmDeviations}, over all
	 * active entities, with the entities and connections of {@code retired} left out; by entity name (ignoring case),
	 * ID, then category name, ID. One query. Empty while a type collection is empty.
	 */
	public List<TrmUse> trmDeviations(Collection<UUID> classifiedInTypes, Collection<UUID> instanceOfTypes,
			Collection<UUID> standardTypes, Collection<Integer> retired) {
		if (classifiedInTypes.isEmpty() || instanceOfTypes.isEmpty() || standardTypes.isEmpty()) {
			return List.of();
		}
		Sql sql = sql("""
				SELECT c.source_entity_id, src.name, src.metatype_id, sm.name, sm.abbreviation, cat.id, cat.name
				FROM entity_connections c
				JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(:classifiedIn)
				     AND ce.id <> ALL(:retired)
				JOIN entities src ON src.id = c.source_entity_id AND src.deleted_at IS NULL AND src.id <> ALL(:retired)
				JOIN metatypes sm ON sm.id = src.metatype_id
				JOIN entities cat ON cat.id = c.target_entity_id AND cat.deleted_at IS NULL AND cat.id <> ALL(:retired)
				WHERE EXISTS (
				      SELECT 1 FROM entity_connections a
				      JOIN entities ae ON ae.id = a.entity_id AND ae.deleted_at IS NULL AND ae.metatype_id = ANY(:standards)
				           AND ae.id <> ALL(:retired)
				      JOIN entities at ON at.id = a.target_entity_id AND at.deleted_at IS NULL AND at.id <> ALL(:retired)
				      WHERE a.source_entity_id = cat.id)
				  AND EXISTS (
				      SELECT 1 FROM entity_connections i
				      JOIN entities ie ON ie.id = i.entity_id AND ie.deleted_at IS NULL AND ie.metatype_id = ANY(:instanceOf)
				           AND ie.id <> ALL(:retired)
				      JOIN entities it ON it.id = i.target_entity_id AND it.deleted_at IS NULL AND it.id <> ALL(:retired)
				      WHERE i.source_entity_id = src.id
				        AND NOT EXISTS (
				            SELECT 1 FROM entity_connections a
				            JOIN entities ae ON ae.id = a.entity_id AND ae.deleted_at IS NULL
				                 AND ae.metatype_id = ANY(:standards) AND ae.id <> ALL(:retired)
				            WHERE a.source_entity_id = cat.id AND a.target_entity_id = it.id))
				ORDER BY lower(src.name), src.id, lower(cat.name), cat.name, cat.id""",
				Map.of("classifiedIn", classifiedInTypes.toArray(UUID[]::new), "instanceOf",
						instanceOfTypes.toArray(UUID[]::new), "standards", standardTypes.toArray(UUID[]::new),
						"retired", retired.toArray(Integer[]::new)));
		return this.jdbc.query(sql.text(), (rs, n) -> trmUse(rs), sql.args());
	}

	/**
	 * The entities classified in an active TRM category of the scope that are the source of no active instance-of
	 * connection to an active entity (design D3), with the categories; the entities of the {@code excluded}
	 * metatypes (the categories and the building blocks, which are no users of a product) are left out. One query.
	 */
	public List<TrmUse> classifiedWithoutProduct(Collection<UUID> categoryTypes, Collection<UUID> classifiedInTypes,
			Collection<UUID> instanceOfTypes, Collection<UUID> excluded, Collection<Integer> retired) {
		if (categoryTypes.isEmpty() || classifiedInTypes.isEmpty() || instanceOfTypes.isEmpty()) {
			return List.of();
		}
		Sql sql = sql("""
				SELECT c.source_entity_id, src.name, src.metatype_id, sm.name, sm.abbreviation, cat.id, cat.name
				FROM entity_connections c
				JOIN entities ce ON ce.id = c.entity_id AND ce.deleted_at IS NULL AND ce.metatype_id = ANY(:classifiedIn)
				     AND ce.id <> ALL(:retired)
				JOIN entities src ON src.id = c.source_entity_id AND src.deleted_at IS NULL AND src.id <> ALL(:retired)
				     AND src.metatype_id <> ALL(:excluded)
				JOIN metatypes sm ON sm.id = src.metatype_id
				JOIN entities cat ON cat.id = c.target_entity_id AND cat.deleted_at IS NULL AND cat.id <> ALL(:retired)
				     AND cat.metatype_id = ANY(:categories)
				WHERE NOT EXISTS (
				    SELECT 1 FROM entity_connections i
				    JOIN entities ie ON ie.id = i.entity_id AND ie.deleted_at IS NULL AND ie.metatype_id = ANY(:instanceOf)
				         AND ie.id <> ALL(:retired)
				    JOIN entities it ON it.id = i.target_entity_id AND it.deleted_at IS NULL AND it.id <> ALL(:retired)
				    WHERE i.source_entity_id = src.id)
				ORDER BY lower(src.name), src.id, lower(cat.name), cat.name, cat.id""",
				Map.of("classifiedIn", classifiedInTypes.toArray(UUID[]::new), "instanceOf",
						instanceOfTypes.toArray(UUID[]::new), "categories", categoryTypes.toArray(UUID[]::new),
						"excluded", excluded.toArray(UUID[]::new), "retired", retired.toArray(Integer[]::new)));
		return this.jdbc.query(sql.text(), (rs, n) -> trmUse(rs), sql.args());
	}

	private static TrmUse trmUse(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new TrmUse(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5),
				rs.getInt(6), rs.getString(7));
	}

	private static Object array(Collection<Integer> ids) {
		return "{" + String.join(",", ids.stream().map(String::valueOf).toList()) + "}";
	}

	private static Abb abb(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new Abb(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5),
				rs.getObject(6, UUID.class), rs.getString(7), rs.getString(8));
	}

}
