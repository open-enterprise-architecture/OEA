package io.oea.app.documentation;

import java.util.List;

/**
 * A documentation write that cannot be applied; nothing was changed (design D2 of
 * us-071-entity-documentation). The reason gives the status and the problem type.
 */
public class EntityDocumentationException extends RuntimeException {

	public enum Reason {

		/** A value a rule refuses, named in {@link #getInvalidFields()} (422 {@code validation-failed}). */
		INVALID,
		/** The state conflicts: a taken alias, an existing document, a read-only document (409 {@code conflict}). */
		CONFLICT,
		/** {@code If-Match} names another version than the current one (412 {@code stale-version}). */
		STALE_VERSION,
		/** A write came without {@code If-Match} (428 {@code precondition-required}). */
		PRECONDITION_REQUIRED,
		/** The solution of a solution document is {@code implemented} or {@code archived} (409 {@code solution-completed}). */
		SOLUTION_COMPLETED

	}

	private final Reason reason;

	private final List<String> invalidFields;

	private final Long currentVersion;

	private EntityDocumentationException(Reason reason, String message, List<String> invalidFields,
			Long currentVersion) {
		super(message);
		this.reason = reason;
		this.invalidFields = List.copyOf(invalidFields);
		this.currentVersion = currentVersion;
	}

	static EntityDocumentationException invalid(String field, String message) {
		return new EntityDocumentationException(Reason.INVALID, message, List.of(field), null);
	}

	static EntityDocumentationException conflict(String field, String message) {
		return new EntityDocumentationException(Reason.CONFLICT, message, List.of(field), null);
	}

	static EntityDocumentationException solutionCompleted() {
		return new EntityDocumentationException(Reason.SOLUTION_COMPLETED, "This solution is completed and can no longer be changed",
				List.of(), null);
	}

	static EntityDocumentationException preconditionRequired(String element) {
		return new EntityDocumentationException(Reason.PRECONDITION_REQUIRED,
				"The write requires If-Match with the current version of the " + element + ".", List.of(), null);
	}

	static EntityDocumentationException staleVersion(String element, long currentVersion) {
		return new EntityDocumentationException(Reason.STALE_VERSION,
				"The " + element + " was changed meanwhile; its current version is " + currentVersion + ".", List.of(),
				currentVersion);
	}

	public Reason getReason() {
		return this.reason;
	}

	public List<String> getInvalidFields() {
		return this.invalidFields;
	}

	/** The current version for {@link Reason#STALE_VERSION}, or {@code null}. */
	public Long getCurrentVersion() {
		return this.currentVersion;
	}

}
