package io.oea.app.shared;

import java.util.List;

/** The request violates a rule of access administration (422); names the offending fields. */
public class InvalidAccessRequestException extends InvalidInputException {

	private final List<String> fields;

	public InvalidAccessRequestException(String field, String message) {
		this(List.of(field), message);
	}

	public InvalidAccessRequestException(List<String> fields, String message) {
		super(message);
		this.fields = List.copyOf(fields);
	}

	public List<String> getFields() {
		return this.fields;
	}

	@Override
	public Kind kind() {
		return Kind.CONTENT;
	}

	@Override
	public String title() {
		return "Invalid request";
	}

	@Override
	public List<String> invalidFields() {
		return getFields();
	}

}
