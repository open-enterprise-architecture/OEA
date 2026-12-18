package io.oea.core.access;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The persons who hold a permission, without a session of theirs (change us-165-diagram-notes-and-threads D4, ADR-051).
 * {@code PermissionResolver} resolves the IdP-derived roles only for the login session of the caller, so it cannot answer
 * for another person. This query follows {@code ApprovalStore.administratorIds}: a person holds the permission when it is an
 * approved permission of a role the person holds through a granted local assignment that is valid now, or through a row of
 * {@code session_idp_roles} of the person's most recent login session whose IdP group mapping is still active, approved and
 * not deleted. Unlike the administrators, the session need not be live: an IdP-only reader who is logged out still counts.
 * Only active human persons are considered; the local system admin account and the service accounts are not persons here.
 */
@Repository
public class PermissionHolderStore {

	private final JdbcTemplate jdbc;

	public PermissionHolderStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** An active person holding the permission. */
	public record Holder(long id, String name) {
	}

	private static final String HOLDS = """
			p.status = 'active' AND p.person_type = 'human' AND (
			    EXISTS (SELECT 1 FROM role_assignments a
			            JOIN role_permissions rp ON rp.role_id = a.role_id AND rp.approval_status = 'approved'
			                                    AND rp.permission_id = ?
			            WHERE a.person_id = p.id AND a.status = 'granted' AND a.valid_from <= ?
			              AND (a.valid_to IS NULL OR a.valid_to > ?))
			    OR EXISTS (SELECT 1 FROM session_idp_roles sr
			               JOIN idp_group_mappings m ON m.id = sr.idp_group_mapping_id AND m.active
			                                         AND m.deleted_at IS NULL AND m.approval_status = 'approved'
			               JOIN role_permissions rp ON rp.role_id = sr.role_id AND rp.approval_status = 'approved'
			                                       AND rp.permission_id = ?
			               WHERE sr.session_id = (SELECT s.id FROM sessions s WHERE s.person_id = p.id
			                                      ORDER BY s.created_at DESC, s.id DESC LIMIT 1)))""";

	/** The persons among the IDs who are active and hold the permission. */
	public List<Holder> holders(String permission, Collection<Long> personIds, Instant now) {
		if (personIds.isEmpty()) {
			return List.of();
		}
		Timestamp at = Timestamp.from(now);
		return this.jdbc.query("SELECT p.id, p.name FROM persons p WHERE p.id = ANY (?) AND " + HOLDS + " ORDER BY p.id",
				(rs, n) -> new Holder(rs.getLong(1), rs.getString(2)), (Object) personIds.toArray(Long[]::new), permission, at,
				at, permission);
	}

	/** The names of the persons with these IDs, as far as they exist. */
	public java.util.Map<Long, String> names(Collection<Long> personIds) {
		java.util.Map<Long, String> names = new java.util.HashMap<>();
		if (personIds.isEmpty()) {
			return names;
		}
		this.jdbc.query("SELECT id, name FROM persons WHERE id = ANY (?)", (rs) -> {
			names.put(rs.getLong(1), rs.getString(2));
		}, (Object) personIds.toArray(Long[]::new));
		return names;
	}

	/**
	 * At most {@code limit} persons holding the permission whose name contains {@code namePart} ignoring case, wildcards taken
	 * literally, by name ignoring case, then ID.
	 */
	public List<Holder> search(String permission, String namePart, int limit, Instant now) {
		Timestamp at = Timestamp.from(now);
		String pattern = "%" + namePart.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
		return this.jdbc.query("SELECT p.id, p.name FROM persons p WHERE lower(p.name) LIKE lower(?) ESCAPE '\\' AND " + HOLDS
				+ " ORDER BY lower(p.name), p.id LIMIT ?", (rs, n) -> new Holder(rs.getLong(1), rs.getString(2)), pattern,
				permission, at, at, permission, limit);
	}

}
