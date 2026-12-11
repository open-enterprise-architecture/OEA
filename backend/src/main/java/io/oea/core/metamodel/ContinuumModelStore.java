package io.oea.core.metamodel;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The continuum model of the instance (V66, design D2 of us-107-continuum-building-blocks): which
 * metatypes play ABB, SBB, refines, implements, instance-of and conforms-to, which properties play
 * the continuum level, the industry and the SBB governance status, and which enum values mean the
 * industry level and prohibited. One row with a version for optimistic locking, like
 * {@code lineage_model}.
 */
@Repository
public class ContinuumModelStore {

	private static final String SELECT = """
			SELECT m.abb_metatype_id, m.sbb_metatype_id, m.refines_metatype_id, m.implements_metatype_id,
			       m.instance_of_metatype_id, m.conforms_to_metatype_id, m.continuum_level_property_id,
			       m.industry_level_value_id, m.industry_property_id, m.governance_status_property_id,
			       m.prohibited_status_value_id, m.version,
			       (SELECT name FROM metatypes WHERE id = m.abb_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.sbb_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.refines_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.implements_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.instance_of_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.conforms_to_metatype_id),
			       (SELECT name FROM property_definitions WHERE id = m.continuum_level_property_id),
			       (SELECT value FROM property_enum_values WHERE id = m.industry_level_value_id),
			       (SELECT name FROM property_definitions WHERE id = m.industry_property_id),
			       (SELECT name FROM property_definitions WHERE id = m.governance_status_property_id),
			       (SELECT value FROM property_enum_values WHERE id = m.prohibited_status_value_id)
			FROM continuum_model m WHERE m.id = 1""";

	private static final String UPDATE = """
			UPDATE continuum_model SET abb_metatype_id = ?, sbb_metatype_id = ?, refines_metatype_id = ?,
			       implements_metatype_id = ?, instance_of_metatype_id = ?, conforms_to_metatype_id = ?,
			       continuum_level_property_id = ?, industry_level_value_id = ?, industry_property_id = ?,
			       governance_status_property_id = ?, prohibited_status_value_id = ?,
			       version = version + 1, updated_at = ?""";

	private final JdbcTemplate jdbc;

	public ContinuumModelStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The eleven parts: IDs of metatypes, property definitions and enum values, each {@code null} while unset. */
	public record Parts(UUID abb, UUID sbb, UUID refines, UUID implementsType, UUID instanceOf, UUID conformsTo,
			UUID continuumLevel, UUID industryLevel, UUID industry, UUID governanceStatus, UUID prohibitedStatus) {
	}

	/** The names (metatype and property names, enum values) of the parts, each {@code null} while unset. */
	public record Names(String abb, String sbb, String refines, String implementsType, String instanceOf,
			String conformsTo, String continuumLevel, String industryLevel, String industry, String governanceStatus,
			String prohibitedStatus) {
	}

	/** The parts with their names and the version. */
	public record Row(Parts parts, Names names, int version) {
	}

	/** The row. */
	public Row get() {
		return this.jdbc.queryForObject(SELECT, ContinuumModelStore::row);
	}

	/** The row, locked for a write ({@code FOR UPDATE}). */
	public Row lock() {
		return this.jdbc.queryForObject(SELECT + " FOR UPDATE OF m", ContinuumModelStore::row);
	}

	/** Stores the parts and raises the version by one; the caller locked the row and checked the version. */
	public Row update(Parts parts, long personId, Instant now) {
		this.jdbc.update(UPDATE + ", updated_by = ? WHERE id = 1", args(parts, now, personId));
		return get();
	}

	/** Stores the parts without a principal, as a package import does, and raises the version. */
	public Row updateBySystem(Parts parts, Instant now) {
		this.jdbc.update(UPDATE + " WHERE id = 1", args(parts, now));
		return get();
	}

	private static Object[] args(Parts parts, Instant now, Object... more) {
		Object[] args = new Object[12 + more.length];
		Object[] head = { parts.abb(), parts.sbb(), parts.refines(), parts.implementsType(), parts.instanceOf(),
				parts.conformsTo(), parts.continuumLevel(), parts.industryLevel(), parts.industry(),
				parts.governanceStatus(), parts.prohibitedStatus(), Timestamp.from(now) };
		System.arraycopy(head, 0, args, 0, head.length);
		System.arraycopy(more, 0, args, head.length, more.length);
		return args;
	}

	private static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new Row(
				new Parts(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
						rs.getObject(4, UUID.class), rs.getObject(5, UUID.class), rs.getObject(6, UUID.class),
						rs.getObject(7, UUID.class), rs.getObject(8, UUID.class), rs.getObject(9, UUID.class),
						rs.getObject(10, UUID.class), rs.getObject(11, UUID.class)),
				new Names(rs.getString(13), rs.getString(14), rs.getString(15), rs.getString(16), rs.getString(17),
						rs.getString(18), rs.getString(19), rs.getString(20), rs.getString(21), rs.getString(22),
						rs.getString(23)),
				rs.getInt(12));
	}

}
