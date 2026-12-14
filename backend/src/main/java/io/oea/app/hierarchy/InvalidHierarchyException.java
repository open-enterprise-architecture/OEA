package io.oea.app.hierarchy;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/**
 * A parent change, a structuring aid or its deletion that violates a rule (422 with the rejected
 * field, design D3 of us-135-component-hierarchy). Nothing changed.
 */
public class InvalidHierarchyException extends InvalidInputException {

	private final List<String> invalidFields;

	private final String code;

	InvalidHierarchyException(String field, String message) {
		this(field, null, message);
	}

	/** With the code of the rule that failed ({@code TRM_PARENT_INVALID}, {@code TRM_DEPTH_EXCEEDED}), written to {@code errors}. */
	InvalidHierarchyException(String field, String code, String message) {
		super(message);
		this.invalidFields = List.of(field);
		this.code = code;
	}

	/** The code of the rule that failed, or {@code null}. */
	public String getCode() {
		return this.code;
	}

	@Override
	public List<Error> errors() {
		return (this.code != null) ? List.of(new Error(this.invalidFields.get(0), this.code, getMessage())) : null;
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
