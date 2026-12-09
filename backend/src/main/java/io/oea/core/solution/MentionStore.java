package io.oea.core.solution;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads behind entity mentions (design D2 and D4 of us-073-entity-mentions; US-073, REQ-070): the names of
 * entities and proposed entities by ID, in the repository or in the state of a solution, and the entities and
 * proposed entities a solution document can mention. The state of a solution is the content of the layers of its
 * plateau ({@link PlateauContentStore#CONTENT}) with the solution's own deltas applied. Only names, metatypes and
 * IDs are read.
 */
@Repository
public class MentionStore {

	/** The planned names of the solution's own deltas {@code modified}; one parameter, the solution. */
	private static final String OWN = """
			, own AS (
			    SELECT d.entity_id,
			           (SELECT v.after_value_text FROM entity_delta_property_values v
			            WHERE v.delta_id = d.id AND v.system_field = 'name') AS name
			    FROM entity_deltas d WHERE d.solution_id = ? AND d.delta_type = 'modified')
			""";

	/**
	 * The targets of a mention in a solution document; parameters: the layers, the solution (own deltas), the
	 * solution (own proposals).
	 */
	private static final String TARGETS = PlateauContentStore.CONTENT + OWN + """
			, targets AS (
			    SELECT c.entity_id, NULL::uuid AS delta_id, coalesce(o.name, c.name) AS name, m.id AS metatype_id,
			           m.name AS metatype_name, m.abbreviation AS metatype_abbreviation, c.sort_key
			    FROM content c
			    JOIN metatypes m ON m.id = c.metatype_id AND NOT m.is_connection
			    LEFT JOIN own o ON o.entity_id = c.entity_id
			    WHERE c.delta_id IS NULL
			    UNION ALL
			    SELECT NULL, c.delta_id, c.name, m.id, m.name, m.abbreviation, c.sort_key
			    FROM content c
			    JOIN metatypes m ON m.id = c.metatype_id AND NOT m.is_connection AND m.mentionable_before_go_live
			    WHERE c.delta_id IS NOT NULL
			    UNION ALL
			    SELECT NULL, d.id, d.name, m.id, m.name, m.abbreviation, 'p' || d.id::text
			    FROM entity_deltas d
			    JOIN metatypes m ON m.id = d.metatype_id AND NOT m.is_connection AND m.mentionable_before_go_live
			    WHERE d.solution_id = ? AND d.delta_type = 'new' AND d.entity_id IS NULL)
			""";

	private static final String FROM_TARGETS = " FROM targets t WHERE strpos(lower(t.name), lower(?)) > 0";

	private final JdbcTemplate jdbc;

	private final PlateauContentStore content;

	public MentionStore(JdbcTemplate jdbc, PlateauContentStore content) {
		this.jdbc = jdbc;
		this.content = content;
	}

	/** The name of an entity. */
	public record EntityName(int id, String name) {
	}

	/** The name of a delta {@code new}; {@code entityId} is {@code null} for a proposed entity. */
	public record DeltaName(UUID deltaId, String name, Integer entityId) {
	}

	/** An entity or a proposed entity a mention can name; exactly one of {@code entityId} and {@code deltaId} is set. */
	public record Target(Integer entityId, UUID deltaId, String name, UUID metatypeId, String metatypeName,
			String metatypeAbbreviation) {
	}

	/** The layers of the solution (see {@link PlateauContentStore#layers}). */
	public List<UUID> layers(UUID solutionId) {
		return this.content.layers(solutionId);
	}

	/** The active entities, elements and connections, with their repository names, by ID. */
	public List<EntityName> repositoryNames(List<Integer> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("SELECT id, name FROM entities WHERE id = ANY (?::int[]) AND deleted_at IS NULL ORDER BY id",
				(rs, n) -> new EntityName(rs.getInt(1), rs.getString(2)), intArray(ids));
	}

	/** The deltas {@code new} that have gone live, with the name and ID of their active entity, by delta ID. */
	public List<DeltaName> repositoryDeltaNames(List<UUID> deltaIds) {
		if (deltaIds.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT d.id, e.name, e.id FROM entity_deltas d JOIN entities e ON e.id = d.entity_id
				WHERE d.id = ANY (?::uuid[]) AND d.delta_type = 'new' AND e.deleted_at IS NULL ORDER BY d.id""",
				(rs, n) -> new DeltaName(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3)),
				uuidArray(deltaIds));
	}

	/** The entities of the content of the solution with their names in its state, by ID. */
	public List<EntityName> solutionNames(List<UUID> layers, UUID solutionId, List<Integer> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query(PlateauContentStore.CONTENT + OWN + """
				SELECT c.entity_id, coalesce(o.name, c.name) FROM content c LEFT JOIN own o ON o.entity_id = c.entity_id
				WHERE c.entity_id = ANY (?::int[]) ORDER BY c.entity_id""",
				(rs, n) -> new EntityName(rs.getInt(1), rs.getString(2)), uuidArray(layers), solutionId, intArray(ids));
	}

	/**
	 * The deltas {@code new} in the state of the solution, by delta ID: a proposal of the solution or of a layer
	 * with its proposed name, and a delta that has gone live as its entity with the name in the state.
	 */
	public List<DeltaName> solutionDeltaNames(List<UUID> layers, UUID solutionId, List<UUID> deltaIds) {
		if (deltaIds.isEmpty()) {
			return List.of();
		}
		String array = uuidArray(deltaIds);
		return this.jdbc.query(PlateauContentStore.CONTENT + OWN + """
				SELECT d.id, coalesce(o.name, c.name), c.entity_id
				FROM entity_deltas d
				JOIN content c ON c.entity_id = d.entity_id
				LEFT JOIN own o ON o.entity_id = c.entity_id
				WHERE d.id = ANY (?::uuid[]) AND d.delta_type = 'new'
				UNION ALL
				SELECT c.delta_id, c.name, NULL FROM content c WHERE c.delta_id = ANY (?::uuid[])
				UNION ALL
				SELECT d.id, d.name, NULL FROM entity_deltas d
				WHERE d.solution_id = ? AND d.delta_type = 'new' AND d.entity_id IS NULL AND d.id = ANY (?::uuid[])
				ORDER BY 1""",
				(rs, n) -> new DeltaName(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, Integer.class)),
				uuidArray(layers), solutionId, array, array, solutionId, array);
	}

	/** The number of targets whose name contains the search text, ignoring case. */
	public long countTargets(List<UUID> layers, UUID solutionId, String search) {
		return this.jdbc.queryForObject(TARGETS + "SELECT count(*)" + FROM_TARGETS, Long.class, uuidArray(layers),
				solutionId, solutionId, search);
	}

	/** One page of the targets whose name contains the search text, by name ignoring case, then entity or delta. */
	public List<Target> targets(List<UUID> layers, UUID solutionId, String search, int limit, long offset) {
		List<Object> args = new ArrayList<>(List.of(uuidArray(layers), solutionId, solutionId, search, limit, offset));
		return this.jdbc.query(TARGETS
				+ "SELECT t.entity_id, t.delta_id, t.name, t.metatype_id, t.metatype_name, t.metatype_abbreviation"
				+ FROM_TARGETS + " ORDER BY lower(t.name), t.sort_key COLLATE \"C\" LIMIT ? OFFSET ?",
				(rs, n) -> new Target(rs.getObject(1, Integer.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6)),
				args.toArray());
	}

	private static String uuidArray(List<UUID> ids) {
		return "{" + String.join(",", ids.stream().map(UUID::toString).toList()) + "}";
	}

	private static String intArray(List<Integer> ids) {
		return "{" + String.join(",", ids.stream().map(String::valueOf).toList()) + "}";
	}

}
