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
 * Migration db/migration/V78__entity_lifecycle_events.sql (change us-172-message-log, design D4): the entities deleted
 * before get one row each for the deletion on their own, counting what the cascade took along; the table is append-only
 * for the application role; kind and count are checked.
 */
class EntityLifecycleEventsMigrationTests {

	private static OeaDatabase postgres;

	private static String person;

	private static String metatype;

	private static String origin;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshProvisioned();
		migrate("77");
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			person = single(statement, "INSERT INTO persons (name, email, status) VALUES ('Kurt', 'kurt@example.org', 'active') RETURNING id::text");
			metatype = single(statement, """
					INSERT INTO metatypes (config_id, name, is_connection)
					VALUES ('00000000-0000-0000-0000-000000000001', 'Application', false) RETURNING id::text""");
			origin = entity(statement, "Deleted with two");
			String childA = entity(statement, "Child A");
			String childB = entity(statement, "Child B");
			String alone = entity(statement, "Deleted alone");
			entity(statement, "Active");
			String sameOrigin = entity(statement, "Deleted earlier with the origin");
			statement.execute("UPDATE entities SET deleted_at = '2026-12-01 10:00:00Z', deleted_by = " + person + " WHERE id = " + origin);
			statement.execute("UPDATE entities SET deleted_at = '2026-12-01 10:00:00Z', deleted_by = " + person + ", deleted_with_entity_id = "
					+ origin + " WHERE id IN (" + childA + ", " + childB + ")");
			// taken along by an earlier deletion of the same origin at another time: not part of this cascade
			statement.execute("UPDATE entities SET deleted_at = '2026-11-01T10:00:00Z', deleted_by = " + person + ", deleted_with_entity_id = "
					+ origin + " WHERE id = " + sameOrigin);
			statement.execute("UPDATE entities SET deleted_at = '2026-12-02 10:00:00Z', deleted_by = " + person + " WHERE id = " + alone);
		}
		migrate(null);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void everyEntityDeletedOnItsOwnGetsOneRowWithTheCountOfItsCascade() throws SQLException {
		assertThat(rows("SELECT e.name || ':' || l.kind || ':' || l.cascaded_count || ':' || to_char(l.changed_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI') || ':' || l.changed_by "
				+ "FROM entity_lifecycle_events l JOIN entities e ON e.id = l.entity_id ORDER BY l.changed_at"))
			.containsExactly("Deleted with two:deleted:2:2026-12-01 10:00:" + person,
					"Deleted alone:deleted:0:2026-12-02 10:00:" + person);
	}

	@Test
	void anEntityTakenAlongAndAnActiveOneGetNoRow() throws SQLException {
		assertThat(rows("SELECT e.name FROM entity_lifecycle_events l JOIN entities e ON e.id = l.entity_id"))
			.doesNotContain("Child A", "Child B", "Active", "Deleted earlier with the origin");
		assertThat(rows("SELECT count(*)::text FROM entity_lifecycle_events WHERE kind = 'undeleted'")).containsExactly("0");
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
