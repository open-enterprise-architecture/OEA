package io.oea.app.dataproblem;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/** A read of the data problems with two views at once (400). */
public class InvalidDataProblemQueryException extends InvalidInputException {

	private final List<String> fields;

	InvalidDataProblemQueryException(String message, List<String> fields) {
		super(message);
		this.fields = List.copyOf(fields);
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
		return this.fields;
	}

}
