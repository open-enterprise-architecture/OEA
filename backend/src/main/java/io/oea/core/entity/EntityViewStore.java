package io.oea.core.entity;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads of the entity details (change us-066-lineage-view D1, D3; ADR-051: all SQL of the feature
 * lives here): the head of one entity, the counts of its connections and of the diagrams that show
 * it, the pages of its connections and diagram usages, and the search of the active element entities.
 * The indexes on the endpoints of connections, on the entity of shapes and on the connection of edges
 * serve every query.
 */
@Repository
public class EntityViewStore {

	private final JdbcTemplate jdbc;

	public EntityViewStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The head of an entity with its metatype and, for a deleted one, the time of the deletion. */
	public record Head(int id, UUID metatypeId, String metatypeName, String metatypeAbbreviation, boolean connection,
			String name, String description, int version, Instant changedAt, Instant deletedAt) {
	}

	/** The number of active connections of a metatype at an entity in one direction. */
	public record ConnectionCount(UUID metatypeId, String metatypeName, String metatypeAbbreviation, boolean outgoing,
			int count) {
	}

	/** A connection of an entity with its other end. */
	public record ConnectionRow(int id, String name, int version, UUID metatypeId, String metatypeName,
			String metatypeAbbreviation, int otherId, String otherName, UUID otherMetatypeId,
			String otherMetatypeName, String otherMetatypeAbbreviation, boolean otherConnection, boolean retiring,
			boolean otherRetiring, String sortName) {
	}

	/** A diagram that shows an entity. */
	public record UsageRow(UUID diagramId, String name, UUID viewpointId, String viewpointName,
			String viewpointNotation, int count, Instant updatedAt, String sortName) {
	}

	/** A found entity. */
	public record Found(int id, String name, UUID metatypeId, String metatypeName, String metatypeAbbreviation,
			int childCount, Integer parentEntityId) {
	}

	/** The IDs among {@code ids} of entities and connections that are not deleted (one query). */
	public java.util.Set<Integer> existingActive(java.util.Collection<Integer> ids) {
		java.util.Set<Integer> found = new java.util.HashSet<>();
		if (ids.isEmpty()) {
			return found;
		}
		this.jdbc.query("SELECT id FROM entities WHERE id = ANY (?) AND deleted_at IS NULL", (rs) -> {
			found.add(rs.getInt(1));
		}, (Object) ids.toArray(Integer[]::new));
		return found;
	}

	/** The entity, deleted or not. */
	public Optional<Head> head(int id) {
		return this.jdbc.query("""
				SELECT e.id, e.metatype_id, m.name, m.abbreviation, m.is_connection, e.name, e.description, e.version,
				       COALESCE((SELECT h.changed_at FROM entity_version_headers h
				                 WHERE h.entity_id = e.id AND h.version = e.version), e.updated_at, e.created_at),
				       e.deleted_at
				FROM entities e JOIN metatypes m ON m.id = e.metatype_id WHERE e.id = ?""",
				(rs, n) -> new Head(rs.getInt(1), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4),
						rs.getBoolean(5), rs.getString(6), rs.getString(7), rs.getInt(8),
						rs.getTimestamp(9).toInstant(),
						(rs.getTimestamp(10) != null) ? rs.getTimestamp(10).toInstant() : null),
				id).stream().findFirst();
	}

	/** The active connections of the entity per connection metatype and direction, by metatype name ignoring case, outgoing first. */
	public List<ConnectionCount> counts(int entityId) {
		return this.jdbc.query("""
				SELECT c.metatype_id, m.name, m.abbreviation, true, count(*)
				FROM entity_connections ec
				JOIN entities c ON c.id = ec.entity_id AND c.deleted_at IS NULL
				JOIN entities o ON o.id = ec.target_entity_id AND o.deleted_at IS NULL
				JOIN metatypes m ON m.id = c.metatype_id
				WHERE ec.source_entity_id = ? GROUP BY c.metatype_id, m.name, m.abbreviation
				UNION ALL
				SELECT c.metatype_id, m.name, m.abbreviation, false, count(*)
				FROM entity_connections ec
				JOIN entities c ON c.id = ec.entity_id AND c.deleted_at IS NULL
				JOIN entities o ON o.id = ec.source_entity_id AND o.deleted_at IS NULL
				JOIN metatypes m ON m.id = c.metatype_id
				WHERE ec.target_entity_id = ? GROUP BY c.metatype_id, m.name, m.abbreviation""",
				(rs, n) -> new ConnectionCount(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
						rs.getBoolean(4), rs.getInt(5)),
				entityId, entityId).stream().sorted(java.util.Comparator
					.comparing((ConnectionCount count) -> count.metatypeName().toLowerCase(java.util.Locale.ROOT))
					.thenComparing(ConnectionCount::metatypeId)
					.thenComparing((count) -> !count.outgoing()))
			.toList();
	}

	private static final String USAGE_SHAPES = """
			FROM diagram_shapes s JOIN diagrams d ON d.id = s.diagram_id AND d.deleted_at IS NULL
			WHERE s.entity_id = ?""";

	private static final String USAGE_EDGES = """
			FROM diagram_edges ed JOIN diagrams d ON d.id = ed.diagram_id AND d.deleted_at IS NULL
			JOIN diagram_shapes ss ON ss.id = ed.source_shape_id JOIN entities se ON se.id = ss.entity_id
			JOIN diagram_shapes ts ON ts.id = ed.target_shape_id JOIN entities te ON te.id = ts.entity_id
			WHERE ed.connection_id = ? AND se.deleted_at IS NULL AND te.deleted_at IS NULL""";

	/** The number of diagrams that are not deleted and show the entity (a connection by an edge whose endpoints are not deleted). */
	public int diagramCount(int entityId, boolean connection) {
		Integer count = this.jdbc.queryForObject("SELECT count(DISTINCT d.id) " + (connection ? USAGE_EDGES : USAGE_SHAPES),
				Integer.class, entityId);
		return (count != null) ? count : 0;
	}

	/** One page of the diagrams that show the entity, by name ignoring case, then ID; {@code after} starts after a row instead of {@code offset}. */
	public List<UsageRow> usages(int entityId, boolean connection, String afterName, UUID afterId, int limit,
			long offset) {
		List<Object> args = new ArrayList<>();
		args.add(entityId);
		StringBuilder sql = new StringBuilder("SELECT d.id, d.name, v.id, v.name, v.notation, u.n, d.updated_at, "
				+ "lower(d.name) FROM (SELECT d.id AS id, count(*) AS n ")
			.append(connection ? USAGE_EDGES : USAGE_SHAPES)
			.append(" GROUP BY d.id) u JOIN diagrams d ON d.id = u.id JOIN viewpoints v ON v.id = d.viewpoint_id");
		if (afterName != null) {
			sql.append(" WHERE (lower(d.name), d.id) > (?, ?)");
			args.add(afterName);
			args.add(afterId);
		}
		sql.append(" ORDER BY lower(d.name), d.id LIMIT ?");
		args.add(limit);
		if (afterName == null) {
			sql.append(" OFFSET ?");
			args.add(offset);
		}
		return this.jdbc.query(sql.toString(),
				(rs, n) -> new UsageRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
						rs.getString(4), rs.getString(5), rs.getInt(6), instant(rs.getTimestamp(7)), rs.getString(8)),
				args.toArray());
	}

	private static Instant instant(Timestamp timestamp) {
		return timestamp.toInstant();
	}

	private static final String CONNECTIONS = """
			FROM entity_connections ec
			JOIN entities c ON c.id = ec.entity_id AND c.deleted_at IS NULL AND c.metatype_id = ?
			JOIN entities o ON o.id = ec.%s AND o.deleted_at IS NULL
			JOIN metatypes om ON om.id = o.metatype_id
			JOIN metatypes cm ON cm.id = c.metatype_id
			WHERE ec.%s = ?""";

	/** The number of active connections of the metatype at the entity in the direction. */
	public long countConnections(int entityId, UUID metatypeId, boolean outgoing) {
		Long count = this.jdbc.queryForObject("SELECT count(*) " + connections(outgoing), Long.class, metatypeId,
				entityId);
		return (count != null) ? count : 0;
	}

	/** One page of those connections, by the other end's name ignoring case, then the connection ID. */
	public List<ConnectionRow> connections(int entityId, UUID metatypeId, boolean outgoing, String afterName,
			Integer afterId, int limit, long offset) {
		List<Object> args = new ArrayList<>(List.of(metatypeId, entityId));
		StringBuilder sql = new StringBuilder("""
				SELECT c.id, c.name, c.version, c.metatype_id, cm.name, cm.abbreviation, o.id, o.name, o.metatype_id,
				       om.name, om.abbreviation, om.is_connection, lower(o.name)\040""").append(connections(outgoing));
		if (afterName != null) {
			sql.append(" AND (lower(o.name), c.id) > (?, ?)");
			args.add(afterName);
			args.add(afterId);
		}
		sql.append(" ORDER BY lower(o.name), c.id LIMIT ?");
		args.add(limit);
		if (afterName == null) {
			sql.append(" OFFSET ?");
			args.add(offset);
		}
		return this.jdbc.query(sql.toString(),
				(rs, n) -> new ConnectionRow(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getObject(4, UUID.class),
						rs.getString(5), rs.getString(6), rs.getInt(7), rs.getString(8), rs.getObject(9, UUID.class),
						rs.getString(10), rs.getString(11), rs.getBoolean(12), false, false, rs.getString(13)),
				args.toArray());
	}

	private static String connections(boolean outgoing) {
		return CONNECTIONS.formatted(outgoing ? "target_entity_id" : "source_entity_id",
				outgoing ? "source_entity_id" : "target_entity_id");
	}

	/** Whether the metatype is an element (false), a connection (true), or unknown (empty). */
	public Optional<Boolean> isConnection(UUID metatypeId) {
		return this.jdbc.queryForList("SELECT is_connection FROM metatypes WHERE id = ?", Boolean.class, metatypeId)
			.stream()
			.findFirst();
	}

	/**
	 * The number of the active entities whose name matches {@code like} (an escaped pattern or {@code null}): of the
	 * {@code metatypes}, or of every element metatype for {@code null}.
	 */
	public long countElements(Set<UUID> metatypes, String like) {
		List<Object> args = new ArrayList<>();
		String filter = elementFilter(metatypes, like, args);
		Long count = this.jdbc.queryForObject("SELECT count(*) FROM entities e JOIN metatypes m ON m.id = e.metatype_id WHERE " + filter,
				Long.class, args.toArray());
		return (count != null) ? count : 0;
	}

	/** One page of those entities by name ignoring case, then ID. */
	public List<Found> elements(Set<UUID> metatypes, String like, int limit, long offset) {
		List<Object> args = new ArrayList<>();
		String filter = elementFilter(metatypes, like, args);
		args.add(limit);
		args.add(offset);
		return this.jdbc.query("""
				SELECT e.id, e.name, e.metatype_id, m.name, m.abbreviation,
				       (SELECT count(*) FROM entities c WHERE c.parent_entity_id = e.id AND c.deleted_at IS NULL),
				       (SELECT p.id FROM entities p WHERE p.id = e.parent_entity_id AND p.deleted_at IS NULL)
				FROM entities e JOIN metatypes m ON m.id = e.metatype_id
				WHERE\040""" + filter + " ORDER BY lower(e.name), e.id LIMIT ? OFFSET ?",
				(rs, n) -> new Found(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
						rs.getString(5), rs.getInt(6), (Integer) rs.getObject(7)),
				args.toArray());
	}

	private static String elementFilter(Set<UUID> metatypes, String like, List<Object> args) {
		StringBuilder filter = new StringBuilder("e.deleted_at IS NULL");
		if (metatypes == null) {
			filter.append(" AND NOT m.is_connection");
		}
		else {
			filter.append(" AND e.metatype_id = ANY (?::uuid[])");
			args.add(metatypes.stream().map(UUID::toString).toArray(String[]::new));
		}
		if (like != null) {
			filter.append(" AND e.name ILIKE ? ESCAPE '\\'");
			args.add(like);
		}
		return filter.toString();
	}

}
