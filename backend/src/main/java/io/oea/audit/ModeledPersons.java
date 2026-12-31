package io.oea.audit;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The one rule for "modeled person" in the audit trail (design D7 of us-182-read-audit-log, ADR-033 section 3,
 * REQ-189): an entity whose metatype is the configured person metatype of the instance or is named "person". The audit
 * trail is append-only and must not hold the name of such an entity: {@link AuditWriter} applies this rule to every
 * event about an entity, to the changes of the field {@code name} and to the details that name an entity, so that a
 * writer cannot forget it. The name stays in the entity history of the application tables.
 */
@Component
public class ModeledPersons {

	/** The system field of the name; its values are not recorded for a modeled person. */
	static final String NAME_FIELD = "name";

	private static final String PERSON_METATYPE = """
			(lower(m.name) = 'person' OR m.id = (SELECT person_metatype_id FROM visibility_settings WHERE id = 1))""";

	private final JdbcTemplate jdbc;

	public ModeledPersons(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Whether the metatype is the one of modeled persons. */
	public boolean isPerson(UUID metatypeId) {
		return metatypeId != null && Boolean.TRUE.equals(this.jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM metatypes m WHERE m.id = ? AND " + PERSON_METATYPE + ")", Boolean.class,
				metatypeId));
	}

	/** The ones of the entities that are modeled persons. */
	public Set<Integer> personsAmong(Collection<Integer> entityIds) {
		if (entityIds.isEmpty()) {
			return Set.of();
		}
		return Set.copyOf(this.jdbc.queryForList("""
				SELECT e.id FROM entities e JOIN metatypes m ON m.id = e.metatype_id
				WHERE e.id = ANY (?) AND\s""" + PERSON_METATYPE, Integer.class,
				(Object) entityIds.stream().distinct().toArray(Integer[]::new)));
	}

	/** Whether the details of an event name a modeled person: by its metatype or by its entity. */
	boolean namesPerson(Map<String, Object> details) {
		if (details.get("metatypeId") instanceof String metatype) {
			try {
				return isPerson(UUID.fromString(metatype));
			}
			catch (IllegalArgumentException ex) {
				return false;
			}
		}
		return details.get("entityId") instanceof Number entity && !personsAmong(List.of(entity.intValue())).isEmpty();
	}

	/** The details without the keys that hold the name of an entity. */
	static Map<String, Object> withoutNames(Map<String, Object> details) {
		if (!details.containsKey("name") && !details.containsKey("subjectName")) {
			return details;
		}
		Map<String, Object> kept = new HashMap<>(details);
		kept.remove("name");
		kept.remove("subjectName");
		return kept;
	}

	/** The changes with the values of the name removed; the change itself stays. */
	static List<AuditEvent.Change> withoutNames(List<AuditEvent.Change> changes) {
		return changes.stream()
			.map((change) -> (change.systemField() && NAME_FIELD.equals(change.propertyName()))
					? new AuditEvent.Change(change.propertyDefId(), change.propertyName(), true, null, null) : change)
			.toList();
	}

	/** The event with details that hold no name of an entity. */
	static AuditEvent withoutNames(AuditEvent event) {
		Map<String, Object> details = withoutNames(event.details());
		return (details == event.details()) ? event
				: new AuditEvent(event.eventType(), event.category(), event.severity(), event.outcome(), event.source(),
						event.actor(), event.targetType(), event.targetId(), details);
	}

}
