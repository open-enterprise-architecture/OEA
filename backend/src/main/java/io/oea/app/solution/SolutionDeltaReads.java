package io.oea.app.solution;

import io.oea.app.catalog.CatalogCursors;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.solution.SolutionDeltas.Change;
import io.oea.app.solution.SolutionDeltas.Delta;
import io.oea.app.solution.SolutionDeltas.Type;
import io.oea.app.solution.SolutionDeltas.Typed;
import io.oea.app.solution.SolutionDeltas.Value;
import io.oea.core.catalog.CatalogQueryStore.KeyType;
import io.oea.core.documentation.SolutionDocumentStore;
import io.oea.core.entity.PropertyValueStore;
import io.oea.core.solution.DeltaStore;
import io.oea.core.solution.DeltaValueStore;
import io.oea.core.solution.SolutionStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reading the entity deltas of a solution: the pages of the list, one delta and the read-back of the
 * capture (US-040 to US-044, REQ-040; design D2 of us-040-entity-deltas, D0 of us-043-diff-view).
 * The capture itself is in {@link SolutionDeltas}.
 */
@Service
public class SolutionDeltaReads {

	private static final List<KeyType> KEY_TYPES = List.of(KeyType.INTEGER, KeyType.TEXT, KeyType.TEXT);

	private final DeltaStore deltaStore;

	private final DeltaValueStore deltaValues;

	private final SolutionStore solutionStore;

	private final PropertyAccess readAccess;

	private final CatalogCursors cursors;

	private final SolutionConflicts conflicts;

	private final SolutionDocumentStore documents;

	SolutionDeltaReads(DeltaStore deltaStore, DeltaValueStore deltaValues, SolutionStore solutionStore,
			PropertyAccess readAccess, CatalogCursors cursors, SolutionConflicts conflicts,
			SolutionDocumentStore documents) {
		this.deltaStore = deltaStore;
		this.deltaValues = deltaValues;
		this.solutionStore = solutionStore;
		this.readAccess = readAccess;
		this.cursors = cursors;
		this.conflicts = conflicts;
		this.documents = documents;
	}

	/** A page of the deltas; the contract checks the limits. */
	public record PageQuery(int page, int pageSize, String cursor) {
	}

	/** The number of deltas per type over all pages. */
	public record Counts(long newCount, long modified, long retiring) {

		public long total() {
			return this.newCount + this.modified + this.retiring;
		}

	}

	/**
	 * One page of the deltas; {@code conflicted} counts the deltas with a conflict over all pages,
	 * {@code nextCursor} is {@code null} on the last page.
	 */
	public record Page(List<Delta> items, int page, int pageSize, Counts counts, long conflicted, int totalPages,
			String nextCursor) {
	}

	/**
	 * One page of the deltas of a solution, {@code new}, then {@code modified}, then
	 * {@code retiring}, each by name, then by ID (design D0 of us-043-diff-view), with the counts
	 * per type.
	 *
	 * @throws NoSuchElementException for an unknown solution (404)
	 * @throws InvalidSolutionQueryException naming {@code cursor} for a cursor of another query
	 */
	@Transactional(readOnly = true)
	public Page list(OeaPrincipal principal, UUID solutionId, PageQuery query) {
		return list(this.readAccess.of(principal), solutionId, query);
	}

	/** {@link #list(OeaPrincipal, UUID, PageQuery)} with the reader's snapshot. */
	Page list(PropertyAccess.Snapshot access, UUID solutionId, PageQuery query) {
		status(solutionId);
		Map<String, Long> byType = this.deltaStore.countsByType(solutionId);
		Counts counts = new Counts(byType.getOrDefault("new", 0L), byType.getOrDefault("modified", 0L),
				byType.getOrDefault("retiring", 0L));
		long total = counts.total();

		String fingerprint = CatalogCursors.fingerprint(
				List.of("solution-deltas", solutionId.toString(), Integer.toString(query.pageSize())));
		List<Object> after = null;
		if (query.cursor() != null && !query.cursor().isEmpty()) {
			after = this.cursors.decode(query.cursor(), fingerprint, query.page(), KEY_TYPES)
				.orElseThrow(() -> new InvalidSolutionQueryException("cursor"));
		}
		List<Delta> items = read(solutionId, null, after, query.pageSize(), (long) query.page() * query.pageSize(),
				access);

		String nextCursor = null;
		if (!items.isEmpty() && (long) (query.page() + 1) * query.pageSize() < total) {
			Delta last = items.get(items.size() - 1);
			nextCursor = this.cursors.encode(fingerprint, query.page() + 1,
					List.of(last.type().ordinal(), last.name(), last.id().toString()));
		}
		int totalPages = Math.toIntExact((total + query.pageSize() - 1) / query.pageSize());
		return new Page(items, query.page(), query.pageSize(), counts, this.conflicts.conflicted(solutionId),
				totalPages, nextCursor);
	}

	/**
	 * One delta of the solution for the reader (us-152-solution-go-live D3).
	 *
	 * @throws NoSuchElementException for an unknown solution or a delta of another solution (404)
	 */
	@Transactional(readOnly = true)
	public Delta get(OeaPrincipal principal, UUID solutionId, UUID deltaId) {
		return read(solutionId, deltaId, this.readAccess.of(principal)).stream()
			.findFirst()
			.orElseThrow(() -> new NoSuchElementException("delta " + deltaId));
	}

	private String status(UUID solutionId) {
		return this.solutionStore.status(solutionId)
			.orElseThrow(() -> new NoSuchElementException("solution " + solutionId));
	}

	/** The delta with {@code deltaId}, if it belongs to the solution. */
	List<Delta> read(UUID solutionId, UUID deltaId, PropertyAccess.Snapshot access) {
		return read(solutionId, deltaId, null, 0, 0, access);
	}

	/**
	 * The deltas of the solution in the order of the list (design D5, D4 of us-041, D0 of us-043):
	 * one delta if {@code deltaId} is set, else a page after the keyset {@code after} or at the
	 * offset; with their values, changes and conflicts (D1 of us-044).
	 */
	private List<Delta> read(UUID solutionId, UUID deltaId, List<Object> after, int limit, long offset,
			PropertyAccess.Snapshot access) {
		List<DeltaStore.DeltaRow> rows = this.deltaStore.page(solutionId, deltaId, after, limit, offset);
		List<Delta> deltas = rows.stream().map(SolutionDeltaReads::delta).toList();
		if (deltas.isEmpty()) {
			return deltas;
		}
		Map<Integer, List<SolutionConflicts.Conflict>> conflicts = this.conflicts.of(solutionId,
				deltas.stream().map(Delta::entityId).filter(Objects::nonNull).toList());
		boolean onlyRetiring = deltas.stream().allMatch((delta) -> delta.type() == Type.RETIRING);
		List<UUID> ids = deltas.stream().map(Delta::id).toList();
		Map<UUID, Integer> orphaning = this.documents.documentsOfOtherSolutions(
				deltas.stream().filter((delta) -> delta.type() == Type.NEW).map(Delta::id).toList(), solutionId);
		access.prefetch(deltas.stream().map(Delta::entityId).filter(Objects::nonNull).distinct().toList());
		Map<UUID, List<Value>> values = onlyRetiring ? Map.of() : values(ids, access);
		Map<UUID, List<Change>> changes = onlyRetiring ? Map.of() : changes(ids, access);
		Map<UUID, List<SolutionDeltas.FieldEditor>> editors = fieldEditors(deltas, rows, access);
		return deltas.stream()
			.map((delta) -> new Delta(delta.id(), delta.type(), delta.entityId(), delta.name(), delta.metatypeId(),
					delta.metatypeName(), delta.description(), values.getOrDefault(delta.id(), List.of()),
					changes.getOrDefault(delta.id(), List.of()),
					(delta.entityId() != null) ? conflicts.getOrDefault(delta.entityId(), List.of()) : List.of(),
					delta.createdAt(), delta.updatedAt(), delta.entityDeleted(),
					orphaning.getOrDefault(delta.id(), 0), delta.lastEditedBy(), delta.version(), delta.createdBy(),
					editors.getOrDefault(delta.id(), List.of())))
			.toList();
	}

	private Map<UUID, List<Value>> values(List<UUID> ids, PropertyAccess.Snapshot access) {
		Map<UUID, List<Value>> values = new HashMap<>();
		this.deltaValues.newValues(ids).forEach((deltaId, stored) -> {
			List<Value> shown = new ArrayList<>();
			for (PropertyValueStore.NamedValue named : stored) {
				Value value = Value.of(named);
				// a delta new has no entity yet: connection-scoped only through the override (#256)
				shown.add(access.readableWithoutEntity(named.propertyDefId()) ? value : value.redact());
			}
			values.put(deltaId, shown);
		});
		return values;
	}

	/** The changes of the deltas {@code modified}: name, description, then properties by name. */
	private Map<UUID, List<Change>> changes(List<UUID> ids, PropertyAccess.Snapshot access) {
		Map<UUID, List<Change>> changes = new HashMap<>();
		this.deltaValues.changes(ids).forEach((deltaId, stored) -> {
			List<Change> shown = new ArrayList<>();
			for (DeltaValueStore.ChangeRow row : stored) {
				if (row.systemField() != null) {
					shown.add(new Change(row.systemField(), null, null, null, false, Typed.of(row.before()),
							Typed.of(row.after()), actor(row)));
				}
				else {
					boolean readable = access.readableFor(row.propertyDefId(), row.entityId());
					shown.add(new Change("property", row.propertyDefId(), row.propertyName(), row.dataType(), !readable,
							readable ? Typed.of(row.before()) : null, readable ? Typed.of(row.after()) : null,
							// a reader who may not read the change is not told who made it
							readable ? actor(row) : null));
				}
			}
			changes.put(deltaId, shown);
		});
		return changes;
	}

	/**
	 * The person per field of the deltas {@code new}: name and description when known, and the properties the reader
	 * may read; a property the reader may not read has no entry (one query for all deltas of the page).
	 */
	private Map<UUID, List<SolutionDeltas.FieldEditor>> fieldEditors(List<Delta> deltas, List<DeltaStore.DeltaRow> rows,
			PropertyAccess.Snapshot access) {
		Map<UUID, List<SolutionDeltas.FieldEditor>> result = new HashMap<>();
		List<UUID> newIds = deltas.stream().filter((delta) -> delta.type() == Type.NEW).map(Delta::id).toList();
		if (newIds.isEmpty()) {
			return result;
		}
		Map<UUID, List<DeltaValueStore.ValueEditor>> values = this.deltaValues.newValueEditors(newIds);
		for (DeltaStore.DeltaRow row : rows) {
			if (!"new".equals(row.type())) {
				continue;
			}
			List<SolutionDeltas.FieldEditor> editors = new ArrayList<>();
			if (row.nameEditedById() != null) {
				editors.add(new SolutionDeltas.FieldEditor("name", null,
						new SolutionDeltas.Actor(row.nameEditedById(), row.nameEditedByName())));
			}
			if (row.descriptionEditedById() != null) {
				editors.add(new SolutionDeltas.FieldEditor("description", null,
						new SolutionDeltas.Actor(row.descriptionEditedById(), row.descriptionEditedByName())));
			}
			for (DeltaValueStore.ValueEditor value : values.getOrDefault(row.id(), List.of())) {
				// a reader who may not read the value is not told who set it
				if (access.readableWithoutEntity(value.propertyDefId())) {
					editors.add(new SolutionDeltas.FieldEditor("property", value.propertyDefId(),
							new SolutionDeltas.Actor(value.editedBy(), value.editedByName())));
				}
			}
			result.put(row.id(), editors);
		}
		return result;
	}

	private static SolutionDeltas.Actor actor(DeltaValueStore.ChangeRow row) {
		return (row.editedBy() != null) ? new SolutionDeltas.Actor(row.editedBy(), row.editedByName()) : null;
	}

	private static Delta delta(DeltaStore.DeltaRow row) {
		return new Delta(row.id(), Type.of(row.type()), row.entityId(), row.name(), row.metatypeId(),
				row.metatypeName(), row.description(), List.of(), List.of(), List.of(), row.createdAt(),
				row.updatedAt(), row.entityDeleted(), 0,
				new SolutionDeltas.Actor(row.lastEditedById(), row.lastEditedByName()), row.version(),
				new SolutionDeltas.Actor(row.createdById(), row.createdByName()), List.of());
	}

}
