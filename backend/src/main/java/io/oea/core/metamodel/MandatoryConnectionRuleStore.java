package io.oea.core.metamodel;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The mandatory connections of element metatypes in {@code metatype_mandatory_connections} (design D1 of
 * us-189-mandatory-connections).
 */
@Repository
public class MandatoryConnectionRuleStore {

	public static final String OUTGOING = "outgoing";

	public static final String INCOMING = "incoming";

	private static final String SELECT = """
			SELECT r.id, r.metatype_id, r.connection_metatype_id, c.name, r.direction, r.other_metatype_id, o.name
			FROM metatype_mandatory_connections r
			JOIN metatypes c ON c.id = r.connection_metatype_id
			LEFT JOIN metatypes o ON o.id = r.other_metatype_id""";

	private final JdbcTemplate jdbc;

	public MandatoryConnectionRuleStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A rule with the names of its types; {@code otherMetatypeId} and its name are {@code null} for any type. */
	public record RuleRow(UUID id, UUID metatypeId, UUID connectionMetatypeId, String connectionName, String direction,
			UUID otherMetatypeId, String otherName) {

		public boolean outgoing() {
			return OUTGOING.equals(this.direction);
		}

		/** The connection in words, e.g. "Belongs To → Domain", or "Belongs To ← Domain" for an incoming one. */
		public String label() {
			String arrow = outgoing() ? " →" : " ←";
			return this.connectionName + arrow + ((this.otherName != null) ? " " + this.otherName : "");
		}

	}

	/** All rules by the name of the connection metatype, outgoing first, then the name of the other end. */
	public List<RuleRow> all() {
		return this.jdbc.query(SELECT
				+ " ORDER BY lower(c.name), r.direction DESC, lower(o.name) NULLS FIRST, r.id", (rs, n) -> row(rs));
	}

	/** The rule of the metatype itself, not of a base type. */
	public Optional<RuleRow> find(UUID id, UUID metatypeId) {
		return this.jdbc.query(SELECT + " WHERE r.id = ? AND r.metatype_id = ?", (rs, n) -> row(rs), id, metatypeId)
			.stream()
			.findFirst();
	}

	/** The number of rules of the metatype with the most of them. */
	public int mostOfOneMetatype() {
		Integer most = this.jdbc.queryForObject("""
				SELECT coalesce(max(n), 0) FROM (
				    SELECT count(*)::int AS n FROM metatype_mandatory_connections GROUP BY metatype_id) AS counts""",
				Integer.class);
		return (most != null) ? most : 0;
	}

	public void insert(UUID id, UUID metatypeId, UUID connectionMetatypeId, String direction, UUID otherMetatypeId,
			Long personId) {
		this.jdbc.update("""
				INSERT INTO metatype_mandatory_connections
				    (id, metatype_id, connection_metatype_id, direction, other_metatype_id, created_by)
				VALUES (?, ?, ?, ?, ?, ?)""", id, metatypeId, connectionMetatypeId, direction, otherMetatypeId, personId);
	}

	public void delete(UUID id) {
		this.jdbc.update("DELETE FROM metatype_mandatory_connections WHERE id = ?", id);
	}

	/** Removes the rules of a metatype. */
	public void deleteOf(UUID metatypeId) {
		this.jdbc.update("DELETE FROM metatype_mandatory_connections WHERE metatype_id = ?", metatypeId);
	}

	private static RuleRow row(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new RuleRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
				rs.getString(4), rs.getString(5), rs.getObject(6, UUID.class), rs.getString(7));
	}

}
