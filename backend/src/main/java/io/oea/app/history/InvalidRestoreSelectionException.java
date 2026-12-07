package io.oea.app.history;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/**
 * A partial restore with an empty selection, or with a key that is not a field whose current
 * value differs from the target version (422 naming {@code fields}, design D2 of
 * us-104-partial-restore).
 */
public class InvalidRestoreSelectionException extends InvalidInputException {

	InvalidRestoreSelectionException() {
		super("The selection must name at least one field whose value differs from the target version.");
	}

	@Override
	public Kind kind() {
		return Kind.CONTENT;
	}

	@Override
	public String title() {
		return "Invalid selection";
	}

	@Override
	public List<String> invalidFields() {
		return List.of("fields");
	}

}
