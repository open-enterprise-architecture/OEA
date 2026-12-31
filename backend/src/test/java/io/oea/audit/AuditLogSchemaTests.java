package io.oea.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Schema of the reads of the audit log (design D2 and D4 of us-182-read-audit-log): the four indexes of
 * {@code audit.events}, owned by the migration role, and the marks of the recorded read.
 */
class AuditLogSchemaTests {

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
	void theIndexesOfTheAuditLogAreDefinedAsDesigned() throws SQLException {
		Map<String, String> indexes = new LinkedHashMap<>();
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery("""
						SELECT i.indexname, i.indexdef, t.tableowner FROM pg_indexes i
						JOIN pg_tables t ON t.schemaname = i.schemaname AND t.tablename = i.tablename
						WHERE i.schemaname = 'audit' AND i.tablename = 'events' ORDER BY i.indexname""")) {
			while (rs.next()) {
				indexes.put(rs.getString(1), rs.getString(2));
				assertThat(rs.getString(3)).isEqualTo("oea_owner");
			}
		}
		assertThat(indexes.get("events_occurred")).contains("(occurred_at DESC, id DESC)").doesNotContain("WHERE");
		assertThat(indexes.get("events_actor_person"))
			.contains("(actor_person_id, occurred_at DESC, id DESC)")
			.contains("WHERE (actor_person_id IS NOT NULL)");
		assertThat(indexes.get("events_actor_admin"))
			.contains("(actor_admin_id, occurred_at DESC, id DESC)")
			.contains("WHERE (actor_admin_id IS NOT NULL)");
		assertThat(indexes.get("events_type")).contains("(event_type, occurred_at DESC, id DESC)")
			.doesNotContain("WHERE");
		// the partial index of the metamodel changes stays
		assertThat(indexes.get("events_metamodel_occurred")).contains("'metamodel.%'");
	}

	@Test
	void sessionsAndAccessTokensCarryTheMarkOfTheRecordedRead() throws SQLException {
		try (Connection su = OeaDatabases.asSuperuser(postgres); Statement statement = su.createStatement()) {
			for (String table : new String[] { "sessions", "access_tokens" }) {
				try (ResultSet rs = statement.executeQuery("""
						SELECT data_type, is_nullable FROM information_schema.columns
						WHERE table_schema = 'public' AND table_name = '%s' AND column_name = 'audit_read_recorded_at'"""
					.formatted(table))) {
					assertThat(rs.next()).as(table).isTrue();
					assertThat(rs.getString(1)).isEqualTo("timestamp with time zone");
					assertThat(rs.getString(2)).isEqualTo("YES");
				}
			}
		}
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement();
				ResultSet rs = statement.executeQuery("""
						SELECT has_table_privilege('oea_app', 'sessions', 'UPDATE')
						   AND has_table_privilege('oea_app', 'access_tokens', 'UPDATE')""")) {
			rs.next();
			assertThat(rs.getBoolean(1)).isTrue();
		}
	}

}
