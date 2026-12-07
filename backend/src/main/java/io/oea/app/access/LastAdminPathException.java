package io.oea.app.access;

import io.oea.app.shared.ConflictException;

/** The change would remove the last usable path to {@code system-admin} (ADR-032 SoD-7). */
public class LastAdminPathException extends ConflictException {

	public LastAdminPathException() {
		super("This change would leave no usable path to system administration. Keep another path first: an active "
				+ "local system admin account, an IdP group mapping to system-admin that has granted the role in a "
				+ "login, or an open-ended system-admin assignment of an active person.");
	}

	@Override
	public String type() {
		return "last-admin-path";
	}

	@Override
	public String title() {
		return "Last administration path";
	}

}
