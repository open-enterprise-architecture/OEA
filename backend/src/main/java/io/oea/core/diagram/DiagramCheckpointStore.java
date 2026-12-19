package io.oea.core.diagram;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * The named checkpoints of the diagrams (V75, change us-166-diagram-checkpoints D1): a checkpoint is only renamed, never deleted
 * (BR-DG-06); ADR-051 keeps all SQL of the feature here.
 */
@Repository
public class DiagramCheckpointStore {

	private static final String SELECT = """
			SELECT c.id, c.diagram_id, c.name, c.operation_seq, c.version, c.created_by, cp.name, c.created_at, c.renamed_by,
			       rp.name, c.renamed_at
			FROM diagram_checkpoints c JOIN persons cp ON cp.id = c.created_by LEFT JOIN persons rp ON rp.id = c.renamed_by""";

	private static final RowMapper<Checkpoint> MAPPER = (rs, n) -> new Checkpoint(rs.getObject(1, UUID.class),
			rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4), rs.getInt(5), rs.getLong(6), rs.getString(7),
			rs.getTimestamp(8).toInstant(), (Long) rs.getObject(9), rs.getString(10),
			(rs.getTimestamp(11) == null) ? null : rs.getTimestamp(11).toInstant());

	private final JdbcTemplate jdbc;

	public DiagramCheckpointStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A checkpoint; {@code renamedBy}, {@code renamedByName} and {@code renamedAt} are {@code null} until its first rename. */
	public record Checkpoint(UUID id, UUID diagramId, String name, long operationSeq, int version, long createdBy,
			String createdByName, Instant createdAt, Long renamedBy, String renamedByName, Instant renamedAt) {
	}

	/** The checkpoints of the diagram, the newest position first. */
	public List<Checkpoint> list(UUID diagramId) {
		return this.jdbc.query(SELECT + " WHERE c.diagram_id = ? ORDER BY c.operation_seq DESC, c.id", MAPPER, diagramId);
	}

	public int count(UUID diagramId) {
		return this.jdbc.queryForObject("SELECT count(*) FROM diagram_checkpoints WHERE diagram_id = ?", Integer.class,
				diagramId);
	}

	public Optional<Checkpoint> find(UUID diagramId, UUID id) {
		return this.jdbc.query(SELECT + " WHERE c.diagram_id = ? AND c.id = ?", MAPPER, diagramId, id).stream().findFirst();
	}

	/** The checkpoint, locked for the rename. */
	public Optional<Checkpoint> lock(UUID diagramId, UUID id) {
		this.jdbc.query("SELECT 1 FROM diagram_checkpoints WHERE diagram_id = ? AND id = ? FOR UPDATE", (rs, n) -> 1, diagramId,
				id);
		return find(diagramId, id);
	}

	/** Whether the diagram has a checkpoint of this name regardless of case, other than {@code exceptId}. */
	public boolean nameTaken(UUID diagramId, String name, UUID exceptId) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject("""
				SELECT EXISTS (SELECT 1 FROM diagram_checkpoints WHERE diagram_id = ? AND lower(name) = lower(?)
				               AND (?::uuid IS NULL OR id <> ?::uuid))""", Boolean.class, diagramId, name, exceptId, exceptId));
	}

	public void insert(UUID id, UUID diagramId, String name, long operationSeq, long personId, Instant now) {
		this.jdbc.update("""
				INSERT INTO diagram_checkpoints (id, diagram_id, name, operation_seq, created_by, created_at)
				VALUES (?, ?, ?, ?, ?, ?)""", id, diagramId, name, operationSeq, personId, Timestamp.from(now));
	}

	/** Renames the checkpoint and raises its version. */
	public void rename(UUID id, String name, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE diagram_checkpoints SET name = ?, version = version + 1, renamed_by = ?, renamed_at = ? WHERE id = ?""",
				name, personId, Timestamp.from(now), id);
	}

}
