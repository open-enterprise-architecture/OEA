package io.oea.app.access;

import io.oea.app.shared.ConflictException;

/** The request conflicts with the current state (409), e.g. an identity pair that is already bound. */
public class AccessConflictException extends ConflictException {

	public AccessConflictException(String message) {
		super(message);
	}

	@Override
	public String type() {
		return "conflict";
	}

	@Override
	public String title() {
		return "Conflict";
	}

}
