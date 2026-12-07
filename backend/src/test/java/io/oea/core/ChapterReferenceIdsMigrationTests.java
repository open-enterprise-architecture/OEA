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
import org.junit.jupiter.api.Test;

/**
 * Migration db/migration/V62__chapter_reference_ids.sql (change us-131-chapter-cross-references D4): the backfill of the
 * reference ID of the chapters of solution documents and its uniqueness per document.
 */
class ChapterReferenceIdsMigrationTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	@Test
	void aCopiedChapterGetsItsBaseChapterAndAnAddedChapterItsOwnIdAndTheConstraintIsPerDocument() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			migrate(old, "61");
			String p = single(old, "INSERT INTO persons (name, email) VALUES ('Old', 'reference-ids@example.org') RETURNING id");
			String t = single(old, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Old') RETURNING id");
			String e = single(old, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + t + "', 'CRM', " + p
					+ ") RETURNING id");
			String s = single(old, "INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), 'S', " + p
					+ ", " + p + ") RETURNING id");
			String c1 = single(old, "INSERT INTO document_collections (name, base_locale) VALUES ('C1', 'en') RETURNING id");
			String c2 = single(old, "INSERT INTO document_collections (name, base_locale) VALUES ('C2', 'en') RETURNING id");
			String first = single(old, "INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, base_document_id, "
					+ "created_by) VALUES ('repository', '" + s + "', '" + c1 + "', " + e + ", gen_random_uuid(), " + p + ") RETURNING id");
			String second = single(old, "INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, base_document_id, "
					+ "created_by) VALUES ('repository', '" + s + "', '" + c2 + "', " + e + ", gen_random_uuid(), " + p + ") RETURNING id");
			String base = single(old, "SELECT gen_random_uuid()");
			String copied = single(old, "INSERT INTO solution_document_chapters (document_id, title, position, updated_by, "
					+ "base_chapter_id, base_version, base_title, base_content) VALUES ('" + first + "', 'Copied', 0, " + p + ", '"
					+ base + "', 1, 'Copied', '') RETURNING id");
			String added = single(old, "INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('"
					+ first + "', 'Added', 1, " + p + ") RETURNING id");
			migrate(old, null);

			assertThat(single(old, "SELECT reference_id::text FROM solution_document_chapters WHERE id = '" + copied + "'"))
				.isEqualTo(base);
			assertThat(single(old, "SELECT reference_id::text FROM solution_document_chapters WHERE id = '" + added + "'"))
				.isEqualTo(added);
			// a chapter inserted without a reference ID is its own reference
			assertThat(single(old, "INSERT INTO solution_document_chapters (document_id, title, position, updated_by) VALUES ('"
					+ first + "', 'Inserted', 5, " + p + ") RETURNING (reference_id = id)::text")).isEqualTo("true");
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> single(old,
					"INSERT INTO solution_document_chapters (document_id, title, position, updated_by, reference_id) VALUES ('"
							+ first + "', 'Same', 2, " + p + ", '" + base + "') RETURNING id"))
				.withMessageContaining("solution_document_chapters_reference_unique");
			assertThat(single(old, "INSERT INTO solution_document_chapters (document_id, title, position, updated_by, "
					+ "reference_id) VALUES ('" + second + "', 'Other document', 0, " + p + ", '" + base
					+ "') RETURNING reference_id::text")).isEqualTo(base);
		}
		finally {
			old.stop();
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

	private static String single(OeaDatabase database, String sql) throws SQLException {
		try (Connection connection = OeaDatabases.asSuperuser(database); Statement statement = connection.createStatement();
				ResultSet rows = statement.executeQuery(sql)) {
			rows.next();
			return rows.getString(1);
		}
	}

}
