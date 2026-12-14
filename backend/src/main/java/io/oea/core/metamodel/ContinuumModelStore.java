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
			       m.prohibited_status_value_id, m.pattern_metatype_id, m.reference_architecture_metatype_id,
			       m.composed_of_metatype_id, m.related_to_metatype_id, m.problem_property_id,
			       m.architecture_governance_status_property_id, m.approved_status_value_id, m.deprecated_status_value_id,
			       m.trm_category_metatype_id, m.classified_in_metatype_id, m.preferred_standard_metatype_id,
			       m.accepted_alternative_metatype_id, m.deprecated_option_metatype_id,
			       m.evaluation_criteria_property_id, m.last_reviewed_property_id, m.version,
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
			       (SELECT value FROM property_enum_values WHERE id = m.prohibited_status_value_id),
			       (SELECT name FROM metatypes WHERE id = m.pattern_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.reference_architecture_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.composed_of_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.related_to_metatype_id),
			       (SELECT name FROM property_definitions WHERE id = m.problem_property_id),
			       (SELECT name FROM property_definitions WHERE id = m.architecture_governance_status_property_id),
			       (SELECT value FROM property_enum_values WHERE id = m.approved_status_value_id),
			       (SELECT value FROM property_enum_values WHERE id = m.deprecated_status_value_id),
			       (SELECT name FROM metatypes WHERE id = m.trm_category_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.classified_in_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.preferred_standard_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.accepted_alternative_metatype_id),
			       (SELECT name FROM metatypes WHERE id = m.deprecated_option_metatype_id),
			       (SELECT name FROM property_definitions WHERE id = m.evaluation_criteria_property_id),
			       (SELECT name FROM property_definitions WHERE id = m.last_reviewed_property_id)
			FROM continuum_model m WHERE m.id = 1""";

	private static final String UPDATE = """
			UPDATE continuum_model SET abb_metatype_id = ?, sbb_metatype_id = ?, refines_metatype_id = ?,
			       implements_metatype_id = ?, instance_of_metatype_id = ?, conforms_to_metatype_id = ?,
			       continuum_level_property_id = ?, industry_level_value_id = ?, industry_property_id = ?,
			       governance_status_property_id = ?, prohibited_status_value_id = ?,
			       pattern_metatype_id = ?, reference_architecture_metatype_id = ?, composed_of_metatype_id = ?,
			       related_to_metatype_id = ?, problem_property_id = ?, architecture_governance_status_property_id = ?,
			       approved_status_value_id = ?, deprecated_status_value_id = ?,
			       trm_category_metatype_id = ?, classified_in_metatype_id = ?, preferred_standard_metatype_id = ?,
			       accepted_alternative_metatype_id = ?, deprecated_option_metatype_id = ?,
			       evaluation_criteria_property_id = ?, last_reviewed_property_id = ?,
			       version = version + 1, updated_at = ?""";

	private final JdbcTemplate jdbc;

	public ContinuumModelStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The twenty-six parts: IDs of metatypes, property definitions and enum values, each {@code null} while unset. */
	public record Parts(UUID abb, UUID sbb, UUID refines, UUID implementsType, UUID instanceOf, UUID conformsTo,
			UUID continuumLevel, UUID industryLevel, UUID industry, UUID governanceStatus, UUID prohibitedStatus,
			UUID pattern, UUID referenceArchitecture, UUID composedOf, UUID relatedTo, UUID problem,
			UUID architectureGovernanceStatus, UUID approvedStatus, UUID deprecatedStatus, UUID trmCategory,
			UUID classifiedIn, UUID preferredStandard, UUID acceptedAlternative, UUID deprecatedOption,
			UUID evaluationCriteria, UUID lastReviewed) {
	}

	/** The names (metatype and property names, enum values) of the parts, each {@code null} while unset. */
	public record Names(String abb, String sbb, String refines, String implementsType, String instanceOf,
			String conformsTo, String continuumLevel, String industryLevel, String industry, String governanceStatus,
			String prohibitedStatus, String pattern, String referenceArchitecture, String composedOf,
			String relatedTo, String problem, String architectureGovernanceStatus, String approvedStatus,
			String deprecatedStatus, String trmCategory, String classifiedIn, String preferredStandard,
			String acceptedAlternative, String deprecatedOption, String evaluationCriteria, String lastReviewed) {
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
		Object[] args = new Object[27 + more.length];
		Object[] head = { parts.abb(), parts.sbb(), parts.refines(), parts.implementsType(), parts.instanceOf(),
				parts.conformsTo(), parts.continuumLevel(), parts.industryLevel(), parts.industry(),
				parts.governanceStatus(), parts.prohibitedStatus(), parts.pattern(), parts.referenceArchitecture(),
				parts.composedOf(), parts.relatedTo(), parts.problem(), parts.architectureGovernanceStatus(),
				parts.approvedStatus(), parts.deprecatedStatus(), parts.trmCategory(), parts.classifiedIn(),
				parts.preferredStandard(), parts.acceptedAlternative(), parts.deprecatedOption(),
				parts.evaluationCriteria(), parts.lastReviewed(), Timestamp.from(now) };
		System.arraycopy(head, 0, args, 0, head.length);
		System.arraycopy(more, 0, args, head.length, more.length);
		return args;
	}

	private static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new Row(
				new Parts(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
						rs.getObject(4, UUID.class), rs.getObject(5, UUID.class), rs.getObject(6, UUID.class),
						rs.getObject(7, UUID.class), rs.getObject(8, UUID.class), rs.getObject(9, UUID.class),
						rs.getObject(10, UUID.class), rs.getObject(11, UUID.class), rs.getObject(12, UUID.class),
						rs.getObject(13, UUID.class), rs.getObject(14, UUID.class), rs.getObject(15, UUID.class),
						rs.getObject(16, UUID.class), rs.getObject(17, UUID.class), rs.getObject(18, UUID.class),
						rs.getObject(19, UUID.class), rs.getObject(20, UUID.class), rs.getObject(21, UUID.class),
						rs.getObject(22, UUID.class), rs.getObject(23, UUID.class), rs.getObject(24, UUID.class),
						rs.getObject(25, UUID.class), rs.getObject(26, UUID.class)),
				new Names(rs.getString(28), rs.getString(29), rs.getString(30), rs.getString(31), rs.getString(32),
						rs.getString(33), rs.getString(34), rs.getString(35), rs.getString(36), rs.getString(37),
						rs.getString(38), rs.getString(39), rs.getString(40), rs.getString(41), rs.getString(42),
						rs.getString(43), rs.getString(44), rs.getString(45), rs.getString(46), rs.getString(47),
						rs.getString(48), rs.getString(49), rs.getString(50), rs.getString(51), rs.getString(52),
						rs.getString(53)),
				rs.getInt(27));
	}

}
