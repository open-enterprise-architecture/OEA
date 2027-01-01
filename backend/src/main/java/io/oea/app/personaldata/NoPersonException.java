package io.oea.app.personaldata;

/** The own export of a principal that is no person: the local system admin account or a service account (403). */
public class NoPersonException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public NoPersonException() {
		super("Only a person has personal data to export.");
	}

}
