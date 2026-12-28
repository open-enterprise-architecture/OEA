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
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Schema of entity lifecycle events (change us-172-message-log, design D4): the table is
 * append-only for the application role; kind and count are checked.
 */
class EntityLifecycleEventsSchemaTests {

	private static OeaDatabase postgres;

	private static String person;

	private static String metatype;

	private static String origin;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			person = single(statement, "INSERT INTO persons (name, email, status) VALUES ('Kurt', 'kurt@example.org', 'active') RETURNING id::text");
			metatype = single(statement, """
					INSERT INTO metatypes (config_id, name, is_connection)
					VALUES ('00000000-0000-0000-0000-000000000001', 'Application', false) RETURNING id::text""");
			origin = entity(statement, "Deleted");
		}
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void theApplicationRoleMayReadAndAppendButNotChangeOrRemove() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			app.setAutoCommit(false);
			assertThat(statement.executeUpdate("INSERT INTO entity_lifecycle_events (entity_id, kind, changed_by, changed_at, cascaded_count) "
					+ "VALUES (" + origin + ", 'undeleted', " + person + ", now(), 2)")).isOne();
			app.rollback();
			app.setAutoCommit(true);
			for (String sql : List.of("UPDATE entity_lifecycle_events SET cascaded_count = 5", "DELETE FROM entity_lifecycle_events",
					"TRUNCATE entity_lifecycle_events")) {
				assertThatExceptionOfType(SQLException.class).as(sql)
					.isThrownBy(() -> statement.executeUpdate(sql))
					.withMessageContaining("permission denied");
			}
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "'removed', 0", "'', 0", "'deleted', -1" })
	void aKindOutsideTheTwoAndANegativeCountAreRejected(String values) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("INSERT INTO entity_lifecycle_events (entity_id, kind, changed_by, changed_at, cascaded_count) "
						+ "VALUES (" + origin + ", " + values.split(",")[0] + ", " + person + ", now(), " + values.split(",")[1].trim() + ")"))
				.withMessageContaining("violates check constraint");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "'deleted', 0", "'undeleted', 0", "'deleted', 1" })
	void bothKindsAndACountFromZeroAreAccepted(String values) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			su.setAutoCommit(false);
			assertThat(statement.executeUpdate("INSERT INTO entity_lifecycle_events (entity_id, kind, changed_by, changed_at, cascaded_count) "
					+ "VALUES (" + origin + ", " + values.split(",")[0] + ", " + person + ", now(), " + values.split(",")[1].trim() + ")")).isOne();
			su.rollback();
		}
	}

	private static String entity(Statement statement, String name) throws SQLException {
		return single(statement, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + metatype + "', '" + name + "', " + person
				+ ") RETURNING id::text");
	}

	private static String single(Statement statement, String sql) throws SQLException {
		try (ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
