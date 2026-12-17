package io.oea.app.access;

import io.oea.app.shared.ConflictException;

/** The change of a pending request is no longer valid at its approval (409); the request stays pending (design D4). */
public class ApprovalNoLongerValidException extends ConflictException {

	public ApprovalNoLongerValidException(String message) {
		super(message);
	}

	@Override
	public String type() {
		return "approval-no-longer-valid";
	}

	@Override
	public String title() {
		return "Approval no longer valid";
	}

}
