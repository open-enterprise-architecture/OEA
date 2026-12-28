package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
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
 * Schema of document co editing (change us-178-document-co-editing D4 and D6): the states
 * with exactly one chapter, one state per chapter, a message stored once, the cascades, one open version per person
 * and chapter, and the limit of the saved text.
 */
class DocumentCoEditingSchemaTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	private static OeaDatabase postgres;

	private static String person;

	private static String chapter;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		person = single("INSERT INTO persons (name, email) VALUES ('Docs', 'co-docs@example.org') RETURNING id");
		String type = single("INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Co type') RETURNING id");
		String entity = single("INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + type + "', 'CRM', " + person
				+ ") RETURNING id");
		String collection = single("INSERT INTO document_collections (name, base_locale) VALUES ('Co " + UUID.randomUUID()
				+ "', 'en') RETURNING id");
		String document = single("INSERT INTO entity_documents (entity_id, collection_id, created_by) VALUES (" + entity + ", '"
				+ collection + "', " + person + ") RETURNING id");
		chapter = single("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('" + document
				+ "', 'T', 0, " + person + ") RETURNING id");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void aStateBelongsToExactlyOneChapter() throws SQLException {
		execute("INSERT INTO documentation_text_states (id, epoch, saved_version, saved_content) VALUES (gen_random_uuid(),"
				+ " gen_random_uuid(), 1, '')", false, "documentation_text_states_one_chapter");
		execute("INSERT INTO documentation_text_states (id, entity_chapter_id, epoch, saved_version, saved_content) VALUES"
				+ " (gen_random_uuid(), '" + chapter + "', gen_random_uuid(), 1, '')", true, null);
		execute("INSERT INTO documentation_text_states (id, entity_chapter_id, epoch, saved_version, saved_content) VALUES"
				+ " (gen_random_uuid(), '" + chapter + "', gen_random_uuid(), 1, '')", false,
				"documentation_text_states_entity");
		execute("DELETE FROM documentation_text_states", true, null);
	}

	@Test
	void aMessageIsStoredOnceAndTheUpdatesGoWithTheirState() throws SQLException {
		String state = single("INSERT INTO documentation_text_states (id, entity_chapter_id, epoch, saved_version, saved_content)"
				+ " VALUES (gen_random_uuid(), '" + chapter + "', gen_random_uuid(), 1, '') RETURNING id");
		execute("INSERT INTO documentation_text_updates (state_id, seq, client, counter, data) VALUES ('" + state
				+ "', 1, 5, 1, '\\x01')", true, null);
		execute("INSERT INTO documentation_text_updates (state_id, seq, client, counter, data) VALUES ('" + state
				+ "', 2, 5, 1, '\\x01')", false, "documentation_text_updates_message");
		execute("INSERT INTO documentation_text_updates (state_id, seq, client, counter, data) VALUES ('" + state
				+ "', 0, 5, 2, '\\x01')", false, "documentation_text_updates_seq");
		execute("DELETE FROM documentation_text_states WHERE id = '" + state + "'", true, null);
		assertThat(single("SELECT count(*) FROM documentation_text_updates WHERE state_id = '" + state + "'")).isEqualTo("0");
	}

	@ParameterizedTest
	@CsvSource({ "100000, true", "100001, false" })
	void theSavedTextOfAStateHasAtMost100000Characters(int length, boolean accepted) throws SQLException {
		execute("INSERT INTO documentation_text_states (id, entity_chapter_id, epoch, saved_version, saved_content) VALUES"
				+ " (gen_random_uuid(), '" + chapter + "', gen_random_uuid(), 1, repeat('x', " + length + "))", accepted,
				"documentation_text_states_saved_content");
		execute("DELETE FROM documentation_text_states", true, null);
	}

	@Test
	void aPersonHasOneOpenVersionPerChapter() throws SQLException {
		execute("INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by, opened_at, closed_at)"
				+ " VALUES ('" + chapter + "', 1, 'T', '', " + person + ", now(), NULL)", true, null);
		execute("INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by, opened_at, closed_at)"
				+ " VALUES ('" + chapter + "', 2, 'T', '', " + person + ", now(), NULL)", false,
				"entity_document_chapter_versions_open");
		// a closed version does not count
		execute("UPDATE entity_document_chapter_versions SET closed_at = now(), close_reason = 'idle'", true, null);
		execute("INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by, opened_at, closed_at)"
				+ " VALUES ('" + chapter + "', 2, 'T', '', " + person + ", now(), NULL)", true, null);
		execute("UPDATE entity_document_chapter_versions SET close_reason = 'nonsense', closed_at = now() WHERE version = 2",
				false, "entity_document_chapter_versions_reason");
		execute("UPDATE entity_document_chapter_versions SET close_reason = 'write' WHERE version = 2", false,
				"entity_document_chapter_versions_closed");
		execute("DELETE FROM entity_document_chapter_versions", true, null);
	}

	private static String single(OeaDatabase database, String sql) throws SQLException {
		try (Connection connection = OeaDatabases.asSuperuser(database); Statement statement = connection.createStatement();
				ResultSet rows = statement.executeQuery(sql)) {
			rows.next();
			return rows.getString(1);
		}
	}

	private static void execute(String sql, boolean accepted, String constraint) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			if (accepted) {
				statement.executeUpdate(sql);
			}
			else {
				assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(sql))
					.withMessageContaining(constraint);
			}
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
