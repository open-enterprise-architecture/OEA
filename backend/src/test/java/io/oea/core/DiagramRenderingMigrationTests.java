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
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Migration db/migration/V57__diagram_rendering_settings.sql (design D1 of us-078-plantuml-drawio): the single
 * row with neither URL and no hosts, the length of both URLs (1 to 2000 characters) and at most 20 hosts.
 */
class DiagramRenderingMigrationTests {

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
	void theSingleRowHasNeitherUrlNorHosts() throws SQLException {
		assertThat(single("SELECT count(*) FROM diagram_rendering_settings")).isEqualTo("1");
		assertThat(single("SELECT (plantuml_server_url IS NULL) || '/' || (drawio_editor_url IS NULL) || '/' || "
				+ "cardinality(allowed_hosts) || '/' || version FROM diagram_rendering_settings")).isEqualTo("true/true/0/1");
	}

	@Test
	void theEntitySearchIsOffByDefaultAndNeedsAnEditorUrl() throws SQLException {
		assertThat(single("SELECT drawio_entity_search::text FROM diagram_rendering_settings")).isEqualTo("false");
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement
				.executeUpdate("UPDATE diagram_rendering_settings SET drawio_entity_search = TRUE"))
				.withMessageContaining("diagram_rendering_entity_search_needs_editor");
			assertThat(statement.executeUpdate("UPDATE diagram_rendering_settings SET drawio_editor_url = 'https://d.example.org', "
					+ "drawio_entity_search = TRUE")).isOne();
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement
				.executeUpdate("UPDATE diagram_rendering_settings SET drawio_editor_url = NULL"))
				.withMessageContaining("diagram_rendering_entity_search_needs_editor");
			statement.executeUpdate("UPDATE diagram_rendering_settings SET drawio_entity_search = FALSE, drawio_editor_url = NULL");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "plantuml_server_url", "drawio_editor_url" })
	void aUrlOf2000CharactersIsAcceptedAnd2001RejectedAndEmptyRejected(String column) throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE diagram_rendering_settings SET " + column + " = repeat('a', 2000)"))
				.isOne();
			assertThatExceptionOfType(SQLException.class).isThrownBy(
					() -> statement.executeUpdate("UPDATE diagram_rendering_settings SET " + column + " = repeat('a', 2001)"))
				.withMessageContaining("diagram_rendering_settings_" + column + "_check");
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("UPDATE diagram_rendering_settings SET " + column + " = ''"));
			assertThat(statement.executeUpdate("UPDATE diagram_rendering_settings SET " + column + " = NULL")).isOne();
		}
	}

	@Test
	void twentyHostsAreAcceptedAndTwentyOneRejected() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThat(statement.executeUpdate("UPDATE diagram_rendering_settings SET allowed_hosts = "
					+ "ARRAY(SELECT 'host' || n FROM generate_series(1, 20) n)")).isOne();
			assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate(
					"UPDATE diagram_rendering_settings SET allowed_hosts = ARRAY(SELECT 'host' || n FROM generate_series(1, 21) n)"))
				.withMessageContaining("diagram_rendering_settings_allowed_hosts_check");
			statement.executeUpdate("UPDATE diagram_rendering_settings SET allowed_hosts = '{}'");
		}
	}

	@Test
	void theRowCanBeChangedButNotAddedOrDeletedAndBelongsToTheOwner() throws SQLException {
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("INSERT INTO diagram_rendering_settings (id) VALUES (2)"));
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("DELETE FROM diagram_rendering_settings"));
		}
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			assertThatExceptionOfType(SQLException.class)
				.isThrownBy(() -> statement.executeUpdate("INSERT INTO diagram_rendering_settings (id) VALUES (2)"))
				.withMessageContaining("diagram_rendering_settings_id_check");
		}
		assertThat(single("SELECT tableowner FROM pg_tables WHERE tablename = 'diagram_rendering_settings'"))
			.isEqualTo("oea_owner");
	}

	private static String single(String sql) throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

}
