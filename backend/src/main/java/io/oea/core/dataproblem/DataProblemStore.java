package io.oea.core.dataproblem;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads of the data problems (design D3 of us-172-message-log): the effective rules of the metamodel are passed
 * as arrays and joined with the active entities, anti-joined with the stored values (unique index on entity and
 * property) in one statement; the proposals of open solutions likewise with the values of their deltas. Also the
 * entity sets of the filters. No statement runs per row.
 */
@Repository
public class DataProblemStore {

	private static final String RULES = "unnest(?::uuid[], ?::uuid[], ?::text[]) AS r(metatype_id, property_def_id, necessity)";

	private final JdbcTemplate jdbc;

	public DataProblemStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The rules as parallel arrays: metatype, property and necessity ({@code mandatory} or {@code warning}). */
	public record Rules(List<UUID> metatypes, List<UUID> properties, List<String> necessities) {

		public boolean isEmpty() {
			return this.metatypes.isEmpty();
		}

		private Object[] arguments() {
			return new Object[] { texts(this.metatypes), texts(this.properties),
					this.necessities.toArray(String[]::new) };
		}

		private static String[] texts(List<UUID> ids) {
			return ids.stream().map(UUID::toString).toArray(String[]::new);
		}

	}

	/** An active entity without a value of a property of its metatype. */
	public record Missing(int entityId, String entityName, UUID metatypeId, UUID propertyDefId, String necessity) {
	}

	/** A proposed entity (delta {@code new}) of an open solution without a value of a property of its metatype. */
	public record MissingProposed(UUID deltaId, String name, UUID metatypeId, UUID solutionId, String solutionName,
			UUID propertyDefId, String necessity) {
	}

	/** The active entities and connections without a value of a ruled property of their metatype. */
	public List<Missing> missing(Rules rules) {
		if (rules.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT e.id, e.name, e.metatype_id, r.property_def_id, r.necessity
				FROM %s
				JOIN entities e ON e.metatype_id = r.metatype_id AND e.deleted_at IS NULL
				WHERE NOT EXISTS (SELECT 1 FROM entity_property_values v
				                  WHERE v.entity_id = e.id AND v.property_def_id = r.property_def_id)"""
			.formatted(RULES),
				(rs, n) -> new Missing(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class),
						rs.getObject(4, UUID.class), rs.getString(5)),
				rules.arguments());
	}

	/** The proposals of the solutions that are open (draft, proposed, approved, in progress) without a ruled value. */
	public List<MissingProposed> missingProposed(Rules rules) {
		if (rules.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT d.id, d.name, d.metatype_id, s.id, s.name, r.property_def_id, r.necessity
				FROM %s
				JOIN entity_deltas d ON d.metatype_id = r.metatype_id AND d.delta_type = 'new'
				JOIN solutions s ON s.id = d.solution_id AND s.status IN ('draft', 'proposed', 'approved', 'in-progress')
				WHERE NOT EXISTS (SELECT 1 FROM entity_delta_property_values v
				                  WHERE v.delta_id = d.id AND v.property_def_id = r.property_def_id)"""
			.formatted(RULES),
				(rs, n) -> new MissingProposed(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
						rs.getObject(4, UUID.class), rs.getString(5), rs.getObject(6, UUID.class), rs.getString(7)),
				rules.arguments());
	}

	/** The entities and connections drawn on the diagram, by shapes and edges. */
	public Set<Integer> entitiesOfDiagram(UUID diagramId) {
		Set<Integer> ids = new HashSet<>();
		this.jdbc.query("""
				SELECT entity_id FROM diagram_shapes WHERE diagram_id = ?
				UNION SELECT connection_id FROM diagram_edges WHERE diagram_id = ?""", (rs) -> {
			ids.add(rs.getInt(1));
		}, diagramId, diagramId);
		return ids;
	}

	/** The entities the solution holds a delta of, whatever its type. */
	public Set<Integer> entitiesOfSolution(UUID solutionId) {
		Set<Integer> ids = new HashSet<>();
		this.jdbc.query("SELECT entity_id FROM entity_deltas WHERE solution_id = ? AND entity_id IS NOT NULL", (rs) -> {
			ids.add(rs.getInt(1));
		}, solutionId);
		return ids;
	}

	/** Whether a solution with this ID exists. */
	public boolean solutionExists(UUID solutionId) {
		return Boolean.TRUE.equals(
				this.jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM solutions WHERE id = ?)", Boolean.class, solutionId));
	}

	/** Whether an entity or connection with this ID exists, deleted or not. */
	public boolean entityExists(int entityId) {
		return Boolean.TRUE
			.equals(this.jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM entities WHERE id = ?)", Boolean.class, entityId));
	}

	/** The metatype IDs of these entities. */
	public java.util.Map<Integer, UUID> metatypesOf(Collection<Integer> entityIds) {
		java.util.Map<Integer, UUID> found = new java.util.HashMap<>();
		if (entityIds.isEmpty()) {
			return found;
		}
		this.jdbc.query("SELECT id, metatype_id FROM entities WHERE id = ANY (?)", (rs) -> {
			found.put(rs.getInt(1), rs.getObject(2, UUID.class));
		}, (Object) entityIds.toArray(Integer[]::new));
		return found;
	}

}
