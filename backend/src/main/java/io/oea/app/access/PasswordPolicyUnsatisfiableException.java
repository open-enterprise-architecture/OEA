package io.oea.app.access;

import io.oea.app.shared.ConflictException;

/** No password can satisfy the effective password policy (409 {@code password-policy-unsatisfiable}, REQ-027 AC5). */
public class PasswordPolicyUnsatisfiableException extends ConflictException {

	public PasswordPolicyUnsatisfiableException(String message) {
		super(message);
	}

	@Override
	public String type() {
		return "password-policy-unsatisfiable";
	}

	@Override
	public String title() {
		return "Password policy cannot be satisfied";
	}

}
