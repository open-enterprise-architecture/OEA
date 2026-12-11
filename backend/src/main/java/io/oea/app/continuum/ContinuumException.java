package io.oea.app.continuum;

import io.oea.app.entity.Issue;
import java.util.List;

/**
 * A request of the building block library that cannot be answered (design D5 and D9 of
 * us-107-continuum-building-blocks): a value outside the contract that bean validation cannot see
 * (400) or a request that violates a rule (422), with the issues that name the fields.
 */
public class ContinuumException extends RuntimeException {

	/** The kind of the failure. */
	public enum Reason {

		/** A value outside the contract, e.g. a cursor of another query (400 {@code validation-failed}). */
		INVALID_REQUEST,
		/** A request that violates a rule (422 {@code validation-failed}). */
		INVALID

	}

	private final Reason reason;

	private final List<Issue> issues;

	ContinuumException(Reason reason, String message, List<Issue> issues) {
		super(message);
		this.reason = reason;
		this.issues = List.copyOf(issues);
	}

	public Reason getReason() {
		return this.reason;
	}

	public List<Issue> getIssues() {
		return this.issues;
	}

	/** The paths of the faulty fields, without duplicates, in the order they were found. */
	public List<String> getInvalidFields() {
		return this.issues.stream().map(Issue::field).distinct().toList();
	}

}
