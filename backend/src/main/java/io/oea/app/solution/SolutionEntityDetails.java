package io.oea.app.solution;

import io.oea.app.entitydetails.EntityCursors;
import io.oea.app.entitydetails.EntityFieldAccess;
import io.oea.app.entity.ImportedEntities;
import io.oea.app.entitydetails.EntityValueRead;
import io.oea.app.entitydetails.EntityViewException;
import io.oea.app.entitydetails.EntityViews;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityViewStore;
import io.oea.core.metamodel.MetatypeStore;
import io.oea.core.solution.DeltaStore;
import io.oea.core.solution.PlateauContentStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The details of an entity in the state of a solution (design D5 of us-066-lineage-view, owner
 * decision 2026-11-28): its entry of the baseline with the solution's own delta applied, computed by
 * the code that computes the target state of {@link SolutionDiff}, or a proposed entity by its delta;
 * and the repository connections with the other ends' names and lifecycles in the solution. The reads
 * need {@code entity:read}, as the other reads of a solution; a value of an existing entity read
 * through an override role writes one {@code property-override-access} event.
 */
@Service
public class SolutionEntityDetails {

	private static final String PROPERTY = "property";

	private final Solutions solutions;

	private final SolutionLandscape landscape;

	private final SolutionDiff diff;

	private final SolutionDeltaReads deltas;

	private final PlateauContentStore content;

	private final DeltaStore deltaStore;

	private final EntityViews views;

	private final EntityValueRead valueRead;

	private final PropertyAccess access;

	private final EntityViewStore viewStore;

	private final EntityStore entities;

	private final MetatypeStore metatypes;

	private final EntityFieldAccess fieldAccess;

	private final ImportedEntities imported;

	SolutionEntityDetails(Solutions solutions, SolutionLandscape landscape, SolutionDiff diff, SolutionDeltaReads deltas,
			PlateauContentStore content, DeltaStore deltaStore, EntityViews views, EntityValueRead valueRead,
			PropertyAccess access, EntityViewStore viewStore, EntityStore entities, MetatypeStore metatypes,
			EntityFieldAccess fieldAccess, ImportedEntities imported) {
		this.fieldAccess = fieldAccess;
		this.imported = imported;
		this.solutions = solutions;
		this.landscape = landscape;
		this.diff = diff;
		this.deltas = deltas;
		this.content = content;
		this.deltaStore = deltaStore;
		this.views = views;
		this.valueRead = valueRead;
		this.access = access;
		this.viewStore = viewStore;
		this.entities = entities;
		this.metatypes = metatypes;
	}

	/** The solution of a layer that changed the entity last. */
	public record ChangedBy(UUID solutionId, String name) {
	}

	/** The delta of the solution for the entity at this read: its ID, version and type. */
	public record OwnDelta(UUID id, int version, String deltaType) {
	}

	/**
	 * The details in the state of a solution; {@code id} is {@code null} for a proposed entity, which
	 * has {@code deltaId}; {@code lifecycle} is {@code active}, {@code modified}, {@code retiring} or
	 * {@code proposed}. {@code nameWritable} and {@code fields} say what the caller may change in the solution
	 * (design D2 of us-174-edit-in-properties-panel), {@code ownDelta} names the delta this solution holds, and
	 * {@code completed} marks an implemented or archived solution.
	 */
	public record Details(Integer id, String name, String description, EntityViews.Type metatype, boolean connection,
			int version, List<EntityValueRead.Value> properties, List<String> missingMandatory,
			EntityViews.End source, EntityViews.End target, List<EntityViews.ConnectionCount> connectionCounts,
			int diagramCount, UUID solutionId, String solutionName, String lifecycle, ChangedBy changedBy,
			UUID deltaId, boolean nameWritable, List<EntityFieldAccess.Field> fields, OwnDelta ownDelta,
			boolean completed) {
	}

	/**
	 * The entity, or the proposed entity of the delta, in the state of the solution.
	 *
	 * @throws NoSuchElementException for an unknown solution or delta, a delta that is no proposal of the
	 *         solution or of a layer, and an entity that is not in the content (404)
	 * @throws EntityViewException naming {@code entityId} for neither or both of the two keys (422)
	 */
	@Transactional(readOnly = true)
	public Details read(OeaPrincipal principal, UUID solutionId, Integer entityId, UUID deltaId) {
		Solutions.Solution solution = this.solutions.get(solutionId);
		if ((entityId == null) == (deltaId == null)) {
			throw EntityViewException.invalid("entityId", "ENTITY_OR_DELTA",
					"Exactly one of entityId and deltaId is needed.");
		}
		return (deltaId != null) ? proposed(principal, solution, deltaId) : existing(principal, solution, entityId);
	}

	private Details proposed(OeaPrincipal principal, Solutions.Solution solution, UUID deltaId) {
		List<UUID> layers = this.content.layers(solution.id());
		UUID owner = this.content.proposedBy(layers, solution.id(), deltaId)
			.orElseThrow(() -> new NoSuchElementException("delta " + deltaId));
		SolutionDeltas.Delta delta = this.deltas.get(principal, owner, deltaId);
		List<EntityValueRead.Value> values = delta.properties().stream().map(SolutionEntityDetails::value).toList();
		Set<UUID> have = new HashSet<>();
		delta.properties().forEach((value) -> have.add(value.propertyDefId()));
		MetatypeStore.NameRow type = this.metatypes.nameAndAbbreviation(delta.metatypeId());
		ChangedBy changedBy = owner.equals(solution.id()) ? null
				: new ChangedBy(owner, this.solutions.get(owner).name());
		// a proposal is changed only in the solution that made it, and while that solution is open
		boolean completed = completed(solution);
		boolean own = owner.equals(solution.id());
		EntityFieldAccess.Access fieldAccess = this.fieldAccess.ofProposal(this.access.of(principal),
				delta.metatypeId(),
				own && !completed && this.fieldAccess.mayWrite(principal, EntityFieldAccess.Mode.SOLUTION));
		return new Details(null, delta.name(), (delta.description() != null) ? delta.description() : "",
				new EntityViews.Type(delta.metatypeId(), type.name(), nonNull(type.abbreviation())), false, 0, values,
				this.valueRead.missingMandatory(delta.metatypeId(), have), null, null, List.of(), 0, solution.id(),
				solution.name(), "proposed", changedBy, deltaId, fieldAccess.nameWritable(), fieldAccess.fields(),
				own ? new OwnDelta(delta.id(), delta.version(), "new") : null, completed);
	}

	/**
	 * Whether the entity is in the content of the solution by the rule of {@link #read}: an entity or connection
	 * that is not deleted, and an entity (not a connection) in the content of the solution. The presence of an
	 * entity in the state of a solution joins only such an entity.
	 */
	@Transactional(readOnly = true)
	public boolean inContent(UUID solutionId, int entityId) {
		EntityViewStore.Head head = this.viewStore.head(entityId).filter((found) -> found.deletedAt() == null).orElse(null);
		return head != null && this.solutions.existing(java.util.List.of(solutionId)).contains(solutionId)
				&& (head.connection()
						|| this.content.entity(this.content.layers(solutionId), solutionId, entityId).isPresent());
	}

	private Details existing(OeaPrincipal principal, Solutions.Solution solution, int entityId) {
		EntityViewStore.Head head = this.viewStore.head(entityId)
			.filter((found) -> found.deletedAt() == null)
			.orElseThrow(() -> new NoSuchElementException("entity " + entityId));
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		if (head.connection()) {
			return connection(principal, solution, head, snapshot);
		}
		SolutionLandscape.EntityEntry entry = this.landscape.entry(principal, solution.id(), entityId);
		String name = entry.entry().name();
		String description = (entry.description() != null) ? entry.description() : "";
		Map<UUID, SolutionDeltas.Value> values = new LinkedHashMap<>();
		entry.properties().forEach((value) -> values.put(value.propertyDefId(), value));
		String lifecycle = entry.entry().lifecycle();
		Set<UUID> have = new HashSet<>();
		DeltaStore.OwnDelta own = this.deltaStore.ownDelta(solution.id(), entityId).orElse(null);
		// read once: the version of ownDelta is the one of the values shown
		SolutionDeltas.Delta ownRead = (own != null) ? this.deltas.get(principal, solution.id(), own.id()) : null;
		if (own != null && "modified".equals(own.type())) {
			SolutionDiff.Entry target = this.diff.of(principal, solution.id(), ownRead);
			values.clear();
			description = "";
			for (SolutionDiff.Field field : target.fields()) {
				if (!PROPERTY.equals(field.field())) {
					SolutionDeltas.Typed text = field.target();
					if ("name".equals(field.field()) && text != null) {
						name = text.text();
					}
					else if ("description".equals(field.field())) {
						description = (text != null && text.text() != null) ? text.text() : "";
					}
				}
				else if (field.redacted()) {
					values.put(field.propertyDefId(), new SolutionDeltas.Value(field.propertyDefId(),
							field.propertyName(), field.dataType(), true, null));
					have.add(field.propertyDefId());
				}
				else if (field.target() != null) {
					values.put(field.propertyDefId(), new SolutionDeltas.Value(field.propertyDefId(),
							field.propertyName(), field.dataType(), false, field.target()));
					have.add(field.propertyDefId());
				}
			}
			lifecycle = "modified";
		}
		else if (own != null) {
			lifecycle = "retiring";
		}
		values.keySet().forEach(have::add);
		Map<UUID, String> overridden = new LinkedHashMap<>();
		List<EntityValueRead.Value> shown = new ArrayList<>();
		for (SolutionDeltas.Value value : values.values()) {
			shown.add(value(value));
			if (!value.redacted() && snapshot.throughOverrideFor(value.propertyDefId(), entityId)) {
				overridden.put(value.propertyDefId(), value.propertyName());
			}
		}
		this.valueRead.audit(principal, EntityViews.SOLUTION_CHANNEL, "solution", solution.id().toString(),
				new EntityValueRead.Read(shown, overridden), entityId);
		SolutionLandscape.ChangedBy changedBy = entry.entry().changedBy();
		boolean completed = completed(solution);
		boolean open = !completed && !"retiring".equals(lifecycle);
		EntityFieldAccess.Access fieldAccess = this.fieldAccess.of(snapshot, entityId, head.metatypeId(),
				this.fieldAccess.mayWrite(principal, EntityFieldAccess.Mode.SOLUTION), open,
				this.imported.isImported(entityId));
		return new Details(entityId, name, description,
				new EntityViews.Type(head.metatypeId(), head.metatypeName(), nonNull(head.metatypeAbbreviation())),
				false, head.version(), shown,
				java.util.stream.Stream.concat(this.valueRead.missingMandatory(head.metatypeId(), have).stream(),
						this.valueRead.missingConnections(List.of(entityId)).getOrDefault(entityId, List.of()).stream())
					.toList(),
				null, null,
				this.views.counts(entityId), this.views.diagramCount(entityId, false), solution.id(),
				solution.name(), lifecycle,
				(changedBy != null) ? new ChangedBy(changedBy.solutionId(), changedBy.name()) : null, null,
				fieldAccess.nameWritable(), fieldAccess.fields(),
				(ownRead != null) ? new OwnDelta(ownRead.id(), ownRead.version(), ownRead.type().value()) : null,
				completed);
	}

	/** Whether the solution is implemented or archived: nothing in it is changed. */
	private static boolean completed(Solutions.Solution solution) {
		return "implemented".equals(solution.status()) || "archived".equals(solution.status());
	}

	/** A connection: its repository values; {@code retiring} while an endpoint retires in the content. */
	private Details connection(OeaPrincipal principal, Solutions.Solution solution, EntityViewStore.Head head,
			PropertyAccess.Snapshot snapshot) {
		EntityValueRead.Read read = this.valueRead.read(snapshot, head.id());
		this.valueRead.audit(principal, EntityViews.SOLUTION_CHANNEL, "solution", solution.id().toString(), read,
				head.id());
		EntityStore.ConnectionRow row = this.entities.connection(head.id())
			.orElseThrow(() -> new NoSuchElementException("entity " + head.id()));
		List<UUID> layers = this.content.layers(solution.id());
		boolean retiring = retiring(layers, solution.id(), row.source().id())
				|| retiring(layers, solution.id(), row.target().id());
		Set<UUID> have = new HashSet<>();
		read.values().forEach((value) -> have.add(value.propertyDefId()));
		// a connection is not changed in a solution: a solution captures changes of elements only (US-041)
		EntityFieldAccess.Access fieldAccess = this.fieldAccess.of(snapshot, head.id(), head.metatypeId(), false,
				false, this.imported.isImported(head.id()));
		return new Details(head.id(), head.name(), (head.description() != null) ? head.description() : "",
				new EntityViews.Type(head.metatypeId(), head.metatypeName(), nonNull(head.metatypeAbbreviation())),
				true, head.version(), read.values(), this.valueRead.missingMandatory(head.metatypeId(), have),
				end(row.source()), end(row.target()), this.views.counts(head.id()),
				this.views.diagramCount(head.id(), true), solution.id(), solution.name(),
				retiring ? "retiring" : "active", null, null, false, fieldAccess.fields(), null, completed(solution));
	}

	private boolean retiring(List<UUID> layers, UUID solutionId, int entityId) {
		boolean inContent = this.content.entity(layers, solutionId, entityId)
			.map((row) -> "retiring".equals(row.lifecycle()))
			.orElse(false);
		return inContent || this.deltaStore.ownDelta(solutionId, entityId)
			.map((delta) -> "retiring".equals(delta.type()))
			.orElse(false);
	}

	private EntityViews.End end(EntityStore.Endpoint endpoint) {
		MetatypeStore.NameRow name = this.metatypes.nameAndAbbreviation(endpoint.metatypeId());
		return new EntityViews.End(endpoint.id(), endpoint.name(),
				new EntityViews.Type(endpoint.metatypeId(), name.name(), nonNull(name.abbreviation())));
	}

	/**
	 * One page of the repository connections of the entity of the metatype and direction, with the
	 * other ends' names and lifecycles in the solution.
	 *
	 * @throws NoSuchElementException for an unknown solution, an unknown entity, and a deleted one
	 *         without {@code entity:restore} (404)
	 * @throws EntityViewException naming {@code metatypeId} for an unknown or element metatype (422) and
	 *         {@code cursor} for a cursor of another query (400)
	 */
	@Transactional(readOnly = true)
	public EntityViews.ConnectionPage connections(OeaPrincipal principal, UUID solutionId, int id, UUID metatypeId,
			boolean outgoing, int page, int pageSize, String cursor) {
		this.solutions.get(solutionId);
		this.views.visible(principal, id);
		this.views.requireConnectionMetatype(metatypeId);
		String fingerprint = EntityViews.fingerprint("solution-entity-connections", id, metatypeId, outgoing, pageSize,
				solutionId);
		EntityCursors.Position after = EntityCursors.position(cursor, fingerprint, page);
		List<UUID> layers = this.content.layers(solutionId);
		boolean self = retiring(layers, solutionId, id);
		long total = this.viewStore.countConnections(id, metatypeId, outgoing);
		List<EntityViewStore.ConnectionRow> rows = this.content.connections(layers, solutionId, id, metatypeId,
				outgoing, self, (after != null) ? after.sortName() : null,
				(after != null) ? Integer.valueOf(after.key()) : null, pageSize, (long) page * pageSize);
		String next = null;
		if (!rows.isEmpty() && (long) (page + 1) * pageSize < total) {
			EntityViewStore.ConnectionRow last = rows.get(rows.size() - 1);
			next = EntityCursors.encode(fingerprint, page + 1,
					new EntityCursors.Position(last.sortName(), Integer.toString(last.id())));
		}
		return new EntityViews.ConnectionPage(rows.stream()
			.map((row) -> new EntityViews.Connection(row.id(), row.name(), row.version(),
					new EntityViews.Type(row.metatypeId(), row.metatypeName(), nonNull(row.metatypeAbbreviation())),
					row.retiring(), row.otherId(), row.otherName(),
					new EntityViews.Type(row.otherMetatypeId(), row.otherMetatypeName(),
							nonNull(row.otherMetatypeAbbreviation())),
					row.otherConnection(), row.otherRetiring()))
			.toList(), page, pageSize, total, EntityViews.totalPages(total, pageSize), next);
	}

	private static EntityValueRead.Value value(SolutionDeltas.Value value) {
		SolutionDeltas.Typed typed = value.typed();
		EntityValueRead.Typed shown = null;
		if (typed != null) {
			EntityValueRead.Reference reference = (typed.reference() != null)
					? new EntityValueRead.Reference(typed.reference().id(), typed.reference().name(),
							typed.reference().metatypeAbbreviation())
					: null;
			shown = new EntityValueRead.Typed(typed.text(), typed.integer(), typed.bool(), typed.date(),
					typed.enumValue(), reference);
		}
		return new EntityValueRead.Value(value.propertyDefId(), value.propertyName(), value.dataType(),
				value.redacted(), shown);
	}

	private static String nonNull(String text) {
		return (text != null) ? text : "";
	}

}
