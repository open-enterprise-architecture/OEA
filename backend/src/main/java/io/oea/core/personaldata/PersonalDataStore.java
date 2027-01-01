package io.oea.core.personaldata;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads everything stored about a person (design D2 to D5 of us-185-export-personal-data). Every query names its
 * columns as the members of the file; no query selects a hash, a secret, a key or a token, and no query selects the name
 * of another person. Rows are handed on one by one through a cursor, so a query never holds its result in memory. The
 * caller runs all of them in one transaction.
 */
@Repository
public class PersonalDataStore {

	/** The rows fetched at once. */
	static final int FETCH_SIZE = 1000;

	/** Internal columns of a row with a property value: the property and the entity that decide about its visibility. */
	public static final String PROPERTY = "#property";

	public static final String ENTITY = "#entity";

	private static final String QUERY_CANCELED = "57014";

	/** The person metatype of visibility and its subtypes. */
	private static final String PERSON_TYPES = """
			(WITH RECURSIVE person_types (id) AS (
			    SELECT person_metatype_id FROM visibility_settings WHERE id = 1 AND person_metatype_id IS NOT NULL
			    UNION SELECT m.id FROM metatypes m JOIN person_types p ON m.base_metatype_id = p.id)
			 SELECT id FROM person_types)""";

	/** The element of the person and the connections at it. */
	private static final String SCOPE = """
			(SELECT CAST(:entity AS integer) UNION SELECT entity_id FROM entity_connections
			 WHERE source_entity_id = :entity OR target_entity_id = :entity)""";

	private static final String EVENT = """
			SELECT e.occurred_at AS "occurredAt", e.event_type AS "eventType", e.event_category AS "category",
			       e.severity AS "severity", e.outcome AS "outcome", e.source AS "source",
			       e.target_type AS "objectType", e.target_id AS "objectId", e.entity_id AS "entityId",
			       e.details AS "details\"""";

	private final NamedParameterJdbcTemplate jdbc;

	public PersonalDataStore(DataSource dataSource) {
		JdbcTemplate template = new JdbcTemplate(dataSource);
		template.setFetchSize(FETCH_SIZE);
		this.jdbc = new NamedParameterJdbcTemplate(template);
	}

	/** Whom the file is about: an account, an element of the architecture, or both. */
	public record Subject(Long personId, Integer entityId) {
	}

	/** A person of the architecture without an account. */
	public record Element(int entityId, String name, String typeName, boolean deleted) {
	}

	/**
	 * The name of an entity, but a pseudonym for an element that stands for another person and for a connection to such
	 * an element (design D4).
	 */
	static String entityName(String alias) {
		return """
				CASE WHEN %1$s.id = :entity THEN %1$s.name
				     WHEN %1$s.metatype_id IN %2$s THEN 'person-element-' || %1$s.id
				     WHEN EXISTS (SELECT 1 FROM entity_connections pc JOIN entities pe
				                  ON pe.id IN (pc.source_entity_id, pc.target_entity_id)
				                  WHERE pc.entity_id = %1$s.id AND pe.metatype_id IN %2$s
				                    AND pe.id IS DISTINCT FROM :entity) THEN NULL
				     ELSE %1$s.name END""".formatted(alias, PERSON_TYPES);
	}

	/** A person who acted, as pseudonym (design D4). */
	private static String actor(String personColumn, String adminColumn) {
		return "CASE WHEN " + personColumn + " = :person THEN 'self' WHEN " + personColumn
				+ " IS NOT NULL THEN 'person-' || " + personColumn
				+ ((adminColumn != null) ? " WHEN " + adminColumn + " IS NOT NULL THEN 'system-admin'" : "") + " END";
	}

	private static String value(String alias, String prefix, String reference) {
		return "COALESCE(%1$s.%2$svalue_text, %1$s.%2$svalue_int::text, %1$s.%2$svalue_bool::text, %1$s.%2$svalue_date::text, %1$s.%2$svalue_enum, %3$s)"
			.formatted(alias, prefix, "CASE WHEN " + reference + ".id IS NOT NULL THEN (" + entityName(reference) + ") END");
	}

	/** Limits every following statement of the transaction. */
	public void limitStatements(long milliseconds) {
		if (milliseconds < 1) {
			throw new IllegalArgumentException("limit " + milliseconds);
		}
		this.jdbc.getJdbcTemplate().execute("SET LOCAL statement_timeout = " + milliseconds);
	}

	/** Whether the exception is a statement cancelled by the time limit. */
	public static boolean cancelled(DataAccessException ex) {
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql && QUERY_CANCELED.equals(sql.getSQLState())) {
				return true;
			}
		}
		return false;
	}

	/** The account with its effective linked element; empty for an unknown ID and for a service account. */
	public Optional<Subject> account(long personId) {
		return this.jdbc.query("""
				SELECT id, COALESCE(entity_id, mapped_entity_id) FROM persons
				WHERE id = :person AND person_type = 'human'""", Map.of("person", personId),
				(rs, n) -> new Subject(rs.getLong(1), rs.getObject(2, Integer.class)))
			.stream()
			.findFirst();
	}

	/** The element if it is of the person metatype or a subtype, deleted ones included. */
	public Optional<Subject> element(int entityId) {
		return this.jdbc
			.query("SELECT e.id FROM entities e WHERE e.id = :entity AND e.metatype_id IN " + PERSON_TYPES,
					Map.of("entity", entityId), (rs, n) -> new Subject(null, rs.getInt(1)))
			.stream()
			.findFirst();
	}

	/** Up to {@code limit} persons without an account whose name contains the text, by name and ID. */
	public List<Element> elements(String text, int limit) {
		String like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
		return this.jdbc.query("""
				SELECT e.id, e.name, m.name, e.deleted_at IS NOT NULL
				FROM entities e JOIN metatypes m ON m.id = e.metatype_id
				WHERE e.metatype_id IN %s AND e.name ILIKE :text ESCAPE '\\'
				  AND NOT EXISTS (SELECT 1 FROM persons p WHERE e.id IN (p.entity_id, p.mapped_entity_id))
				ORDER BY lower(e.name), e.id LIMIT :limit""".formatted(PERSON_TYPES), Map.of("text", like, "limit", limit),
				(rs, n) -> new Element(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)));
	}

	// ---- the account ------------------------------------------------------------------------------------------------

	public void account(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT p.id AS "id", p.name AS "name", p.email AS "email", p.employee_id AS "employeeId",
				       p.status AS "status", p.status_changed_at AS "statusChangedAt", %s AS "statusChangedBy",
				       p.start_date AS "startDate", p.end_date AS "endDate", p.detail_level AS "detailLevel",
				       p.external_ref_system AS "externalReferenceSystem", p.external_ref_id AS "externalReferenceId",
				       p.description AS "description", p.ui_language AS "uiLanguage", p.ui_theme AS "uiTheme",
				       p.spell_check_enabled AS "spellCheckEnabled", p.spell_check_style_hints AS "spellCheckStyleHints",
				       p.spell_check_language AS "spellCheckLanguage", p.created_at AS "createdAt",
				       p.entity_id AS "linkedElementId", p.mapped_entity_id AS "mappedElementId"
				FROM persons p WHERE p.id = :person"""
			.formatted(actor("p.status_changed_by_person_id", "p.status_changed_by_admin_id")));
	}

	public void identities(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT a.name AS "provider", i.issuer AS "issuer", i.subject AS "subject", i.link_method AS "linkMethod",
				       i.linked_at AS "linkedAt", i.confirmed_at AS "confirmedAt", %s AS "confirmedBy",
				       i.last_login_at AS "lastLoginAt"
				FROM person_identities i JOIN auth_providers a ON a.id = i.auth_provider_id
				WHERE i.person_id = :person ORDER BY i.linked_at, i.id"""
			.formatted(actor("i.confirmed_by_person_id", "i.confirmed_by_admin_id")));
	}

	public void credentials(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT c.type AS "type", c.status AS "status", COALESCE(k.label, t.label) AS "label",
				       w.origin AS "origin", c.created_at AS "createdAt", c.last_used_at AS "lastUsedAt",
				       w.expires_at AS "expiresAt", c.revoked_at AS "revokedAt", c.revoked_reason AS "revokedReason",
				       %s AS "revokedBy"
				FROM local_credentials c
				LEFT JOIN passkey_credentials k ON k.credential_id = c.id
				LEFT JOIN totp_credentials t ON t.credential_id = c.id
				LEFT JOIN password_credentials w ON w.credential_id = c.id
				WHERE c.person_id = :person ORDER BY c.created_at, c.id"""
			.formatted(actor("c.revoked_by_person_id", "c.revoked_by_admin_id")));
	}

	public void roleAssignments(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT a.role_id AS "roleId", r.name AS "role", a.source AS "source", a.status AS "status",
				       a.valid_from AS "validFrom", a.valid_to AS "validTo", a.reason AS "reason",
				       a.granted_at AS "grantedAt", %s AS "grantedBy", a.sod_conflict AS "separationOfDutiesConflict",
				       a.decided_at AS "decidedAt", %s AS "decidedBy", a.decision_comment AS "decisionComment",
				       a.revoked_at AS "revokedAt", %s AS "revokedBy", a.revocation_reason AS "revocationReason"
				FROM role_assignments a JOIN authorization_roles r ON r.id = a.role_id
				WHERE a.person_id = :person ORDER BY a.granted_at, a.id"""
			.formatted(actor("a.granted_by_person_id", "a.granted_by_admin_id"),
					actor("a.decided_by_person_id", "a.decided_by_admin_id"),
					actor("a.revoked_by_person_id", "a.revoked_by_admin_id")));
	}

	public void approvalRequests(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT q.kind AS "kind", q.status AS "status", q.role_id AS "roleId", q.valid_from AS "validFrom",
				       q.valid_to AS "validTo", q.reason AS "reason", q.requested_at AS "requestedAt",
				       %s AS "requestedBy", q.decided_at AS "decidedAt", %s AS "decidedBy",
				       q.decision_reason AS "decisionReason"
				FROM approval_requests q WHERE q.person_id = :person ORDER BY q.requested_at, q.id"""
			.formatted(actor("q.requested_by_person_id", "q.requested_by_admin_id"),
					actor("q.decided_by_person_id", "q.decided_by_admin_id")));
	}

	public void sessions(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT s.created_at AS "createdAt", s.last_activity_at AS "lastActivityAt",
				       s.absolute_expires_at AS "expiresAt", s.client_type AS "client", s.auth_method AS "method",
				       s.second_factor_verified AS "secondFactorVerified", host(s.client_ip) AS "ipAddress",
				       s.user_agent AS "userAgent", s.idp_group_identifiers AS "identityProviderGroups",
				       (SELECT array_agg(DISTINCT g.role_id ORDER BY g.role_id) FROM session_idp_roles g
				        WHERE g.session_id = s.id) AS "identityProviderRoles",
				       s.revoked_at AS "endedAt", s.revoked_reason AS "endReason", %s AS "endedBy"
				FROM sessions s WHERE s.person_id = :person ORDER BY s.created_at, s.id"""
			.formatted(actor("s.revoked_by_person_id", "s.revoked_by_admin_id")));
	}

	/** The payload holds names of others, so only the fields that name none are read. */
	public void notifications(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT n.kind AS "kind", n.created_at AS "createdAt", n.read_at AS "readAt",
				       n.payload ->> 'roleId' AS "roleId", n.payload ->> 'requestKind' AS "requestKind",
				       n.payload ->> 'diagramId' AS "diagramId"
				FROM notifications n WHERE n.person_id = :person ORDER BY n.created_at, n.id""");
	}

	public void auditEvents(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, EVENT + """
				, host(e.source_ip) AS "ipAddress"
				FROM audit.events e WHERE e.actor_person_id = :person ORDER BY e.occurred_at, e.id""");
	}

	/** Events others caused on the account; the address belongs to the other and is left out. */
	public void auditEventsAboutPerson(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, EVENT + """
				, CASE WHEN e.actor_person_id IS NOT NULL THEN 'person-' || e.actor_person_id
				       WHEN e.actor_admin_id IS NOT NULL THEN 'system-admin' ELSE e.actor_type END AS "actor"
				FROM audit.events e
				WHERE e.target_type = 'person' AND e.target_id = CAST(:person AS text)
				  AND e.actor_person_id IS DISTINCT FROM :person
				ORDER BY e.occurred_at, e.id""");
	}

	// ---- the architecture -------------------------------------------------------------------------------------------

	public void element(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT e.id AS "id", m.name AS "type", e.name AS "name", e.description AS "description",
				       e.external_id AS "externalId", e.version AS "version", e.created_at AS "createdAt",
				       %s AS "createdBy", e.updated_at AS "updatedAt", %s AS "updatedBy", e.deleted_at AS "deletedAt",
				       %s AS "deletedBy", e.deletion_reason AS "deletionReason"
				FROM entities e JOIN metatypes m ON m.id = e.metatype_id WHERE e.id = :entity"""
			.formatted(actor("e.created_by", null), actor("e.updated_by", null), actor("e.deleted_by", null)));
	}

	/** The connections of the element with their other end. */
	public void connections(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT e.id AS "id", m.name AS "type", %s AS "name",
				       CASE WHEN c.source_entity_id = :entity THEN 'outgoing' ELSE 'incoming' END AS "direction",
				       o.id AS "otherId", om.name AS "otherType", %s AS "otherName", e.created_at AS "createdAt",
				       e.deleted_at AS "deletedAt"
				FROM entity_connections c JOIN entities e ON e.id = c.entity_id JOIN metatypes m ON m.id = e.metatype_id
				JOIN entities o ON o.id = CASE WHEN c.source_entity_id = :entity THEN c.target_entity_id
				                               ELSE c.source_entity_id END
				JOIN metatypes om ON om.id = o.metatype_id
				WHERE c.source_entity_id = :entity OR c.target_entity_id = :entity ORDER BY e.id"""
			.formatted(entityName("e"), entityName("o")));
	}

	/** The values of the element and its connections. */
	public void values(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT v.entity_id AS "#entity", v.property_def_id AS "#property",
				       CASE WHEN v.entity_id <> :entity THEN v.entity_id END AS "connectionId", p.name AS "property",
				       %s AS "value"
				FROM entity_property_values v JOIN property_definitions p ON p.id = v.property_def_id
				LEFT JOIN entities r ON r.id = v.value_ref
				WHERE v.entity_id IN %s ORDER BY v.entity_id <> :entity, v.entity_id, lower(p.name), p.id"""
			.formatted(value("v", "", "r"), SCOPE));
	}

	/** Earlier names, descriptions and other fields; a former name of a connection could name another person. */
	public void fieldHistory(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT CASE WHEN h.entity_id <> :entity THEN h.entity_id END AS "connectionId",
				       h.entity_version AS "version", h.field_name AS "field", h.old_value AS "before",
				       h.new_value AS "after", h.changed_at AS "changedAt", %s AS "changedBy"
				FROM entity_system_field_history h
				WHERE h.entity_id IN %s AND (h.entity_id = :entity OR h.field_name <> 'name')
				ORDER BY h.entity_id <> :entity, h.entity_id, h.entity_version, h.id"""
			.formatted(actor("h.changed_by", null), SCOPE));
	}

	/** Values by version. */
	public void valueHistory(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT h.entity_id AS "#entity", h.property_def_id AS "#property",
				       CASE WHEN h.entity_id <> :entity THEN h.entity_id END AS "connectionId",
				       h.entity_version AS "version", p.name AS "property", %s AS "value", h.changed_at AS "changedAt",
				       %s AS "changedBy"
				FROM entity_property_value_history h JOIN property_definitions p ON p.id = h.property_def_id
				LEFT JOIN entities r ON r.id = h.value_ref
				WHERE h.entity_id IN %s ORDER BY h.entity_id <> :entity, h.entity_id, h.entity_version, h.id"""
			.formatted(value("h", "", "r"), actor("h.changed_by", null), SCOPE));
	}

	/** The documentation of the element. */
	public void documentation(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT o.name AS "collection", c.title AS "title", c.content AS "text", c.updated_at AS "updatedAt",
				       %s AS "updatedBy"
				FROM entity_documents d JOIN document_collections o ON o.id = d.collection_id
				JOIN entity_document_chapters c ON c.document_id = d.id
				WHERE d.entity_id = :entity ORDER BY lower(o.name), d.id, c.parent_id NULLS FIRST, c.position"""
			.formatted(actor("c.updated_by", null)));
	}

	/** The entities with a property that refers to the element. */
	public void referencedBy(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT v.entity_id AS "#entity", v.property_def_id AS "#property", p.name AS "property",
				       e.id AS "entityId", m.name AS "entityType", %s AS "entityName"
				FROM entity_property_values v JOIN property_definitions p ON p.id = v.property_def_id
				JOIN entities e ON e.id = v.entity_id JOIN metatypes m ON m.id = e.metatype_id
				WHERE v.value_ref = :entity ORDER BY lower(p.name), e.id""".formatted(entityName("e")));
	}

	/** The diagrams and folders that show the element. */
	public void shownIn(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT 'diagram' AS "kind", d.id::text AS "id", d.name AS "name"
				FROM diagrams d WHERE EXISTS (SELECT 1 FROM diagram_shapes s WHERE s.diagram_id = d.id AND s.entity_id = :entity)
				UNION ALL
				SELECT 'folder', n.id::text, n.name FROM tree_node_items i JOIN tree_nodes n ON n.id = i.tree_node_id
				WHERE i.entity_id = :entity ORDER BY 1, 3, 2""");
	}

	/** The changes of solutions to the element and its connections. */
	public void solutionChanges(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT x.id AS "changeId", s.id AS "solutionId", s.name AS "solution", x.delta_type AS "type",
				       CASE WHEN x.entity_id <> :entity THEN x.entity_id END AS "connectionId",
				       CASE WHEN x.entity_id = :entity THEN x.name END AS "name",
				       CASE WHEN x.entity_id = :entity THEN x.description END AS "description",
				       x.created_at AS "createdAt", %s AS "createdBy"
				FROM entity_deltas x JOIN solutions s ON s.id = x.solution_id
				WHERE x.entity_id IN %s ORDER BY x.created_at, x.id""".formatted(actor("x.created_by", null), SCOPE));
	}

	/** The values these changes propose. */
	public void solutionValues(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT x.entity_id AS "#entity", v.property_def_id AS "#property", x.id AS "changeId",
				       COALESCE(p.name, v.system_field) AS "property", %s AS "before", %s AS "after"
				FROM entity_delta_property_values v JOIN entity_deltas x ON x.id = v.delta_id
				LEFT JOIN property_definitions p ON p.id = v.property_def_id
				LEFT JOIN entities b ON b.id = v.before_value_ref LEFT JOIN entities a ON a.id = v.after_value_ref
				WHERE x.entity_id IN %s AND (x.entity_id = :entity OR v.system_field IS DISTINCT FROM 'name')
				ORDER BY x.created_at, x.id, lower(COALESCE(p.name, v.system_field)), v.id"""
			.formatted(value("v", "before_", "b"), value("v", "after_", "a"), SCOPE));
	}

	// ---- own texts and references -----------------------------------------------------------------------------------

	public void notes(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT n.id AS "id", d.name AS "diagram", n.text AS "text", n.created_at AS "createdAt",
				       n.updated_at AS "updatedAt", %s AS "updatedBy"
				FROM diagram_notes n JOIN diagrams d ON d.id = n.diagram_id
				WHERE n.created_by = :person ORDER BY n.created_at, n.id""".formatted(actor("n.updated_by", null)));
	}

	public void comments(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT c.id AS "id", c.thread_id AS "threadId", d.name AS "diagram", c.text AS "text",
				       c.created_at AS "createdAt", c.edited_at AS "editedAt", c.deleted_at AS "deletedAt"
				FROM thread_comments c JOIN comment_threads t ON t.id = c.thread_id JOIN diagrams d ON d.id = t.diagram_id
				WHERE c.author_id = :person ORDER BY c.created_at, c.sort_id""");
	}

	/** Where others mentioned the person; the text belongs to its author. */
	public void mentions(Subject subject, Consumer<Map<String, Object>> rows) {
		read(subject, rows, """
				SELECT c.id AS "commentId", d.name AS "diagram", %s AS "author", c.created_at AS "createdAt"
				FROM thread_comment_mentions x JOIN thread_comments c ON c.id = x.comment_id
				JOIN comment_threads t ON t.id = c.thread_id JOIN diagrams d ON d.id = t.diagram_id
				WHERE x.person_id = :person ORDER BY c.created_at, c.sort_id""".formatted(actor("c.author_id", null)));
	}

	/** Every other record that names the person, per source ordered by time. */
	public void references(Subject subject, Consumer<Map<String, Object>> rows) {
		for (PersonReferences.Source source : PersonReferences.SOURCES) {
			read(subject, rows, source.sql());
		}
	}

	private void read(Subject subject, Consumer<Map<String, Object>> rows, String sql) {
		MapSqlParameterSource parameters = new MapSqlParameterSource()
			.addValue("person", subject.personId(), java.sql.Types.BIGINT)
			.addValue("entity", subject.entityId(), java.sql.Types.INTEGER);
		this.jdbc.query(sql, parameters, (ResultSet rs) -> rows.accept(row(rs)));
	}

	/** The row by column name without the columns that have no value. */
	private static Map<String, Object> row(ResultSet rs) throws SQLException {
		ResultSetMetaData columns = rs.getMetaData();
		Map<String, Object> row = new LinkedHashMap<>();
		for (int i = 1; i <= columns.getColumnCount(); i++) {
			Object value = rs.getObject(i);
			if (value == null) {
				continue;
			}
			String name = columns.getColumnLabel(i);
			row.put(name, switch (value) {
				case Timestamp time -> time.toInstant().toString();
				case UUID id when !PROPERTY.equals(name) -> id.toString();
				case java.sql.Date date -> date.toLocalDate().toString();
				case Array array -> Arrays.asList((Object[]) array.getArray());
				default -> columns.getColumnTypeName(i).startsWith("json")
						? JsonMapper.shared().readValue(rs.getString(i), Object.class) : value;
			});
		}
		return row;
	}

}
