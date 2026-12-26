package io.oea.testsupport.collaboration;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** The data the tests of the session of a document share (change us-178-document-co-editing): an entity document, a solution document. */
public final class DocumentFixtures {

	private DocumentFixtures() {
	}

	/** An entity with a document of one chapter "Intro" with the text "start". */
	public record EntityDocument(long owner, int entity, UUID type, UUID collection, UUID document, UUID chapter) {

		public String path() {
			return "/entities/" + this.entity + "/documentation/" + this.collection + "/collaboration";
		}

	}

	/** A solution with a solution document of the same entity and collection, one chapter "Intro" with the text "start". */
	public record SolutionDocument(UUID solution, UUID document, UUID chapter) {

		public String path() {
			return "/solutions/" + this.solution + "/documents/" + this.document + "/collaboration";
		}

	}

	public static void settings(JdbcTemplate jdbc) {
		jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
	}

	public static EntityDocument entityDocument(JdbcTemplate jdbc) {
		settings(jdbc);
		long owner = jdbc.queryForObject("""
				INSERT INTO persons (name, email, status) VALUES ('Document owner', ?, 'active') RETURNING id""",
				Long.class, "owner-" + UUID.randomUUID() + "@example.org");
		UUID type = jdbc.queryForObject("""
				INSERT INTO metatypes (id, config_id, name, scope)
				VALUES (gen_random_uuid(), '00000000-0000-0000-0000-000000000001'::uuid, ?, 'organization') RETURNING id""",
				UUID.class, "doctest " + UUID.randomUUID());
		int entity = jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?)
				RETURNING id""", Integer.class, type, "Doc " + UUID.randomUUID(), owner);
		UUID collection = jdbc.queryForObject("""
				INSERT INTO document_collections (name, base_locale) VALUES (?, 'en') RETURNING id""", UUID.class,
				"Collection " + UUID.randomUUID());
		jdbc.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES (?, ?)", collection, type);
		UUID document = jdbc.queryForObject("""
				INSERT INTO entity_documents (entity_id, collection_id, created_by)
				VALUES (?, ?, ?) RETURNING id""", UUID.class, entity, collection, owner);
		UUID chapter = jdbc.queryForObject("""
				INSERT INTO entity_document_chapters (document_id, title, content, position, updated_by)
				VALUES (?, 'Intro', 'start', 0, ?) RETURNING id""", UUID.class, document, owner);
		return new EntityDocument(owner, entity, type, collection, document, chapter);
	}

	public static SolutionDocument solutionDocument(JdbcTemplate jdbc, EntityDocument entity) {
		UUID solution = jdbc.queryForObject(
				"INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?) RETURNING id",
				UUID.class, "Solution " + UUID.randomUUID(), entity.owner(), entity.owner());
		UUID document = jdbc.queryForObject("""
				INSERT INTO solution_documents (source_kind, solution_id, collection_id, entity_id, created_by)
				VALUES ('templates', ?, ?, ?, ?) RETURNING id""", UUID.class, solution, entity.collection(), entity.entity(),
				entity.owner());
		UUID chapter = jdbc.queryForObject("""
				INSERT INTO solution_document_chapters (document_id, title, content, position, updated_by)
				VALUES (?, 'Intro', 'start', 0, ?) RETURNING id""", UUID.class, document, entity.owner());
		return new SolutionDocument(solution, document, chapter);
	}

	/** Adds a role that holds the given permissions (idempotent). */
	public static void role(JdbcTemplate jdbc, String id, String... permissions) {
		jdbc.update("INSERT INTO authorization_roles (id, name, is_builtin, assignable_to_service_accounts) VALUES (?, ?, false, false)"
				+ " ON CONFLICT DO NOTHING", id, id);
		for (String permission : permissions) {
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", id, permission);
		}
	}

	public static void clean(JdbcTemplate jdbc) {
		jdbc.update("DELETE FROM solution_documents");
		jdbc.update("DELETE FROM documentation_text_states");
		jdbc.update("DELETE FROM entity_documents");
		jdbc.update("DELETE FROM document_collections");
	}

}
