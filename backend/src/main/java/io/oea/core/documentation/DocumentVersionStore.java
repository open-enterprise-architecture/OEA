package io.oea.core.documentation;

import io.oea.core.documentation.DocumentTextStore.Kind;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The open versions of the chapters (US-178, design D6 of us-178-document-co-editing; V80): per person and chapter
 * at most one version is open; it takes the new number of the chapter with every save and closes when its window
 * ends, when the person leaves, or before a write from elsewhere. SQL only (ADR-051).
 */
@Repository
public class DocumentVersionStore {

	/** The open version of a person. */
	public record Open(UUID chapterId, long personId, long version, Instant openedAt, Instant savedAt, Integer idleMinutes,
			Integer maxMinutes) {
	}

	/** A version that was closed. */
	public record Closed(UUID chapterId, long personId, long version, Instant openedAt, Instant closedAt, String title,
			String alias, List<String> changedFields) {
	}

	private final JdbcTemplate jdbc;

	public DocumentVersionStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Open> open(Kind kind, UUID chapterId, long personId) {
		return this.jdbc.query("SELECT chapter_id, saved_by, version, opened_at, saved_at, idle_minutes, max_minutes FROM "
				+ kind.versionTable() + " WHERE chapter_id = ? AND saved_by = ? AND closed_at IS NULL",
				(rs, n) -> open(rs), chapterId, personId)
			.stream()
			.findFirst();
	}

	/** Every open version of the kind, for the sweep. */
	public List<Open> allOpen(Kind kind) {
		return this.jdbc.query("SELECT chapter_id, saved_by, version, opened_at, saved_at, idle_minutes, max_minutes FROM "
				+ kind.versionTable() + " WHERE closed_at IS NULL", (rs, n) -> open(rs));
	}

	private static Open open(ResultSet rs) throws SQLException {
		return new Open(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3), rs.getTimestamp(4).toInstant(),
				rs.getTimestamp(5).toInstant(), (rs.getObject(6) != null) ? rs.getInt(6) : null,
				(rs.getObject(7) != null) ? rs.getInt(7) : null);
	}

	/** Opens a version with the windows in force. */
	public void insertOpen(Kind kind, UUID chapterId, long version, String title, String alias, String content,
			long personId, Instant now, int idleMinutes, int maxMinutes, List<String> changed) {
		this.jdbc.update("INSERT INTO " + kind.versionTable()
				+ " (chapter_id, version, title, alias, content, saved_at, saved_by, opened_at, closed_at, idle_minutes, max_minutes,"
				+ " changed_fields) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?::text[])", chapterId, version, title, alias,
				content, Timestamp.from(now), personId, Timestamp.from(now), idleMinutes, maxMinutes, array(changed));
	}

	/** The save of an open version: it takes the new number and the new state. */
	public void updateOpen(Kind kind, UUID chapterId, long personId, long newVersion, String title, String alias,
			String content, Instant now, List<String> changed) {
		this.jdbc.update("UPDATE " + kind.versionTable()
				+ " SET version = ?, title = ?, alias = ?, content = ?, saved_at = ?, changed_fields = (SELECT coalesce("
				+ "array_agg(DISTINCT f ORDER BY f), '{}') FROM unnest(changed_fields || ?::text[]) AS f)"
				+ " WHERE chapter_id = ? AND saved_by = ? AND closed_at IS NULL", newVersion, title, alias, content,
				Timestamp.from(now), array(changed), chapterId, personId);
	}

	/** Closes the open versions of the chapter (of one person when {@code personId} is set). */
	public List<Closed> close(Kind kind, UUID chapterId, Long personId, String reason, Instant now) {
		return this.jdbc.query("UPDATE " + kind.versionTable() + " SET closed_at = ?, close_reason = ? WHERE chapter_id = ?"
				+ " AND closed_at IS NULL AND (?::bigint IS NULL OR saved_by = ?::bigint)"
				+ " RETURNING chapter_id, saved_by, version, opened_at, closed_at, title, alias, changed_fields",
				(rs, n) -> new Closed(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3),
						rs.getTimestamp(4).toInstant(), rs.getTimestamp(5).toInstant(), rs.getString(6), rs.getString(7),
						List.of((String[]) rs.getArray(8).getArray())),
				Timestamp.from(now), reason, chapterId, personId, personId);
	}

	/** The text of the version the person has open, to tell the fields that changed since it opened. */
	public Optional<String> openContent(Kind kind, UUID chapterId, long personId) {
		return this.jdbc.query("SELECT content FROM " + kind.versionTable()
				+ " WHERE chapter_id = ? AND saved_by = ? AND closed_at IS NULL", (rs, n) -> rs.getString(1), chapterId,
				personId)
			.stream()
			.findFirst();
	}

	/** The ID of the document of a chapter, or empty if the chapter is gone. */
	public Optional<UUID> documentOf(Kind kind, UUID chapterId) {
		String table = (kind == Kind.ENTITY) ? "entity_document_chapters" : "solution_document_chapters";
		return this.jdbc.query("SELECT document_id FROM " + table + " WHERE id = ?", (rs, n) -> rs.getObject(1, UUID.class),
				chapterId)
			.stream()
			.findFirst();
	}

	private static String array(List<String> values) {
		return "{" + String.join(",", values) + "}";
	}

}
