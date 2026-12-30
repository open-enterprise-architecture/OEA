package io.oea.app.metamodel;

import io.oea.app.shared.ContinuumPackageRejectedException.PackageError;
import java.util.List;

/**
 * A metamodel file or a choice that is not accepted (422 {@code invalid-metamodel-file}; change
 * us-033-metamodel-file-import, design D1, D4, D7, D8): the errors with line, field, code and message, at most
 * {@link #MAX_ERRORS}, and whether there were more. Nothing was stored.
 */
public class MetamodelFileRejectedException extends RuntimeException {

	/** The most errors an answer lists. */
	public static final int MAX_ERRORS = 100;

	/** Why a file was rejected, for the audit ({@code reason} of {@code metamodel.file-rejected}). */
	public enum Reason {

		INVALID_FILE("invalid-file"), INVALID_CHOICE("invalid-choice"), INVALID_ENTRY("invalid-entry"),
		PREVIEW_OUTDATED("preview-outdated"),

		/** The reasons of a rejected viewpoint file (change us-079-viewpoint-exchange, design D5). */
		UNKNOWN_TYPE("unknown-type"), INVALID_VIEWPOINT("invalid-viewpoint"),
		READ_ONLY_VIEWPOINT("read-only-viewpoint");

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

	public MetamodelFileRejectedException(List<PackageError> errors, boolean truncated, Reason reason) {
		super("The metamodel file is invalid: " + (errors.isEmpty() ? "" : errors.get(0).message()));
		this.errors = List.copyOf(errors);
		this.truncated = truncated;
		this.reason = reason;
	}

	/** A rejection with one error. */
	public static MetamodelFileRejectedException of(Reason reason, String field, String code, String message) {
		return new MetamodelFileRejectedException(List.of(new PackageError(null, field, code, message)), false, reason);
	}

	/** A rejection with the errors, cut at {@link #MAX_ERRORS}. */
	public static MetamodelFileRejectedException of(Reason reason, List<PackageError> errors) {
		boolean truncated = errors.size() > MAX_ERRORS;
		return new MetamodelFileRejectedException(truncated ? errors.subList(0, MAX_ERRORS) : errors, truncated, reason);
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

}
