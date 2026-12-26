package io.oea.core.documentation;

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
 * The shared text of the chapters that are written together (US-178, design D4 of us-178-document-co-editing; V80):
 * one state per chapter with its epoch and the Yjs updates the server does not read. SQL only (ADR-051); the
 * rules are in {@code app.documentation.collaboration}.
 */
@Repository
public class DocumentTextStore {

	/** The kind of chapter a state belongs to. */
	public enum Kind {

		ENTITY("entity_chapter_id", "entity_document_chapter_versions"),
		SOLUTION("solution_chapter_id", "solution_document_chapter_versions");

		private final String column;

		private final String versionTable;

		Kind(String column, String versionTable) {
			this.column = column;
			this.versionTable = versionTable;
		}

		String column() {
			return this.column;
		}

		String versionTable() {
			return this.versionTable;
		}

	}

	/** A state; {@code seedVersion} is null until the first writer seeded it. */
	public record State(UUID id, Kind kind, UUID chapterId, UUID epoch, Long seedVersion, byte[] snapshot,
			long snapshotSeq, long seq, long savedSeq, long savedVersion, String savedContent) {
	}

	/** An update; {@code data} is empty once a snapshot replaced it. */
	public record Update(long seq, long client, long counter, byte[] data, Long personId) {
	}

	private static final String STATE = """
			SELECT id, entity_chapter_id, solution_chapter_id, epoch, seed_version, snapshot, snapshot_seq, seq, saved_seq,
			    saved_version, saved_content FROM documentation_text_states""";

	private final JdbcTemplate jdbc;

	public DocumentTextStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<State> find(Kind kind, UUID chapterId) {
		return this.jdbc.query(STATE + " WHERE " + kind.column() + " = ?", (rs, n) -> state(rs, kind, chapterId), chapterId)
			.stream()
			.findFirst();
	}

	/** Every state, for the sweep and for the start of the instance. */
	public List<State> all() {
		return this.jdbc.query(STATE, (rs, n) -> {
			Kind kind = (rs.getObject(2) != null) ? Kind.ENTITY : Kind.SOLUTION;
			return state(rs, kind, rs.getObject((kind == Kind.ENTITY) ? 2 : 3, UUID.class));
		});
	}

	private static State state(ResultSet rs, Kind kind, UUID chapterId) throws SQLException {
		return new State(rs.getObject(1, UUID.class), kind, chapterId, rs.getObject(4, UUID.class),
				(rs.getObject(5) != null) ? rs.getLong(5) : null, rs.getBytes(6), rs.getLong(7), rs.getLong(8),
				rs.getLong(9), rs.getLong(10), rs.getString(11));
	}

	public State create(Kind kind, UUID chapterId, long savedVersion, String savedContent) {
		UUID id = UUID.randomUUID();
		UUID epoch = UUID.randomUUID();
		this.jdbc.update("INSERT INTO documentation_text_states (id, " + kind.column()
				+ ", epoch, saved_version, saved_content) VALUES (?, ?, ?, ?, ?)", id, chapterId, epoch, savedVersion,
				savedContent);
		return new State(id, kind, chapterId, epoch, null, null, 0, 0, 0, savedVersion, savedContent);
	}

	public void delete(UUID stateId) {
		this.jdbc.update("DELETE FROM documentation_text_states WHERE id = ?", stateId);
	}

	/** The updates after {@code seq}, in order; the ones a snapshot replaced have no data and are not returned. */
	public List<Update> after(UUID stateId, long seq) {
		return this.jdbc.query("""
				SELECT seq, client, counter, data, person_id FROM documentation_text_updates
				WHERE state_id = ? AND seq > ? AND length(data) > 0 ORDER BY seq""", (rs, n) -> new Update(rs.getLong(1),
				rs.getLong(2), rs.getLong(3), rs.getBytes(4), (rs.getObject(5) != null) ? rs.getLong(5) : null), stateId,
				seq);
	}

	/** The number of the update a client sent with the counter, or the highest counter of the client below it. */
	public Optional<Long> seqOf(UUID stateId, long client, long counter) {
		return this.jdbc.query("SELECT seq FROM documentation_text_updates WHERE state_id = ? AND client = ? AND counter = ?",
				(rs, n) -> rs.getLong(1), stateId, client, counter)
			.stream()
			.findFirst();
	}

	/** Whether the client sent a message with a counter not below this one (a message sent again). */
	public boolean seen(UUID stateId, long client, long counter) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM documentation_text_updates WHERE state_id = ? AND client = ? AND counter >= ?)",
				Boolean.class, stateId, client, counter));
	}

	/** Appends the update as number {@code seq}, the next one, and raises the count of the state. */
	public void append(UUID stateId, long seq, long client, long counter, byte[] data, Long personId) {
		this.jdbc.update("""
				INSERT INTO documentation_text_updates (state_id, seq, client, counter, data, person_id)
				VALUES (?, ?, ?, ?, ?, ?)""", stateId, seq, client, counter, data, personId);
		this.jdbc.update("UPDATE documentation_text_states SET seq = ? WHERE id = ?", seq, stateId);
	}

	public void seeded(UUID stateId, long version) {
		this.jdbc.update("UPDATE documentation_text_states SET seed_version = ? WHERE id = ?", version, stateId);
	}

	/** Records that a version covers the updates up to {@code seq}. */
	public void saved(UUID stateId, long seq, long version, String content) {
		this.jdbc.update("""
				UPDATE documentation_text_states SET saved_seq = ?, saved_version = ?, saved_content = ? WHERE id = ?""", seq,
				version, content, stateId);
	}

	/** The chapter text of the state was replaced by a write from elsewhere that was merged: only the version moves. */
	public void savedVersion(UUID stateId, long version, String content) {
		this.jdbc.update("UPDATE documentation_text_states SET saved_version = ?, saved_content = ? WHERE id = ?", version,
				content, stateId);
	}

	/** Replaces the updates up to {@code seq} by the snapshot; their rows stay without data. */
	public void snapshot(UUID stateId, long seq, byte[] data) {
		this.jdbc.update("UPDATE documentation_text_states SET snapshot = ?, snapshot_seq = ? WHERE id = ?", data, seq,
				stateId);
		this.jdbc.update("UPDATE documentation_text_updates SET data = ''::bytea WHERE state_id = ? AND seq <= ?", stateId,
				seq);
	}

	/** The bytes the state holds: the snapshot and the updates after it. */
	public long bytes(UUID stateId) {
		Long bytes = this.jdbc.queryForObject("""
				SELECT coalesce((SELECT length(snapshot) FROM documentation_text_states WHERE id = ?), 0)
				     + coalesce((SELECT sum(length(data)) FROM documentation_text_updates WHERE state_id = ?), 0)""",
				Long.class, stateId, stateId);
		return (bytes != null) ? bytes : 0;
	}

	/** The number of updates that hold data. */
	public long updateCount(UUID stateId) {
		Long count = this.jdbc.queryForObject(
				"SELECT count(*) FROM documentation_text_updates WHERE state_id = ? AND length(data) > 0", Long.class, stateId);
		return (count != null) ? count : 0;
	}

	/** Takes the row lock of the state; call in a transaction. */
	public void lock(UUID stateId) {
		this.jdbc.queryForObject("SELECT id FROM documentation_text_states WHERE id = ? FOR UPDATE", UUID.class, stateId);
	}

	static Timestamp ts(Instant instant) {
		return Timestamp.from(instant);
	}

	/** Whether the person sent an update with a number in {@code (after, upto]}. */
	public boolean sentBetween(UUID stateId, long after, long upto, long personId) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM documentation_text_updates WHERE state_id = ? AND seq > ? AND seq <= ?"
						+ " AND person_id = ?)", Boolean.class, stateId, after, upto, personId));
	}

	/** The person who sent the last update with a number in {@code (after, upto]}. */
	public Optional<Long> lastAuthor(UUID stateId, long after, long upto) {
		return this.jdbc.query("SELECT person_id FROM documentation_text_updates WHERE state_id = ? AND seq > ? AND seq <= ?"
				+ " AND person_id IS NOT NULL ORDER BY seq DESC LIMIT 1", (rs, n) -> rs.getLong(1), stateId, after, upto)
			.stream()
			.findFirst();
	}

}
