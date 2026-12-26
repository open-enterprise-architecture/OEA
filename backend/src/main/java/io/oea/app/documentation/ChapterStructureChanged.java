package io.oea.app.documentation;

import java.util.List;
import java.util.UUID;

/**
 * The chapters of a document changed in structure (create, move, delete) (US-178, design D1 and D2 of
 * us-178-document-co-editing). Published inside the transaction of the change and delivered after its commit, so a
 * rollback tells nobody.
 *
 * @param ref the document
 * @param documentVersion the version of the document after the change
 * @param personId the person who changed it
 * @param personName the name of that person, shown to the participants of a deleted chapter
 * @param deleted the chapters that no longer exist, with their subchapters
 */
public record ChapterStructureChanged(SharedChapters.Ref ref, long documentVersion, long personId, String personName,
		List<UUID> deleted) {
}
