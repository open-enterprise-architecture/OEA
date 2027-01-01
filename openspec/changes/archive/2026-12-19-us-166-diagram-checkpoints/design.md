# Design

## Context

This is change 6 of S22, from US-166. It builds on the following:

- the operation log, the versions per author and the history of US-162 (`diagram_operations` with one row per attribute written, old and new value, `server_seq` without gaps per diagram; `diagram_versions` with `first_seq` and `last_seq`);
- the notes and the comment threads of US-165, whose detachment is derived from whether the anchor is shown;
- the offline merge of US-164.

The business object [Diagram](../../../../business-objects/diagram.md) defines `DiagramCheckpoint` with `operationSeq`. The operation log is never pruned.

The owner decided the following on 2026-12-18:

- Every state of the history can be compared and restored: a named checkpoint or the end of an automatic version. Checkpoints are highlighted.
- A restore resets the diagram and the entity and connection changes made through this diagram since that state, as a whiteboard restores its own board. Changes made elsewhere stay and are named.
- Entities and connections created through the diagram since that state are deleted softly, and those deleted through it are restored.
- A preview lists every change, the other diagrams concerned and what is skipped, before the restore.
- Checkpoints are only renamed, never deleted.
- The comparison is marked on the read-only canvas, with a list of the differences.

### Findings of the check against the code (2026-12-18)

The check of the cut against the code found the following gaps. This change closes them (D2, D7):

- **`saveDiagramView` logs incomplete rows** (`DiagramOperations.logSave`): `shape.remove` and `edge.remove` carry no old state and no cascade, `entity.set` and `entity.parent` carry no old value, and hierarchy lines are not logged at all.
- **Cascades are not rows of their own targets:** a `shape.remove` of the session path stores the nested shapes, edges, hierarchy lines and note links it takes along only in the `cascade` of its own row. A query per target does not see them.
- **Re-adding a removed element is refused:** `shape.add`, `edge.add`, `line.add` and `note.add` reject an ID that an operation removed, unless the operation is an undo.
- **The repository deletion row lacks its deletion time:** `entity.delete` stores the name, the version and the deleted IDs, but not the time of the soft deletion, so a later deletion elsewhere cannot be told apart.
- **Undo crosses a restore:** the undo check refuses only changes of other persons since, so the restoring person could undo the restore operations, or an own operation from before the restore.
- **No restore marker:** `diagram_operations` has `undo_of` but nothing that marks the operations of a restore, and `diagram_versions.close_reason` knows only `idle`, `max` and `left`.

## Goals / Non-Goals

**Goals:**

- Name and rename checkpoints.
- Reconstruct the state at any position of the operation log from which it is complete.
- Compare a state with the current state.
- A restore with a preview, applied through the operation path, live and audited.

**Non-Goals:**

- Comparing two past states with each other. The API takes one state only; the current state is the other side, which leaves room to add a second state later.
- Restoring changes made outside the diagram.
- Deleting checkpoints.
- Branching.
- Checkpoints of other views (changes 7 and 8).

## Decisions

### D1: Checkpoints

The table `diagram_checkpoints` has the following columns:

| Column | Type and constraints |
|---|---|
| `id` | UUID, primary key |
| `diagram_id` | UUID, `REFERENCES diagrams ON DELETE CASCADE` |
| `name` | TEXT, trimmed, `CHECK (char_length(name) BETWEEN 1 AND 200)`; `UNIQUE (diagram_id, lower(name))` |
| `operation_seq` | BIGINT, ≥ 0 |
| `version` | INTEGER, ≥ 1, raised by every rename (ADR-052) |
| `created_by`, `created_at` | person, time |
| `renamed_by`, `renamed_at` | nullable |

An index `(diagram_id, operation_seq DESC, id)` serves the list. A soft-deleted diagram keeps its checkpoints; every checkpoint operation on it answers 404.

The operations are:

- `listDiagramCheckpoints` (`GET /diagrams/{id}/checkpoints`): `entity:read`, all checkpoints (at most 1000), newest position first, as `DiagramCheckpointList` with `items`. No paging: the list is bounded by the limit.
- `createDiagramCheckpoint` (`POST /diagrams/{id}/checkpoints`): `entity:write` and a person (the local system admin account and service accounts get 403, as for operations). The row takes `operation_seq` = `diagrams.operation_seq`, read under the sequencer of the diagram, so the checkpoint is the state after the last applied operation. It answers 201 with `ETag`. The POST creates an independent resource and needs no `If-Match` of the diagram (ADR-052); requiring it would race with every operation of the session.
- `renameDiagramCheckpoint` (`PATCH /diagrams/{id}/checkpoints/{checkpointId}`): `entity:write` and a person, `If-Match` with the version of the checkpoint (428 without, 412 `stale-version` when stale). It answers 200 with `ETag`. Renaming to the same name answers 200 without a new version and without audit.

The errors are:

- 400 `validation-failed` for a name of 0 or more than 200 characters after trimming, or of white space only;
- 409 `urn:oea:problem:name-taken` for a name taken in the diagram regardless of case;
- 422 `urn:oea:problem:limit-reached` for the 1001st checkpoint;
- 404 for an unknown checkpoint, one of another diagram, or a deleted or unknown diagram.

The audit events are `diagram.checkpoint-created` (checkpoint, name, position) and `diagram.checkpoint-renamed` (checkpoint, old and new name). The history places the checkpoints between the versions by position: a checkpoint stands above the versions whose `lastSeq` is at or below its `operationSeq`. The client loads the whole checkpoint list and places the checkpoints within the pages of versions it has loaded.

### D2: Reconstructing a state

A state is a position `seq` of the operation log. A checkpoint resolves to its `operation_seq`, and a version to its `diagram_versions.last_seq`. A version that is still open resolves to its `last_seq` at the time of the request; the preview and the restore are protected against a later operation by D5. The API takes `checkpointId` or `versionId`, exactly one of them, never a raw number, so a position cannot be guessed across diagrams (400 for none or both).

**Completeness:** the migration adds `diagrams.reconstructable_from_seq` (BIGINT, ≥ 0), set to the current `operation_seq` of each diagram, because rows logged before this change can lack old values. A state at a position below it answers 422 `urn:oea:problem:state-not-reconstructable`, and the history offers neither "Compare" nor "Restore…" for it. Diagrams created after the migration start at 0. All rows written from this change on are complete (D7).

**Algorithm:** the state at `seq` is the current state with the old value of the earliest operation after `seq` set on each `(target, attribute)`. The service reads the rows with `server_seq > seq` in one ordered range scan of the unique index `diagram_operations_seq (diagram_id, server_seq, …)`, as a stream, and keeps the earliest row per `(target_type, target_id, attribute)` in memory. The cascade of a `shape.remove` counts as rows of its targets at the same `server_seq`: each nested shape, edge, hierarchy line and note link in it is the removal of that target. No new index is needed; the cost grows with the rows after `seq`, not with the size of the log.

The overlay works as follows:

- **Layout targets** (shape, edge, hierarchy line, note, note link): the earliest row without attribute decides presence. An `*.add` means the target did not exist at `seq`, so it is absent; an `*.remove` (or a cascade entry) gives its full state back. The earliest row per attribute then sets that attribute to its old value. A re-added shape takes its place in the drawing order after the shape logged as `after` in its last `shape.set`, otherwise at the end.
- **Shapes and edges of deleted entities:** they are stored and hidden. The reconstruction shows them when their entity was active at `seq`, which the log of this diagram knows only for its own deletions. A deletion elsewhere after `seq` is derived from the deletion time of the entity: later than the operation at `seq` (or than the creation of the diagram for position 0).
- **Entity and connection attributes changed through the diagram:** they have the same overlay, for `name`, `description`, `value:<property>` and `parent`. Only attributes with an operation in this diagram after `seq` are in it; all other values are current.
- **Entities and connections created or deleted through the diagram:** an `entity.create` or `connection.create` after `seq` means the entity did not exist; an `entity.delete` after `seq` means it was active.

The reconstruction is a read-only service that returns the same structure as `DiagramView`, filtered per reader as `getDiagramView`.

### D3: Comparison

`compareDiagramState` (`GET /diagrams/{id}/comparison?checkpointId=…|versionId=…`, `entity:read`) returns the differences between the reconstructed state and the current view:

- `shapes`, `edges`, `hierarchyLines` and `notes`, each with `change` (`added`, `removed`, `moved`, `resized`, `changed`) and the old and new geometry or values;
- `entities` and `connections` shown in either state, with the changed attributes, old and new.

The current values come from the repository, so a rename made in the catalog appears here as well. Each difference carries `throughDiagram`: true when an operation of this diagram after the position caused it, false otherwise.

Property values pass through the filter per reader of US-162: a value that may not be read becomes `{"restricted":true}`, one that every role of the reader hides is left out, and a value read only through an override role is audited as `property-override-access`. The comparison is not audited otherwise.

**Limit:** a difference is one added or removed element, or one changed attribute of an element, entity or connection. At most 20,000 differences are returned; the 20,001st answers 422 `urn:oea:problem:comparison-too-large`. An unknown checkpoint or version, or one of another diagram, answers 404; a state below `reconstructable_from_seq` answers 422 `state-not-reconstructable`.

### D4: Planning a restore

A planner computes from the reconstruction (D2) the list of operations that turn the current state into the target state. It runs once for the preview and again inside the transaction of the restore, under the sequencer of the diagram.

**Layout:**

- `shape.add`, `shape.set` and `shape.remove`;
- the same for edges, hierarchy lines and notes;
- `note.link` and `note.unlink`.

Removals come before additions, and a shape is added before the edges, lines and note links that refer to it.

**Entities and connections:** for every attribute with an operation of this diagram after `seq`:

- If the current repository value equals the new value of the last diagram operation on it, it is set back with `entity.set` or `entity.parent` to its old value at `seq`.
- Otherwise, the attribute was changed elsewhere since. It is skipped with the reason `changed-elsewhere`.

**Entities and connections created through the diagram after `seq`** (`entity.create`, `connection.create`):

- They are deleted softly through `EntityDeletions.delete` with the version read under the lock and the details `reason: diagram-restore`, `diagramId`, which needs `entity:delete`.
- One that is used elsewhere is skipped with `used-elsewhere`, and only its shape or edge leaves. Used elsewhere follows the references of the undo of a creation (design D9 of `us-162-diagram-co-editing`), without the condition of another person: an entity version not written by an operation of this diagram after `seq`; an active connection or child that the restore does not delete itself; a shape or edge in another diagram; a reference value of an active entity; an active solution with changes on it.

**Entities and connections deleted through the diagram after `seq`** (`entity.delete`):

- They are restored through `EntityDeletions.undelete` with the version read under the lock, which restores the cascade of that deletion and needs `entity:restore`. An overload takes the details `reason: diagram-restore`, `diagramId` for `entity.restored`.
- One whose current deletion is not the logged one (its `deleted_at` differs from the `deletedAt` of the row, D7) was deleted elsewhere. It stays deleted with the reason `deleted-elsewhere`, and its shape stays hidden. One that is active again needs nothing.

**Skipping:** the planner checks before applying and skips with a reason, never failing on a skipped item:

| Reason | When |
|---|---|
| `changed-elsewhere` | the attribute was changed outside this diagram since |
| `deleted-elsewhere` | the entity was deleted outside this diagram since |
| `used-elsewhere` | a created entity is used outside the restore |
| `forbidden-delete` | `entity:delete`, or `visibility-scope:assign` for a scoping connection, is missing |
| `forbidden-restore` | `entity:restore`, or `visibility-scope:assign` for a scoping connection, is missing |
| `forbidden-property` | the person may not write the property |
| `read-only` | the entity is imported (design D5 of `us-108-sbb-governance-protection`) |
| `blocked` | the entity has open issues |
| `not-in-viewpoint` | the type of a shape or edge to re-add is not allowed by the current viewpoint |

A skipped item drops its dependent operations: a shape of an entity that stays deleted remains hidden, and the edges and note links of a shape that is not re-added are not re-added either.

**Failure:** the planner fails only on the size limit (D5), on a stale request (D5), or when the operation path refuses an operation that the checks above did not foresee. The latter rolls the whole restore back and answers 422 `urn:oea:problem:restore-failed` naming the target and the code of the refusal.

### D5: Preview and applying

**Preview:** `previewDiagramRestore` (`POST /diagrams/{id}/restore-preview` with `checkpointId` or `versionId`, `entity:write` and a person) changes nothing and returns:

- `diagramVersion`, the current version of the diagram, also as `ETag`;
- `previewDigest`, a SHA-256 over the planned operations and skipped items;
- `layout`, the counts per kind and the elements;
- `attributes`, the resets with old and new value, filtered per reader;
- `deletions` and `restorations`;
- `otherDiagrams`, the diagrams readable by the caller that show an entity or connection that is reset, deleted or restored, at most 100 with their total count;
- `skipped`, each item with its reason;
- `operationCount`, the number of operation log rows the restore would write.

The preview answers 422 `restore-too-large` above the limit, so the dialog can say so before the confirmation. It is a POST because its body selects a state and its answer is computed; it is not audited.

**Restore:** `restoreDiagramState` (`POST /diagrams/{id}/restore` with the same body plus `previewDigest`) behaves as follows:

- It changes a versioned resource, the diagram, so it requires `If-Match` with the `diagramVersion` of the preview (ADR-052): 428 without, 412 `stale-version` when another operation, a save or a change of the viewpoint came in between.
- It plans again under the sequencer and the row lock of the diagram. When the plan differs from the preview (for example, an entity changed in the catalog meanwhile), it answers 409 `urn:oea:problem:restore-preview-outdated` and changes nothing. The client handles 412 and 409 alike: it fetches a new preview and shows "The diagram changed – check the preview again."
- It applies the planned operations through `DiagramOperations` as one batch of the person, through a server-internal entry point that is not reachable from the session messages. That entry point lifts the batch limit of 500, lets an add re-use an ID that an operation removed (as an undo may), takes the deletion and restoration of entities as planned, and runs the restorations before the layout and the soft deletions after it.
- **Limit:** at most 5,000 operation log rows (owner decision 2026-12-19, measured in the Implementation Notes; the comparison keeps its 20,000 differences, `DiagramComparisons.MAX_DIFFERENCES`). The 5,001st answers 422 `urn:oea:problem:restore-too-large` and changes nothing.
- **Versions:** the open versions of the person in this diagram are closed with the reason `restore` first. The restore opens its own versions, one for the layout and one per entity or connection, and closes them with the reason `restore` at its end, so it stands as a new version of the person in the history and never merges with earlier or later edits. The earlier versions are kept.
- **Marker:** a row in the new table `diagram_restores` (id, diagram, person, time, `restored_seq`, checkpoint or version, `first_seq`, `last_seq`, operation count, skipped items as JSON) marks the restore. The history shows its versions as "Restore to <checkpoint name>" or "Restore to the version of <person>, <time>".
- **Audit:** every entity write is audited with its event (`entity.updated`, `entity.deleted`, `entity.restored`), the layout operations with `diagram.operation-applied`, and the restore as `diagram.state-restored` with the diagram, the checkpoint or version, the position, the number of operations and the skipped items with their reasons.
- **Threads:** the detachment of US-165 sets the last position of the threads whose shapes or edges the restore removes, as in the operation path, and the server sends their `thread` messages after the commit. A re-added shape or edge with its earlier ID attaches its threads again, because detachment is derived from whether the anchor is shown; the clients learn of it by reading the threads again (below).
- **Session:** after the commit, every participant receives `restored` with `serverSeq` (the last position of the restore), the person, and the checkpoint name or version. No `applied` messages are sent for the restore. A client sets its `operationSeq` to `serverSeq`, reads the view and the threads again, and clears its undo stack. It handles `restored` like `resync` otherwise: during an offline phase or a replay (US-164), the replay path brings the canvas up to date. An operation the client sent before is answered with `ack` or `reject` as usual; the server applied it before or after the restore in the order of the sequencer.
- **Offline participants (US-164):** the replay counts every row inside the range of a restore as a change of another person, also for the restoring person, so offline groups on restored elements become conflicts in "Changes not applied".
- A rolled-back restore sends nothing and logs nothing.

**Undo:** a restore is not undoable. The server refuses with `not-undoable` an undo of a restore operation and an undo of any operation at or below the `last_seq` of the latest restore of the diagram. The client clears its undo stack on `restored` and shows "This change cannot be undone." for an attempt. Restoring the state before the restore brings it back.

### D6: Frontend

**History panel (SCR-072):**

- Checkpoints are shown highlighted with a flag icon, the name, the person and the time, placed between the versions by position (D1). The versions of a restore carry "Restore to …".
- Each checkpoint and version from `reconstructable_from_seq` on offers "Compare". For `entity:write` it also offers "Restore…", and a checkpoint offers "Rename".
- The header offers "Name current state" for `entity:write`. It opens a dialog with a name input, the counter of 200 characters and the 409 message "This name is already used in this diagram."

**Comparison mode of the canvas (SCR-021):**

- The canvas is read-only, with the current state.
- Removed elements appear as faded dashed outlines at their old place, with "Removed".
- Added elements carry "Added", moved or resized ones carry their old outline dashed and "Moved" or "Resized", and changed ones carry "Renamed" or "Changed".
- Each mark has a text label and an icon, never colour alone, and is named for assistive technology (REQ-130).
- A side list groups the differences by kind, including entities and connections changed outside the diagram. Choosing one selects and centres the element.
- "Close comparison" ends the mode. A `restored` message or an applied operation ends the comparison with "The diagram changed – compare again."

**Restore dialog:**

- It shows the preview in sections: layout, attributes, deletions, restorations, other diagrams, skipped.
- "Restore" is the primary action. A 412 or 409 refreshes the preview with "The diagram changed – check the preview again." A 422 `restore-too-large` shows "This state differs in more than 5,000 changes and cannot be restored at once. Restore in steps over intermediate states of the history."
- After the restore, the canvas reads the view.

Stories: SCR-072 gets `Checkpoints` and `NameCheckpoint`, and SCR-021 gets `Comparison` and `RestorePreview`, with defensive play functions.

### D7: Completing the operation log

So that every row from this change on is complete:

- `logSave` stores the full old state of `shape.remove` and `edge.remove` with the cascade of a shape removal (nested shapes, edges, hierarchy lines, note links), the old values of `entity.set` (`name`, `description`, `value:<property>`) and `entity.parent`, and logs `line.add` and `line.remove` with the old line.
- `entity.delete` stores `deletedAt`, the time of the soft deletion, in its old value, on both paths.
- `diagram_versions.close_reason` gains `restore`.

## Assumptions

- A1: From this change on, every change of a layout element, entity or connection made through a diagram is in `diagram_operations` with its old value, including `entity.parent`, the cascades, and the creations and deletions (D7). Rows before it are outside the reconstructable range (D2).
- A2: `EntityDeletions.delete` and `EntityDeletions.undelete` join the transaction of the restore (both are `@Transactional` with the default propagation and take the hierarchy lock themselves).
- A3: The layout is changed only through `saveDiagramView` and the operations; a change of the viewpoint changes no shape, edge or line.

## Risks / Trade-offs

- **A large restore is one long transaction under the diagram's sequencer.** The limit of 5,000 rows bounds it (7.7 s measured). The other participants wait for its end, then read the view.
- **"Changed elsewhere" is decided per attribute by comparing values.** A change elsewhere back to the same value counts as unchanged, which is acceptable.
- **States before the migration cannot be compared or restored.** The operation log was introduced on 2026-12-17; the loss is a few days of history in a version that is not released.
- **The reconstruction reads every row after the position.** For an old checkpoint of a busy diagram this is many rows; the range scan and the streaming keep it linear (verified in task 2.3).

## Migration Plan

- Flyway migration:
  - `diagram_checkpoints` with its indexes and grants (`SELECT, INSERT, UPDATE` for `oea_app`);
  - `diagram_restores` (`SELECT, INSERT`);
  - `diagrams.reconstructable_from_seq`, set to `operation_seq`;
  - `restore` in the check of `diagram_versions.close_reason`.
- No data migration beyond `reconstructable_from_seq`.
- Rollback: drop the tables and the column, and restore the check.

## Open Questions

None.

## Implementation Notes

Deviations and decisions taken during the implementation (2026-12-18):

- **Paths:** `/diagrams/{id}/restore` already exists for the undelete of a diagram (`restoreDiagram`). The restore of a state is `POST /diagrams/{id}/restore-state` and its preview `POST /diagrams/{id}/restore-state/preview`.
- **Audit events:** the restoration of an entity is audited as `entity.undeleted` (not `entity.restored`, which is the restore of a version); the reason `diagram-restore` with the `diagramId` is on `entity.deleted` and `entity.undeleted`.
- **Imported entities:** every reset of an imported entity is skipped as `read-only`.
- **Drawing order:** a re-added shape goes before the first shape that has it as parent, otherwise to the end; the general drawing order is not reconstructed.
- **Changed elsewhere:** catalog-only changes are derived from the entity version history; an attribute counts as "through the diagram" when its current value equals the last value written through a diagram.
- **Deletion times:** compared with `!deletedAt.isBefore(timeOf(seq))`.
- **`DiagramViews.Mode.RESTORE`** skips the check that an `entity.set` entity is shown by a shape, since a restore resets entities without a shape in the diagram.
- **Service accounts:** a service account has a person ID, so `personId == null` did not refuse it; the checks for the creation and rename of a checkpoint and for the preview and the restore now require the principal kind `PERSON` (found by the test of its own). The system admin account and service accounts both get 403; each has its own test.
- **Efficiency of the restore (2026-12-19):** the restore path reads and writes in sets: the entities of the operations are locked, read and their values read in one statement each (`EntityStore.lockById`, `findAll`, `valuesOf`), the property access is read once, the entity update, its version header and history go as one statement per table (`EntityStore.updateAll`, `unnest`), the versions of the diagram are opened and joined in one statement (`DiagramVersionStore.openAll`, `joinAll`), the audit events go in multi-row statements (`AuditWriter.appendAll`), and the planner reads the imported and blocked entities once. The save and session paths use the same batch writer. Measured locally (one restore of N renames through the API, preview and restore, PostgreSQL in a container): 2,500 in 3.3 s, 5,000 in 7.7 s, 10,000 in 19.1 s and 20,000 in 52 s (before: 111 s for 20,000). The remainder is the hash chain of the audit (ADR-033): every event and every change is a link, the trigger updates the one row `audit.chain_head` per link, and the row versions of one transaction cannot be pruned, so the cost per link grows with the length of the transaction (the chunks of 500 events took 116 ms at the start and 470 ms at the end). The target of 15 s is reached up to about 8,000 operations. **Owner decision 2026-12-19:** one restore covers at most 5,000 changed attributes (`DiagramRestores.MAX_ROWS`, 7.7 s with a margin of 2 for a slower machine); a larger difference is restored in steps over intermediate states of the history, which the message and the manual say. The comparison keeps its own limit of 20,000 differences (`DiagramComparisons.MAX_DIFFERENCES`; reading is cheap, no audit chain), so the two do not share a constant.
- **Replay rule:** rows of a restore count as changes of others for the replay of offline operations (also for the restoring person); the skip logic for own add and remove (`ownLayoutRows`) is unchanged.
- **Frontend:** the comparison reuses the canvas with `interactive=false` and an overlay slot instead of a second canvas. The story play functions cannot run locally (no Chromium) and run in CI.
- **Tests:** every skip reason of the planner has a test that names the item in the preview and applies the rest of the restore (`forbidden-property`, `read-only`, `blocked`, `not-in-viewpoint` together with its dependent edge, `forbidden-delete`, `forbidden-restore`, `changed-elsewhere`, `deleted-elsewhere`, and `used-elsewhere` for each of the six references); a removed container comes back with its nested shape, edge, line and note link in the order of D4; the thread of a removed shape is detached with its last position and a `thread` message, and attached again when the shape comes back (no message is sent for the attachment, it follows from the shown shape); the completeness of `logSave` has a test per kind (container removal with its nested shape and note links, edge removal, old name and description, old parent, line add and remove, `deletedAt` of a connection deleted by a save and of an entity deleted through the session).
