package io.oea.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.TestcontainersConfiguration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spec platform/event-stream (design D3 of us-167-live-views): the audit writer publishes one application
 * event per appended audit event, on every append path, and a failing listener never reaches the write.
 */
@SpringBootTest
@Import({ TestcontainersConfiguration.class, AuditAppendedTests.Recording.class })
class AuditAppendedTests {

	@Autowired
	private AuditWriter writer;

	@Autowired
	private Recording recording;

	@Autowired
	private TransactionTemplate transactions;

	@BeforeEach
	void clear() {
		this.recording.events.clear();
		this.recording.failing.set(false);
	}

	private static AuditEvent event(String type, String targetType, String targetId) {
		return new AuditEvent(type, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS,
				AuditEvent.Source.API, new AuditEvent.Actor("person", 7L, null), targetType, targetId,
				Map.of("scope", "instance"));
	}

	@Test
	void appendPublishesOneEventWithWhatTheAuditEventCarries() {
		this.writer.append(event("catalog.created", "catalog", "c1"));
		assertThat(this.recording.events).hasSize(1);
		AuditAppended published = this.recording.events.get(0);
		assertThat(published.eventType()).isEqualTo("catalog.created");
		assertThat(published.category()).isEqualTo(AuditEvent.Category.CHANGE);
		assertThat(published.outcome()).isEqualTo(AuditEvent.Outcome.SUCCESS);
		assertThat(published.targetType()).isEqualTo("catalog");
		assertThat(published.targetId()).isEqualTo("c1");
		assertThat(published.actorPersonId()).isEqualTo(7L);
		assertThat(published.details()).containsEntry("scope", "instance");
		assertThat(published.entityId()).isNull();
	}

	@Test
	void appendOfAnEntityEventCarriesTheEntityId() {
		this.writer.append(event("entity.updated", "entity", "42"), new AuditEvent.EntityTarget(42, "SAP"),
				AuditEvent.Agent.NONE, List.of());
		assertThat(this.recording.events).hasSize(1);
		assertThat(this.recording.events.get(0).entityId()).isEqualTo(42);
	}

	@Test
	void appendAllPublishesOneEventPerAuditEvent() {
		this.writer.appendAll(List.of(
				new AuditWriter.EntityEvent(event("entity.created", "entity", "1"), new AuditEvent.EntityTarget(1, "A"),
						AuditEvent.Agent.NONE, List.of()),
				new AuditWriter.EntityEvent(event("entity.created", "entity", "2"), new AuditEvent.EntityTarget(2, "B"),
						AuditEvent.Agent.NONE, List.of()),
				new AuditWriter.EntityEvent(event("entity.created", "entity", "3"), new AuditEvent.EntityTarget(3, "C"),
						AuditEvent.Agent.NONE, List.of())));
		assertThat(this.recording.events).extracting(AuditAppended::entityId).containsExactly(1, 2, 3);
	}

	@Test
	void appendIndependentlyPublishesOneEventInItsOwnTransaction() {
		this.writer.appendIndependently(event("catalog.columns-changed", "catalog", "c2"));
		this.writer.appendIndependently(event("catalog.columns-changed", "catalog", "c3"), "127.0.0.1");
		assertThat(this.recording.events).extracting(AuditAppended::targetId).containsExactly("c2", "c3");
	}

	@Test
	void everyAppendInATransactionIsPublishedOnce() {
		this.transactions.executeWithoutResult((status) -> {
			this.writer.append(event("dashboard.updated", "dashboard", "d1"));
			this.writer.append(event("dashboard.updated", "dashboard", "d1"));
		});
		assertThat(this.recording.events).hasSize(2);
	}

	@Test
	void failingListenerLeavesTheWriteCommitted() {
		this.recording.failing.set(true);
		AppendedLink link = this.writer.append(event("catalog.created", "catalog", "c9"));
		assertThat(link.id()).isPositive();
	}

	@org.springframework.stereotype.Component
	static class Recording {

		final List<AuditAppended> events = new CopyOnWriteArrayList<>();

		final AtomicBoolean failing = new AtomicBoolean();

		@EventListener
		void on(AuditAppended event) {
			if (this.failing.get()) {
				throw new IllegalStateException("listener failed");
			}
			this.events.add(event);
		}

	}

}
