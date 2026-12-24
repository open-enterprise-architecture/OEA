# diagram/collaboration-editing Specification

## Purpose

Co-editing of diagrams (UC-24, US-162, ADR-047): the operations participants send in the collaboration session, their checks and application in server order, the merge per attribute, the operation log and its audit, versions per author and the diagram history, filtering per participant, undo of own operations, the end of write access, continuous saving in the canvas and the latency with persistence.

## Requirements

### Requirement: Operations in the collaboration session

A person with `entity:write` SHALL change a diagram by sending operations in its session. The server SHALL check each against its current state with the rules of saving the layout, apply it in its own transaction, number it gap-free per diagram, answer the sender with `ack` or `reject`, and send every participant the applied operation in server order. A rejected operation SHALL change nothing.

Trace: US-162 AC1, REQ-199, ADR-047, design D1 to D4

#### Scenario: Live change

- **GIVEN** Kurt, Michael and Franz have "CRM migration – target state" open
- **WHEN** Michael moves "CRM System" to (300, 80)
- **THEN** the server applies the move with the next `serverSeq`, Kurt and Franz see "CRM System" at (300, 80) without reloading, and reading the view gives (300, 80)

#### Scenario: Rejected operation

- **WHEN** Michael adds a shape of a metatype the viewpoint does not allow
- **THEN** Michael gets `reject` `METATYPE_NOT_ALLOWED`, the others receive nothing, and the diagram, its operation log and the audit trail are unchanged

#### Scenario: Batch all or none

- **WHEN** Michael drops a new "Application Component" whose name has 256 characters, sent as `entity.create` and `shape.add` in one batch
- **THEN** the batch is rejected with the code of `entity.create` and index 0, and neither the entity nor the shape exists

#### Scenario: Reader

- **WHEN** Anna, holding `entity:read` but not `entity:write`, sends an operation
- **THEN** it is rejected with `forbidden`, and she keeps receiving the operations of the others

#### Scenario: Local system admin account

- **WHEN** the local system admin account, in the session of a diagram, sends an operation
- **THEN** it is rejected with `forbidden`, as `saveDiagramView` answers 403 without a person

#### Scenario: Order of the checks

- **WHEN** Anna, without `entity:delete`, sends `entity.delete` for a connection that no longer exists
- **THEN** it is rejected with `forbidden`, not with `deleted`

### Requirement: Limits of operations

An operation SHALL keep the limits of saving the layout: positions within ±100,000 pt, sizes 1 to 10,000 pt, two decimals, 50 bend points per edge, names of 255 and descriptions of 2000 characters, 2000 shapes per diagram. A batch SHALL hold at most 500 operations; a connection SHALL send at most 20 messages and 500 operations per second, else `rate-limited`.

Trace: US-162, REQ-203, design D1, D2

#### Scenario: Position boundary

- **WHEN** Kurt moves a shape to x 100,000 and then to x 100,000.01
- **THEN** the first move is applied, and the second is rejected with `invalid`

#### Scenario: Batch size

- **WHEN** Kurt sends a batch of 500 operations and then one of 501
- **THEN** the first is applied, and the second is rejected with `invalid` without applying any of its operations

#### Scenario: Rate

- **WHEN** Kurt sends 21 messages within one second, or two batches of 250 operations and then one more operation
- **THEN** the first 20 messages and the 500 operations are applied, the 21st message and the 501st operation are rejected with `rate-limited`, and an operation in the next second is applied

#### Scenario: Shape count

- **GIVEN** the diagram has 1999 shapes
- **WHEN** Kurt adds two shapes one after the other
- **THEN** the 2000th is applied and the 2001st is rejected with `limit`

### Requirement: Merge per attribute

Operations on different attributes of one target SHALL all take effect; on the same attribute, the one the server applied last SHALL win for every participant, the other staying in the operation log. A removed shape or edge SHALL reject later operations on it with `deleted`, naming who removed it to their author. Entity changes in the session SHALL NOT be checked against the entity version.

Trace: US-162 AC2 to AC4, REQ-199 AC1 to AC3, design D5

#### Scenario: Different attributes

- **WHEN** Franz renames "ERP" to "ERP Core" while Kurt moves it
- **THEN** both see "ERP Core" at Kurt's position

#### Scenario: Same attribute

- **WHEN** Franz renames "ERP" to "ERP Core" and Kurt to "ERP Suite", and the server applies Kurt's rename last
- **THEN** both see "ERP Suite", and the history names Franz's "ERP Core"

#### Scenario: Removed while moved

- **WHEN** Kurt removes "CRM System" and the server then receives Michael's move of it
- **THEN** the move is rejected with `deleted`, "CRM System" is gone for both, and Michael sees "CRM System was removed by Kurt"

#### Scenario: Removed container

- **WHEN** Kurt removes a container holding two nested shapes
- **THEN** the container, the nested shapes and their edges and hierarchy lines are removed for every participant

#### Scenario: Form outside the session

- **GIVEN** Anna opened the entity form of "ERP" at version 4, and Kurt renamed "ERP" in the diagram to version 5
- **WHEN** Anna saves the form with version 4
- **THEN** the response is 409 `entity-version-conflict` as before

### Requirement: Operation log and audit

Every accepted operation SHALL be stored in the operation log of the diagram with `serverSeq`, author, time, target, attribute and old and new value, and audited with its author: layout operations as `diagram.operation-applied` without coordinates or values, repository operations with the events of an entity write. Pointers, selections and presence SHALL NOT be logged or audited.

Trace: US-162 AC6, REQ-199, REQ-203, UC-24 data flow, design D4, D6

#### Scenario: Logged and audited

- **WHEN** Kurt moves "ERP" and renames "CRM System"
- **THEN** the operation log holds both with Kurt, old and new value, and the audit trail holds `diagram.operation-applied` for the move and `entity.updated` for the rename, both naming Kurt

#### Scenario: Saved through the API

- **WHEN** an agent saves the layout through `saveDiagramView` while Kurt has the diagram open
- **THEN** the changes are logged as operations of the agent's principal, `diagram.layout-saved` is audited once, and Kurt sees the changes without reloading

#### Scenario: Rejected operation not logged

- **WHEN** Kurt's move of a shape is rejected with `invalid`
- **THEN** the operation log and the audit trail hold nothing of it

### Requirement: Versions per author

Operations of one author on one object – the diagram layout, or an entity or connection changed through it – SHALL form one version, closed after the idle window, after the maximum window, or when the author's last connection to the diagram ends. The windows SHALL be system settings: idle 1 to 60 minutes (default 2), maximum 5 to 240 minutes (default 15), not below the idle window.

Trace: US-162 AC6, REQ-199 AC6, AC7, ADR-047 version granularity, design D7

#### Scenario: Idle window

- **WHEN** Kurt moves three shapes within one minute, pauses for 3 minutes and renames a shape, with the defaults
- **THEN** the history shows two versions by Kurt: the layout version with the three moves and the version of the renamed entity

#### Scenario: Idle boundary

- **WHEN** Kurt moves a shape, and moves another 1 minute 59 seconds later, and a third 2 minutes after the second
- **THEN** the first two moves form one version and the third starts a new one

#### Scenario: Maximum window

- **WHEN** Kurt moves a shape every minute for 16 minutes
- **THEN** the history shows a version of the first 15 minutes and a new version after it

#### Scenario: One author per version

- **WHEN** Kurt and Michael move shapes of the same diagram in the same minute
- **THEN** the history shows one version by Kurt and one by Michael

#### Scenario: Entity history

- **WHEN** Kurt changes "Status" and "Owner" of "ERP" in the diagram within one minute
- **THEN** the diagram history shows one version of "ERP" by Kurt with both changes, and the change history of "ERP" holds them as entity versions that can be restored as before

#### Scenario: Setting boundaries

- **WHEN** an administrator sets the idle window to 1, 60, 0 and 61 minutes, the maximum to 5, 240, 4 and 241 minutes, and a maximum below the idle window
- **THEN** 1, 60, 5 and 240 are saved, and 0, 61, 4, 241 and the maximum below the idle window are rejected with 400

### Requirement: Diagram history

A reader of a diagram SHALL list its versions, newest first, with author, time span, object and number of operations, paged with a limit of 1 to 100, and SHALL open a version with its operations and their old and new values. Values the reader may not read SHALL show as restricted.

Trace: US-162 AC3, AC6, REQ-199 AC6, SCR-072, design D7, D8

#### Scenario: Versions listed

- **WHEN** Franz opens "History" of "CRM migration – target state"
- **THEN** he sees the versions of Kurt and Michael, newest first, each with one author

#### Scenario: Restricted value

- **WHEN** Anna opens a version that changed "Budget", which she may not read
- **THEN** the operation shows "Restricted" instead of the values

#### Scenario: Page limit

- **WHEN** the history is requested with limit 1, 100, 0 and 101
- **THEN** 1 and 100 answer with at most that many versions, and 0 and 101 with 400

#### Scenario: Without permission

- **WHEN** a principal without `entity:read` requests the history, or a version of another diagram
- **THEN** the answers are 403 and 404

### Requirement: Filtering per participant

An applied operation SHALL reach a participant only with the property values the participant may read, checked per entity; any other value SHALL be replaced by a restricted marker. A value delivered only through an override role SHALL be audited as `property-override-access`.

Trace: US-162 AC9, REQ-203, UC-24 E3, design D8

#### Scenario: Hidden property

- **WHEN** Kurt sets "Budget" of "ERP", which Anna may not read
- **THEN** Anna receives the operation with "Budget" restricted, and her details panel shows "Restricted"

#### Scenario: Read through an override role

- **WHEN** Kurt sets "Budget" of "ERP" while Lena, who reads it only through an override role, is in the session
- **THEN** Lena receives the value, and `property-override-access` is audited for her

### Requirement: Undo of own operations

A participant SHALL undo the last own gestures, up to 100, with Ctrl+Z, Cmd+Z or "Undo" in the toolbar. An undo SHALL be refused, naming the person, when another participant changed the same attribute or removed the target since. Entities and connections created by the gesture SHALL be deleted softly by the undo. Deleting from the repository SHALL NOT be undone.

Trace: US-162 AC5, AC11, REQ-199 AC5, UC-24 A3, owner decision 2026-12-17, design D9

#### Scenario: Own change undone

- **WHEN** Kurt moves "ERP", Michael moves "CRM System", and Kurt presses Ctrl+Z
- **THEN** "ERP" is back at its earlier position and "CRM System" stays where Michael put it

#### Scenario: Changed by someone else since

- **WHEN** Kurt moves "ERP", Michael moves "ERP" again, and Kurt presses Ctrl+Z
- **THEN** "ERP" stays at Michael's position, and Kurt sees "Not undone: Michael changed it since."

#### Scenario: Undo button

- **WHEN** Kurt opens a diagram, then moves "ERP" and chooses "Undo" in the toolbar
- **THEN** "Undo" is disabled before the move, "ERP" is back after it, and "Undo" is disabled again

#### Scenario: Creation undone

- **WHEN** Kurt drops a new "Billing" from the palette, draws a new connection from "Billing" to "ERP", and presses Ctrl+Z twice
- **THEN** the connection and then "Billing" are deleted softly and audited as `entity.deleted` with the reason `undo-of-creation`, and their shape and edge are gone for everyone

#### Scenario: Creation used by someone else

- **GIVEN** Kurt dropped a new "Billing" from the palette
- **WHEN** Michael draws a connection from "CRM System" to "Billing", or places "Billing" in another diagram, or renames it, or makes it the parent of "Invoicing", and Kurt then presses Ctrl+Z
- **THEN** the undo is rejected, Kurt sees "Not undone: Michael changed it since.", and "Billing", its shape and Michael's change stay

#### Scenario: Creation without entity:delete

- **GIVEN** Anna holds `entity:write` but not `entity:delete`
- **WHEN** Anna drops a new "Billing" and presses Ctrl+Z
- **THEN** "Billing" is deleted softly, while `entity.delete` of an existing entity by Anna is rejected with `forbidden`

#### Scenario: Not undoable

- **WHEN** Kurt deletes "Legacy CRM" from the repository and presses Ctrl+Z
- **THEN** "Legacy CRM" stays deleted, and Kurt sees "This change cannot be undone."

#### Scenario: Depth

- **WHEN** Kurt makes 101 moves and presses Ctrl+Z 101 times
- **THEN** the last 100 moves are undone and the first stays

### Requirement: End of write access

A participant who loses `entity:write` SHALL become a reader within 5 s, and every operation that arrives after the loss SHALL be rejected with `forbidden`. A participant who gets it again SHALL be able to edit within 5 s.

Trace: US-162 AC8, REQ-203, UC-24 E2, design D10

#### Scenario: Write permission withdrawn

- **WHEN** Michael's last role with `entity:write` is revoked while he edits
- **THEN** within 5 s his canvas is read-only with "You can no longer edit this diagram.", he stays in the session, and an operation he sends is rejected with `forbidden`

### Requirement: Saving in the canvas

The canvas SHALL save every change as the operation or batch of its gesture. Where a scenario of the canvas, its panels, nesting, connections, n-connections or BPMN says that a participant changes something "and saves", the change SHALL be saved when its gesture ends, with the same checks and reasons. "An API call" or "a save" SHALL keep meaning `saveDiagramView`.

Trace: US-162 AC1, REQ-199, design D2, D3, D11

#### Scenario: Assignment saved with its gesture

- **WHEN** Anna assigns "Purchasing Department" to the lane "Approver" through its context menu
- **THEN** the belongs-to connection exists at once, without "Save", and Kurt sees the lane header change

#### Scenario: Rejected with the reason of the save

- **GIVEN** "SAP ERP" has an unresolved open issue of a solution
- **WHEN** Anna changes its description in the details panel and leaves the field
- **THEN** the operation is rejected with `entity-blocked`, the panel shows the previous description and names the open issue

### Requirement: Inputs of an incomplete entity

For an entity with missing mandatory values, the details panel SHALL keep the inputs as pending, marked "Not saved yet – fill the required fields", and send nothing until every mandatory value is filled; then it SHALL send all pending inputs of the entity as one batch. Pending inputs that cannot be sent SHALL be named as not saved.

Trace: US-162 AC12, owner decision 2026-12-17, design D3, D11, US-173 AC5, design D6 of us-173-work-area-tabs

#### Scenario: One mandatory value still missing

- **GIVEN** "Invoice Approval" misses the mandatory values "Process Owner" and "Budget Owner"
- **WHEN** Anna enters "Process Owner" and a description and leaves the fields
- **THEN** nothing is sent, Kurt does not see the inputs, and Anna's fields show "Not saved yet – fill the required fields"

#### Scenario: Last mandatory value filled

- **GIVEN** Anna has pending inputs for "Process Owner" and the description of "Invoice Approval"
- **WHEN** she enters "Budget Owner" and leaves the field
- **THEN** one batch with the three values is applied as one new entity version, Kurt sees them, and "Invoice Approval" is no longer incomplete

#### Scenario: Completed by someone else

- **GIVEN** Anna has a pending description and a pending "Process Owner" for "Invoice Approval"
- **WHEN** Kurt fills every mandatory value of "Invoice Approval", "Process Owner" included
- **THEN** Anna's panel sends the description as one batch, and names "Process Owner" as not saved because Kurt changed it

#### Scenario: Entity removed from the diagram

- **GIVEN** Anna has pending inputs for "Invoice Approval"
- **WHEN** Kurt removes the last shape of "Invoice Approval" from the diagram
- **THEN** the pending inputs are discarded, and Anna sees "1 change was not saved." naming "Invoice Approval" and the field

#### Scenario: Connection lost

- **GIVEN** Anna has pending inputs for "Invoice Approval"
- **WHEN** her connection drops and returns while "Invoice Approval" is still shown and incomplete
- **THEN** the pending inputs are still there

#### Scenario: Page left

- **GIVEN** Anna has pending inputs for "Invoice Approval"
- **WHEN** she closes the tab of the diagram
- **THEN** she is asked "1 input is not saved yet" naming "Invoice Approval" and the field, with "Discard" and "Stay"

#### Scenario: Another tab

- **GIVEN** Anna has pending inputs for "Invoice Approval"
- **WHEN** she opens another page of the application and returns to the tab of the diagram
- **THEN** nothing is asked, and the pending inputs are still there

### Requirement: Values larger than a frame

A value too large for a frame SHALL be uploaded with `POST /diagrams/{id}/collaboration/values` (`entity:write`, body at most 4,194,304 bytes), which SHALL return a single-use token bound to the person, session, diagram, entity and property, valid for 60 s; `entity.set` SHALL then carry the token and be applied in server order, the others receiving the value filtered per participant.

Trace: US-162 AC13, AC9, REQ-203, owner decision 2026-12-17, design D13

#### Scenario: Large description saved

- **WHEN** Kurt pastes a description of 50,000 characters into the details panel of "ERP" and leaves the field
- **THEN** the value is uploaded, the operation with its token is applied, and Michael sees the description

#### Scenario: Body limit

- **WHEN** an upload with a body of 4,194,304 bytes and one of 4,194,305 bytes are sent
- **THEN** the first answers 201 with a token, and the second 413

#### Scenario: Token lifetime

- **WHEN** a token is used 59 s after the upload, and another 60 s after its upload
- **THEN** the first operation is applied, and the second is rejected with `value-ref-invalid`

#### Scenario: Token misuse

- **WHEN** a used token is sent again, or a token is sent by another person, in another diagram, for another entity or for another property
- **THEN** each operation is rejected with `value-ref-invalid`, and nothing changes

#### Scenario: Upload refused

- **WHEN** Anna, without `entity:write`, uploads a value, or Kurt uploads one for a property he may not write, for an entity not shown in the diagram, or a sixth while five of his tokens are unused
- **THEN** the answers are 403, 403, 422 and 429, and no token is issued

### Requirement: Latency with persistence

With 20 participants on one diagram of 150 shapes, each sending one change per second and 20 pointers per second, the p95 from sending a change to its receipt by the others SHALL be at most 500 ms and of a pointer at most 150 ms, with the operations persisted and audited.

Trace: REQ-202, ADR-047 validation, design D12

#### Scenario: Measured

- **WHEN** the latency test runs for 10 s
- **THEN** the p95 of changes is at most 500 ms and of pointers at most 150 ms, and no operation is lost

### Requirement: Display of the drags of others

The canvas SHALL show a shape another participant drags or resizes at the relayed geometry, outlined in that person's colour and animated unless reduced motion is requested, and SHALL show its confirmed geometry again at the end of the drag, when the person leaves, or 2000 ms after the last drag message. The relayed geometry SHALL NOT enter the own operations.

Trace: US-163 AC1, AC2, AC3, AC8, design D1, D3

#### Scenario: Moving live

- **WHEN** Michael drags "SAP ERP" across the canvas and drops it
- **THEN** Kurt sees the shape follow the drag with an outline in Michael's colour, and at the dropped position afterwards without a jump back

#### Scenario: Moving a container

- **WHEN** Michael drags the pool "Customer" with its lanes and nested tasks
- **THEN** Kurt sees the pool move with everything nested in it

#### Scenario: Resizing live

- **WHEN** Michael resizes the pool "Customer"
- **THEN** Kurt sees its size change during the drag

#### Scenario: Cancelled drag

- **WHEN** Michael cancels his drag of "SAP ERP" with Escape
- **THEN** Kurt sees the shape at its saved position again

#### Scenario: Dragging person leaves

- **WHEN** Michael closes the diagram while he drags "SAP ERP"
- **THEN** Kurt sees the shape at its saved position again

#### Scenario: Timeout of a drag

- **WHEN** the last drag message of Michael for "SAP ERP" is 1999 ms old, and then 2000 ms old
- **THEN** Kurt sees the shape at the dragged position at 1999 ms and at its saved position at 2000 ms

#### Scenario: Holding still

- **WHEN** Michael holds "SAP ERP" without moving for 5 s during his drag
- **THEN** Kurt keeps seeing the shape at the dragged position

#### Scenario: Reduced motion

- **GIVEN** Kurt's system requests reduced motion
- **WHEN** Michael drags "SAP ERP"
- **THEN** the shape jumps between the received positions without a transition

### Requirement: Own drag keeps its shape

A shape the participant drags or resizes SHALL ignore remote drag geometry and the geometry of remote operations until the drop; those SHALL still update its confirmed state. The drop SHALL be sent as an operation, and the last in server order SHALL win. A shape removed remotely during the own drag SHALL end the drag and disappear with a notice naming the person.

Trace: US-163 AC4, REQ-199, design D4

#### Scenario: Remote drop during the own drag

- **WHEN** Kurt drags "SAP ERP" and Michael drops it at another position during Kurt's drag
- **THEN** the shape stays under Kurt's pointer, and after Kurt's drop everyone sees it at Kurt's position

#### Scenario: Removed during the own drag

- **WHEN** Kurt drags "SAP ERP" and Michael removes it from the diagram
- **THEN** Kurt's drag ends, the shape disappears and Kurt sees "Michael Meier removed this element."

### Requirement: Structural changes of others without reload

The canvas SHALL merge shapes, edges and hierarchy lines others add or remove, and entities and connections they create, re-parent or delete, without reading the view again over the page. It SHALL read the display data of new elements in the background, coalesced over 250 ms, and SHALL keep the own unconfirmed changes, pending inputs, selection, open panel, viewport and own drag.

Trace: US-163 AC5, REQ-199, design D5

#### Scenario: Added and removed while Kurt works

- **GIVEN** Kurt has selected "Salesforce", typed into its description and zoomed into a part of the diagram
- **WHEN** Michael adds "CRM Cloud", draws a connection to it and removes "Invoice Approval"
- **THEN** Kurt sees "CRM Cloud" and the connection appear and "Invoice Approval" disappear, and his selection, his input, the open panel and the visible part stay

#### Scenario: Background reads are coalesced

- **WHEN** Michael adds shapes at 0 ms and 249 ms, and another at 250 ms
- **THEN** Kurt's canvas reads the view once for the first two and once more for the third, and shows all three

#### Scenario: Changed while the view is read

- **WHEN** Michael adds "CRM Cloud" and moves it before Kurt's background read returns with the state before the move
- **THEN** Kurt sees "CRM Cloud" at the moved position

#### Scenario: Deletion from the repository

- **WHEN** Michael deletes "Invoice Approval" from the repository on the canvas
- **THEN** the deletion is an operation of the session, and its shapes and edges disappear from Kurt's canvas without a read of the view

### Requirement: Latency of drag positions

With 20 participants on one diagram of 150 shapes, each sending 20 drag messages per second besides the load of the latency with persistence, the p95 from sending a drag message to its receipt by the others SHALL be at most 150 ms, and the targets for changes and pointers SHALL still hold.

Trace: REQ-202, design D6

#### Scenario: Measured with drags

- **WHEN** the latency test runs for 10 s with drags
- **THEN** the p95 of drag messages and of pointers is at most 150 ms, of changes at most 500 ms, and no operation or drag message is lost

### Requirement: Editing without connection

When the session of an editor is lost or ends, the canvas SHALL keep the unconfirmed changes and let the editor keep editing with every action, "Add existing" and "Delete from repository" included. It SHALL show "Offline – N changes kept on this device" (N at most 5,000). Entity lists SHALL grey out an entity with a deletion pending as "Deletion pending".

Trace: US-164 AC1, AC8, AC9, AC11, UC-24 E1, REQ-199 AC4, design D1, D6, D10

#### Scenario: Editing offline

- **GIVEN** Franz edits "CRM migration – target state"
- **WHEN** his connection drops and he moves "ERP" and adds "Billing"
- **THEN** the canvas shows both changes and "Offline – 3 changes kept on this device", and the others see his pointer disappear

#### Scenario: Add existing offline

- **GIVEN** Franz is offline, his browser has no network, and the page shows "ERP" and found "SAP BW" in an earlier search
- **WHEN** he chooses "Add existing" and searches "s"
- **THEN** the dialog lists "SAP BW" with "Offline: only entities known on this page are listed", and the shape he adds is kept as a change

#### Scenario: Add existing while only the session is lost

- **WHEN** Franz's session cannot be joined but the server answers requests, and he searches "SAP" in "Add existing"
- **THEN** the dialog lists the search result of the server

#### Scenario: Delete from repository offline

- **GIVEN** Franz read the deletion preview of "Legacy CRM" before his connection dropped, and has not read one of "Old Billing"
- **WHEN** he deletes both from the repository offline
- **THEN** the first dialog shows the preview, the second says "The effects on other diagrams are checked when your changes are merged", and the shapes of both disappear from his canvas

#### Scenario: Deletion pending

- **GIVEN** Franz deleted "Legacy CRM" from the repository offline
- **WHEN** he opens "Add existing" and searches "Legacy", or looks at an entity list of the application on this device
- **THEN** "Legacy CRM" is shown greyed out with "Deletion pending" and cannot be selected, as a connection target or as a parent, and the shapes of "Legacy CRM" are gone from his canvas

#### Scenario: Deletion pending ends

- **GIVEN** Franz's offline deletion of "Legacy CRM" is rejected by the merge, or he cancels the dialog after it
- **WHEN** the merge is done
- **THEN** "Legacy CRM" is usable again, its shapes are back on the canvas unless he discards the entry in "Changes not applied", and an entity list no longer greys it out

#### Scenario: Limit of changes kept

- **GIVEN** Franz has 4,999 changes kept offline
- **WHEN** he moves one shape and then another
- **THEN** the first move is kept with 5,000 changes, and the second is taken back with "Limit of 5,000 changes without connection reached"

#### Scenario: Reader

- **WHEN** Anna, who may only read the diagram, loses her connection
- **THEN** her canvas stays read-only and nothing is kept on her device

#### Scenario: Access withdrawn while offline

- **GIVEN** Franz has changes kept offline
- **WHEN** the session answers on reconnect that his access was withdrawn or the diagram was deleted
- **THEN** his changes are discarded from the device, and he sees "N changes made offline could not be saved" with the reason

#### Scenario: Write permission lost while offline

- **GIVEN** Franz has 3 changes kept offline
- **WHEN** the session welcomes him back without write permission
- **THEN** nothing is replayed, his changes are discarded from the device, and he sees "3 changes made offline could not be saved" with "You can no longer edit this diagram."

#### Scenario: Session ended while offline

- **GIVEN** Franz has 3 changes kept offline
- **WHEN** his session ends
- **THEN** he keeps editing, sees "Session ended – 3 changes kept on this device" with "Log in again", and after the login the diagram page merges his changes

### Requirement: Merge on reconnect

On reconnect the client SHALL send the kept changes as `replay` with their base `serverSeq`, grouped per element – an entity with its shapes, a connection with its edges, a line – dependent groups merged. The server SHALL apply a group whole, with the checks of every operation, unless another person changed or removed one of its elements since; such a group SHALL be reported, not applied.

Trace: US-164 AC2, AC3, AC11, REQ-199 AC4, owner decisions 2026-12-18, design D4, D10

#### Scenario: Merged without conflict

- **GIVEN** Franz moved "ERP" and added "Billing" offline from `serverSeq` 40, and Kurt then renamed "CRM System" as `serverSeq` 41
- **WHEN** Franz's connection returns
- **THEN** the move and "Billing" are applied as `serverSeq` 42 and higher, Kurt's rename stays, and both see the same diagram

#### Scenario: Online wins per element

- **GIVEN** Franz renamed "ERP" offline from `serverSeq` 40, and Kurt moved "ERP" as `serverSeq` 41
- **WHEN** Franz's connection returns
- **THEN** the group of "ERP" is not applied, "ERP" keeps its name and Kurt's position, and the answer names Kurt and the current values

#### Scenario: Changed outside the diagram

- **GIVEN** Franz renamed "ERP" offline, and after his connection dropped Anna changed its description in the entity form
- **WHEN** Franz's connection returns
- **THEN** the group of "ERP" is not applied and names Anna

#### Scenario: Own change in another tab

- **GIVEN** Franz moved "ERP" offline, and in a second tab Franz renamed it online meanwhile
- **WHEN** the first tab reconnects
- **THEN** the move is applied, because no other person changed "ERP"

#### Scenario: Applied before the connection dropped

- **GIVEN** Franz's client sent the new entity "Billing" with its shape, and the connection dropped before the answer, after the server had applied it
- **WHEN** Franz's connection returns and the replay holds "Billing" again
- **THEN** the group of "Billing" is answered as applied with the existing entity, and no second "Billing" is created

#### Scenario: Deletion from the repository merged

- **GIVEN** Franz deleted "Legacy CRM" offline with its preview, and "Old Billing" without one
- **WHEN** his connection returns and nobody changed "Legacy CRM"
- **THEN** "Legacy CRM" is deleted with the checks of `entity:delete`, open issues and its version, and the dialog for "Old Billing" opens with the current preview and deletes it only when Franz confirms

#### Scenario: Rule of the operation

- **WHEN** a group of the replay is rejected by a rule of its operations, such as `invalid`, `limit` or `entity-blocked`
- **THEN** that group is reported with the code and changes nothing, and the other groups are applied

#### Scenario: Limits of a replay

- **WHEN** Franz's client sends replays of 500 and of 501 operations, with a `baseSeq` of 0, equal to the diagram's `operationSeq` and one higher, and with a group without operations
- **THEN** the replays of 500 operations, with `baseSeq` 0 and with the equal `baseSeq` are processed, the others are rejected with `invalid` without applying anything, and replays count toward the rate of 20 messages and 500 operations per second

#### Scenario: Reader

- **WHEN** Anna, who may only read the diagram, sends a replay
- **THEN** it is rejected with `forbidden`

### Requirement: Undo without connection

The undo history SHALL hold up to 100 own gestures, confirmed and made offline. An undo offline SHALL change the shown state, and the merge SHALL send its result with the other changes; an undone confirmed creation SHALL be sent as the soft deletion of an undo. An undo of a confirmed deletion from the repository SHALL be refused; an offline one not sent yet SHALL be dropped.

Trace: US-164 AC10, US-162 AC5, owner decision 2026-12-18, design D9

#### Scenario: Offline gesture undone

- **WHEN** Franz adds "Billing" offline and presses Ctrl+Z
- **THEN** "Billing" is gone, the counter goes back, and nothing of it is sent on reconnect

#### Scenario: Confirmed gesture undone offline

- **GIVEN** Franz moved "ERP" while live, and his connection dropped
- **WHEN** he presses Ctrl+Z offline, and Kurt has moved "ERP" meanwhile
- **THEN** "ERP" is back at Franz's earlier position on his canvas, and on reconnect the undo is not applied and is listed in "Changes not applied" naming Kurt

#### Scenario: Confirmed creation undone offline

- **GIVEN** Franz dropped a new "Billing" while live, and his connection dropped
- **WHEN** he presses Ctrl+Z offline and his connection returns
- **THEN** "Billing" is deleted softly with the reason `undo-of-creation`, unless another person used it since, which lists the undo with that person

#### Scenario: Deletion from the repository

- **WHEN** Franz deletes "Legacy CRM" from the repository offline and presses Ctrl+Z, and then presses Ctrl+Z on a deletion confirmed before his connection dropped
- **THEN** "Legacy CRM" shows again and nothing is sent, and the second undo is refused with "This change cannot be undone."

#### Scenario: Depth and limit

- **WHEN** Franz makes 101 gestures, some live and some offline, and presses Ctrl+Z 101 times, or undoes a confirmed gesture while 5,000 changes are kept
- **THEN** the last 100 gestures are undone and the first stays, and the undo at 5,000 changes is refused with the notice of the limit

### Requirement: Changes not applied

The canvas SHALL list the changes of a replay that were not applied, per element, with the person who changed it since, the own and the current value, and the reason. "Apply" SHALL send the own values as a gesture; an element removed meanwhile SHALL be added again, an entity deleted from the repository created anew. "Discard" SHALL remove the entry. The list SHALL be kept until it is empty.

Trace: US-164 AC3, AC4, owner decision 2026-12-18, design D5

#### Scenario: Listed

- **WHEN** the group of "ERP" was not applied because Kurt moved it
- **THEN** Franz sees "Changes not applied (1)" with "ERP – renamed: ERP Core (yours), ERP (current), changed by Kurt"

#### Scenario: Apply

- **WHEN** Franz chooses "Apply" on the entry of "ERP"
- **THEN** "ERP" is renamed to "ERP Core" for everyone, Kurt's position stays, and the entry is gone

#### Scenario: Apply to an entity deleted from the repository

- **GIVEN** Franz moved "Legacy CRM" offline, and Kurt deleted it from the repository meanwhile
- **WHEN** Franz chooses "Apply"
- **THEN** a new entity "Legacy CRM" with the values of its last version is created and placed at Franz's position, and "Legacy CRM" deleted by Kurt stays deleted

#### Scenario: Discard

- **WHEN** Franz chooses "Discard" on an entry
- **THEN** the entry is gone and nothing is sent

#### Scenario: Kept until done

- **WHEN** Franz reloads the page with two entries in the list
- **THEN** the list shows both entries again

### Requirement: Device storage of offline changes

The client SHALL keep the changes made offline and the list of changes not applied in the IndexedDB of the browser, per person and diagram, encrypted with AES-GCM under the offline key of the person and authenticated with the person and the diagram, and SHALL never store the key. After a reload or a new login of the same person, the page SHALL merge them. A logout SHALL delete them after a confirmation naming their number.

Trace: US-164 AC5 to AC7, owner decisions 2026-12-18, design D2, D3, D7

#### Scenario: Survives a reload

- **GIVEN** Franz made changes offline
- **WHEN** he closes the browser, opens it again, logs in and opens the diagram
- **THEN** his changes are merged as on reconnect

#### Scenario: Opened again while the session is not available

- **GIVEN** Franz has 3 changes kept on this device
- **WHEN** he opens the diagram again and the session cannot be joined yet
- **THEN** his changes are shown and kept, with "Offline – 3 changes kept on this device", and merged once the session is live

#### Scenario: Unreadable without the login

- **WHEN** the IndexedDB of Franz's browser is read
- **THEN** it holds the person, diagram, tab and key IDs, the number of changes and the ciphertext, and no name, value or position of the diagram

#### Scenario: Another person on the device

- **GIVEN** Franz's changes are kept on the device
- **WHEN** Kurt logs in on the same browser and opens the diagram
- **THEN** Kurt's page neither reads nor sends Franz's changes

#### Scenario: Logout

- **GIVEN** Franz has 3 changes kept on this device
- **WHEN** he chooses "Log out"
- **THEN** he is asked "3 changes made offline will be lost" with "Log out" and "Cancel"; after "Log out" nothing of them remains in the IndexedDB

#### Scenario: Tampered record

- **WHEN** a stored record was changed or belongs to another diagram
- **THEN** decryption fails, the record is deleted, and Franz sees "Changes kept on this device could not be read"
