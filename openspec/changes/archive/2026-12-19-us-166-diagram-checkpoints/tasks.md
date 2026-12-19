# Tasks

## 1. Contract

- [x] 1.1 Add `listDiagramCheckpoints` (GET, `DiagramCheckpointList` with `items`, at most 1000), `createDiagramCheckpoint` (POST, 201 with `ETag`) and `renameDiagramCheckpoint` (PATCH with required `If-Match`, 200 with `ETag`), with `DiagramCheckpoint` (with `version`) and `DiagramCheckpointInput` (`name` with `maxLength: 200`) (D1).
  - Responses: 400, 401, 403, 404, 409 `urn:oea:problem:name-taken`, 412 and 428 on the rename, 422 `urn:oea:problem:limit-reached`, 429.
  - `x-oea-authorization`: `entity:read` for the list, `entity:write` for the writes; the descriptions name the person requirement (403 for the local system admin account and service accounts).
  - Verification: Redocly lint, `check_openapi_conventions.py` with its test, `check_openapi_authorization.py` with its test.
- [x] 1.2 Add `compareDiagramState` (`GET /diagrams/{id}/comparison`), `previewDiagramRestore` (`POST /diagrams/{id}/restore-preview`) and `restoreDiagramState` (`POST /diagrams/{id}/restore`, required `If-Match` with the diagram version), with `DiagramComparison`, `DiagramRestorePreview` (with `diagramVersion`, `previewDigest`, `operationCount`) and `DiagramRestoreRequest` (`checkpointId` or `versionId`, and `previewDigest` for the restore), the enum of the skip reasons of D4, and the problem types `comparison-too-large`, `state-not-reconstructable`, `restore-too-large`, `restore-preview-outdated` (409) and `restore-failed` (D2 to D5).
  - The restore declares 412 and 428; all three declare 400 for none or both of `checkpointId` and `versionId`.
  - `DiagramHistoryVersion` gains `restore` (null, or the checkpoint name or version restored to); `listDiagramHistory` drops "Restoring a version belongs to a later change".
  - Verification: as 1.1.
- [x] 1.3 Add the session message `CollaborationRestoredMessage` (`type: restored`, `serverSeq`, `person`, `checkpointName` or `versionId`) to `CollaborationServerMessage` and its discriminator, and describe it in `getDiagramCollaboration` next to `resync`; `not-undoable` covers operations at or below the latest restore (D5).
  - Verification: as 1.1.

## 2. Backend

- [x] 2.1 Migration (D1, D2, D5, D7): `diagram_checkpoints`, `diagram_restores`, `diagrams.reconstructable_from_seq` set to `operation_seq`, and `restore` in the check of `diagram_versions.close_reason`; grants for `oea_app`.
  - Verification: a migration test.
    - A name of 200 characters is accepted and one of 201 rejected by the `CHECK`.
    - The unique index rejects a name that differs only in case.
    - Deleting a diagram row cascades to its checkpoints.
    - An existing diagram gets `reconstructable_from_seq` = its `operation_seq`; a new one 0.
- [x] 2.2 Complete the operation log (D7): `logSave` with the old state of `shape.remove` (with the cascade) and `edge.remove`, the old values of `entity.set` and `entity.parent`, and `line.add` and `line.remove`; `deletedAt` in the old value of `entity.delete` on both paths.
  - Verification: integration tests of `saveDiagramView` and the session: each kind is logged with its old value; a removed container logs its nested shape, edges, lines and note links.
- [x] 2.3 State reconstruction (D2): one ordered range scan of the rows after the position, streamed, with the cascades as rows of their targets.
  - Verification: unit tests and integration tests.
    - The reconstruction equals the view read at each position of a recorded sequence of 30 operations of the session and of `saveDiagramView` (shapes, nested shapes, edges, lines, notes, note links, entity renames, parent changes, creations, deletions in the diagram and in the catalog).
    - The position `reconstructable_from_seq` is accepted and the one below it answered with 422 `state-not-reconstructable`; the position `operation_seq` gives the current view.
    - The query plan of the read is a range scan of `diagram_operations_seq` (EXPLAIN in the test), and a reconstruction over 100,000 later rows completes within 5 s.
- [x] 2.4 Checkpoint service and controller (D1).
  - Verification: integration tests for every scenario of "Name and rename checkpoints".
    - Names of 1 and 200 characters are accepted; names of 0 and 201 characters and names of only white space are answered with 400.
    - The 1000th checkpoint is accepted and the 1001st answered with 422.
    - A name taken in another case is answered with 409.
    - A rename without `If-Match` is answered with 428 and a stale one with 412; a rename to the same name raises no version.
    - A reader, the local system admin account and a service account get 403; another diagram's checkpoint and a deleted diagram give 404.
    - The audit holds both events.
- [x] 2.5 Comparison (D3).
  - Verification: integration tests for every scenario of "Compare a state with the current state".
    - A restricted property is restricted, a hidden one left out, and an override read audited.
    - 20,000 differences are answered and 20,001 give 422 (with a generated log; the count rule is the one of D3).
    - A checkpoint or version of another diagram gives 404; none or both give 400; no `entity:read` gives 403.
- [x] 2.6 Restore planner (D4).
  - Verification: unit tests per rule.
    - An attribute changed in the diagram is reset, and one changed elsewhere afterwards is skipped.
    - A creation is deleted, and one used elsewhere is skipped for each reference of D4.
    - A deletion through the diagram is restored, and one deleted elsewhere stays deleted.
    - A removed container comes back with its nested shapes, edges, lines and note links in the order of D4.
    - Each skip reason of D4 skips the item together with its dependent operations.
    - Notes and their links are planned.
- [x] 2.7 Preview and restore endpoints (D5): the internal batch entry point of `DiagramOperations` (no limit of 500, re-adding removed IDs, restorations before and deletions after the layout), the versions closed with `restore`, `diagram_restores`, the audit `diagram.state-restored`, the thread detachment and messages, the broadcast `restored` after the commit, the undo barrier, and the replay rule for offline groups.
  - Verification: integration tests for every scenario of "Scope of a restore", "Restore preview" and "Apply a restore".
    - 5,000 operations are restored and 5,001 answered with 422 without change (with a generated state).
    - A restore without `If-Match` gives 428, a stale one 412, and a changed plan 409, each without change.
    - A reader, the local system admin account and a service account get 403.
    - A refused operation gives 422 `restore-failed`, rolls back and sends no `restored`.
    - The earlier versions are kept, and the restore's versions are closed with `restore`.
    - An undo of a restore operation and of an own operation before the restore give `not-undoable`.
    - A replay of an offline move of a restored element by another person, and by the restoring person, is a conflict.
    - A re-added shape attaches its thread again; a removed one detaches it with its last position.
- [x] 2.8 Cucumber feature `diagram-checkpoints.feature` (@US-166) for AC1, AC2, AC6, AC7, AC8 and AC9.
  - Verification: the Cucumber runner.

## 3. Frontend

- [x] 3.1 API types, the history panel with checkpoints, "Name current state", "Rename" and the mark "Restore to …" (D6).
  - Verification: component tests.
    - Checkpoints are placed between versions by position.
    - A reader sees "Compare" only; a state below `reconstructable_from_seq` offers neither "Compare" nor "Restore…".
    - The counter accepts 200 characters and blocks 201.
    - The 409 message is shown, and a 412 on the rename reloads the list.
- [x] 3.2 Comparison mode of the canvas, with marks, faded removed outlines, the difference list with centring, "Close comparison", read-only, and ending on a remote change (D6).
  - Verification: component tests.
    - Each mark kind has its icon and text label and an accessible name.
    - Editing actions are absent in the mode.
    - Choosing a list entry selects and centres the element.
    - An incoming `restored` or `applied` ends the mode with the notice.
- [x] 3.3 Restore dialog with the preview sections, "Restore" with `If-Match` and `previewDigest`, the 412 and 409 refresh, the 422 messages, and the handling of `restored` by all participants: `operationSeq` set, the view and the threads read again, the undo stack cleared, and during an offline phase or a replay handled like `resync` (D5, D6).
  - Verification: component and unit tests.
    - The sections render the preview.
    - A 412 and a 409 show the new preview and the notice.
    - `restored` reads the view and the threads; an `applied` with the next number after it applies without a resync.
    - Undo after the restore shows "This change cannot be undone."
- [x] 3.4 Stories: `Checkpoints` and `NameCheckpoint` in SCR-072, and `Comparison` and `RestorePreview` in SCR-021, with defensive play functions (unique test IDs, a click before keys).
  - Verification: `npx vitest run` with the story project in CI.
- [x] 3.5 i18n in English and German.
  - Verification: the i18n completeness test.

## 4. Documentation

- [x] 4.1 Update `docs/data-model.puml` and `business-objects/diagram.md`: `diagram_checkpoints` (with `version`), `diagram_restores`, `reconstructable_from_seq`, the close reason `restore`, the restore rules of the owner decision of 2026-12-18, and the version and change history.
  - Verification: link validation.
- [x] 4.2 REQ-204: add the owner decisions to its context, then regenerate the traceability.
  - Verification: `generate_traceability.py --check`.
- [x] 4.3 SCREENS.md: SCR-072 (checkpoints, compare, restore, the restore mark) and SCR-021 (comparison mode, restore dialog). Add `diagram.checkpoint-created`, `diagram.checkpoint-renamed` and `diagram.state-restored`, and the reason `diagram-restore` of `entity.deleted` and `entity.restored`, to `docs/audit-event-catalog.md`.
  - Verification: `check_screens.py`, link validation.
- [x] 4.4 Manual: the history section of the diagram page in English and German, with "Checkpoints", "Compare" and "Restore", what a restore resets and what it skips, and US-166 in the `stories:` front matter.
  - Verification: `check_manual.py`, markdownlint.
- [x] 4.5 Set US-166 to done, with the acceptance criteria checked.
  - Verification: `openspec validate us-166-diagram-checkpoints --strict` and `openspec validate --specs --strict`.
