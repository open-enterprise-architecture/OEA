package io.oea.app.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.oea.app.documentation.DocumentationChanged;
import io.oea.audit.AuditAppended;
import io.oea.audit.AuditEvent.Category;
import io.oea.audit.AuditEvent.Outcome;
import io.oea.core.diagram.DiagramUsageChanged;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Spec platform/event-stream, requirement "Stream of change hints" (design D3): what the collector keeps
 * of the audit events of a transaction, and that only a commit announces it.
 */
class ChangeCollectorTests {

	private ChangeHub hub;

	private ChangeCollector collector;

	@BeforeEach
	void start() {
		this.hub = mock(ChangeHub.class);
		this.collector = new ChangeCollector(this.hub);
		TransactionSynchronizationManager.initSynchronization();
	}

	@AfterEach
	void end() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	private static AuditAppended event(String type, Category category, Outcome outcome, String targetType,
			String targetId, Integer entityId, Map<String, Object> details) {
		return new AuditAppended(type, category, outcome, targetType, targetId, entityId, 7L, details);
	}

	private static AuditAppended entityChanged(int id) {
		return event("entity.updated", Category.CHANGE, Outcome.SUCCESS, "entity", String.valueOf(id), id, Map.of());
	}

	private void commit() {
		for (TransactionSynchronization synchronization : List
			.copyOf(TransactionSynchronizationManager.getSynchronizations())) {
			synchronization.afterCommit();
		}
	}

	private Collected committed() {
		ArgumentCaptor<Collected> captor = ArgumentCaptor.forClass(Collected.class);
		verify(this.hub).accept(captor.capture());
		return captor.getValue();
	}

	@Test
	void committedChangeIsHandedOverOnce() {
		this.collector.on(entityChanged(5));
		this.collector.on(entityChanged(6));
		this.collector.on(entityChanged(5));
		verify(this.hub, never()).accept(any());
		commit();
		assertThat(committed().entities()).containsExactly(5, 6);
		assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
	}

	@Test
	void rolledBackChangeIsNeverHandedOver() {
		this.collector.on(entityChanged(5));
		// no afterCommit: the transaction rolled back
		verify(this.hub, never()).accept(any());
	}

	@ParameterizedTest
	@CsvSource({ "entity.updated,CHANGE,FAILURE", "entity.updated,CHANGE,DENIED", "entity.updated,SECURITY,SUCCESS",
			"catalog.query-timeout,SECURITY,FAILURE", "property-override-access,SECURITY,SUCCESS",
			"entity.updated,ACCESS,SUCCESS", "entity.updated,SYSTEM,SUCCESS" })
	void eventsThatAreNoCommittedChangeAreIgnored(String type, Category category, Outcome outcome) {
		this.collector.on(event(type, category, outcome, "entity", "5", 5, Map.of()));
		commit();
		verify(this.hub, never()).accept(any());
	}

	@Test
	void visibilityEventsAreAccessChangesWhateverTheirCategory() {
		this.collector.on(event("visibility.changed", Category.SECURITY, Outcome.SUCCESS, "property-definition",
				UUID.randomUUID().toString(), null, Map.of()));
		commit();
		assertThat(committed().isAccessChanged()).isTrue();
	}

	@Test
	void failedVisibilityEventIsIgnored() {
		this.collector.on(event("visibility.changed", Category.SECURITY, Outcome.DENIED, "property-definition", "x",
				null, Map.of()));
		commit();
		verify(this.hub, never()).accept(any());
	}

	@Test
	void metamodelAndLabelEvents() {
		this.collector.on(event("metamodel.metatype-updated", Category.CHANGE, Outcome.SUCCESS,
				"metamodel-configuration", "x", null, Map.of()));
		this.collector.on(event("metamodel.labels-changed", Category.CHANGE, Outcome.SUCCESS,
				"metamodel-configuration", "x", null, Map.of("locale", "de")));
		commit();
		Collected collected = committed();
		assertThat(collected.isMetamodelUpdated()).isTrue();
		assertThat(collected.locales()).containsExactly("de");
		assertThat(collected.entities()).isEmpty();
	}

	@Test
	void labelsChangedAloneIsNoMetamodelUpdate() {
		this.collector.on(event("metamodel.labels-changed", Category.CHANGE, Outcome.SUCCESS,
				"metamodel-configuration", "x", null, Map.of("locale", "en")));
		commit();
		assertThat(committed().isMetamodelUpdated()).isFalse();
	}

	@Test
	void catalogAndDashboardEvents() {
		UUID catalog = UUID.randomUUID();
		UUID shared = UUID.randomUUID();
		UUID personal = UUID.randomUUID();
		UUID unknownScope = UUID.randomUUID();
		this.collector.on(event("catalog.columns-changed", Category.CHANGE, Outcome.SUCCESS, "catalog",
				catalog.toString(), null, Map.of()));
		this.collector.on(event("dashboard.updated", Category.CHANGE, Outcome.SUCCESS, "dashboard", shared.toString(),
				null, Map.of("scope", "instance")));
		this.collector.on(event("dashboard.deleted", Category.CHANGE, Outcome.SUCCESS, "dashboard",
				personal.toString(), null, Map.of("scope", "personal")));
		this.collector.on(event("dashboard.updated", Category.CHANGE, Outcome.SUCCESS, "dashboard",
				unknownScope.toString(), null, Map.of()));
		commit();
		Collected collected = committed();
		assertThat(collected.catalogs()).containsOnlyKeys(catalog);
		assertThat(collected.dashboards().get(shared).shared()).isTrue();
		assertThat(collected.dashboards().get(personal).shared()).isFalse();
		assertThat(collected.dashboards().get(personal).actorPersonId()).isEqualTo(7L);
		// without a scope the dashboard is read as personal: fewer people hear of it
		assertThat(collected.dashboards().get(unknownScope).shared()).isFalse();
	}

	@Test
	void documentationAndDiagramEvents() {
		UUID diagram = UUID.randomUUID();
		this.collector.on(event("documentation.chapter-updated", Category.CHANGE, Outcome.SUCCESS, "entity-document",
				"d1", null, Map.of("entityId", 42, "collectionId", "c")));
		this.collector.on(event("documentation.document-discarded", Category.CHANGE, Outcome.SUCCESS,
				"solution-document", "d2", null, Map.of("entityId", 43L)));
		this.collector.on(event("diagram.updated", Category.CHANGE, Outcome.SUCCESS, "diagram", diagram.toString(),
				null, Map.of()));
		commit();
		Collected collected = committed();
		assertThat(collected.entities()).containsExactly(42, 43);
		assertThat(collected.diagrams()).containsExactly(diagram);
	}

	@Test
	void documentEventWithoutEntityIsIgnored() {
		this.collector.on(event("documentation.chapter-updated", Category.CHANGE, Outcome.SUCCESS, "entity-document",
				"d1", null, Map.of()));
		commit();
		verify(this.hub, never()).accept(any());
	}

	@Test
	void diagramEventsThatChangeNoUsageAreIgnored() {
		this.collector.on(event("diagram.layout-saved", Category.CHANGE, Outcome.SUCCESS, "diagram",
				UUID.randomUUID().toString(), null, Map.of("added", 0, "changed", 3, "removed", 0)));
		this.collector.on(event("diagram.operation-applied", Category.CHANGE, Outcome.SUCCESS, "diagram",
				UUID.randomUUID().toString(), null, Map.of()));
		commit();
		verify(this.hub, never()).accept(any());
	}

	@Test
	void usageChangeOfDiagramsBecomesEntityHints() {
		this.collector.on(new DiagramUsageChanged(Set.of(11, 12)));
		commit();
		assertThat(committed().entities()).containsExactlyInAnyOrder(11, 12);
	}

	@Test
	void hintOfADocumentSaveBecomesAnEntityHintOrASolutionHint() {
		UUID solution = UUID.randomUUID();
		this.collector.on(new DocumentationChanged(21, null));
		this.collector.on(new DocumentationChanged(null, solution));
		commit();
		assertThat(committed().entities()).containsExactly(21);
		assertThat(committed().solutions()).containsExactly(solution);
	}

	@Test
	void hintOfADocumentSaveOutsideATransactionIsPassedOnAtOnce() {
		TransactionSynchronizationManager.clearSynchronization();
		this.collector.on(new DocumentationChanged(22, null));
		assertThat(committed().entities()).containsExactly(22);
	}

	@ParameterizedTest
	@CsvSource({ "200", "201", "202", "5000" })
	void collectorKeepsAtMostTwoHundredAndOneIdentifiers(int count) {
		IntStream.rangeClosed(1, count).forEach((id) -> this.collector.on(entityChanged(id)));
		commit();
		Collected collected = committed();
		assertThat(collected.entities()).hasSize(Math.min(count, Collected.KEEP));
		assertThat(collected.overflow()).isEqualTo(count > Collected.LIST_LIMIT);
	}

	@Test
	void failingListenerLeavesTheWriteAlone() {
		AuditAppended broken = new AuditAppended("entity.updated", Category.CHANGE, Outcome.SUCCESS, "entity", "5",
				null, 1L, null);
		// details of null would fail while reading; the listener must not throw
		this.collector.on(broken);
		this.collector.on(entityChanged(1));
		commit();
		verify(this.hub, times(1)).accept(any());
	}

	@Test
	void changeOutsideATransactionIsHandedOverAtOnce() {
		TransactionSynchronizationManager.clearSynchronization();
		this.collector.on(entityChanged(9));
		assertThat(committed().entities()).containsExactly(9);
	}


	@ParameterizedTest
	@CsvSource({ "solution.delta-added", "solution.delta-updated", "solution.delta-removed" })
	void aDeltaEventNamesTheSolutionAndTheEntityOfTheDelta(String type) {
		UUID solution = UUID.randomUUID();
		this.collector.on(event(type, Category.CHANGE, Outcome.SUCCESS, "solution", solution.toString(), null,
				Map.of("entityId", 7, "solutionId", solution.toString())));
		commit();
		assertThat(committed().solutions()).containsExactly(solution);
		assertThat(committed().deltaEntities()).containsExactly(7);
		assertThat(committed().entities()).isEmpty();
	}

	@Test
	void aDeltaNewNamesOnlyTheSolution() {
		UUID solution = UUID.randomUUID();
		this.collector.on(event("solution.delta-added", Category.CHANGE, Outcome.SUCCESS, "solution",
				solution.toString(), null, Map.of("name", "Salesforce")));
		commit();
		assertThat(committed().solutions()).containsExactly(solution);
		assertThat(committed().deltaEntities()).isEmpty();
	}

	@Test
	void aSolutionDocumentAndAPlateauGoLiveNameTheirSolutions() {
		UUID one = UUID.randomUUID();
		UUID two = UUID.randomUUID();
		UUID three = UUID.randomUUID();
		this.collector.on(event("documentation.chapter-created", Category.CHANGE, Outcome.SUCCESS, "document",
				UUID.randomUUID().toString(), null, Map.of("solutionId", one.toString(), "entityId", 4)));
		this.collector.on(event("plateau.went-live", Category.CHANGE, Outcome.SUCCESS, "plateau",
				UUID.randomUUID().toString(), null, Map.of("solutionIds", List.of(two.toString(), three.toString()))));
		commit();
		assertThat(committed().solutions()).containsExactly(one, two, three);
		assertThat(committed().entities()).containsExactly(4);
	}

	@Test
	void aRolledBackDeltaWriteNamesNoSolution() {
		UUID solution = UUID.randomUUID();
		this.collector.on(event("solution.delta-updated", Category.CHANGE, Outcome.SUCCESS, "solution",
				solution.toString(), null, Map.of("entityId", 7)));
		verify(this.hub, never()).accept(any());
	}

	@Test
	void aFailedDeltaWriteNamesNoSolution() {
		this.collector.on(event("solution.delta-updated", Category.CHANGE, Outcome.FAILURE, "solution",
				UUID.randomUUID().toString(), null, Map.of("entityId", 7)));
		commit();
		verify(this.hub, never()).accept(any());
	}

}
