package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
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
 * Schema of version columns (change api-2-if-match-shared-resources D2, ADR-052): the version
 * columns of the shared mutable resources start at 1, accept 1 and reject 0, can be
 * raised by the application role, and the table of the label versions has one row per locale.
 */
class VersionColumnsSchemaTests {

	/** Table, version column, key column of the row that exists in a new database. */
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
		postgres = OeaDatabases.freshMigrated();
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
	void everySingletonRowStartsAtVersionOne() throws Exception {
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
		assertThat(single("SELECT column_default || ' ' || is_nullable FROM information_schema.columns WHERE table_name = '"
				+ table + "' AND column_name = 'version' AND table_schema = 'public'")).isEqualTo("1 NO");
		assertThat(single("SELECT count(*) FROM pg_constraint WHERE conname = '" + table + "_version_check'")).isEqualTo("1");
	}

	@Test
	void theLabelVersionsHaveExactlyTheRowsDeEnFrIt() throws Exception {
		assertThat(rows("SELECT locale || ':' || version FROM metamodel_label_versions ORDER BY locale"))
			.containsExactly("de:1", "en:1", "fr:1", "it:1");
		assertThatExceptionOfType(SQLException.class)
			.isThrownBy(() -> execute("INSERT INTO metamodel_label_versions (locale) VALUES ('es')"))
			.withMessageContaining("metamodel_label_versions_locale_check");
	}

	@ParameterizedTest
	@CsvSource({ "plateaus", "entity_deltas" })
	void theApplicationRoleMayRaiseTheVersionOfTheTablesWithColumnGrants(String table) throws Exception {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			// no row matches: the statement is checked for the privilege, not for rows
			assertThat(statement.executeUpdate("UPDATE " + table + " SET version = version + 1 WHERE false")).isZero();
		}
	}

	@Test
	void theApplicationRoleMayReadAndRaiseTheLabelVersionsButNotDeleteThem() throws Exception {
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

	private static void execute(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			statement.executeUpdate(sql);
		}
	}

	private static String single(String sql) throws SQLException {
		return rows(sql).get(0);
	}

}
