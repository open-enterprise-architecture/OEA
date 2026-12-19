package io.oea.core.diagram;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads of the conflict check of a replay (design D4 of us-164-offline-diagram-editing): each method is one statement,
 * whatever the number of groups of the replay (ADR-051: all SQL of the feature lives in the stores).
 */
@Repository
public class DiagramReplayStore {

	private final JdbcTemplate jdbc;

	public DiagramReplayStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The time of the operation {@code baseSeq}, or the creation of the diagram for {@code baseSeq} 0 or an unknown number. */
	public Instant baseTime(UUID diagramId, long baseSeq) {
		return this.jdbc.queryForObject("""
				SELECT COALESCE((SELECT min(o.applied_at) FROM diagram_operations o
				                 WHERE o.diagram_id = d.id AND o.server_seq = ? AND ? > 0), d.created_at)
				FROM diagrams d WHERE d.id = ?""", Timestamp.class, baseSeq, baseSeq, diagramId).toInstant();
	}

	/** A logged row of another person; {@code oldValue} only of the removals. */
	public record LogRow(long serverSeq, String kind, String targetType, String targetId, String oldValue, long personId,
			String person, Instant appliedAt) {
	}

	/**
	 * The rows with a {@code serverSeq} above {@code baseSeq} written by other persons, in the order of the numbers; the rows of a
	 * restore count as written by others, whoever restored (design D5 of us-166-diagram-checkpoints).
	 */
	public List<LogRow> changedByOthers(UUID diagramId, long baseSeq, long personId) {
		return this.jdbc.query("""
				SELECT o.server_seq, o.kind, o.target_type, o.target_id,
				       CASE WHEN o.kind IN ('shape.remove', 'edge.remove', 'entity.delete') THEN o.old_value::text END,
				       o.person_id, p.name, o.applied_at
				FROM diagram_operations o JOIN persons p ON p.id = o.person_id
				WHERE o.diagram_id = ? AND o.server_seq > ?
				  AND (o.person_id <> ? OR EXISTS (SELECT 1 FROM diagram_restores r WHERE r.diagram_id = o.diagram_id
				                                   AND o.server_seq BETWEEN r.first_seq AND r.last_seq))
				ORDER BY o.server_seq, o.id""",
				(rs, n) -> new LogRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
						rs.getLong(6), rs.getString(7), rs.getTimestamp(8).toInstant()),
				diagramId, baseSeq, personId);
	}

	/** An add or a removal of a shape, edge or line by the person: the kind, the target and the number. */
	public record OwnRow(String kind, String targetId, long serverSeq) {
	}

	/** The adds and removals of layout elements by the person among the given targets. */
	public List<OwnRow> ownLayoutRows(UUID diagramId, long personId, Collection<String> targetIds) {
		if (targetIds.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT DISTINCT o.kind, o.target_id, o.server_seq FROM diagram_operations o
				WHERE o.diagram_id = ? AND o.person_id = ? AND o.target_id = ANY (?)
				  AND o.kind IN ('shape.add', 'edge.add', 'line.add', 'note.add', 'shape.remove', 'edge.remove', 'line.remove',
				                 'note.remove')""",
				(rs, n) -> new OwnRow(rs.getString(1), rs.getString(2), rs.getLong(3)), diagramId, personId,
				targetIds.toArray(String[]::new));
	}

	/** A change of an entity or connection outside the log of the replay: a version or a deletion of another person. */
	public record OutsideChange(int entityId, String person, Instant at, boolean deleted) {
	}

	/** The versions and deletions of the entities by other persons after the base time. */
	public List<OutsideChange> changedOutside(Collection<Integer> entityIds, long personId, Instant after) {
		if (entityIds.isEmpty()) {
			return List.of();
		}
		Integer[] ids = entityIds.toArray(Integer[]::new);
		return this.jdbc.query("""
				SELECT h.entity_id, p.name, h.changed_at, false FROM entity_version_headers h JOIN persons p ON p.id = h.changed_by
				WHERE h.entity_id = ANY (?) AND h.changed_by <> ? AND h.changed_at > ?
				UNION ALL
				SELECT e.id, p.name, e.deleted_at, true FROM entities e JOIN persons p ON p.id = e.deleted_by
				WHERE e.id = ANY (?) AND e.deleted_by <> ? AND e.deleted_at > ?""",
				(rs, n) -> new OutsideChange(rs.getInt(1), rs.getString(2), rs.getTimestamp(3).toInstant(), rs.getBoolean(4)),
				ids, personId, Timestamp.from(after), ids, personId, Timestamp.from(after));
	}

	/** The current name and description of an entity and whether it is deleted. */
	public record CurrentEntity(int id, String name, String description, boolean deleted) {
	}

	/** The entities with these IDs, as far as they exist. */
	public Map<Integer, CurrentEntity> entities(Collection<Integer> ids) {
		Map<Integer, CurrentEntity> found = new HashMap<>();
		if (ids.isEmpty()) {
			return found;
		}
		this.jdbc.query("SELECT id, name, description, deleted_at IS NOT NULL FROM entities WHERE id = ANY (?)", (rs) -> {
			found.put(rs.getInt(1), new CurrentEntity(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)));
		}, (Object) ids.toArray(Integer[]::new));
		return found;
	}

}
