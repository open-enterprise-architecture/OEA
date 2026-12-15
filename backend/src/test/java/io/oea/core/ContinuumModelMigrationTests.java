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
 * Migration db/migration/V54__continuum_model.sql (change us-107-continuum-building-blocks D2): the one-row setting starts
 * unset on a database migrated from V65, it stays one row, the runtime role only updates it, and a deleted metatype
 * unsets its part. V68 (change us-109-patterns-reference-architectures D2) adds seven parts, null for the existing row, each
 * unset by the deletion of what it names, and the blueprint of a plateau. V69 (change us-118-abb-coverage D5) adds the
 * deprecated value: null for the existing row with its eighteen parts kept, set to an enum value ID, unset by the
 * deletion of that value, and updatable by the runtime role. V70 (change us-115-trm-categories D1) adds the seven
 * parts of the TRM: null for the existing row with its nineteen parts kept, each taking an ID and unset by the
 * deletion of what it names, and updatable by the runtime role.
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
	void theSevenPartsOfV68StartNullAndTheElevenOfV66AreKept() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("67")
				.load()
				.migrate();
			String type = single(old, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Kept "
					+ UUID.randomUUID() + "') RETURNING id::text");
			try (Connection owner = OeaDatabases.asSuperuser(old); Statement statement = owner.createStatement()) {
				statement.executeUpdate("UPDATE continuum_model SET abb_metatype_id = '" + type + "'");
			}
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT abb_metatype_id::text FROM continuum_model")).isEqualTo(type);
			assertThat(single(old, "SELECT count(*) FROM continuum_model WHERE pattern_metatype_id IS NULL "
					+ "AND reference_architecture_metatype_id IS NULL AND composed_of_metatype_id IS NULL "
					+ "AND related_to_metatype_id IS NULL AND problem_property_id IS NULL "
					+ "AND architecture_governance_status_property_id IS NULL AND approved_status_value_id IS NULL "
					+ "AND version = 1"))
				.isEqualTo("1");
		}
		finally {
			old.stop();
		}
	}

	@ParameterizedTest
	@CsvSource({ "pattern_metatype_id, metatype", "reference_architecture_metatype_id, metatype",
			"composed_of_metatype_id, metatype", "related_to_metatype_id, metatype", "problem_property_id, property",
			"architecture_governance_status_property_id, property", "approved_status_value_id, value" })
	void eachNewPartTakesAnIdAndIsUnsetWhenWhatItNamesIsDeleted(String column, String kind) throws SQLException {
		String id;
		String delete;
		switch (kind) {
			case "metatype" -> {
				id = single(postgres, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Part "
						+ UUID.randomUUID() + "') RETURNING id::text");
				delete = "DELETE FROM metatypes WHERE id = '" + id + "'";
			}
			case "property" -> {
				id = single(postgres, "INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Prop "
						+ UUID.randomUUID() + "', 'p_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
						+ "', 'text') RETURNING id::text");
				delete = "DELETE FROM property_definitions WHERE id = '" + id + "'";
			}
			default -> {
				String property = single(postgres, "INSERT INTO property_definitions (name, sql_column_name, data_type) "
						+ "VALUES ('Enum " + UUID.randomUUID() + "', 'e_"
						+ UUID.randomUUID().toString().replace("-", "").substring(0, 10) + "', 'enum') RETURNING id::text");
				id = single(postgres, "INSERT INTO property_enum_values (property_def_id, value) VALUES ('" + property
						+ "', 'approved') RETURNING id::text");
				delete = "DELETE FROM property_enum_values WHERE id = '" + id + "'";
			}
		}
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("UPDATE continuum_model SET " + column + " = '" + id + "'");
			assertThat(single(postgres, "SELECT " + column + "::text FROM continuum_model")).isEqualTo(id);
			statement.executeUpdate(delete);
			assertThat(single(postgres, "SELECT " + column + " IS NULL FROM continuum_model")).isEqualTo("t");
		}
	}

	@Test
	void theDeprecatedValueOfV69StartsNullAndTheEighteenPartsAreKept() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("68")
				.load()
				.migrate();
			String type = single(old, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Kept "
					+ UUID.randomUUID() + "') RETURNING id::text");
			try (Connection owner = OeaDatabases.asSuperuser(old); Statement statement = owner.createStatement()) {
				statement.executeUpdate("UPDATE continuum_model SET abb_metatype_id = '" + type + "'");
			}
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT abb_metatype_id::text FROM continuum_model")).isEqualTo(type);
			assertThat(single(old, "SELECT count(*) FROM continuum_model WHERE deprecated_status_value_id IS NULL "
					+ "AND version = 1"))
				.isEqualTo("1");
		}
		finally {
			old.stop();
		}
	}

	@Test
	void theDeprecatedValueTakesAnIdAndIsUnsetWhenTheValueIsDeletedAndTheRuntimeRoleUpdatesIt() throws SQLException {
		String property = single(postgres, "INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES "
				+ "('Enum " + UUID.randomUUID() + "', 'e_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
				+ "', 'enum') RETURNING id::text");
		String id = single(postgres, "INSERT INTO property_enum_values (property_def_id, value) VALUES ('" + property
				+ "', 'deprecated') RETURNING id::text");
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE continuum_model SET deprecated_status_value_id = '" + id + "'"))
				.isOne();
			assertThat(single(postgres, "SELECT deprecated_status_value_id::text FROM continuum_model")).isEqualTo(id);
		}
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("DELETE FROM property_enum_values WHERE id = '" + id + "'");
		}
		assertThat(single(postgres, "SELECT deprecated_status_value_id IS NULL FROM continuum_model")).isEqualTo("t");
	}

	@Test
	void theSevenTrmPartsOfV70StartNullAndTheNineteenPartsAreKept() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("69")
				.load()
				.migrate();
			String type = single(old, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Kept "
					+ UUID.randomUUID() + "') RETURNING id::text");
			try (Connection owner = OeaDatabases.asSuperuser(old); Statement statement = owner.createStatement()) {
				statement.executeUpdate("UPDATE continuum_model SET abb_metatype_id = '" + type
						+ "', pattern_metatype_id = '" + type + "'");
			}
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT abb_metatype_id::text FROM continuum_model")).isEqualTo(type);
			assertThat(single(old, "SELECT pattern_metatype_id::text FROM continuum_model")).isEqualTo(type);
			assertThat(single(old, "SELECT count(*) FROM continuum_model WHERE trm_category_metatype_id IS NULL "
					+ "AND classified_in_metatype_id IS NULL AND preferred_standard_metatype_id IS NULL "
					+ "AND accepted_alternative_metatype_id IS NULL AND deprecated_option_metatype_id IS NULL "
					+ "AND evaluation_criteria_property_id IS NULL AND last_reviewed_property_id IS NULL "
					+ "AND version = 1"))
				.isEqualTo("1");
		}
		finally {
			old.stop();
		}
	}

	@ParameterizedTest
	@CsvSource({ "trm_category_metatype_id, metatype", "classified_in_metatype_id, metatype",
			"preferred_standard_metatype_id, metatype", "accepted_alternative_metatype_id, metatype",
			"deprecated_option_metatype_id, metatype", "evaluation_criteria_property_id, property",
			"last_reviewed_property_id, property" })
	void eachTrmPartTakesAnIdAndIsUnsetWhenWhatItNamesIsDeleted(String column, String kind) throws SQLException {
		String id;
		String delete;
		if ("metatype".equals(kind)) {
			id = single(postgres, "INSERT INTO metatypes (config_id, name) VALUES ('" + INSTANCE_CONFIG + "', 'Trm "
					+ UUID.randomUUID() + "') RETURNING id::text");
			delete = "DELETE FROM metatypes WHERE id = '" + id + "'";
		}
		else {
			id = single(postgres, "INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Trm "
					+ UUID.randomUUID() + "', 'p_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
					+ "', 'text') RETURNING id::text");
			delete = "DELETE FROM property_definitions WHERE id = '" + id + "'";
		}
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			statement.executeUpdate("UPDATE continuum_model SET " + column + " = '" + id + "'");
			assertThat(single(postgres, "SELECT " + column + "::text FROM continuum_model")).isEqualTo(id);
			statement.executeUpdate(delete);
			assertThat(single(postgres, "SELECT " + column + " IS NULL FROM continuum_model")).isEqualTo("t");
		}
	}

	@Test
	void theRuntimeRoleUpdatesTheTrmColumns() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE continuum_model SET trm_category_metatype_id = NULL, "
					+ "classified_in_metatype_id = NULL, preferred_standard_metatype_id = NULL, "
					+ "accepted_alternative_metatype_id = NULL, deprecated_option_metatype_id = NULL, "
					+ "evaluation_criteria_property_id = NULL, last_reviewed_property_id = NULL"))
				.isOne();
		}
	}

	@Test
	void theRuntimeRoleUpdatesTheNewColumns() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE continuum_model SET pattern_metatype_id = NULL, "
					+ "reference_architecture_metatype_id = NULL, composed_of_metatype_id = NULL, "
					+ "related_to_metatype_id = NULL, problem_property_id = NULL, "
					+ "architecture_governance_status_property_id = NULL, approved_status_value_id = NULL"))
				.isOne();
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
