package io.oea.app.documentation;

import java.util.UUID;

/**
 * A chapter was saved by a session of a document (US-178, design D6 of us-178-document-co-editing): the live views turn
 * it into hints for the entity and the solution, so the tab "Documentation" and the web portal follow the text as they
 * follow every other save. The sessions publish it at most once per 5 s per chapter, and at once when the progress or the
 * marker "changed" of the chapter changed.
 *
 * @param entityId the entity of a repository document, otherwise {@code null}
 * @param solutionId the solution of a solution document, otherwise {@code null}
 */
public record DocumentationChanged(Integer entityId, UUID solutionId) {
}
