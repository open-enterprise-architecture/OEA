package io.oea.core.diagram;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The comment threads of the diagrams, their comments and mentions (V74, change us-165-diagram-notes-and-threads D3):
 * all SQL of the threads lives here (ADR-051). Writes happen under the row lock of the diagram.
 */
@Repository
public class CommentThreadStore {

	private final JdbcTemplate jdbc;

	public CommentThreadStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A thread with the data of its summary: the first comment's author and time, and the comments that are not deleted. */
	public record ThreadRow(UUID id, UUID diagramId, String anchorKind, UUID anchorTarget, BigDecimal x, BigDecimal y,
			String status, Long resolvedBy, String resolvedByName, Instant resolvedAt, long createdBy, Instant createdAt,
			Instant updatedAt, long firstAuthorId, String firstAuthorName, Instant firstCommentAt, int commentCount) {
	}

	/** A comment; {@code text} is {@code null} for a deleted one. */
	public record CommentRow(UUID id, UUID threadId, long authorId, String authorName, String text, Instant createdAt,
			Instant editedAt, Instant deletedAt, List<Mention> mentions) {
	}

	/** A mentioned person. */
	public record Mention(long personId, String name) {
	}

	/** A new thread. */
	public record NewThread(UUID id, UUID diagramId, String anchorKind, UUID anchorTarget, BigDecimal x, BigDecimal y,
			long createdBy, Instant at) {
	}

	private static final String SUMMARY = """
			SELECT t.id, t.diagram_id, t.anchor_kind, t.anchor_target, t.x_pt, t.y_pt, t.status, t.resolved_by, rb.name,
			       t.resolved_at, t.created_by, t.created_at, t.updated_at, fc.author_id, fa.name, fc.created_at,
			       (SELECT count(*) FROM thread_comments c WHERE c.thread_id = t.id AND c.deleted_at IS NULL)
			FROM comment_threads t
			LEFT JOIN persons rb ON rb.id = t.resolved_by
			JOIN LATERAL (SELECT c.author_id, c.created_at FROM thread_comments c WHERE c.thread_id = t.id
			              ORDER BY c.sort_id LIMIT 1) fc ON true
			JOIN persons fa ON fa.id = fc.author_id""";

	private static final org.springframework.jdbc.core.RowMapper<ThreadRow> THREAD = (rs, n) -> new ThreadRow(
			rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getObject(4, UUID.class),
			rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getString(7), (Long) rs.getObject(8), rs.getString(9),
			instant(rs.getTimestamp(10)), rs.getLong(11), rs.getTimestamp(12).toInstant(), rs.getTimestamp(13).toInstant(),
			rs.getLong(14), rs.getString(15), rs.getTimestamp(16).toInstant(), rs.getInt(17));

	private static Instant instant(Timestamp timestamp) {
		return (timestamp == null) ? null : timestamp.toInstant();
	}

	/** The threads of the diagram in order of creation, the open ones only when {@code openOnly}. */
	public List<ThreadRow> threads(UUID diagramId, boolean openOnly) {
		return this.jdbc.query(SUMMARY + " WHERE t.diagram_id = ?" + (openOnly ? " AND t.status = 'open'" : "")
				+ " ORDER BY t.created_at, t.id", THREAD, diagramId);
	}

	public Optional<ThreadRow> thread(UUID diagramId, UUID threadId) {
		return this.jdbc.query(SUMMARY + " WHERE t.diagram_id = ? AND t.id = ?", THREAD, diagramId, threadId)
			.stream()
			.findFirst();
	}

	/** The threads of the diagram anchored to one of the targets (a shape or an edge). */
	public List<ThreadRow> anchoredTo(UUID diagramId, Collection<UUID> targets) {
		if (targets.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query(SUMMARY + " WHERE t.diagram_id = ? AND t.anchor_target = ANY (?::uuid[]) ORDER BY t.created_at, t.id",
				THREAD, diagramId, (Object) targets.stream().map(UUID::toString).toArray(String[]::new));
	}

	public int countThreads(UUID diagramId) {
		return this.jdbc.queryForObject("SELECT count(*) FROM comment_threads WHERE diagram_id = ?", Integer.class,
				diagramId);
	}

	public int countComments(UUID threadId) {
		return this.jdbc.queryForObject("SELECT count(*) FROM thread_comments WHERE thread_id = ?", Integer.class,
				threadId);
	}

	public void insertThread(NewThread thread) {
		Timestamp at = Timestamp.from(thread.at());
		this.jdbc.update("""
				INSERT INTO comment_threads (id, diagram_id, anchor_kind, anchor_target, x_pt, y_pt, status, created_by,
				    created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, 'open', ?, ?, ?)""", thread.id(), thread.diagramId(), thread.anchorKind(),
				thread.anchorTarget(), thread.x(), thread.y(), thread.createdBy(), at, at);
	}

	public void setStatus(UUID threadId, String status, Long resolvedBy, Instant at) {
		this.jdbc.update("""
				UPDATE comment_threads SET status = ?, resolved_by = ?, resolved_at = ?, updated_at = ? WHERE id = ?""",
				status, resolvedBy, (resolvedBy == null) ? null : Timestamp.from(at), Timestamp.from(at), threadId);
	}

	public void touch(UUID threadId, Instant at) {
		this.jdbc.update("UPDATE comment_threads SET updated_at = ? WHERE id = ?", Timestamp.from(at), threadId);
	}

	/** Moves a thread to the last position of its removed element. */
	public void setPosition(UUID threadId, BigDecimal x, BigDecimal y, Instant at) {
		this.jdbc.update("UPDATE comment_threads SET x_pt = ?, y_pt = ?, updated_at = ? WHERE id = ?", x, y,
				Timestamp.from(at), threadId);
	}

	public void insertComment(UUID id, UUID threadId, long authorId, String text, Instant at, Collection<Long> mentions) {
		this.jdbc.update("""
				INSERT INTO thread_comments (id, thread_id, author_id, text, created_at) VALUES (?, ?, ?, ?, ?)""", id,
				threadId, authorId, text, Timestamp.from(at));
		insertMentions(id, mentions);
	}

	/** Replaces the text and the mentions of a comment and sets the time of the edit. */
	public void editComment(UUID commentId, String text, Instant at, Collection<Long> mentions) {
		this.jdbc.update("UPDATE thread_comments SET text = ?, edited_at = ? WHERE id = ?", text, Timestamp.from(at),
				commentId);
		this.jdbc.update("DELETE FROM thread_comment_mentions WHERE comment_id = ?", commentId);
		insertMentions(commentId, mentions);
	}

	/** Removes the text and the mentions of a comment; the row stays as a placeholder. */
	public void deleteComment(UUID commentId, Instant at) {
		this.jdbc.update("UPDATE thread_comments SET text = NULL, deleted_at = ? WHERE id = ?", Timestamp.from(at), commentId);
		this.jdbc.update("DELETE FROM thread_comment_mentions WHERE comment_id = ?", commentId);
	}

	private void insertMentions(UUID commentId, Collection<Long> mentions) {
		if (mentions.isEmpty()) {
			return;
		}
		this.jdbc.batchUpdate("INSERT INTO thread_comment_mentions (comment_id, person_id) VALUES (?, ?)",
				mentions.stream().map((person) -> new Object[] { commentId, person }).toList());
	}

	/** The comments of the thread in order of creation, with their mentions. */
	public List<CommentRow> comments(UUID threadId) {
		return comments("c.thread_id = ?", threadId);
	}

	public Optional<CommentRow> comment(UUID threadId, UUID commentId) {
		return comments("c.thread_id = ? AND c.id = ?", threadId, commentId).stream().findFirst();
	}

	private List<CommentRow> comments(String where, Object... args) {
		Map<UUID, CommentRow> found = new LinkedHashMap<>();
		this.jdbc.query("""
				SELECT c.id, c.thread_id, c.author_id, a.name, c.text, c.created_at, c.edited_at, c.deleted_at
				FROM thread_comments c JOIN persons a ON a.id = c.author_id WHERE """ + " " + where + " ORDER BY c.sort_id",
				(rs) -> {
					UUID id = rs.getObject(1, UUID.class);
					found.put(id, new CommentRow(id, rs.getObject(2, UUID.class), rs.getLong(3), rs.getString(4),
							rs.getString(5), rs.getTimestamp(6).toInstant(), instant(rs.getTimestamp(7)),
							instant(rs.getTimestamp(8)), new ArrayList<>()));
				}, args);
		if (found.isEmpty()) {
			return List.of();
		}
		this.jdbc.query("""
				SELECT m.comment_id, m.person_id, p.name FROM thread_comment_mentions m JOIN persons p ON p.id = m.person_id
				WHERE m.comment_id = ANY (?::uuid[]) ORDER BY p.name, p.id""", (rs) -> {
					found.get(rs.getObject(1, UUID.class)).mentions().add(new Mention(rs.getLong(2), rs.getString(3)));
				}, (Object) found.keySet().stream().map(UUID::toString).toArray(String[]::new));
		return new ArrayList<>(found.values());
	}

	/** The IDs of the persons who wrote a comment of the thread, deleted comments included. */
	public List<Long> authors(UUID threadId) {
		return this.jdbc.queryForList("SELECT DISTINCT author_id FROM thread_comments WHERE thread_id = ? ORDER BY author_id",
				Long.class, threadId);
	}

}
