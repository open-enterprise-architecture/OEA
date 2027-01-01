package io.oea.app.personaldata;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/** A search of persons with a text that is too short or too long (400 naming {@code q}). */
public class InvalidPersonSearchException extends InvalidInputException {

	private static final long serialVersionUID = 1L;

	InvalidPersonSearchException() {
		super("The search text needs 2 to 100 characters.");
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
		return List.of("q");
	}

}
