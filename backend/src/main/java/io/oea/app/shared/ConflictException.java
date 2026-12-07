package io.oea.app.shared;

/**
 * Base of the feature exceptions that answer with a 409 problem document of their own type: the
 * request conflicts with the current state. The detail is the message; the subclass gives the
 * problem type and the title. One handler in the API layer maps all subclasses.
 */
public abstract class ConflictException extends RuntimeException {

	protected ConflictException(String message) {
		super(message);
	}

	/** The problem type, without the {@code urn:oea:problem:} prefix. */
	public abstract String type();

	/** The title of the problem. */
	public abstract String title();

}
