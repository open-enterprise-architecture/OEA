package io.oea.app.entity;

import io.oea.app.shared.InvalidInputException;
import java.util.List;

/**
 * A write of an imported entity or connection that would change a locked field, or delete, undelete,
 * re-parent or retire it (422 {@code IMPORTED_READ_ONLY}, design D5 and D6 of
 * us-108-sbb-governance-protection; ADR-002). Nothing changed. The field names the place the answer
 * points at, e.g. {@code entityId}, {@code fields} or {@code removedConnections[0].connectionId}.
 */
public class ImportedReadOnlyException extends InvalidInputException {

	/** The code of the rejection. */
	public static final String CODE = "IMPORTED_READ_ONLY";

	private final String field;

	private final int entityId;

	public ImportedReadOnlyException(String field, int entityId, String message) {
		super(message);
		this.field = field;
		this.entityId = entityId;
	}

	/** The imported entity or connection that caused the rejection. */
	public int entityId() {
		return this.entityId;
	}

	public String field() {
		return this.field;
	}

	/** The same rejection pointing at another field. */
	public ImportedReadOnlyException at(String other) {
		return new ImportedReadOnlyException(other, this.entityId, getMessage());
	}

	@Override
	public Kind kind() {
		return Kind.CONTENT;
	}

	@Override
	public String title() {
		return "Imported entity is read-only";
	}

	@Override
	public List<String> invalidFields() {
		return List.of(this.field);
	}

	@Override
	public List<Error> errors() {
		return List.of(new Error(this.field, CODE, getMessage()));
	}

	/** The issue of a batch item or a diagram save. */
	public Issue issue() {
		return new Issue(this.field, CODE, getMessage());
	}

}
