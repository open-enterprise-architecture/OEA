# Proposal

## Why

Change 4 (`us-071-solution-documentation`) brought the documentation in solutions of project mode, with the merge into the repository at the go-live. In a plateau-mode solution the documentation is read-only (`plateau-mode`). This is S19 change 5 of 5 ([sprint plan](../../../../docs/sprint-plan.md)). It brings the documentation to plateau-mode solutions: they build on the state of their predecessor plateau, and a plateau go-live applies the documents of its solutions in order.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | new US-159 "Document within a plateau solution", [US-158](../../../../requirements/user-stories/US-158-document-within-a-solution.md), [US-157](../../../../requirements/user-stories/US-157-plateau-solutions-go-live.md) |
| Requirements | [REQ-206](../../../../requirements/req/REQ-206-documentation-in-solutions.md) (plateau mode), REQ-088 |
| Use cases | [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md), UC-11 (plateau go-live) |
| Screens | SCR-069 (the source choice, the predecessor notice), SCR-070 (solution against solution), SCR-066 (documentation conflicts per solution) |
| Sprint / Milestone | S19 / Milestone 4 ([sprint plan](../../../../docs/sprint-plan.md)) |

## What Changes

**Owner decisions:**

- **2026-12-05 (answers to the review of change 4):**
  - an entity proposed by a solution of the predecessor plateau is documentable in the later plateau solution;
  - a conflict between two solutions of one plateau is resolved in the merge window too, solution against solution;
  - a plateau-mode solution copies from the predecessor state: the document of the predecessor-plateau solution where one exists, otherwise the repository.
- **2026-12-05 (this change):**
  - when several active solutions of the predecessor plateau have a document for the same entity and collection, the first edit shows their versions and the author chooses one;
  - when the predecessor solution changes its document after the copy, the later solution shows a notice. Chapters only the predecessor changed are taken over at the go-live, and chapters changed on both sides open the merge window at the go-live.
- **2026-12-06 (answers to the check of this change):**
  - removing a predecessor's delta `new` keeps the documents of later solutions as orphaned: marked "No longer in the baseline", read-only, discardable, not applied at the go-live, and not blocking the removal;
  - chapters copied from a source solution that never goes live (for example archived) are taken over at the go-live, unchanged ones included;
  - an orphaned document can be reassigned to another entity of the solution.

**Documentation in plateau mode:**

- The write protection `plateau-mode` is removed. A plateau-mode solution documents like a project solution, with the same operations, limits, permissions and audit.
- **Source of the copy.**
  - With the basis `catalog`, the source is the repository document, as in project mode.
  - With the basis `predecessor`, the source is the document of an active solution of the predecessor plateau, or further back along the chain. Without one, it is the repository document; for a proposed entity without any, it is the templates.
  - With several candidates in the nearest plateau, "Edit in this solution" lists them (solution, last change, changed chapters), and the author chooses one.
- **Proposed entities.** An entity proposed by a predecessor-plateau solution (a delta `new` of that solution) can be documented in the later solution. When the predecessor solution goes live, the document is bound to the created entity. When the entry leaves the baseline, also when the predecessor removes the delta, the document is kept, read-only (`not-in-baseline`), and can be discarded or assigned to another entity of the solution ("Assign to another entity"); the removal confirmation names such documents.
- **Retiring entities.** An entity retired by a predecessor-plateau solution is read-only (`retiring`), as for the own solution.
- **Predecessor notice.** When the source solution changes the copied document afterwards, the solution document shows "Changed in <solution> since the copy", naming the changed chapters. It never blocks.

**Plateau go-live:**

- The documents of the plateau's solutions are applied in the existing order of the go-live, each against the repository state the previous solutions left.
- **Conflicts.**
  - A chapter changed by this solution whose state at its turn differs from the copied state is a documentation conflict. This covers a change in the repository, by an earlier solution of the plateau, or by the source solution of the predecessor plateau.
  - So is a deletion on one side and a change on the other.
  - A conflict stops the go-live with 409 `merge-required`, listed per solution in SCR-066, and nothing changes.
- **Source that never went live.** Its copied chapters are taken over, compared with the repository text the source copied, so nothing copied is lost and a repository change since then still conflicts.
- **Resolution.** SCR-070 merges against the state at its turn and names its origin: the repository, or the earlier solution of the plateau. The merge works as in change 4.
- **Solution against solution.** Before the plateau go-live, the plateau preview lists these conflicts too, so they can be resolved ahead of time.

**Not in this change:**

- pulling the predecessor's changes before the go-live (the owner chose a notice with the merge at the go-live);
- comparing the documentation of two solutions outside a conflict;
- cross-references, entity mentions and spell checking (S20).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `solution/solution-documentation`: the documentation in plateau mode, the source of the copy, the choice between predecessor versions, proposed entities of a predecessor, orphaned documents and their reassignment, and the predecessor notice; the read-only reason `plateau-mode` removed.
- `solution/plateau-go-live`: the documentation in the plateau go-live, its conflicts and their resolution.

## Impact

- **Contract:**
  - `listSolutionEntityDocuments` gets the source candidates, and `startSolutionDocument` an optional `sourceDocumentId`;
  - the solution document gets the predecessor notice and the orphaned mark;
  - the conflict gets its solution, its origin (`repository` or a solution) and a token of the state at its turn, which the resolutions accept instead of `repositoryVersion`;
  - `PlateauGoLiveSolution` and `merge-required` of `goLivePlateau` get `documentationConflicts`, and `documentsChanged` is counted for plateau solutions;
  - `SolutionDelta` gets the number of documents of other solutions that removing a delta `new` orphans (`deleteSolutionDelta` stays 204);
  - the new operation `reassignSolutionDocument` for orphaned documents;
  - the read-only reason `plateau-mode` is replaced by `not-in-baseline`.
- **Database:** V59 adds the source of a solution document and of its chapters, the repository chapter a solution chapter became at its go-live, the origin text of copied chapters, the base text of removed chapters, and keeps orphaned documents (`delta_id` `ON DELETE SET NULL`, the stored subject name).
- **Backend:** the source resolution along the plateau chain, the binding of documents of proposed entities at the go-live, the sequential conflict detection and the plateau go-live.
- **Frontend:** the source choice in SCR-069, the predecessor notice, the origin in SCR-070, and the documentation conflicts in SCR-066.
- **Documentation:** the manual (en/de), SCREENS.md, the audit catalog, `docs/data-model.puml`, the new US-159, REQ-206, UC-09 and the sprint plan.
