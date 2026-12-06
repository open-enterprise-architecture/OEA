package io.oea.app.shared;

import io.oea.core.shared.RowVersions;
import io.oea.core.shared.RowVersions.Row;
import java.util.NoSuchElementException;
import org.springframework.stereotype.Component;

/**
 * The version check of every write of a shared mutable resource (ADR-052): one compare-and-set on the version
 * column, called inside the transaction of the write, after the existence and permission checks and before the
 * domain checks. A rejected write rolls back with the transaction, so it changes nothing.
 */
@Component
public class Versions {

	private final RowVersions versions;

	public Versions(RowVersions versions) {
		this.versions = versions;
	}

	/**
	 * Checks the expected version and raises it by one.
	 *
	 * @param expected the version of {@code If-Match} (a value that matches no version for a malformed header)
	 * @return the new version
	 * @throws NoSuchElementException if the row does not exist (404)
	 * @throws StaleVersionException if the version differs (412)
	 */
	public int checkAndRaise(Row row, Object key, String what, long expected) {
		return this.versions.bump(row, key, expected).orElseThrow(() -> failure(row, key, what));
	}

	/**
	 * Checks the expected version without raising it, for a write whose own statement raises it. The row stays locked
	 * until the end of the transaction, so a parallel write with the same version waits and then fails.
	 */
	public int check(Row row, Object key, String what, long expected) {
		int current = this.versions.lock(row, key).orElseThrow(() -> new NoSuchElementException(what + " " + key));
		if (current != expected) {
			throw new StaleVersionException(what, current);
		}
		return current;
	}

	/** Raises the version as a side effect of another operation. */
	public void raise(Row row, Object key) {
		this.versions.touch(row, key);
	}

	/** The current version of the row. */
	public int current(Row row, Object key, String what) {
		return this.versions.version(row, key).orElseThrow(() -> new NoSuchElementException(what + " " + key));
	}

	private RuntimeException failure(Row row, Object key, String what) {
		return this.versions.version(row, key)
			.<RuntimeException>map((current) -> new StaleVersionException(what, current))
			.orElseGet(() -> new NoSuchElementException(what + " " + key));
	}

}
