package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.Connection;
import java.sql.PreparedStatement;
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
 * Migration db/migration/V55__document_collections.sql (change us-070-document-collections D1, D3): the three
 * tables with their limits, the deferred position, the cascades, the grants of the runtime role and the wider
 * checks of {@code i18n_entries}.
 */
class DocumentCollectionsMigrationTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	private static OeaDatabase postgres;

	@BeforeAll
	static void start() {
		postgres = OeaDatabases.freshMigrated();
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@ParameterizedTest
	@CsvSource({ "title, 200, true", "title, 201, false", "name, 200, true", "name, 201, false", "prompt, 2000, true",
			"prompt, 2001, false", "description, 2000, true", "description, 2001, false", "title, 0, false",
			"label, 200, true", "label, 201, false" })
	void aLabelValueIsLimitedByItsField(String field, int length, boolean accepted) throws SQLException {
		String entityType = ("title".equals(field) || "prompt".equals(field)) ? "document_chapter" : "document_collection";
		if ("label".equals(field)) {
			entityType = "metatype";
		}
		String sql = "INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope) VALUES ('"
				+ entityType + "', gen_random_uuid(), 'de', '" + field + "', repeat('x', " + length + "), 'organization')";
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			if (accepted) {
				assertThat(statement.executeUpdate(sql)).isOne();
			}
			else {
				assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(sql))
					.withMessageContaining("i18n_entries");
			}
		}
	}

	@Test
	void anUnknownEntityTypeOrFieldIsRejected() throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate("""
					INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
					VALUES ('document_section', gen_random_uuid(), 'de', 'title', 'x', 'organization')"""))
				.withMessageContaining("i18n_entries_entity_type_check");
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate("""
					INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
					VALUES ('document_chapter', gen_random_uuid(), 'de', 'body', 'x', 'organization')"""))
				.withMessageContaining("i18n_entries_field_check");
		}
	}

	@ParameterizedTest
	@CsvSource({ "1, true", "200, true", "0, false", "201, false" })
	void aCollectionNameHas1To200Characters(int length, boolean accepted) throws SQLException {
		String sql = "INSERT INTO document_collections (name, base_locale) VALUES (repeat('n', " + length + "), 'en')";
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			if (accepted) {
				assertThat(statement.executeUpdate(sql)).isOne();
				statement.executeUpdate("DELETE FROM document_collections WHERE length(name) = " + length);
			}
			else {
				assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(sql))
					.withMessageContaining("document_collections_name");
			}
		}
	}

	@Test
	void theNameIsUniqueIgnoringCaseAndTheLocaleIsKnown() throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO document_collections (name, base_locale) VALUES ('Unique name', 'en')");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement
					.executeUpdate("INSERT INTO document_collections (name, base_locale) VALUES ('UNIQUE NAME', 'de')"))
				.withMessageContaining("document_collections_name_unique");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement
					.executeUpdate("INSERT INTO document_collections (name, base_locale) VALUES ('Other', 'xx')"))
				.withMessageContaining("document_collections_base_locale");
			statement.executeUpdate("DELETE FROM document_collections");
		}
	}

	@Test
	void aTemplateCanBeReorderedInOneTransactionButNotDuplicated() throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			String collection = single("INSERT INTO document_collections (name, base_locale) VALUES ('Reorder', 'en') RETURNING id::text");
			statement.executeUpdate("INSERT INTO document_chapter_templates (collection_id, chapter_id, title, position) VALUES ('"
					+ collection + "', 'first', 'First', 0), ('" + collection + "', 'second', 'Second', 1)");
			owner.setAutoCommit(false);
			// swapping the positions passes at commit, because the constraint is deferred
			statement.executeUpdate("UPDATE document_chapter_templates SET position = 1 WHERE chapter_id = 'first' "
					+ "AND collection_id = '" + collection + "'");
			statement.executeUpdate("UPDATE document_chapter_templates SET position = 0 WHERE chapter_id = 'second' "
					+ "AND collection_id = '" + collection + "'");
			owner.commit();
			assertThat(single("SELECT chapter_id FROM document_chapter_templates WHERE position = 0 AND collection_id = '"
					+ collection + "'")).isEqualTo("second");
			// a duplicate position is rejected at commit
			statement.executeUpdate("UPDATE document_chapter_templates SET position = 0 WHERE chapter_id = 'first' "
					+ "AND collection_id = '" + collection + "'");
			assertThatExceptionOfType(SQLException.class).isThrownBy(owner::commit)
				.withMessageContaining("document_chapter_templates_position_unique");
			owner.rollback();
			owner.setAutoCommit(true);
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"INSERT INTO document_chapter_templates (collection_id, chapter_id, title, position) VALUES ('"
							+ collection + "', 'first', 'Again', 5)"))
				.withMessageContaining("document_chapter_templates_chapter");
			statement.executeUpdate("DELETE FROM document_collections WHERE id = '" + collection + "'");
		}
	}

	@ParameterizedTest
	@CsvSource({ "a, true", "a-b-1, true", "A, false", "a_b, false", "-a, false", "a-, false", "a--b, false",
			"'', false" })
	void aChapterIdIsKebabCase(String chapterId, boolean accepted) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres)) {
			String collection = single("INSERT INTO document_collections (name, base_locale) VALUES ('Ids " + UUID.randomUUID()
					+ "', 'en') RETURNING id::text");
			try (PreparedStatement statement = owner.prepareStatement("""
					INSERT INTO document_chapter_templates (collection_id, chapter_id, title, position)
					VALUES (?::uuid, ?, 'Title', 0)""")) {
				statement.setString(1, collection);
				statement.setString(2, chapterId);
				if (accepted) {
					assertThat(statement.executeUpdate()).isOne();
				}
				else {
					assertThatExceptionOfType(SQLException.class).isThrownBy(statement::executeUpdate)
						.withMessageContaining("document_chapter_templates_chapter_id");
				}
			}
		}
	}

	@ParameterizedTest
	@CsvSource({ "60, true", "61, false" })
	void aChapterIdHasAtMost60Characters(int length, boolean accepted) throws SQLException {
		String collection = single("INSERT INTO document_collections (name, base_locale) VALUES ('Length " + UUID.randomUUID()
				+ "', 'en') RETURNING id::text");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			String sql = "INSERT INTO document_chapter_templates (collection_id, chapter_id, title, position) VALUES ('"
					+ collection + "', repeat('c', " + length + "), 'Title', 0)";
			if (accepted) {
				assertThat(statement.executeUpdate(sql)).isOne();
			}
			else {
				assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(sql))
					.withMessageContaining("document_chapter_templates_chapter_id");
			}
		}
	}

	@Test
	void deletingACollectionOrAMetatypeRemovesTheAssignmentAndTheTemplates() throws SQLException {
		String type = single("INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Doc type "
				+ UUID.randomUUID() + "') RETURNING id::text");
		String collection = single("INSERT INTO document_collections (name, base_locale) VALUES ('Cascade', 'en') RETURNING id::text");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO document_collection_metatypes VALUES ('" + collection + "', '" + type + "')");
			statement.executeUpdate("INSERT INTO document_chapter_templates (collection_id, chapter_id, title, position) VALUES ('"
					+ collection + "', 'chapter', 'Chapter', 0)");
			// a deleted metatype removes its assignment only
			statement.executeUpdate("DELETE FROM metatypes WHERE id = '" + type + "'");
			assertThat(single("SELECT count(*) FROM document_collection_metatypes WHERE collection_id = '" + collection + "'"))
				.isEqualTo("0");
			assertThat(single("SELECT count(*) FROM document_collections WHERE id = '" + collection + "'")).isEqualTo("1");
			statement.executeUpdate("DELETE FROM document_collections WHERE id = '" + collection + "'");
			assertThat(single("SELECT count(*) FROM document_chapter_templates WHERE collection_id = '" + collection + "'"))
				.isEqualTo("0");
		}
	}

	@Test
	void theRuntimeRoleReadsAndWritesAndNoOneElseDoes() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			statement.executeUpdate("INSERT INTO document_collections (name, base_locale) VALUES ('Runtime', 'en')");
			statement.executeUpdate("UPDATE document_collections SET description = 'changed' WHERE name = 'Runtime'");
			assertThat(statement.executeUpdate("DELETE FROM document_collections WHERE name = 'Runtime'")).isOne();
			for (String table : new String[] { "document_collection_metatypes", "document_chapter_templates" }) {
				try (ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + table)) {
					assertThat(rs.next()).isTrue();
				}
			}
		}
		assertThat(single("""
				SELECT count(*) FROM information_schema.role_table_grants
				WHERE table_name LIKE 'document_%' AND grantee = 'PUBLIC'""")).isEqualTo("0");
	}

	private static String single(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
