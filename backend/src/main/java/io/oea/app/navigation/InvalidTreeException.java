package io.oea.app.navigation;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/**
 * A change of the navigation tree is invalid: a field such as {@code name}, {@code parentId} or
 * {@code referenceId}, or the deletion of the root (without field). Nothing was stored.
 */
public class InvalidTreeException extends InvalidInputException {

	private final List<String> invalidFields;

	private InvalidTreeException(String message, List<String> invalidFields) {
		super(message);
		this.invalidFields = List.copyOf(invalidFields);
	}

	static InvalidTreeException invalid(String field, String message) {
		return new InvalidTreeException(message, List.of(field));
	}

	static InvalidTreeException rootProtected() {
		return new InvalidTreeException("The root folder cannot be deleted.", List.of());
	}

	static InvalidTreeException rootNotMovable() {
		return new InvalidTreeException("The root folder cannot be moved.", List.of());
	}

	public List<String> getInvalidFields() {
		return this.invalidFields;
	}

	@Override
	public Kind kind() {
		return Kind.CONTENT;
	}

	@Override
	public String title() {
		return "Invalid navigation tree change";
	}

	@Override
	public List<String> invalidFields() {
		return getInvalidFields();
	}

}
