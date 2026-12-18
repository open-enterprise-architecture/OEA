package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * Migration db/migration/V74__diagram_notes_and_threads.sql (change us-165-diagram-notes-and-threads): the checks of the notes,
 * threads and comments with both sides of each boundary, the cascades of the links and threads, the target type {@code note} of
 * the operation log and the notification kinds.
 */
class DiagramNotesAndThreadsMigrationTests {

	private static OeaDatabase postgres;

	private static String diagram;

	private static String person;

	private static String entity;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		single("INSERT INTO system_settings (id, instance_slug) VALUES (1, 'acme-corp') RETURNING id::text");
		person = single("INSERT INTO persons (name, status) VALUES ('Note author', 'active') RETURNING id::text");
		String viewpoint = single("INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), 'V', 'bpmn2', "
				+ person + ") RETURNING id::text");
		diagram = newDiagram(viewpoint);
		String metatype = single("INSERT INTO metatypes (config_id, name, abbreviation) VALUES "
				+ "('00000000-0000-0000-0000-000000000001'::uuid, 'Component', 'AC') RETURNING id::text");
		entity = single("INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + metatype + "', 'Billing', " + person
				+ ") RETURNING id::text");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private static String newDiagram(String viewpoint) throws SQLException {
		return single("INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES ('D " + UUID.randomUUID() + "', '"
				+ viewpoint + "', " + person + ", " + person + ") RETURNING id::text");
	}

	private static String insertNote(String diagramId, String text, String color, String x, String width, String z) {
		return "INSERT INTO diagram_notes (id, diagram_id, text, color, x_pt, y_pt, width_pt, height_pt, z_order, created_by, "
				+ "created_at, updated_by, updated_at) VALUES ('" + UUID.randomUUID() + "', '" + diagramId + "', " + text + ", '"
				+ color + "', " + x + ", 0, " + width + ", 40, " + z + ", " + person + ", now(), " + person + ", now())";
	}

	private static String shape() throws SQLException {
		return single("INSERT INTO diagram_shapes (id, diagram_id, entity_id, x_pt, y_pt, width_pt, height_pt, z_order) VALUES "
				+ "(gen_random_uuid(), '" + diagram + "', " + entity + ", 0, 0, 100, 40, 0) RETURNING id::text");
	}

	private static boolean accepted(String sql) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate(sql);
			return true;
		}
		catch (SQLException ex) {
			assertThat(ex.getSQLState()).as(ex.getMessage()).isEqualTo("23514");
			return false;
		}
	}

	/** the text has 1 to 4000 characters (code points) */
	@ParameterizedTest(name = "{0} code points -> accepted {1}")
	@CsvSource({ "1, true", "4000, true", "0, false", "4001, false" })
	void aNoteTextHasOneToFourThousandCharacters(int length, boolean accepted) throws SQLException {
		assertThat(accepted(insertNote(diagram, "repeat('a', " + length + ")", "yellow", "0", "100", "0"))).isEqualTo(accepted);
	}

	@Test
	void fourThousandEmojiAreFourThousandCharacters() throws SQLException {
		assertThat(accepted(insertNote(diagram, "repeat(chr(128512), 4000)", "yellow", "0", "100", "0"))).isTrue();
		assertThat(accepted(insertNote(diagram, "repeat(chr(128512), 4001)", "yellow", "0", "100", "0"))).isFalse();
	}

	@ParameterizedTest(name = "colour {0} -> accepted {1}")
	@CsvSource({ "yellow, true", "blue, true", "green, true", "pink, true", "grey, true", "orange, false", "Grey, false" })
	void aNoteHasOneOfFiveColours(String color, boolean accepted) throws SQLException {
		assertThat(accepted(insertNote(diagram, "'text'", color, "0", "100", "0"))).isEqualTo(accepted);
	}

	/** the drawing order is 0 to 100,000, position and size are those of the shapes */
	@ParameterizedTest(name = "x {0}, width {1}, z {2} -> accepted {3}")
	@CsvSource({ "0, 100, 100000, true", "0, 100, 100001, false", "0, 100, 0, true", "0, 100, -1, false",
			"100000, 100, 0, true", "100000.01, 100, 0, false", "-100000, 100, 0, true", "-100000.01, 100, 0, false",
			"0, 1, 0, true", "0, 0.99, 0, false", "0, 10000, 0, true", "0, 10000.01, 0, false" })
	void thePositionSizeAndDrawingOrderHaveTheirLimits(String x, String width, String z, boolean accepted) throws SQLException {
		assertThat(accepted(insertNote(diagram, "'text'", "yellow", x, width, z))).isEqualTo(accepted);
	}

	@Test
	void deletingAShapeRemovesItsNoteLinksAndUpdatingItKeepsThem() throws SQLException {
		String note = single(insertNote(diagram, "'linked'", "blue", "0", "100", "0") + " RETURNING id::text");
		String shape = shape();
		single("INSERT INTO diagram_note_links (note_id, shape_id) VALUES ('" + note + "', '" + shape + "') RETURNING note_id::text");
		accepted("UPDATE diagram_shapes SET x_pt = 50 WHERE id = '" + shape + "'");
		assertThat(single("SELECT count(*) FROM diagram_note_links WHERE note_id = '" + note + "'")).isEqualTo("1");
		accepted("DELETE FROM diagram_shapes WHERE id = '" + shape + "'");
		assertThat(single("SELECT count(*) FROM diagram_note_links WHERE note_id = '" + note + "'")).isEqualTo("0");
		assertThat(single("SELECT count(*) FROM diagram_notes WHERE id = '" + note + "'")).isEqualTo("1");
	}

	@Test
	void deletingADiagramRemovesItsNotesAndThreads() throws SQLException {
		String viewpoint = single("SELECT viewpoint_id::text FROM diagrams WHERE id = '" + diagram + "'");
		String other = newDiagram(viewpoint);
		String note = single(insertNote(other, "'note'", "pink", "0", "100", "0") + " RETURNING id::text");
		String thread = single("INSERT INTO comment_threads (id, diagram_id, anchor_kind, x_pt, y_pt, created_by, created_at, updated_at) "
				+ "VALUES (gen_random_uuid(), '" + other + "', 'position', 1, 2, " + person + ", now(), now()) RETURNING id::text");
		String comment = single("INSERT INTO thread_comments (id, thread_id, author_id, text, created_at) VALUES (gen_random_uuid(), '"
				+ thread + "', " + person + ", 'hello', now()) RETURNING id::text");
		single("INSERT INTO thread_comment_mentions (comment_id, person_id) VALUES ('" + comment + "', " + person
				+ ") RETURNING person_id::text");
		accepted("DELETE FROM diagrams WHERE id = '" + other + "'");
		assertThat(single("SELECT count(*) FROM diagram_notes WHERE id = '" + note + "'")).isEqualTo("0");
		assertThat(single("SELECT count(*) FROM comment_threads WHERE id = '" + thread + "'")).isEqualTo("0");
		assertThat(single("SELECT count(*) FROM thread_comments WHERE id = '" + comment + "'")).isEqualTo("0");
		assertThat(single("SELECT count(*) FROM thread_comment_mentions WHERE comment_id = '" + comment + "'")).isEqualTo("0");
	}

	private static String thread(String kind, String target, String status, String resolved) throws SQLException {
		return "INSERT INTO comment_threads (id, diagram_id, anchor_kind, anchor_target, x_pt, y_pt, status, resolved_by, resolved_at, "
				+ "created_by, created_at, updated_at) VALUES (gen_random_uuid(), '" + diagram + "', '" + kind + "', " + target
				+ ", 1, 1, '" + status + "', " + resolved + ", " + person + ", now(), now())";
	}

	@Test
	void aThreadAnchorTargetIsSetExactlyForAShapeOrAnEdge() throws SQLException {
		assertThat(accepted(thread("position", "NULL", "open", "NULL, NULL"))).isTrue();
		assertThat(accepted(thread("position", "gen_random_uuid()", "open", "NULL, NULL"))).isFalse();
		assertThat(accepted(thread("shape", "gen_random_uuid()", "open", "NULL, NULL"))).isTrue();
		assertThat(accepted(thread("edge", "NULL", "open", "NULL, NULL"))).isFalse();
		assertThat(accepted(thread("circle", "NULL", "open", "NULL, NULL"))).isFalse();
	}

	@Test
	void aThreadIsResolvedWithItsResolverAndTimeExactly() throws SQLException {
		assertThat(accepted(thread("position", "NULL", "resolved", person + ", now()"))).isTrue();
		assertThat(accepted(thread("position", "NULL", "resolved", "NULL, NULL"))).isFalse();
		assertThat(accepted(thread("position", "NULL", "open", person + ", now()"))).isFalse();
		assertThat(accepted(thread("position", "NULL", "closed", "NULL, NULL"))).isFalse();
	}

	@ParameterizedTest(name = "text of {0} code points, deleted {1} -> accepted {2}")
	@CsvSource({ "1, false, true", "4000, false, true", "4001, false, false", "0, false, false", "0, true, true", "5, true, false" })
	void aCommentHasTextUnlessItIsDeleted(int length, boolean deleted, boolean accepted) throws SQLException {
		String thread = single(thread("position", "NULL", "open", "NULL, NULL") + " RETURNING id::text");
		String text = (length == 0 && deleted) ? "NULL" : "repeat('a', " + length + ")";
		assertThat(accepted("INSERT INTO thread_comments (id, thread_id, author_id, text, created_at, deleted_at) VALUES "
				+ "(gen_random_uuid(), '" + thread + "', " + person + ", " + text + ", now(), " + (deleted ? "now()" : "NULL") + ")"))
			.isEqualTo(accepted);
	}

	@Test
	void anOperationOfTheTargetTypeNoteIsLogged() throws SQLException {
		String version = single("INSERT INTO diagram_versions (diagram_id, person_id, object_type, opened_at, last_operation_at, "
				+ "first_seq, last_seq, operation_count, idle_minutes, max_minutes, closed_at, close_reason) VALUES ('" + diagram + "', "
				+ person + ", 'layout', now(), now(), 1, 1, 1, 2, 15, now(), 'left') RETURNING id::text");
		String insert = "INSERT INTO diagram_operations (diagram_id, server_seq, kind, target_type, target_id, person_id, applied_at, "
				+ "version_id) VALUES ('" + diagram + "', %d, 'note.add', '%s', 'x', " + person + ", now(), " + version + ")";
		assertThat(accepted(insert.formatted(1, "note"))).isTrue();
		assertThat(accepted(insert.formatted(2, "comment"))).isFalse();
	}

	@ParameterizedTest(name = "kind {0} -> accepted {1}")
	@CsvSource({ "comment-mentioned, true", "comment-replied, true", "thread-resolved, true", "thread-reopened, true",
			"privileged-change, true", "comment-deleted, false" })
	void aNotificationHasOneOfTheKinds(String kind, boolean accepted) throws SQLException {
		assertThat(accepted("INSERT INTO notifications (person_id, kind) VALUES (" + person + ", '" + kind + "')")).isEqualTo(accepted);
	}

	@Test
	void theRuntimeRoleChangesNotesAndThreadsButNeverDeletesAThread() throws SQLException {
		String note = single(insertNote(diagram, "'note'", "green", "0", "100", "0") + " RETURNING id::text");
		String thread = single(thread("position", "NULL", "open", "NULL, NULL") + " RETURNING id::text");
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE diagram_notes SET color = 'blue' WHERE id = '" + note + "'")).isOne();
			assertThat(statement.executeUpdate("UPDATE comment_threads SET status = 'open' WHERE id = '" + thread + "'")).isOne();
			assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM comment_threads WHERE id = '" + thread + "'"))
				.isInstanceOf(SQLException.class)
				.hasMessageContaining("permission denied");
			assertThat(statement.executeUpdate("DELETE FROM diagram_notes WHERE id = '" + note + "'")).isOne();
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
