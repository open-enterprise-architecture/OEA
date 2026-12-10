package io.oea.core.rendering;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * The settings of the diagram rendering (V57): one row with the PlantUML server URL, the allowed internal
 * hosts, the Draw.io editor URL, the entity search switch (V64) and a version for optimistic locking, like {@code diagram_settings}.
 */
@Repository
public class DiagramRenderingSettingsStore {

	private static final String COLUMNS = "plantuml_server_url, allowed_hosts, drawio_editor_url, drawio_entity_search, version";

	private static final RowMapper<Settings> MAPPER = (rs, n) -> new Settings(rs.getString(1),
			List.of((String[]) rs.getArray(2).getArray()), rs.getString(3), rs.getBoolean(4), rs.getLong(5));

	private final JdbcTemplate jdbc;

	public DiagramRenderingSettingsStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The stored values with their version. */
	public record Settings(String plantumlServerUrl, List<String> allowedHosts, String drawioEditorUrl, boolean drawioEntitySearch,
			long version) {
	}

	public Settings get() {
		return this.jdbc.queryForObject("SELECT " + COLUMNS + " FROM diagram_rendering_settings WHERE id = 1", MAPPER);
	}

	/** The settings, locked for a write (FOR UPDATE). */
	public Settings lock() {
		return this.jdbc.queryForObject("SELECT " + COLUMNS + " FROM diagram_rendering_settings WHERE id = 1 FOR UPDATE",
				MAPPER);
	}

	/** The stored version only. */
	public long version() {
		return this.jdbc.queryForObject("SELECT version FROM diagram_rendering_settings WHERE id = 1", Long.class);
	}

	/** Replaces the values and raises the version by one; the caller locked the row and checked the version. */
	public Settings update(String plantumlServerUrl, List<String> allowedHosts, String drawioEditorUrl,
			boolean drawioEntitySearch, Long personId, Instant now) {
		this.jdbc.update("""
				UPDATE diagram_rendering_settings SET plantuml_server_url = ?, allowed_hosts = ?, drawio_editor_url = ?,
				drawio_entity_search = ?, version = version + 1, updated_at = ?, updated_by = ? WHERE id = 1""", (ps) -> {
			ps.setString(1, plantumlServerUrl);
			ps.setArray(2, ps.getConnection().createArrayOf("text", allowedHosts.toArray(String[]::new)));
			ps.setString(3, drawioEditorUrl);
			ps.setBoolean(4, drawioEntitySearch);
			ps.setTimestamp(5, Timestamp.from(now));
			if (personId == null) {
				ps.setNull(6, java.sql.Types.BIGINT);
			}
			else {
				ps.setLong(6, personId);
			}
		});
		return get();
	}

}
