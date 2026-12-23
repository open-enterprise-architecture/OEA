package io.oea.audit;

import java.util.Map;

/**
 * Application event the {@link AuditWriter} publishes in the writing thread for every audit event it
 * appends (design D3 of us-167-live-views). {@code audit} does not depend on {@code app}: the live views
 * listen for this event and learn from it which objects changed. It carries what the audit event
 * carries, in flat form; the listener decides what to keep.
 *
 * @param eventType stable event name
 * @param category event category
 * @param outcome outcome
 * @param targetType target type of the event, or {@code null}
 * @param targetId target key of the event, or {@code null}
 * @param entityId the entity the event is about ({@code EntityTarget}), or {@code null}
 * @param actorPersonId the person who acted, or {@code null} for other actors
 * @param details event-type-specific supplement
 */
public record AuditAppended(String eventType, AuditEvent.Category category, AuditEvent.Outcome outcome,
		String targetType, String targetId, Integer entityId, Long actorPersonId, Map<String, Object> details) {

	static AuditAppended of(AuditEvent event, Integer entityId) {
		return new AuditAppended(event.eventType(), event.category(), event.outcome(), event.targetType(),
				event.targetId(), entityId, event.actor().personId(), event.details());
	}

}
