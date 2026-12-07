package io.oea.app.login;

import io.oea.app.shared.ConflictException;

/** The instance has no relying party for passkeys (409 {@code passkeys-unavailable}, design D1 of us-022-passkeys). */
public class PasskeysUnavailableException extends ConflictException {

	public PasskeysUnavailableException() {
		super("Passkeys are not available: the instance has no public URL and no passkey settings.");
	}

	@Override
	public String type() {
		return "passkeys-unavailable";
	}

	@Override
	public String title() {
		return "Passkeys unavailable";
	}

}
