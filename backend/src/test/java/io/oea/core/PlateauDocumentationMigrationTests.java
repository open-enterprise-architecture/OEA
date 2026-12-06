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
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Migration db/migration/V59__plateau_documentation.sql (change us-071-plateau-documentation D1): the source of a
 * solution document, the orphaned documents, the origin and live columns of the chapters, the base text of the removed
 * chapters and the backfill of the rows that exist before.
 */
class PlateauDocumentationMigrationTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	private static OeaDatabase postgres;

	private static String person;

	private static String type;

	private static String entity;

	private static String solution;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		person = single(postgres, "INSERT INTO persons (name, email) VALUES ('Docs', 'plateau-docs@example.org') RETURNING id");
		type = single(postgres, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG
				+ "', 'Plateau documented') RETURNING id");
		entity = single(postgres, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + type + "', 'CRM', "
				+ person + ") RETURNING id");
		solution = newSolution();
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void theSourceKindIsBackfilledAndOneOfThreeValues() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			migrate(old, "58");
			String p = single(old, "INSERT INTO persons (name, email) VALUES ('Old', 'old-docs@example.org') RETURNING id");
			String t = single(old, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Old') RETURNING id");
			String e = single(old, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + t + "', 'CRM', " + p
					+ ") RETURNING id");
			String s = single(old, "INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), 'S', " + p
					+ ", " + p + ") RETURNING id");
			String delta = single(old, "INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by) "
					+ "VALUES (gen_random_uuid(), '" + s + "', 'new', '" + t + "', 'Salesforce', " + p + ") RETURNING id");
			String c1 = single(old, "INSERT INTO document_collections (name, base_locale) VALUES ('C1', 'en') RETURNING id");
			String c2 = single(old, "INSERT INTO document_collections (name, base_locale) VALUES ('C2', 'en') RETURNING id");
			String copied = single(old, "INSERT INTO solution_documents (solution_id, collection_id, entity_id, base_document_id, "
					+ "created_by) VALUES ('" + s + "', '" + c1 + "', " + e + ", gen_random_uuid(), " + p + ") RETURNING id");
			String seeded = single(old, "INSERT INTO solution_documents (solution_id, collection_id, delta_id, created_by) VALUES ('"
					+ s + "', '" + c2 + "', '" + delta + "', " + p + ") RETURNING id");
			String chapter = single(old, "INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('"
					+ copied + "', 'T', 0, " + p + ") RETURNING id");
			single(old, "INSERT INTO solution_document_removed_chapters (document_id, base_chapter_id, base_version) VALUES ('"
					+ copied + "', gen_random_uuid(), 3) RETURNING 1");
			migrate(old, null);
			assertThat(single(old, "SELECT source_kind FROM solution_documents WHERE id = '" + copied + "'")).isEqualTo("repository");
			assertThat(single(old, "SELECT source_kind FROM solution_documents WHERE id = '" + seeded + "'")).isEqualTo("templates");
			assertThat(single(old, "SELECT subject_name FROM solution_documents WHERE id = '" + seeded + "'")).isEqualTo("Salesforce");
			assertThat(single(old, "SELECT subject_metatype_id::text FROM solution_documents WHERE id = '" + seeded + "'"))
				.isEqualTo(t);
			assertThat(single(old, "SELECT subject_name IS NULL FROM solution_documents WHERE id = '" + copied + "'")).isEqualTo("t");
			assertThat(single(old, "SELECT inherited FROM solution_document_removed_chapters WHERE document_id = '" + copied + "'"))
				.isEqualTo("f");
			assertThat(single(old, "SELECT base_version FROM solution_document_removed_chapters WHERE document_id = '" + copied
					+ "'")).isEqualTo("3");
			assertThat(single(old, "SELECT id IS NOT NULL FROM solution_document_removed_chapters WHERE document_id = '" + copied
					+ "'")).isEqualTo("t");
			assertThat(single(old, "SELECT source_chapter_id IS NULL FROM solution_document_chapters WHERE id = '" + chapter + "'"))
				.isEqualTo("t");
		}
		finally {
			old.stop();
		}
	}

	@ParameterizedTest
	@CsvSource({ "repository,true", "solution,true", "templates,true", "other,false" })
	void aSourceKindOutsideTheThreeIsRejected(String kind, boolean accepted) throws SQLException {
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) VALUES ('"
				+ kind + "', '" + solution + "', '" + collection() + "', " + entity + ", " + person + ")", accepted,
				"solution_documents_source_kind");
	}

	@Test
	void aSourceDocumentNeedsTheKindSolutionAndIsClearedWhenItIsDeleted() throws SQLException {
		String source = document("templates");
		insertOrReject("INSERT INTO solution_documents (source_kind, source_document_id, solution_id, collection_id, entity_id, "
				+ "created_by) VALUES ('repository', '" + source + "', '" + solution + "', '" + collection() + "', " + entity + ", "
				+ person + ")", false, "solution_documents_source");
		String copy = single(postgres, "INSERT INTO solution_documents (source_kind, source_document_id, solution_id, collection_id, "
				+ "entity_id, created_by) VALUES ('solution', '" + source + "', '" + newSolution() + "', '" + collection() + "', "
				+ entity + ", " + person + ") RETURNING id");
		assertThat(single(postgres, "SELECT source_document_id::text FROM solution_documents WHERE id = '" + copy + "'"))
			.isEqualTo(source);
		execute("DELETE FROM solution_documents WHERE id = '" + source + "'");
		assertThat(single(postgres, "SELECT source_document_id IS NULL FROM solution_documents WHERE id = '" + copy + "'"))
			.isEqualTo("t");
		assertThat(single(postgres, "SELECT source_kind FROM solution_documents WHERE id = '" + copy + "'")).isEqualTo("solution");
	}

	@Test
	void deletingADeltaKeepsTheDocumentWithoutASubject() throws SQLException {
		String other = newSolution();
		String delta = single(postgres, "INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by) VALUES "
				+ "(gen_random_uuid(), '" + other + "', 'new', '" + type + "', 'Gone', " + person + ") RETURNING id");
		String document = single(postgres, "INSERT INTO solution_documents (source_kind, solution_id, collection_id, delta_id, "
				+ "subject_name, created_by) VALUES ('templates', '" + solution + "', '" + collection() + "', '" + delta + "', 'Gone', "
				+ person + ") RETURNING id");
		execute("DELETE FROM entity_deltas WHERE id = '" + delta + "'");
		assertThat(single(postgres, "SELECT count(*) FROM solution_documents WHERE id = '" + document + "'")).isEqualTo("1");
		assertThat(single(postgres, "SELECT delta_id IS NULL AND entity_id IS NULL FROM solution_documents WHERE id = '" + document
				+ "'")).isEqualTo("t");
		assertThat(single(postgres, "SELECT subject_name FROM solution_documents WHERE id = '" + document + "'")).isEqualTo("Gone");
	}

	@Test
	void aDocumentWithBothAnEntityAndADeltaIsRejectedAndOneWithNeitherIsAccepted() throws SQLException {
		String delta = single(postgres, "INSERT INTO entity_deltas (id, solution_id, delta_type, metatype_id, name, created_by) VALUES "
				+ "(gen_random_uuid(), '" + solution + "', 'new', '" + type + "', 'Both', " + person + ") RETURNING id");
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, delta_id, created_by) "
				+ "VALUES ('templates', '" + solution + "', '" + collection() + "', " + entity + ", '" + delta + "', " + person + ")",
				false, "solution_documents_subject");
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, created_by) VALUES ('templates', '"
				+ solution + "', '" + collection() + "', " + person + ")", true, null);
	}

	@ParameterizedTest
	@CsvSource({ "255,true", "256,false" })
	void theSubjectNameHasAtMost255Characters(int length, boolean accepted) throws SQLException {
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, subject_name, created_by) VALUES "
				+ "('templates', '" + solution + "', '" + collection() + "', '" + "n".repeat(length) + "', " + person + ")", accepted,
				"solution_documents_subject_name");
	}

	@Test
	void anEmptySubjectNameIsRejected() throws SQLException {
		insertOrReject("INSERT INTO solution_documents (source_kind, solution_id, collection_id, subject_name, created_by) VALUES "
				+ "('templates', '" + solution + "', '" + collection() + "', '', " + person + ")", false,
				"solution_documents_subject_name");
	}

	@Test
	void anOriginTextNeedsItsSourceChapterAndItsContent() throws SQLException {
		String document = document("templates");
		String chapter = "INSERT INTO solution_document_chapters (document_id, title, position, updated_by, %s) VALUES ('" + document
				+ "', 'T%s', %s, " + person + ", %s)";
		insertOrReject(chapter.formatted("source_chapter_id, origin_title, origin_content", "1", "1",
				"gen_random_uuid(), 'O', 'text'"), true, null);
		insertOrReject(chapter.formatted("origin_title, origin_content", "2", "2", "'O', 'text'"), false,
				"solution_document_chapters_origin_shape");
		insertOrReject(chapter.formatted("source_chapter_id, origin_title", "3", "3", "gen_random_uuid(), 'O'"), false,
				"solution_document_chapters_origin_shape");
		insertOrReject(chapter.formatted("source_chapter_id, origin_content", "4", "4", "gen_random_uuid(), 'text'"), false,
				"solution_document_chapters_origin_shape");
		insertOrReject(chapter.formatted("source_chapter_id", "5", "5", "gen_random_uuid()"), true, null);
	}

	@ParameterizedTest
	@CsvSource({ "100000,true", "100001,false" })
	void theOriginContentHasAtMost100000Characters(int length, boolean accepted) throws SQLException {
		insertOrReject("INSERT INTO solution_document_chapters (document_id, title, position, updated_by, source_chapter_id, "
				+ "origin_title, origin_content) VALUES ('" + document("templates") + "', 'T', 0, " + person
				+ ", gen_random_uuid(), 'O', '" + "c".repeat(length) + "')", accepted, "solution_document_chapters_origin_content");
	}

	@Test
	void theBaseTextNeedsNoVersionButAVersionNeedsTheBaseText() throws SQLException {
		String document = document("templates");
		String chapter = "INSERT INTO solution_document_chapters (document_id, title, position, updated_by, %s) VALUES ('" + document
				+ "', 'T%s', %s, " + person + ", %s)";
		insertOrReject(chapter.formatted("base_version, base_title, base_content", "1", "1", "1, 'B', 'c'"), true, null);
		insertOrReject(chapter.formatted("base_title, base_content", "2", "2", "'B', 'c'"), true, null);
		insertOrReject(chapter.formatted("base_version", "3", "3", "1"), false, "solution_document_chapters_base_shape");
		insertOrReject(chapter.formatted("base_title", "4", "4", "'B'"), false, "solution_document_chapters_base_shape");
		insertOrReject(chapter.formatted("base_content", "5", "5", "'c'"), false, "solution_document_chapters_base_shape");
	}

	@Test
	void aRemovedChapterNeedsAChapterItCameFromAndASecondRowForTheSameChapterIsRejected() throws SQLException {
		String document = document("templates");
		String removed = "INSERT INTO solution_document_removed_chapters (document_id, %s) VALUES ('" + document + "', %s)";
		insertOrReject(removed.formatted("base_chapter_id, base_version", "gen_random_uuid(), 2"), true, null);
		insertOrReject(removed.formatted("source_chapter_id, base_title, base_content", "gen_random_uuid(), 'T', 'c'"), true, null);
		insertOrReject(removed.formatted("base_version", "2"), false, "solution_document_removed_chapters_origin");
		String base = UUID.randomUUID().toString();
		insertOrReject(removed.formatted("base_chapter_id, base_version", "'" + base + "', 2"), true, null);
		insertOrReject(removed.formatted("base_chapter_id, base_version", "'" + base + "', 3"), false,
				"solution_document_removed_chapters_base_unique");
		String source = UUID.randomUUID().toString();
		insertOrReject(removed.formatted("source_chapter_id, base_title, base_content", "'" + source + "', 'T', 'c'"), true, null);
		insertOrReject(removed.formatted("source_chapter_id, base_title, base_content", "'" + source + "', 'U', 'd'"), false,
				"solution_document_removed_chapters_source_unique");
	}

	@Test
	void aRemovedChapterHasItsBaseTextTogetherOrAVersion() throws SQLException {
		String document = document("templates");
		String removed = "INSERT INTO solution_document_removed_chapters (document_id, base_chapter_id, %s) VALUES ('" + document
				+ "', gen_random_uuid(), %s)";
		insertOrReject(removed.formatted("base_title", "'T'"), false, "solution_document_removed_chapters_base_shape");
		insertOrReject(removed.formatted("base_content", "'c'"), false, "solution_document_removed_chapters_base_shape");
		insertOrReject(removed.formatted("base_title, base_content", "'T', 'c'"), true, null);
		insertOrReject(removed.formatted("base_version", "NULL"), false, "solution_document_removed_chapters_base_shape");
	}

	@ParameterizedTest
	@CsvSource({ "200,100000,true", "201,1,false", "1,100001,false" })
	void theBaseTextOfARemovedChapterKeepsTheChapterLimits(int title, int content, boolean accepted) throws SQLException {
		insertOrReject("INSERT INTO solution_document_removed_chapters (document_id, base_chapter_id, base_title, base_content) "
				+ "VALUES ('" + document("templates") + "', gen_random_uuid(), '" + "t".repeat(title) + "', '" + "c".repeat(content)
				+ "')", accepted, title > 200 ? "solution_document_removed_chapters_base_title"
						: "solution_document_removed_chapters_base_content");
	}

	@Test
	void theRuntimeRoleReadsAndWritesTheNewColumns() throws SQLException {
		String document = document("templates");
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			statement.executeUpdate("INSERT INTO solution_document_removed_chapters (document_id, source_chapter_id, base_title, "
					+ "base_content, inherited) VALUES ('" + document + "', gen_random_uuid(), 'T', 'c', true)");
			statement.executeUpdate("UPDATE solution_documents SET subject_name = 'N', source_kind = 'templates' WHERE id = '"
					+ document + "'");
			try (ResultSet rs = statement.executeQuery("SELECT count(*) FROM solution_document_removed_chapters")) {
				assertThat(rs.next()).isTrue();
			}
		}
	}

	private static void migrate(OeaDatabase database, String target) {
		var flyway = MigrationSet.CORE.flyway()
			.dataSource(database.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"));
		if (target != null) {
			flyway.target(target);
		}
		flyway.load().migrate();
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

	private static void execute(String sql) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate(sql);
		}
	}

	private static String newSolution() throws SQLException {
		return single(postgres, "INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), 'S "
				+ UUID.randomUUID() + "', " + person + ", " + person + ") RETURNING id");
	}

	private static String collection() throws SQLException {
		return single(postgres, "INSERT INTO document_collections (name, base_locale) VALUES ('Doc " + UUID.randomUUID()
				+ "', 'en') RETURNING id");
	}

	private static String document(String kind) throws SQLException {
		return single(postgres, "INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by) "
				+ "VALUES ('" + kind + "', '" + solution + "', '" + collection() + "', " + entity + ", " + person + ") RETURNING id");
	}

	private static String single(OeaDatabase database, String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(database); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
