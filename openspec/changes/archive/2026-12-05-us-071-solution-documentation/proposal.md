# Proposal

## Why

Changes 1 to 3 of S19 ([sprint plan](../../../../docs/sprint-plan.md)) brought the documentation of an entity in the repository: collections, chapters, versions, Markdown, Mermaid, OEA diagrams, PlantUML and Draw.io. Inside a solution the documentation is hidden today (the tab "Documentation" of SCR-012 is hidden in the state of a solution). A solution architect who plans a change in a solution cannot document the planned state there. This is S19 change 4 of 4. The documentation becomes part of the solution's state and is taken over into the repository at the go-live, with a merge where the repository changed in the meantime.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-071](../../../../requirements/user-stories/US-071-answer-arc42-question.md), new US-158 "Document within a solution" |
| Requirements | [REQ-069](../../../../requirements/req/REQ-069-edit-arc42-documentation.md), new REQ-206 "Documentation in solutions" |
| Use cases | [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md), UC-05 (solution) |
| Screens | SCR-069 "Entity documentation" (the state of a solution), SCR-012 (tab "Documentation" in a solution), SCR-061 "Solution" (area "Documentation"), new SCR-070 "Resolve documentation conflicts" |
| Sprint / Milestone | S19 / Milestone 4 ([sprint plan](../../../../docs/sprint-plan.md)) |

## What Changes

**Owner decisions:**

- **2026-12-05 (change 2):** the documentation is edited in solutions too, and the changes of a solution are taken over at the go-live.
- **2026-12-05 (this change):**
  - **Scope.** The documentation of every entity in the state of a solution can be edited there: entities of the baseline without a delta, entities with a delta `modified` and new entities (delta `new`). The first edit copies the repository document into the solution. The documentation of a retiring entity is read-only.
  - **Merge.** At the go-live, a chapter changed in the solution replaces the repository chapter directly when the repository chapter has not changed since the copy. Otherwise the go-live needs a merge: a merge window like the conflict editor of GitHub, where the text is edited to resolve the conflict.
  - **Visibility.** The documentation page in the repository shows "Being revised in solution X" with a link. When two active solutions revise the same documentation, a warning appears as for deltas. It never blocks.
  - **Permission.** `solution:write` writes the documentation of a solution, as for deltas.
  - **Deleted entities.** The go-live takes over the documentation of an entity deleted in the repository or retired by the same solution; it is deleted with the entity and returns with its restore.
  - **Plateau mode.** A solution in plateau mode documents the entities of its baseline too, including those a solution of the predecessor plateau proposes, copied from the predecessor state (the document of the predecessor-plateau solution where one exists, otherwise the repository); conflicts between two solutions of a plateau are resolved in the merge window as well.

**Split (orchestrator, 2026-12-05, within the sprint plan):** the plateau-mode decisions make the documentation a chain of solutions on solutions and move to a change 5 `us-071-plateau-documentation`. This change covers solutions in project mode; in a plateau-mode solution the documentation is read-only with the reason `plateau-mode`.

**Documentation in a solution (project mode):**

- A solution document belongs to one solution, one entity (or one delta `new`) and one collection. It is started by copying the repository document with all chapters, or, without one, from the templates of the collection.
- Its chapters are edited, nested, moved, deleted, versioned and restored as in the repository, with the same limits. The repository stays unchanged until the go-live.
- "Discard changes" removes the solution document. Removing a delta `new` removes its documents.
- A solution in status `implemented` or `archived` is read-only, and so is the documentation in a solution in plateau mode (reason `plateau-mode`). Reads need `entity:read`, as for deltas.

**Go-live:**

- In the go-live transaction, the changes of each solution document are applied to the repository document: changed, new, moved and deleted chapters. A repository chapter the solution did not change stays as it is, and a repository chapter added after the copy is kept.
- A **documentation conflict** exists when a chapter was changed in the solution and its repository chapter changed after the copy (or was deleted), when the solution deleted a chapter that changed in the repository since, or when an alias of the solution is taken in the merged document. A conflict blocks the go-live with 409 `merge-required`, as field conflicts do. A plateau go-live is unaffected, since plateau solutions have no solution documents.
- **SCR-070 "Resolve documentation conflicts"** shows each conflicting chapter in a three-way merge editor: the text with the merged changes and conflict markers for overlapping changes, "Accept solution", "Accept repository" and "Accept both" per conflict, free editing, and "Mark as resolved" once no marker is left. A resolved chapter records the repository version it was merged against. Resolutions are audited.
- Taken-over chapters get a new repository version that names the solution. The go-live is audited with the number of changed documents.

**Visibility:**

- SCR-069 in the repository shows "Being revised in solution X" for every active solution with a document of that entity and collection.
- SCR-061 gets the area "Documentation": the changed documents with their changed chapters, conflicts and warnings, with "Open" and "Discard changes".
- The tab "Documentation" of SCR-012 is shown in the state of a solution and opens the documentation of the solution.

**Not in this change:**

- the documentation in plateau-mode solutions (change 5 `us-071-plateau-documentation`): the copy from the predecessor-plateau solution, documenting entities a predecessor-plateau solution proposes, the plateau go-live applying the documents in order, and merges of solution against solution in SCR-070;

- cross-references, entity mentions and spell checking (S20);
- the portal view of the documentation (SCR-051);
- comparing the documentation of two solutions.

## Capabilities

### New Capabilities

- `solution/solution-documentation`: the documents of a solution, their editing, the discarding, the read-only cases, the notice in the repository, the warnings between solutions, the area "Documentation" of SCR-061 and the solution state of SCR-069.

### Modified Capabilities

- `solution/solution-go-live`: the documentation in the go-live, documentation conflicts and their resolution with SCR-070.
- `repository/entity-details`: the tab "Documentation" in the state of a solution.
- `repository/entity-documentation`: the versions taken over from a solution.

## Impact

- **Contract:** 15 solution-scoped operations under `/solutions/{id}` (`/documents…`, `/entity-documentation`, `/documentation-conflicts`), `documentsChanged` in `SolutionGoLiveCounts`, `documentationConflicts` in `previewSolutionGoLive` and `merge-required`, the problem type `documentation-limit`, `revisedIn` on `getEntityDocument`, and the solution on `DocumentChapterVersion`.
- **Database:** V58 adds `solution_documents`, `solution_document_chapters` (with the copied base text), `solution_document_chapter_versions` and `solution_document_removed_chapters`, and `solution_id` on `entity_document_chapter_versions`.
- **Backend:** `SolutionDocumentation` and `SolutionDocumentStore`, `SolutionDocumentMerge` in `SolutionGoLive`, the conflict detection and resolution, the warnings, the audit, and the collection count including solution documents.
- **Frontend:** SCR-069 in the state of a solution, the area "Documentation" on SCR-061, the tab in SCR-012, SCR-070 with a three-way merge (`node-diff3` 4.0.0, MIT).
- **Documentation:** the manual (en/de), SCREENS.md, the audit catalog, `docs/data-model.puml`, UC-09, US-071, the new US-158 and REQ-206, REQ-069 and the sprint plan (S19 with five changes).
