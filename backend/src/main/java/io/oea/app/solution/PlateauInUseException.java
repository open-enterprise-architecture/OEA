package io.oea.app.solution;

import io.oea.app.shared.ConflictException;

/**
 * The predecessor of a plateau cannot change while a solution targets it (design D2 of
 * us-084-plateaus, BR-04 of the plateau). Nothing was changed.
 */
public class PlateauInUseException extends ConflictException {

	PlateauInUseException(String name) {
		super("Solutions target the plateau '" + name + "', so its predecessor cannot change");
	}

	@Override
	public String type() {
		return "plateau-in-use";
	}

	@Override
	public String title() {
		return "Plateau in use";
	}

}
