package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.config.migration.MigrationSet;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Migration db/migration/V79__navigation_tree_dashboard_items.sql (us-176-dashboards-in-explorer
 * D3): the item type {@code dashboard} is accepted with a reference only, other types stay
 * rejected, and the entries of all existing types survive the migration unchanged.
 */
class NavigationTreeDashboardItemsMigrationTests {

	@Test
	void aDashboardEntryNeedsTheReferenceAndNoEntityAndOtherTypesStayRejected() throws Exception {
		OeaDatabase database = OeaDatabases.freshMigrated();
		try {
			long person = Long.parseLong(single(database, "INSERT INTO persons (name, email) VALUES ('Kurt', "
					+ "'kurt-dash-items@example.org') RETURNING id"));
			String root = single(database, "SELECT id::text FROM tree_nodes WHERE parent_id IS NULL");
			try (Connection app = OeaDatabases.asRole(database, "oea_app"); Statement statement = app.createStatement()) {
				String folder = folder(statement, "Dashboards", root, person);
				statement.executeUpdate(item(folder, "dashboard", UUID.randomUUID().toString(), null, person));
				assertThatExceptionOfType(SQLException.class)
					.isThrownBy(() -> statement.executeUpdate(item(folder, "dashboard", null, null, person)))
					.withMessageContaining("tree_node_items_reference");
				assertThatExceptionOfType(SQLException.class)
					.isThrownBy(() -> statement
						.executeUpdate(item(folder, "dashboard", UUID.randomUUID().toString(), 1, person)))
					.withMessageContaining("tree_node_items_reference");
				assertThatExceptionOfType(SQLException.class)
					.isThrownBy(() -> statement
						.executeUpdate(item(folder, "plateau", UUID.randomUUID().toString(), null, person)))
					.withMessageContaining("tree_node_items_item_type_check");
				String same = UUID.randomUUID().toString();
				statement.executeUpdate(item(folder, "dashboard", same, null, person));
				assertThatExceptionOfType(SQLException.class)
					.isThrownBy(() -> statement.executeUpdate(item(folder, "dashboard", same, null, person)))
					.withMessageContaining("tree_node_items_once_per_folder");
			}
		}
		finally {
			database.stop();
		}
	}

	@Test
	void existingEntriesOfAllTypesStayUnchanged() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("78")
				.load()
				.migrate();
			long person = Long.parseLong(single(old, "INSERT INTO persons (name, email) VALUES ('Kurt', "
					+ "'kurt-old-items@example.org') RETURNING id"));
			String root = single(old, "SELECT id::text FROM tree_nodes WHERE parent_id IS NULL");
			String folder = folder(old, "Old", root, person);
			String metatype = single(old, "INSERT INTO metatypes (config_id, name) VALUES "
					+ "('00000000-0000-0000-0000-000000000001', 'Application') RETURNING id::text");
			int entity = Integer.parseInt(single(old, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('"
					+ metatype + "', 'SAP ERP', " + person + ") RETURNING id"));
			for (String type : new String[] { "catalog", "solution", "diagram" }) {
				single(old, item(folder, type, UUID.randomUUID().toString(), null, person) + " RETURNING id::text");
			}
			single(old, item(folder, "entity", null, entity, person) + " RETURNING id::text");
			assertThat(single(old, "SELECT count(*) FROM tree_node_items WHERE tree_node_id = '" + folder + "'"))
				.isEqualTo("4");
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT string_agg(item_type, ',' ORDER BY item_type) FROM tree_node_items "
					+ "WHERE tree_node_id = '" + folder + "'")).isEqualTo("catalog,diagram,entity,solution");
		}
		finally {
			old.stop();
		}
	}

	private static String folder(Statement statement, String name, String parent, long person) throws SQLException {
		try (ResultSet rs = statement.executeQuery("INSERT INTO tree_nodes (name, parent_id, created_by) VALUES ('"
				+ name + "', '" + parent + "', " + person + ") RETURNING id::text")) {
			rs.next();
			return rs.getString(1);
		}
	}

	private static String folder(OeaDatabase database, String name, String parent, long person) throws SQLException {
		return single(database, "INSERT INTO tree_nodes (name, parent_id, created_by) VALUES ('" + name + "', '"
				+ parent + "', " + person + ") RETURNING id::text");
	}

	private static String item(String folder, String type, String reference, Integer entity, long person) {
		return "INSERT INTO tree_node_items (tree_node_id, item_type, reference_id, entity_id, created_by) VALUES ('"
				+ folder + "', '" + type + "', " + ((reference != null) ? "'" + reference + "'" : "NULL") + ", "
				+ ((entity != null) ? entity.toString() : "NULL") + ", " + person + ")";
	}

	private static String single(OeaDatabase database, String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(database); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
