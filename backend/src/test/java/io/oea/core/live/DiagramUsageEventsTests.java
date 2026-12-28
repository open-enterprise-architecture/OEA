package io.oea.core.live;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.TestcontainersConfiguration;
import io.oea.core.diagram.DiagramEdgeStore;
import io.oea.core.diagram.DiagramEdgeStore.EdgeWrite;
import io.oea.core.diagram.DiagramShapeStore;
import io.oea.core.diagram.DiagramShapeStore.IndexedShape;
import io.oea.core.diagram.DiagramShapeStore.ShapeWrite;
import io.oea.core.diagram.DiagramUsageChanged;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spec platform/live-views and platform/event-stream, design D3 of us-167-live-views: a diagram that starts or
 * stops showing an entity or a connection publishes the usage change; a move or a resize does not (it would
 * flood the views while a diagram is co-edited); no more than 201 identifiers are carried.
 */
@SpringBootTest
@Import({ TestcontainersConfiguration.class, DiagramUsageEventsTests.Recording.class })
class DiagramUsageEventsTests {

	@Autowired
	private DiagramShapeStore shapes;

	@Autowired
	private DiagramEdgeStore edges;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private Recording recording;

	private UUID diagram;

	private UUID type;

	private Long person;

	@BeforeEach
	void fixtures() {
		this.recording.events.clear();
		this.diagram = CollaborationFixtures.diagram(this.jdbc);
		this.person = this.jdbc.queryForObject("INSERT INTO persons (name, email, status) VALUES ('P', ?, 'active') RETURNING id",
				Long.class, "p-" + UUID.randomUUID() + "@example.org");
		this.type = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, "Usage Type " + UUID.randomUUID());
	}

	private int entity() {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, description, is_logical, version, created_by)
				VALUES (?, 'E', '', false, 1, ?) RETURNING id""", Integer.class, this.type, this.person);
	}

	private ShapeWrite shape(UUID id, int entityId, int x) {
		return new ShapeWrite(id, entityId, BigDecimal.valueOf(x), BigDecimal.ZERO, BigDecimal.valueOf(100),
				BigDecimal.valueOf(50), null, false, "horizontal");
	}

	private void replace(List<ShapeWrite> writes) {
		this.transactions.executeWithoutResult((status) -> this.shapes.replace(this.diagram, writes));
	}

	private Set<Integer> published() {
		java.util.Set<Integer> ids = new java.util.LinkedHashSet<>();
		this.recording.events.forEach((event) -> ids.addAll(event.entityIds()));
		return ids;
	}

	@Test
	void addedShapeAnnouncesItsEntityAndAMoveDoesNot() {
		int a = entity();
		UUID shape = UUID.randomUUID();
		replace(List.of(shape(shape, a, 0)));
		assertThat(published()).containsExactly(a);
		this.recording.events.clear();
		replace(List.of(shape(shape, a, 10)));
		assertThat(this.recording.events).isEmpty();
	}

	@Test
	void resizeAndDrawingOrderAnnounceNothing() {
		int a = entity();
		int b = entity();
		UUID sa = UUID.randomUUID();
		UUID sb = UUID.randomUUID();
		replace(List.of(shape(sa, a, 0), shape(sb, b, 0)));
		this.recording.events.clear();
		replace(List.of(
				new ShapeWrite(sb, b, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(300), BigDecimal.valueOf(80),
						null, false, "horizontal"),
				shape(sa, a, 5)));
		assertThat(this.recording.events).isEmpty();
	}

	@Test
	void removedShapeAndAShapeOfAnotherEntityAreAnnounced() {
		int a = entity();
		int b = entity();
		UUID keep = UUID.randomUUID();
		UUID gone = UUID.randomUUID();
		replace(List.of(shape(keep, a, 0), shape(gone, b, 0)));
		this.recording.events.clear();
		replace(List.of(shape(keep, a, 0)));
		assertThat(published()).containsExactly(b);
		this.recording.events.clear();
		// the same shape now shows another entity: both are concerned
		replace(List.of(shape(keep, b, 0)));
		assertThat(published()).containsExactlyInAnyOrder(a, b);
	}

	@Test
	void collaborationOperationsAnnounceOnlyWhatStartsOrStopsBeingShown() {
		int a = entity();
		int b = entity();
		UUID sa = UUID.randomUUID();
		UUID sb = UUID.randomUUID();
		this.transactions.executeWithoutResult((status) -> this.shapes.writeChanges(this.diagram, List.of(),
				List.of(new IndexedShape(0, shape(sa, a, 0)), new IndexedShape(1, shape(sb, b, 0)))));
		assertThat(published()).containsExactlyInAnyOrder(a, b);
		this.recording.events.clear();
		this.transactions.executeWithoutResult((status) -> this.shapes.writeChanges(this.diagram, List.of(),
				List.of(new IndexedShape(0, shape(sa, a, 40)))));
		assertThat(this.recording.events).as("a move").isEmpty();
		this.transactions.executeWithoutResult((status) -> this.shapes.writeChanges(this.diagram, List.of(sb), List.of()));
		assertThat(published()).containsExactly(b);
	}

	@ParameterizedTest
	@CsvSource({ "1,1", "200,200", "201,201", "250,201" })
	void theEventCarriesAtMostTwoHundredAndOneIdentifiers(int count, int carried) {
		List<ShapeWrite> writes = new ArrayList<>();
		IntStream.range(0, count).forEach((i) -> writes.add(shape(UUID.randomUUID(), entity(), i)));
		replace(writes);
		assertThat(published()).hasSize(carried);
	}

	@Test
	void edgeOfAConnectionIsAnnouncedWhenItIsAddedAndRemovedButNotWhenItsBendsChange() {
		int a = entity();
		int b = entity();
		int connection = entity();
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				connection, a, b);
		UUID sa = UUID.randomUUID();
		UUID sb = UUID.randomUUID();
		replace(List.of(shape(sa, a, 0), shape(sb, b, 200)));
		this.recording.events.clear();
		UUID edge = UUID.randomUUID();
		this.transactions.executeWithoutResult((status) -> this.edges.upsert(this.diagram,
				List.of(new EdgeWrite(edge, connection, sa, sb, List.of(), "straight"))));
		assertThat(published()).containsExactly(connection);
		this.recording.events.clear();
		this.transactions.executeWithoutResult((status) -> this.edges.upsert(this.diagram, List.of(new EdgeWrite(edge,
				connection, sa, sb, List.of(new DiagramEdgeStore.Point(BigDecimal.TEN, BigDecimal.TEN)), "straight"))));
		assertThat(this.recording.events).as("bend points").isEmpty();
		this.transactions.executeWithoutResult((status) -> this.edges.delete(this.diagram, List.of(edge)));
		assertThat(published()).containsExactly(connection);
	}

	@Test
	void removedShapeAnnouncesTheConnectionsThatLoseTheirEdges() {
		int a = entity();
		int b = entity();
		int connection = entity();
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				connection, a, b);
		UUID sa = UUID.randomUUID();
		UUID sb = UUID.randomUUID();
		replace(List.of(shape(sa, a, 0), shape(sb, b, 200)));
		this.transactions.executeWithoutResult((status) -> this.edges.upsert(this.diagram,
				List.of(new EdgeWrite(UUID.randomUUID(), connection, sa, sb, List.of(), "straight"))));
		this.recording.events.clear();
		this.transactions.executeWithoutResult((status) -> this.shapes.writeChanges(this.diagram, List.of(sa), List.of()));
		assertThat(published()).containsExactlyInAnyOrder(a, connection);
	}

	@Test
	void rolledBackWriteIsNotKeptByTheCollectorButTheEventIsPublished() {
		// the store publishes inside the transaction; the collector of the live views drops it on rollback
		int a = entity();
		this.transactions.executeWithoutResult((status) -> {
			this.shapes.replace(this.diagram, List.of(shape(UUID.randomUUID(), a, 0)));
			status.setRollbackOnly();
		});
		assertThat(published()).containsExactly(a);
	}

	@Component
	static class Recording {

		final List<DiagramUsageChanged> events = new CopyOnWriteArrayList<>();

		@EventListener
		void on(DiagramUsageChanged event) {
			this.events.add(event);
		}

	}

}
