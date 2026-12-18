package io.oea.core.diagram;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The windows of the versions per author (V73, change us-162-diagram-co-editing D7): columns of the singleton row of
 * {@code system_settings}, like the four-eyes setting (V72). Without a settings row the defaults 2 and 15 apply.
 */
@Repository
public class CollaborationSettingsStore {

	private final JdbcTemplate jdbc;

	public CollaborationSettingsStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The windows in minutes with the version of the setting. */
	public record Settings(int idleMinutes, int maxMinutes, int version) {
	}

	public Settings get() {
		return this.jdbc.query("""
				SELECT collaboration_version_idle_minutes, collaboration_version_max_minutes, collaboration_versions_version
				FROM system_settings WHERE id = 1""", (rs, n) -> new Settings(rs.getInt(1), rs.getInt(2), rs.getInt(3)))
			.stream()
			.findFirst()
			.orElse(new Settings(2, 15, 1));
	}

	/** The settings row locked for a write; its version. */
	public Settings lock() {
		return this.jdbc.query("""
				SELECT collaboration_version_idle_minutes, collaboration_version_max_minutes, collaboration_versions_version
				FROM system_settings WHERE id = 1 FOR UPDATE""",
				(rs, n) -> new Settings(rs.getInt(1), rs.getInt(2), rs.getInt(3))).stream().findFirst().orElse(null);
	}

	/** Writes the windows and raises the version. */
	public Settings update(int idleMinutes, int maxMinutes, Instant now) {
		this.jdbc.update("""
				UPDATE system_settings SET collaboration_version_idle_minutes = ?, collaboration_version_max_minutes = ?,
				    collaboration_versions_version = collaboration_versions_version + 1, updated_at = ? WHERE id = 1""",
				idleMinutes, maxMinutes, Timestamp.from(now));
		return get();
	}

}
