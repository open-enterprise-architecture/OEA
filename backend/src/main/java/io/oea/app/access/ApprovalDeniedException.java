package io.oea.app.access;

/**
 * An approver is not eligible (design D4 of us-150-four-eyes-approval): {@code self-approval} for the requester, the
 * assignee or a holder or member of the request, {@code approver-not-person} for the local system admin account. The
 * answer is 403 {@code forbidden} with the problem property {@code reason}.
 */
public class ApprovalDeniedException extends RuntimeException {

	private final String reason;

	public ApprovalDeniedException(String reason) {
		super(reason);
		this.reason = reason;
	}

	public String getReason() {
		return this.reason;
	}

}
