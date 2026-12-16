package io.oea.app.continuum;

/**
 * An own write took an external ID of the package during the import, or changed an entity of the package after the
 * conflicts were computed (409 {@code conflict}; design D5 of us-112-continuum-content-import): nothing was stored, the
 * import is to be repeated.
 */
public class ContinuumPackageConflictException extends RuntimeException {

	private final String packageId;

	public ContinuumPackageConflictException(String packageId, Throwable cause) {
		super("The repository changed during the import of the package; nothing was stored. Import again.", cause);
		this.packageId = packageId;
	}

	public String getPackageId() {
		return this.packageId;
	}

}
