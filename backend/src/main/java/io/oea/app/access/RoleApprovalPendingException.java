package io.oea.app.access;

import io.oea.app.shared.ConflictException;

/** The administrative permissions of the role wait for approval, so it is not assignable or mappable (409, design D2). */
public class RoleApprovalPendingException extends ConflictException {

	public RoleApprovalPendingException(String roleId) {
		super("The administrative permissions of the role " + roleId
				+ " wait for four-eyes approval; until the request is decided, the role cannot be assigned, mapped, changed "
				+ "or deleted.");
	}

	@Override
	public String type() {
		return "role-approval-pending";
	}

	@Override
	public String title() {
		return "Role approval pending";
	}

}
