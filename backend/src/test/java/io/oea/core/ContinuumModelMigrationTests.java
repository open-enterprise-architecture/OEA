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

/**
 * Migration db/migration/V54__continuum_model.sql (change us-107-continuum-building-blocks D2): the one-row setting starts
 * unset on a database migrated from V65, it stays one row, the runtime role only updates it, and a deleted metatype
 * unsets its part.
 */
class ContinuumModelMigrationTests {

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

	@Test
	void theSettingStartsUnsetAfterTheMigrationOfAnExistingDatabase() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("65")
				.load()
				.migrate();
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT count(*) FROM continuum_model WHERE abb_metatype_id IS NULL "
					+ "AND sbb_metatype_id IS NULL AND refines_metatype_id IS NULL AND implements_metatype_id IS NULL "
					+ "AND instance_of_metatype_id IS NULL AND conforms_to_metatype_id IS NULL "
					+ "AND continuum_level_property_id IS NULL AND industry_level_value_id IS NULL "
					+ "AND industry_property_id IS NULL AND governance_status_property_id IS NULL "
					+ "AND prohibited_status_value_id IS NULL AND version = 1"))
				.isEqualTo("1");
		}
		finally {
			old.stop();
		}
	}

	@Test
	void theSettingIsOneRowAndTheRuntimeRoleOnlyUpdatesIt() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("INSERT INTO continuum_model (id) VALUES (2)"))
				.withMessageContaining("permission denied");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("DELETE FROM continuum_model"))
				.withMessageContaining("permission denied");
			assertThat(statement.executeUpdate("UPDATE continuum_model SET version = version")).isOne();
		}
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("INSERT INTO continuum_model (id) VALUES (2)"))
				.withMessageContaining("continuum_model_id_check");
		}
	}

	@Test
	void aMetatypeThatIsDeletedUnsetsItsPart() throws SQLException {
		String type = single(postgres, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Short "
				+ UUID.randomUUID() + "') RETURNING id::text");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("UPDATE continuum_model SET abb_metatype_id = '" + type + "'");
			assertThat(single(postgres, "SELECT abb_metatype_id IS NOT NULL FROM continuum_model")).isEqualTo("t");
			statement.executeUpdate("DELETE FROM metatypes WHERE id = '" + type + "'");
			assertThat(single(postgres, "SELECT abb_metatype_id IS NULL FROM continuum_model")).isEqualTo("t");
		}
	}

	@Test
	void aDeletedPropertyAndAValueUnsetTheirParts() throws SQLException {
		String property = single(postgres, "INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES "
				+ "('Level " + UUID.randomUUID() + "', 'lvl_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
				+ "', 'enum') RETURNING id::text");
		String value = single(postgres, "INSERT INTO property_enum_values (property_def_id, value) VALUES ('" + property
				+ "', 'industry') RETURNING id::text");
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("UPDATE continuum_model SET continuum_level_property_id = '" + property
					+ "', industry_level_value_id = '" + value + "'");
			statement.executeUpdate("DELETE FROM property_enum_values WHERE id = '" + value + "'");
			assertThat(single(postgres, "SELECT industry_level_value_id IS NULL AND continuum_level_property_id IS NOT NULL "
					+ "FROM continuum_model")).isEqualTo("t");
			statement.executeUpdate("DELETE FROM property_definitions WHERE id = '" + property + "'");
			assertThat(single(postgres, "SELECT continuum_level_property_id IS NULL FROM continuum_model")).isEqualTo("t");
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
