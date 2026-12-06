# Design

## Context

Change 4 (`us-071-solution-documentation`, V58) stores solution documents as full copies:

- `solution_documents` with `base_document_id` (no FK);
- `solution_document_chapters` with `base_chapter_id`, `base_version`, `base_title`, `base_alias`, `base_content`, `changed` and `moved`, and the CHECK `solution_document_chapters_base_shape`, which ties `base_title` and `base_content` to `base_version`;
- `solution_document_chapter_versions`;
- `solution_document_removed_chapters` (`document_id`, `base_chapter_id NOT NULL`, `base_version NOT NULL`, primary key on (`document_id`, `base_chapter_id`), the implicit constraint `solution_document_removed_chapters_pkey`).

It serves them through `io.oea.app.documentation.SolutionDocumentation`, `io.oea.core.documentation.SolutionDocumentStore` and `io.oea.api.solution.SolutionDocumentationController`. `SolutionDocumentMerge.plan(solutionId, lock)` is the detection and merge over one solution's documents and the current repository documents; it is shared by `SolutionGoLive.preview`, `SolutionGoLive.goLiveOne` and `listDocumentationConflicts`. A conflict compares the repository chapter version with `base_version`, and a resolution names `repositoryVersion`. In a plateau-mode solution, `SolutionDocumentation.subjectReason` answers `plateau-mode`, so no plateau solution has a document yet, and `SolutionDocumentation.target` resolves a delta only within the own solution (`SolutionDocumentStore.newDelta`), apart from reads of a layer's delta `new`.

Plateaus:

- A target or transition plateau has the basis `catalog` or `predecessor`; the basis can change while the plateau is not realized, the predecessor only while no solution targets it.
- The baseline of a plateau solution is the basis of its target plateau. `PlateauContentStore.layers(solutionId)` returns the predecessor plateaus whose content is part of it, farthest first; it stops at a plateau whose basis is `catalog` and before the baseline or a realized plateau. `PlateauContentStore.entity` gives an entity's lifecycle in the content (`retiring` when a layer retires it), and `PlateauContentStore.proposedBy` the active layer solution that proposes a delta `new`.
- `PlateauGoLive.goLive` orders the active solutions by `PlateauStore.goLiveOrder` (the last change of their deltas, solutions without deltas first, then by name). It reads `SolutionGoLive.preview` of every solution at its turn before anything is written, where `SolutionGoLive.ahead` adds the field values of the earlier active solutions in memory, then calls `goLiveOne` per solution, where the earlier solutions are already written and implemented. `PlateauGoLive.preview` currently sums `documentsChanged` as 0.
- Only the next plateau goes live. When it goes live it becomes the baseline, so it is no longer a layer of its successors (`PlateauStore.transition`).

Affected ADRs: ADR-013, ADR-015, ADR-019, ADR-024, ADR-031, ADR-051.

## Goals / Non-Goals

**Goals:**

- the documentation in plateau-mode solutions, copied from the basis along the plateau chain;
- the author's choice between several predecessor versions;
- documents of entities a predecessor-plateau solution proposes;
- the predecessor notice;
- the plateau go-live applying the documents in order, with conflicts against the state at its turn, resolved in SCR-070 against the repository or an earlier solution.

**Non-Goals:**

- pulling predecessor changes before the go-live;
- changing the semantics of project solutions: their detection, resolution and storage stay as in change 4, including that a deleted seeded chapter is not recorded.

## Decisions

### D1: Storage (V59)

- **`solution_documents`:**
  - `source_kind TEXT`, CONSTRAINT `solution_documents_source_kind` CHECK in (`repository`, `solution`, `templates`). V59 adds it nullable, sets `repository` where `base_document_id` is set and `templates` elsewhere, then sets it `NOT NULL`.
  - `source_document_id UUID NULL`, FK `solution_documents` `ON DELETE SET NULL`: the predecessor-plateau solution document copied. CONSTRAINT `solution_documents_source` CHECK (`source_document_id IS NULL OR source_kind = 'solution'`).
  - Index `solution_documents_source` on (`source_document_id`) `WHERE source_document_id IS NOT NULL`, for the notice and the delete of a source.
  - **Orphaned documents are kept (owner decision 2026-12-06).** The FK of `delta_id` becomes `ON DELETE SET NULL` instead of `CASCADE`. The CHECK `solution_documents_subject` is replaced under the same name by `NOT (entity_id IS NOT NULL AND delta_id IS NOT NULL)`: a document without either is orphaned. `subject_name TEXT NULL` (CHECK 1–255 characters, the limit of an entity and delta name) and `subject_metatype_id UUID NULL` (FK `metatypes`, `ON DELETE SET NULL`) keep the name and metatype for display. They are written at the start of a document of a delta and refreshed when the delta is removed (D3). V59 fills them for the existing documents of deltas.
- **`solution_document_chapters`:**
  - `source_chapter_id UUID NULL`: the chapter of the source solution document copied; no FK.
  - `live_chapter_id UUID NULL`: the repository chapter this chapter updated, created or matched at its go-live; no FK.
  - `origin_title`, `origin_alias`, `origin_content`, with the CHECKs of the base text (`solution_document_chapters_origin_title`, `…_origin_alias`, `…_origin_content`) and CONSTRAINT `solution_document_chapters_origin_shape` CHECK (`(origin_title IS NULL) = (origin_content IS NULL) AND (origin_title IS NULL OR source_chapter_id IS NOT NULL)`): the repository text a chain of copies started from. A copy from a solution chapter takes over that chapter's origin text, else its base text, when it has a `base_chapter_id`; a chapter the source added has none. It is used only when the source never went live (D4).
  - The CHECK `solution_document_chapters_base_shape` is replaced under the same name by `(base_title IS NULL) = (base_content IS NULL) AND (base_version IS NULL OR base_title IS NOT NULL)`: base text without a version is allowed.

  A chapter copied from a solution document takes over the source chapter's `base_chapter_id` (its repository origin, or null when the source added it), sets `source_chapter_id`, records the source chapter's current text as `base_title`, `base_alias` and `base_content`, and leaves `base_version` null. A copy from the repository sets `base_version` as in change 4. The plateau mode never reads `base_version` (D4).
- **`solution_document_removed_chapters`:**
  - a surrogate key `id UUID PRIMARY KEY DEFAULT gen_random_uuid()` replaces `solution_document_removed_chapters_pkey`;
  - `base_chapter_id` and `base_version` become nullable;
  - new columns `source_chapter_id UUID`, `base_title`, `base_alias` and `base_content`, with CHECKs named like those of the chapters (`solution_document_removed_chapters_base_title`, `…_base_alias`, `…_base_content`);
  - CONSTRAINT `solution_document_removed_chapters_origin` CHECK (`base_chapter_id IS NOT NULL OR source_chapter_id IS NOT NULL`);
  - CONSTRAINT `solution_document_removed_chapters_base_shape` CHECK (`(base_title IS NULL) = (base_content IS NULL) AND (base_version IS NOT NULL OR base_title IS NOT NULL)`);
  - partial unique indexes `solution_document_removed_chapters_base_unique` on (`document_id`, `base_chapter_id`) and `solution_document_removed_chapters_source_unique` on (`document_id`, `source_chapter_id`), each where the column is not null;
  - `inherited BOOLEAN NOT NULL DEFAULT FALSE`: a removal copied from the source's removed chapters, with the source's origin text, else its base text, as base text. It is applied only when the source never went live (D4).

  A plateau solution records the base text of every removed chapter, so a deletion is detected by text (D4). Existing rows keep null base text; they belong to project solutions, which compare versions.
- The grants of V58 cover the changed tables; V59 grants nothing new.

### D2: Source of the copy

`SolutionDocumentSources` (in `io.oea.app.documentation`) resolves the candidates for (solution, subject, collection):

1. **Project mode, or no layers** (`PlateauContentStore.layers` empty, i.e. the basis `catalog` or a predecessor that is the baseline): the repository document, or the templates.
2. **With layers:** walk them from the nearest. At each layer, the candidates are the solution documents of the subject and collection in its solutions that are not `implemented` or `archived`. The first layer with at least one candidate gives the candidates. Without any, the source is the repository document, or the templates.
3. **A delta `new` of a layer** (`PlateauContentStore.proposedBy`): the only candidate is the proposing solution's document of the delta and collection; without it, the templates.

The contract:

- `listSolutionEntityDocuments` returns `sources` (at most 100) on each item of origin `repository` and on each offered collection: per candidate the solution `{ id, name }`, the document ID, the last change and the number of changed chapters. The offered collections of a plateau solution use a schema of their own (`SolutionOfferedDocumentCollection`), so the repository's `OfferedDocumentCollection` stays unchanged.
- `startSolutionDocument` takes the optional `sourceDocumentId` (UUID):
  - required with two or more candidates, else 422 naming `sourceDocumentId`;
  - optional with one candidate, which is then copied;
  - with none it must be absent, else 422 naming `sourceDocumentId`;
  - a value that is not a candidate gives 422 naming `sourceDocumentId`.
- The copy reads the source document under a share lock of its row (`FOR SHARE`), after the solution row, so it is one consistent state. It copies the chapters and, as `inherited`, the removed chapters with a `base_chapter_id`. The source document is unchanged.
- `documentation.document-started` gets `sourceKind` and, for `solution`, `sourceSolutionId` and `sourceDocumentId`; `copied` stays.

### D3: Proposed entities of a predecessor and their binding

A plateau solution addresses a proposed baseline entry by its `deltaId` (the predecessor solution's delta), as `getSolutionEntityDetails` does. `SolutionDocumentation.target` accepts such a delta for reads and writes when `PlateauContentStore.proposedBy(layers, solutionId, deltaId)` names a solution, else 404. `SolutionDocumentation.context` reads the metatype and name of that delta without the own-solution filter of `SolutionDocumentStore.newDelta`.

- **Binding.** In `goLiveOne`, after the entities of the deltas `new` are created (`createdEntities`), every solution document of another solution with `delta_id` = such a delta gets `entity_id` = the created entity and `delta_id` = null, in the same transaction. The own documents keep `delta_id` (change 4). The unique index `solution_documents_entity_unique` holds, because no solution can have an entity document for an entity that did not exist. `solution.went-live` gets the count `documentsBound`.
- **Removed delta (owner decision 2026-12-06).** `deleteSolutionDelta` (204, `SolutionDeltas.delete`) first discards the documents of the delta in its own solution (change 4), then, in the same transaction, refreshes `subject_name` and `subject_metatype_id` of the documents of other solutions and deletes the delta; `ON DELETE SET NULL` keeps those documents as orphaned. The same holds when a whole solution is deleted. `SolutionDelta` gets `documentsInOtherSolutions` (integer ≥ 0, 0 for other types) for the confirmation on SCR-061, and `solution.delta-removed` records the same count. The response stays 204.
- **Orphaned.** A document is orphaned when it has neither `entity_id` nor `delta_id`, or when its `delta_id` is neither a delta of the own solution nor proposed by a layer (the predecessor solution archived, or the basis of the target plateau changed to `catalog`). Reads mark it `orphaned: true` with the read-only reason `not-in-baseline` and show `subject_name`. Writes give 409 `urn:oea:problem:conflict` naming `readOnlyReason`. Discarding and reassigning (D9) stay possible. The go-live skips it: not applied, not counted, no conflict. The count of documented entities of a collection (`StoredDocumentedEntities`) counts orphaned documents too, so `deleteDocumentCollection` still answers 422.
- **Retiring.** An entity whose lifecycle in the content is `retiring` (`PlateauContentStore.entity`), by the own solution or a layer, is read-only with `retiring`.
- **Precedence of the reasons:** `solution-completed`, then `not-in-baseline`, then `retiring`, then `archived` and `not-assigned`.

### D4: Detection at its turn (plateau solutions)

`SolutionDocumentMerge` gets a plateau mode, chosen when the solution has a target plateau. Project solutions keep the version comparison of change 4 unchanged.

1. **Order.** `PlateauStore.goLiveOrder`, unchanged. The documents do not influence the order, so the field conflicts and the requirement "Solutions go live with their plateau" stay as they are.
2. **State at its turn.** For solution k, the state is the repository document with the earlier active solutions of the order applied in memory, as `SolutionGoLive.ahead` does for fields. Each earlier solution is applied with its own texts, also where it has a conflict itself. In `goLiveOne` during `PlateauGoLive.goLive`, the earlier solutions are already written and `implemented`, so they are skipped and the real repository is the state; this agrees with the previews checked before anything was written.
3. **Mapping a chapter** (solution chapters and removed chapters alike) to the state:
   1. by `base_chapter_id`;
   2. else through `live_chapter_id` of its source chapter (`source_chapter_id`), when the source solution went live;
   3. else to the chapter an earlier solution of the plateau created in the state from a chapter with the same `source_chapter_id`;
   4. else it has no counterpart: a chapter without base text is added; a chapter with base text is gone from the state.
4. **Conflicts,** with the kinds of change 4, compared by text (title, alias with null equal to null, content):
   - `changed-in-both`: a `changed` chapter whose mapped state differs from its base text;
   - `deleted-in-repository`: a `changed` chapter whose counterpart is gone;
   - `deleted-in-solution`: a removed chapter whose mapped state differs from its base text;
   - `alias-taken` and `documentation-limit` as in change 4.

   An unchanged chapter whose counterpart is gone is not created again, and a removed chapter whose counterpart is gone is ignored.
5. **Origin.** Each conflict names its origin: `solution` with the earlier solution of the plateau that last wrote the chapter in the simulated state, else `repository`. A change of the source after the copy reaches the state through the source's go-live, so it is `repository`; the repository version names the source solution (`DocumentChapterVersion.solution`), which SCR-070 shows.
6. **Source that never went live (owner decision 2026-12-06).** When the source document no longer exists or its solution is not `implemented` at this solution's turn, the copied state of the predecessor is taken over:
   - for every chapter with origin text, the origin text is the comparison base instead of the base text, and the chapter counts as changed when its text differs from the origin text, also when `changed` is false;
   - so it conflicts (`changed-in-both`, or `deleted-in-repository` when gone) only where the state differs from the origin text, i.e. where the repository or an earlier solution changed the chapter since the source copied it, and the texts differ;
   - a chapter the source added (no origin text, no counterpart) is created;
   - the `inherited` removed chapters are applied like removed chapters, compared with their base text.

   When the source went live, the origin text and the `inherited` removals are ignored: its state is already in the repository.
7. **Applying.** Each chapter is applied as in change 4. `live_chapter_id` is written for every chapter applied, created or matched, in every mode.

The comparison is by text, not by version: a state can come from an earlier solution of the plateau, which has no repository version yet.

Contract:

- `DocumentationConflictRef` gets `solutionId` (the solution with the conflict, needed in `merge-required` of a plateau) and `origin` (`{ kind: repository }` or `{ kind: solution, solutionId, name }`).
- `DocumentationConflictText.version` becomes nullable: a state of an earlier solution and a base text copied from a solution have none. The member `repository` of `DocumentationConflict` is the state at its turn.
- `PlateauGoLiveSolution` gets `documentationConflicts`; its `counts.documentsChanged` and the summed counts of `PlateauGoLivePreview` are filled; `merge-required` of `goLivePlateau` carries `documentationConflicts` next to `conflicts`; `plateau.went-live` gets `documentsChanged`.
- `listDocumentationConflicts` of a plateau solution runs the same detection.

### D5: Resolution against the state at its turn

For a plateau solution, every conflict carries `stateToken`: the SHA-256, as 64 lowercase hexadecimal characters, over the length-prefixed UTF-8 title, alias and content of the mapped state, or over the fixed marker `gone`.

- `DocumentationMergedResolution` and `DocumentationDeletionResolution` get `stateToken` (pattern `^[0-9a-f]{64}$`) as an alternative to `repositoryVersion`: exactly one of the two, else 400.
- A plateau solution takes `stateToken`, a project solution `repositoryVersion`; the other one gives 422 naming the field sent.
- A token that no longer matches the recomputed state gives 409 `urn:oea:problem:conflict` naming `stateToken`, and the conflict stays.
- `merged` writes the merged text and sets `base_title`, `base_alias` and `base_content`, and the origin text where present, to the state, and `base_version` to null.
- `keep` and `drop` act as in change 4.
- `keep-deletion` records the state as the base text of the removed chapter. `withdraw-deletion` adds the chapter back with the state's text as text and base text, keeping its `base_chapter_id` and `source_chapter_id`.
- `If-Match`, `chapterId` and the 422 cases stay as in change 4. For `deleted-in-solution`, `chapterId` is the removed chapter's `base_chapter_id`, else its `source_chapter_id`.
- `documentation.conflict-resolved` gets `origin` (`repository` or the solution ID).

### D6: Predecessor notice

For a document with a `source_document_id`, a read compares each chapter's base text with the current text of its source chapter by `source_chapter_id`, and notes the source chapters added or deleted since the copy. `getSolutionDocument` returns `sourceChanges`: the source solution `{ id, name }` and the changed chapter titles (at most 500), or null. `listSolutionDocuments` returns their count per document. The notice disappears once the texts agree, for example after a resolution against the source's text, and when the source document is deleted. It never blocks.

### D7: Frontend

- **SCR-069, "Edit in this solution".** Before the start, the page shows the repository document read-only, as in change 4; a proposed entity of a predecessor shows only "Edit in this solution". With several `sources`, a dialog lists the candidates with solution, last change and changed chapters, and the choice is required. With one source, it confirms with "Copy from <solution>"; with none, it behaves as in change 4. The notice "Changed in <solution> since the copy" names the chapters. An orphaned document shows "No longer in the baseline" with the stored subject name, "Assign to another entity" and "Discard changes".
- **SCR-070.** It gets the origin: the column header and the marker read `>>>>>>> <solution name>` instead of `Repository`. The resolution sends `stateToken`; a 409 naming it reloads and keeps "Your previous merge".
- **SCR-066.** It lists the documentation conflicts per solution with "Resolve", which opens SCR-070 for that solution.
- **"Assign to another entity".** A dialog searches the content of the solution (the baseline search of SCR-061) and offers only subjects for which the collection is offered and writable; it sends `reassignSolutionDocument` with the document version. It is offered on SCR-069 and in the area "Documentation" for orphaned documents.
- **SCR-061.** The area "Documentation" shows the notice count and the orphaned mark. The removal confirmation of a delta `new` names `documentsInOtherSolutions`.
- **Read-only reason.** `plateau-mode` is removed from the client; `not-in-baseline` is added.

### D8: Security

- **Permissions,** unchanged: reads with `entity:read` (the names of predecessor-plateau solutions in `sources` and `sourceChanges` are readable like the warnings of change 4), writes and resolutions with `solution:write`, the plateau preview and go-live with `plateau:go-live` only, which applies the documents without checking `solution:write`, as for fields.
- **Input limits:** `sourceDocumentId` is a UUID; the target of a reassignment is exactly one of `entityId` (integer ≥ 1) and `deltaId` (UUID); `stateToken` exactly 64 lowercase hexadecimal characters (63 and 65 give 400); the merged text keeps the chapter limits (title 1–200, alias ≤ 60, content ≤ 100 000); `sources` at most 100 and `sourceChanges` at most 500 entries.
- **Audit:** `documentation.document-started` with the source (D2), `documentation.conflict-resolved` with `origin` (D5), `solution.went-live` with `documentsBound` (D3), `solution.delta-removed` with `documentsInOtherSolutions` (D3), `plateau.went-live` with `documentsChanged` (D4), `documentation.document-reassigned` (D9). Refused writes and reads are not audited; the content never reaches the audit trail.

### D9: Reassigning an orphaned document (owner decision 2026-12-06)

`reassignSolutionDocument` (`POST /solutions/{id}/documents/{documentId}/subject`, `solution:write`, `If-Match` on the document version, 429 declared). The body is exactly one of `entityId` (integer ≥ 1) and `deltaId`, else 422 naming `entityId`. In the transaction of a write (solution row `FOR SHARE`, then the document):

- 409 `solution-completed` for an implemented or archived solution;
- 409 `urn:oea:problem:conflict` naming `orphaned` for a document that is not orphaned;
- 404 for an unknown target: a deleted or unknown entity, an entity outside the content, or a delta that is neither a delta `new` of the solution nor proposed by a layer (as `SolutionDocumentation.target`);
- 422 naming `entityId` or `deltaId` for a target that is read-only (`retiring`) or for which the collection is not offered (archived, or not assigned to its metatype or a base type);
- 409 `urn:oea:problem:conflict` naming `collectionId` when the target already has a solution document of the collection;
- 412 for a stale and 428 for a missing `If-Match`.

It sets `entity_id` or `delta_id`, refreshes `subject_name` and `subject_metatype_id`, raises the document version and audits `documentation.document-reassigned` with the solution, the collection, the stored subject name and the new subject. The chapters, their base and origin texts, the removed chapters and the source stay as they are.

**Go-live after a reassignment.** A mapping (D4 step 3) counts only when the mapped repository chapter belongs to the repository document of the current subject and collection, so a document reassigned to the subject its base came from merges as before. Otherwise its chapters count as added, unchanged ones included, under the rules of change 4 (template links, aliases, limits), and its removed chapters are ignored. The document records the subject its base belongs to only implicitly, through `base_document_id`, the source and the chapters' `base_chapter_id`.

## Risks / Trade-offs

- **Two comparison modes.** Project solutions compare versions and plateau solutions compare texts. This is accepted, because it keeps change 4 unchanged.
- **Simulation cost.** The preview recomputes the documents of all earlier solutions in order. This is bounded by the documents of one plateau and runs in the existing transaction.
- **Orphaned documents accumulate.** Documents of removed or archived predecessor entries stay until they are discarded or reassigned. They are listed with their mark in the area "Documentation".
- **Origin text.** A third copy of the text per chapter copied from a solution. This is accepted, so a source that never goes live loses nothing.
- **Dependent resolutions.** A conflict against an earlier solution's text becomes stale when that solution changes or resolves the chapter; the token gives 409 and the window reloads. Resolving in the go-live order avoids it.
- **Size of the change.** Storage, contract extensions, the plateau go-live and four screens. It stays one change, because the plateau documentation cannot be released without its go-live and resolution.

## Migration Plan

V59 is additive, apart from:

- the replaced CHECK `solution_document_chapters_base_shape` (relaxed, no row violates it);
- the surrogate key of `solution_document_removed_chapters` and its nullable `base_chapter_id` and `base_version`, with the old uniqueness kept as a partial unique index;
- the backfill of `source_kind` and of `subject_name` and `subject_metatype_id`;
- the FK of `solution_documents.delta_id` changed from `CASCADE` to `SET NULL`, and the relaxed CHECK `solution_documents_subject`.

Removing a delta `new` keeps discarding the documents of its own solution, now explicitly in the service.

Before this change only project solutions had documents, and they keep the version comparison, so no behavior changes for them.

## Owner Decisions

- **2026-12-05 (answers to the review of change 4):**
  - an entity a predecessor-plateau solution proposes is documentable;
  - solution-against-solution conflicts are resolved in the merge window;
  - the copy comes from the predecessor state.
- **2026-12-05 (this change):**
  - with several predecessor versions, the author chooses one at the start;
  - changes of the source after the copy show a notice, and the merge happens at the go-live.
- **2026-12-06 (answers to the check of this change):**
  - removing a predecessor's delta `new` keeps the documents of later solutions as orphaned ("No longer in the baseline"): read-only, discardable, not applied at the go-live, and not blocking the removal;
  - the chapters copied from a source solution that never goes live are taken over at the go-live, unchanged ones included, so nothing copied is lost;
  - an orphaned document can be reassigned to another subject of the solution, besides being discarded.

## Assumptions (technical, for the review)

- **Candidates.** They come only from the nearest layer that has any; farther layers are not mixed in.
- **Order.** The go-live order of a plateau stays `PlateauStore.goLiveOrder`; documents do not count.
- **Origin of a conflict.** It is the earlier solution of the plateau that last wrote the chapter in the simulated state, else the repository.
- **Chains of sources.** The origin text is the earliest repository text of a chain. When an intermediate source never goes live but an earlier one did, a chapter can conflict where a closer comparison would not; this errs towards a conflict, never towards a loss.
- **Reassignment target.** Only subjects of the solution's content; a reassigned document keeps its base and counts as added against another subject's repository document.
- **Seeded deletions.** A deleted chapter seeded from the templates is still not recorded, as in change 4.
