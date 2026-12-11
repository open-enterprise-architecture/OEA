package io.oea.app.solution;

import io.oea.app.continuum.AnalysisScopes;
import io.oea.app.entity.ContinuumNotices;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.core.continuum.ContinuumAnalysisStore;
import io.oea.core.continuum.ContinuumStore;
import io.oea.core.continuum.ContinuumStore.BlueprintRow;
import io.oea.core.metamodel.ContinuumModelStore;
import io.oea.core.metamodel.MetatypeStore;
import io.oea.core.solution.PlateauStore;
import io.oea.core.solution.PlateauStore.PlateauRow;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The blueprint of a plateau (design D7 and D10 of us-109-patterns-reference-architectures; US-110 AC1): the
 * reference architecture a plateau links to. Checks a chosen blueprint against the continuum model, reads the
 * state of the blueprints of many plateaus with one query, and lists the ABBs and patterns of a blueprint as the
 * target of its plateau. Only the link is stored; no entity is created. The permissions are checked from the
 * contract.
 */
@Component
public class PlateauBlueprints {

	/** The state of a blueprint: its status is the approved value. */
	public static final String APPROVED = "approved";

	/** The state of a blueprint whose status is another value or none. */
	public static final String NOT_APPROVED = "not-approved";

	/** The state of a blueprint whose status cannot be read without an override role, or while a part is unset. */
	public static final String UNKNOWN = "unknown";

	/** The state of a deleted blueprint. */
	public static final String DELETED = "deleted";

	/** At most this many ABBs and patterns are listed per group as the target of a plateau. */
	public static final int LISTED_TARGET = 200;

	/** The detail of a blueprint that cannot be chosen. */
	static final String NOT_SELECTABLE = "The blueprint must be an approved reference architecture.";

	private final ContinuumModelStore model;

	private final ContinuumStore store;

	private final MetatypeStore metatypes;

	private final PropertyAccess access;

	private final PlateauStore plateaus;

	private final AnalysisScopes scopes;

	private final ContinuumAnalysisStore analysis;

	PlateauBlueprints(ContinuumModelStore model, ContinuumStore store, MetatypeStore metatypes, PropertyAccess access,
			PlateauStore plateaus, AnalysisScopes scopes, ContinuumAnalysisStore analysis) {
		this.scopes = scopes;
		this.analysis = analysis;
		this.model = model;
		this.store = store;
		this.metatypes = metatypes;
		this.access = access;
		this.plateaus = plateaus;
	}

	/** The blueprint of a plateau: the reference architecture, its name (null while deleted) and its state. */
	public record Blueprint(int entityId, String name, String state) {
	}

	/**
	 * The target of a plateau: the blueprint and the ABBs and patterns it is composed of; {@code coveredAbbCount}
	 * counts the covered ABBs among all composed ones, {@code null} for a realized plateau.
	 */
	public record Target(Blueprint blueprint, List<TargetAbb> abbs, List<Ref> patterns, int abbCount,
			int patternCount, Integer coveredAbbCount) {
	}

	/** A target ABB with its coverage in the plateau ({@code null} for a realized plateau). */
	public record TargetAbb(int entityId, String name, Boolean covered) {
	}

	/** An ABB or pattern of the target by ID and name. */
	public record Ref(int entityId, String name) {
	}

	/**
	 * The blueprints of these plateaus as the principal reads them, by plateau; a plateau without a blueprint is left
	 * out. One query reads the names and the status values of all blueprints.
	 */
	@Transactional(readOnly = true)
	public Map<UUID, Blueprint> of(OeaPrincipal principal, Collection<PlateauRow> rows) {
		Map<UUID, Blueprint> result = new HashMap<>();
		Set<Integer> ids = new HashSet<>();
		for (PlateauRow row : rows) {
			if (row.blueprintEntityId() != null) {
				ids.add(row.blueprintEntityId());
			}
		}
		if (ids.isEmpty()) {
			return result;
		}
		ContinuumModelStore.Parts parts = this.model.get().parts();
		UUID property = parts.architectureGovernanceStatus();
		Map<Integer, BlueprintRow> stored = this.store.blueprints(ids, (property != null) ? property : new UUID(0, 0));
		String approved = approvedValue(parts);
		boolean readable = property != null && this.access.of(principal).readableCompletely(property);
		for (PlateauRow row : rows) {
			Integer id = row.blueprintEntityId();
			BlueprintRow entity = (id != null) ? stored.get(id) : null;
			if (entity == null) {
				continue;
			}
			result.put(row.id(), blueprint(entity, parts, approved, readable));
		}
		return result;
	}

	/** The blueprint of one plateau, or {@code null}. */
	@Transactional(readOnly = true)
	public Blueprint of(OeaPrincipal principal, PlateauRow row) {
		return of(principal, List.of(row)).get(row.id());
	}

	private static Blueprint blueprint(BlueprintRow entity, ContinuumModelStore.Parts parts, String approved,
			boolean readable) {
		if (entity.deleted()) {
			return new Blueprint(entity.id(), null, DELETED);
		}
		if (parts.referenceArchitecture() == null || parts.architectureGovernanceStatus() == null || approved == null
				|| !readable) {
			return new Blueprint(entity.id(), entity.name(), UNKNOWN);
		}
		return new Blueprint(entity.id(), entity.name(),
				approved.equals(entity.status()) ? APPROVED : NOT_APPROVED);
	}

	private String approvedValue(ContinuumModelStore.Parts parts) {
		return (parts.architectureGovernanceStatus() != null && parts.approvedStatus() != null)
				? this.store.enumValueText(parts.architectureGovernanceStatus(), parts.approvedStatus()) : null;
	}

	/**
	 * Checks that the entity can be chosen as blueprint when the plateau is written: an active entity of the
	 * reference architecture metatype (or a subtype) whose architecture governance status is the approved value,
	 * readable by the writer without an override role. The answer does not tell an unknown, deleted, unapproved or
	 * unreadable entity apart.
	 *
	 * @throws InvalidPlateauException naming {@code blueprintId} when the entity cannot be chosen
	 */
	@Transactional(readOnly = true)
	public void requireSelectable(OeaPrincipal principal, int entityId) {
		ContinuumModelStore.Parts parts = this.model.get().parts();
		String approved = approvedValue(parts);
		if (parts.referenceArchitecture() == null || approved == null
				|| !this.access.of(principal).readableCompletely(parts.architectureGovernanceStatus())) {
			throw new InvalidPlateauException("blueprintId", NOT_SELECTABLE);
		}
		BlueprintRow entity = this.store.blueprints(List.of(entityId), parts.architectureGovernanceStatus())
			.get(entityId);
		Set<UUID> types = ContinuumNotices.family(parts.referenceArchitecture(), this.metatypes.bases());
		if (entity == null || entity.deleted() || !types.contains(entity.metatypeId())
				|| !approved.equals(entity.status())) {
			throw new InvalidPlateauException("blueprintId", NOT_SELECTABLE);
		}
	}

	/**
	 * The target of a plateau: its blueprint and the active ABBs and patterns of the continuum model (and subtypes)
	 * the reference architecture is composed of, each group at most {@link #LISTED_TARGET} by name and then ID, with
	 * the numbers. Without blueprint, with a deleted one or while a part is unset the lists are empty.
	 *
	 * @throws NoSuchElementException for an unknown plateau (404)
	 */
	@Transactional(readOnly = true)
	public Target target(OeaPrincipal principal, UUID plateauId) {
		PlateauRow plateau = this.plateaus.find(plateauId)
			.orElseThrow(() -> new NoSuchElementException("plateau " + plateauId));
		Blueprint blueprint = of(principal, plateau);
		boolean realized = "realized".equals(plateau.status());
		if (blueprint == null || DELETED.equals(blueprint.state())) {
			return new Target(blueprint, List.of(), List.of(), 0, 0, realized ? null : 0);
		}
		ContinuumModelStore.Parts parts = this.model.get().parts();
		Map<UUID, UUID> bases = this.metatypes.bases();
		Set<UUID> composedOf = ContinuumNotices.family(parts.composedOf(), bases);
		int id = blueprint.entityId();
		// all composed ABBs, so that the covered number counts the ones beyond the listed 200 too
		ContinuumStore.Related abbs = this.store
			.related(List.of(id), composedOf, ContinuumNotices.family(parts.abb(), bases), false, Integer.MAX_VALUE)
			.get(id);
		ContinuumStore.Related patterns = this.store
			.related(List.of(id), composedOf, ContinuumNotices.family(parts.pattern(), bases), false, LISTED_TARGET)
			.get(id);
		List<ContinuumStore.Ref> all = (abbs != null) ? abbs.items() : List.of();
		Set<Integer> covered = Set.of();
		if (!realized && !all.isEmpty()) {
			// the coverage in the content of the plateau (design D8 of us-118-abb-coverage): one scope, one aggregate
			AnalysisScopes.Scope scope = this.scopes.forPlateau(plateau);
			covered = this.analysis.covered(all.stream().map(ContinuumStore.Ref::entityId).toList(),
					ContinuumNotices.family(parts.conformsTo(), bases),
					ContinuumNotices.family(parts.implementsType(), bases),
					ContinuumNotices.family(parts.instanceOf(), bases), scope.retired());
		}
		Set<Integer> coveredIds = covered;
		List<TargetAbb> listed = all.stream()
			.limit(LISTED_TARGET)
			.map((ref) -> new TargetAbb(ref.entityId(), ref.name(), realized ? null : coveredIds.contains(ref.entityId())))
			.toList();
		return new Target(blueprint, listed, refs(patterns), all.size(), (patterns != null) ? patterns.count() : 0,
				realized ? null : covered.size());
	}

	private static List<Ref> refs(ContinuumStore.Related related) {
		return (related != null) ? related.items().stream().map((ref) -> new Ref(ref.entityId(), ref.name())).toList()
				: List.of();
	}

}
