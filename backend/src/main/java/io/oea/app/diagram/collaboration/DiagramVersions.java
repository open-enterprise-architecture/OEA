package io.oea.app.diagram.collaboration;

import io.oea.core.diagram.CollaborationSettingsStore;
import io.oea.core.diagram.DiagramVersionStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The versions per author (design D7 of us-162-diagram-co-editing): an operation joins the open version of its author on its
 * object when the last operation is less than the idle window and the version less than the maximum window old, otherwise
 * that version is closed ({@code idle} or {@code max}) and a new one opens.
 */
@Service
public class DiagramVersions {

	private final DiagramVersionStore store;

	private final CollaborationSettingsStore settings;

	private final Clock clock;

	public DiagramVersions(DiagramVersionStore store, CollaborationSettingsStore settings, Clock clock) {
		this.store = store;
		this.settings = settings;
		this.clock = clock;
	}

	/** The versions touched by one message: one per object, with the operations it adds. */
	public final class Touch {

		private final UUID diagramId;

		private final long personId;

		private final Instant now = DiagramVersions.this.clock.instant();

		private final Map<Integer, long[]> byObject = new HashMap<>();

		private final CollaborationSettingsStore.Settings windows = DiagramVersions.this.settings.get();

		private Touch(UUID diagramId, long personId) {
			this.diagramId = diagramId;
			this.personId = personId;
		}

		/** The version ID for an operation with number {@code seq} on the object ({@code null}: the layout). */
		public long of(Integer objectId, long seq) {
			int key = (objectId == null) ? 0 : objectId;
			long[] entry = this.byObject.get(key);
			if (entry == null) {
				long[] opened = versionFor(objectId, seq);
				entry = new long[] { opened[0], 0, 0, opened[1] };
				this.byObject.put(key, entry);
			}
			entry[1] = seq;
			entry[2]++;
			return entry[0];
		}

		/** The version ID and 1 when it was opened by this call (its first operation is counted). */
		private long[] versionFor(Integer objectId, long seq) {
			var open = DiagramVersions.this.store.openOf(this.diagramId, this.personId, objectId);
			if (open.isPresent()) {
				DiagramVersionStore.Version version = open.get();
				boolean idle = !this.now.isBefore(version.lastOperationAt().plus(Duration.ofMinutes(version.idleMinutes())));
				boolean max = !this.now.isBefore(version.openedAt().plus(Duration.ofMinutes(version.maxMinutes())));
				if (!idle && !max) {
					return new long[] { version.id(), 0 };
				}
				DiagramVersions.this.store.close(version.id(), idle ? "idle" : "max", this.now);
			}
			return new long[] { DiagramVersions.this.store.open(this.diagramId, this.personId, objectId, this.now, seq,
					this.windows.idleMinutes(), this.windows.maxMinutes()), 1 };
		}

		/**
		 * Opens the versions of many entities in one statement, those that have no open version of this author; the
		 * first operation of each version is counted (a restore opens one version per entity it changes).
		 */
		public void prepare(Map<Integer, Long> firstSeqByObject) {
			Set<Integer> open = DiagramVersions.this.store.openObjects(this.diagramId, this.personId, firstSeqByObject.keySet());
			Map<Integer, Long> fresh = new HashMap<>(firstSeqByObject);
			fresh.keySet().removeAll(open);
			DiagramVersions.this.store
				.openAll(this.diagramId, this.personId, fresh, this.now, this.windows.idleMinutes(), this.windows.maxMinutes())
				.forEach((object, id) -> this.byObject.put(object, new long[] { id, 0, 0, 1 }));
		}

		/** Writes the operations of the message to their versions. */
		public void flush() {
			DiagramVersions.this.store.joinAll(this.now, this.byObject.values()
				.stream()
				.map((entry) -> new long[] { entry[0], entry[1], entry[2] - entry[3] })
				.toList());
		}

	}

	@Transactional(propagation = Propagation.MANDATORY)
	public Touch begin(UUID diagramId, long personId) {
		return new Touch(diagramId, personId);
	}

	/** Closes the versions that are due; called by the sweep. */
	@Transactional
	public int closeDue() {
		return this.store.closeDue(this.clock.instant());
	}

	/** Closes the open versions of the author on the diagram with {@code restore}: before a restore and after it. */
	@Transactional(propagation = Propagation.MANDATORY)
	public int closeForRestore(UUID diagramId, long personId) {
		return this.store.closeOfAuthor(diagramId, personId, this.clock.instant(), "restore");
	}

	/** Closes the open versions of the author when its last connection to the diagram ended. */
	@Transactional
	public int left(UUID diagramId, long personId) {
		return this.store.closeOfAuthor(diagramId, personId, this.clock.instant());
	}

}
