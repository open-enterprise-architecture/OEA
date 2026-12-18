# Tasks

## 1. Contract

- [x] 1.1 Add `CollaborationDragMessage` to the client messages and `CollaborationDragRelay` to the server messages of `getDiagramCollaboration` in `api/openapi.yaml` (both `oneOf` lists and discriminator mappings).
  - Schema: shapes 0 to 100, each with `id` (UUID), `x` and `y` (±100000, `multipleOf` 0.01), `width` and `height` (1 to 10000, `multipleOf` 0.01); the relay adds `participantId`.
  - The description states the send interval of 50 ms and the repetition every 1000 ms, the 30 per second relay limit, the end message relayed only after a relayed drag, the order of the checks and the edit-access rule, that IDs are not checked against the diagram, and that nothing is stored (D1, D2). The description of `CollaborationClientMessage` names `drag` among the messages whose invalid form is ignored and counted.
  - Verification: Redocly lint, `check_openapi_conventions.py` with its test, `check_openapi_authorization.py` with its test.

## 2. Backend

- [x] 2.1 Parse and validate `drag` in `CollaborationMessages` (D1).
  - Verification, unit tests with both sides of each boundary (parameterized):
    - 100 shapes accepted, 101 invalid; an empty list accepted as the end; a missing or non-array `shapes` invalid.
    - x and y −100000 and 100000 accepted, −100000.01 and 100000.01 invalid; 12.34 accepted, 12.345 invalid.
    - width and height 1 and 10000 accepted, 0.99 and 10000.01 invalid; 12.34 accepted, 12.345 invalid.
    - a non-UUID ID and a missing field invalid.
    - the 10th invalid message closes the connection with 1008, the 9th does not.
- [x] 2.2 Relay `drag` in `CollaborationHandler` to the others, not to the sender, through `PresenceRegistry.relay`. Add a counter of 30 non-empty drags per second to `CollaborationConnection` beside the pointer counter, and the flag of a relayed drag that has not ended (D2).
  - Verification:
    - The sender gets no relay; the relay carries the sender's `participantId` and the validated geometry.
    - 30 non-empty drags in one window relayed, the 31st dropped and not counted as invalid; in the next window relayed again (injected clock).
    - After a relayed drag, the end message is relayed even when it is the 32nd message of the window; a second end message, and an end message without a relayed drag before it, are dropped and not counted as invalid.
    - An ID that names no shape of the diagram is relayed.
    - The relay makes no database access, asserted with a statement counter.
- [x] 2.3 Ignore a valid `drag` of a participant with `canEdit` false (reader, local system admin account) without counting it as invalid; an invalid one counts (D1).
  - Verification: 10 valid drags of a reader reach nobody and do not close the connection; 10 invalid ones close it. After the sweep sets `canEdit` to false, the next non-empty drag is ignored and the end message of the drag relayed before is still relayed.
- [x] 2.4 Assert that nothing is stored (AC6).
  - Verification: after 200 drag messages and one drop, `diagram_operations` holds only the rows of the drop (one per changed attribute), `diagram_versions` one version, and the audit trail no drag; the `operation_seq` of the diagram grew by the operations of the drop only.
- [x] 2.5 Cucumber scenarios for US-163 AC1, AC2 (relay of move and resize to the others), AC6 and AC7, tagged `@US-163`, on an instance with the small Hikari pool.

## 3. Frontend

- [x] 3.1 Session client: `drags` in the state (per participant: shapes and time of the last message), cleared on `welcome` and per participant on `left`. `dragMoved(shapes)` rounds to two decimals, sends at most one message per 50 ms with the latest geometry, and repeats the last geometry every 1000 ms while nothing changes; `dragEnded()` sends the end and stops the repetition. Unknown message types stay ignored (D1, D3).
  - Verification, unit spec with fake timers:
    - Changes at 0, 30 and 50 ms send messages at 0 and 50 ms, the one at 50 ms with the geometry of 50 ms; a change at 49 ms waits for 50 ms.
    - Without a change, the last geometry is sent again at 1000 ms and 2000 ms after the last message, not at 999 ms; `dragEnded` stops it.
    - A relayed `drag` fills `drags`, an end message, `left` and `welcome` clear it; a message of an unknown type changes nothing.
- [x] 3.2 Canvas sending (D1): on `node-drag` and the `resize` events of `NodeResizer` and `NodeResizeControl`, send the absolute geometry of the dragged shape as `dragStop` and `resized` compute it (the container position added for a nested shape), a container without its nested shapes. At the drop, send the last geometry, then the operations of the drop, then the end; send the end at once when the drop yields no operation, the operations are refused or not sent, or "New parent?" opens; on Escape, on the blur of the window and on `access` with `canEdit` false.
  - Verification, canvas spec:
    - A move of a nested shape sends its absolute position; a container sends only itself; a resize from the left edge sends the new x and width.
    - At the drop the order of the sent messages is drag, `op` or `ops`, end.
    - A drop at the start position sends the end and no operation; Escape sends the end and no operation; a refused drop sends the end.
- [x] 3.3 Canvas display of remote drags (D3).
  - The remote geometry changes only the node given to Vue Flow (absolute geometry minus the container position for a nested shape), with an outline in the person's colour and a linear transition of 60 ms that is off with `prefers-reduced-motion: reduce`. IDs the canvas does not show are ignored.
  - The drag ends at the end message, at `left` and 2000 ms after the last drag message of the person.
  - Verification, canvas spec with fake timers:
    - The shape is drawn at the remote geometry, a nested shape relative to its container; the nested shapes of a remotely dragged container keep their relative position; `shapes`, `saved`, the candidate and the sent operations are unchanged.
    - It is kept at 1999 ms and back at the confirmed geometry at 2000 ms after the last message.
    - The end message and `left` each end it; an `applied` of the drop followed by the end shows the dropped geometry without the old one in between.
    - The transition class is set without reduced motion and absent with it.
- [x] 3.4 Own drag keeps its shape (D4): from the drag or resize start to its stop, the shape and its nested shapes ignore remote drag geometry, and `applied` geometry updates only `saved`.
  - Verification: during an own drag, a remote drag and an `applied` `shape.set` of the same shape do not change the node but change `saved`; the drop sends the own geometry. A remote `shape.remove` during the drag ends it without an operation, removes the shape and shows "<person> removed this element.".
- [x] 3.5 Structural changes of others without reload (D5).
  - Merge `line.add`, `entity.parent` and `entity.delete` (its `deleted` list, nested shapes freed) directly, beside the kinds of US-162.
  - For `shape.add` and `edge.add` of an unknown element and for `entity.create` and `connection.create`, schedule a background read of `getDiagramView` 250 ms after the first such `applied`, one read at a time; buffer the `applied` messages from then on; take from the result the new shapes, edges and lines and the display data of the shown ones without an own unconfirmed change; apply the buffered `applied` with a `serverSeq` greater than the result's `operationSeq` to the new elements. Do not call `viewRead`; do not replace the `view`.
  - Replace the deferred reload of US-162 (`reloadWanted`, `requestReload`) by the background read, also for the own new connection IDs of assignments and n-connections; a failed read reads the view over the page. Keep the reload after `resync`, a missing `serverSeq` and a lost connection.
  - Verification, canvas and page specs:
    - Remote `shape.add` at 0 and 249 ms cause one read, one at 250 ms a second read after the first ends.
    - Selection, the open panel with a typed input, pending inputs, the viewport and an own unconfirmed move stay; the page's `load` is not called.
    - A buffered `shape.set` with a `serverSeq` greater than the result's `operationSeq` is applied to the new shape, one not greater is not applied again; a buffered `shape.remove` of a new shape leaves it out.
    - The session's `operationSeq` is unchanged by the read, and the next `applied` is merged without `resync`.
    - `line.add`, `entity.parent` and `entity.delete` are merged without a read; `entity.delete` hides the shapes and edges of every entity of its `deleted` list.
    - A failed read emits `reload`.
- [x] 3.6 "Delete from repository" through the session (D5): in a live session, `DeleteFromRepositoryDialog` sends `entity.delete` with the version of the preview; `ack` removes the shapes and edges as `repositoryDeleted` does; `reject` `entity-version-conflict` shows the "changed meanwhile" state with the offer to read the preview again; `forbidden` shows the reason. Without a live session it keeps calling `deleteEntity`.
  - Verification, spec: with a live session the dialog sends one `op` of kind `entity.delete` and makes no `DELETE /entities/{id}` request; a version conflict deletes nothing and offers the new preview; without a session the REST call is made as before. The existing `DeleteFromRepository.spec.ts` stays green.
- [x] 3.7 SCR-021 stories: `RemoteDrag` (a shape outlined and moving under a remote drag) and `RemoteShapeAdded` (a new shape appears while the details panel stays open with an input). The play functions run in CI.
- [x] 3.8 i18n en and de for the notice of D4 and any new labels.

## 4. Latency, documentation and status

- [x] 4.1 Extend `CollaborationEditingLatencyIT` with 20 drag messages per second per participant for the 10 s of the run (D6).
  - Verification: 76,000 drag deliveries (20 × 200 × 19), none lost; p95 of drag messages and of pointers at most 150 ms, of changes at most 500 ms; no operation lost or rejected. Record the values in ADR-047 "Validation Result".
- [x] 4.2 Manual (`manual/usage/diagrams.md` and `manual/de/usage/diagrams.md`): describe that the moves and resizes of others show while they drag, that an own drag keeps its shape, and that additions, removals and deletions of others appear without a reload. `check_manual.py` passes.
- [x] 4.3 Set US-163 to `done`, add the change to REQ-199 and REQ-202 notes where they list verification, and regenerate the traceability matrix.
