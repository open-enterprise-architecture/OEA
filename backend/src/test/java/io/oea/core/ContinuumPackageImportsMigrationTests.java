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
 * Migration db/migration/V71__continuum_package_imports.sql (change us-112-continuum-content-import D6): the table of
 * the imports of content packages with the formats of the origin columns of V67, a SHA-256 of 64 hex characters and
 * the two sources; the runtime role inserts and reads, never changes or deletes.
 */
class ContinuumPackageImportsMigrationTests {

	private static final String SHA = "a".repeat(64);

	private static OeaDatabase postgres;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		single("INSERT INTO persons (name, status) VALUES ('Import tester', 'active') RETURNING id::text");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void aValidRowIsStoredAndTheRuntimeRoleReadsIt() throws SQLException {
		assertThat(insert("oea-trm", "1.0.0", "OEA Technical Reference Model", "shipped", SHA)).isTrue();
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("""
					INSERT INTO continuum_package_imports (package_id, package_version, package_name, source, sha256,
					    imported_by, batch_id, counts)
					VALUES ('runtime-id', '1', 'Runtime', 'upload', '%s', (SELECT min(id) FROM persons),
					    gen_random_uuid(), '{}'::jsonb)""".formatted(SHA))).isOne();
			try (ResultSet rs = statement.executeQuery("SELECT count(*) FROM continuum_package_imports")) {
				rs.next();
				assertThat(rs.getInt(1)).isGreaterThanOrEqualTo(2);
			}
		}
	}

	/** the length of the package ID: 2 and 63 characters are accepted, 1 and 64 are not */
	@ParameterizedTest
	@CsvSource({ "2, true", "63, true", "1, false", "64, false" })
	void thePackageIdHasTwoToSixtyThreeCharacters(int length, boolean accepted) throws SQLException {
		assertThat(insert("a".repeat(length), "1", "Package", "upload", SHA)).isEqualTo(accepted);
	}

	/** the format of the package ID: lower case letters, digits and hyphens, not starting with a hyphen */
	@ParameterizedTest
	@CsvSource({ "oea-trm, true", "a1, true", "Oea, false", "-oea, false", "oe_a, false", "oe a, false" })
	void thePackageIdHasTheFormatOfAPackage(String id, boolean accepted) throws SQLException {
		assertThat(insert(id, "1", "Package", "upload", SHA)).isEqualTo(accepted);
	}

	/** the length of the version: 1 and 32 characters are accepted, none and 33 are not */
	@ParameterizedTest
	@CsvSource({ "1, true", "32, true", "0, false", "33, false" })
	void theVersionHasOneToThirtyTwoCharacters(int length, boolean accepted) throws SQLException {
		assertThat(insert("package-id", "v".repeat(length), "Package", "upload", SHA)).isEqualTo(accepted);
	}

	/** the length of the name: 1 and 200 characters are accepted, none and 201 are not */
	@ParameterizedTest
	@CsvSource({ "1, true", "200, true", "0, false", "201, false" })
	void theNameHasOneToTwoHundredCharacters(int length, boolean accepted) throws SQLException {
		assertThat(insert("package-id", "1", "n".repeat(length), "upload", SHA)).isEqualTo(accepted);
	}

	/** the SHA-256 has 64 lower case hex characters: 64 are accepted, 63 and 65 and other characters are not */
	@ParameterizedTest
	@CsvSource({ "64, a, true", "63, a, false", "65, a, false", "64, g, false", "64, A, false" })
	void theShaHas64HexCharacters(int length, String character, boolean accepted) throws SQLException {
		assertThat(insert("package-id", "1", "Package", "upload", character.repeat(length))).isEqualTo(accepted);
	}

	@ParameterizedTest
	@CsvSource({ "shipped, true", "upload, true", "other, false", "'', false" })
	void theSourceIsShippedOrUpload(String source, boolean accepted) throws SQLException {
		assertThat(insert("package-id", "1", "Package", source, SHA)).isEqualTo(accepted);
	}

	@Test
	void theRuntimeRoleCannotUpdateOrDelete() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThatThrownBy(() -> statement.executeUpdate("UPDATE continuum_package_imports SET package_version = '2'"))
				.isInstanceOf(SQLException.class)
				.hasMessageContaining("permission denied");
			assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM continuum_package_imports"))
				.isInstanceOf(SQLException.class)
				.hasMessageContaining("permission denied");
		}
	}

	private static boolean insert(String id, String version, String name, String source, String sha) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres);
				var statement = owner.prepareStatement("""
						INSERT INTO continuum_package_imports (package_id, package_version, package_name, source, sha256,
						    imported_by, batch_id, counts)
						VALUES (?, ?, ?, ?, ?, (SELECT min(id) FROM persons), gen_random_uuid(), '{}'::jsonb)""")) {
			statement.setString(1, id);
			statement.setString(2, version);
			statement.setString(3, name);
			statement.setString(4, source);
			statement.setString(5, sha);
			try {
				statement.executeUpdate();
				return true;
			}
			catch (SQLException ex) {
				assertThat(ex.getMessage()).contains("continuum_package_imports");
				return false;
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
