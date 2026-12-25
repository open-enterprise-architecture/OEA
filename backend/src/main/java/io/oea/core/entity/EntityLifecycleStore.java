package io.oea.core.entity;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The deletions and the restores of deleted entities as rows of their own (V78, US-172; design D4 of us-172-message-log).
 * A deletion and an undeletion write no version (ADR-019); this append-only table feeds the recent changes. One row per
 * operation, for the entity deleted or restored on its own; what the cascade took along is only counted. Callers run in
 * the transaction of the deletion or the restore, so that a rollback leaves no row.
 */
@Repository
public class EntityLifecycleStore {

	/** What happened to the entity. */
	public enum Kind {

		DELETED("deleted"), UNDELETED("undeleted");

		private final String text;

		Kind(String text) {
			this.text = text;
		}

		public String text() {
			return this.text;
		}

	}

	private final JdbcTemplate jdbc;

	public EntityLifecycleStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Records the operation; {@code cascadedCount} counts the dependent objects taken along (not the entity itself). */
	public void record(int entityId, Kind kind, long personId, Instant at, int cascadedCount) {
		this.jdbc.update("""
				INSERT INTO entity_lifecycle_events (entity_id, kind, changed_by, changed_at, cascaded_count)
				VALUES (?, ?, ?, ?, ?)""", entityId, kind.text(), personId, Timestamp.from(at), cascadedCount);
	}

}
