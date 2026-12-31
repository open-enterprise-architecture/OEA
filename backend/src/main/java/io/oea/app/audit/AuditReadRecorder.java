package io.oea.app.audit;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.audit.AuditLogStore;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Records that the audit log is read (design D4 of us-182-read-audit-log): once per session, for a
 * service account once per access token. The mark on the session or token and the event are written
 * in one transaction that commits before the read starts; a failure writes neither, so the next read
 * records again.
 */
@Component
public class AuditReadRecorder {

	/** The event type of a recorded read. */
	public static final String EVENT_TYPE = "audit.read";

	private final AuditLogStore store;

	private final AuditWriter audit;

	private final TransactionTemplate transactions;

	private final Clock clock;

	public AuditReadRecorder(AuditLogStore store, AuditWriter audit, PlatformTransactionManager transactionManager,
			Clock clock) {
		this.store = store;
		this.audit = audit;
		this.transactions = new TransactionTemplate(transactionManager);
		this.clock = clock;
	}

	/** Records the read unless the session or the access token of the principal has recorded one. */
	public void record(OeaPrincipal principal) {
		this.transactions.executeWithoutResult((status) -> {
			// the mark is updated first and the event appended after it: the lock order is session row, then chain head
			boolean first;
			if (principal.sessionId() != null) {
				first = this.store.markSessionRead(principal.sessionId(), now());
			}
			else if (principal.accessTokenId() != null) {
				first = this.store.markTokenRead(principal.accessTokenId(), now());
			}
			else {
				first = true; // no session to mark: record every read rather than none
			}
			if (first) {
				this.audit.append(new AuditEvent(EVENT_TYPE, AuditEvent.Category.ACCESS, AuditEvent.Severity.INFO,
						AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "audit-log", null,
						Map.of()));
			}
		});
	}

	private java.time.Instant now() {
		return this.clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
