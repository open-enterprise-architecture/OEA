package io.oea.app.access;

import io.oea.app.shared.ConflictException;

/** The status transition of a person is not allowed (409, problem type {@code invalid-status-transition}). */
public class InvalidStatusTransitionException extends ConflictException {

	public InvalidStatusTransitionException(String from, String to) {
		super("A person in status " + from + " cannot be set to " + to + ".");
	}

	@Override
	public String type() {
		return "invalid-status-transition";
	}

	@Override
	public String title() {
		return "Status change not allowed";
	}

}
