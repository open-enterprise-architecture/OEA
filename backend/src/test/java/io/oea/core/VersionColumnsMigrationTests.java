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
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Migration db/migration/V60__version_columns.sql (change api-2-if-match-shared-resources D2, ADR-052): the version
 * columns of the shared mutable resources start at 1 for the rows that exist before, accept 1 and reject 0, can be
 * raised by the application role, and the table of the label versions has one row per locale.
 */
class VersionColumnsMigrationTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	/** Table, version column, key column of the row that exists in a migrated database. */
	private static final String SINGLETONS = """
			visibility_settings,property_visibility_version,id
			visibility_settings,override_roles_version,id
			visibility_settings,person_metatype_version,id
			visibility_settings,history_visibility_version,id
			person_link_mapping,version,id
			system_settings,password_policy_version,id
			system_settings,second_factor_policy_version,id
			metamodel_label_versions,version,locale
			""";

	private static OeaDatabase postgres;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshProvisioned();
		migrate(postgres, "59");
		// the settings row exists once the instance is set up
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			statement.executeUpdate("INSERT INTO system_settings (id, instance_slug) VALUES (1, 'version-test')");
		}
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void theRowsThatExistBeforeGetVersionOneAndNewRowsToo() throws Exception {
		String person = single("INSERT INTO persons (name, email) VALUES ('Old', 'old-version@example.org') RETURNING id");
		String type = single("INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Old') RETURNING id");
		String catalog = single("INSERT INTO catalogs (name, primary_metatype_id, created_by, last_modified_by) VALUES ('Old', '"
				+ type + "', " + person + ", " + person + ") RETURNING id");
		String plateau = single("INSERT INTO plateaus (id, name, status, created_by) VALUES (gen_random_uuid(), 'Old', 'baseline', "
				+ person + ") RETURNING id");
		String root = single("SELECT id FROM tree_nodes WHERE parent_id IS NULL");
		migrate(postgres, null);

		assertThat(single("SELECT version FROM catalogs WHERE id = '" + catalog + "'")).isEqualTo("1");
		assertThat(single("SELECT version FROM plateaus WHERE id = '" + plateau + "'")).isEqualTo("1");
		assertThat(single("SELECT version FROM tree_nodes WHERE id = '" + root + "'")).isEqualTo("1");
		assertThat(single("SELECT version FROM persons WHERE id = " + person)).isEqualTo("1");
		assertThat(single("SELECT version FROM metamodel_configurations WHERE id = '" + INSTANCE_CONFIG + "'")).isEqualTo("1");
		String created = single("INSERT INTO plateaus (id, name, status, created_by) VALUES (gen_random_uuid(), 'New', 'realized', "
				+ person + ") RETURNING id");
		assertThat(single("SELECT version FROM plateaus WHERE id = '" + created + "'")).isEqualTo("1");
	}

	@Test
	void everySingletonRowStartsAtVersionOne() throws Exception {
		migrate(postgres, null);
		for (String line : SINGLETONS.strip().split("\n")) {
			String[] column = line.split(",");
			assertThat(single("SELECT min(" + column[1] + ") FROM " + column[0])).as(line).isEqualTo("1");
		}
	}

	@ParameterizedTest
	@CsvSource({ "visibility_settings,property_visibility_version,id = 1", "visibility_settings,override_roles_version,id = 1",
			"visibility_settings,person_metatype_version,id = 1", "visibility_settings,history_visibility_version,id = 1",
			"person_link_mapping,version,id = 1", "system_settings,password_policy_version,id = 1",
			"system_settings,second_factor_policy_version,id = 1", "metamodel_label_versions,version,locale = 'en'" })
	void aVersionBelowOneIsRejectedAndVersionOneIsAccepted(String table, String column, String row) throws Exception {
		migrate(postgres, null);
		execute("UPDATE " + table + " SET " + column + " = 1 WHERE " + row);
		assertThat(single("SELECT " + column + " FROM " + table + " WHERE " + row)).isEqualTo("1");
		assertThatExceptionOfType(SQLException.class)
			.isThrownBy(() -> execute("UPDATE " + table + " SET " + column + " = 0 WHERE " + row))
			.withMessageContaining(table + "_" + column + "_check");
		assertThat(single("SELECT " + column + " FROM " + table + " WHERE " + row)).isEqualTo("1");
	}

	@ParameterizedTest
	@CsvSource({ "plateaus", "entity_deltas", "catalogs", "tree_nodes", "tree_node_items", "auth_providers",
			"idp_group_mappings", "person_identities", "persons" })
	void theColumnVersionOfAResourceTableHasTheCheckAndTheDefaultOne(String table) throws Exception {
		migrate(postgres, null);
		assertThat(single("SELECT column_default || ' ' || is_nullable FROM information_schema.columns WHERE table_name = '"
				+ table + "' AND column_name = 'version' AND table_schema = 'public'")).isEqualTo("1 NO");
		assertThat(single("SELECT count(*) FROM pg_constraint WHERE conname = '" + table + "_version_check'")).isEqualTo("1");
	}

	@Test
	void theLabelVersionsHaveExactlyTheRowsDeEnFrIt() throws Exception {
		migrate(postgres, null);
		assertThat(rows("SELECT locale || ':' || version FROM metamodel_label_versions ORDER BY locale"))
			.containsExactly("de:1", "en:1", "fr:1", "it:1");
		assertThatExceptionOfType(SQLException.class)
			.isThrownBy(() -> execute("INSERT INTO metamodel_label_versions (locale) VALUES ('es')"))
			.withMessageContaining("metamodel_label_versions_locale_check");
	}

	@ParameterizedTest
	@CsvSource({ "plateaus", "entity_deltas" })
	void theApplicationRoleMayRaiseTheVersionOfTheTablesWithColumnGrants(String table) throws Exception {
		migrate(postgres, null);
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			// no row matches: the statement is checked for the privilege, not for rows
			assertThat(statement.executeUpdate("UPDATE " + table + " SET version = version + 1 WHERE false")).isZero();
		}
	}

	@Test
	void theApplicationRoleMayReadAndRaiseTheLabelVersionsButNotDeleteThem() throws Exception {
		migrate(postgres, null);
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE metamodel_label_versions SET version = version + 1 WHERE locale = 'it'"))
				.isOne();
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("DELETE FROM metamodel_label_versions"))
				.withMessageContaining("permission denied");
		}
	}

	private static List<String> rows(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			java.util.ArrayList<String> rows = new java.util.ArrayList<>();
			while (rs.next()) {
				rows.add(rs.getString(1));
			}
			return rows;
		}
	}

	private static void migrate(OeaDatabase database, String target) {
		var flyway = MigrationSet.CORE.flyway()
			.dataSource(database.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"));
		if (target != null) {
			flyway.target(target);
		}
		flyway.load().migrate();
	}

	private static void execute(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			statement.executeUpdate(sql);
		}
	}

	private static String single(String sql) throws SQLException {
		return rows(sql).get(0);
	}

}
