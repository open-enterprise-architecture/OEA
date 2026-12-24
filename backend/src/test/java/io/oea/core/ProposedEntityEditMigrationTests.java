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
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Migration db/migration/V77__proposed_entity_edit.sql (change us-177-edit-proposed-entity, design D3): the persons at name and
 * description of a delta stay {@code NULL} for the deltas of all types that exist before; the application role may replace name,
 * description and the persons at them, and may not change the metatype or the type of a delta.
 */
class ProposedEntityEditMigrationTests {

	private static OeaDatabase postgres;

	private static String person;

	private static String solution;

	private static String metatype;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshProvisioned();
		migrate("76");
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			person = single(statement, "INSERT INTO persons (name, email, status) VALUES ('Kurt', 'kurt@example.org', 'active') RETURNING id::text");
			metatype = single(statement, """
					INSERT INTO metatypes (config_id, name, is_connection)
					VALUES ('00000000-0000-0000-0000-000000000001', 'Application', false) RETURNING id::text""");
			solution = single(statement, "INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), 'S', "
					+ person + ", " + person + ") RETURNING id::text");
			String entity = single(statement, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + metatype
					+ "', 'CRM-Legacy', " + person + ") RETURNING id::text");
			String other = single(statement, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + metatype
					+ "', 'ERP-Core', " + person + ") RETURNING id::text");
			statement.execute("INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, description, created_by) "
					+ "VALUES (gen_random_uuid(), '" + solution + "', 'new', '" + metatype + "', 'Salesforce', 'CRM', " + person + ")");
			statement.execute("INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by) VALUES (gen_random_uuid(), '"
					+ solution + "', 'modified', " + entity + ", " + person + ")");
			statement.execute("INSERT INTO entity_deltas (id, solution_id, delta_type, entity_id, created_by) VALUES (gen_random_uuid(), '"
					+ solution + "', 'retiring', " + other + ", " + person + ")");
		}
		migrate(null);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void theColumnsOfTheDeltasThatExistBeforeStayNullForEveryType() throws SQLException {
		assertThat(rows("SELECT delta_type || ':' || (name_edited_by IS NULL) || ':' || (description_edited_by IS NULL) FROM entity_deltas "
				+ "ORDER BY delta_type")).containsExactly("modified:true:true", "new:true:true", "retiring:true:true");
	}

	@ParameterizedTest
	@ValueSource(strings = { "name = 'Renamed'", "description = 'Other'", "name_edited_by = {person}", "description_edited_by = {person}",
			"updated_at = now()", "updated_by = {person}", "version = version + 1" })
	void theApplicationRoleMayReplaceTheContentOfADelta(String assignment) throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE entity_deltas SET " + assignment.replace("{person}", person)
					+ " WHERE delta_type = 'new' AND solution_id = '" + solution + "'")).isOne();
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "metatype_id = '{metatype}'", "delta_type = 'modified'", "created_by = {person}", "solution_id = '{solution}'" })
	void theApplicationRoleMayNotChangeTheMetatypeTheTypeTheCreatorOrTheSolution(String assignment) throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("UPDATE entity_deltas SET "
						+ assignment.replace("{person}", person).replace("{metatype}", metatype).replace("{solution}", solution)
						+ " WHERE delta_type = 'new'"))
				.withMessageContaining("permission denied");
		}
	}

	private static void migrate(String target) {
		var flyway = MigrationSet.CORE.flyway()
			.dataSource(postgres.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"));
		if (target != null) {
			flyway.target(target);
		}
		flyway.load().migrate();
	}

	private static List<String> rows(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			List<String> rows = new ArrayList<>();
			while (rs.next()) {
				rows.add(rs.getString(1));
			}
			return rows;
		}
	}

	private static String single(Statement statement, String sql) throws SQLException {
		try (ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
