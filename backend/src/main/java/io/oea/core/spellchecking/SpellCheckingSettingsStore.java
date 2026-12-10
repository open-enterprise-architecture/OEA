package io.oea.core.spellchecking;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * The settings of the spell checking (V65): one row with the LanguageTool server URL, the allowed internal hosts
 * and a version for optimistic locking, like {@code diagram_rendering_settings}.
 */
@Repository
public class SpellCheckingSettingsStore {

	private static final String COLUMNS = "language_tool_url, allowed_hosts, version";

	private static final RowMapper<Settings> MAPPER = (rs, n) -> new Settings(rs.getString(1),
			List.of((String[]) rs.getArray(2).getArray()), rs.getLong(3));

	private final JdbcTemplate jdbc;

	public SpellCheckingSettingsStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The stored values with their version. */
	public record Settings(String languageToolUrl, List<String> allowedHosts, long version) {
	}

	public Settings get() {
		return this.jdbc.queryForObject("SELECT " + COLUMNS + " FROM spell_checking_settings WHERE id = 1", MAPPER);
	}

	/** The settings, locked for a write (FOR UPDATE). */
	public Settings lock() {
		return this.jdbc.queryForObject("SELECT " + COLUMNS + " FROM spell_checking_settings WHERE id = 1 FOR UPDATE",
				MAPPER);
	}

	/** Replaces the values and raises the version by one; the caller locked the row and checked the version. */
	public Settings update(String languageToolUrl, List<String> allowedHosts, Long personId, Instant now) {
		this.jdbc.update("""
				UPDATE spell_checking_settings SET language_tool_url = ?, allowed_hosts = ?, version = version + 1,
				updated_at = ?, updated_by = ? WHERE id = 1""", (ps) -> {
			ps.setString(1, languageToolUrl);
			ps.setArray(2, ps.getConnection().createArrayOf("text", allowedHosts.toArray(String[]::new)));
			ps.setTimestamp(3, Timestamp.from(now));
			if (personId == null) {
				ps.setNull(4, java.sql.Types.BIGINT);
			}
			else {
				ps.setLong(4, personId);
			}
		});
		return get();
	}

}
