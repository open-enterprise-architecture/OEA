package io.oea.app.metamodel;

/**
 * The name of an imported viewpoint is held by another viewpoint (409 {@code viewpoint-name-taken}; change
 * us-079-viewpoint-exchange, design D2, D4): the answer names a free name. Nothing was stored.
 */
public class ViewpointNameTakenException extends RuntimeException {

	private final String suggestedName;

	ViewpointNameTakenException(String name, String suggestedName) {
		super("The name '" + name + "' is already taken by another viewpoint.");
		this.suggestedName = suggestedName;
	}

	/** A free name. */
	public String getSuggestedName() {
		return this.suggestedName;
	}

}
