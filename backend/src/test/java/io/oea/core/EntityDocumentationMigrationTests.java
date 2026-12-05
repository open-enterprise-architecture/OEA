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
 * Migration db/migration/V56__entity_documentation.sql (change us-071-entity-documentation D1): the three
 * tables with their limits, the unique alias and template, the deferred position, the composite parent key,
 * the cascades and the grants of the runtime role.
 */
class EntityDocumentationMigrationTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	private static OeaDatabase postgres;

	private static String person;

	private static String entity;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		person = single("INSERT INTO persons (name, email) VALUES ('Docs', 'docs@example.org') RETURNING id");
		String type = single("INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG
				+ "', 'Documented type') RETURNING id");
		entity = single("INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + type + "', 'CRM', " + person
				+ ") RETURNING id");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@ParameterizedTest
	@CsvSource({ "1, true", "200, true", "0, false", "201, false" })
	void aChapterTitleHas1To200Characters(int length, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ document + "', repeat('t', " + length + "), 0, " + person + ")", accepted,
				"entity_document_chapters_title");
	}

	@ParameterizedTest
	@CsvSource({ "1, true", "60, true", "61, false" })
	void anAliasHas1To60Characters(int length, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO entity_document_chapters (document_id, title, alias, position, updated_by) VALUES ('"
				+ document + "', 'T', repeat('a', " + length + "), 0, " + person + ")", accepted,
				"entity_document_chapters_alias");
	}

	@ParameterizedTest
	@CsvSource({ "a, true", "a-b-1, true", "A, false", "a_b, false", "-a, false", "a-, false", "a--b, false",
			"'', false" })
	void anAliasIsKebabCase(String alias, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO entity_document_chapters (document_id, title, alias, position, updated_by) VALUES ('"
				+ document + "', 'T', '" + alias + "', 0, " + person + ")", accepted, "entity_document_chapters_alias");
	}

	@Test
	void aChapterWithoutAnAliasIsAccepted() throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ document + "', 'T', 0, " + person + ")", true, null);
	}

	@ParameterizedTest
	@CsvSource({ "0, true", "100000, true", "100001, false" })
	void theContentHasAtMost100000Characters(int length, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO entity_document_chapters (document_id, title, content, position, updated_by) VALUES ('"
				+ document + "', 'T', repeat('c', " + length + "), 0, " + person + ")", accepted,
				"entity_document_chapters_content");
	}

	@ParameterizedTest
	@CsvSource({ "0, true", "499, true", "-1, false", "500, false" })
	void thePositionIsFrom0To499(int position, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ document + "', 'T', " + position + ", " + person + ")", accepted, "entity_document_chapters_position");
	}

	@Test
	void theVersionIsAtLeast1() throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO entity_document_chapters (document_id, title, position, version, updated_by) VALUES ('"
				+ document + "', 'T', 0, 1, " + person + ")", true, null);
		insertOrReject("INSERT INTO entity_document_chapters (document_id, title, position, version, updated_by) VALUES ('"
				+ document + "', 'T', 1, 0, " + person + ")", false, "entity_document_chapters_version");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("UPDATE entity_documents SET version = 0 WHERE id = '" + document + "'"))
				.withMessageContaining("entity_documents_version");
		}
	}

	@Test
	void theAliasIsUniqueInTheDocumentIgnoringCaseButNotAcrossDocuments() throws SQLException {
		String document = document();
		String other = document();
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, title, alias, position, updated_by) "
					+ "VALUES ('" + document + "', 'One', 'context', 0, " + person + ")");
			// the check forbids upper case, so the unique index is probed through the stored lower case only
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"INSERT INTO entity_document_chapters (document_id, title, alias, position, updated_by) VALUES ('"
							+ document + "', 'Two', 'context', 1, " + person + ")"))
				.withMessageContaining("entity_document_chapters_alias_unique");
			assertThat(statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, title, alias, position, "
					+ "updated_by) VALUES ('" + other + "', 'Same', 'context', 0, " + person + ")")).isOne();
			// several chapters without an alias are fine
			statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
					+ document + "', 'Three', 2, " + person + "), ('" + document + "', 'Four', 3, " + person + ")");
		}
	}

	@Test
	void theAliasIndexComparesIgnoringCase() throws SQLException {
		assertThat(single("""
				SELECT pg_get_indexdef('entity_document_chapters_alias_unique'::regclass)""")).contains("lower(alias)")
			.contains("WHERE (alias IS NOT NULL)");
	}

	@Test
	void theSiblingsHaveUniquePositionsAtTheRootAndUnderAParentAndCanSwapInOneTransaction() throws SQLException {
		String document = document();
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
					+ document + "', 'First', 0, " + person + "), ('" + document + "', 'Second', 1, " + person + ")");
			// a duplicate root position is rejected at once at the end of the statement's transaction
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('" + document
							+ "', 'Third', 1, " + person + ")"))
				.withMessageContaining("entity_document_chapters_position_unique");
			String parent = single("SELECT id FROM entity_document_chapters WHERE document_id = '" + document
					+ "' AND title = 'First'");
			statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, parent_id, title, position, updated_by) "
					+ "VALUES ('" + document + "', '" + parent + "', 'Child A', 0, " + person + "), ('" + document + "', '"
					+ parent + "', 'Child B', 1, " + person + ")");
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"INSERT INTO entity_document_chapters (document_id, parent_id, title, position, updated_by) VALUES ('"
							+ document + "', '" + parent + "', 'Child C', 1, " + person + ")"))
				.withMessageContaining("entity_document_chapters_position_unique");
			// the same position under another parent or at the root is fine
			statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, parent_id, title, position, updated_by) "
					+ "VALUES ('" + document + "', '" + parent + "', 'Child D', 2, " + person + ")");
			owner.setAutoCommit(false);
			statement.executeUpdate("UPDATE entity_document_chapters SET position = 1 WHERE title = 'First' AND document_id = '"
					+ document + "'");
			statement.executeUpdate("UPDATE entity_document_chapters SET position = 0 WHERE title = 'Second' AND document_id = '"
					+ document + "'");
			owner.commit();
			assertThat(single("SELECT title FROM entity_document_chapters WHERE document_id = '" + document
					+ "' AND parent_id IS NULL AND position = 0")).isEqualTo("Second");
			owner.setAutoCommit(true);
		}
	}

	@Test
	void aParentFromAnotherDocumentIsRejected() throws SQLException {
		String document = document();
		String other = document();
		String foreign = single("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ other + "', 'Foreign', 0, " + person + ") RETURNING id");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"INSERT INTO entity_document_chapters (document_id, parent_id, title, position, updated_by) VALUES ('"
							+ document + "', '" + foreign + "', 'Child', 0, " + person + ")"))
				.withMessageContaining("entity_document_chapters_parent");
		}
	}

	@Test
	void aTemplateIsLinkedAtMostOncePerDocumentAndItsRemovalKeepsTheChapter() throws SQLException {
		String templateCollection = single(
				"INSERT INTO document_collections (name, base_locale) VALUES ('Templates " + UUID.randomUUID()
						+ "', 'en') RETURNING id");
		String template = single("INSERT INTO document_chapter_templates (collection_id, chapter_id, title, position) VALUES ('"
				+ templateCollection + "', 'goals', 'Goals', 0) RETURNING id");
		String document = document();
		String other = document();
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, template_id, title, position, "
					+ "updated_by) VALUES ('" + document + "', '" + template + "', 'Goals', 0, " + person + ")");
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"INSERT INTO entity_document_chapters (document_id, template_id, title, position, updated_by) VALUES ('"
							+ document + "', '" + template + "', 'Goals again', 1, " + person + ")"))
				.withMessageContaining("entity_document_chapters_template_unique");
			// another document may use the same template
			statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, template_id, title, position, "
					+ "updated_by) VALUES ('" + other + "', '" + template + "', 'Goals', 0, " + person + ")");
			statement.executeUpdate("UPDATE entity_document_chapters SET content = 'written' WHERE document_id = '"
					+ document + "'");
			// removing the template keeps the chapter with its title and content
			statement.executeUpdate("DELETE FROM document_chapter_templates WHERE id = '" + template + "'");
			assertThat(single("SELECT count(*) FROM entity_document_chapters WHERE document_id = '" + document
					+ "' AND template_id IS NULL AND title = 'Goals' AND content = 'written'")).isEqualTo("1");
			assertThat(single("SELECT count(*) FROM entity_document_chapters WHERE template_id IS NOT NULL AND document_id IN ('"
					+ document + "', '" + other + "')")).isEqualTo("0");
		}
	}

	@Test
	void aCollectionWithADocumentCannotBeDeleted() throws SQLException {
		String used = single("INSERT INTO document_collections (name, base_locale) VALUES ('Used " + UUID.randomUUID()
				+ "', 'en') RETURNING id");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO entity_documents (entity_id, collection_id, created_by) VALUES (" + entity
					+ ", '" + used + "', " + person + ")");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("DELETE FROM document_collections WHERE id = '" + used + "'"))
				.withMessageContaining("entity_documents_collection_id_fkey");
			assertThat(single("SELECT count(*) FROM document_collections WHERE id = '" + used + "'")).isEqualTo("1");
		}
	}

	@Test
	void aDocumentIsUniquePerEntityAndCollection() throws SQLException {
		String unique = single("INSERT INTO document_collections (name, base_locale) VALUES ('Unique " + UUID.randomUUID()
				+ "', 'en') RETURNING id");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO entity_documents (entity_id, collection_id, created_by) VALUES (" + entity
					+ ", '" + unique + "', " + person + ")");
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"INSERT INTO entity_documents (entity_id, collection_id, created_by) VALUES (" + entity + ", '" + unique
							+ "', " + person + ")"))
				.withMessageContaining("entity_documents_unique");
		}
	}

	@Test
	void deletingAChapterRemovesItsSubchaptersAndVersionsAndADocumentItsChapters() throws SQLException {
		String document = document();
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			String parent = single("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
					+ document + "', 'Parent', 0, " + person + ") RETURNING id");
			String child = single("INSERT INTO entity_document_chapters (document_id, parent_id, title, position, updated_by) "
					+ "VALUES ('" + document + "', '" + parent + "', 'Child', 0, " + person + ") RETURNING id");
			statement.executeUpdate("INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by) "
					+ "VALUES ('" + child + "', 1, 'Child', '', " + person + ")");
			statement.executeUpdate("DELETE FROM entity_document_chapters WHERE id = '" + parent + "'");
			assertThat(single("SELECT count(*) FROM entity_document_chapters WHERE document_id = '" + document + "'"))
				.isEqualTo("0");
			assertThat(single("SELECT count(*) FROM entity_document_chapter_versions WHERE chapter_id = '" + child + "'"))
				.isEqualTo("0");
		}
	}

	@ParameterizedTest
	@CsvSource({ "0, false", "1, true" })
	void aVersionNumberStartsAt1(int version, boolean accepted) throws SQLException {
		String document = document();
		String chapter = single("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ document + "', 'T', 0, " + person + ") RETURNING id");
		insertOrReject("INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by) VALUES ('"
				+ chapter + "', " + version + ", 'T', '', " + person + ")", accepted,
				"entity_document_chapter_versions_version");
	}

	@ParameterizedTest
	@CsvSource({ "1, true", "200, true", "0, false", "201, false" })
	void aVersionKeepsTheLimitsOfTheChapter(int length, boolean accepted) throws SQLException {
		String document = document();
		String chapter = single("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ document + "', 'T', 0, " + person + ") RETURNING id");
		insertOrReject("INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by) VALUES ('"
				+ chapter + "', 1, repeat('t', " + length + "), '', " + person + ")", accepted,
				"entity_document_chapter_versions_title");
	}

	@Test
	void aVersionIsUniquePerChapterAndNumber() throws SQLException {
		String document = document();
		String chapter = single("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ document + "', 'T', 0, " + person + ") RETURNING id");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by) "
					+ "VALUES ('" + chapter + "', 1, 'T', '', " + person + ")");
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by) VALUES ('"
							+ chapter + "', 1, 'T', '', " + person + ")"))
				.withMessageContaining("entity_document_chapter_versions_pkey");
		}
	}

	@Test
	void theRuntimeRoleReadsAndWritesAndNoOneElseDoes() throws SQLException {
		String document = document();
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			statement.executeUpdate("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
					+ document + "', 'Runtime', 0, " + person + ")");
			statement.executeUpdate("UPDATE entity_document_chapters SET content = 'x' WHERE title = 'Runtime' AND document_id = '"
					+ document + "'");
			assertThat(statement.executeUpdate("DELETE FROM entity_document_chapters WHERE title = 'Runtime' AND document_id = '"
					+ document + "'")).isOne();
			for (String table : new String[] { "entity_documents", "entity_document_chapters",
					"entity_document_chapter_versions" }) {
				try (ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + table)) {
					assertThat(rs.next()).isTrue();
				}
			}
		}
		assertThat(single("""
				SELECT count(*) FROM information_schema.role_table_grants
				WHERE table_name LIKE 'entity_document%' AND grantee = 'PUBLIC'""")).isEqualTo("0");
	}

	private static void insertOrReject(String sql, boolean accepted, String constraint) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			if (accepted) {
				assertThat(statement.executeUpdate(sql)).isOne();
			}
			else {
				assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(sql))
					.withMessageContaining(constraint);
			}
		}
	}

	/** A new document of the entity in a new collection. */
	private static String document() throws SQLException {
		String other = single("INSERT INTO document_collections (name, base_locale) VALUES ('Doc " + UUID.randomUUID()
				+ "', 'en') RETURNING id");
		return single("INSERT INTO entity_documents (entity_id, collection_id, created_by) VALUES (" + entity + ", '"
				+ other + "', " + person + ") RETURNING id");
	}

	private static String single(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
