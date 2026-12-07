package io.oea.app.solution;

import io.oea.app.shared.ConflictException;

/**
 * A solution that targets a plateau goes live only with its plateau (US-157 AC3; design D4 of
 * us-086-plateau-go-live). Nothing was changed.
 */
public class PlateauSolutionException extends ConflictException {

	PlateauSolutionException() {
		super("This solution targets a plateau and goes live with its plateau");
	}

	@Override
	public String type() {
		return "plateau-solution";
	}

	@Override
	public String title() {
		return "Plateau solution";
	}

}
