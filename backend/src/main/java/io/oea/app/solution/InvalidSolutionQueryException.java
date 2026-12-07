package io.oea.app.solution;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/** A query of the baseline with a cursor of another query, of another page or one that does not parse. */
public class InvalidSolutionQueryException extends InvalidInputException {

	private final List<String> fields;

	InvalidSolutionQueryException(String field) {
		super("The parameter '" + field + "' is invalid.");
		this.fields = List.of(field);
	}

	/** The rejected parameters, for {@code invalidFields}. */
	public List<String> getFields() {
		return this.fields;
	}

	@Override
	public Kind kind() {
		return Kind.REQUEST;
	}

	@Override
	public String title() {
		return "Invalid query";
	}

	@Override
	public List<String> invalidFields() {
		return getFields();
	}

}
