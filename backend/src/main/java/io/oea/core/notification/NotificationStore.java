package io.oea.core.notification;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQL on {@code notifications} (change us-150-four-eyes-approval D7, ADR-051). */
@Repository
public class NotificationStore {

	/** A notification of a person; the payload is the stored JSON. */
	public record Row(long id, String kind, UUID approvalRequestId, Instant createdAt, boolean read, String payload) {
	}

	private final JdbcTemplate jdbc;

	public NotificationStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Stores one notification per recipient. */
	public void insert(Collection<Long> personIds, String kind, UUID approvalRequestId, String payloadJson, Instant at) {
		for (Long personId : personIds) {
			this.jdbc.update("""
					INSERT INTO notifications (person_id, kind, approval_request_id, payload, created_at)
					VALUES (?, ?, ?, ?::jsonb, ?)""", personId, kind, approvalRequestId, payloadJson, Timestamp.from(at));
		}
	}

	/**
	 * The notifications of the person, newest first, after the cursor position ({@code null} for the first page).
	 * Asks for {@code limit} rows; the caller asks for one more than it shows to know whether a page follows.
	 */
	public List<Row> list(long personId, boolean unreadOnly, Instant afterCreatedAt, Long afterId, int limit) {
		return this.jdbc.query("""
				SELECT id, kind, approval_request_id, created_at, read_at IS NOT NULL, payload::text
				FROM notifications
				WHERE person_id = ? AND (NOT ? OR read_at IS NULL)
				  AND (?::timestamptz IS NULL OR (created_at, id) < (?::timestamptz, ?::bigint))
				ORDER BY created_at DESC, id DESC LIMIT ?""",
				(rs, n) -> new Row(rs.getLong(1), rs.getString(2), rs.getObject(3, UUID.class),
						rs.getTimestamp(4).toInstant(), rs.getBoolean(5), rs.getString(6)),
				personId, unreadOnly, (afterCreatedAt != null) ? Timestamp.from(afterCreatedAt) : null,
				(afterCreatedAt != null) ? Timestamp.from(afterCreatedAt) : null, afterId, limit);
	}

	/** The number of unread notifications of the person. */
	public int unreadCount(long personId) {
		Integer count = this.jdbc.queryForObject(
				"SELECT count(*) FROM notifications WHERE person_id = ? AND read_at IS NULL", Integer.class, personId);
		return (count != null) ? count : 0;
	}

	/** Marks the own notifications among the IDs as read; foreign and unknown IDs change nothing. */
	public int markRead(long personId, Collection<Long> ids, Instant at) {
		return this.jdbc.update("UPDATE notifications SET read_at = ? WHERE person_id = ? AND id = ANY (?) AND read_at IS NULL",
				Timestamp.from(at), personId, ids.toArray(Long[]::new));
	}

	/** Marks every unread notification of the person as read. */
	public int markAllRead(long personId, Instant at) {
		return this.jdbc.update("UPDATE notifications SET read_at = ? WHERE person_id = ? AND read_at IS NULL",
				Timestamp.from(at), personId);
	}

	/** Deletes the notifications created at or before the time (retention); returns their number. */
	public int deleteCreatedAtOrBefore(Instant time) {
		return this.jdbc.update("DELETE FROM notifications WHERE created_at <= ?", Timestamp.from(time));
	}

}
