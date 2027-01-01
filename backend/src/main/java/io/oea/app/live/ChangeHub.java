package io.oea.app.live;

import io.oea.app.live.Collected.CatalogChange;
import io.oea.app.live.Collected.DashboardChange;
import io.oea.core.live.LiveStore;
import io.oea.core.portal.PortalReleaseStore;
import io.oea.core.solution.DeltaStore;
import io.oea.core.live.LiveStore.CatalogOwner;
import io.oea.core.live.LiveStore.EntityHint;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Merges the committed changes for {@link #WINDOW} from the first one and sends one event per stream
 * (design D2, D3 of us-167-live-views). The reads of the entity types, of the ends of connections and of
 * the scope of catalogs run once per batch, outside the request that made the change, on a virtual thread.
 * The recipients follow the permissions the sweep last read for each stream: an event carries identifiers
 * only, and the stream of a principal who may not read the object never hears of it.
 */
@Component
public class ChangeHub {

	/** Changes are collected this long from the first one. */
	static final Duration WINDOW = Duration.ofMillis(500);

	private static final Logger LOG = LoggerFactory.getLogger(ChangeHub.class);

	static final String ENTITY_READ = "entity:read";

	static final String PORTAL_READ = "portal:read";

	static final String SETTINGS_MANAGE = "settings:manage";

	private final EventStreams streams;

	private final LiveStore store;

	private final DeltaStore deltas;

	private final PortalReleaseStore releases;

	private final Clock clock;

	private final Executor executor;

	private Collected pending;

	private Instant firstAt;

	@Autowired
	public ChangeHub(EventStreams streams, LiveStore store, DeltaStore deltas, PortalReleaseStore releases, Clock clock) {
		this(streams, store, deltas, releases, clock, Executors.newVirtualThreadPerTaskExecutor());
	}

	ChangeHub(EventStreams streams, LiveStore store, DeltaStore deltas, PortalReleaseStore releases, Clock clock,
			Executor executor) {
		this.streams = streams;
		this.store = store;
		this.deltas = deltas;
		this.releases = releases;
		this.clock = clock;
		this.executor = executor;
	}

	/** Takes the changes of a committed transaction; a batch whose window ended goes out first. */
	public void accept(Collected committed) {
		Collected due;
		synchronized (this) {
			due = detachIfDue();
			if (this.pending == null) {
				this.pending = new Collected();
				this.firstAt = this.clock.instant();
			}
			this.pending.merge(committed);
		}
		if (due != null) {
			deliverAsync(due);
		}
	}

	/** Heartbeats, stalled streams and the batch whose window ended; every 50 ms, in memory. */
	@Scheduled(fixedDelayString = "${oea.sse.tick:PT0.05S}", initialDelayString = "${oea.sse.tick:PT0.05S}")
	public void tick() {
		try {
			Collected due;
			synchronized (this) {
				due = detachIfDue();
			}
			if (due != null) {
				deliverAsync(due);
			}
			this.streams.maintain(this.clock.instant());
		}
		catch (RuntimeException ex) {
			LOG.warn("The tick of the event streams failed: {}", ex.toString());
		}
	}

	private Collected detachIfDue() {
		if (this.pending != null && !this.clock.instant().isBefore(this.firstAt.plus(WINDOW))) {
			Collected due = this.pending;
			this.pending = null;
			this.firstAt = null;
			return due;
		}
		return null;
	}

	private void deliverAsync(Collected batch) {
		try {
			this.executor.execute(() -> {
				try {
					deliver(batch);
				}
				catch (RuntimeException ex) {
					LOG.warn("A batch of changes could not be announced: {}", ex.toString());
				}
			});
		}
		catch (RuntimeException ex) {
			LOG.warn("A batch of changes could not be announced: {}", ex.toString());
		}
	}

	/** Resolves the batch and offers its events to the streams that may know of it. */
	void deliver(Collected batch) {
		java.util.List<EventStream> open = this.streams.streams();
		if (open.isEmpty()) {
			return;
		}
		Resolved resolved = resolve(batch);
		JsonMapper json = JsonMapper.shared();
		if (batch.isMetamodelUpdated()) {
			String event = "{\"type\":\"metamodel_updated\"}";
			open.forEach((stream) -> stream.offerSignal(event));
		}
		for (String locale : batch.locales()) {
			String event = json.writeValueAsString(Map.of("type", "i18n_invalidated", "locale", locale));
			open.forEach((stream) -> stream.offerSignal(event));
		}
		if (batch.isAccessChanged()) {
			String event = "{\"type\":\"access_changed\",\"purgeLocalData\":false}";
			open.forEach((stream) -> stream.offerSignal(event));
		}
		for (EventStream stream : open) {
			stream.offerChanges(payload(stream, resolved));
		}
	}

	/** What the batch concerns, with the data read once. */
	private record Resolved(boolean all, Map<Integer, EntityHint> entities, Map<UUID, CatalogOwnerOf> catalogs, Map<UUID, DashboardChange> dashboards,
			Set<UUID> solutions, boolean solutionsOverflow, boolean released) {
	}

	private record CatalogOwnerOf(boolean shared, Long ownerId) {
	}

	private Resolved resolve(Collected batch) {
		Set<Integer> ids = new LinkedHashSet<>(batch.entities());
		boolean overflow = batch.overflow() || batch.diagramsOverflow();
		if (!batch.diagrams().isEmpty() && !overflow) {
			Set<Integer> shown = this.store.diagramEntities(batch.diagrams(), Collected.KEEP);
			ids.addAll(shown);
		}
		Map<Integer, EntityHint> hints = new LinkedHashMap<>();
		if (!ids.isEmpty() && !overflow) {
			Map<Integer, EntityHint> found = this.store.entities(ids);
			for (Integer id : ids) {
				EntityHint hint = found.get(id);
				if (hint != null) {
					hints.put(id, hint);
				}
			}
		}
		// the number of entities to list includes the ends of connections
		Set<Integer> listed = new LinkedHashSet<>();
		hints.values().forEach((hint) -> {
			listed.add(hint.id());
			if (hint.sourceId() != null) {
				listed.add(hint.sourceId());
			}
			if (hint.targetId() != null) {
				listed.add(hint.targetId());
			}
		});
		if (listed.size() > ChangesPayload.LIMIT || ids.size() > Collected.LIST_LIMIT) {
			overflow = true;
		}
		Map<UUID, CatalogOwnerOf> catalogs = new LinkedHashMap<>();
		if (!batch.catalogs().isEmpty() && !overflow) {
			Map<UUID, CatalogOwner> owners = this.store.catalogs(batch.catalogs().keySet());
			batch.catalogs().forEach((id, change) -> catalogs.put(id, catalogOf(change, owners.get(id))));
		}
		// the solutions of the batch and the other solutions with a delta of a changed delta's entity (design D5 of us-168)
		Set<UUID> solutions = new LinkedHashSet<>(batch.solutions());
		boolean solutionsOverflow = batch.solutionsOverflow() || batch.deltaEntitiesOverflow();
		if (!solutionsOverflow && !batch.deltaEntities().isEmpty()) {
			solutions.addAll(this.deltas.activeSolutionsWithDeltaOf(batch.deltaEntities(), Collected.KEEP));
		}
		if (solutions.size() > ChangesPayload.LIMIT) {
			solutionsOverflow = true;
		}
		return new Resolved(overflow, hints, catalogs, new LinkedHashMap<>(batch.dashboards()),
				solutionsOverflow ? Set.of() : solutions, solutionsOverflow, this.releases.get().repository());
	}

	private static CatalogOwnerOf catalogOf(CatalogChange change, CatalogOwner stored) {
		if (stored != null) {
			return new CatalogOwnerOf("instance".equals(stored.scope()), stored.ownerId());
		}
		// not found, the catalog was deleted: the scope of the event, or personal for its actor
		return new CatalogOwnerOf("instance".equals(change.scope()), change.actorPersonId());
	}

	/** A reader of the portal alone hears of the repository only while it is released for the portal. */
	private static boolean reader(Set<String> permissions, boolean released) {
		return permissions.contains(ENTITY_READ) || released && permissions.contains(PORTAL_READ);
	}

	private ChangesPayload payload(EventStream stream, Resolved resolved) {
		Set<String> permissions = stream.permissions();
		boolean reads = reader(permissions, resolved.released());
		Long person = stream.principal().personId();
		boolean isPerson = stream.principal().type() == io.oea.app.security.OeaPrincipal.Type.PERSON && person != null;
		boolean readsEntities = permissions.contains(ENTITY_READ);
		if (resolved.all() || resolved.solutionsOverflow() && readsEntities) {
			return reads ? ChangesPayload.everything() : new ChangesPayload();
		}
		ChangesPayload payload = new ChangesPayload();
		if (readsEntities) {
			resolved.solutions().forEach(payload::solution);
		}
		if (reads) {
			for (EntityHint hint : resolved.entities().values()) {
				payload.entity(hint.id(), hint.metatypeId());
				if (hint.sourceId() != null) {
					payload.entity(hint.sourceId(), hint.sourceMetatypeId());
				}
				if (hint.targetId() != null) {
					payload.entity(hint.targetId(), hint.targetMetatypeId());
				}
			}
		}
		resolved.catalogs().forEach((id, catalog) -> {
			boolean receives = catalog.shared() ? reads : (isPerson && catalog.ownerId() != null
					&& catalog.ownerId().equals(person));
			if (receives) {
				payload.catalog(id);
			}
		});
		resolved.dashboards().forEach((id, dashboard) -> {
			boolean receives = dashboard.shared() ? reads
					: ((isPerson && dashboard.actorPersonId() != null && dashboard.actorPersonId().equals(person))
							|| permissions.contains(SETTINGS_MANAGE));
			if (receives) {
				payload.dashboard(id);
			}
		});
		return payload;
	}

}
