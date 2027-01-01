package io.oea.core.personaldata;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Design D3 of us-185-export-personal-data: every foreign key to {@code persons} is exported or excluded with a reason.
 * If this test fails for a new column, add it to {@link PersonReferences}.
 */
class PersonReferencesTests {

	@Test
	void everyColumnThatRefersToAPersonIsCovered() throws SQLException {
		OeaDatabase postgres = OeaDatabases.freshMigrated();
		try (Connection su = OeaDatabases.asSuperuser(postgres);
				Statement statement = su.createStatement();
				ResultSet rs = statement.executeQuery("""
						SELECT c.conrelid::regclass::text || '.' || a.attname FROM pg_constraint c
						JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = ANY (c.conkey)
						WHERE c.contype = 'f' AND c.confrelid = 'persons'::regclass""")) {
			Set<String> columns = new TreeSet<>();
			while (rs.next()) {
				columns.add(rs.getString(1));
			}
			assertThat(columns).hasSizeGreaterThan(90);
			assertThat(new TreeSet<>(PersonReferences.covered().keySet())).isEqualTo(columns);
		}
		finally {
			postgres.stop();
		}
	}

	@Test
	void everyExclusionHasAReason() {
		assertThat(PersonReferences.EXCLUDED.values()).allSatisfy((reason) -> assertThat(reason).isNotBlank());
	}

}
