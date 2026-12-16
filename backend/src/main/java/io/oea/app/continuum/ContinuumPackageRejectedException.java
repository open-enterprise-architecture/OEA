package io.oea.app.continuum;

import java.util.List;

/**
 * A content package or an import request that is not accepted (422 {@code invalid-package}; design D2, D3 of
 * us-112-continuum-content-import): the errors with line, field, code and message, at most
 * {@link #MAX_ERRORS}, and whether there were more. Nothing was stored.
 */
public class ContinuumPackageRejectedException extends RuntimeException {

	/** The most errors an answer lists. */
	public static final int MAX_ERRORS = 100;

	/** One error of a package: the line in the file (null when it has none), a JSON pointer, a code and a message. */
	public record PackageError(Integer line, String field, String code, String message) {
	}

	/** Why a package was rejected, for the audit ({@code reason} of {@code continuum.package-rejected}). */
	public enum Reason {

		INVALID_PACKAGE("invalid-package"), UPDATE_NOT_ALLOWED("update-not-allowed");

		private final String text;

		Reason(String text) {
			this.text = text;
		}

		public String text() {
			return this.text;
		}

	}

	private final transient List<PackageError> errors;

	private final boolean truncated;

	private final Reason reason;

	private final String packageId;

	public ContinuumPackageRejectedException(List<PackageError> errors, boolean truncated, Reason reason,
			String packageId) {
		super("The content package is invalid: " + (errors.isEmpty() ? "" : errors.get(0).message()));
		this.errors = List.copyOf(errors);
		this.truncated = truncated;
		this.reason = reason;
		this.packageId = packageId;
	}

	public ContinuumPackageRejectedException(List<PackageError> errors, boolean truncated) {
		this(errors, truncated, Reason.INVALID_PACKAGE, null);
	}

	public static ContinuumPackageRejectedException of(PackageError error) {
		return new ContinuumPackageRejectedException(List.of(error), false);
	}

	public List<PackageError> getErrors() {
		return this.errors;
	}

	public boolean isTruncated() {
		return this.truncated;
	}

	public Reason getReason() {
		return this.reason;
	}

	/** The ID of the package when it is known, else {@code null}. */
	public String getPackageId() {
		return this.packageId;
	}

	/** The same rejection for the package with this ID. */
	public ContinuumPackageRejectedException forPackage(String id) {
		return new ContinuumPackageRejectedException(this.errors, this.truncated, this.reason, id);
	}

}
