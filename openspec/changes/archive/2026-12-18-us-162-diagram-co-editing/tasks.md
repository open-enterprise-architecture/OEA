# Tasks

## 1. Contract and data model

- [x] 1.1 `api/openapi.yaml`: the client messages `op`, `ops` and the server messages `ack` (with `diagramVersion` and the old values), `reject` (code, target, index), `applied` (with `diagramVersion` and the author), `access`, `resync` in `CollaborationClientMessage` and `CollaborationServerMessage` with the operation kinds of design D2, their limits (batch at most 500) and the reject codes and their order of D3; `operationSeq` and `canEdit` in the welcome and `operationSeq` in `DiagramView`; the frame limit 262,144 bytes and the rate (20 messages and 500 operations per second) in the description of `getDiagramCollaboration`; `changeDiagramViewpoint` names the resync of open sessions; `valueRef` of `entity.set` and `POST /diagrams/{id}/collaboration/values` (`uploadCollaborationValue`, `entity:write`, body at most 4,194,304 bytes with 413, 201 with the token and its expiry, 403, 404, 422, 429; D13); `sessionGroup` (ID, `versionCount`, `diagramId`, `diagramName`) on the versions of `getEntityHistory` and `getPortalEntityHistory`, the diagram fields `null` in the portal (D7); `GET /diagrams/{id}/history` (`listDiagramHistory`, `entity:read`, `limit` 1 to 100, default 50, cursor) and `GET /diagrams/{id}/history/{versionId}` (`getDiagramHistoryVersion`, `entity:read`, 404 for an unknown version); `collaborationVersionIdleMinutes` (1 to 60) and `collaborationVersionMaxMinutes` (5 to 240) in the system settings with the 400 of a maximum below the idle window; `saveDiagramView` names that an accepted save is logged as operations, reaches open sessions and keeps its audit `diagram.layout-saved`; the version page of the history at most 1000 operations with a cursor.

  Verification: Redocly lint without new problems, `check_openapi_conventions.py` with its test, `check_openapi_authorization.py` with `test_check_openapi_authorization.py`; the generated interfaces compile.

- [x] 1.2 Flyway migration: `diagram_operations` (`person_id` referencing `persons`, `entity_version` with an index on target and entity version, unique `diagram_id`, `server_seq`) and `diagram_versions` (object type and ID, the windows at opening, a partial unique index of one open version per diagram, person and object) (D4, D7), the `serverSeq` counter of `diagrams`, the two columns of `system_settings` with checks for their ranges and the maximum not below the idle window; grants of the runtime role: `diagram_operations` append-only (`SELECT`, `INSERT`), `diagram_versions` `SELECT`, `INSERT`, `UPDATE`; the entity history tables stay append-only; `docs/data-model.puml` and `business-objects/diagram.md` (operation log, versions per author, with the reason of the change).

  Verification: migration test from the previous version; the check constraints reject 0 and 61 idle minutes and 4 and 241 maximum minutes and accept 1, 60, 5 and 240; a maximum below the idle window is rejected; a second open version of the same diagram, person and object is rejected; `UPDATE` and `DELETE` on `diagram_operations` are denied to the runtime role.

## 2. Backend

- [x] 2.1 The checks and writes of `DiagramViews.save` move into one service (`DiagramChanges`, D3) that checks a candidate state (complete layout plus repository changes) with the existing validators and writes only the difference; the mode of `saveDiagramView` keeps the version checks, the 409 `diagram-conflicts` of the whole save, `diagram.layout-saved` and its order of answers; the mode of the session maps issue paths to the operation, uses the current entity versions for `entity.set` and `entity.parent`, writes the `entity.set` operations of one batch on one entity as one entity write, keeps the strict mandatory rule and applies the conflict rule of D3; an accepted save writes its changes as operations of the principal and sends `applied` to open sessions (D4); `getDiagramView` reads in `REPEATABLE READ` with `operationSeq` (D1).

  Verification: every existing test of `saveDiagramView`, nesting, connections, viewpoint conflicts, n-connections, BPMN, data objects, assignments and continuum rules passes unchanged; a new test saves through the API while a session is open and the participant receives the operations in order, and the audit holds one `diagram.layout-saved` and no `diagram.operation-applied`; a view read during 100 concurrent operations always returns a state equal to the operations up to its `operationSeq`.

- [x] 2.2 Operations in the session (D1, D2, D3, D4): parsing and validation of `op` and `ops`, the per-diagram lock shared with `saveDiagramView`, one transaction per operation or batch under the row lock of the diagram, the operation log with gap-free `serverSeq` from the counter of the diagram row, `ack` with the old values and `diagramVersion`, `reject` with code, target and index, `applied` to every participant in `serverSeq` order; every kind and every canvas action of D2 (assignments, "Realized By", n-connections, data association values, quick-created targets, cascade of `shape.remove`, `entity.delete` naming the deleted entities); the key mapping of new entities and connections (60 s); the order of checks of D3; operations count as session activity; `operationSeq` and `canEdit` in the welcome.

  Verification, `CollaborationEditingTests` (real WebSocket clients), parameterized where several values test one rule:
  - each kind of D2 applied and received by all participants in the same order, and read back through `getDiagramView`;
  - positions 100,000 and −100,000 applied, 100,000.01 and −100,000.01 rejected `invalid`; sizes 1 and 10,000 applied, 0.99 and 10,000.01 rejected; 12.34 applied, 12.345 rejected; 50 bend points applied, 51 rejected; a name of 255 characters applied, 256 rejected; a description of 2000 applied, 2001 rejected;
  - a batch of 500 applied, 501 rejected `invalid` with nothing applied; a batch whose 2nd operation fails rejects all with index 1; an operation of a batch sees the state after the operations before it (an `entity.create` and its `shape.add` by key);
  - 20 messages within one second applied, the 21st rejected `rate-limited`; two batches of 250 applied, the 501st operation of the second rejected `rate-limited`; the next second applied again (`MutableClock`);
  - an unknown `newEntityKey` rejected `invalid`; a key 59 s after its creation accepted, 60 s after rejected;
  - one test per reject code of D3 steps 2 to 11 (`forbidden` without `entity:write`, without `entity:delete` for `entity.delete`, without `visibility-scope:assign` for a scoping connection type, for a property without write access, for the local system admin account; `deleted`; `METATYPE_NOT_ALLOWED`; `diagram-conflicts`; `IMPORTED_READ_ONLY` for a locked field and accepted for an organization-own value of an imported entity; `entity-version-conflict` for `entity.delete`; `entity-blocked`; `MANDATORY_MISSING`), and one per pair of adjacent steps showing that the earlier code wins;
  - with conflicts of the viewpoint: `shape.remove` and `edge.remove` applied, a move and an `entity.set` rejected `diagram-conflicts`;
  - mandatory values (D3): an `entity.set` of an incomplete entity with two missing mandatory values rejected `MANDATORY_MISSING`; a batch filling one of two rejected, a batch filling both applied as one entity version; clearing a present mandatory value rejected `MANDATORY_MISSING`;
  - the 2000th shape of a diagram applied, the 2001st rejected `limit`;
  - `clientSeq` equal to the last one rejected `duplicate`;
  - a frame of 262,144 bytes processed, 262,145 closes with 1009;
  - `shape.remove` of a container removes its nested shapes and their edges and lines; `entity.delete` hides the shapes and edges of the cascade at every participant;
  - a rejected operation leaves the tables, the operation log and the audit unchanged;
  - 100 concurrent operations of 10 clients give gap-free `serverSeq` 1 to 100 and the same order at every participant.

- [x] 2.3 Merge (D5): per-attribute last writer, tombstones, no entity version check in the session, the entity version check of `saveDiagramView` and of the entity form unchanged.

  Verification: rename and move of one entity by two clients keep both; two renames end with the later in server order at both clients, the earlier in the operation log; an operation on a removed shape rejected `deleted` naming the remover; an entity form save with the version before a session change answers 409; the randomized convergence test of US-160 runs against the real server path (seeded, 20 clients, 200 operations each, all kinds) and every client ends with the server state.

- [x] 2.4 Audit (D6): `diagram.operation-applied` for layout operations without coordinates or values; repository operations with their existing events, carrying diagram and `serverSeq`; nothing for pointers, selections and presence.

  Verification: one event per accepted operation with author and `serverSeq`; none for a rejected one; the payload of a move contains no coordinates; a session with only pointers audits nothing.

- [x] 2.5 Versions per author (D7): open, join and close of layout and entity versions per diagram, person and object; closing by the sweep (idle, max) and when the author's last connection ends; entity versions written per operation as today, grouped by the diagram version; the two system settings with their checks and the audit of the settings change; `listDiagramHistory` and `getDiagramHistoryVersion`.

  Verification with the `MutableClock`, defaults 2 and 15 minutes: a second move 1:59 after the first joins the version, one 2:00 after the previous starts a new one; operations every minute close the version at 15:00 and open a new one; the last connection of the author ending closes the version with `left`, while a second open connection of the author keeps it open; two authors in the same minute give two versions; two field changes of one entity within a window give one diagram version of the entity with both operations and two entity versions, each restorable with the existing restore; a window changed in the settings applies to versions opened afterwards; settings: idle 1 and 60 saved, 0 and 61 rejected 400; maximum 5 and 240 saved, 4 and 241 rejected 400; a maximum below the idle window rejected 400; history limit 1 and 100 accepted, 0 and 101 rejected 400; a version page of 1000 operations and the next page by cursor; an unknown version or one of another diagram 404; a deleted diagram 404; without `entity:read` 403.

- [x] 2.6 Filtering per participant (D8) for `applied`, the old values of `ack` and the history: a `PropertyAccess.Snapshot` per message and recipient, `readableFor` per entity, the audit `property-override-access` with the channel `collaboration`; the history with the rule of `HistoryAccess`.

  Verification: a value of a role-restricted property arrives as `{"restricted":true}` to a reader without the read role and with the value to the sender and a holder of the read role; a connection-scoped value arrives for an entity in the reader's scope and restricted for one outside it; a value read through an override role arrives and audits `property-override-access` once per message; the history shows restricted and hidden values as the entity history does; no value of a restricted property appears in any frame sent to the reader (REQ-203 AC3).

- [x] 2.7 Undo (D9): `undoOf` checked against later operations of other authors on the same attribute or target; `undo-superseded` naming the person; the undo of a creation as soft delete with the rules and audit of `deleteEntity` (reason `undo-of-creation`) without `entity:delete`, and its six blocking references; `entity.delete` rejected `not-undoable`; the old values in `ack`.

  Verification: an undo after own operations only applied; an undo after another author's change of the same attribute rejected `undo-superseded`; an undo after another author's change of another attribute of the same shape applied; undo of `shape.add` removes, undo of `shape.remove` of a container restores it with its nested shapes, edges and lines; a re-add of a tombstone without `undoOf` rejected `deleted`; undo of a palette drop and of a drawn connection with a new target deletes the created entities and connections softly, removes their shapes and edges and audits `entity.deleted` with `undo-of-creation`, also for a holder of `entity:write` without `entity:delete`; parameterized, each blocking reference made by another person after the creation rejects the undo `undo-superseded` with nothing changed – an entity version (rename in the session, entity form, batch), a connection from it and one to it, an assignment, an n-connection on a created connection, a child by parent change, a shape of it in this and in another diagram, a reference value pointing to it, an open issue – and the same gesture without that reference is undone; a reference made by an own gesture whose entry was dropped rejects it; `entity.delete` with `undoOf` of an existing entity rejected `not-undoable`; an undo is logged and audited with `undo_of`.

- [x] 2.8 End of write access (D10): the sweep checks `entity:write`, sends `access` with `canEdit` false and true; every operation is checked per operation.

  Verification: write permission revoked → `access` `canEdit: false` within 5 s (real scheduler) and the next operation rejected `forbidden`; granted again → `canEdit: true` within 5 s; an operation right after the revocation and before the sweep rejected `forbidden`; a reader's welcome carries `canEdit: false`.

- [x] 2.9 Latency (D12): `CollaborationEditingLatencyIT` replaces `CollaborationRelayLatencyIT`; the test-scope prototype of US-160 is removed.

  Verification: p95 of changes at most 500 ms and of pointers at most 150 ms with persistence and audit, no operation lost; the values recorded in ADR-047 "Validation Result".

- [x] 2.10 Cucumber feature `diagram/collaboration-editing.feature` (`@US-162`) for AC1 to AC13 with the instance of US-161 (small connection pool).

  Verification: all scenarios pass in the full Cucumber run.

- [x] 2.11 Values larger than a frame (D13): `uploadCollaborationValue` with the checks, the in-memory tokens (single use, bound to person, login session, diagram, entity and property, 60 s, at most 5 unused per person, dropped by the sweep); `valueRef` in `entity.set`; the value inline in `applied`, filtered per D8.

  Verification: bodies of 4,194,304 bytes accepted and 4,194,305 answered 413; a token used after 59 s applied, after 60 s rejected `value-ref-invalid` (`MutableClock`); a used token, and a token sent by another person, in another login session, for another diagram, entity or property rejected `value-ref-invalid` with nothing changed; a token of a rejected operation still usable; 5 unused tokens issued, the 6th answered 429, and one again after an expiry; without `entity:write` 403, a property without write access 403, an entity not shown 422, an invalid value 422, an unknown diagram 404, a missing CSRF token or foreign origin rejected like every cookie write; a 50,000-character value reaches every participant inline and restricted to a reader without read access; the applied operation audited as `entity.updated`, the upload not audited; `check_openapi_authorization.py` lists the operation with `entity:write`.

- [x] 2.12 Entity history groups (D7): `sessionGroup` on each version of `getEntityHistory` and `getPortalEntityHistory` from `diagram_operations.entity_version` and `diagram_versions`.

  Verification: two entity writes of one author within the idle window name one group with `versionCount` 2; one 2:00 after the previous names a new group; a version of the entity form, the batch or a restore names none; with a page size of 2 a group of 3 names `versionCount` 3 on both pages; a period filter cutting a group keeps `versionCount` of the whole group; `diagramId` and `diagramName` set in the app and `null` in the portal; restore and partial restore of a version inside a group unchanged.

## 3. Frontend

- [x] 3.1 The operation model of US-160 (`operations.ts`, `apply.ts`, `rebase.ts`, `vueFlowAdapter.ts`) extended to the kinds of D2 and moved from the spike into the editor; the session of US-161 sends operations and batches, handles `ack`, `reject`, `applied`, `access`, gaps (resync) and the buffer before the view; the spike files `CollabCanvas.vue`, `CollabCanvas.stories.ts` and `simulatedServer.ts` go.

  Verification: unit specs per kind (apply, rebase, inverse for undo); `applied` buffered before the view and applied above its `operationSeq` only; a gap triggers one view read; the convergence spec of US-160 runs with all kinds.

- [x] 3.2 Canvas and details panel (D11): every gesture sends one operation (drag, resize, bend points, nesting, lanes, collapse, orientation, palette drop as batch, connection drawing, panel fields on leave or Enter, assignments, n-connections, deletion); "Save", "Unsaved changes", the leave dialog, the diagram and entity conflict dialogs go; rejected operations revert with their reason; remote changes outline the shape briefly in the author's colour (hidden from assistive technology, no motion under reduced motion); read-only on `canEdit: false` with its message; connection lost → read-only, after reconnect the view is read again and "N changes were not saved." names the targets.

  Verification: specs of the canvas, details panel, nesting, lanes, BPMN, data objects, assignments and n-connections adjusted from "Save" to operations, each sending exactly one message per gesture; a drag sends one operation with the final position, a container drag one batch with its nested shapes; a gesture of 501 independent operations is sent as batches of 500 and 1; a panel field sends on blur and on Enter, not on each key; no message above 262,144 bytes is sent (D13); "Change viewpoint" disabled while an operation waits for its `ack`, and `If-Match` uses the last `diagramVersion`; a `resync` reads the view; "1 change was not saved." and "2 changes were not saved."; all new texts in en and de; existing a11y story checks pass.

- [x] 3.3 Undo (D9): Ctrl+Z, Cmd+Z and the toolbar button "Undo" (disabled without an entry, accessible name, tooltip with the shortcut of the platform), the stack of 100 gestures, the inverse of a creation gesture, the messages "Not undone: <person> changed it since.", "Not undone: it is used by another change." and "This change cannot be undone."; no undo while a text field has focus (the field keeps its own undo).

  Verification: 100 own gestures then 100 undos undo all; 101 own gestures then 101 undos undo the last 100 and the 101st does nothing; an `undo-superseded` drops the entry and shows the message; focus in a text field leaves Ctrl+Z to the field; "Undo" disabled with an empty stack and enabled with one entry, its tooltip "Undo (Ctrl+Z)" and on macOS "Undo (⌘Z)"; the undo of a palette drop sends one batch with the removal and the deletion; texts in en and de.

- [x] 3.4 Diagram history (SCR-072): "History" on the diagram page opens a panel with the versions (author, time span, object, number of operations, "Load more") and a version with its operations and old and new values, "Restricted" where restricted; texts in en and de.

  Verification: spec with paging (50 per page, "Load more"), restricted values, empty history; stories `SCR-072-diagram-history.stories.ts` (light and dark, a11y: an h2 before any h3, `text-toned`, `findBy` for loaded content).

- [x] 3.5 System settings (SCR-038): the two windows with their ranges and the error of a maximum below the idle window.

  Verification: 1 and 60, 5 and 240 accepted; 0, 61, 4, 241 and a maximum below the idle window shown as errors; texts in en and de; story updated.

- [x] 3.6 Stories: SCR-021 with a live change of another participant (outline), a rejected operation, read-only after `canEdit: false` and "N changes were not saved."; the spike story of US-160 is replaced by a drag during remote moves in the real canvas.

  Verification: the story play functions run in CI.

- [x] 3.7 Inputs of an incomplete entity (D11): pending inputs per entity, "Not saved yet – fill the required fields", the pending marker on its shapes, one batch when the last mandatory value is filled, and the rules of D11 for completion by others, removal, deletion, `canEdit: false`, rejection, reconnect and leaving the page.

  Verification: with two missing mandatory values, filling one sends nothing and filling the second sends one batch with all pending inputs; a complete entity sends field by field; completion by another participant sends the remaining pending inputs and names the field the other changed; removal of the last shape, deletion of the entity, `canEdit: false` and a rejected batch discard and name the inputs ("1 change was not saved." and "2 changes were not saved."); a reconnect keeps them while the entity is shown and incomplete; leaving the page asks "1 input is not saved yet" and "2 inputs are not saved yet" with "Leave" and "Stay"; texts in en and de.

- [x] 3.8 Large values (D13): a value over 16,384 bytes UTF-8 and, largest first, further values until the message fits are uploaded and sent with `valueRef`; an expired or rejected token is uploaded again once.

  Verification: a value of 16,384 bytes sent inline and of 16,385 bytes uploaded; a batch of three values of 100,000 bytes uploads all three and fits one frame; a 413 shows the reason at the field.

- [x] 3.9 Entity history groups (D7) in `EntityHistoryView` (SCR-026 and the tab "History" of SCR-051): consecutive versions of one group as one expandable entry with author, time span, changed fields, "N versions" and "Changed in diagram <name>" (app only); restore, partial restore and "Compare" on the single versions.

  Verification: a group of 2 shown as "2 versions", a group of 1 as a single version with the diagram hint; a group of 51 with page size 50 joins one entry after "Load more"; the restore dialog opens for a single version of a group and the group offers none; the portal shows no diagram name; stories SCR-026 and SCR-051 with a group (light and dark, a11y: expandable entry as a button with `aria-expanded`); texts in en and de.

## 4. Documentation

- [x] 4.1 Manual en and de: the diagram page describes continuous saving, co-editing, the merge per attribute, undo with the shortcut and the toolbar button, the undo of own creations and when it is refused, that deletion is not undone, the pending inputs of an incomplete entity, large values, the history (SCR-072), the conflicts of the viewpoint during co-editing and the lost connection; its `covers` names US-160, US-162 and SCR-072; the system settings page describes the two windows; the change history page describes the grouped entries of diagram sessions; the API reference of `saveDiagramView` names the operation log; SCREENS.md (SCR-021 without "Save" and with "Undo", SCR-026 with the grouped entries of diagram sessions, SCR-051 with them in its tab "History", SCR-038 with the windows, new SCR-072 "Diagram history" with UC-24 and US-162, `implemented`, with its generated images).

  Verification: `check_manual.py` (US-160 and US-162 covered in en and de), `check_screens.py`, `validate_links.py`, markdownlint.

- [x] 4.2 REQ-199 (Implementation, Notes, verified for diagrams), REQ-202 (latency with persistence), REQ-203; US-162 `done`, US-160 `done` (from `ready`); UC-24 Realizing Components; ADR-047 "Validation Result" with the values of 2.9 and the frame limit and batch size of D1, D2; traceability regenerated.

  Verification: `generate_traceability.py --check`, links valid.
