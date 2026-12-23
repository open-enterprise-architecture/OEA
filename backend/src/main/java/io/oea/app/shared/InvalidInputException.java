package io.oea.app.shared;

import java.util.List;

/**
 * Base of the feature exceptions that answer with a {@code validation-failed} problem document:
 * 400 for a request that cannot be read ({@link Kind#REQUEST}) or 422 for a content that violates
 * a rule ({@link Kind#CONTENT}). The detail is the message; the subclass gives the title and the
 * rejected fields and, optionally, the issues. One handler in the API layer maps all subclasses.
 */
public abstract class InvalidInputException extends RuntimeException {

	/** The status class of the problem. */
	public enum Kind {

		/** 400: the request itself is invalid, e.g. a query parameter. */
		REQUEST,

		/** 422: the content violates a rule. */
		CONTENT

	}

	/** An issue of a rejected field, as written to {@code errors}. */
	public record Error(String field, String code, String message) {
	}

	protected InvalidInputException(String message) {
		super(message);
	}

	/** Whether the problem is a 400 or a 422. */
	public abstract Kind kind();

	/** The title of the problem. */
	public abstract String title();

	/** The rejected fields, for {@code invalidFields}; written even if empty. */
	public abstract List<String> invalidFields();

	/** Further members of the problem document, e.g. the ID of the existing resource; empty for none. */
	public java.util.Map<String, Object> extensions() {
		return java.util.Map.of();
	}

	/** The issues, for {@code errors}; {@code null} omits the member, an empty list writes it empty. */
	public List<Error> errors() {
		return null;
	}

}
