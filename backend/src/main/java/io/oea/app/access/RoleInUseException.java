package io.oea.app.access;

import io.oea.app.shared.ConflictException;
import io.oea.core.access.RoleStore;

/** Something still names the role, so it cannot be deleted (design D3 of us-183-change-delete-custom-role). */
public class RoleInUseException extends ConflictException {

	private final transient RoleStore.Usage usage;

	RoleInUseException(String roleId, RoleStore.Usage usage) {
		super("The role " + roleId + " is still in use and cannot be deleted.");
		this.usage = usage;
	}

	public RoleStore.Usage usage() {
		return this.usage;
	}

	@Override
	public String type() {
		return "role-in-use";
	}

	@Override
	public String title() {
		return "Role in use";
	}

}
