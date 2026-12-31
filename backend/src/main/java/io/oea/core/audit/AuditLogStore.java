package io.oea.core.audit;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The read model of the audit log (design D2, D3, D5 of us-182-read-audit-log): events latest first
 * with the names of their actors and objects resolved when reading, the details of one event with
 * its stored changes, the actors for the filter, and the mark of the recorded read on sessions and
 * access tokens (D4). The only writes are the two marks; audit records are never changed.
 */
@Repository
public class AuditLogStore {

	/** The SQLSTATE of a statement cancelled by {@code statement_timeout}. */
	private static final String QUERY_CANCELED = "57014";

	private final JdbcTemplate jdbc;

	public AuditLogStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * The filters; every one may be {@code null}. {@code from} and {@code to} are inclusive; at most
	 * one of {@code actorPersonId} and {@code actorAdminId} is set.
	 */
	public record Filter(Instant from, Instant to, String actorType, Long actorPersonId, UUID actorAdminId,
			List<String> eventTypes, String category, List<String> severities, String outcome) {
	}

	/** The position after the last row of a page. */
	public record Position(Instant occurredAt, long id) {
	}

	/** One line of the list. */
	public record Row(long id, Instant occurredAt, String eventType, String category, String severity, String outcome,
			String actorType, Long actorPersonId, UUID actorAdminId, String actorName, String targetType,
			String targetId, String targetName, Integer entityId, int changeCount) {
	}

	/** An event with every stored field except the hash chain's previous hash; {@code details} is the stored JSON. */
	public record EventRow(long id, long chainSeq, byte[] recordHash, Instant occurredAt, String eventType,
			String category, String severity, String outcome, String source, String sourceIp, String requestId,
			String actorType, Long actorPersonId, UUID actorAdminId, String actorName, String agentId,
			String agentLabel, String agentRun, String targetType, String targetId, Integer entityId,
			String entityName, String details) {
	}

	/** A stored change; the values are plain or sealed, see {@code valueProtection}. */
	public record ChangeRow(long id, UUID propertyDefId, String propertyName, boolean systemField,
			boolean encrypted, String oldValue, String newValue, byte[] oldValueSealed, byte[] newValueSealed,
			String keyId) {
	}

	/** An actor of the filter. */
	public record ActorRow(String type, String ref, String name) {
	}

	/**
	 * Limits every following statement of the current transaction to the given time; the limit ends
	 * with the transaction. The value is a number, never configured text.
	 */
	public void limitStatements(long milliseconds) {
		if (milliseconds < 1) {
			throw new IllegalArgumentException("limit " + milliseconds);
		}
		this.jdbc.execute("SET LOCAL statement_timeout = " + milliseconds);
	}

	/** Whether the exception is a statement cancelled by the time limit. */
	public static boolean cancelled(DataAccessException ex) {
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			if (cause instanceof java.sql.SQLException sql && QUERY_CANCELED.equals(sql.getSQLState())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Up to {@code limit} events matching the filter, latest first (then by ID), after {@code after}
	 * when given.
	 */
	public List<Row> page(Filter filter, Position after, int limit) {
		List<Object> arguments = new ArrayList<>();
		StringBuilder where = new StringBuilder("TRUE");
		if (filter.from() != null) {
			where.append(" AND e.occurred_at >= ?");
			arguments.add(Timestamp.from(filter.from()));
		}
		if (filter.to() != null) {
			where.append(" AND e.occurred_at <= ?");
			arguments.add(Timestamp.from(filter.to()));
		}
		if (filter.actorType() != null) {
			where.append(" AND e.actor_type = ?");
			arguments.add(filter.actorType());
		}
		if (filter.actorPersonId() != null) {
			where.append(" AND e.actor_person_id = ?");
			arguments.add(filter.actorPersonId());
		}
		if (filter.actorAdminId() != null) {
			where.append(" AND e.actor_admin_id = ?");
			arguments.add(filter.actorAdminId());
		}
		if (filter.eventTypes() != null && !filter.eventTypes().isEmpty()) {
			where.append(" AND e.event_type = ANY (?)");
			arguments.add(filter.eventTypes().toArray(String[]::new));
		}
		if (filter.category() != null) {
			where.append(" AND e.event_category = ?");
			arguments.add(filter.category());
		}
		if (filter.severities() != null && !filter.severities().isEmpty()) {
			where.append(" AND e.severity = ANY (?)");
			arguments.add(filter.severities().toArray(String[]::new));
		}
		if (filter.outcome() != null) {
			where.append(" AND e.outcome = ?");
			arguments.add(filter.outcome());
		}
		if (after != null) {
			where.append(" AND (e.occurred_at, e.id) < (?, ?)");
			arguments.add(Timestamp.from(after.occurredAt()));
			arguments.add(after.id());
		}
		arguments.add(limit);
		return this.jdbc.query("""
				SELECT e.id, e.occurred_at, e.event_type, e.event_category, e.severity, e.outcome, e.actor_type,
				       e.actor_person_id, e.actor_admin_id, coalesce(p.name, a.login_name), e.target_type,
				       e.target_id,
				       coalesce(e.entity_name,
				                CASE e.target_type
				                    WHEN 'person' THEN tp.name
				                    WHEN 'service-account' THEN (SELECT s.name FROM machine_credentials c
				                         JOIN persons s ON s.id = c.person_id
				                         WHERE c.client_id::text = e.target_id LIMIT 1)
				                END,
				                e.details_name),
				       e.entity_id, (SELECT count(*) FROM audit.event_changes c WHERE c.event_id = e.id)
				FROM (SELECT e.id, e.occurred_at, e.event_type, e.event_category, e.severity, e.outcome, e.actor_type,
				             e.actor_person_id, e.actor_admin_id, e.target_type, e.target_id, e.entity_id,
				             e.entity_name,
				             CASE WHEN jsonb_typeof(e.details -> 'name') = 'string' THEN e.details ->> 'name' END
				                 AS details_name
				      FROM audit.events e WHERE\s""" + where + """

				      ORDER BY e.occurred_at DESC, e.id DESC LIMIT ?) e
				LEFT JOIN persons p ON p.id = e.actor_person_id
				LEFT JOIN system_admin_accounts a ON a.id = e.actor_admin_id
				LEFT JOIN persons tp ON e.target_type = 'person'
				     AND tp.id = CASE WHEN e.target_id ~ '^[0-9]{1,18}$' THEN e.target_id::bigint END
				ORDER BY e.occurred_at DESC, e.id DESC""",
				(rs, n) -> new Row(rs.getLong(1), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getString(4),
						rs.getString(5), rs.getString(6), rs.getString(7), rs.getObject(8, Long.class),
						rs.getObject(9, UUID.class), rs.getString(10), rs.getString(11), rs.getString(12),
						rs.getString(13), rs.getObject(14, Integer.class), rs.getInt(15)),
				arguments.toArray());
	}

	/** The event with the ID, with the names of its actor resolved now. */
	public Optional<EventRow> event(long id) {
		return this.jdbc.query("""
				SELECT e.id, e.chain_seq, e.record_hash, e.occurred_at, e.event_type, e.event_category, e.severity,
				       e.outcome, e.source, host(e.source_ip), e.request_id, e.actor_type, e.actor_person_id,
				       e.actor_admin_id, coalesce(p.name, a.login_name), e.agent_id, e.agent_label, e.agent_run,
				       e.target_type, e.target_id, e.entity_id, e.entity_name, e.details::text
				FROM audit.events e
				LEFT JOIN persons p ON p.id = e.actor_person_id
				LEFT JOIN system_admin_accounts a ON a.id = e.actor_admin_id
				WHERE e.id = ?""",
				(rs, n) -> new EventRow(rs.getLong(1), rs.getLong(2), rs.getBytes(3), rs.getTimestamp(4).toInstant(),
						rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
						rs.getString(10), rs.getString(11), rs.getString(12), rs.getObject(13, Long.class),
						rs.getObject(14, UUID.class), rs.getString(15), rs.getString(16), rs.getString(17),
						rs.getString(18), rs.getString(19), rs.getString(20), rs.getObject(21, Integer.class),
						rs.getString(22), rs.getString(23)),
				id)
			.stream()
			.findFirst();
	}

	/** The changes of the event in the order they were stored. */
	public List<ChangeRow> changes(long eventId) {
		return this.jdbc.query("""
				SELECT id, property_def_id, property_name, system_field, value_protection, old_value, new_value,
				       old_value_enc, new_value_enc, key_id
				FROM audit.event_changes WHERE event_id = ? ORDER BY id""",
				(rs, n) -> new ChangeRow(rs.getLong(1), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getBoolean(4), "encrypted".equals(rs.getString(5)), rs.getString(6), rs.getString(7),
						rs.getBytes(8), rs.getBytes(9), rs.getString(10)),
				eventId);
	}

	/**
	 * Persons, service accounts and local administrators with an event whose name contains the text,
	 * ignoring case, ordered by name, of one kind when {@code type} is set; {@code %}, {@code _} and {@code \} in the text match literally.
	 */
	public List<ActorRow> searchActors(String text, String type, int limit) {
		String pattern = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
		return this.jdbc.query("""
				SELECT type, ref, name FROM (
				    SELECT CASE WHEN p.person_type = 'service-account' THEN 'service-account' ELSE 'person' END AS type,
				           p.id::text AS ref, p.name AS name
				    FROM persons p
				    WHERE p.name ILIKE ? ESCAPE '\\'
				      AND EXISTS (SELECT 1 FROM audit.events e WHERE e.actor_person_id = p.id)
				    UNION ALL
				    SELECT 'system-admin-account', a.id::text, a.login_name
				    FROM system_admin_accounts a
				    WHERE a.login_name ILIKE ? ESCAPE '\\'
				      AND EXISTS (SELECT 1 FROM audit.events e WHERE e.actor_admin_id = a.id)
				) actors
				WHERE ?::text IS NULL OR type = ?
				ORDER BY lower(name), name, ref LIMIT ?""",
				(rs, n) -> new ActorRow(rs.getString(1), rs.getString(2), rs.getString(3)), pattern, pattern, type, type,
				limit);
	}

	/**
	 * Marks the first read of the audit log in the session; {@code true} only for the request that
	 * changed the row, so that concurrent requests of one session record one event (design D4).
	 */
	public boolean markSessionRead(UUID sessionId, Instant at) {
		return this.jdbc.update(
				"UPDATE sessions SET audit_read_recorded_at = ? WHERE id = ? AND audit_read_recorded_at IS NULL",
				Timestamp.from(at), sessionId) == 1;
	}

	/** As {@link #markSessionRead} for an access token of a service account. */
	public boolean markTokenRead(UUID accessTokenId, Instant at) {
		return this.jdbc.update(
				"UPDATE access_tokens SET audit_read_recorded_at = ? WHERE id = ? AND audit_read_recorded_at IS NULL",
				Timestamp.from(at), accessTokenId) == 1;
	}

}
