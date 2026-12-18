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
 * The versions per author of a diagram (V73, change us-162-diagram-co-editing D7): the operations of one author on one object
 * while the idle and the maximum window allow. At most one version per diagram, person and object is open.
 */
@Repository
public class DiagramVersionStore {

	private static final String COLUMNS = """
			v.id, v.diagram_id, v.person_id, p.name, v.object_type, v.object_id, e.name, v.opened_at, v.last_operation_at,
			v.closed_at, v.first_seq, v.last_seq, v.operation_count, v.idle_minutes, v.max_minutes, v.close_reason""";

	private static final String FROM = """
			FROM diagram_versions v JOIN persons p ON p.id = v.person_id LEFT JOIN entities e ON e.id = v.object_id""";

	private static final RowMapper<Version> MAPPER = (rs, n) -> new Version(rs.getLong(1), rs.getObject(2, UUID.class),
			rs.getLong(3), rs.getString(4), rs.getString(5), (Integer) rs.getObject(6), rs.getString(7),
			rs.getTimestamp(8).toInstant(), rs.getTimestamp(9).toInstant(),
			(rs.getTimestamp(10) == null) ? null : rs.getTimestamp(10).toInstant(), rs.getLong(11), rs.getLong(12),
			rs.getInt(13), rs.getInt(14), rs.getInt(15), rs.getString(16));

	private final JdbcTemplate jdbc;

	public DiagramVersionStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A version; {@code closedAt} and {@code closeReason} are {@code null} while it is open. */
	public record Version(long id, UUID diagramId, long personId, String personName, String objectType, Integer objectId,
			String objectName, Instant openedAt, Instant lastOperationAt, Instant closedAt, long firstSeq, long lastSeq,
			int operationCount, int idleMinutes, int maxMinutes, String closeReason) {

		public boolean open() {
			return this.closedAt == null;
		}

	}

	/** The open version of the author on the object ({@code null} object: the layout), locked for the write. */
	public Optional<Version> openOf(UUID diagramId, long personId, Integer objectId) {
		return this.jdbc.query("SELECT " + COLUMNS + " " + FROM + " WHERE v.diagram_id = ? AND v.person_id = ? "
				+ "AND v.closed_at IS NULL AND COALESCE(v.object_id, 0) = ? FOR UPDATE OF v", MAPPER, diagramId, personId,
				(objectId == null) ? 0 : objectId).stream().findFirst();
	}

	public long open(UUID diagramId, long personId, Integer objectId, Instant now, long seq, int idleMinutes,
			int maxMinutes) {
		return this.jdbc.queryForObject("""
				INSERT INTO diagram_versions (diagram_id, person_id, object_type, object_id, opened_at, last_operation_at,
				    first_seq, last_seq, operation_count, idle_minutes, max_minutes)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?) RETURNING id""", Long.class, diagramId, personId,
				(objectId == null) ? "layout" : "entity", objectId, Timestamp.from(now), Timestamp.from(now), seq, seq,
				idleMinutes, maxMinutes);
	}

	/** Adds {@code count} operations, the last one with number {@code seq}, to an open version. */
	public void join(long id, Instant now, long seq, int count) {
		this.jdbc.update("""
				UPDATE diagram_versions SET last_operation_at = ?, last_seq = GREATEST(last_seq, ?),
				    operation_count = operation_count + ? WHERE id = ?""", Timestamp.from(now), seq, count, id);
	}

	public void close(long id, String reason, Instant now) {
		this.jdbc.update("UPDATE diagram_versions SET closed_at = ?, close_reason = ? WHERE id = ? AND closed_at IS NULL",
				Timestamp.from(now), reason, id);
	}

	/** Closes the open versions whose idle or maximum window ended at {@code now}; the number closed. */
	public int closeDue(Instant now) {
		Timestamp at = Timestamp.from(now);
		int idle = this.jdbc.update("""
				UPDATE diagram_versions SET closed_at = ?, close_reason = 'idle'
				WHERE closed_at IS NULL AND last_operation_at + make_interval(mins => idle_minutes) <= ?""", at, at);
		int max = this.jdbc.update("""
				UPDATE diagram_versions SET closed_at = ?, close_reason = 'max'
				WHERE closed_at IS NULL AND opened_at + make_interval(mins => max_minutes) <= ?""", at, at);
		return idle + max;
	}

	/** Closes the open versions of the author on the diagram with {@code left}. */
	public int closeOfAuthor(UUID diagramId, long personId, Instant now) {
		return this.jdbc.update("""
				UPDATE diagram_versions SET closed_at = ?, close_reason = 'left'
				WHERE diagram_id = ? AND person_id = ? AND closed_at IS NULL""", Timestamp.from(now), diagramId,
				personId);
	}

	public Optional<Version> find(UUID diagramId, long id) {
		return this.jdbc.query("SELECT " + COLUMNS + " " + FROM + " WHERE v.diagram_id = ? AND v.id = ?", MAPPER, diagramId,
				id).stream().findFirst();
	}

	public Optional<Version> findById(long id) {
		return this.jdbc.query("SELECT " + COLUMNS + " " + FROM + " WHERE v.id = ?", MAPPER, id).stream().findFirst();
	}

	/** The versions, newest first, starting before {@code beforeId} (exclusive), at most {@code limit}. */
	public List<Version> list(UUID diagramId, long beforeId, int limit) {
		return this.jdbc.query("SELECT " + COLUMNS + " " + FROM + " WHERE v.diagram_id = ? AND v.id < ? ORDER BY v.id DESC LIMIT ?",
				MAPPER, diagramId, beforeId, limit);
	}

}
