# Design

## Context

Change 2 (`us-071-entity-documentation`, V56) stores the repository documentation in `entity_documents`, `entity_document_chapters` and `entity_document_chapter_versions`. It is served by `io.oea.app.documentation.EntityDocumentation`, the store `io.oea.core.documentation.EntityDocumentStore` and `io.oea.api.entity.EntityDocumentationController`, with the operations `listEntityDocuments` to `restoreDocumentChapter`. Every chapter has a `version` that grows with each change of title, alias or content, and each state is kept in the versions table. Structure changes (create, move, delete) raise the version of the document. A read-only document answers a write with 409 `urn:oea:problem:conflict` naming `readOnlyReason` (`archived`, `not-assigned`).

Solutions keep their changes as deltas (`entity_deltas`, `entity_delta_property_values`). Solutions and deltas are read with `entity:read` and written with `solution:write`; there is no `solution:read`. `SolutionGoLive` applies the deltas in one transaction (`goLiveOne`, which locks the solution row). Field conflicts compare the before value of a delta with the current value. They block with 409 `merge-required` (extension member `conflicts`, `MergeRequiredException`) and are resolved on SCR-063 with `resolveSolutionDeltaConflicts`. `previewSolutionGoLive` (`SolutionGoLivePreview`, `SolutionGoLiveCounts`) shows them. `PlateauGoLive` (`previewPlateauGoLive`, `goLivePlateau`, SCR-066) checks every solution at its turn before anything is written, then calls `goLiveOne` per solution. `SolutionConflicts` warns about deltas of the same entity in two active solutions without blocking. SCR-012 is opened "in the state of a solution" (`getSolutionEntityDetails`, `SolutionEntityDetails`) and hides the tab "Documentation" there. The count of documented entities (`StoredDocumentedEntities`) keeps a collection with documentation from being deleted.

Affected ADRs: ADR-013 (spec-first), ADR-015 (Flyway), ADR-019 (soft delete), ADR-024 (audit), ADR-031 (screens), ADR-043 (licences, for the merge library), ADR-051 (SQL in `core` stores).

## Goals / Non-Goals

**Goals:**

- the documentation of every entity in the state of a solution in project mode, edited there, without changing the repository before the go-live;
- the go-live applying the solution's changes chapter by chapter, with the solution winning where the repository is unchanged;
- documentation conflicts that block and are resolved in a three-way merge window;
- the notice in the repository and the warnings between solutions.

**Non-Goals:**

- the documentation in plateau-mode solutions (change 5 `us-071-plateau-documentation`, see the split below);
- a merge of the structure beyond the rules of D4 (no conflict for moves);
- comparing two solutions' documentation;
- cross-references, mentions, spell checking (S20), the portal view (SCR-051).

## Decisions

### D1: Storage (V58)

The solution document is a full copy, not a delta per chapter. Editing reuses the chapter rules of change 2 unchanged, and the copy records where each chapter came from and its copied text:

- `solution_documents`:
  - `id UUID`, `solution_id UUID` (FK `solutions`, cascade), `collection_id UUID` (FK `document_collections`, restrict);
  - `entity_id INTEGER` (FK `entities`, cascade, nullable) or `delta_id UUID` (FK `entity_deltas`, cascade, nullable), with exactly one set (CHECK);
  - `base_document_id UUID` (the repository document copied; null when it was seeded from the templates; no FK);
  - `version BIGINT`, `created_at`, `created_by BIGINT` (FK `persons`).

  It is unique on (`solution_id`, `entity_id`, `collection_id`) and on (`solution_id`, `delta_id`, `collection_id`), and indexed on (`entity_id`, `collection_id`) for the notice and on `collection_id` for the collection count.
- `solution_document_chapters`: the columns of `entity_document_chapters` (the same CHECKs, the deferred position constraint, the alias and template indexes per document), plus:
  - `base_chapter_id UUID` (the repository chapter copied; null for a chapter added in the solution; no FK, because the repository chapter can be deleted);
  - `base_version BIGINT` (its version at the copy, or the one a resolution merged against);
  - `base_title`, `base_alias`, `base_content` (the copied text, or the repository text a resolution merged against; with the CHECKs of title, alias and content; null without a base chapter);
  - `changed BOOLEAN`: title, alias or content differ from `base_*`, recomputed by every save, restore and resolution (always true for a chapter added in the solution);
  - `moved BOOLEAN`: set by a move of the chapter itself.
- `solution_document_chapter_versions`: like `entity_document_chapter_versions`. The copy writes version 1 of each chapter with the copied text, saved by the person who started the document.
- `solution_document_removed_chapters` (`document_id` FK cascade, `base_chapter_id`, `base_version`, primary key on both IDs): the copied chapters the solution deleted, also those deleted with their parent.
- `entity_document_chapter_versions.solution_id UUID NULL` (FK `solutions`, `ON DELETE SET NULL`): the version written by a go-live.

`oea_app` gets SELECT, INSERT, UPDATE, DELETE on the new tables. The SQL lives in a new `io.oea.core.documentation.SolutionDocumentStore` (ADR-051); the service is `io.oea.app.documentation.SolutionDocumentation`.

A delta `new` keeps its documents by `delta_id`. At its go-live the entity is created (`createdEntities` of `goLiveOne`), and the repository document is created for it. The solution document keeps `delta_id`; it is read-only, like all documents of a completed solution.

The count of documented entities (`StoredDocumentedEntities`, `EntityDocumentStore.countEntities`) also counts the entities and deltas with a solution document of the collection, so `deleteDocumentCollection` answers 422 `documentedEntityCount` instead of failing on the restricting FK.

### D2: Contract

The operations sit under `/solutions/{id}` (the solution, `UuidIdParam`) with `x-oea-authorization`. Reads need `entity:read` (as for the deltas), writes `solution:write`, and every operation declares 429. A subject is given as exactly one of `entityId` (integer ≥ 1) and `deltaId`, else 422 naming `entityId`, as for `getSolutionEntityDetails`:

- `listSolutionDocuments` (`GET /solutions/{id}/documents`, `PageSizeParam` 1–200 default 50, `CursorParam`): the area "Documentation", per document the subject and its name, the collection, the number of changed chapters, the number of conflicts and the warnings.
- `listSolutionEntityDocuments` (`GET /solutions/{id}/entity-documentation?entityId|deltaId`): for one subject, the solution documents, the repository documents without a solution copy (`origin: repository`, read-only), and the offered collections.
- `startSolutionDocument` (`POST /solutions/{id}/documents`, body: subject, `collectionId`, `locale`): 201 with the document, 409 `urn:oea:problem:conflict` when it exists, 422 naming `collectionId` for a collection not offered.
- `getSolutionDocument` and `discardSolutionDocument` (`GET`/`DELETE /solutions/{id}/documents/{documentId}`, the delete with `If-Match` on the document version).
- The chapter operations under `/solutions/{id}/documents/{documentId}/chapters…`: `createSolutionDocumentChapter`, `getSolutionDocumentChapter`, `updateSolutionDocumentChapter`, `deleteSolutionDocumentChapter`, `moveSolutionDocumentChapter`, `listSolutionDocumentChapterVersions`, `getSolutionDocumentChapterVersion` and `restoreSolutionDocumentChapter`. They reuse the request and response schemas and the limits of change 2 (title 1–200, alias ≤ 60 with its pattern, content ≤ 100 000, 500 chapters, depth 5), and add `changed`, `moved` and `baseChapterId` to the chapter.
- `listDocumentationConflicts` (`GET /solutions/{id}/documentation-conflicts`, `solution:write` as the preview): per conflict the document, the subject, the collection, the chapter, the kind (`changed-in-both`, `deleted-in-repository`, `deleted-in-solution`, `alias-taken`), the base text (`base_*`), the current repository state with its version (absent when deleted) and the solution state (absent for a deletion in the solution).
- `resolveDocumentationConflict` (`POST /solutions/{id}/documents/{documentId}/conflicts/{chapterId}`, `If-Match` on the solution chapter version, or on the document version for a deletion in the solution, where `chapterId` is the `base_chapter_id`). The body is a `oneOf` on `resolution`:
  - `changed-in-both`: `{ resolution: "merged", repositoryVersion, title, alias, content }` with the limits of a chapter;
  - `deleted-in-repository`: `{ resolution: "keep" }` keeps the solution chapter as a chapter added in the solution, `{ resolution: "drop" }` deletes it with its subchapters;
  - `deleted-in-solution`: `{ resolution: "keep-deletion", repositoryVersion }` or `{ resolution: "withdraw-deletion", repositoryVersion }`, which adds the current repository chapter back to the solution document unchanged.

  `repositoryVersion` is ≥ 1. One other than the current one gives 409 `urn:oea:problem:conflict` naming `repositoryVersion`; a chapter without a conflict of that kind gives 422 naming `chapterId`. `alias-taken` has no resolution operation (D4).
- `previewSolutionGoLive` and `goLiveSolution`: `SolutionGoLiveCounts` gets `documentsChanged` (0 for plateau solutions, which share the schema); `SolutionGoLivePreview` gets `documentationConflicts`; `merge-required` gets the extension member `documentationConflicts` next to `conflicts`; the new problem type `documentation-limit` (409, extension member `documentIds`).
- `getEntityDocument` gets `revisedIn` (an array of `{ solutionId, name }`). `DocumentChapterVersion` gets `solution` (`{ id, name }` or null).
- `EntityDocumentSummary.readOnlyReason` and `EntityDocument.readOnlyReason` get the values `retiring`, `solution-completed` and `plateau-mode` for the documentation in a solution.

### D3: Read-only rules, permissions, audit and concurrency

A write to the documentation of a subject in a solution is refused with:

- 409 `solution-completed` when the solution is `implemented` or `archived`, as for deltas;
- 409 `urn:oea:problem:conflict` naming `readOnlyReason`, with the reason `plateau-mode` (the solution has a target plateau; its references never change after the creation, so no plateau solution ever has a solution document), `retiring` (the subject has a delta `retiring` in the solution), `archived` or `not-assigned` (the collection, as in the repository; for a delta `new`, against the metatype of the delta). `solution-completed` wins over `plateau-mode`, which wins over the others.

A deleted repository entity and an entity outside the content of the solution answer 404, as `getSolutionEntityDetails`. In a plateau-mode solution, `listSolutionEntityDocuments` lists the repository documents read-only with `plateau-mode` and offers no collection; a delta `new` of a predecessor-plateau solution lists nothing. Every read answers with `readOnly` and `readOnlyReason`.

All rules are checked in the service, inside the transaction of the write, which first locks the solution row `FOR SHARE`; the go-live locks it `FOR UPDATE` (`GoLiveStore.lock`), so a write after a go-live sees the status `implemented`. The copy reads the repository document under a share lock of `entity_documents`, so the copy is one consistent state.

Audit (category CHANGE): every accepted write is audited with the events of change 2 plus `solutionId`. Starting a document is `documentation.document-started` with `solutionId` and `deltaId` where given; discarding it is the new `documentation.document-discarded`; a resolution is the new `documentation.conflict-resolved` with the kind and the resolution; the go-live writes `documentation.taken-live` per document. Refused writes and reads are not audited. The content never reaches the audit trail.

### D4: Applying a solution document (go-live)

`SolutionDocumentMerge` (in `io.oea.app.documentation`) runs inside `goLiveOne`, after the entity deltas, so new entities have their IDs. Before any write of the go-live, it locks the repository documents concerned (`FOR UPDATE`) and runs the detection; conflicts join the field conflicts in one 409 `merge-required`. For each solution document:

1. **No repository document, or a delta `new`:** create the repository document with all solution chapters. Each chapter gets version 1, and its version row names the solution.
2. **A repository document exists:** for each solution chapter:
   - **Copied and `changed`:** with the repository chapter at `base_version`, take title, alias and content into a new repository version. With a higher version it is `changed-in-both`, with the chapter deleted `deleted-in-repository`.
   - **Copied, not changed:** the repository text stays; a chapter the repository deleted is not created again.
   - **Copied and `moved`:** set the parent (the repository chapter of the solution parent) and the position.
   - **Added in the solution:** create it under the mapped parent.
   - A chapter whose mapped parent is not in the merged document goes to the end of the root.
3. **For each removed chapter:** with the repository chapter still at `base_version`, delete it. A repository subchapter that the solution did not remove (added since the copy) goes to the end of the parent of the deleted chapter. With a higher version it is `deleted-in-solution`; a chapter already deleted in the repository is ignored.
4. **Renumber the positions per parent:** first the solution's order, then the repository chapters added since the copy, in their order.
5. **Raise the document version** and audit `documentation.taken-live` with the solution, the subject, the collection and the counts of changed, created, moved and deleted chapters.

Further rules:

- **Seeded, then started in the repository.** A solution document seeded from the templates whose repository document was started meanwhile is merged as if copied from a document of version-1 chapters with empty content: each seeded chapter is matched by its template to the repository chapter of that template; unmatched chapters are added.
- **Template links.** A chapter added in the solution whose template a repository chapter already links loses the link.
- **Aliases.** An alias in the merged document that two chapters share ignoring case is `alias-taken` for the solution chapter. It is resolved by changing the alias in the solution with an ordinary save.
- **Limits.** If the merged document would exceed 500 chapters or a depth of 5, the go-live stops with 409 `documentation-limit` naming the documents. This is rare and is resolved by editing the solution document.
- **Deleted entities (owner decision).** A solution document of an entity that is deleted in the repository, or retired by this solution, is applied like any other; the documentation is deleted with the entity and returns with its restore (ADR-019).

The detection is a pure function over the solution document, its removed chapters and the current repository document. It is shared by the preview, the go-live and `listDocumentationConflicts`, so all three agree.

### D5: Plateau go-live unaffected

A plateau-mode solution has no solution documents (D3), so `PlateauGoLive` and `previewPlateauGoLive` stay unchanged, and `goLiveOne` finds no document to apply for a plateau solution. `SolutionDocumentMerge` runs only for a solution without a target plateau. Change 5 brings the documents of plateau solutions and their go-live.

### D6: Merge window SCR-070

- **Engine.** The client computes the merge with `node-diff3` 4.0.0 (MIT, no dependencies, types included; ADR-043 allows MIT), a line-based diff3, from the base text, the repository text and the solution text. Non-overlapping changes are merged. Overlapping hunks become blocks with the markers `<<<<<<< Solution`, `=======` and `>>>>>>> Repository`.
- **Editor.** A plain monospace text area (no TipTap, so the markers stay visible), with each conflict block highlighted and its actions above it: "Accept solution", "Accept repository" and "Accept both". The title and alias conflicts are a choice between both values or an own value.
- **Resolving.** "Mark as resolved" is enabled once no marker line is left. It sends `resolveDocumentationConflict` with the repository version shown. On 409 naming `repositoryVersion`, the window reloads the conflict and keeps the edited text in a panel "Your previous merge".
- **Deletion conflicts.** These show both versions side by side: "Keep" and "Drop" for `deleted-in-repository`, "Keep deletion" and "Take repository changes" (`withdraw-deletion`) for `deleted-in-solution`.
- **Alias.** `alias-taken` shows the alias field and saves with `updateSolutionDocumentChapter`.
- **Entry points.** "Resolve" appears next to every documentation conflict in the go-live dialog (SCR-061) and in the area "Documentation".

The server does not merge text. It accepts any valid content and checks that the base it was merged against is current.

### D7: Notice and warnings

- `revisedIn` lists the solutions with status other than `implemented` and `archived` that have a solution document for (entity, collection). Solutions are readable with `entity:read`, which `getEntityDocument` already needs, so no further filter applies.
- The warnings come from the same query, from the solution's side, on `getSolutionDocument` and in `listSolutionDocuments`. They follow `SolutionConflicts` and never block.
- A delta `new` has no entity yet, so it causes no notice and no warning.

### D8: Frontend

- **SCR-069 with a solution context.** The routes are `/solutions/:id/entities/:entityId/documentation/:collectionId` and `/solutions/:id/deltas/:deltaId/documentation/:collectionId`.
- **API client.** `EntityDocumentationPage` gets an API adapter chosen by the route, so the page component, tree and editor stay one implementation.
- **Header.** It shows "Solution: <name>", "Show repository state", the changed markers in the tree, the warnings, and "Discard changes".
- **Without a solution document.** The page shows the repository document read-only with "Edit in this solution" for `solution:write`. It confirms and then calls `startSolutionDocument`. In a plateau-mode solution it shows the repository document read-only with the reason "Plateau mode" and no "Edit in this solution".
- **Repository page.** It shows the notice `revisedIn`.
- **SCR-061.** It gets the area "Documentation", and the go-live dialog gets the documentation conflicts with "Resolve".
- **SCR-012.** `EntityDetailsModal` shows the tab in the state of a solution, through `listSolutionEntityDocuments`, without "Start".
- **Stories.** SCR-069 in a solution, SCR-061 with the area, and SCR-070 with an overlapping and a separate change.

## Risks / Trade-offs

- **Full copies.** These cost storage: up to 500 chapters × 100 000 characters per document and solution, twice with the base text. This is accepted; the base text makes `changed` exact and keeps the merge base when the repository chapter is deleted.
- **Line-based merge.** Markdown tables and long paragraphs conflict as a whole. This is accepted; the editor resolves it by hand.
- **Go-live duration.** It grows with the documents. It runs in the existing transaction; documents are applied with batched statements.
- **Size of the change.** Storage, 15 operations, the go-live merge and four screens make it large. It stays one change because the go-live cannot be released without the resolution (a blocking conflict could only be discarded). The plateau mode is split off into change 5.
- **Plateau mode read-only until change 5.** Plateau solutions cannot document in the meantime; this is accepted for the split.

## Migration Plan

V58 is additive. No existing data changes. Rollback means dropping the new tables and the column; no repository data depends on them before a go-live.

## Owner Decisions

- **2026-12-05 (change 2):** "Also in solutions" — changes of a solution are taken over at the go-live.
- **2026-12-05 (this change):**
  - every entity in the state of a solution (baseline, `modified`, `new`), with the first edit copying the document, and a retiring entity read-only;
  - the solution wins without a repository change since the copy, and otherwise a merge window like GitHub's conflict editor, where editing resolves the conflict;
  - the notice "Being revised in solution X" in the repository and a non-blocking warning between solutions;
  - `solution:write`.
- **2026-12-05 (answers to the review of this change):**
  - the go-live takes over the documentation of an entity deleted in the repository or retired by the same solution; it is deleted with the entity and returns with its restore;
  - an entity proposed by a solution of the predecessor plateau is documentable in the later plateau solution;
  - a conflict between two solutions of one plateau is resolved in the merge window too, solution against solution;
  - a plateau-mode solution copies from the predecessor state: the document of the predecessor-plateau solution where one exists, otherwise the repository.

## Split

The orchestrating session decided on 2026-12-05, within the sprint plan, that the plateau-mode answers turn the documentation into a chain of solutions on solutions, too large for this change. S19 gets a change 5 `us-071-plateau-documentation`: the documentation in plateau-mode solutions with the copy from the predecessor-plateau solution, the documentation of entities a predecessor-plateau solution proposes, the plateau go-live applying the documents in order, and merges of solution against solution in SCR-070. Until then the documentation in a plateau-mode solution is read-only (`plateau-mode`).

## Assumptions (technical, for the review)

- **Structure.** Moves never conflict: the solution's order wins for the chapters it moved, and repository additions are kept and appended.
- **Deletions.** A deletion in the solution of a chapter the repository changed is a conflict. A change in the solution of a chapter the repository deleted is one too. A chapter deleted on both sides is no conflict.
- **`changed` flag.** It compares with the base text, so a restore or a merge back to the base text clears it; such a chapter keeps the repository text at the go-live.
- **Authorship.** The author of a version taken live is the last author of the solution chapter (`updated_by`); the audit names the person who took it live.
