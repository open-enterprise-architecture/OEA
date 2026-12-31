package io.oea.testsupport.audit;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Audit events with a chosen time, actor and target, written as the runtime role writes them: the
 * trigger of the chain sets the chain columns. For tests of the audit log (US-182).
 */
public final class AuditEvents {

	private final JdbcTemplate jdbc;

	private final String type;

	private String category = "change";

	private String severity = "info";

	private String outcome = "success";

	private String actorType = "system";

	private Long personId;

	private UUID adminId;

	private Instant at;

	private String targetType;

	private String targetId;

	private Integer entityId;

	private String entityName;

	private String details;

	private String sourceIp;

	private AuditEvents(JdbcTemplate jdbc, String type) {
		this.jdbc = jdbc;
		this.type = type;
	}

	public static AuditEvents event(JdbcTemplate jdbc, String type) {
		return new AuditEvents(jdbc, type);
	}

	public AuditEvents category(String category) {
		this.category = category;
		return this;
	}

	public AuditEvents severity(String severity) {
		this.severity = severity;
		return this;
	}

	public AuditEvents outcome(String outcome) {
		this.outcome = outcome;
		return this;
	}

	public AuditEvents person(long personId) {
		this.actorType = "person";
		this.personId = personId;
		return this;
	}

	public AuditEvents serviceAccount(long personId) {
		this.actorType = "service-account";
		this.personId = personId;
		return this;
	}

	public AuditEvents admin(UUID adminId) {
		this.actorType = "system-admin-account";
		this.adminId = adminId;
		return this;
	}

	public AuditEvents actorType(String actorType) {
		this.actorType = actorType;
		return this;
	}

	public AuditEvents at(Instant at) {
		this.at = at;
		return this;
	}

	public AuditEvents target(String targetType, String targetId) {
		this.targetType = targetType;
		this.targetId = targetId;
		return this;
	}

	public AuditEvents entity(int entityId, String entityName) {
		this.entityId = entityId;
		this.entityName = entityName;
		return this;
	}

	public AuditEvents details(String json) {
		this.details = json;
		return this;
	}

	public AuditEvents sourceIp(String sourceIp) {
		this.sourceIp = sourceIp;
		return this;
	}

	/** Writes the event and returns its ID. */
	public long insert() {
		Instant time = (this.at != null) ? this.at : Instant.now();
		return this.jdbc.queryForObject("""
				INSERT INTO audit.events (event_type, event_category, severity, outcome, source, source_ip, actor_type,
				    actor_person_id, actor_admin_id, target_type, target_id, entity_id, entity_name, details, occurred_at,
				    chain_seq, hash_version, prev_hash, record_hash)
				VALUES (?, ?, ?, ?, 'API', ?::inet, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, 0, 0, ''::bytea, ''::bytea)
				RETURNING id""", Long.class, this.type, this.category, this.severity, this.outcome, this.sourceIp,
				this.actorType, this.personId, this.adminId, this.targetType, this.targetId, this.entityId,
				this.entityName, this.details, Timestamp.from(time));
	}

}
