package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.config.migration.MigrationSet;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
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
 * Migration db/migration/V75__diagram_checkpoints.sql (change us-166-diagram-checkpoints): the checks of the checkpoints with
 * both sides of the name boundary, the unique name regardless of case, the cascade from the diagram, the restores, the close
 * reason {@code restore} and the position from which the log of a diagram is complete.
 */
class DiagramCheckpointsMigrationTests {

	private static OeaDatabase postgres;

	private static String person;

	private static String viewpoint;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		single(postgres, "INSERT INTO system_settings (id, instance_slug) VALUES (1, 'acme-corp') RETURNING id::text");
		person = single(postgres, "INSERT INTO persons (name, status) VALUES ('Kurt', 'active') RETURNING id::text");
		viewpoint = single(postgres, "INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), 'V', "
				+ "'bpmn2', " + person + ") RETURNING id::text");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private static String newDiagram(OeaDatabase database, String viewpointId, String personId) throws SQLException {
		return single(database, "INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES ('D " + UUID.randomUUID()
				+ "', '" + viewpointId + "', " + personId + ", " + personId + ") RETURNING id::text");
	}

	private static String checkpoint(String diagram, String name) {
		return "INSERT INTO diagram_checkpoints (id, diagram_id, name, operation_seq, created_by, created_at) VALUES ('"
				+ UUID.randomUUID() + "', '" + diagram + "', '" + name + "', 0, " + person + ", now())";
	}

	private static boolean accepted(String sql, String sqlState) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate(sql);
			return true;
		}
		catch (SQLException ex) {
			assertThat(ex.getSQLState()).as(ex.getMessage()).isEqualTo(sqlState);
			return false;
		}
	}

	/** the name has 1 to 200 characters */
	@ParameterizedTest
	@CsvSource({ "1,true", "200,true", "201,false" })
	void nameLengthBoundaries(int length, boolean valid) throws SQLException {
		String diagram = newDiagram(postgres, viewpoint, person);
		assertThat(accepted(checkpoint(diagram, "n".repeat(length)), "23514")).isEqualTo(valid);
	}

	@Test
	void emptyNameIsRejected() throws SQLException {
		String diagram = newDiagram(postgres, viewpoint, person);
		assertThat(accepted(checkpoint(diagram, ""), "23514")).isFalse();
	}

	@Test
	void nameIsUniqueIgnoringCaseWithinTheDiagramOnly() throws SQLException {
		String diagram = newDiagram(postgres, viewpoint, person);
		String other = newDiagram(postgres, viewpoint, person);
		assertThat(accepted(checkpoint(diagram, "Workshop result"), "23505")).isTrue();
		assertThat(accepted(checkpoint(diagram, "workshop RESULT"), "23505")).isFalse();
		assertThat(accepted(checkpoint(diagram, "Workshop result 2"), "23505")).isTrue();
		assertThat(accepted(checkpoint(other, "workshop RESULT"), "23505")).isTrue();
	}

	@Test
	void deletingTheDiagramRowCascades() throws SQLException {
		String diagram = newDiagram(postgres, viewpoint, person);
		assertThat(accepted(checkpoint(diagram, "A"), "23505")).isTrue();
		assertThat(accepted("INSERT INTO diagram_restores (id, diagram_id, person_id, restored_at, restored_seq, state_version_id, "
				+ "first_seq, last_seq, operation_count) VALUES (gen_random_uuid(), '" + diagram + "', " + person
				+ ", now(), 0, 1, 1, 1, 1)", "23514")).isTrue();
		assertThat(single(postgres, "SELECT count(*) FROM diagram_checkpoints WHERE diagram_id = '" + diagram + "'")).isEqualTo("1");
		single(postgres, "DELETE FROM diagrams WHERE id = '" + diagram + "' RETURNING id::text");
		assertThat(single(postgres, "SELECT count(*) FROM diagram_checkpoints WHERE diagram_id = '" + diagram + "'")).isEqualTo("0");
		assertThat(single(postgres, "SELECT count(*) FROM diagram_restores WHERE diagram_id = '" + diagram + "'")).isEqualTo("0");
	}

	/** a restore names exactly one state: a checkpoint or a version; its size is 0 to 20,000 operations */
	@ParameterizedTest
	@CsvSource({ "0,true", "20000,true", "20001,false", "-1,false" })
	void restoreSizeBoundaries(int count, boolean valid) throws SQLException {
		String diagram = newDiagram(postgres, viewpoint, person);
		assertThat(accepted("INSERT INTO diagram_restores (id, diagram_id, person_id, restored_at, restored_seq, state_version_id, "
				+ "first_seq, last_seq, operation_count) VALUES (gen_random_uuid(), '" + diagram + "', " + person
				+ ", now(), 0, 1, 1, 1, " + count + ")", "23514")).isEqualTo(valid);
	}

	@Test
	void aRestoreNamesExactlyOneState() throws SQLException {
		String diagram = newDiagram(postgres, viewpoint, person);
		String checkpoint = UUID.randomUUID().toString();
		assertThat(accepted("INSERT INTO diagram_checkpoints (id, diagram_id, name, operation_seq, created_by, created_at) VALUES ('"
				+ checkpoint + "', '" + diagram + "', 'C', 0, " + person + ", now())", "23514")).isTrue();
		String base = "INSERT INTO diagram_restores (id, diagram_id, person_id, restored_at, restored_seq, %s first_seq, last_seq, "
				+ "operation_count) VALUES (gen_random_uuid(), '" + diagram + "', " + person + ", now(), 0, %s 1, 1, 1)";
		assertThat(accepted(base.formatted("checkpoint_id,", "'" + checkpoint + "',"), "23514")).isTrue();
		assertThat(accepted(base.formatted("", ""), "23514")).as("none").isFalse();
		assertThat(accepted(base.formatted("checkpoint_id, state_version_id,", "'" + checkpoint + "', 5,"), "23514")).as("both")
			.isFalse();
	}

	@Test
	void theCloseReasonRestoreIsKnown() throws SQLException {
		String diagram = newDiagram(postgres, viewpoint, person);
		String insert = "INSERT INTO diagram_versions (diagram_id, person_id, object_type, opened_at, last_operation_at, closed_at, "
				+ "first_seq, last_seq, operation_count, idle_minutes, max_minutes, close_reason) VALUES ('" + diagram + "', "
				+ person + ", 'layout', now(), now(), now(), 1, 1, 1, 2, 15, '%s')";
		assertThat(accepted(insert.formatted("restore"), "23514")).isTrue();
		assertThat(accepted(insert.formatted("left"), "23514")).isTrue();
		assertThat(accepted(insert.formatted("other"), "23514")).isFalse();
	}

	@Test
	void anExistingDiagramGetsItsCurrentPositionAndANewOneZero() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("74")
				.load()
				.migrate();
			single(old, "INSERT INTO system_settings (id, instance_slug) VALUES (1, 'acme-corp') RETURNING id::text");
			String p = single(old, "INSERT INTO persons (name, status) VALUES ('Kurt', 'active') RETURNING id::text");
			String vp = single(old, "INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), 'V', "
					+ "'bpmn2', " + p + ") RETURNING id::text");
			String existing = newDiagram(old, vp, p);
			single(old, "UPDATE diagrams SET operation_seq = 42 WHERE id = '" + existing + "' RETURNING id::text");
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT reconstructable_from_seq FROM diagrams WHERE id = '" + existing + "'")).isEqualTo("42");
			String created = newDiagram(old, vp, p);
			assertThat(single(old, "SELECT reconstructable_from_seq FROM diagrams WHERE id = '" + created + "'")).isEqualTo("0");
		}
		finally {
			old.stop();
		}
	}

	private static String single(OeaDatabase database, String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(database); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
