package io.oea.app.entity;

import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.core.continuum.ContinuumStore;
import io.oea.core.continuum.ContinuumStore.Use;
import io.oea.core.metamodel.ContinuumModelStore;
import io.oea.core.metamodel.MetatypeStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The derived notices of the continuum (design D1 to D3 of us-108-sbb-governance-protection; US-108
 * AC2, AC3): the products an entity uses that are prohibited, and an SBB without ABB reference; D6 of
 * us-109-patterns-reference-architectures adds the reference architecture without composition.
 * All are computed when read, so a status change shows at once; nothing is stored or audited. Lives
 * in {@code app/entity} beside {@link ContinuumRules}, so that the reads of entities, catalogs and the
 * library can use it without a package cycle (ADR-028).
 */
@Component
public class ContinuumNotices {

	/** At most this many products are named per entity. */
	public static final int NAMED_PRODUCTS = 20;

	private final ContinuumModelStore model;

	private final ContinuumStore store;

	private final MetatypeStore metatypes;

	private final PropertyAccess access;

	public ContinuumNotices(ContinuumModelStore model, ContinuumStore store, MetatypeStore metatypes,
			PropertyAccess access) {
		this.model = model;
		this.store = store;
		this.metatypes = metatypes;
		this.access = access;
	}

	/** The prohibited products an entity uses: the first ones by name, and how many are readable. */
	public record Prohibited(List<Use> items, int count) {

		public static final Prohibited NONE = new Prohibited(List.of(), 0);

	}

	/**
	 * The prohibited products of each entity among these that uses one; entities without are left out. A
	 * product counts only when it is active, is the target of an active instance-of connection and the
	 * reader may read its governance status without an override role (design D2); one query for all
	 * entities. Every part of the continuum model it needs must be set, else no entity uses a prohibited product.
	 */
	public Map<Integer, Prohibited> prohibited(OeaPrincipal principal, Collection<Integer> entityIds) {
		ContinuumModelStore.Parts parts = this.model.get().parts();
		if (entityIds.isEmpty() || parts.instanceOf() == null || parts.governanceStatus() == null
				|| parts.prohibitedStatus() == null) {
			return Map.of();
		}
		String value = this.store.enumValueText(parts.governanceStatus(), parts.prohibitedStatus());
		if (value == null) {
			return Map.of();
		}
		List<Use> uses = this.store.prohibitedUses(new HashSet<>(entityIds),
				family(parts.instanceOf(), this.metatypes.bases()), parts.governanceStatus(), value);
		if (uses.isEmpty()) {
			return Map.of();
		}
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		UUID property = parts.governanceStatus();
		if (snapshot.restricted(property)) {
			snapshot.prefetch(uses.stream().map(Use::targetId).distinct().toList());
		}
		Map<Integer, List<Use>> readable = new LinkedHashMap<>();
		for (Use use : uses) {
			// an override read is not counted and not audited: the derived notice must not flood the audit (D2)
			if (snapshot.readableFor(property, use.targetId()) && !snapshot.throughOverrideFor(property, use.targetId())) {
				readable.computeIfAbsent(use.sourceId(), (id) -> new ArrayList<>()).add(use);
			}
		}
		Map<Integer, Prohibited> result = new LinkedHashMap<>();
		readable.forEach((source, items) -> result.put(source, new Prohibited(
				List.copyOf(items.subList(0, Math.min(items.size(), NAMED_PRODUCTS))), items.size())));
		return result;
	}

	/** The TRM categories in which an entity deviates: the first ones by name, and how many there are. */
	public record Deviation(List<Use> items, int count) {
	}

	/**
	 * The TRM deviation of each entity among these that has one (design D5 of us-115-trm-categories); entities
	 * without are left out. One query for all entities; no property value is used, so the result is the same for
	 * every reader. Empty while the TRM category, classified-in or instance-of part is unset, or the preferred
	 * standard and the accepted alternative parts both are.
	 */
	public Map<Integer, Deviation> trmDeviation(Collection<Integer> entityIds) {
		ContinuumModelStore.Parts parts = this.model.get().parts();
		if (entityIds.isEmpty() || parts.trmCategory() == null || parts.classifiedIn() == null
				|| parts.instanceOf() == null || (parts.preferredStandard() == null && parts.acceptedAlternative() == null)) {
			return Map.of();
		}
		Map<UUID, UUID> bases = this.metatypes.bases();
		Set<UUID> standards = new HashSet<>(family(parts.preferredStandard(), bases));
		standards.addAll(family(parts.acceptedAlternative(), bases));
		Map<Integer, List<Use>> byEntity = new LinkedHashMap<>();
		for (Use use : this.store.trmDeviations(new HashSet<>(entityIds), family(parts.classifiedIn(), bases),
				family(parts.instanceOf(), bases), standards)) {
			byEntity.computeIfAbsent(use.sourceId(), (id) -> new ArrayList<>()).add(use);
		}
		Map<Integer, Deviation> result = new LinkedHashMap<>();
		byEntity.forEach((entity, items) -> result.put(entity,
				new Deviation(List.copyOf(items.subList(0, Math.min(items.size(), NAMED_PRODUCTS))), items.size())));
		return result;
	}

	/**
	 * The SBBs among these that have no ABB reference: active, of an SBB metatype of the continuum model, and the
	 * source of no active implements connection to an active entity; empty while the SBB or implements part is unset.
	 */
	public Set<Integer> withoutAbbReference(Collection<Integer> entityIds) {
		ContinuumModelStore.Parts parts = this.model.get().parts();
		if (entityIds.isEmpty() || parts.sbb() == null || parts.implementsType() == null) {
			return Set.of();
		}
		Map<UUID, UUID> bases = this.metatypes.bases();
		return this.store.withoutImplements(new HashSet<>(entityIds), family(parts.sbb(), bases),
				family(parts.implementsType(), bases));
	}

	/**
	 * The reference architectures among these that have no composition (design D6 of
	 * us-109-patterns-reference-architectures): active, of the reference architecture metatype of the continuum
	 * model, and the source of no active composed-of connection to an active ABB or pattern; empty while the
	 * reference architecture or composed-of part is unset.
	 */
	public Set<Integer> withoutComposition(Collection<Integer> entityIds) {
		ContinuumModelStore.Parts parts = this.model.get().parts();
		if (entityIds.isEmpty() || parts.referenceArchitecture() == null || parts.composedOf() == null) {
			return Set.of();
		}
		Map<UUID, UUID> bases = this.metatypes.bases();
		Set<UUID> targets = new HashSet<>(family(parts.abb(), bases));
		targets.addAll(family(parts.pattern(), bases));
		return this.store.withoutComposition(new HashSet<>(entityIds), family(parts.referenceArchitecture(), bases),
				family(parts.composedOf(), bases), targets);
	}

	/** The metatype and all metatypes below it. */
	public static Set<UUID> family(UUID base, Map<UUID, UUID> bases) {
		Set<UUID> family = new HashSet<>();
		if (base == null) {
			return family;
		}
		family.add(base);
		for (UUID id : bases.keySet()) {
			UUID next = id;
			int guard = 0;
			while (next != null && guard++ < 64) {
				if (next.equals(base)) {
					family.add(id);
					break;
				}
				next = bases.get(next);
			}
		}
		return family;
	}

}
