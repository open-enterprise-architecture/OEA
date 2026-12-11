package io.oea.app.entity;

import io.oea.core.continuum.ContinuumStore;
import io.oea.core.continuum.ContinuumStore.Refinement;
import io.oea.core.metamodel.ContinuumModelStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The refinement rules of the continuum on the write paths of connections (design D4 of
 * us-107-continuum-building-blocks): a connection of the refines metatype of the continuum model, or
 * a subtype, must not close a cycle of refinements and an entity refines at most one entity. A rule
 * whose part of the continuum model is unset does not apply. The industry rule lives in
 * {@link EntityValidator}, which sees every entity write. The package is {@code app.entity} so that
 * the library of {@code app.continuum}, which writes through {@link EntityBatch}, creates no cycle
 * between packages (ADR-028).
 */
@Component
public class ContinuumRules {

	/** The code of a refinement that closes a cycle. */
	public static final String CYCLE = "REFINEMENT_CYCLE";

	/** The code of a second refinement of one entity. */
	public static final String NOT_UNIQUE = "REFINEMENT_NOT_UNIQUE";

	/** The reason of a connection of a restored cascade that would close a cycle. */
	public static final String CYCLE_REASON = "refinement-cycle";

	/** The reason of a connection of a restored cascade that would give its source a second refinement. */
	public static final String NOT_UNIQUE_REASON = "refinement-not-unique";

	/** At most this many entities are named in the message of a cycle. */
	static final int NAMED_ENTITIES = 20;

	private final ContinuumModelStore model;

	private final ContinuumStore store;

	public ContinuumRules(ContinuumModelStore model, ContinuumStore store) {
		this.model = model;
		this.store = store;
	}

	/** A violated rule: its code and its message. */
	public record Violation(String code, String message) {

		/** The reason a restore names for this violation. */
		public String restoreReason() {
			return CYCLE.equals(this.code) ? CYCLE_REASON : NOT_UNIQUE_REASON;
		}

	}

	/** Whether the metatype is the refines metatype of the continuum model or a subtype. */
	public boolean isRefinement(MetatypeRules rules, UUID connectionMetatype) {
		return rules.isA(connectionMetatype, this.model.get().parts().refines());
	}

	/**
	 * Checks the connection of {@code connectionMetatype} from the active entity {@code sourceId} to
	 * the active entity {@code targetId} against the state of the repository, which includes the
	 * connections the same transaction has written before. Takes the lock of the refinements before
	 * it reads.
	 *
	 * @return the violation, or empty when the rule does not apply or holds
	 */
	public Optional<Violation> check(MetatypeRules rules, UUID connectionMetatype, int sourceId, int targetId) {
		UUID refines = this.model.get().parts().refines();
		if (refines == null || !rules.isA(connectionMetatype, refines)) {
			return Optional.empty();
		}
		Set<UUID> family = rules.withSubtypes(refines);
		this.store.lockRefinements();
		List<Integer> cycle = cycle(family, sourceId, targetId);
		if (cycle != null) {
			return Optional.of(new Violation(CYCLE, "Cycle detected: " + describe(cycle)));
		}
		List<Refinement> existing = this.store.activeFrom(sourceId, family);
		if (!existing.isEmpty()) {
			return Optional.of(new Violation(NOT_UNIQUE,
					"The entity already refines " + existing.get(0).targetName() + "."));
		}
		return Optional.empty();
	}

	/** The entities of the cycle the new connection would close, source first, or {@code null}. */
	private List<Integer> cycle(Set<UUID> family, int sourceId, int targetId) {
		List<Integer> path = new ArrayList<>();
		path.add(sourceId);
		if (sourceId == targetId) {
			return path;
		}
		Set<Integer> seen = new HashSet<>(path);
		int current = targetId;
		// one chain: an entity refines at most one entity, so the walk is bounded by the number of entities
		while (seen.add(current)) {
			path.add(current);
			List<Refinement> next = this.store.activeFrom(current, family);
			if (next.isEmpty()) {
				return null;
			}
			current = next.get(0).targetId();
			if (current == sourceId) {
				return path;
			}
		}
		return null;
	}

	private String describe(List<Integer> cycle) {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < Math.min(cycle.size(), NAMED_ENTITIES); i++) {
			names.add(this.store.name(cycle.get(i)));
		}
		String path = String.join(" → ", names);
		return (cycle.size() <= NAMED_ENTITIES) ? path + " → " + names.get(0) : path + " → …";
	}

}
