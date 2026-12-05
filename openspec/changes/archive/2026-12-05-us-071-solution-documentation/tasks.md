# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: the 15 operations of D2 under `/solutions/{id}` with `x-oea-authorization`. Reads use `entity:read`, writes and `listDocumentationConflicts` `solution:write`, and every authenticated operation declares 429. `If-Match` is on every write except the start; every write declares 412, 428 and 413. The schemas reuse those of change 2 with their limits: title 1–200, alias ≤ 60 with its pattern, content ≤ 100 000; the area uses `PageSizeParam` (1–200, default 50) and `CursorParam`; the subject is exactly one of `entityId` (≥ 1) and `deltaId`. They add:
  - `changed`, `moved` and `baseChapterId` on the solution chapter;
  - the conflict schema with its four kinds;
  - the resolution as a `oneOf` on `resolution` (`merged`, `keep`, `drop`, `keep-deletion`, `withdraw-deletion`), `repositoryVersion` ≥ 1;
  - the problem type `documentation-limit` (409, `documentIds`);
  - `readOnlyReason` with `retiring`, `solution-completed` and `plateau-mode`;
  - `documentationConflicts` in `merge-required` and `SolutionGoLivePreview`;
  - `documentsChanged` in `SolutionGoLiveCounts`;
  - `revisedIn` on `getEntityDocument` and `solution` on `DocumentChapterVersion`.

  Verification: Redocly, `check_openapi_authorization.py` with its test, and `check_openapi_conventions.py` with its test.

## 2. Database and backend

- [x] 2.1 V58 (D1).

  Verification is the migration test:
  - exactly one of `entity_id` and `delta_id` (both or none rejected);
  - the unique starts;
  - title 200 accepted and 201 rejected, alias 60 accepted and 61 rejected, content 100 000 accepted and 100 001 rejected, on the chapter, its `base_*` columns and its versions; position 499 accepted and 500 rejected;
  - the cascade from the solution and the delta;
  - `solution_id` on the versions set to null when a solution is deleted.
- [x] 2.2 `SolutionDocumentation` with `SolutionDocumentStore` (D1 to D3): start (copy or templates), read, the chapter operations, discard, the read-only rules, the locking, the audit, and the collection count including solution documents.

  Verification is integration tests:
  - **Start:** the copy keeps titles, aliases, content, order, nesting and template links, sets `base_*` and version 1, and leaves the repository unchanged; seeding for a delta `new` (against its metatype) and for an entity without a document; a second start gives 409; a collection not offered gives 422; both or none of `entityId` and `deltaId` give 422; `entityId` 0 gives 400; a deleted entity, an entity outside the content and a delta of another solution give 404.
  - **Editing:** each chapter operation works in the solution and leaves the repository unchanged. Limits: title 1 and 200 accepted, empty and 201 rejected; alias 60 accepted and 61 rejected; content 100 000 accepted and 100 001 rejected; the 500th chapter accepted and the 501st rejected; depth 5 accepted and 6 rejected. Missing `If-Match` gives 428, a stale one 412. `changed` is set by a save and cleared by a save or restore back to the base text; `moved` is set by a move.
  - **Read-only:** a retiring subject, a plateau-mode solution (`plateau-mode`, also for the start, and its entity documentation listed read-only without offered collections), and an archived and an unassigned collection each give 409 naming `readOnlyReason`; an `implemented` and an `archived` solution give 409 `solution-completed`; nothing changes and nothing is audited; reads name the reason. A write waiting on a go-live of the same solution sees `implemented`.
  - **Permissions:** 403 without `solution:write` for each write and for `listDocumentationConflicts`, and without `entity:read` for each read; 401 without a session.
  - **Discard:** the documents are deleted with their chapters, versions and removed chapters, and the discard is audited; removing a delta `new` discards its documents; removing a delta `modified` keeps them.
  - **List:** a page size of 200 accepted and 201 rejected, 1 accepted and 0 rejected; 51 documents give 50 and a cursor, and the cursor gives the 51st.
  - **Audit:** each accepted write carries `solutionId`; no content in the details.
  - **Collection:** deleting a collection with only solution documents gives 422 naming `documentedEntityCount`.
- [x] 2.3 `SolutionDocumentMerge`: the conflict detection and the merge into the repository in `goLiveOne` (D4), and `listDocumentationConflicts` and `resolveDocumentationConflict` (D2).

  Verification is unit tests of the pure detection and integration tests of the go-live:
  - **Applied without a conflict:** changed only in the solution (taken over, new version naming the solution with the solution author); changed only in the repository (kept); added in the solution (created under the mapped parent, at the root end when the parent is gone, without a template link the repository already has); added in the repository since (kept, appended); deleted in the solution and unchanged in the repository (deleted, with the repository subchapters added since moved up); deleted on both sides (no conflict); moved in the solution (parent and position); a new entity's document created; an entity without a repository document gets one; a seeded document whose repository document was started meanwhile (matched by template); the document of an entity deleted meanwhile applied.
  - **Conflicts:** `changed-in-both` (repository version `base_version + 1`, while exactly `base_version` gives none); `deleted-in-repository`; `deleted-in-solution`; `alias-taken` (cleared by a save of another alias). Each gives 409 `merge-required` with `documentationConflicts`, together with field conflicts, and nothing changes (no entity, delta, chapter or status).
  - **Limit:** a merged document of exactly 500 chapters and depth 5 goes live, and 501 chapters or depth 6 give 409 `documentation-limit`, changing nothing.
  - **Resolution:**
    - `merged` against the current version removes the conflict and records the version; against an older version, 409 `urn:oea:problem:conflict` naming `repositoryVersion`, and the conflict stays;
    - `keep` and `drop` for `deleted-in-repository`, `keep-deletion` and `withdraw-deletion` for `deleted-in-solution`;
    - a chapter without a conflict, or a resolution of the wrong kind, gives 422; without `solution:write` 403; a missing `If-Match` 428 and a stale one 412;
    - merged content of 100 000 characters is accepted and 100 001 gives 400; title 200/201 and alias 60/61 likewise; `repositoryVersion` 1 accepted and 0 rejected with 400;
    - each resolution audits `documentation.conflict-resolved`.
  - **Audit:** `documentation.taken-live` with its counts; `solution.went-live` with `documentsChanged`; `previewSolutionGoLive` with the counts and the conflicts.
- [x] 2.4 The plateau go-live unaffected (D5).

  Verification: the existing plateau go-live tests stay green; a plateau go-live leaves the repository documentation unchanged, and its result counts `documentsChanged` 0 for each solution.
- [x] 2.5 The notice and the warnings (D7).

  Verification: `revisedIn` lists active solutions only (not `implemented` or `archived`); the warnings appear in both solutions and do not block a save or a go-live; a delta `new` causes none.
- [x] 2.6 Cucumber `solution-documentation.feature`: start and edit in a solution, the repository unchanged, the go-live taking it over, a conflict blocking and being resolved, and the notice (REQ-206).

## 3. Frontend

- [x] 3.1 SCR-069 in the state of a solution (D8): the API adapter, the routes, the header with "Solution: <name>", "Show repository state", "Edit in this solution", the changed markers, the warnings and "Discard changes"; and the notice `revisedIn` on the repository page.

  Verification is unit specs: the adapter chooses the solution operations by route; "Edit in this solution" confirms and starts; the read-only reasons `retiring`, `solution-completed` and `plateau-mode` disable all actions, and `plateau-mode` offers no "Edit in this solution"; the notice shows one link per solution; and the editor's limits and the stale dialog work as in the repository.
- [x] 3.2 SCR-061 area "Documentation" and the documentation conflicts in the go-live dialog with "Resolve"; and the tab "Documentation" of SCR-012 in the state of a solution.

  Verification is unit specs: the list with "Load more"; "Discard changes" with its confirmation; the counts; the tab shown for a proposed entity and in a solution, without "Start"; and the tab hidden for a connection and a deleted entity.
- [x] 3.3 SCR-070 (D6) with `node-diff3` pinned at 4.0.0 (MIT), then `npm run build` and the licence generator.

  Verification is unit specs:
  - separate changes are merged without a marker;
  - an overlapping change gives one block;
  - "Accept solution", "Accept repository" and "Accept both" give the expected text;
  - "Mark as resolved" is disabled while a marker line is left and enabled after editing it away;
  - a 409 naming `repositoryVersion` reloads and keeps the previous merge;
  - "Keep" and "Drop", and "Keep deletion" and "Take repository changes", are offered for the deletion conflicts;
  - `alias-taken` saves the alias;
  - a merged content of 100 001 characters shows the limit message.

  Stories: SCR-070 with an overlapping and a separate change, SCR-069 in a solution, and SCR-061 with the area.

## 4. Documentation

- [x] 4.1 The manual (en/de): "Entity documentation" with the documentation in a solution, the notice, the warnings, the go-live and the merge window, and the solution page with the area "Documentation".
- [x] 4.2 The documents to update:
  - SCREENS.md: SCR-012, SCR-061, SCR-069 and the new SCR-070;
  - `docs/audit-event-catalog.md`: `solutionId` on `documentation.*`, `documentation.document-discarded`, `documentation.conflict-resolved`, `documentation.taken-live`, and `documentsChanged` on `solution.went-live`;
  - `docs/data-model.puml` and `business-objects/document-collection.md` (the solution documents);
  - the new US-158 "Document within a solution" (UC-09, persona Michael, SH-04) and REQ-206 "Documentation in solutions";
  - the API reference of the manual (en/de) for the new operations;
  - US-071, REQ-069 (the tab in a solution) and UC-09 (the realignment with the owner decisions of this change);
  - the sprint plan: S19 cut into five changes, change 4 implemented (project mode, V58) with the owner decisions of this change, and change 5 `us-071-plateau-documentation` described with the owner answers of 2026-12-05 (predecessor-proposed entities documentable, the copy from the predecessor-plateau solution or else the repository, conflicts between plateau solutions merged in SCR-070, the plateau go-live applying the documents in order).

  Then run `generate_traceability.py`.

## 5. Checks

- [x] 5.1 All local checks:
  - the full backend verify;
  - in the frontend: unit tests, `vue-tsc --build` as in CI without `components.d.ts` and `auto-imports.d.ts`, the story tests and `npm run build`;
  - `openspec validate us-071-solution-documentation --strict` and `openspec validate --specs --strict`;
  - the links, screens, manual and traceability scripts;
  - the licence check;
  - markdownlint on every changed Markdown file;
  - Redocly and the contract checks;
  - `python3 scripts/sync_agent_config.py --check`.
