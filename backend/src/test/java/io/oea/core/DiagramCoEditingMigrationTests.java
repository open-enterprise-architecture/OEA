package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Migration db/migration/V73__diagram_co_editing.sql (change us-162-diagram-co-editing): the windows of the versions have
 * their limits, one author has one open version per object, and the runtime role neither changes nor deletes an operation.
 */
class DiagramCoEditingMigrationTests {

	private static OeaDatabase postgres;

	private static String diagram;

	private static String person;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		single("INSERT INTO system_settings (id, instance_slug) VALUES (1, 'acme-corp') RETURNING id::text");
		person = single("INSERT INTO persons (name, status) VALUES ('Co-editor', 'active') RETURNING id::text");
		String viewpoint = single("INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), 'V', 'bpmn2', "
				+ person + ") RETURNING id::text");
		diagram = single("INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES ('D', '" + viewpoint + "', " + person
				+ ", " + person + ") RETURNING id::text");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void theDefaultsAreTwoAndFifteenMinutesAndTheCounterStartsAtZero() throws SQLException {
		assertThat(single("SELECT collaboration_version_idle_minutes || ',' || collaboration_version_max_minutes || ',' "
				+ "|| collaboration_versions_version FROM system_settings")).isEqualTo("2,15,1");
		assertThat(single("SELECT operation_seq::text FROM diagrams WHERE id = '" + diagram + "'")).isEqualTo("0");
	}

	/** idle 1 to 60 and max 5 to 240 are accepted; 0, 61, 4 and 241 are not, and max below idle is not */
	@ParameterizedTest
	@CsvSource({ "1, 15, true", "60, 60, true", "0, 15, false", "61, 240, false", "2, 5, true", "2, 4, false", "2, 240, true",
			"2, 241, false", "10, 5, false" })
	void theWindowsHaveTheirLimits(int idle, int max, boolean accepted) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			String update = "UPDATE system_settings SET collaboration_version_idle_minutes = " + idle
					+ ", collaboration_version_max_minutes = " + max;
			if (accepted) {
				assertThat(statement.executeUpdate(update)).isOne();
			}
			else {
				assertThatThrownBy(() -> statement.executeUpdate(update)).isInstanceOf(SQLException.class)
					.hasMessageContaining("system_settings_collab");
			}
			statement.executeUpdate("UPDATE system_settings SET collaboration_version_idle_minutes = 2, collaboration_version_max_minutes = 15");
		}
	}

	@Test
	void anAuthorHasOneOpenVersionPerObject() throws SQLException {
		String insert = "INSERT INTO diagram_versions (diagram_id, person_id, object_type, opened_at, last_operation_at, first_seq, "
				+ "last_seq, operation_count, idle_minutes, max_minutes) VALUES ('" + diagram + "', " + person
				+ ", 'layout', now(), now(), 1, 1, 1, 2, 15)";
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			assertThat(statement.executeUpdate(insert)).isOne();
			assertThatThrownBy(() -> statement.executeUpdate(insert)).isInstanceOf(SQLException.class)
				.hasMessageContaining("diagram_versions_open");
			statement.executeUpdate("UPDATE diagram_versions SET closed_at = now(), close_reason = 'idle'");
			assertThat(statement.executeUpdate(insert)).isOne();
		}
	}

	@Test
	void theRuntimeRoleAppendsOperationsButNeverChangesOrDeletesThem() throws SQLException {
		String version = single("INSERT INTO diagram_versions (diagram_id, person_id, object_type, opened_at, last_operation_at, "
				+ "first_seq, last_seq, operation_count, idle_minutes, max_minutes, closed_at, close_reason) VALUES ('" + diagram + "', "
				+ person + ", 'layout', now(), now(), 1, 1, 1, 2, 15, now(), 'left') RETURNING id::text");
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("INSERT INTO diagram_operations (diagram_id, server_seq, kind, target_type, target_id, "
					+ "person_id, applied_at, version_id) VALUES ('" + diagram + "', 1, 'shape.add', 'shape', 'x', " + person + ", now(), " + version + ")")).isOne();
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE diagram_operations SET kind = 'shape.remove'"))
				.isInstanceOf(SQLException.class)
				.hasMessageContaining("permission denied");
			assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM diagram_operations")).isInstanceOf(SQLException.class)
				.hasMessageContaining("permission denied");
		}
	}

	private static String single(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
