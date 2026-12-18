package io.oea.app.diagram.collaboration;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/** An uploaded value that cannot be used (422): the entity is not shown, the property is not on the metatype or the value is invalid. */
public class InvalidCollaborationValueException extends InvalidInputException {

	private final String field;

	InvalidCollaborationValueException(String field, String message) {
		super(message);
		this.field = field;
	}

	@Override
	public Kind kind() {
		return Kind.CONTENT;
	}

	@Override
	public String title() {
		return "Invalid value";
	}

	@Override
	public List<String> invalidFields() {
		return List.of(this.field);
	}

}
