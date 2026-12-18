package io.oea.app.diagram.collaboration;

/** A person holds the most unused value tokens (429, design D13 of us-162-diagram-co-editing). */
public class TooManyValueTokensException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public TooManyValueTokensException(String message) {
		super(message);
	}

}
