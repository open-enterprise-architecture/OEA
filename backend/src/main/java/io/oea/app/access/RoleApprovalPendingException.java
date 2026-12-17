package io.oea.app.access;

import io.oea.app.shared.ConflictException;

/** The administrative permissions of the role wait for approval, so it is not assignable or mappable (409, design D2). */
public class RoleApprovalPendingException extends ConflictException {

	public RoleApprovalPendingException(String roleId) {
		super("The administrative permissions of the role " + roleId
				+ " wait for four-eyes approval; the role cannot be assigned or mapped until the request is decided.");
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
