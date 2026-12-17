package io.oea.app.access;

/** Four-eyes approval cannot be switched on with fewer than two administrators (422, design D1). */
public class ApprovalNeedsTwoAdministratorsException extends RuntimeException {

	public ApprovalNeedsTwoAdministratorsException(int administrators) {
		super("Four-eyes approval needs at least two administrators, but " + administrators + " hold role:assign.");
	}

}
