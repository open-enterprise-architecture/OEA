package io.oea.app.solution;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/** A request to resolve entity names with no or more than 200 IDs, or an ID out of range (400). */
public class InvalidMentionQueryException extends InvalidInputException {

	private final List<String> fields;

	InvalidMentionQueryException(String field, String message) {
		super(message);
		this.fields = List.of(field);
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
