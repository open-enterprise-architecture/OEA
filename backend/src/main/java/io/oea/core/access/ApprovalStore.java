package io.oea.core.access;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQL on {@code approval_requests}, the setting of four-eyes approval in {@code system_settings} and the
 * administrators who decide (change us-150-four-eyes-approval D1, D2, D4, D5, ADR-051).
 */
@Repository
public class ApprovalStore {

	/** The stored setting. */
	public record Setting(boolean enabled, int timeoutDays, int version) {
	}

	/** A request to store. */
	public record NewRequest(UUID id, String kind, String roleId, Long personId, UUID assignmentId, UUID mappingId,
			UUID proposedProviderId, String proposedGroup, String proposedRoleId, Boolean proposedActive,
			List<String> permissions, Instant validFrom, Instant validTo, String reason, boolean sodConflict,
			Long requestedByPersonId, UUID requestedByAdminId, Instant requestedAt, Instant expiresAt) {
	}

	/** A request as stored, with the names of the persons and the role. */
	public record RequestRow(UUID id, String kind, String status, String roleId, String roleName, boolean rolePrivileged,
			Long personId, String personName, UUID assignmentId, UUID mappingId, UUID proposedProviderId,
			String proposedGroup, String proposedRoleId, Boolean proposedActive, List<String> permissions,
			Instant validFrom, Instant validTo, String reason, boolean sodConflict, Long requestedByPersonId,
			String requestedByPersonName, UUID requestedByAdminId, String requestedByAdminName, Instant requestedAt,
			Instant expiresAt, Long decidedByPersonId, String decidedByPersonName, UUID decidedByAdminId,
			String decidedByAdminName, Instant decidedAt, String decisionReason, String cancelCause,
			boolean withdrawn) {
	}

	private static final String SELECT = """
			SELECT r.id, r.kind, r.status, r.role_id, ro.name AS role_name,
			       EXISTS (SELECT 1 FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id
			               WHERE rp.role_id = r.role_id AND p.admin_class) AS role_privileged,
			       r.person_id, pe.name AS person_name, r.assignment_id, r.idp_group_mapping_id,
			       r.proposed_auth_provider_id, r.proposed_group_identifier, r.proposed_role_id, r.proposed_active,
			       r.permissions, r.valid_from, r.valid_to, r.reason, r.sod_conflict, r.requested_by_person_id,
			       rq.name AS requested_by_person, r.requested_by_admin_id, ra.login_name AS requested_by_admin,
			       r.requested_at, r.expires_at, r.decided_by_person_id, dp.name AS decided_by_person,
			       r.decided_by_admin_id, da.login_name AS decided_by_admin, r.decided_at, r.decision_reason,
			       r.cancel_cause, r.withdrawn
			FROM approval_requests r
			JOIN authorization_roles ro ON ro.id = r.role_id
			LEFT JOIN persons pe ON pe.id = r.person_id
			LEFT JOIN persons rq ON rq.id = r.requested_by_person_id
			LEFT JOIN system_admin_accounts ra ON ra.id = r.requested_by_admin_id
			LEFT JOIN persons dp ON dp.id = r.decided_by_person_id
			LEFT JOIN system_admin_accounts da ON da.id = r.decided_by_admin_id""";

	private final JdbcTemplate jdbc;

	public ApprovalStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * The setting with its row locked against a concurrent switch-off ({@code FOR SHARE}): a change of D2 reads
	 * it in its own transaction, and the switch-off waits for it (D1).
	 */
	public Setting settingForShare() {
		return this.jdbc.query("""
				SELECT privileged_assignment_approval, approval_timeout_days, privileged_change_approval_version
				FROM system_settings WHERE id = 1 FOR SHARE""",
				(rs, n) -> new Setting(rs.getBoolean(1), rs.getInt(2), rs.getInt(3)))
			.stream()
			.findFirst()
			// an instance without settings is not bootstrapped yet: the defaults
			.orElse(new Setting(false, 7, 1));
	}

	/** The setting without a lock; the defaults on an instance without settings. */
	public Setting setting() {
		return this.jdbc.query("""
				SELECT privileged_assignment_approval, approval_timeout_days, privileged_change_approval_version
				FROM system_settings WHERE id = 1""",
				(rs, n) -> new Setting(rs.getBoolean(1), rs.getInt(2), rs.getInt(3)))
			.stream()
			.findFirst()
			.orElse(new Setting(false, 7, 1));
	}

	/** Stores the setting and raises its version; returns the number of changed rows. */
	public int updateSetting(boolean enabled, int timeoutDays, Instant at, Long byPersonId, UUID byAdminId) {
		return this.jdbc.update("""
				UPDATE system_settings SET privileged_assignment_approval = ?, approval_timeout_days = ?,
				       updated_at = ?, updated_by_person_id = ?, updated_by_admin_id = ?,
				       privileged_change_approval_version = privileged_change_approval_version + 1
				WHERE id = 1""", enabled, timeoutDays, Timestamp.from(at), byPersonId, byAdminId);
	}

	/**
	 * The active persons who hold {@code role:assign}: through a granted, currently valid local assignment, or through a
	 * role derived from an IdP group mapping in a live session (D1). Not the system admin account, not service accounts.
	 */
	public List<Long> administratorIds(Instant now) {
		return this.jdbc.queryForList("""
				SELECT p.id FROM persons p
				WHERE p.status = 'active' AND p.person_type = 'human' AND (
				    EXISTS (SELECT 1 FROM role_assignments a
				            JOIN role_permissions rp ON rp.role_id = a.role_id AND rp.approval_status = 'approved'
				                                    AND rp.permission_id = 'role:assign'
				            WHERE a.person_id = p.id AND a.status = 'granted' AND a.valid_from <= ?
				              AND (a.valid_to IS NULL OR a.valid_to > ?))
				    OR EXISTS (SELECT 1 FROM sessions s
				               JOIN session_idp_roles sr ON sr.session_id = s.id
				               JOIN idp_group_mappings m ON m.id = sr.idp_group_mapping_id AND m.active
				                                         AND m.deleted_at IS NULL AND m.approval_status = 'approved'
				               JOIN role_permissions rp ON rp.role_id = sr.role_id AND rp.approval_status = 'approved'
				                                       AND rp.permission_id = 'role:assign'
				               WHERE s.person_id = p.id AND s.revoked_at IS NULL AND s.absolute_expires_at > ?))
				ORDER BY p.id""", Long.class, Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
	}

	/**
	 * Stores a pending request; returns {@code false} if a pending request of the target exists already (a unique
	 * index, also for two concurrent requests).
	 */
	public boolean insert(NewRequest request) {
		return this.jdbc.update("""
				INSERT INTO approval_requests (id, kind, role_id, person_id, assignment_id, idp_group_mapping_id,
				    proposed_auth_provider_id, proposed_group_identifier, proposed_role_id, proposed_active, permissions,
				    valid_from, valid_to, reason, sod_conflict, requested_by_person_id, requested_by_admin_id,
				    requested_at, expires_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING""",
				request.id(), request.kind(), request.roleId(), request.personId(), request.assignmentId(),
				request.mappingId(), request.proposedProviderId(), request.proposedGroup(), request.proposedRoleId(),
				request.proposedActive(), request.permissions().toArray(String[]::new), time(request.validFrom()),
				time(request.validTo()), request.reason(), request.sodConflict(), request.requestedByPersonId(),
				request.requestedByAdminId(), Timestamp.from(request.requestedAt()), Timestamp.from(request.expiresAt())) == 1;
	}

	/** One request. */
	public Optional<RequestRow> find(UUID id) {
		return this.jdbc.query(SELECT + " WHERE r.id = ?", (rs, n) -> row(rs), id).stream().findFirst();
	}

	/** One request with its row locked ({@code FOR UPDATE OF r}). */
	public Optional<RequestRow> lock(UUID id) {
		return this.jdbc.query(SELECT + " WHERE r.id = ? FOR UPDATE OF r", (rs, n) -> row(rs), id).stream().findFirst();
	}

	/** The pending request of a mapping, locked. */
	public Optional<RequestRow> lockPendingOfMapping(UUID mappingId) {
		return this.jdbc.query(SELECT + " WHERE r.idp_group_mapping_id = ? AND r.status = 'pending' FOR UPDATE OF r",
				(rs, n) -> row(rs), mappingId)
			.stream()
			.findFirst();
	}

	/** The IDs of the pending requests of the mappings, by mapping. */
	public Map<UUID, UUID> pendingRequestIdsByMapping() {
		return this.jdbc
			.query("SELECT idp_group_mapping_id, id FROM approval_requests WHERE kind = 'idp-group-mapping' "
					+ "AND status = 'pending'", (rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	/** The IDs of the pending requests of the roles, by role. */
	public Map<String, UUID> pendingRequestIdsByRole() {
		return this.jdbc
			.query("SELECT role_id, id FROM approval_requests WHERE kind = 'role-permission' AND status = 'pending'",
					(rs, n) -> Map.entry(rs.getString(1), rs.getObject(2, UUID.class)))
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	/** Every pending request, locked ({@code FOR UPDATE}); the switch-off cancels them (D1). */
	public List<RequestRow> lockAllPending() {
		return this.jdbc.query(SELECT + " WHERE r.status = 'pending' ORDER BY r.requested_at, r.id FOR UPDATE OF r",
				(rs, n) -> row(rs));
	}

	/** The pending requests whose expiry is due, locked and skipping locked ones. */
	public List<RequestRow> lockDue(Instant now) {
		return this.jdbc.query(SELECT + " WHERE r.status = 'pending' AND r.expires_at <= ? "
				+ "ORDER BY r.expires_at, r.id FOR UPDATE OF r SKIP LOCKED", (rs, n) -> row(rs), Timestamp.from(now));
	}

	/** The number of pending requests. */
	public int pendingCount() {
		Integer count = this.jdbc.queryForObject("SELECT count(*) FROM approval_requests WHERE status = 'pending'",
				Integer.class);
		return (count != null) ? count : 0;
	}

	/**
	 * Decides a pending request; returns 0 if it is not pending any more (the conditional update that makes the
	 * first of two concurrent decisions win, D4).
	 */
	public int decide(UUID id, String status, Instant at, Long byPersonId, UUID byAdminId, String reason,
			String cancelCause, boolean withdrawn) {
		return this.jdbc.update("""
				UPDATE approval_requests SET status = ?, decided_at = ?, decided_by_person_id = ?,
				       decided_by_admin_id = ?, decision_reason = ?, cancel_cause = ?, withdrawn = ?
				WHERE id = ? AND status = 'pending'""", status, Timestamp.from(at), byPersonId, byAdminId, reason,
				cancelCause, withdrawn, id);
	}

	/** The requests with the status and, if given, the kind, newest first. */
	public List<RequestRow> list(String status, String kind, int limit, int offset) {
		return this.jdbc.query(SELECT + " WHERE r.status = ? AND (?::text IS NULL OR r.kind = ?) "
				+ "ORDER BY r.requested_at DESC, r.id LIMIT ? OFFSET ?", (rs, n) -> row(rs), status, kind, kind, limit,
				offset);
	}

	/** The number of requests with the status and, if given, the kind. */
	public long count(String status, String kind) {
		Long count = this.jdbc.queryForObject(
				"SELECT count(*) FROM approval_requests WHERE status = ? AND (?::text IS NULL OR kind = ?)", Long.class,
				status, kind, kind);
		return (count != null) ? count : 0;
	}

	private static Timestamp time(Instant instant) {
		return (instant != null) ? Timestamp.from(instant) : null;
	}

	private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
		Timestamp value = rs.getTimestamp(column);
		return (value != null) ? value.toInstant() : null;
	}

	private static Long longOrNull(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
		long value = rs.getLong(column);
		return rs.wasNull() ? null : value;
	}

	private static RequestRow row(java.sql.ResultSet rs) throws java.sql.SQLException {
		Array permissions = rs.getArray("permissions");
		List<String> permissionList = (permissions != null) ? List.copyOf(Arrays.asList((String[]) permissions.getArray()))
				: List.of();
		boolean proposedActive = rs.getBoolean("proposed_active");
		Boolean proposed = rs.wasNull() ? null : proposedActive;
		return new RequestRow(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("status"),
				rs.getString("role_id"), rs.getString("role_name"), rs.getBoolean("role_privileged"),
				longOrNull(rs, "person_id"), rs.getString("person_name"), rs.getObject("assignment_id", UUID.class),
				rs.getObject("idp_group_mapping_id", UUID.class), rs.getObject("proposed_auth_provider_id", UUID.class),
				rs.getString("proposed_group_identifier"), rs.getString("proposed_role_id"), proposed, permissionList,
				instant(rs, "valid_from"), instant(rs, "valid_to"), rs.getString("reason"), rs.getBoolean("sod_conflict"),
				longOrNull(rs, "requested_by_person_id"), rs.getString("requested_by_person"),
				rs.getObject("requested_by_admin_id", UUID.class), rs.getString("requested_by_admin"),
				instant(rs, "requested_at"), instant(rs, "expires_at"), longOrNull(rs, "decided_by_person_id"),
				rs.getString("decided_by_person"), rs.getObject("decided_by_admin_id", UUID.class),
				rs.getString("decided_by_admin"), instant(rs, "decided_at"), rs.getString("decision_reason"),
				rs.getString("cancel_cause"), rs.getBoolean("withdrawn"));
	}

}
