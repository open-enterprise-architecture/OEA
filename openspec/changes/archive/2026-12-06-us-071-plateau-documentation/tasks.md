# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml`:
  - `sources` (at most 100) on the items of origin `repository` and on the offered collections of `listSolutionEntityDocuments` (the new `SolutionOfferedDocumentCollection`), and the optional `sourceDocumentId` (UUID) on `startSolutionDocument` (D2);
  - `sourceChanges` (at most 500 chapter titles) and `orphaned` on the solution document, and the notice count and `orphaned` in `listSolutionDocuments`;
  - on `DocumentationConflictRef`: `solutionId` and `origin` (`repository` or `solution` with ID and name); on the conflict `stateToken`; `DocumentationConflictText.version` nullable;
  - `stateToken` (pattern `^[0-9a-f]{64}$`) as the alternative to `repositoryVersion` in `DocumentationMergedResolution` and `DocumentationDeletionResolution`, exactly one of the two;
  - `documentationConflicts` in `PlateauGoLiveSolution` and in `merge-required` of `goLivePlateau`; the descriptions of `documentsChanged` (no longer 0 for plateau solutions);
  - `readOnlyReason` without `plateau-mode` and with `not-in-baseline`, in the enums of the solution documentation schemas;
  - `documentsInOtherSolutions` on `SolutionDelta`; `deleteSolutionDelta` stays 204, its description and that of `discardSolutionDocument` say that documents of other solutions stay orphaned;
  - the stored subject name of an orphaned document (`SolutionDocumentSubject` with `entityId` and `deltaId` both null);
  - the new operation `reassignSolutionDocument` (`POST /solutions/{id}/documents/{documentId}/subject`, D9) with `x-oea-authorization` `solution:write`, `IfMatchRequiredHeader`, the body with exactly one of `entityId` (minimum 1) and `deltaId` (UUID), and 200, 400, 401, 403, 404, 409, 412, 422, 428 and 429.

  Verification: Redocly, `check_openapi_authorization.py` with its test, and `check_openapi_conventions.py` with its test.

## 2. Database and backend

- [x] 2.1 V59 (D1) with the backfill.

  Verification is the migration test:
  - `source_kind` is backfilled to `repository` and to `templates`, and a value outside the three is rejected (`solution_documents_source_kind`);
  - `solution_documents_source`: a `source_document_id` with `source_kind = 'repository'` is rejected;
  - `source_document_id` becomes null when the source document is deleted;
  - deleting a delta sets `delta_id` of a document to null and keeps the document; `solution_documents_subject`: both null accepted, both set rejected;
  - `subject_name`: 255 characters accepted, 256 and empty rejected; backfilled for the existing documents of deltas;
  - `solution_document_chapters_origin_shape`: origin text with `source_chapter_id` accepted, without it rejected, `origin_title` without `origin_content` rejected; `origin_content` of 100 000 accepted and 100 001 rejected;
  - `inherited` defaults to false for the existing removed rows;
  - `solution_document_chapters_base_shape`: base text with and without `base_version` accepted, `base_version` without base text rejected, `base_title` without `base_content` rejected;
  - removed rows: with only `base_chapter_id` and with only `source_chapter_id` accepted, with neither rejected (`solution_document_removed_chapters_origin`); a second row for the same `base_chapter_id` or `source_chapter_id` of a document rejected; the existing rows keep their values and get an `id`;
  - the limits of the base text of removed rows: a title of 200 accepted and 201 rejected, content of 100 000 accepted and 100 001 rejected.
- [x] 2.2 Sources and start (D2).

  Verification is integration tests:
  - each source kind: the basis `catalog`, a predecessor with one candidate, a chain over two layers, a chain ended by a layer with the basis `catalog`, a predecessor that went live (the repository), no candidate (the repository), and a proposed entity without a document (the templates);
  - `implemented` and `archived` predecessor solutions are not candidates;
  - `sourceDocumentId`:
    - two candidates without it give 422 naming it, and no document exists;
    - with one of them, that one is copied;
    - a non-candidate gives 422;
    - one candidate without it copies that one;
    - no candidate with it gives 422;
  - the copy takes over `base_chapter_id`, sets `source_chapter_id`, the base text and the origin text (the source's origin text, else its base text; none for a chapter the source added), leaves `base_version` null, copies the source's removed chapters as `inherited`, and leaves the source unchanged;
  - the audit `documentation.document-started` names `sourceKind`, `sourceSolutionId` and `sourceDocumentId`;
  - permissions: 403 without `solution:write`, nothing stored.
- [x] 2.3 Proposed entities of a predecessor (D3).

  Verification:
  - start and edit by `deltaId` of a predecessor solution;
  - a delta of a solution outside the layers gives 404;
  - the binding at the predecessor's go-live (`entity_id` set, `delta_id` null; the own document keeps `delta_id`; `documentsBound` in `solution.went-live`);
  - the removed delta: `documentsInOtherSolutions` on the delta before, the removal not blocked, the own document discarded, the document of the other solution kept orphaned with its `subject_name`, and the count in `solution.delta-removed`;
  - a deleted predecessor solution: its documents' later copies are kept orphaned;
  - orphaned by the removed delta, by the archived predecessor and by the basis changed to `catalog`: `not-in-baseline`, a write gives 409 and is not audited, discard works, and the go-live skips it (not applied, not counted);
  - a collection with only an orphaned document cannot be deleted (422 `documentedEntityCount`);
  - a predecessor-retired entity gives 409 `retiring`;
  - the precedence: `solution-completed` over `not-in-baseline` over `retiring`.
- [x] 2.4 Detection at its turn, applying and the plateau go-live (D4).

  Verification is unit tests of the pure function and integration tests of the plateau go-live:
  - two solutions changing different chapters are both applied;
  - the same chapter changed by both gives a conflict for the later one with the earlier one as origin;
  - only the earlier one changed: no conflict;
  - the source changed after the copy and went live, and the later changed too: a conflict with the origin `repository`; the later unchanged: the source's text is kept;
  - a source that never went live (archived, and its document discarded):
    - an unchanged copied chapter that the source changed is taken over, and one the source did not change leaves the repository text;
    - a changed chapter is compared with the origin text: no conflict when the repository is unchanged since the source's copy, `changed-in-both` when it changed, `deleted-in-repository` when it was deleted;
    - a chapter the source added is created, and an `inherited` removal deletes the repository chapter when unchanged and conflicts when changed;
  - a source that went live: the origin text and the `inherited` removals are ignored;
  - a deletion on one side and a change on the other, in both directions;
  - a chapter added by the source maps through `live_chapter_id`, and its deletion in the later solution deletes it;
  - `live_chapter_id` is written;
  - the order stays `PlateauStore.goLiveOrder`;
  - a stop changes nothing (no plateau, solution, entity or chapter), and `merge-required` names the solution of each conflict;
  - `documentsChanged` per solution and summed in the preview, the go-live and `plateau.went-live`;
  - project solutions keep the version comparison (the change 4 tests stay green).
- [x] 2.5 Resolution with `stateToken` (D5).

  Verification:
  - a matching token resolves, and the base text becomes the state;
  - a stale token (the repository saved, or an earlier solution saved) gives 409 naming `stateToken`, and the conflict stays;
  - both `stateToken` and `repositoryVersion`, or neither, give 400;
  - a token of 63 or 65 characters, or with uppercase letters, gives 400;
  - a plateau solution with `repositoryVersion`, and a project solution with `stateToken`, give 422;
  - `keep`, `drop`, `keep-deletion` and `withdraw-deletion` work against the state;
  - the merged content of 100 000 characters is accepted and 100 001 is rejected, a title of 200 accepted and 201 rejected;
  - 403 without `solution:write`, and 412 with a stale `If-Match`;
  - the audit carries `origin`.
- [x] 2.6 The predecessor notice (D6).

  Verification:
  - a source save after the copy names the chapter;
  - a chapter added and one deleted in the source are named;
  - no notice without a change, and none after a resolution that matches;
  - a deleted source gives no notice.
- [x] 2.7 Reassigning an orphaned document (D9).

  Verification is integration tests:
  - an orphaned document reassigned to an entity of the baseline, to an own delta `new` and to a delta `new` of a layer: the subject and `subject_name` change, the version grows, the chapters stay, `orphaned` is false, and `documentation.document-reassigned` is written;
  - the go-live after the reassignment: chapters count as added against the repository document of the new subject; reassigned back to the subject of its base, it merges as before;
  - negative cases, each changing nothing and not audited:
    - a document that is not orphaned gives 409 naming `orphaned`;
    - a target with a solution document of the collection gives 409 naming `collectionId`;
    - a retiring target, and a target whose metatype has no assignment of the collection or whose collection is archived, give 422;
    - an unknown entity, a deleted entity, an entity outside the content and a delta of a solution outside the layers give 404;
    - both or neither of `entityId` and `deltaId` give 422 naming `entityId`;
    - `entityId` 1 is accepted for an existing entity and 0 rejected with 400; a `deltaId` that is no UUID gives 400;
    - a stale `If-Match` gives 412, a missing one 428;
    - an implemented or archived solution gives 409 `solution-completed`;
    - 403 without `solution:write`.
- [x] 2.8 Cucumber `plateau-documentation.feature`: the copy from the predecessor with a choice, a proposed entity, the plateau go-live with a solution-against-solution conflict resolved, an archived source taken over, an orphaned document reassigned, and the notice (REQ-206, US-159).

## 3. Frontend

- [x] 3.1 SCR-069 (D7): the source dialog (several, one, none), the notice, the orphaned state, and `plateau-mode` removed.

  Verification is unit specs: the choice is required with two candidates; one candidate confirms with its name; the notice lists the chapters; orphaned shows the stored name with "Assign to another entity" and "Discard changes" and no edit action; `not-in-baseline` replaces `plateau-mode`; the dialog "Assign to another entity" offers only subjects with the collection offered, sends the version, and shows a 409 or 422 without closing.
- [x] 3.2 SCR-070 with the origin and `stateToken`; SCR-066 with the documentation conflicts and "Resolve"; SCR-061 with the notice count, the orphaned mark with "Assign to another entity", and the delta removal confirmation.

  Verification is unit specs:
  - the marker and the header name the solution;
  - a 409 on `stateToken` reloads and keeps the previous merge;
  - SCR-066 lists the conflicts per solution and opens SCR-070;
  - the removal confirmation names the count and says the documents stay as "No longer in the baseline".

  Stories: SCR-066 with documentation conflicts, SCR-070 against a solution, and SCR-069 with the source dialog.

## 4. Documentation

- [x] 4.1 The manual (en/de): plateaus and entity documentation, covering the documentation in plateau solutions, the source choice, proposed entities, the notice, the plateau go-live with documentation conflicts and the merge against a solution. Run the VitePress build. Never write a bare `<placeholder>` in prose.
- [x] 4.2 The documents to update:
  - SCREENS.md: SCR-061, SCR-066, SCR-069 and SCR-070;
  - the audit catalog: `sourceKind`, `sourceSolutionId` and `sourceDocumentId` on `documentation.document-started`, `origin` on `documentation.conflict-resolved`, `documentsBound` on `solution.went-live`, `documentsInOtherSolutions` on `solution.delta-removed`, the new `documentation.document-reassigned`, and `documentsChanged` on `plateau.went-live`;
  - `docs/data-model.puml` and `business-objects/document-collection.md`;
  - the new US-159 "Document within a plateau solution" (UC-09, persona Michael);
  - REQ-206 (plateau mode), US-158 and UC-09;
  - the sprint plan (change 5 implemented, the owner decisions).

  Then run `generate_traceability.py`.

## 5. Checks

- [x] 5.1 All local checks:
  - the full backend verify;
  - in the frontend: unit tests, `vue-tsc --build` as in CI without `components.d.ts` and `auto-imports.d.ts`, the story tests and `npm run build`;
  - the manual: the VitePress build;
  - `openspec validate us-071-plateau-documentation --strict` and `openspec validate --specs --strict`;
  - the links, screens, manual and traceability scripts;
  - the licence check;
  - markdownlint on every changed Markdown file;
  - Redocly and the contract checks;
  - `python3 scripts/sync_agent_config.py --check`.
