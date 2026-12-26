package io.oea.app.documentation;

import io.oea.core.documentation.DocumentTextStore.Kind;
import java.util.Optional;
import java.util.UUID;

/**
 * The chapters of one kind of document as the session of a document sees them (US-178, design D5 and D6 of
 * us-178-document-co-editing): the head of a chapter, saving its shared text as the open version of a person, and
 * closing that version. The document is named by a {@link Ref}.
 */
public interface SharedChapters {

	/** The document: of an entity and a collection, or a solution document. */
	record Ref(Kind kind, int entityId, UUID collectionId, UUID solutionId, UUID documentId) {

		/** The permission that writes a document of this kind: {@code entity:write} or {@code solution:write}. */
		public String writePermission() {
			return (this.kind == Kind.SOLUTION) ? "solution:write" : "entity:write";
		}

		public static Ref entity(int entityId, UUID collectionId) {
			return new Ref(Kind.ENTITY, entityId, collectionId, null, null);
		}

		public static Ref solution(UUID solutionId, UUID documentId) {
			return new Ref(Kind.SOLUTION, 0, null, solutionId, documentId);
		}

	}

	/**
	 * The saved state of a chapter; {@code writable} is false for a read-only document, {@code closedReason} then
	 * names why ({@code went-live} for a solution that is finished, else the read-only reason).
	 */
	record Head(long version, String title, String alias, String content, boolean writable, String closedReason) {
	}

	/** The result of a rename: the chapter version before it and the head after it. */
	record Renamed(long versionBefore, Head head) {
	}

	enum Outcome {

		/** A version was written. */
		SAVED,
		/** The text is the one of the chapter. */
		UNCHANGED,
		/** The chapter was written from elsewhere since the base version. */
		STALE,
		READ_ONLY,
		/** The chapter or document is gone. */
		GONE

	}

	/**
	 * @param urgent the progress (written or not) or the marker "changed" of the chapter changed with this save, so the live
	 * views hear of it at once and not only with the next hint
	 */
	record Saved(Outcome outcome, long version, boolean urgent) {

		public Saved(Outcome outcome, long version) {
			this(outcome, version, false);
		}

	}

	Kind kind();

	/** Whether the document exists and is not deleted. */
	boolean exists(Ref ref);

	/** The head of the chapter, empty if it is no chapter of the document or the document is gone. */
	Optional<Head> head(Ref ref, UUID chapterId);

	/**
	 * Saves {@code content} as the version of the person when the chapter is still at {@code baseVersion};
	 * a chapter written from elsewhere answers {@link Outcome#STALE} and changes nothing.
	 */
	Saved save(Ref ref, UUID chapterId, long personId, String content, long baseVersion,
			DocumentVersions.Windows windows);

	/** Closes the open version of the person with the reason (no effect without one). */
	void closeVersion(Ref ref, UUID chapterId, long personId, String reason);

	/** Renames the chapter (title and alias); the rules of the API apply. */
	Renamed rename(Ref ref, UUID chapterId, long personId, String title, String alias, DocumentVersions.Windows windows);

}
