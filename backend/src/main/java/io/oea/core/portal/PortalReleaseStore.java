package io.oea.core.portal;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * What the repository releases for the web portal (change us-186-portal-release D1): columns of the singleton row of
 * {@code system_settings}. Without a settings row the defaults apply: the repository is released, the notes are not.
 */
@Repository
public class PortalReleaseStore {

	private final JdbcTemplate jdbc;

	public PortalReleaseStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The release of the repository and of the notes of its diagrams, with the version of the setting. */
	public record Release(boolean repository, boolean notes, int version) {

		/** Notes are shown only while the repository is released. */
		public boolean notesShown() {
			return this.repository && this.notes;
		}

	}

	public Release get() {
		return this.jdbc.query("""
				SELECT portal_repository_released, portal_notes_released, portal_release_version
				FROM system_settings WHERE id = 1""",
				(rs, n) -> new Release(rs.getBoolean(1), rs.getBoolean(2), rs.getInt(3)))
			.stream()
			.findFirst()
			.orElse(new Release(true, false, 1));
	}

	/** Writes the release and raises the version. */
	public Release update(boolean repository, boolean notes, Instant now) {
		this.jdbc.update("""
				UPDATE system_settings SET portal_repository_released = ?, portal_notes_released = ?,
				    portal_release_version = portal_release_version + 1, updated_at = ? WHERE id = 1""",
				repository, notes, Timestamp.from(now));
		return get();
	}

}
