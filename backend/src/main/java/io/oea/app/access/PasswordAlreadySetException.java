package io.oea.app.access;

import io.oea.app.shared.ConflictException;

/** The person already has a local password (409, problem type {@code password-already-set}). */
public class PasswordAlreadySetException extends ConflictException {

	public PasswordAlreadySetException() {
		super("The person already has a password. A reset by an administrator follows with a later change.");
	}

	@Override
	public String type() {
		return "password-already-set";
	}

	@Override
	public String title() {
		return "Password already set";
	}

}
