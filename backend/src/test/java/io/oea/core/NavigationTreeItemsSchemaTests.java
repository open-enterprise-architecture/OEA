package io.oea.core;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Schema of navigation tree items (us-095-navigation-tree-items D1): the
 * checks of item type and reference for both kinds and one entity once per folder.
 */
class NavigationTreeItemsSchemaTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	private static OeaDatabase postgres;

	private static long personId;

	private static String rootId;

	private static int entityId;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		personId = Long.parseLong(single(postgres, "INSERT INTO persons (name, email) VALUES ('Kurt', "
				+ "'kurt-items@example.org') RETURNING id"));
		rootId = single(postgres, "SELECT id::text FROM tree_nodes WHERE parent_id IS NULL");
		entityId = Integer.parseInt(entity(postgres, "SAP ERP"));
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void anEntityEntryNeedsTheEntityAndNoReference() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			String folder = folder(statement, "Entity Checks", rootId);
			statement.executeUpdate(item(folder, "entity", null, entityId));
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(folder, "entity", null, null)))
				.withMessageContaining("tree_node_items_reference");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(folder, "entity", UUID.randomUUID(), null)))
				.withMessageContaining("tree_node_items_reference");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(folder, "entity", UUID.randomUUID(), entityId + 1)))
				.withMessageContaining("tree_node_items_reference");
		}
	}

	@ParameterizedTest
	@CsvSource({ "catalog", "solution", "diagram", "dashboard" })
	void anyOtherEntryNeedsTheReferenceAndNoEntity(String itemType) throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			String folder = folder(statement, "Reference Checks " + itemType, rootId);
			statement.executeUpdate(item(folder, itemType, UUID.randomUUID(), null));
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(folder, itemType, null, null)))
				.withMessageContaining("tree_node_items_reference");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(folder, itemType, UUID.randomUUID(), entityId)))
				.withMessageContaining("tree_node_items_reference");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(folder, itemType, null, entityId)))
				.withMessageContaining("tree_node_items_reference");
		}
	}

	@Test
	void theItemTypeIsLimited() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			String folder = folder(statement, "Types", rootId);
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(folder, "plateau", UUID.randomUUID(), null)))
				.withMessageContaining("tree_node_items_item_type_check");
		}
	}

	@Test
	void anEntityIsPlacedOncePerFolderButInAnyNumberOfFolders() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			String first = folder(statement, "Once First", rootId);
			String second = folder(statement, "Once Second", rootId);
			statement.executeUpdate(item(first, "entity", null, entityId));
			statement.executeUpdate(item(second, "entity", null, entityId));
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(first, "entity", null, entityId)))
				.withMessageContaining("tree_node_items_entity_once_per_folder");
		}
	}

	@Test
	void theEntityMustExist() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			String folder = folder(statement, "Unknown Entity", rootId);
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate(item(folder, "entity", null, 2_000_000_000)))
				.withMessageContaining("foreign key");
		}
	}

	private static String folder(Statement statement, String name, String parentId) throws SQLException {
		try (ResultSet rs = statement.executeQuery("INSERT INTO tree_nodes (name, parent_id, created_by) VALUES ('"
				+ name + "', '" + parentId + "', " + personId + ") RETURNING id::text")) {
			rs.next();
			return rs.getString(1);
		}
	}

	private static String item(String nodeId, String itemType, UUID referenceId, Integer entity) {
		return "INSERT INTO tree_node_items (tree_node_id, item_type, reference_id, entity_id, created_by) VALUES ('"
				+ nodeId + "', '" + itemType + "', " + ((referenceId != null) ? "'" + referenceId + "'" : "NULL")
				+ ", " + ((entity != null) ? entity.toString() : "NULL") + ", " + personId + ")";
	}

	private static String entity(OeaDatabase database, String name) throws SQLException {
		String metatype = single(database, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG
				+ "', 'Application " + UUID.randomUUID() + "') RETURNING id::text");
		return single(database, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + metatype + "', '"
				+ name + "', " + personId + ") RETURNING id");
	}

	private static String single(OeaDatabase database, String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(database); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
