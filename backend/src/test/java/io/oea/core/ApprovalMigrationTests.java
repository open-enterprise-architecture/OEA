package io.oea.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * Migration db/migration/V72__four_eyes_approval.sql (change us-150-four-eyes-approval, design "Migration Plan"): the
 * timeout of the approval has its limits, an existing database gets the defaults, and the runtime role never deletes a
 * request.
 */
class ApprovalMigrationTests {

	private static OeaDatabase postgres;

	@BeforeAll
	static void start() throws SQLException {
		postgres = OeaDatabases.freshMigrated();
		single(postgres, "INSERT INTO system_settings (id, instance_slug) VALUES (1, 'acme-corp') RETURNING id::text");
		single(postgres, "INSERT INTO persons (name, status) VALUES ('Approval tester', 'active') RETURNING id::text");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void anEmptyDatabaseGetsTheDefaults() throws SQLException {
		assertThat(single(postgres, "SELECT approval_timeout_days || ',' || privileged_change_approval_version || ',' "
				+ "|| privileged_assignment_approval FROM system_settings")).isEqualTo("7,1,false");
	}

	@Test
	void anExistingDatabaseKeepsItsSettingsAndGetsTheDefaults() throws Exception {
		OeaDatabase old = OeaDatabases.freshProvisioned();
		try {
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.target("71")
				.load()
				.migrate();
			single(old, "INSERT INTO system_settings (id, instance_slug, privileged_assignment_approval) "
					+ "VALUES (1, 'old-corp', true) RETURNING id::text");
			MigrationSet.CORE.flyway()
				.dataSource(old.getJdbcUrl(), "oea_owner", OeaPostgres.ROLE_PASSWORDS.get("oea_owner"))
				.load()
				.migrate();
			assertThat(single(old, "SELECT approval_timeout_days || ',' || privileged_change_approval_version || ',' "
					+ "|| privileged_assignment_approval FROM system_settings")).isEqualTo("7,1,true");
			assertThat(single(old, "SELECT count(*) FROM approval_requests")).isEqualTo("0");
			assertThat(single(old, "SELECT count(*) FROM notifications")).isEqualTo("0");
		}
		finally {
			old.stop();
		}
	}

	/** the timeout: 1 and 30 days are accepted, 0 and 31 are not */
	@ParameterizedTest
	@CsvSource({ "1, true", "30, true", "0, false", "31, false" })
	void theTimeoutHasOneToThirtyDays(int days, boolean accepted) throws SQLException {
		try (Connection owner = OeaDatabases.asSuperuser(postgres); Statement statement = owner.createStatement()) {
			if (accepted) {
				assertThat(statement.executeUpdate("UPDATE system_settings SET approval_timeout_days = " + days)).isOne();
			}
			else {
				assertThatThrownBy(() -> statement.executeUpdate("UPDATE system_settings SET approval_timeout_days = " + days))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("approval_timeout_days");
			}
			statement.executeUpdate("UPDATE system_settings SET approval_timeout_days = 7");
		}
	}

	@Test
	void theRuntimeRoleCannotDeleteRequestsButDeletesNotifications() throws SQLException {
		String person = single(postgres, "SELECT min(id)::text FROM persons");
		String request = single(postgres, "INSERT INTO approval_requests (kind, status, requested_by_person_id, requested_at, "
				+ "expires_at, role_id, permissions) VALUES ('role-permission', 'pending', " + person
				+ ", now(), now() + interval '7 days', 'viewer', ARRAY['visibility:configure']) RETURNING id::text");
		single(postgres, "INSERT INTO notifications (person_id, kind) VALUES (" + person + ", 'privileged-change') RETURNING id::text");
		try (Connection app = OeaDatabases.asRole(postgres, "oea_app"); Statement statement = app.createStatement()) {
			assertThatThrownBy(() -> statement.executeUpdate("DELETE FROM approval_requests WHERE id = '" + request + "'"))
				.isInstanceOf(SQLException.class)
				.hasMessageContaining("permission denied");
			assertThat(statement.executeUpdate("UPDATE approval_requests SET status = 'cancelled', decided_at = now() WHERE id = '" + request
					+ "'")).isOne();
			assertThat(statement.executeUpdate("DELETE FROM notifications")).isOne();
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
