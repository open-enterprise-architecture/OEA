package io.oea.app.solution;

import io.oea.app.shared.ConflictException;

/**
 * The solution is {@code implemented} or {@code archived} and accepts no change (solution:BR-03;
 * design D4 of us-040-entity-deltas). Nothing was changed.
 */
public class SolutionCompletedException extends ConflictException {

	public SolutionCompletedException() {
		super("This solution is completed and can no longer be changed");
	}

	@Override
	public String type() {
		return "solution-completed";
	}

	@Override
	public String title() {
		return "Solution completed";
	}

}
