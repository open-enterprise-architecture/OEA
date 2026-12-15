package io.oea.app.entity;

import io.oea.core.continuum.ContinuumStore;
import io.oea.core.continuum.ContinuumStore.Successor;
import io.oea.core.metamodel.ContinuumModelStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The refinement rule of the continuum on the write paths of connections (design D8 of
 * us-108-sbb-governance-protection, replacing D4 of us-107-continuum-building-blocks): a connection of
 * the refines metatype of the continuum model, or a subtype, must not close a cycle of refinements. An
 * entity refines any number of entities, so the refinements form a directed graph that must stay acyclic.
 * A rule whose part of the continuum model is unset does not apply. The industry rule lives in
 * {@link EntityValidator}, which sees every entity write; the assignment rules of the TRM categories are delegated
 * to {@link TrmRules}. The package is {@code app.entity} so that the
 * library of {@code app.continuum}, which writes through {@link EntityBatch}, creates no cycle between
 * packages (ADR-028).
 */
@Component
public class ContinuumRules {

	/** The code of a refinement that closes a cycle. */
	public static final String CYCLE = "REFINEMENT_CYCLE";

	/** The reason of a connection of a restored cascade that would close a cycle. */
	public static final String CYCLE_REASON = "refinement-cycle";

	/** At most this many entities are named in the message of a cycle. */
	static final int NAMED_ENTITIES = 20;

	private final ContinuumModelStore model;

	private final ContinuumStore store;

	private final TrmRules trm;

	public ContinuumRules(ContinuumModelStore model, ContinuumStore store, TrmRules trm) {
		this.model = model;
		this.store = store;
		this.trm = trm;
	}

	/** A violated rule: its code, its message and the reason a restore names for it. */
	public record Violation(String code, String message, String restoreReason) {
	}

	/**
	 * Whether a connection of this metatype is checked against the connections written before it, so that a
	 * restored cascade restores each accepted one at once: a refinement or an assignment of a TRM category.
	 */
	public boolean restoresAtOnce(MetatypeRules rules, UUID connectionMetatype) {
		return isRefinement(rules, connectionMetatype) || this.trm.isAssignment(rules, connectionMetatype);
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
			// the assignments of a TRM category (design D3 of us-115-trm-categories) run at every call site of this rule
			return this.trm.checkAssignment(rules, connectionMetatype, sourceId, targetId);
		}
		Set<UUID> family = rules.withSubtypes(refines);
		this.store.lockRefinements();
		List<Integer> cycle = cycle(family, sourceId, targetId);
		if (cycle != null) {
			return Optional.of(new Violation(CYCLE, "Cycle detected: " + describe(cycle), CYCLE_REASON));
		}
		return Optional.empty();
	}

	/**
	 * The entities of the shortest cycle the new connection would close, source first, or {@code null}.
	 * A breadth-first search from the target along the active refinements for the source, with a visited
	 * set, so every entity is visited once and the search is bounded by the number of refinements; one
	 * query answers a whole level.
	 */
	private List<Integer> cycle(Set<UUID> family, int sourceId, int targetId) {
		List<Integer> path = new ArrayList<>();
		path.add(sourceId);
		if (sourceId == targetId) {
			return path;
		}
		Map<Integer, Integer> from = new HashMap<>();
		Set<Integer> visited = new HashSet<>();
		visited.add(targetId);
		Set<Integer> level = new LinkedHashSet<>();
		level.add(targetId);
		while (!level.isEmpty()) {
			Set<Integer> next = new LinkedHashSet<>();
			for (Successor successor : this.store.activeFrom(level, family)) {
				if (successor.targetId() == sourceId) {
					List<Integer> chain = new ArrayList<>();
					for (Integer current = successor.sourceId(); current != null; current = from.get(current)) {
						chain.add(0, current);
					}
					path.addAll(chain);
					return path;
				}
				if (visited.add(successor.targetId())) {
					from.put(successor.targetId(), successor.sourceId());
					next.add(successor.targetId());
				}
			}
			level = next;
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
