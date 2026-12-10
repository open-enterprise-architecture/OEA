package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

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
 * Migration db/migration/V65__spell_checking.sql (design D1 and D8 of us-082-spell-checking): the single row with
 * no URL and no hosts, the length of the URL (1 to 2000 characters), at most 20 hosts and the preferences of a
 * person with their defaults and the language list.
 */
class SpellCheckingMigrationTests {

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
	void theSingleRowHasNoUrlAndNoHostsAndVersionOne() throws SQLException {
		assertThat(single("SELECT count(*) FROM spell_checking_settings")).isEqualTo("1");
		assertThat(single("SELECT (language_tool_url IS NULL) || '/' || cardinality(allowed_hosts) || '/' || version "
				+ "FROM spell_checking_settings")).isEqualTo("true/0/1");
	}

	@Test
	void aUrlOf2000CharactersIsAcceptedAnd2001AndEmptyRejected() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE spell_checking_settings SET language_tool_url = repeat('a', 2000)"))
				.isOne();
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement
				.executeUpdate("UPDATE spell_checking_settings SET language_tool_url = repeat('a', 2001)"))
				.withMessageContaining("spell_checking_settings_language_tool_url_check");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("UPDATE spell_checking_settings SET language_tool_url = ''"));
			assertThat(statement.executeUpdate("UPDATE spell_checking_settings SET language_tool_url = NULL")).isOne();
		}
	}

	@Test
	void twentyHostsAreAcceptedAndTwentyOneRejected() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE spell_checking_settings SET allowed_hosts = "
					+ "ARRAY(SELECT 'host' || n FROM generate_series(1, 20) n)")).isOne();
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"UPDATE spell_checking_settings SET allowed_hosts = ARRAY(SELECT 'host' || n FROM generate_series(1, 21) n)"))
				.withMessageContaining("spell_checking_settings_allowed_hosts_check");
			statement.executeUpdate("UPDATE spell_checking_settings SET allowed_hosts = '{}'");
		}
	}

	@Test
	void theRowCanBeChangedButNotAddedOrDeletedAndBelongsToTheOwner() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("INSERT INTO spell_checking_settings (id) VALUES (2)"));
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("DELETE FROM spell_checking_settings"));
		}
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("INSERT INTO spell_checking_settings (id) VALUES (2)"))
				.withMessageContaining("spell_checking_settings_id_check");
		}
		assertThat(single("SELECT tableowner FROM pg_tables WHERE tablename = 'spell_checking_settings'"))
			.isEqualTo("oea_owner");
	}

	@Test
	void aNewPersonHasTheDefaultPreferences() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			statement.executeUpdate("INSERT INTO persons (name, email, status) VALUES ('Default', 'default@example.org', 'active')");
			try (ResultSet rs = statement.executeQuery("""
					SELECT spell_check_enabled || '/' || spell_check_style_hints || '/' || (spell_check_language IS NULL)
					FROM persons WHERE email = 'default@example.org'""")) {
				rs.next();
				assertThat(rs.getString(1)).isEqualTo("true/true/true");
			}
		}
	}

	/** language, accepted */
	@ParameterizedTest
	@CsvSource({ "en-US, true", "en-GB, true", "de-DE, true", "de-AT, true", "de-CH, true", "fr, true", "it, true",
			"de-ch, false", "xx-YY, false", "de, false", "fr-FR, false", "'', false" })
	void thePersonLanguageIsOneOfTheSevenOrNull(String language, boolean accepted) throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			statement.executeUpdate("INSERT INTO persons (name, email, status) VALUES ('Lang', 'lang@example.org', 'active') "
					+ "ON CONFLICT DO NOTHING");
			String sql = "UPDATE persons SET spell_check_language = '" + language + "' WHERE email = 'lang@example.org'";
			if (accepted) {
				assertThat(statement.executeUpdate(sql)).isOne();
			}
			else {
				assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(sql))
					.withMessageContaining("persons_spell_check_language_check");
			}
			assertThat(statement.executeUpdate("UPDATE persons SET spell_check_language = NULL WHERE email = 'lang@example.org'"))
				.isOne();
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
