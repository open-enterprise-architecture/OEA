package io.oea.core.personaldata;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where the schema refers to a person (design D3 of us-185-export-personal-data). Every foreign key to {@code persons}
 * is in exactly one of three places: {@link #SOURCES}, read as references of the file; {@link #SECTIONS}, read by a
 * section of its own; {@link #EXCLUDED}, with the reason. A test compares them with the database, so a new column
 * cannot be forgotten.
 */
public final class PersonReferences {

	private PersonReferences() {
	}

	/**
	 * One column that refers to a person.
	 * @param table the table, with the alias {@code t} in the expressions
	 * @param column the column with the person
	 * @param kind the kind of object in the file
	 * @param relation what the person did or is
	 * @param at the time, or {@code null} if none is stored
	 * @param id the ID of the object
	 * @param name its name, or {@code null} if it has none or could name another person
	 * @param joins further tables of the expressions
	 */
	record Source(String table, String column, String kind, String relation, String at, String id, String name,
			String joins) {

		String sql() {
			return "SELECT '" + this.kind + "' AS \"kind\", (" + this.id + ")::text AS \"id\", "
					+ ((this.name != null) ? this.name : "NULL::text") + " AS \"name\", '" + this.relation
					+ "' AS \"relation\", " + ((this.at != null) ? this.at : "NULL::timestamptz") + " AS \"at\" FROM "
					+ this.table + " t" + this.joins + " WHERE t." + this.column + " = :person ORDER BY 5, 2";
		}

	}

	/** The columns read by a section of their own. */
	static final Set<String> SECTIONS = Set.of("local_credentials.person_id", "person_identities.person_id",
			"role_assignments.person_id", "approval_requests.person_id", "sessions.person_id", "notifications.person_id",
			"diagram_notes.created_by", "thread_comments.author_id", "thread_comment_mentions.person_id");

	/** The columns left out, with the reason. */
	static final Map<String, String> EXCLUDED = Map.of(
			"login_transactions.person_id", "lives for minutes during a login",
			"webauthn_challenges.person_id", "lives for minutes during a login",
			"documentation_text_updates.person_id", "unreadable state while writing; the saved versions are exported",
			"diagram_operations.person_id", "covered by diagram_versions",
			"entity_system_field_history.changed_by", "covered by entity_version_headers",
			"entity_property_value_history.changed_by", "covered by entity_version_headers",
			"machine_credentials.person_id", "service accounts only, which are no persons");

	static final List<Source> SOURCES = sources();

	private static List<Source> sources() {
		String entity = " JOIN entities e ON e.id = t.entity_id";
		String diagram = " JOIN diagrams d ON d.id = t.diagram_id";
		String solution = " JOIN solutions s ON s.id = t.solution_id";
		String entityName = PersonalDataStore.entityName("e");
		List<Source> list = new ArrayList<>();
		// accounts and access
		add(list, "persons", "person", "'person-' || t.id", null, "", "status_changed_by_person_id", "changed the status",
				"status_changed_at");
		add(list, "person_identities", "identity", "t.id", null, "", "confirmed_by_person_id", "confirmed", "confirmed_at");
		add(list, "local_credentials", "credential", "t.id", null, "", "revoked_by_person_id", "revoked", "revoked_at");
		add(list, "machine_credentials", "service-account-credential", "t.id", null, "", "created_by_person_id", "created",
				"created_at", "revoked_by_person_id", "revoked", "revoked_at");
		add(list, "sessions", "session", "t.id", null, "", "revoked_by_person_id", "ended", "revoked_at");
		add(list, "system_admin_accounts", "system-admin-account", "t.id", null, "", "deactivated_by_person_id",
				"deactivated", "deactivated_at");
		add(list, "authorization_roles", "authorization-role", "t.id", "t.name", "", "created_by_person_id", "created",
				"created_at", "updated_by_person_id", "changed", "updated_at", "deleted_by_person_id", "deleted",
				"deleted_at");
		add(list, "role_permissions", "role-permission", "t.role_id || ':' || t.permission_id", null, "",
				"added_by_person_id", "added", "added_at", "decided_by_person_id", "decided", "decided_at");
		add(list, "idp_group_mappings", "idp-group-mapping", "t.id", "t.group_identifier", "", "created_by_person_id",
				"created", "created_at", "updated_by_person_id", "changed", "updated_at", "decided_by_person_id", "decided",
				"decided_at", "deleted_by_person_id", "deleted", "deleted_at");
		add(list, "role_assignments", "role-assignment", "t.id", "t.role_id", "", "granted_by_person_id", "granted",
				"granted_at", "decided_by_person_id", "decided", "decided_at", "revoked_by_person_id", "revoked",
				"revoked_at");
		add(list, "approval_requests", "approval-request", "t.id", "t.kind", "", "requested_by_person_id", "requested",
				"requested_at", "decided_by_person_id", "decided", "decided_at");
		// settings and metamodel
		add(list, "system_settings", "setting", "'system-settings'", null, "", "updated_by_person_id", "changed",
				"updated_at");
		for (String table : List.of("diagram_settings", "organization_model", "lineage_model",
				"diagram_rendering_settings", "spell_checking_settings", "continuum_model")) {
			add(list, table, "setting", "'" + table.replace('_', '-') + "'", null, "", "updated_by", "changed",
					"updated_at");
		}
		add(list, "metamodel_configurations", "metamodel", "t.id", "t.name", "", "last_modified_by_person_id", "changed",
				"last_modified_at");
		add(list, "metatypes", "metatype", "t.id", "t.name", "", "created_by", "created", "created_at");
		add(list, "property_definitions", "property-definition", "t.id", "t.name", "", "created_by", "created",
				"created_at");
		add(list, "metatype_property_mappings", "property-mapping", "t.id", "m.name",
				" JOIN metatypes m ON m.id = t.metatype_id", "created_by", "created", "created_at");
		add(list, "metatype_mandatory_connections", "mandatory-connection", "t.id", "m.name",
				" JOIN metatypes m ON m.id = t.metatype_id", "created_by", "created", "created_at");
		add(list, "metamodel_package_imports", "package-import", "t.id", "t.package_id", "", "imported_by_person_id",
				"imported", "imported_at");
		add(list, "continuum_package_imports", "package-import", "t.id", "t.package_id", "", "imported_by", "imported",
				"imported_at");
		add(list, "architecture_layers", "architecture-layer", "t.id", "t.name", "", "created_by", "created",
				"created_at", "updated_by", "changed", "updated_at");
		add(list, "viewpoints", "viewpoint", "t.id", "t.name", "", "created_by", "created", "created_at", "updated_by",
				"changed", "updated_at");
		add(list, "document_collections", "document-collection", "t.id", "t.name", "", "created_by", "created",
				"created_at", "updated_by", "changed", "updated_at", "archived_by", "archived", "archived_at");
		// repository
		add(list, "entities", "entity", "t.id", PersonalDataStore.entityName("t"), "", "created_by", "created",
				"created_at", "updated_by", "changed", "updated_at", "deleted_by", "deleted", "deleted_at");
		add(list, "entity_version_headers", "entity-version", "t.entity_id || ':' || t.version", entityName, entity,
				"changed_by", "changed", "changed_at");
		add(list, "entity_lifecycle_events", "entity", "t.entity_id", entityName, entity, "changed_by",
				"deleted or restored", "changed_at");
		add(list, "entity_documents", "entity-document", "t.id", entityName, entity, "created_by", "created",
				"created_at");
		String chapter = " JOIN entity_documents ed ON ed.id = t.document_id JOIN entities e ON e.id = ed.entity_id";
		add(list, "entity_document_chapters", "entity-chapter", "t.id", entityName, chapter, "updated_by", "edited",
				"updated_at");
		add(list, "entity_document_chapter_versions", "entity-chapter-version", "t.chapter_id || ':' || t.version",
				entityName, " JOIN entity_document_chapters c ON c.id = t.chapter_id"
						+ " JOIN entity_documents ed ON ed.id = c.document_id JOIN entities e ON e.id = ed.entity_id",
				"saved_by", "edited", "saved_at");
		add(list, "catalogs", "catalog", "t.id", "t.name", "", "created_by", "created", "created_at",
				"last_modified_by", "changed", "last_modified_at");
		add(list, "dashboards", "dashboard", "t.id", "t.name", "", "owner_id", "owns", "created_at", "created_by",
				"created", "created_at", "updated_by", "changed", "updated_at");
		add(list, "dashboard_widgets", "dashboard-widget", "t.id", "t.title", "", "created_by", "created", "created_at");
		add(list, "tree_nodes", "folder", "t.id", "t.name", "", "created_by", "created", "created_at");
		add(list, "tree_node_items", "folder-entry", "t.id", null, "", "created_by", "created", "created_at");
		// solutions
		add(list, "solutions", "solution", "t.id", "t.name", "", "owner_id", "owns", "created_at", "created_by",
				"created", "created_at");
		add(list, "plateaus", "plateau", "t.id", "t.name", "", "created_by", "created", "created_at", "updated_by",
				"changed", "updated_at");
		add(list, "entity_deltas", "solution-change", "t.id", "s.name", solution, "created_by", "created", "created_at",
				"updated_by", "changed", "updated_at", "name_edited_by", "edited the name", null, "description_edited_by",
				"edited the description", null);
		add(list, "entity_delta_property_values", "solution-change", "t.delta_id", "s.name",
				" JOIN entity_deltas x ON x.id = t.delta_id JOIN solutions s ON s.id = x.solution_id", "edited_by",
				"edited a value", null);
		add(list, "solution_open_issues", "solution-open-issue", "t.id", "s.name", solution, "resolved_by", "resolved",
				"resolved_at");
		add(list, "solution_metamodel_snapshots", "solution-metamodel-change", "t.id", "s.name", solution, "created_by",
				"created", "created_at");
		add(list, "solution_documents", "solution-document", "t.id", "s.name", solution, "created_by", "created",
				"created_at");
		String document = " JOIN solution_documents sd ON sd.id = t.document_id JOIN solutions s ON s.id = sd.solution_id";
		add(list, "solution_document_chapters", "solution-chapter", "t.id", "s.name", document, "updated_by", "edited",
				"updated_at");
		add(list, "solution_document_chapter_versions", "solution-chapter-version", "t.chapter_id || ':' || t.version",
				"s.name", " JOIN solution_document_chapters c ON c.id = t.chapter_id"
						+ " JOIN solution_documents sd ON sd.id = c.document_id JOIN solutions s ON s.id = sd.solution_id",
				"saved_by", "edited", "saved_at");
		// diagrams
		add(list, "diagrams", "diagram", "t.id", "t.name", "", "created_by", "created", "created_at", "updated_by",
				"changed", "updated_at", "deleted_by", "deleted", "deleted_at");
		add(list, "diagram_versions", "diagram-version", "t.id", "d.name", diagram, "person_id", "edited",
				"last_operation_at");
		add(list, "diagram_notes", "diagram-note", "t.id", "d.name", diagram, "updated_by", "changed", "updated_at");
		add(list, "comment_threads", "comment-thread", "t.id", "d.name", diagram, "created_by", "opened", "created_at",
				"resolved_by", "resolved", "resolved_at");
		add(list, "diagram_checkpoints", "diagram-checkpoint", "t.id", "t.name", "", "created_by", "created",
				"created_at", "renamed_by", "renamed", "renamed_at");
		add(list, "diagram_restores", "diagram-restore", "t.id", "d.name", diagram, "person_id", "restored",
				"restored_at");
		return List.copyOf(list);
	}

	/** Adds one source per triple of column, relation and time column in {@code columns}. */
	private static void add(List<Source> list, String table, String kind, String id, String name, String joins,
			String... columns) {
		for (int i = 0; i < columns.length; i += 3) {
			String at = (columns[i + 2] != null) ? "t." + columns[i + 2] : null;
			list.add(new Source(table, columns[i], kind, columns[i + 1], at, id, name, joins));
		}
	}

	/** Every covered column as {@code table.column} with the place that covers it. */
	static Map<String, String> covered() {
		Map<String, String> covered = new LinkedHashMap<>();
		Set<String> twice = new LinkedHashSet<>();
		SOURCES.forEach((source) -> put(covered, twice, source.table() + "." + source.column(), "reference"));
		SECTIONS.forEach((column) -> put(covered, twice, column, "section"));
		EXCLUDED.keySet().forEach((column) -> put(covered, twice, column, "excluded"));
		if (!twice.isEmpty()) {
			throw new IllegalStateException("Covered twice: " + twice);
		}
		return covered;
	}

	private static void put(Map<String, String> covered, Set<String> twice, String column, String place) {
		if (covered.put(column, place) != null) {
			twice.add(column);
		}
	}

}
