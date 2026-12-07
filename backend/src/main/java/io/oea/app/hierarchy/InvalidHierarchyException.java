package io.oea.app.hierarchy;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/**
 * A parent change, a structuring aid or its deletion that violates a rule (422 with the rejected
 * field, design D3 of us-135-component-hierarchy). Nothing changed.
 */
public class InvalidHierarchyException extends InvalidInputException {

	private final List<String> invalidFields;

	InvalidHierarchyException(String field, String message) {
		super(message);
		this.invalidFields = List.of(field);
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
		return "Invalid hierarchy change";
	}

	@Override
	public List<String> invalidFields() {
		return getInvalidFields();
	}

}
