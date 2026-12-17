package io.oea.core.access;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQL on {@code idp_group_mappings} beyond the JPA repository (S17 change 3, ADR-051). */
@Repository
public class IdpMappingStore {

	/** An approved mapping that matches a group. */
	public record MatchedMapping(UUID id, String roleId) {
	}

	/** A mapping as stored, with its approval status; {@code deleted} for a soft-deleted one. */
	public record StoredMapping(UUID id, UUID authProviderId, String issuer, String groupIdentifier, String roleId,
			boolean active, String approvalStatus, int version, boolean deleted) {
	}

	private final JdbcTemplate jdbc;

	public IdpMappingStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Forgets the last match of the mapping. */
	public void clearLastMatch(UUID mappingId) {
		this.jdbc.update("UPDATE idp_group_mappings SET last_matched_at = NULL WHERE id = ?", mappingId);
	}

	/** The active, approved mappings of the issuer for the groups, ordered by role. */
	public List<MatchedMapping> findActiveForGroups(String issuer, List<String> groupIdentifiers) {
		return this.jdbc.query("""
				SELECT id, role_id FROM idp_group_mappings
				WHERE issuer = ? AND active AND deleted_at IS NULL AND approval_status = 'approved'
				  AND group_identifier = ANY (?) ORDER BY role_id, id""",
				(rs, n) -> new MatchedMapping(rs.getObject(1, UUID.class), rs.getString(2)), issuer,
				groupIdentifiers.toArray(String[]::new));
	}

	/**
	 * Records the last match of the mapping at most once per threshold; a mapping to a role with an
	 * administrative permission only if the second factor is verified.
	 */
	public void recordMatch(UUID mappingId, Instant now, Instant matchedBefore, boolean secondFactorVerified) {
		this.jdbc.update("""
				UPDATE idp_group_mappings m SET last_matched_at = ?
				WHERE m.id = ? AND (m.last_matched_at IS NULL OR m.last_matched_at < ?)
				  AND (? OR NOT EXISTS (SELECT 1 FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id
				                        WHERE rp.role_id = m.role_id AND p.admin_class))""", Timestamp.from(now),
				mappingId, Timestamp.from(matchedBefore), secondFactorVerified);
	}

	/** The mapping with its row locked ({@code FOR UPDATE}), also a deleted one. */
	public java.util.Optional<StoredMapping> lock(UUID mappingId) {
		return this.jdbc.query("""
				SELECT id, auth_provider_id, issuer, group_identifier, role_id, active, approval_status, version,
				       deleted_at IS NOT NULL
				FROM idp_group_mappings WHERE id = ? FOR UPDATE""",
				(rs, n) -> new StoredMapping(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getString(7), rs.getInt(8),
						rs.getBoolean(9)),
				mappingId)
			.stream()
			.findFirst();
	}

	/**
	 * Applies the values of an approved request to the mapping: the new values, the status {@code approved},
	 * the decision, a raised version and, if the group or the role changed, no last match (D4).
	 */
	public void applyApproved(UUID mappingId, UUID authProviderId, String groupIdentifier, String roleId,
			boolean active, Instant at, Long byPersonId, UUID byAdminId, boolean clearLastMatch) {
		this.jdbc.update("""
				UPDATE idp_group_mappings m SET auth_provider_id = ?, issuer = p.issuer, group_identifier = ?, role_id = ?,
				       active = ?, approval_status = 'approved', decided_at = ?, decided_by_person_id = ?,
				       decided_by_admin_id = ?, updated_at = ?, updated_by_person_id = ?, updated_by_admin_id = ?,
				       version = m.version + 1,
				       last_matched_at = CASE WHEN ? THEN NULL ELSE m.last_matched_at END
				FROM auth_providers p WHERE m.id = ? AND p.id = ?""", authProviderId, groupIdentifier, roleId, active,
				Timestamp.from(at), byPersonId, byAdminId, Timestamp.from(at), byPersonId, byAdminId, clearLastMatch,
				mappingId, authProviderId);
	}

	/** Rejects a pending new mapping and soft-deletes it, so the same mapping can be requested again (D5). */
	public void rejectNew(UUID mappingId, Instant at, Long byPersonId, UUID byAdminId) {
		this.jdbc.update("""
				UPDATE idp_group_mappings SET approval_status = 'rejected', decided_at = ?, decided_by_person_id = ?,
				       decided_by_admin_id = ?, deleted_at = ?, deleted_by_person_id = ?, deleted_by_admin_id = ?
				WHERE id = ? AND approval_status = 'pending' AND deleted_at IS NULL""", Timestamp.from(at), byPersonId,
				byAdminId, Timestamp.from(at), byPersonId, byAdminId, mappingId);
	}

	/**
	 * Settles a pending new mapping whose request is cancelled by a deactivation: it stays as an approved, inactive
	 * mapping, which grants nothing (D2).
	 */
	public void settlePending(UUID mappingId, Instant at, Long byPersonId, UUID byAdminId) {
		this.jdbc.update("""
				UPDATE idp_group_mappings SET approval_status = 'approved', decided_at = ?, decided_by_person_id = ?,
				       decided_by_admin_id = ?
				WHERE id = ? AND approval_status = 'pending'""", Timestamp.from(at), byPersonId, byAdminId, mappingId);
	}

}
