package io.oea.app.live;

import io.oea.app.documentation.DocumentationChanged;
import io.oea.audit.AuditAppended;
import io.oea.audit.AuditEvent;
import io.oea.core.diagram.DiagramUsageChanged;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Takes the committed changes from the audit writer (design D3 of us-167-live-views). It listens
 * synchronously to {@link AuditAppended}, keeps successful events of category {@code change} about
 * entities, catalogs, dashboards, documents and diagrams, the {@code metamodel.*} and the {@code visibility.*}
 * events, and adds them to one collector per transaction. After the commit the collector goes to the
 * {@link ChangeHub}; after a rollback it is dropped, so a change that was rolled back is never announced.
 * The listeners catch every exception, so a failure never reaches the write.
 */
@Component
public class ChangeCollector {

	private static final Logger LOG = LoggerFactory.getLogger(ChangeCollector.class);

	private final ChangeHub hub;

	public ChangeCollector(ChangeHub hub) {
		this.hub = hub;
	}

	/** The collector of one transaction, registered as its synchronization. */
	private final class Transaction implements TransactionSynchronization {

		private final Collected collected = new Collected();

		@Override
		public void afterCommit() {
			if (!this.collected.isEmpty()) {
				ChangeCollector.this.hub.accept(this.collected);
			}
		}

		private ChangeCollector owner() {
			return ChangeCollector.this;
		}

	}

	@EventListener
	public void on(AuditAppended event) {
		try {
			boolean success = event.outcome() == AuditEvent.Outcome.SUCCESS;
			if (!success) {
				return;
			}
			String type = event.eventType();
			if (type.startsWith("visibility.") || type.equals("settings.portal-release-changed")) {
				collect((collected) -> collected.accessChanged());
			}
			else if (event.category() == AuditEvent.Category.CHANGE) {
				change(event);
			}
		}
		catch (RuntimeException ex) {
			LOG.warn("The live views could not take an audit event: {}", ex.toString());
		}
	}

	@EventListener
	public void on(DiagramUsageChanged event) {
		try {
			collect((collected) -> event.entityIds().forEach(collected::entity));
		}
		catch (RuntimeException ex) {
			LOG.warn("The live views could not take a change of diagram usage: {}", ex.toString());
		}
	}

	@EventListener
	public void on(DocumentationChanged event) {
		try {
			collect((collected) -> {
				if (event.entityId() != null) {
					collected.entity(event.entityId());
				}
				if (event.solutionId() != null) {
					collected.solution(event.solutionId());
				}
			});
		}
		catch (RuntimeException ex) {
			LOG.warn("The live views could not take a change of documentation: {}", ex.toString());
		}
	}

	private void change(AuditAppended event) {
		String type = event.eventType();
		String target = event.targetType();
		if (type.equals("metamodel.labels-changed")) {
			Object locale = event.details().get("locale");
			collect((collected) -> collected.labelsChanged((locale != null) ? locale.toString() : null));
		}
		else if (type.startsWith("metamodel.")) {
			collect((collected) -> collected.metamodelUpdated());
		}
		else if ("catalog".equals(target) && type.startsWith("catalog.")) {
			UUID id = uuid(event.targetId());
			Object scope = event.details().get("scope");
			if (id != null) {
				collect((collected) -> collected.catalog(id, event.actorPersonId(),
						(scope != null) ? scope.toString() : null));
			}
		}
		else if ("dashboard".equals(target) && type.startsWith("dashboard.")) {
			UUID id = uuid(event.targetId());
			// a missing scope is read as personal: fewer people hear of it
			boolean shared = "instance".equals(String.valueOf(event.details().get("scope")));
			if (id != null) {
				collect((collected) -> collected.dashboard(id, event.actorPersonId(), shared));
			}
		}
		else if (type.equals("diagram.updated") || type.equals("diagram.deleted") || type.equals("diagram.restored")) {
			UUID id = uuid(event.targetId());
			if (id != null) {
				collect((collected) -> collected.diagram(id));
			}
		}
		else if ("solution".equals(target) && type.startsWith("solution.")) {
			// a solution, its deltas, its go-live; a delta also names the other solutions with a delta of the entity (D5)
			UUID id = uuid(event.targetId());
			Object entityId = type.startsWith("solution.delta-") ? event.details().get("entityId") : null;
			if (id != null) {
				collect((collected) -> {
					collected.solution(id);
					if (entityId instanceof Number number) {
						collected.deltaEntity(number.intValue());
					}
				});
			}
		}
		else if ("plateau.went-live".equals(type)) {
			Object ids = event.details().get("solutionIds");
			if (ids instanceof java.util.Collection<?> list) {
				collect((collected) -> list.forEach((item) -> {
					UUID id = uuid(String.valueOf(item));
					if (id != null) {
						collected.solution(id);
					}
				}));
			}
		}
		else if (type.startsWith("documentation.")) {
			// the documentation of an entity, in the repository or in a solution (design D3)
			Object solutionId = event.details().get("solutionId");
			UUID solution = (solutionId != null) ? uuid(solutionId.toString()) : null;
			if (solution != null) {
				collect((collected) -> collected.solution(solution));
			}
			Object entityId = event.details().get("entityId");
			if (entityId instanceof Number number) {
				collect((collected) -> collected.entity(number.intValue()));
			}
		}
		else if (event.entityId() != null) {
			collect((collected) -> collected.entity(event.entityId()));
		}
		else if ("entity".equals(target) && event.targetId() != null) {
			try {
				int id = Integer.parseInt(event.targetId());
				collect((collected) -> collected.entity(id));
			}
			catch (NumberFormatException ex) {
				// not an entity number: nothing to announce
			}
		}
	}

	private static UUID uuid(String text) {
		try {
			return (text != null) ? UUID.fromString(text) : null;
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	/** Adds to the collector of the current transaction, or hands over at once outside a transaction. */
	private void collect(Consumer<Collected> add) {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			Collected single = new Collected();
			add.accept(single);
			if (!single.isEmpty()) {
				this.hub.accept(single);
			}
			return;
		}
		// found among the synchronizations, which a new transaction (REQUIRES_NEW) starts without
		for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
			if (synchronization instanceof Transaction transaction && transaction.owner() == this) {
				add.accept(transaction.collected);
				return;
			}
		}
		Transaction transaction = new Transaction();
		TransactionSynchronizationManager.registerSynchronization(transaction);
		add.accept(transaction.collected);
	}

}
