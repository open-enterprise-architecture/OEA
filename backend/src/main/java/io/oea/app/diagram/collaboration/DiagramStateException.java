package io.oea.app.diagram.collaboration;

/**
 * A request about checkpoints, comparisons and restores that is valid but refused (change us-166-diagram-checkpoints): the
 * reason gives the status and the problem type. Nothing was changed.
 */
public class DiagramStateException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	/** The reasons: status, problem type (without {@code urn:oea:problem:}) and title. */
	public enum Reason {

		NAME_TAKEN(409, "name-taken", "Name taken"),
		RESTORE_PREVIEW_OUTDATED(409, "restore-preview-outdated", "Preview outdated"),
		LIMIT_REACHED(422, "limit-reached", "Limit reached"),
		STATE_NOT_RECONSTRUCTABLE(422, "state-not-reconstructable", "State not reconstructable"),
		COMPARISON_TOO_LARGE(422, "comparison-too-large", "Comparison too large"),
		RESTORE_TOO_LARGE(422, "restore-too-large", "Restore too large"),
		RESTORE_FAILED(422, "restore-failed", "Restore failed");

		private final int status;

		private final String type;

		private final String title;

		Reason(int status, String type, String title) {
			this.status = status;
			this.type = type;
			this.title = title;
		}

		public int status() {
			return this.status;
		}

		public String type() {
			return this.type;
		}

		public String title() {
			return this.title;
		}

	}

	private final Reason reason;

	private final String target;

	private final String code;

	public DiagramStateException(Reason reason, String message) {
		this(reason, message, null, null);
	}

	/** {@code target} and {@code code} name the operation a {@code restore-failed} stopped at and the code of its refusal. */
	public DiagramStateException(Reason reason, String message, String target, String code) {
		super(message);
		this.reason = reason;
		this.target = target;
		this.code = code;
	}

	public Reason reason() {
		return this.reason;
	}

	public String target() {
		return this.target;
	}

	public String code() {
		return this.code;
	}

}
