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
 * Migration db/migration/V58__solution_documentation.sql (change us-071-solution-documentation D1): the four tables
 * with their subject, uniqueness and limits, the base text, the cascades from the solution and the delta, the
 * {@code solution_id} of a repository version, and the grants of the runtime role.
 */
class SolutionDocumentationMigrationTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	private static OeaDatabase postgres;

	private static String person;

	private static String entity;

	private static String solution;

	private static String delta;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		person = single("INSERT INTO persons (name, email) VALUES ('Docs', 'solution-docs@example.org') RETURNING id");
		String type = single("INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG
				+ "', 'Documented type') RETURNING id");
		entity = single("INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + type + "', 'CRM', " + person
				+ ") RETURNING id");
		solution = newSolution();
		delta = single("INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by) VALUES "
				+ "(gen_random_uuid(), '" + solution + "', 'new', '" + type + "', 'Salesforce', " + person + ") RETURNING id");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void aDocumentHasAtMostOneOfEntityAndDeltaAndNoneWhenItIsOrphaned() throws SQLException {
		String collection = collection();
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) VALUES ('templates', '" + solution
				+ "', '" + collection + "', " + entity + ", " + person + ")", true, null);
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, delta_id, created_by) VALUES ('templates', '" + solution
				+ "', '" + collection + "', '" + delta + "', " + person + ")", true, null);
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, delta_id, created_by) VALUES ('templates', '"
				+ solution + "', '" + collection() + "', " + entity + ", '" + delta + "', " + person + ")", false,
				"solution_documents_subject");
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, created_by) VALUES ('templates', '" + solution + "', '"
				+ collection() + "', " + person + ")", true, null);
	}

	@Test
	void aSubjectHasOneDocumentPerSolutionAndCollection() throws SQLException {
		String collection = collection();
		String other = newSolution();
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) VALUES ('templates', '" + solution
				+ "', '" + collection + "', " + entity + ", " + person + ")", true, null);
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) VALUES ('templates', '" + solution
				+ "', '" + collection + "', " + entity + ", " + person + ")", false, "solution_documents_entity_unique");
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) VALUES ('templates', '" + other
				+ "', '" + collection + "', " + entity + ", " + person + ")", true, null);
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, delta_id, created_by) VALUES ('templates', '" + solution
				+ "', '" + collection + "', '" + delta + "', " + person + ")", true, null);
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, delta_id, created_by) VALUES ('templates', '" + solution
				+ "', '" + collection + "', '" + delta + "', " + person + ")", false, "solution_documents_delta_unique");
	}

	@ParameterizedTest
	@CsvSource({ "1, true", "200, true", "0, false", "201, false" })
	void theTitleAndTheBaseTitleHave1To200Characters(int length, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('" + document
				+ "', repeat('t', " + length + "), 0, " + person + ")", accepted, "solution_document_chapters_title");
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by, base_version, base_title, "
				+ "base_content) VALUES ('" + document + "', 'T', 1, " + person + ", 1, repeat('t', " + length + "), '')",
				accepted, "solution_document_chapters_base_title");
	}

	@ParameterizedTest
	@CsvSource({ "1, true", "60, true", "61, false" })
	void theAliasAndTheBaseAliasHaveAtMost60Characters(int length, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, alias, position, updated_by) VALUES ('"
				+ document + "', 'T', repeat('a', " + length + "), 0, " + person + ")", accepted,
				"solution_document_chapters_alias");
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by, base_version, base_title, "
				+ "base_alias, base_content) VALUES ('" + document + "', 'T', 1, " + person + ", 1, 'T', repeat('a', " + length
				+ "), '')", accepted, "solution_document_chapters_base_alias");
	}

	@ParameterizedTest
	@CsvSource({ "0, true", "100000, true", "100001, false" })
	void theContentTheBaseContentAndTheVersionTextHaveAtMost100000Characters(int length, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, content, position, updated_by) VALUES ('"
				+ document + "', 'T', repeat('c', " + length + "), 0, " + person + ")", accepted,
				"solution_document_chapters_content");
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by, base_version, base_title, "
				+ "base_content) VALUES ('" + document + "', 'T', 1, " + person + ", 1, 'T', repeat('c', " + length + "))",
				accepted, "solution_document_chapters_base_content");
		String chapter = single("INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ document + "', 'T', 5, " + person + ") RETURNING id");
		insertOrReject("INSERT INTO solution_document_chapter_versions (chapter_id, version, title, content, saved_by) VALUES ('"
				+ chapter + "', 1, 'T', repeat('c', " + length + "), " + person + ")", accepted,
				"solution_document_chapter_versions_content");
	}

	@ParameterizedTest
	@CsvSource({ "0, true", "499, true", "-1, false", "500, false" })
	void thePositionIsFrom0To499(int position, boolean accepted) throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('" + document
				+ "', 'T', " + position + ", " + person + ")", accepted, "solution_document_chapters_position");
	}

	@Test
	void theBaseColumnsAreSetTogetherOrNotAtAll() throws SQLException {
		String document = document();
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by, base_version, base_title, "
				+ "base_content) VALUES ('" + document + "', 'T', 0, " + person + ", 1, 'T', '')", true, null);
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by, base_version) VALUES ('"
				+ document + "', 'T', 1, " + person + ", 1)", false, "solution_document_chapters_base_shape");
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by, base_version, base_title, "
				+ "base_content) VALUES ('" + document + "', 'T', 2, " + person + ", 0, 'T', '')", false,
				"solution_document_chapters_base_version");
	}

	@Test
	void theAliasAndTheTemplateAreUniqueInTheDocumentAndThePositionPerParent() throws SQLException {
		String document = document();
		String other = document();
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, alias, position, updated_by) VALUES ('"
				+ document + "', 'One', 'context', 0, " + person + ")", true, null);
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, alias, position, updated_by) VALUES ('"
				+ document + "', 'Two', 'context', 1, " + person + ")", false, "solution_document_chapters_alias_unique");
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, alias, position, updated_by) VALUES ('"
				+ other + "', 'Same', 'context', 0, " + person + ")", true, null);
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('" + document
				+ "', 'Three', 0, " + person + ")", false, "solution_document_chapters_position_unique");
		String parent = single("SELECT id FROM solution_document_chapters WHERE document_id = '" + document + "'");
		insertOrReject("INSERT INTO solution_document_chapters (document_id, parent_id, title, position, updated_by) VALUES ('"
				+ document + "', '" + parent + "', 'Child', 0, " + person + ")", true, null);
		insertOrReject("INSERT INTO solution_document_chapters (document_id, parent_id, title, position, updated_by) VALUES ('"
				+ other + "', '" + parent + "', 'Foreign child', 1, " + person + ")", false, "solution_document_chapters_parent");
	}

	@Test
	void theDocumentsFollowTheSolutionAndTheDeltaWhileTheRepositoryVersionKeepsItsRowWhenTheSolutionIsDeleted()
			throws SQLException {
		String doomed = newSolution();
		String doomedDelta = single("INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by) VALUES "
				+ "(gen_random_uuid(), '" + doomed + "', 'new', (SELECT metatype_id FROM entities WHERE id = " + entity
				+ "), 'Gone', " + person + ") RETURNING id");
		String bySolution = single("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) VALUES ('templates', '"
				+ doomed + "', '" + collection() + "', " + entity + ", " + person + ") RETURNING id");
		String byDelta = single("INSERT INTO solution_documents (source_kind, solution_id, collection_id, delta_id, created_by) VALUES ('templates', '" + doomed
				+ "', '" + collection() + "', '" + doomedDelta + "', " + person + ") RETURNING id");
		String chapter = single("INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ bySolution + "', 'T', 0, " + person + ") RETURNING id");
		String repositoryDocument = single("INSERT INTO entity_documents (entity_id, collection_id, created_by) VALUES (" + entity
				+ ", '" + collection() + "', " + person + ") RETURNING id");
		String repositoryChapter = single("INSERT INTO entity_document_chapters (document_id, title, position, updated_by) VALUES ('"
				+ repositoryDocument + "', 'T', 0, " + person + ") RETURNING id");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("INSERT INTO solution_document_chapter_versions (chapter_id, version, title, content, saved_by) "
					+ "VALUES ('" + chapter + "', 1, 'T', '', " + person + ")");
			statement.executeUpdate("INSERT INTO solution_document_removed_chapters (document_id, base_chapter_id, base_version) "
					+ "VALUES ('" + bySolution + "', gen_random_uuid(), 3)");
			statement.executeUpdate("INSERT INTO entity_document_chapter_versions (chapter_id, version, title, content, saved_by, "
					+ "solution_id) VALUES ('" + repositoryChapter + "', 1, 'T', '', " + person + ", '" + doomed + "')");
			statement.executeUpdate("DELETE FROM entity_deltas WHERE id = '" + doomedDelta + "'");
			assertThat(single("SELECT count(*) FROM solution_documents WHERE id = '" + byDelta + "'")).isEqualTo("1");
			assertThat(single("SELECT delta_id IS NULL FROM solution_documents WHERE id = '" + byDelta + "'")).isEqualTo("t");
			assertThat(single("SELECT count(*) FROM solution_documents WHERE id = '" + bySolution + "'")).isEqualTo("1");
			statement.executeUpdate("DELETE FROM solutions WHERE id = '" + doomed + "'");
			assertThat(single("SELECT count(*) FROM solution_documents WHERE id = '" + bySolution + "'")).isEqualTo("0");
			assertThat(single("SELECT count(*) FROM solution_document_chapters WHERE document_id = '" + bySolution + "'"))
				.isEqualTo("0");
			assertThat(single("SELECT count(*) FROM solution_document_chapter_versions WHERE chapter_id = '" + chapter + "'"))
				.isEqualTo("0");
			assertThat(single("SELECT count(*) FROM solution_document_removed_chapters WHERE document_id = '" + bySolution + "'"))
				.isEqualTo("0");
			assertThat(single("SELECT count(*) FROM entity_document_chapter_versions WHERE chapter_id = '" + repositoryChapter
					+ "' AND solution_id IS NULL")).isEqualTo("1");
		}
	}

	@Test
	void aCollectionWithASolutionDocumentCannotBeDeleted() throws SQLException {
		String used = collection();
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) VALUES ('templates', '" + solution
				+ "', '" + used + "', " + entity + ", " + person + ")", true, null);
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("DELETE FROM document_collections WHERE id = '" + used + "'"))
				.withMessageContaining("solution_documents_collection_id_fkey");
		}
	}

	@Test
	void theRuntimeRoleReadsAndWritesAndNoOneElseDoes() throws SQLException {
		String document = document();
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			statement.executeUpdate("INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('"
					+ document + "', 'Runtime', 0, " + person + ")");
			statement.executeUpdate("UPDATE solution_document_chapters SET content = 'x' WHERE document_id = '" + document + "'");
			assertThat(statement.executeUpdate("DELETE FROM solution_document_chapters WHERE document_id = '" + document + "'"))
				.isOne();
			statement.executeUpdate("INSERT INTO solution_document_removed_chapters (document_id, base_chapter_id, base_version) "
					+ "VALUES ('" + document + "', gen_random_uuid(), 1)");
			for (String table : new String[] { "solution_documents", "solution_document_chapters",
					"solution_document_chapter_versions", "solution_document_removed_chapters" }) {
				try (ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + table)) {
					assertThat(rs.next()).isTrue();
				}
			}
		}
		assertThat(single("""
				SELECT count(*) FROM information_schema.role_table_grants
				WHERE table_name LIKE 'solution_document%' AND grantee = 'PUBLIC'""")).isEqualTo("0");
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

	private static String newSolution() throws SQLException {
		return single("INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), 'S " + UUID.randomUUID()
				+ "', " + person + ", " + person + ") RETURNING id");
	}

	private static String collection() throws SQLException {
		return single("INSERT INTO document_collections (name, base_locale) VALUES ('Doc " + UUID.randomUUID()
				+ "', 'en') RETURNING id");
	}

	/** A new solution document of the entity in a new collection. */
	private static String document() throws SQLException {
		return single("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) VALUES ('templates', '" + solution
				+ "', '" + collection() + "', " + entity + ", " + person + ") RETURNING id");
	}

	private static String single(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
