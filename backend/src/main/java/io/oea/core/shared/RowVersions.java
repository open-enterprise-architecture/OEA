package io.oea.core.shared;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The version columns of the shared mutable resources (ADR-052). {@link #bump} is a compare-and-set
 * on the row: the check and the increment are one statement, and the row lock it takes lasts until the end of
 * the transaction, so two writes with the same version cannot both succeed.
 */
@Repository
public class RowVersions {

	/** A versioned row: the table, its key column and the version column. */
	public enum Row {

		PLATEAU("plateaus", "id", "version"),
		DELTA("entity_deltas", "id", "version"),
		CATALOG("catalogs", "id", "version"),
		TREE_NODE("tree_nodes", "id", "version"),
		TREE_NODE_ITEM("tree_node_items", "id", "version"),
		PROPERTY_VISIBILITY("visibility_settings", "id", "property_visibility_version"),
		OVERRIDE_ROLES("visibility_settings", "id", "override_roles_version"),
		PERSON_METATYPE("visibility_settings", "id", "person_metatype_version"),
		HISTORY_VISIBILITY("visibility_settings", "id", "history_visibility_version"),
		PERSON_LINK_MAPPING("person_link_mapping", "id", "version"),
		AUTH_PROVIDER("auth_providers", "id", "version"),
		IDP_GROUP_MAPPING("idp_group_mappings", "id", "version"),
		AUTHORIZATION_ROLE("authorization_roles", "id", "version"),
		PERSON_IDENTITY("person_identities", "id", "version"),
		PERSON("persons", "id", "version"),
		PASSWORD_POLICY("system_settings", "id", "password_policy_version"),
		SECOND_FACTOR_POLICY("system_settings", "id", "second_factor_policy_version"),
		PRIVILEGED_CHANGE_APPROVAL("system_settings", "id", "privileged_change_approval_version"),
		COLLABORATION_VERSIONS("system_settings", "id", "collaboration_versions_version"),
		PORTAL_RELEASE("system_settings", "id", "portal_release_version"),
		CONFIGURATION("metamodel_configurations", "id", "version"),
		LABELS("metamodel_label_versions", "locale", "version");

		private final String table;

		private final String key;

		private final String column;

		Row(String table, String key, String column) {
			this.table = table;
			this.key = key;
			this.column = column;
		}

	}

	/** The key of the singleton rows. */
	public static final short SINGLETON = 1;

	private final JdbcTemplate jdbc;

	public RowVersions(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The current version, empty if the row does not exist. */
	public Optional<Integer> version(Row row, Object key) {
		return this.jdbc
			.query("SELECT " + row.column + " FROM " + row.table + " WHERE " + row.key + " = ?",
					(rs, i) -> rs.getInt(1), key)
			.stream()
			.findFirst();
	}

	/** The current version with the row locked until the end of the transaction, empty if the row does not exist. */
	public Optional<Integer> lock(Row row, Object key) {
		return this.jdbc
			.query("SELECT " + row.column + " FROM " + row.table + " WHERE " + row.key + " = ? FOR UPDATE",
					(rs, i) -> rs.getInt(1), key)
			.stream()
			.findFirst();
	}

	/**
	 * Raises the version by one if it is the expected one.
	 *
	 * @return the new version, or empty if the row does not exist or has another version
	 */
	public Optional<Integer> bump(Row row, Object key, long expected) {
		return this.jdbc
			.query("UPDATE " + row.table + " SET " + row.column + " = " + row.column + " + 1 WHERE " + row.key
					+ " = ? AND " + row.column + " = ? RETURNING " + row.column, (rs, i) -> rs.getInt(1), key,
					(int) expected)
			.stream()
			.findFirst();
	}

	/** Raises the version by one without a comparison: a change made as a side effect of another operation. */
	public void touch(Row row, Object key) {
		this.jdbc.update("UPDATE " + row.table + " SET " + row.column + " = " + row.column + " + 1 WHERE " + row.key
				+ " = ?", key);
	}

}
