package io.oea.app.entity;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.core.solution.OpenIssueStore;
import io.oea.testsupport.SqlRecorder;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Design D3 of us-172-message-log: {@code EntityBlocks.holding} reads the entities, values and referenced entities of
 * all issues at once, so that the number of statements does not grow with the number of issues.
 */
@SpringBootTest
@Import(SqlRecorder.class)
class EntityBlocksQueryTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Autowired
	private EntityBlocks blocks;

	@Autowired
	private OpenIssueStore issues;

	@Autowired
	private JdbcTemplate jdbc;

	private UUID type;

	private UUID owner;

	private UUID solution;

	private long person;

	@BeforeEach
	void instance() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		this.person = this.jdbc.queryForObject("INSERT INTO persons (name, email) VALUES ('P', ?) RETURNING id", Long.class,
				"p-" + UUID.randomUUID() + "@example.org");
		this.type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, "Application " + suffix);
		this.owner = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES (?, ?, 'string') RETURNING id""",
				UUID.class, "Owner " + suffix, "owner_" + suffix);
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, sort_order, scope)
				VALUES (?, ?, 'mandatory', DATE '2026-01-01', 0, 'organization')""", this.type, this.owner);
		this.solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, status, owner_id, created_by) VALUES (gen_random_uuid(), ?, 'implemented', ?, ?)
				RETURNING id""", UUID.class, "S " + suffix, this.person, this.person);
	}

	@Test
	void theNumberOfStatementsDoesNotGrowWithTheNumberOfIssues() {
		addIssues(2);
		int few = statements();
		addIssues(30);
		int many = statements();
		assertThat(many).isEqualTo(few);
		assertThat(many).isLessThanOrEqualTo(6);
	}

	@Test
	void anIssueHoldsWhileTheValueIsMissingAndNotAfterItIsEntered() {
		int entity = addIssues(1).get(0);
		List<OpenIssueStore.IssueRow> rows = this.issues.unresolved(List.of(entity));
		assertThat(this.blocks.holding(rows)).hasSize(1);
		this.jdbc.update("INSERT INTO entity_property_values (entity_id, property_def_id, value_text) VALUES (?, ?, 'Kurt')", entity,
				this.owner);
		assertThat(this.blocks.holding(rows)).isEqualTo(Set.of());
	}

	private int statements() {
		List<OpenIssueStore.IssueRow> rows = this.issues.unresolvedAll();
		SqlRecorder.clear();
		this.blocks.holding(rows);
		return SqlRecorder.statements().size();
	}

	private List<Integer> addIssues(int count) {
		List<Integer> entities = new java.util.ArrayList<>();
		for (int i = 0; i < count; i++) {
			int entity = this.jdbc.queryForObject(
					"INSERT INTO entities (metatype_id, name, version, created_by) VALUES (?, ?, 1, ?) RETURNING id",
					Integer.class, this.type, "Entity " + UUID.randomUUID(), this.person);
			this.jdbc.update("""
					INSERT INTO solution_open_issues (id, solution_id, entity_id, field, property_def_id, kind)
					VALUES (gen_random_uuid(), ?, ?, ?, ?, 'mandatory-missing')""", this.solution, entity,
					this.owner.toString(), this.owner);
			entities.add(entity);
		}
		return entities;
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-entity-blocks").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
