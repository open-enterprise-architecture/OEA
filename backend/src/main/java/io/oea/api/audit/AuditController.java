package io.oea.api.audit;

import io.oea.api.generated.AuditApi;
import io.oea.api.generated.model.AuditActor;
import io.oea.api.generated.model.AuditActorType;
import io.oea.api.generated.model.AuditEvent;
import io.oea.api.generated.model.AuditEventChange;
import io.oea.api.generated.model.AuditEventPage;
import io.oea.api.generated.model.AuditEventSummary;
import io.oea.app.audit.AuditLog;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * The audit log for holders of {@code audit:read} (US-182): the events latest first, one event with its
 * changes, and the actors of the filter. The other operations of {@link AuditApi} are planned and answer 501.
 */
@RestController
public class AuditController implements AuditApi {

	private static final int DEFAULT_PAGE_SIZE = 50;

	private final AuditLog log;

	public AuditController(AuditLog log) {
		this.log = log;
	}

	@Override
	public ResponseEntity<AuditEventPage> listAuditEvents(OffsetDateTime from, OffsetDateTime to,
			String actorType, String actorRef, List<String> eventType, String category, List<String> severity,
			String outcome, Integer pageSize, String cursor) {
		AuditLog.Page page = this.log.list(principal(),
				new AuditLog.Query((from != null) ? from.toInstant() : null, (to != null) ? to.toInstant() : null,
						actorType, actorRef, eventType, category, severity,
						outcome, (pageSize != null) ? pageSize : DEFAULT_PAGE_SIZE, cursor));
		return ResponseEntity.ok(new AuditEventPage(page.items().stream().map(AuditController::summary).toList(),
				page.nextCursor()));
	}

	@Override
	public ResponseEntity<AuditEvent> getAuditEventChanges(Long id) {
		return ResponseEntity.ok(event(this.log.details(principal(), id)));
	}

	@Override
	public ResponseEntity<List<AuditActor>> searchAuditActors(String q, String actorType) {
		return ResponseEntity.ok(this.log.searchActors(q, actorType)
			.stream()
			.map((actor) -> new AuditActor(AuditActorType.fromValue(actor.type()), actor.ref(), actor.name()))
			.toList());
	}

	private static AuditEventSummary summary(AuditLog.Item item) {
		return new AuditEventSummary(item.id(), item.occurredAt().atOffset(ZoneOffset.UTC), item.eventType(),
				AuditEventSummary.CategoryEnum.fromValue(item.category()),
				AuditEventSummary.SeverityEnum.fromValue(item.severity()),
				AuditEventSummary.OutcomeEnum.fromValue(item.outcome()), AuditActorType.fromValue(item.actor().type()),
				item.changeCount())
			.actorRef(item.actor().ref())
			.actorDisplayName(item.actor().name())
			.targetType(item.targetType())
			.targetId(item.targetId())
			.targetName(item.targetName())
			.entityId((item.entityId() != null) ? item.entityId().longValue() : null);
	}

	private static AuditEvent event(AuditLog.Detail detail) {
		AuditLog.Event row = detail.event();
		AuditEvent event = new AuditEvent(row.id(), row.chainSeq(), HexFormat.of().formatHex(row.recordHash()),
				row.eventType(), AuditEvent.CategoryEnum.fromValue(row.category()),
				AuditEvent.SeverityEnum.fromValue(row.severity()), AuditEvent.OutcomeEnum.fromValue(row.outcome()),
				row.occurredAt().atOffset(ZoneOffset.UTC), AuditActorType.fromValue(row.actor().type()),
				AuditEvent.SourceEnum.fromValue(row.source()));
		event.actorRef(row.actor().ref())
			.actorDisplayName(row.actor().name())
			.agentId(uuid(row.agentId()))
			.agentLabel(row.agentLabel())
			.agentRun(row.agentRun())
			.sourceIp(row.sourceIp())
			.requestId(row.requestId())
			.targetType(row.targetType())
			.targetId(row.targetId())
			.entityId(row.entityId())
			.entityName(row.entityName())
			.details(row.details());
		event.setChanges(detail.changes().stream().map(AuditController::change).toList());
		return event;
	}

	private static AuditEventChange change(AuditLog.Change change) {
		return new AuditEventChange(change.propertyName(), change.systemField(), change.redacted())
			.propertyDefinitionId(change.propertyDefId())
			.oldValue(change.oldValue())
			.newValue(change.newValue())
			.unreadable(change.unreadable());
	}

	private static UUID uuid(String value) {
		if (value == null) {
			return null;
		}
		try {
			return UUID.fromString(value);
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
