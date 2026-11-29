package io.oea.app.entitydetails;

import io.oea.app.entity.Issue;
import java.util.List;

/**
 * A read of an entity that cannot be answered; nothing was changed. {@code INVALID_REQUEST} is a
 * query outside the contract that bean validation cannot see, such as a cursor of another query
 * (400); {@code INVALID} a value the rules refuse, such as a metatype of the wrong kind (422).
 */
public class EntityViewException extends RuntimeException {

	public enum Reason {

		/** A value outside the contract (400 {@code validation-failed}). */
		INVALID_REQUEST,
		/** A value a rule refuses (422 {@code validation-failed}). */
		INVALID

	}

	private final Reason reason;

	private final List<Issue> issues;

	public EntityViewException(Reason reason, String message, List<Issue> issues) {
		super(message);
		this.reason = reason;
		this.issues = List.copyOf(issues);
	}

	public static EntityViewException invalid(String field, String code, String message) {
		return new EntityViewException(Reason.INVALID, message, List.of(new Issue(field, code, message)));
	}

	public static EntityViewException invalidQuery(String field) {
		String message = "The " + field + " does not belong to this query.";
		return new EntityViewException(Reason.INVALID_REQUEST, message, List.of(new Issue(field, "INVALID_CURSOR", message)));
	}

	public Reason getReason() {
		return this.reason;
	}

	public List<Issue> getIssues() {
		return this.issues;
	}

	public List<String> getInvalidFields() {
		return this.issues.stream().map(Issue::field).distinct().toList();
	}

}
