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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Migration db/migration/V67__entity_origin.sql (change us-108-sbb-governance-protection D4): an entity carries all three
 * columns of its origin or none, the package ID, the version and the name have their length and format limits, and an
 * entity of an existing database keeps no origin.
 */
class EntityOriginMigrationTests {

	private static final String INSTANCE_CONFIG = "00000000-0000-0000-0000-000000000001";

	private static OeaDatabase postgres;

	private static String metatype;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		metatype = single(postgres, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG
				+ "', 'Origin type') RETURNING id::text");
		single(postgres, "INSERT INTO persons (name, status) VALUES ('Origin tester', 'active') RETURNING id::text");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void anEntityWithoutOriginAndOneWithAllThreeColumnsAreStored() throws SQLException {
		assertThat(insert("none", null, null, null)).isTrue();
		assertThat(insert("all", "togaf-10-trm", "10.0.0", "TOGAF 10 TRM")).isTrue();
		assertThat(single(postgres, "SELECT count(*) FROM entities WHERE name = 'all' AND source_package_id = "
				+ "'togaf-10-trm' AND source_package_version = '10.0.0' AND source_package_name = 'TOGAF 10 TRM'"))
			.isEqualTo("1");
	}

	@Test
	void anExistingEntityKeepsNullAfterTheMigrationOfAnExistingDatabase() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("66")
				.load()
				.migrate();
			String type = single(old, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG
					+ "', 'Old type') RETURNING id::text");
			single(old, "INSERT INTO persons (name, status) VALUES ('Old tester', 'active') RETURNING id::text");
			single(old, "INSERT INTO entities (metatype_id, name, created_by) VALUES ('" + type
					+ "', 'Old entity', (SELECT min(id) FROM persons)) RETURNING id::text");
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT count(*) FROM entities WHERE name = 'Old entity' AND source_package_id IS NULL "
					+ "AND source_package_version IS NULL AND source_package_name IS NULL")).isEqualTo("1");
		}
		finally {
			old.stop();
		}
	}

	/** the length of the package ID: 2 and 63 characters are accepted, 1 and 64 are not */
	@ParameterizedTest
	@CsvSource({ "2, true", "63, true", "1, false", "64, false" })
	void thePackageIdHasTwoToSixtyThreeCharacters(int length, boolean accepted) throws SQLException {
		assertThat(insert("id" + length, "a".repeat(length), "1", "Package")).isEqualTo(accepted);
	}

	/** the format of the package ID: lower case letters, digits and hyphens, not starting with a hyphen */
	@ParameterizedTest
	@CsvSource({ "togaf-10, true", "a1, true", "Togaf, false", "-togaf, false", "tog_af, false", "tog af, false" })
	void thePackageIdHasTheFormatOfAPackage(String id, boolean accepted) throws SQLException {
		assertThat(insert("format " + id, id, "1", "Package")).isEqualTo(accepted);
	}

	/** the length of the version: 1 and 32 characters are accepted, none and 33 are not */
	@ParameterizedTest
	@CsvSource({ "1, true", "32, true", "0, false", "33, false" })
	void theVersionHasOneToThirtyTwoCharacters(int length, boolean accepted) throws SQLException {
		assertThat(insert("version" + length, "package-id", "v".repeat(length), "Package")).isEqualTo(accepted);
	}

	/** the length of the name: 1 and 200 characters are accepted, none and 201 are not */
	@ParameterizedTest
	@CsvSource({ "1, true", "200, true", "0, false", "201, false" })
	void theNameHasOneToTwoHundredCharacters(int length, boolean accepted) throws SQLException {
		assertThat(insert("name" + length, "package-id", "1", "n".repeat(length))).isEqualTo(accepted);
	}

	/** an ID without version or name, and a version or name alone, are rejected */
	@ParameterizedTest
	@CsvSource(nullValues = "-", value = { "package-id, -, -", "package-id, 1, -", "package-id, -, Package", "-, 1, -",
			"-, -, Package", "-, 1, Package" })
	void theThreeColumnsAreAllSetOrAllNull(String id, String version, String name) throws SQLException {
		assertThat(insert("partial", id, version, name)).isFalse();
	}

	@Test
	void theRuntimeRoleWritesTheColumnsWithItsExistingGrants() throws SQLException {
		assertThat(insert("granted", null, null, null)).isTrue();
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE entities SET source_package_id = 'togaf-10-trm', "
					+ "source_package_version = '10.0.0', source_package_name = 'TOGAF 10 TRM' WHERE name = 'granted'"))
				.isOne();
		}
	}

	private static boolean insert(String name, String id, String version, String packageName) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres);
				var statement = owner.prepareStatement("""
						INSERT INTO entities (metatype_id, name, created_by, source_package_id, source_package_version,
						                      source_package_name)
						VALUES (?::uuid, ?, (SELECT min(id) FROM persons), ?, ?, ?)""")) {
			statement.setString(1, metatype);
			statement.setString(2, name);
			statement.setString(3, id);
			statement.setString(4, version);
			statement.setString(5, packageName);
			try {
				statement.executeUpdate();
				return true;
			}
			catch (SQLException ex) {
				assertThat(ex.getMessage()).contains("entities_source_package");
				return false;
			}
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
