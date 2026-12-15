package io.oea.app.entity;

import io.oea.core.continuum.ContinuumStore;
import io.oea.core.metamodel.ContinuumModelStore;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The rules of the technical reference model on the write paths (design D2 and D3 of us-115-trm-categories; US-115,
 * US-116): the parent and the level of a TRM category, and the SBB assignments of a category. A TRM category is an
 * entity of the {@code trmCategory} metatype of the continuum model or a subtype; a rule whose part is unset does not
 * apply. The class lives in {@code app.entity} beside {@link ContinuumRules}, which delegates the assignment rules to
 * it, so that every call site of the refinement rule gets them and {@code app.hierarchy} and {@code app.continuum}
 * create no package cycle (ADR-028).
 */
@Component
public class TrmRules {

	/** The deepest level of the TRM; the top level is level 1 (BO trm-category, BR-03). */
	public static final int MAX_LEVEL = 5;

	/** A parent that violates the hierarchy of the TRM. */
	public static final String PARENT_INVALID = "TRM_PARENT_INVALID";

	/** A category that would end below {@link #MAX_LEVEL}. */
	public static final String DEPTH_EXCEEDED = "TRM_DEPTH_EXCEEDED";

	/** A second preferred standard of a category. */
	public static final String PREFERRED_NOT_UNIQUE = "TRM_PREFERRED_NOT_UNIQUE";

	/** An SBB assigned twice from the same category. */
	public static final String SBB_NOT_EXCLUSIVE = "TRM_SBB_NOT_EXCLUSIVE";

	/** The reason of a restored connection that would give a category a second preferred standard. */
	public static final String PREFERRED_NOT_UNIQUE_REASON = "trm-preferred-not-unique";

	/** The reason of a restored connection that would assign an SBB twice from the same category. */
	public static final String SBB_NOT_EXCLUSIVE_REASON = "trm-sbb-not-exclusive";

	private final ContinuumModelStore model;

	private final ContinuumStore store;

	public TrmRules(ContinuumModelStore model, ContinuumStore store) {
		this.model = model;
		this.store = store;
	}

	/** A violation of a rule of the parent: the code and the message, always for the field {@code parentEntityId}. */
	public record ParentViolation(String code, String message) {
	}

	/** Whether the metatype is the TRM category metatype of the continuum model or a subtype. */
	public boolean isCategory(MetatypeRules rules, UUID metatypeId) {
		return rules.isA(metatypeId, this.model.get().parts().trmCategory());
	}

	/**
	 * Checks the parent of the entity of {@code childMetatype} ({@code null} for a new entity that is no category,
	 * such as a structuring aid): a category has a category as parent, no other entity has one, and the subtree of a
	 * category ends at most on level {@link #MAX_LEVEL}.
	 *
	 * @param parentLevel the level of the parent (the top level is 1)
	 * @param subtreeLevels the number of levels of the subtree of the child, the child included
	 * @return the violation, or empty when no rule applies or all hold
	 */
	public Optional<ParentViolation> checkParent(MetatypeRules rules, UUID childMetatype, UUID parentMetatype,
			int parentLevel, int subtreeLevels) {
		UUID category = this.model.get().parts().trmCategory();
		if (category == null) {
			return Optional.empty();
		}
		boolean child = rules.isA(childMetatype, category);
		boolean parent = rules.isA(parentMetatype, category);
		if (child != parent) {
			return Optional.of(new ParentViolation(PARENT_INVALID, child
					? "The parent of a TRM category must be a TRM category."
					: "A TRM category cannot be the parent of another entity."));
		}
		if (child && parentLevel + subtreeLevels > MAX_LEVEL) {
			return Optional.of(new ParentViolation(DEPTH_EXCEEDED,
					"The TRM would be more than " + MAX_LEVEL + " levels deep."));
		}
		return Optional.empty();
	}

	/** Whether a TRM category of this metatype would end below {@link #MAX_LEVEL} under a parent of this level. */
	public boolean tooDeep(MetatypeRules rules, UUID metatypeId, int parentLevel, int subtreeLevels) {
		return isCategory(rules, metatypeId) && parentLevel + subtreeLevels > MAX_LEVEL;
	}

	/** Whether the metatype is the preferred-standard, accepted-alternative or deprecated-option type, or a subtype. */
	public boolean isAssignment(MetatypeRules rules, UUID connectionMetatype) {
		return assignments(rules, this.model.get().parts()).contains(connectionMetatype);
	}

	/**
	 * Checks the connection of {@code connectionMetatype} from the category {@code sourceId} to the SBB
	 * {@code targetId} against the active assignments of the category, which include those the same transaction
	 * has written before: at most one preferred standard, and every SBB at most once among the three types. Takes
	 * the lock of the assignments of the category before it reads.
	 *
	 * @return the violation, or empty when the connection is no assignment or the rules hold
	 */
	public Optional<ContinuumRules.Violation> checkAssignment(MetatypeRules rules, UUID connectionMetatype,
			int sourceId, int targetId) {
		ContinuumModelStore.Parts parts = this.model.get().parts();
		Set<UUID> all = assignments(rules, parts);
		if (!all.contains(connectionMetatype)) {
			return Optional.empty();
		}
		this.store.lockAssignments(sourceId);
		if (rules.isA(connectionMetatype, parts.preferredStandard())
				&& this.store.countActiveFrom(sourceId, rules.withSubtypes(parts.preferredStandard()), null) > 0) {
			return Optional.of(new ContinuumRules.Violation(PREFERRED_NOT_UNIQUE,
					"The category already has a preferred standard.", PREFERRED_NOT_UNIQUE_REASON));
		}
		if (this.store.countActiveFrom(sourceId, all, targetId) > 0) {
			return Optional.of(new ContinuumRules.Violation(SBB_NOT_EXCLUSIVE,
					"The SBB is already assigned to the category as preferred standard, accepted alternative or "
							+ "deprecated option.", SBB_NOT_EXCLUSIVE_REASON));
		}
		return Optional.empty();
	}

	private static Set<UUID> assignments(MetatypeRules rules, ContinuumModelStore.Parts parts) {
		Set<UUID> all = new HashSet<>();
		for (UUID part : new UUID[] { parts.preferredStandard(), parts.acceptedAlternative(), parts.deprecatedOption() }) {
			if (part != null) {
				all.addAll(rules.withSubtypes(part));
			}
		}
		return all;
	}

}
