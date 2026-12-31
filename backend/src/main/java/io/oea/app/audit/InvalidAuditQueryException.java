package io.oea.app.audit;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/** A read of the audit log with an invalid parameter, e.g. {@code from} after {@code to} or a foreign cursor (400). */
public class InvalidAuditQueryException extends InvalidInputException {

	private static final long serialVersionUID = 1L;

	private final List<String> fields;

	InvalidAuditQueryException(String field) {
		super("The parameter '" + field + "' is invalid.");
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
