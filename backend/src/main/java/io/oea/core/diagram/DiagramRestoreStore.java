package io.oea.core.diagram;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The marker of a restore of a diagram (V75, change us-166-diagram-checkpoints D5), the position from which its log is complete
 * and the reads of the restore that concern other tables (ADR-051: all SQL of the feature lives in the stores).
 */
@Repository
public class DiagramRestoreStore {

	private final JdbcTemplate jdbc;

	public DiagramRestoreStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A restore; the state restored to is a checkpoint (with its current name) or the end of a version. */
	public record Restore(UUID id, UUID diagramId, long personId, Instant restoredAt, long restoredSeq, UUID checkpointId,
			String checkpointName, Long stateVersionId, long firstSeq, long lastSeq, int operationCount) {
	}

	public void insert(Restore restore, String skippedJson) {
		this.jdbc.update("""
				INSERT INTO diagram_restores (id, diagram_id, person_id, restored_at, restored_seq, checkpoint_id, state_version_id,
				    first_seq, last_seq, operation_count, skipped)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)""", restore.id(), restore.diagramId(), restore.personId(),
				Timestamp.from(restore.restoredAt()), restore.restoredSeq(), restore.checkpointId(), restore.stateVersionId(),
				restore.firstSeq(), restore.lastSeq(), restore.operationCount(), skippedJson);
	}

	/** The last position of the latest restore of the diagram that wrote operations: no undo reaches at or below it. */
	public OptionalLong latestBarrier(UUID diagramId) {
		Long last = this.jdbc.queryForObject(
				"SELECT max(last_seq) FROM diagram_restores WHERE diagram_id = ? AND operation_count > 0", Long.class, diagramId);
		return (last == null) ? OptionalLong.empty() : OptionalLong.of(last);
	}

	/** The restores that wrote operations in the range of positions, with the current name of their checkpoint. */
	public List<Restore> inRange(UUID diagramId, long fromSeq, long toSeq) {
		return this.jdbc.query("""
				SELECT r.id, r.diagram_id, r.person_id, r.restored_at, r.restored_seq, r.checkpoint_id, c.name, r.state_version_id,
				       r.first_seq, r.last_seq, r.operation_count
				FROM diagram_restores r LEFT JOIN diagram_checkpoints c ON c.id = r.checkpoint_id
				WHERE r.diagram_id = ? AND r.operation_count > 0 AND r.last_seq >= ? AND r.first_seq <= ?""",
				(rs, n) -> new Restore(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3),
						rs.getTimestamp(4).toInstant(), rs.getLong(5), rs.getObject(6, UUID.class), rs.getString(7),
						(Long) rs.getObject(8), rs.getLong(9), rs.getLong(10), rs.getInt(11)),
				diagramId, fromSeq, toSeq);
	}

	/** The position of the operation log from which the diagram can be reconstructed. */
	public long reconstructableFrom(UUID diagramId) {
		return this.jdbc.queryForObject("SELECT reconstructable_from_seq FROM diagrams WHERE id = ?", Long.class, diagramId);
	}

	/** The time the operation {@code seq} was applied; {@code null} for the position 0 or when the log has no such row. */
	public Instant timeOf(UUID diagramId, long seq) {
		if (seq <= 0) {
			return this.jdbc.queryForObject("SELECT created_at FROM diagrams WHERE id = ?", Timestamp.class, diagramId).toInstant();
		}
		List<Instant> found = this.jdbc.query(
				"SELECT applied_at FROM diagram_operations WHERE diagram_id = ? AND server_seq = ? LIMIT 1",
				(rs, n) -> rs.getTimestamp(1).toInstant(), diagramId, seq);
		return found.isEmpty() ? null : found.get(0);
	}

	/** The soft deletion of the entities: time of the deletion, by entity (active entities are absent). */
	public Map<Integer, Instant> deletedAt(Collection<Integer> entityIds) {
		Map<Integer, Instant> result = new HashMap<>();
		if (entityIds.isEmpty()) {
			return result;
		}
		this.jdbc.query("SELECT id, deleted_at FROM entities WHERE id = ANY (?) AND deleted_at IS NOT NULL", (rs) -> {
			result.put(rs.getInt(1), rs.getTimestamp(2).toInstant());
		}, (Object) entityIds.toArray(Integer[]::new));
		return result;
	}

	/** The active diagrams other than {@code diagramId} that show one of the entities or connections, by name then ID. */
	public record OtherDiagram(UUID id, String name) {
	}

	public List<OtherDiagram> diagramsShowing(UUID diagramId, Collection<Integer> entityIds) {
		if (entityIds.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT d.id, d.name FROM diagrams d WHERE d.deleted_at IS NULL AND d.id <> ?
				  AND (EXISTS (SELECT 1 FROM diagram_shapes s WHERE s.diagram_id = d.id AND s.entity_id = ANY (?))
				       OR EXISTS (SELECT 1 FROM diagram_edges e WHERE e.diagram_id = d.id AND e.connection_id = ANY (?)))
				ORDER BY lower(d.name), d.id""", (rs, n) -> new OtherDiagram(rs.getObject(1, UUID.class), rs.getString(2)),
				diagramId, entityIds.toArray(Integer[]::new), entityIds.toArray(Integer[]::new));
	}

	/**
	 * Whether the entity or connection is used outside the restore (design D4 of us-166-diagram-checkpoints): an active
	 * connection or child that the restore does not delete itself, a shape or edge in another diagram, or a reference value of
	 * an active entity.
	 */
	public boolean usedElsewhere(UUID diagramId, int entityId, Collection<Integer> deleting) {
		Integer[] skip = deleting.toArray(Integer[]::new);
		String[] sql = {
				"""
				SELECT 1 FROM entity_connections ec JOIN entities c ON c.id = ec.entity_id
				WHERE (ec.source_entity_id = ? OR ec.target_entity_id = ?) AND c.deleted_at IS NULL AND NOT (c.id = ANY (?)) LIMIT 1""",
				"SELECT 1 FROM entities WHERE parent_entity_id = ? AND deleted_at IS NULL AND NOT (id = ANY (?)) LIMIT 1",
				"SELECT 1 FROM diagram_shapes WHERE entity_id = ? AND diagram_id <> ? LIMIT 1",
				"SELECT 1 FROM diagram_edges WHERE connection_id = ? AND diagram_id <> ? LIMIT 1",
				"""
				SELECT 1 FROM entity_property_values v JOIN entities e ON e.id = v.entity_id
				WHERE v.value_ref = ? AND e.deleted_at IS NULL AND v.entity_id <> v.value_ref AND NOT (e.id = ANY (?)) LIMIT 1""" };
		Object[][] args = { { entityId, entityId, skip }, { entityId, skip }, { entityId, diagramId }, { entityId, diagramId },
				{ entityId, skip } };
		for (int i = 0; i < sql.length; i++) {
			if (!this.jdbc.query(sql[i], (rs, n) -> 1, args[i]).isEmpty()) {
				return true;
			}
		}
		return false;
	}

	/** The position of the latest operation of the diagram. */
	public long operationSeq(UUID diagramId) {
		return this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, diagramId);
	}

}
