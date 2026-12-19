package io.oea.core.diagram;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The operation log of the diagrams (V73, change us-162-diagram-co-editing D4): one row per attribute written, append-only
 * for the runtime role (ADR-051: all SQL of the feature lives here). The counter {@code diagrams.operation_seq} gives the
 * gap-free {@code serverSeq}; the caller holds the row lock of the diagram.
 */
@Repository
public class DiagramOperationStore {

	private final JdbcTemplate jdbc;

	public DiagramOperationStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** One logged attribute; {@code oldValue} and {@code newValue} are JSON text or {@code null}. */
	public record Row(long serverSeq, String kind, String targetType, String targetId, String attribute,
			String oldValue, String newValue, Integer entityVersion, long personId, Instant appliedAt, long versionId,
			Long undoOf) {
	}

	/** The last {@code serverSeq} of the diagram. */
	public long current(UUID diagramId) {
		return this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, diagramId);
	}

	/** Reserves {@code count} numbers and returns the first one; the caller holds the row lock. */
	public long reserve(UUID diagramId, int count) {
		return this.jdbc.queryForObject("""
				UPDATE diagrams SET operation_seq = operation_seq + ? WHERE id = ? RETURNING operation_seq - ? + 1""",
				Long.class, count, diagramId, count);
	}

	public void append(UUID diagramId, List<Row> rows) {
		List<Object[]> batch = new ArrayList<>();
		for (Row row : rows) {
			batch.add(new Object[] { diagramId, row.serverSeq(), row.kind(), row.targetType(), row.targetId(),
					row.attribute(), row.oldValue(), row.newValue(), row.entityVersion(), row.personId(),
					Timestamp.from(row.appliedAt()), row.versionId(), row.undoOf() });
		}
		this.jdbc.batchUpdate("""
				INSERT INTO diagram_operations (diagram_id, server_seq, kind, target_type, target_id, attribute, old_value,
				    new_value, entity_version, person_id, applied_at, version_id, undo_of)
				VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?, ?)""", batch);
	}

	/** Who removed the target last, as the display name; empty when no operation removed it. */
	public Optional<Remover> removedBy(UUID diagramId, String targetType, String targetId) {
		return this.jdbc.query("""
				SELECT o.server_seq, o.person_id, p.name FROM diagram_operations o JOIN persons p ON p.id = o.person_id
				WHERE o.diagram_id = ? AND o.target_type = ? AND o.target_id = ? AND o.kind IN ('shape.remove', 'edge.remove',
				    'line.remove', 'note.remove', 'entity.delete')
				ORDER BY o.server_seq DESC LIMIT 1""",
				(rs, n) -> new Remover(rs.getLong(1), rs.getLong(2), rs.getString(3)), diagramId, targetType, targetId)
			.stream()
			.findFirst();
	}

	/** The last operation that removed a target, its author and number. */
	public record Remover(long serverSeq, long personId, String name) {
	}

	/**
	 * The later operations of another author on the target after {@code seq}: author name of the first, restricted to the
	 * attribute when it is not {@code null}; a removal of the target counts for every attribute.
	 */
	public Optional<String> changedByOtherSince(UUID diagramId, String targetType, String targetId, String attribute,
			long seq, long personId) {
		return this.jdbc.query("""
				SELECT p.name FROM diagram_operations o JOIN persons p ON p.id = o.person_id
				WHERE o.diagram_id = ? AND o.target_type = ? AND o.target_id = ? AND o.server_seq > ? AND o.person_id <> ?
				  AND (o.attribute IS NOT DISTINCT FROM ?::text OR ?::text IS NULL OR o.kind LIKE '%.remove' OR o.kind = 'entity.delete')
				ORDER BY o.server_seq DESC LIMIT 1""",
				(rs, n) -> rs.getString(1), diagramId, targetType, targetId, seq, personId, attribute, attribute)
			.stream()
			.findFirst();
	}

	/** A reference that blocks the undo of a creation; {@code person} names its author when it is known. */
	public record Reference(String person) {
	}

	/**
	 * The first reference to the created entity or connection that its undo must not take away (design D9 of
	 * us-162-diagram-co-editing, items 1 to 5): an entity version of another person, an active connection from or to it,
	 * an active child, a shape or edge of it in any diagram or a reference value of an active entity pointing to it.
	 */
	public Optional<Reference> referencedByOthers(int entityId, long personId) {
		Optional<Reference> version = this.jdbc.query("""
				SELECT p.name FROM entity_version_headers h JOIN persons p ON p.id = h.changed_by
				WHERE h.entity_id = ? AND h.changed_by <> ? ORDER BY h.version DESC LIMIT 1""",
				(rs, n) -> new Reference(rs.getString(1)), entityId, personId).stream().findFirst();
		if (version.isPresent()) {
			return version;
		}
		String[] sql = {
				"""
				SELECT 1 FROM entity_connections ec JOIN entities c ON c.id = ec.entity_id
				WHERE (ec.source_entity_id = ? OR ec.target_entity_id = ?) AND c.deleted_at IS NULL LIMIT 1""",
				"SELECT 1 FROM entities WHERE parent_entity_id = ? AND deleted_at IS NULL LIMIT 1",
				"SELECT 1 FROM diagram_shapes WHERE entity_id = ? LIMIT 1",
				"SELECT 1 FROM diagram_edges WHERE connection_id = ? LIMIT 1",
				"""
				SELECT 1 FROM entity_property_values v JOIN entities e ON e.id = v.entity_id
				WHERE v.value_ref = ? AND e.deleted_at IS NULL AND v.entity_id <> v.value_ref LIMIT 1""" };
		for (String statement : sql) {
			Object[] args = new Object[(int) statement.chars().filter((c) -> c == '?').count()];
			java.util.Arrays.fill(args, entityId);
			boolean found = !this.jdbc.query(statement, (rs, n) -> 1, args).isEmpty();
			if (found) {
				return Optional.of(new Reference(null));
			}
		}
		return Optional.empty();
	}

	/**
	 * The rows after {@code seq} in the order of the unique index {@code diagram_operations_seq}: one range scan, streamed to the
	 * consumer (design D2 of us-166-diagram-checkpoints).
	 */
	public static final String AFTER_SQL = """
			SELECT o.server_seq, o.kind, o.target_type, o.target_id, o.attribute, o.old_value::text, o.new_value::text,
			       o.entity_version, o.person_id, o.applied_at, o.version_id, o.undo_of
			FROM diagram_operations o WHERE o.diagram_id = ? AND o.server_seq > ?
			ORDER BY o.server_seq, COALESCE(o.attribute, ''), o.target_id""";

	/** Streams the rows with {@code serverSeq} above {@code seq} to the consumer, in the order of {@link #AFTER_SQL}. */
	public void forEachAfter(UUID diagramId, long seq, java.util.function.Consumer<Row> consumer) {
		this.jdbc.query((connection) -> {
			var statement = connection.prepareStatement(AFTER_SQL, java.sql.ResultSet.TYPE_FORWARD_ONLY,
					java.sql.ResultSet.CONCUR_READ_ONLY);
			statement.setFetchSize(2000);
			statement.setObject(1, diagramId);
			statement.setLong(2, seq);
			return statement;
		}, (rs) -> {
			consumer.accept(MAPPER.mapRow(rs, rs.getRow()));
		});
	}

	/** The rows of the operation {@code seq} of the diagram (all of its attributes). */
	public List<Row> operation(UUID diagramId, long seq) {
		return this.jdbc.query(ROWS + " WHERE o.diagram_id = ? AND o.server_seq = ? ORDER BY o.id", MAPPER, diagramId, seq);
	}

	/** The rows of one version after {@code afterId} (an {@code id} cursor), at most {@code limit}. */
	public List<RowWithId> ofVersion(long versionId, long afterId, int limit) {
		return this.jdbc.query(ROWS_ID + " WHERE o.version_id = ? AND o.id > ? ORDER BY o.id LIMIT ?",
				(rs, n) -> new RowWithId(rs.getLong(14), MAPPER.mapRow(rs, n)), versionId, afterId, limit);
	}

	/** A logged row with its internal ID, the cursor of a version page. */
	public record RowWithId(long id, Row row) {
	}

	/** The number of rows with the entity version of the entity: used by the history of the entity. */
	public Optional<Long> versionIdOfEntityVersion(String targetId, int entityVersion) {
		return this.jdbc.query("""
				SELECT version_id FROM diagram_operations WHERE target_type IN ('entity', 'connection') AND target_id = ?
				  AND entity_version = ? ORDER BY id LIMIT 1""", (rs, n) -> rs.getLong(1), targetId, entityVersion)
			.stream()
			.findFirst();
	}

	/** The IDs the entity versions of the entity belong to, by version ({@code versionId}, {@code diagramId}). */
	public record GroupOf(int entityVersion, long versionId, UUID diagramId, String diagramName) {
	}

	public List<GroupOf> groupsOf(int entityId, Collection<Integer> entityVersions) {
		if (entityVersions.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				SELECT DISTINCT ON (o.entity_version) o.entity_version, o.version_id, o.diagram_id, d.name
				FROM diagram_operations o JOIN diagrams d ON d.id = o.diagram_id
				WHERE o.target_type IN ('entity', 'connection') AND o.target_id = ? AND o.entity_version = ANY (?)
				ORDER BY o.entity_version, o.id""",
				(rs, n) -> new GroupOf(rs.getInt(1), rs.getLong(2), rs.getObject(3, UUID.class), rs.getString(4)),
				Integer.toString(entityId), entityVersions.toArray(Integer[]::new));
	}

	/** The number of entity versions of the entity that each diagram version covers. */
	public java.util.Map<Long, Integer> groupSizes(int entityId, Collection<Long> versionIds) {
		java.util.Map<Long, Integer> sizes = new java.util.HashMap<>();
		if (versionIds.isEmpty()) {
			return sizes;
		}
		this.jdbc.query("""
				SELECT version_id, count(DISTINCT entity_version) FROM diagram_operations
				WHERE target_type IN ('entity', 'connection') AND target_id = ? AND entity_version IS NOT NULL
				  AND version_id = ANY (?) GROUP BY version_id""", (rs) -> {
					sizes.put(rs.getLong(1), rs.getInt(2));
				}, Integer.toString(entityId), versionIds.toArray(Long[]::new));
		return sizes;
	}

	/** The entity versions of the entity that the diagram version covers, ascending. */
	public List<Integer> entityVersionsOf(long versionId, int entityId) {
		return this.jdbc.query("""
				SELECT DISTINCT entity_version FROM diagram_operations WHERE version_id = ? AND target_id = ?
				  AND target_type IN ('entity', 'connection') AND entity_version IS NOT NULL ORDER BY entity_version""",
				(rs, n) -> rs.getInt(1), versionId, Integer.toString(entityId));
	}

	private static final String ROWS = """
			SELECT o.server_seq, o.kind, o.target_type, o.target_id, o.attribute, o.old_value::text, o.new_value::text,
			       o.entity_version, o.person_id, o.applied_at, o.version_id, o.undo_of
			FROM diagram_operations o""";

	private static final String ROWS_ID = """
			SELECT o.server_seq, o.kind, o.target_type, o.target_id, o.attribute, o.old_value::text, o.new_value::text,
			       o.entity_version, o.person_id, o.applied_at, o.version_id, o.undo_of, 0, o.id
			FROM diagram_operations o""";

	private static final org.springframework.jdbc.core.RowMapper<Row> MAPPER = (rs, n) -> new Row(rs.getLong(1),
			rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
			(Integer) rs.getObject(8), rs.getLong(9), rs.getTimestamp(10).toInstant(), rs.getLong(11),
			(Long) rs.getObject(12));

}
