package io.oea.app.shared;

/**
 * A write whose {@code If-Match} names another version than the current one (412 {@code stale-version}, ADR-052).
 */
public class StaleVersionException extends RuntimeException {

	private final int currentVersion;

	public StaleVersionException(String what, int currentVersion) {
		super("The " + what + " was changed meanwhile; its current version is " + currentVersion + ".");
		this.currentVersion = currentVersion;
	}

	public int getCurrentVersion() {
		return this.currentVersion;
	}

}
