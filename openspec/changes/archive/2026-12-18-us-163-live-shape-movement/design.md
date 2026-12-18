# Design

## Context

US-161 relays pointers and selections. They are neither stored nor audited, and at most 30 pointer messages per second are relayed per connection (`CollaborationConnection.pointerAllowed`, fixed one-second windows by the injected clock). US-162 turns every gesture into an operation that the server checks, orders, logs and sends as `applied`. The canvas of SCR-021 keeps absolute geometry in pt in its model and gives Vue Flow the position of a nested shape relative to its container (`parentNode`). It sends the geometry of a moved shape at `node-drag-stop` and of a resized one at the `resize-end` of `NodeResizer` or `NodeResizeControl`. It merges a remote `shape.set`, `shape.remove`, `edge.set`, `edge.remove`, `line.remove` and `entity.set` directly. For every other kind (`shape.add`, `edge.add`, `line.add`, `entity.create`, `connection.create`, `entity.parent`, `entity.delete`) it asks the page to read the view again (`emit('reload')`), deferred while own changes or pending inputs are open. "Delete from repository" on the canvas calls `deleteEntity` over REST, so the others do not see it until they read the view again, although the main spec `diagram/diagram-canvas` asks for an operation of the session. The owner decided on 2026-12-18 that a smooth display of the changes of others matters (US-163).

## Goals / Non-Goals

**Goals:**

- Others see a shape move and resize during the drag (US-163 AC1, AC2).
- A cancelled or lost drag returns the shape to its confirmed geometry (AC3).
- An own drag is not disturbed by remote geometry (AC4).
- Remote structural changes appear without reading the view again over the page (AC5).
- Positions in between are not stored (AC6), readers cannot send them (AC7), and reduced motion is respected (AC8).

**Non-Goals:**

- Live dragging of edge bend points, labels and hierarchy lines (they still show at the drop).
- Live display of what a drop or resize does to other shapes: the restacking of lanes (`resizeAlong`, `resizeAcross`), the growth of containers (`growContainers`, `fitAround`) and the new container of a dropped shape show with the operations of the drop.
- Live typing of names and texts (US-162 sends a text after a 400 ms pause; the text CRDT is change 8).
- The offline queue (change 4).

## Decisions

### D1: Message `drag`

- **Client message:** `{"type":"drag","shapes":[{"id":uuid,"x":n,"y":n,"width":n,"height":n}]}`, with the absolute canvas geometry in pt of each shape the gesture moves or resizes, rounded to two decimals and clamped to the limits as `dragStop` and `resized` do.
  - A move takes the absolute position of the Vue Flow node (`computedPosition`), as `dragStop` does.
  - A resize takes the parameters of the `resize` event of `NodeResizer` or `NodeResizeControl`, whose `x` and `y` are relative to the container, and adds the container position as `resized` does.
- **One shape per gesture:** the canvas drags and resizes one shape at a time (its selection holds one shape; `dragStop` handles the dragged node). A gesture moving a container sends the container only; its nested shapes follow it at the receiver as they do locally, because Vue Flow places them relative to their container. A resize of a lane sends that lane only (see Non-Goals). The list allows up to 100 shapes, the selection limit, for later gestures with several shapes.
- **Sending:** at most one message every 50 ms while the geometry changes. While the gesture stands still, the last geometry is sent again every 1000 ms, so a receiver keeps a drag that lasts longer than its timeout (D3).
- **End:** `{"type":"drag","shapes":[]}` ends the drag at the receivers.
  - At the drop the client sends the last geometry, then the message with the operations of the drop, then the end. The server handles the messages of one connection one after the other, and it hands the `applied` messages of an operation to all send queues before it returns (`DiagramOperations.submit` runs the hand-over under the sequencer). So every receiver gets the `applied` before the end, and the shape never shows its old geometry in between.
  - If the drop yields no operation, the operations are refused or cannot be sent, or a dialog opens first ("New parent?"), the end is sent at once.
  - A cancel (Escape, a lost focus of the window) and the loss of edit access (`access` with `canEdit` false) send the end at once.
- **Limits:** 1 to 100 shapes, or none for the end. Coordinates within ±100000 with at most two decimals, width and height from 1 to 10000 with at most two decimals, the limits of `shape.set`. Each `id` is a UUID. A frame of 100 shapes stays far below the 262,144 bytes of a frame.
- **Order of the checks:** a malformed message or one beyond a limit is ignored and counts as an invalid message of US-161 (the 10th closes the connection with 1008), whoever sends it. A valid `drag` of a participant without edit access (`canEdit` false: a reader, the local system admin account) is then ignored and not counted, because a person whose access just ended may still have one in flight. Then the rate limit of D2 applies.
- Alternatives:
  - Sending every drag frame as an operation was rejected. It would fill the operation log, the versions per author and the audit with positions nobody needs (AC6), and the per-diagram sequencer would order hundreds of operations per second.
  - Deriving the move from the pointer was rejected. A resize, a container with children and a snapped position cannot be derived from the pointer.

### D2: Relay and limits on the server

- **Relay:** the server relays an accepted `drag` as `{"type":"drag","participantId":uuid,"shapes":[...]}` to every other participant of the diagram, never to the sender, through `PresenceRegistry.relay` and the bounded send of US-161 (slow consumers as there). The relay is built from the validated values, as for pointers. It is not stored, not logged, not versioned and not audited.
- **Rate limit:** at most 30 non-empty `drag` messages per second per connection are relayed, in fixed one-second windows by the injected clock, in a counter of their own beside the pointer counter; the excess is dropped without counting as invalid.
- **End message:** the connection remembers whether it has a relayed drag that has not ended. An end message of such a connection is always relayed, outside the counter and also after the loss of edit access, and clears the flag; any other end message is dropped without counting as invalid. So a receiver never keeps a dropped shape, and end messages cannot flood the others.
- **Leaving:** the server sends nothing new when a participant leaves. The others already receive `left` and end its drag (D3). After the loss of edit access, further drags are ignored (D1) and the others end the drag at their timeout, unless the client's end message arrives first.
- **No shape check:** the server does not check that each `id` names a shape of the diagram, as for selections of US-161. A receiver ignores an ID it does not show (D3). The sequencer of US-162 holds only one lock per diagram and no shape state, and a set of shape IDs in memory would have to follow `saveDiagramView`, a viewpoint change, a restore and the deletion of the diagram. Geometry is not filtered per participant, and the sender learns nothing from the relay, so the check would protect nothing. The relay reads nothing from the database.

### D3: Display at the receiver

- **State:** the session keeps the relayed drags per participant (`drags[participantId]`, the shapes with their geometry and the time of the last message) beside `pointers` and `selections`. It clears them on `welcome`, and clears those of a participant on `left`.
- **Drawing:** the canvas draws a shape under a remote drag at the remote geometry with an outline in the colour of the dragging person. The remote geometry changes only the node given to Vue Flow; it never enters the shown state (`shapes`), the confirmed state (`saved`) or the candidate of the own operations. A shape the canvas does not show is ignored.
  - A remote geometry is absolute; for a nested shape the canvas subtracts the position of its container as it does for its own shapes.
  - A container under a remote drag moves its nested shapes with it, because their position relative to the container does not change.
  - If two participants drag the same shape, the last message received wins.
- **Animation:** between two received geometries the node moves with a CSS transition of 60 ms, linear, on its transform, width and height. With `prefers-reduced-motion: reduce` there is no transition (AC8).
- **End:** a remote drag ends at its end message, at `left` of the participant, or when no `drag` of that participant arrived for 2000 ms (AC3). The shape then shows its confirmed geometry, which already holds the drop (D1). A drag with a last message 1999 ms ago is kept, one at 2000 ms ends.
- **`applied` during a remote drag:** a geometry applied for the shape updates the shown and confirmed state as in US-162; the drawing keeps the remote geometry until the drag ends.
- **Selection and editing:** a shape under a remote drag can be selected and its details edited. An own drag of it follows D4.

### D4: Own drag keeps its shape

- From `node-drag-start` or the start of a resize to its stop, the dragged shape and its nested shapes ignore remote drag geometry, and `applied` geometry (`x`, `y`, `width`, `height`, `parentShapeId`) changes only their confirmed state (`saved`), not their shown state. Without this, the new `nodes` of the canvas would move the Vue Flow node under the pointer.
- At the drop, the own geometry is compared with the confirmed state and sent as in US-162. The last operation in server order wins, so the own drop wins over a remote drop that came earlier.
- If the shape is removed remotely during the own drag (`shape.remove`, or `entity.delete` of its entity), the drag ends without an operation, the shape disappears and the canvas says *"<person> removed this element."* with the display name of the author of the `applied`.

### D5: Remote structural changes without reload

- **Merged directly:** `applied` for `line.add` (it carries `target`, `parentShapeId` and `childShapeId`), `entity.parent` (the parent of the shapes of the entity, in the shown and confirmed state) and `entity.delete` (its `deleted` list hides the shapes and edges of the deleted entities and connections and frees their nested shapes, as `repositoryDeleted` does for the own deletion). `shape.set`, `shape.remove`, `edge.set`, `edge.remove`, `line.remove` and `entity.set` stay as in US-162.
- **Merged through a background read:** `applied` for `shape.add` and `edge.add` of an element the canvas does not show, and for `entity.create` and `connection.create`, needs display data that the operation does not carry: name, metatype, notation attributes, missing mandatory values, conflicts, assignments of lanes, collections of data objects and n-connections.
  - **Coalescing:** the first such `applied` schedules one read of `getDiagramView` 250 ms later; those that arrive before the read starts join it. One that arrives after the read started schedules the next read 250 ms later, which starts after the running one ends. So `applied` at 0 and 249 ms cause one read, and one at 250 ms or later a second.
  - **Buffer:** from the `applied` that scheduled the read until the read is merged, the canvas keeps the `applied` messages it receives.
  - **Merge:** from the result (with `operationSeq` R) the canvas takes the shapes, edges and lines it does not show, and the display data above for the ones it shows where it has no own unconfirmed change of them. Geometry, parent and points of the elements it shows stay as they are, because their `applied` already reached it. To the new elements it then applies the buffered `applied` with a `serverSeq` greater than R, so a later change or removal is not lost. An `applied` with a `serverSeq` not greater than R is already in the result.
  - **Session position:** the background read does not call `viewRead`; the session keeps its `operationSeq`, so no `applied` is skipped or causes a `resync`. A `shape.add` or `edge.add` of an element the result already brought needs no read.
  - **Failure:** a read that fails makes the page read the view again, as `resync` does.
- **What stays:** the own unconfirmed changes, the pending inputs of incomplete entities, the selection, the open details panel with its inputs, the viewport (pan and zoom) and an own drag. The `view` given to the canvas is not replaced. The own reload after new connection IDs of assignments or n-connections (`accepted`) uses the background read too, so the deferred reload of US-162 (`reloadWanted`, `requestReload`) is removed.
- **Delete from repository:** while the canvas is in a live session, "Delete from repository" sends `entity.delete` with the version of the preview through the session, as the main spec `diagram/diagram-canvas` asks, instead of calling `deleteEntity`. A `reject` `entity-version-conflict` shows "changed meanwhile" with the offer to read the preview again, as the 409 did. Without a live session (a story, a lost connection) the dialog keeps calling `deleteEntity`.
- **Full reads that stay:** `resync` (a viewpoint change), a missing `serverSeq`, a `welcome` whose `operationSeq` differs from the last full read, and the reload after a lost connection (US-162 AC10) still read the view over the page.
- Alternative: carrying the display data in `applied` was rejected. It would need per-reader filtering of the names and properties of new elements in the relay, and the read of the view already applies these rules.

### D6: Latency

`CollaborationEditingLatencyIT` adds drag messages to its load: 20 participants on 150 shapes, each sending one `shape.set` per second, 20 pointers per second and 20 drag messages per second for 10 s. 20 drag messages per second stay below the relay limit of 30, so every drag message reaches the 19 others and the test expects 20 × 200 × 19 = 76,000 drag deliveries. Their p95 from send to receipt is at most 150 ms, the pointer target of REQ-202. The pointer and change targets of US-162 still hold under the added load.

## Assumptions

- The WebSocket container delivers the messages of one connection one after the other (JSR 356), and Spring calls `handleTextMessage` of one session sequentially. D1 relies on it for the order of the drop and the end.
- Vue Flow emits `node-drag-start` and `node-drag` during a drag, and `NodeResizer` and `NodeResizeControl` emit `resize-start` and `resize` during a resize, in addition to the stop events the canvas uses today.

## Risks / Trade-offs

- **More messages:** 20 dragging participants at 20 messages per second add 400 messages per second per diagram, 7,600 deliveries. Mitigation: 50 ms send interval, a 30 per second relay limit, no database access in the relay (D2), measured in D6.
- **Relayed IDs that name no shape:** an editor can send IDs of no shape of the diagram. They are relayed within the rate limit and ignored by the receivers (D2).
- **Background reads:** a workshop that adds many shapes causes reads of the view. Mitigation: coalesced to one read per 250 ms; the read is the existing endpoint in one consistent state.
- **A drag geometry that never ends at a receiver** if the end message is lost. Mitigation: the 2000 ms timeout with the repetition every 1000 ms, and the end on `left` (D3).
- **What a drop does to other shapes jumps:** lanes that restack and containers that grow change at the drop (Non-Goals).

## Migration Plan

No data migration. The session client of US-162 ignores a server message of an unknown type (`receive` ends in `default: break`), so a page loaded before the deployment keeps working with the new server until it is reloaded. The server counts a client message of an unknown type as invalid, so `drag` needs the server of this change; client and server are deployed together.

## Open Questions

None.

## Implementation Notes

Decisions and deviations found while implementing (fullstack-engineer, 2026-12-18):

- **Task 3.6 stays in this change** (decision of the orchestrating session). "Delete from repository" goes through the session as `entity.delete` while a session is live and falls back to `DELETE /entities/{id}` without one. It closes a gap of US-162 in the main spec `diagram-canvas`. `DeleteFromRepositoryDialog` takes a `submit` prop for this; `repositoryDeleted(ids, author?)` of the canvas serves the own acknowledgement and the `applied` of others, the latter with the notice `<person> removed this element.` for an own drag in progress.
- **Audit of a drop:** the drop writes one `diagram.operation-applied` audit event as before; the test asserts exactly one more event than before the drag and none that names a drag (AC6), instead of "no audit event at all".
- **End after "New parent?":** the end message goes out when the dialog opens, as the design says; the position of the drop is still sent as `shape.set` afterwards, so the order there is drag, end, op. Others see the shape return to its old place until the operation arrives, which is short.
- **A press without movement sends no end:** the canvas sends the end only when it sent geometry before; a click on a shape without a drag stays silent. The server drops an end without a relayed drag anyway.
- **Flush race fixed:** `flush` waits for `nextTick` before it builds the candidate. A second flush that started in that gap (the drop starts one through the changed shapes and one through `finishGesture`) sent the same operation twice. `flush` now checks `inflight` again after the wait and asks for a repeat. After a refused message the repeat is dropped, because the changes revert.
- **Existing specs adapted:** `DiagramAssignments.spec.ts`, `DiagramDataObjects.spec.ts` and `DiagramNConnections.spec.ts` expected `reload` after the first save of an assignment or n-connection (the deferred reload of US-162). They now let the fixture keep the connection and assert that the background read shows it as saved and that `reload` is not emitted. `DeleteFromRepository.spec.ts` runs its REST cases with a session that is not live and has new cases with a live one.
- **Latency test:** the injected clock of the IT advances by one second every second, because the relay limit of 30 drags per second counts per window of that clock; with a frozen clock only 30 pointers and 30 drags per participant arrive. `CollaborationClient.send` is `synchronized`, because the test runs three scheduled senders on one `java.net.http` WebSocket and "Send pending" lost messages. Values are in ADR-047.
- **Stories:** `RemoteDrag` sets the time of the remote drag one hour ahead so that it does not time out while the story is shown; `RemoteShapeAdded` adds the shape to the fixture and calls the `applied` handler itself, because the fixtures of the stories do not keep what the session writes.
- **Vue Flow store:** the specs mount one canvas at a time; two canvases of one page share the store of Vue Flow.
