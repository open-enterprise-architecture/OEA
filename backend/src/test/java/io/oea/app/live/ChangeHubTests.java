package io.oea.app.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.oea.app.live.LiveFixtures.Recorder;
import io.oea.core.live.LiveStore;
import io.oea.core.live.LiveStore.CatalogOwner;
import io.oea.core.live.LiveStore.EntityHint;
import io.oea.testsupport.time.MutableClock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

/**
 * Spec platform/event-stream (design D2, D3): batches of 500 ms, the limit of 200 identifiers, the
 * recipients and that an event holds identifiers only.
 */
class ChangeHubTests {

	private static final UUID TYPE = UUID.randomUUID();

	private static final Set<String> READER = Set.of("entity:read");

	private MutableClock clock;

	private LiveStore store;

	private io.oea.core.portal.PortalReleaseStore releases;

	private io.oea.core.solution.DeltaStore deltas;

	private EventStreams streams;

	private ChangeHub hub;

	private final Map<Integer, EntityHint> entities = new HashMap<>();

	private final Map<UUID, CatalogOwner> catalogs = new HashMap<>();

	@BeforeEach
	void start() {
		this.clock = new MutableClock();
		this.store = mock(LiveStore.class);
		when(this.store.entities(anyCollection())).thenAnswer((call) -> {
			Map<Integer, EntityHint> found = new HashMap<>();
			for (Object id : (java.util.Collection<?>) call.getArgument(0)) {
				found.put((Integer) id, this.entities.getOrDefault(id, hint((Integer) id)));
			}
			return found;
		});
		when(this.store.catalogs(anyCollection())).thenAnswer((call) -> {
			Map<UUID, CatalogOwner> found = new HashMap<>();
			for (Object id : (java.util.Collection<?>) call.getArgument(0)) {
				if (this.catalogs.containsKey(id)) {
					found.put((UUID) id, this.catalogs.get(id));
				}
			}
			return found;
		});
		this.streams = LiveFixtures.registry(this.clock, 100);
		this.deltas = mock(io.oea.core.solution.DeltaStore.class);
		this.releases = mock(io.oea.core.portal.PortalReleaseStore.class);
		when(this.releases.get()).thenReturn(new io.oea.core.portal.PortalReleaseStore.Release(true, false, 1));
		this.hub = new ChangeHub(this.streams, this.store, this.deltas, this.releases, this.clock, Runnable::run);
	}

	private static EntityHint hint(int id) {
		return new EntityHint(id, TYPE, null, null, null, null);
	}

	private Recorder open(long person, Set<String> permissions) {
		Recorder out = new Recorder();
		LiveFixtures.open(this.streams, LiveFixtures.person(person), permissions, out);
		return out;
	}

	private static Collected entity(int... ids) {
		Collected collected = new Collected();
		for (int id : ids) {
			collected.entity(id);
		}
		return collected;
	}

	private void windowEnds() {
		this.clock.advance(ChangeHub.WINDOW);
		this.hub.tick();
	}

	@Test
	void changesWithinTheWindowGoOutInOneEvent() {
		Recorder reader = open(1, READER);
		this.hub.accept(entity(1));
		this.clock.advance(Duration.ofMillis(499));
		this.hub.accept(entity(2));
		this.hub.tick();
		assertThat(reader.events("changes")).isEmpty();
		this.clock.advance(Duration.ofMillis(1));
		this.hub.tick();
		assertThat(reader.events("changes")).hasSize(1);
		assertThat(reader.events("changes").get(0).path("entities")).hasSize(2);
	}

	@Test
	void changeAtTheEndOfTheWindowStartsTheNextOne() {
		Recorder reader = open(1, READER);
		this.hub.accept(entity(1));
		this.clock.advance(ChangeHub.WINDOW);
		this.hub.accept(entity(2));
		assertThat(reader.events("changes")).hasSize(1);
		assertThat(reader.events("changes").get(0).path("entities")).hasSize(1);
		windowEnds();
		assertThat(reader.events("changes")).hasSize(2);
		assertThat(reader.events("changes").get(1).path("entities").get(0).path("id").asInt()).isEqualTo(2);
	}

	@ParameterizedTest
	@CsvSource({ "1,1,false", "199,199,false", "200,200,false", "201,0,true", "5000,0,true" })
	void moreThanTwoHundredEntitiesAreReplacedByTheMarkAll(int count, int listed, boolean all) {
		Recorder reader = open(1, READER);
		Collected collected = new Collected();
		IntStream.rangeClosed(1, count).forEach(collected::entity);
		this.hub.accept(collected);
		windowEnds();
		JsonNode event = reader.events("changes").get(0);
		assertThat(event.path("entities")).hasSize(listed);
		assertThat(event.path("all").asBoolean()).isEqualTo(all);
	}

	@ParameterizedTest
	@CsvSource({ "200,false", "201,true" })
	void catalogsAndDashboardsHaveTheirOwnLimitOfTwoHundred(int count, boolean all) {
		Recorder reader = open(1, READER);
		Collected collected = new Collected();
		IntStream.range(0, count).forEach((i) -> collected.dashboard(UUID.randomUUID(), 1L, true));
		this.hub.accept(collected);
		windowEnds();
		assertThat(reader.events("changes").get(0).path("all").asBoolean()).isEqualTo(all);
		assertThat(reader.events("changes").get(0).path("dashboards")).hasSize(all ? 0 : count);
	}

	@Test
	void entityHintGoesToHoldersOfEntityReadOrPortalReadOnly() {
		Recorder client = open(1, Set.of("entity:read"));
		Recorder portal = open(2, Set.of("portal:read"));
		Recorder neither = open(3, Set.of("catalog:manage"));
		this.hub.accept(entity(7));
		windowEnds();
		assertThat(client.events("changes")).hasSize(1);
		assertThat(portal.events("changes")).hasSize(1);
		assertThat(neither.events()).isEmpty();
	}

	// us-186-portal-release, design D4
	@Test
	void withoutTheReleaseAReaderOfThePortalAloneHearsNothing() {
		when(this.releases.get()).thenReturn(new io.oea.core.portal.PortalReleaseStore.Release(false, false, 2));
		Recorder portal = open(1, Set.of("portal:read"));
		Recorder both = open(2, Set.of("portal:read", "entity:read"));
		this.hub.accept(entity(7));
		windowEnds();
		assertThat(portal.events("changes")).isEmpty();
		assertThat(both.events("changes")).hasSize(1);
	}

	@Test
	void connectionHintListsBothEndsWithTheirTypes() {
		UUID sourceType = UUID.randomUUID();
		UUID targetType = UUID.randomUUID();
		this.entities.put(30, new EntityHint(30, TYPE, 10, sourceType, 11, targetType));
		Recorder reader = open(1, READER);
		this.hub.accept(entity(30));
		windowEnds();
		JsonNode listed = reader.events("changes").get(0).path("entities");
		assertThat(listed).hasSize(3);
		Map<Integer, String> types = new HashMap<>();
		listed.forEach((item) -> types.put(item.path("id").asInt(), item.path("metatypeId").asString()));
		assertThat(types).containsEntry(30, TYPE.toString())
			.containsEntry(10, sourceType.toString())
			.containsEntry(11, targetType.toString());
	}

	@Test
	void connectionWithManyEndsExceedsTheLimitThroughItsEnds() {
		for (int i = 0; i < 100; i++) {
			this.entities.put(1000 + i, new EntityHint(1000 + i, TYPE, 2000 + 2 * i, TYPE, 2001 + 2 * i, TYPE));
		}
		Recorder reader = open(1, READER);
		Collected collected = new Collected();
		IntStream.range(0, 100).forEach((i) -> collected.entity(1000 + i));
		this.hub.accept(collected);
		windowEnds();
		assertThat(reader.events("changes").get(0).path("all").asBoolean()).isTrue();
	}

	@Test
	void personalCatalogGoesToItsOwnerOnly() {
		UUID catalog = UUID.randomUUID();
		this.catalogs.put(catalog, new CatalogOwner("personal", 5));
		Recorder owner = open(5, READER);
		Recorder other = open(6, READER);
		Recorder admin = open(7, Set.of("entity:read", "settings:manage", "system:admin"));
		Collected collected = new Collected();
		collected.catalog(catalog, 5L, null);
		this.hub.accept(collected);
		windowEnds();
		assertThat(owner.events("changes").get(0).path("catalogs")).hasSize(1);
		assertThat(other.events()).isEmpty();
		assertThat(admin.events()).isEmpty();
	}

	@Test
	void sharedCatalogGoesToEveryReader() {
		UUID catalog = UUID.randomUUID();
		this.catalogs.put(catalog, new CatalogOwner("instance", 5));
		Recorder owner = open(5, READER);
		Recorder other = open(6, Set.of("portal:read"));
		Recorder none = open(7, Set.of("catalog:manage"));
		Collected collected = new Collected();
		collected.catalog(catalog, 5L, null);
		this.hub.accept(collected);
		windowEnds();
		assertThat(owner.events("changes")).hasSize(1);
		assertThat(other.events("changes")).hasSize(1);
		assertThat(none.events()).isEmpty();
	}

	@Test
	void personalDashboardGoesToItsOwnerAndToHoldersOfSettingsManage() {
		UUID dashboard = UUID.randomUUID();
		Recorder owner = open(5, READER);
		Recorder manager = open(6, Set.of("entity:read", "settings:manage"));
		Recorder other = open(7, READER);
		Collected collected = new Collected();
		collected.dashboard(dashboard, 5L, false);
		this.hub.accept(collected);
		windowEnds();
		assertThat(owner.events("changes").get(0).path("dashboards")).hasSize(1);
		assertThat(manager.events("changes").get(0).path("dashboards")).hasSize(1);
		assertThat(other.events()).isEmpty();
	}

	@Test
	void deletedDashboardsReachTheSamePersonsAsBefore() {
		UUID personal = UUID.randomUUID();
		UUID shared = UUID.randomUUID();
		Recorder owner = open(5, READER);
		Recorder other = open(7, READER);
		Collected collected = new Collected();
		// the scope comes from the details of the deletion event: no row is left to read
		collected.dashboard(personal, 5L, false);
		collected.dashboard(shared, 5L, true);
		this.hub.accept(collected);
		windowEnds();
		assertThat(owner.events("changes").get(0).path("dashboards")).hasSize(2);
		assertThat(other.events("changes").get(0).path("dashboards")).hasSize(1);
		assertThat(other.events("changes").get(0).path("dashboards").get(0).asString()).isEqualTo(shared.toString());
	}

	@Test
	void signalsGoToEveryStream() {
		Recorder reader = open(1, READER);
		Recorder nobody = open(2, Set.of());
		Collected collected = new Collected();
		collected.metamodelUpdated();
		collected.accessChanged();
		collected.labelsChanged("de");
		this.hub.accept(collected);
		windowEnds();
		for (Recorder out : new Recorder[] { reader, nobody }) {
			assertThat(out.events("metamodel_updated")).hasSize(1);
			assertThat(out.events("access_changed")).hasSize(1);
			assertThat(out.events("i18n_invalidated")).hasSize(1);
			assertThat(out.events("i18n_invalidated").get(0).path("locale").asString()).isEqualTo("de");
		}
		assertThat(nobody.events("changes")).isEmpty();
	}

	@Test
	void eventsCarryIdentifiersOnly() {
		Recorder reader = open(1, READER);
		Collected collected = new Collected();
		collected.entity(9);
		collected.catalog(UUID.randomUUID(), 1L, "instance");
		collected.dashboard(UUID.randomUUID(), 1L, true);
		this.hub.accept(collected);
		windowEnds();
		JsonNode event = reader.events("changes").get(0);
		assertThat(event.propertyNames()).containsExactlyInAnyOrder("type", "entities", "catalogs", "dashboards",
				"solutions", "all");
		assertThat(event.path("entities").get(0).propertyNames()).containsExactlyInAnyOrder("id", "metatypeId");
	}

	@Test
	void permissionsOfTheSweepDecideTheRecipients() {
		Recorder out = new Recorder();
		EventStream stream = LiveFixtures.open(this.streams, LiveFixtures.person(1), READER, out);
		this.hub.accept(entity(1));
		windowEnds();
		assertThat(out.events("changes")).hasSize(1);
		stream.permissions(Set.of());
		this.hub.accept(entity(2));
		windowEnds();
		assertThat(out.events("changes")).hasSize(1);
	}

	@Test
	void everythingFailingInTheStoreLeavesTheHubWorking() {
		when(this.store.entities(anyCollection())).thenThrow(new IllegalStateException("database down"));
		Recorder reader = open(1, READER);
		this.hub.accept(entity(1));
		windowEnds();
		assertThat(reader.events()).isEmpty();
		org.mockito.Mockito.doReturn(Map.of(2, hint(2))).when(this.store).entities(anyCollection());
		this.hub.accept(entity(2));
		windowEnds();
		assertThat(reader.events("changes")).hasSize(1);
	}


	// Hints for solutions (design D5 of us-168-presence-and-concurrent-editing)

	@ParameterizedTest
	@CsvSource({ "1,1,false", "200,200,false", "201,0,true" })
	void aHolderOfEntityReadIsToldAtMostTwoHundredSolutionsAndThenAll(int count, int listed, boolean all) {
		Recorder reader = open(1, READER);
		Collected collected = new Collected();
		IntStream.range(0, count).forEach((i) -> collected.solution(UUID.randomUUID()));
		this.hub.accept(collected);
		windowEnds();
		JsonNode event = reader.events("changes").get(0);
		assertThat(event.path("solutions")).hasSize(listed);
		assertThat(event.path("all").asBoolean()).isEqualTo(all);
	}

	@org.junit.jupiter.api.Test
	void aHolderOfPortalReadOnlyIsToldNoSolution() {
		Recorder portal = open(1, Set.of("portal:read"));
		Recorder reader = open(2, READER);
		Collected collected = new Collected();
		collected.solution(UUID.randomUUID());
		collected.entity(5);
		this.hub.accept(collected);
		windowEnds();
		assertThat(portal.events("changes").get(0).path("solutions")).isEmpty();
		assertThat(reader.events("changes").get(0).path("solutions")).hasSize(1);
	}

	@org.junit.jupiter.api.Test
	void aChangedDeltaAlsoNamesTheOtherSolutionsWithADeltaOfTheEntityAndAsksOnce() {
		UUID own = UUID.randomUUID();
		UUID other = UUID.randomUUID();
		when(this.deltas.activeSolutionsWithDeltaOf(anyCollection(), org.mockito.ArgumentMatchers.anyInt()))
			.thenReturn(Set.of(own, other));
		Recorder reader = open(1, READER);
		Recorder second = open(2, READER);
		Collected collected = new Collected();
		collected.solution(own);
		collected.deltaEntity(7);
		collected.deltaEntity(8);
		this.hub.accept(collected);
		windowEnds();
		assertThat(reader.events("changes").get(0).path("solutions")).hasSize(2);
		assertThat(second.events("changes").get(0).path("solutions")).hasSize(2);
		org.mockito.Mockito.verify(this.deltas, org.mockito.Mockito.times(1))
			.activeSolutionsWithDeltaOf(anyCollection(), org.mockito.ArgumentMatchers.anyInt());
	}

}
