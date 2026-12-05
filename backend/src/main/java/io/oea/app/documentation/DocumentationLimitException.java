package io.oea.app.documentation;

import java.util.List;
import java.util.UUID;

/**
 * The merged documents of a go-live would exceed 500 chapters or a depth of 5 (409
 * {@code documentation-limit}, design D4 of us-071-solution-documentation); nothing changed.
 */
public class DocumentationLimitException extends RuntimeException {

	private final List<UUID> documentIds;

	public DocumentationLimitException(List<UUID> documentIds) {
		super("The merged documentation exceeds " + EntityDocumentation.MAXIMUM_CHAPTERS + " chapters or a depth of "
				+ EntityDocumentation.MAXIMUM_DEPTH + "; edit the solution documents.");
		this.documentIds = List.copyOf(documentIds);
	}

	/** The solution documents whose merge exceeds a limit. */
	public List<UUID> getDocumentIds() {
		return this.documentIds;
	}

}
