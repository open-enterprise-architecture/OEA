## ADDED Requirements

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
