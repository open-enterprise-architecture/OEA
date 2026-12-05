package io.oea.app.solution;

import io.oea.app.documentation.SolutionDocumentMerge;
import java.util.List;

/**
 * A go-live with unresolved field conflicts or documentation conflicts (409 {@code merge-required}, design D4
 * of us-152-solution-go-live and us-071-solution-documentation); nothing changed.
 */
public class MergeRequiredException extends RuntimeException {

	private final List<SolutionGoLive.Conflict> conflicts;

	private final List<SolutionDocumentMerge.Conflict> documentationConflicts;

	MergeRequiredException(List<SolutionGoLive.Conflict> conflicts) {
		this(conflicts, List.of());
	}

	MergeRequiredException(List<SolutionGoLive.Conflict> conflicts,
			List<SolutionDocumentMerge.Conflict> documentationConflicts) {
		super("The solution has conflicts; resolve them before the go-live.");
		this.conflicts = List.copyOf(conflicts);
		this.documentationConflicts = List.copyOf(documentationConflicts);
	}

	public List<SolutionGoLive.Conflict> getConflicts() {
		return this.conflicts;
	}

	public List<SolutionDocumentMerge.Conflict> getDocumentationConflicts() {
		return this.documentationConflicts;
	}

}
