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
 * Migration db/migration/V61__online_token_validation.sql (change us-001-online-token-validation D1): a provider
 * stored before the migration has the validation off after it, and the column is mandatory.
 */
class OnlineTokenValidationMigrationTests {

	private static final String INSERT = "INSERT INTO auth_providers (id, name, issuer, client_id, active) VALUES "
			+ "(gen_random_uuid(), 'Provider', 'https://idp.example.org/%s', 'oea', true)";

	@Test
	void aProviderStoredBeforeTheMigrationHasTheValidationOff() throws SQLException {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("60")
				.load()
				.migrate();
			execute(old, INSERT.formatted("old"));
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT online_token_validation::text FROM auth_providers")).isEqualTo("false");
		}
		finally {
			old.stop();
		}
	}

	@Test
	void theColumnIsMandatoryAndDefaultsToOff() throws SQLException {
		OeaDatabase postgres = OeaDatabases.freshMigrated();
		try {
			execute(postgres, INSERT.formatted("default"));
			assertThat(single(postgres, "SELECT online_token_validation::text FROM auth_providers")).isEqualTo("false");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> execute(postgres,
						"UPDATE auth_providers SET online_token_validation = NULL"))
				.withMessageContaining("online_token_validation");
		}
		finally {
			postgres.stop();
		}
	}

	private static void execute(OeaDatabase database, String sql) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(database); Statement statement = owner.createStatement()) {
			statement.executeUpdate(sql);
		}
	}

	private static String single(OeaDatabase database, String sql) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(database); Statement statement = owner.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
	}

}
