package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;

/**
 * Schema of online token validation (change us-001-online-token-validation D1): the
 * validation of a provider is off by default, and the column is mandatory.
 */
class OnlineTokenValidationSchemaTests {

	private static final String INSERT = "INSERT INTO auth_providers (id, name, issuer, client_id, active) VALUES "
			+ "(gen_random_uuid(), 'Provider', 'https://idp.example.org/%s', 'oea', true)";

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
