package io.oea.testsupport.collaboration;

import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Data and settings shared by the tests of the collaboration session (US-161). */
public final class CollaborationFixtures {

	private CollaborationFixtures() {
	}

	/** Points the application at the database of the test class, with its own setup token file. */
	public static void properties(DynamicPropertyRegistry registry, OeaDatabase postgres) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> {
			try {
				return Files.createTempDirectory("oea-collab").resolve("setup-token").toString();
			}
			catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
		});
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	/** A new diagram (with its viewpoint and creator); its ID. */
	public static UUID diagram(JdbcTemplate jdbc) {
		Long owner = jdbc.queryForObject("""
				INSERT INTO persons (name, email, status) VALUES ('Diagram owner', ?, 'active') RETURNING id""",
				Long.class, "owner-" + UUID.randomUUID() + "@example.org");
		UUID viewpoint = jdbc.queryForObject("""
				INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), ?, 'bpmn2', ?)
				RETURNING id""", UUID.class, "Viewpoint " + UUID.randomUUID(), owner);
		return jdbc.queryForObject("""
				INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES (?, ?, ?, ?) RETURNING id""",
				UUID.class, "Diagram " + UUID.randomUUID(), viewpoint, owner, owner);
	}

	/** Marks the diagram as deleted, as {@code deleteDiagram} does. */
	public static void deleteDiagram(JdbcTemplate jdbc, UUID diagramId) {
		jdbc.update("""
				UPDATE diagrams SET deleted_at = now(), deleted_by = created_by, version = version + 1 WHERE id = ?""",
				diagramId);
	}

}
