package io.oea.app.shared;

import java.util.List;

/** A request field the contract cannot express as invalid, such as a blank reason or a cursor (400, {@code validation-failed}). */
public class InvalidRequestFieldException extends InvalidInputException {

	private final List<String> fields;

	public InvalidRequestFieldException(String field, String message) {
		super(message);
		this.fields = List.of(field);
	}

	@Override
	public Kind kind() {
		return Kind.REQUEST;
	}

	@Override
	public String title() {
		return "Invalid request";
	}

	@Override
	public List<String> invalidFields() {
		return this.fields;
	}

}
