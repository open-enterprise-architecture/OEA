package io.oea.app.entity;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/**
 * A deletion or a cleared parent takes the last mandatory connection of an entity that stays (US-189 AC5; design D5
 * of us-189-mandatory-connections). Nothing changed.
 */
public class MandatoryConnectionException extends InvalidInputException {

	/** The code of a missing mandatory connection, here and in the issues of a write. */
	public static final String CODE = "MANDATORY_CONNECTION_MISSING";

	private final String field;

	public MandatoryConnectionException(String field, MandatoryConnections.Gap gap) {
		super("\"" + gap.entityName() + "\" would lose its last mandatory connection " + gap.label() + ".");
		this.field = field;
	}

	@Override
	public Kind kind() {
		return Kind.CONTENT;
	}

	@Override
	public String title() {
		return "Mandatory connection";
	}

	@Override
	public List<String> invalidFields() {
		return List.of(this.field);
	}

	@Override
	public List<Error> errors() {
		return List.of(new Error(this.field, CODE, getMessage()));
	}

	/** The issue of a diagram save. */
	public Issue issue() {
		return new Issue(this.field, CODE, getMessage());
	}

}
