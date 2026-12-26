# diagram/collaboration-session Specification

## Purpose

The live collaboration session of a diagram (UC-24, US-161, ADR-047): joining over a WebSocket with the same authorization as reading the diagram, presence of the participants with their colours, live pointers and selections, input limits, reconnection, and the disconnection of a participant whose access ends.

## Requirements

### Requirement: Join the collaboration session of a diagram

A person or the local system admin account holding `entity:read` SHALL join the collaboration session of a diagram through `GET /diagrams/{id}/collaboration` with the subprotocol `oea.collaboration.v1`. The handshake SHALL get 401 without a valid session, 403 without `entity:read` or for a service account, 403 `csrf-rejected` when its `Origin` is missing or not allowed, 404 for an unknown or deleted diagram, and 400 without the subprotocol.

Trace: US-161 AC4, AC5, REQ-203 AC1, AC6, REQ-187

#### Scenario: Reader joins

- **WHEN** Anna, holding `entity:read` but not `entity:write`, opens the diagram
- **THEN** the handshake is upgraded, and Anna receives the welcome with the present participants

#### Scenario: Without read permission

- **WHEN** Franz, without `entity:read`, attempts the handshake
- **THEN** the answer is 403, the denial is audited, and no participant or pointer is sent to him

#### Scenario: Foreign origin

- **WHEN** a page of another origin attempts the handshake with Kurt's session cookie, or the handshake has no `Origin`
- **THEN** the answer is 403 `csrf-rejected`, and nobody sees Kurt join

### Requirement: Presence of participants

Every participant SHALL see the others with display name and a colour stable per person while present, their pointers in canvas coordinates and their selected shapes. Pointers SHALL lie within ±100000 pt with at most two decimals, selections SHALL hold at most 100 shapes; other messages SHALL be ignored, the 10th invalid one SHALL close the connection. Presence SHALL be neither stored nor audited.

Trace: US-161 AC1, AC2, AC7, REQ-197 AC1, AC4

#### Scenario: Pointer and selection

- **WHEN** Michael moves his pointer and selects a shape
- **THEN** Kurt sees Michael's pointer with his name in his colour at the same canvas position and the shape outlined in Michael's colour

#### Scenario: Limits of a message

- **WHEN** a participant sends pointers at x = 100000, x = 100000.01 and x = 12.345, and selections of 100 and of 101 shapes
- **THEN** the pointer at 100000 and the selection of 100 are relayed, and the other three are ignored

#### Scenario: Nothing persisted

- **WHEN** a session with pointers and selections took place
- **THEN** the audit trail and the database contain no pointer positions, selections or presence

### Requirement: Limits of a session

A diagram SHALL accept at most 50 participants and an instance at most 500 connections to diagrams and documents together; a connection beyond either SHALL be closed right after the upgrade with the reason `diagram-full` or `instance-full`, and nobody SHALL see it join. A frame above 262,144 bytes SHALL close the connection.

Trace: US-161, US-162, US-178, REQ-202 (at least 20 per diagram, 200 per instance), design D1 of us-178-document-co-editing

#### Scenario: Full diagram

- **WHEN** the 50th and the 51st participant join one diagram
- **THEN** the 50th joins, and the 51st is closed with `diagram-full`

#### Scenario: Frame size

- **WHEN** a participant sends a frame of 262,144 bytes and then one of 262,145 bytes
- **THEN** the first is processed, and the second closes the connection with 1009

#### Scenario: Instance full with documents

- **GIVEN** 499 connections to diagrams and documents are open on the instance
- **WHEN** one more person opens a document and then another one a diagram
- **THEN** the document joins, and the diagram is closed with `instance-full`

### Requirement: Leaving and withdrawn access

A participant who closes the diagram SHALL disappear for the others at once, and one whose connection is lost within at most 5 s. A participant whose session ends, who loses `entity:read`, or whose diagram is deleted SHALL be disconnected within 5 s with the reason `session-ended`, `access-withdrawn` or `diagram-deleted`. Keeping a diagram open SHALL NOT by itself keep the session from its idle timeout.

Trace: US-161 AC3, AC6, REQ-197 AC3, REQ-203 AC4, REQ-164, REQ-165

#### Scenario: Lost connection

- **WHEN** one of three participants loses the connection
- **THEN** the other two no longer see the participant after at most 5 s

#### Scenario: Read permission withdrawn

- **WHEN** Michael's last role with `entity:read` is revoked while he is in the session
- **THEN** within 5 s his connection is closed with `access-withdrawn`, and he disappears for the others

#### Scenario: Session ended

- **WHEN** Michael's session is revoked while he is in the session
- **THEN** within 5 s his connection is closed with `session-ended`, and he disappears for the others

#### Scenario: Idle participant

- **WHEN** Kurt keeps the diagram open without any input for longer than the idle timeout
- **THEN** his session expires as without the open diagram, and his connection is closed with `session-ended`

### Requirement: Display of presence

The diagram page SHALL list the participants, named for assistive technology, own first, and SHALL show the session state ("Live", "Reconnecting…", an editor's offline state or why it ended) in a status region. Pointers and selection outlines SHALL be hidden from assistive technology and not block canvas input. Participant colours SHALL reach 3:1 against the canvas, labels 4.5:1, light and dark.

Trace: US-161 AC1, AC2, US-164 AC1, REQ-130

#### Scenario: More than five participants

- **WHEN** Kurt is in a diagram with six other participants
- **THEN** he sees himself first marked "(you)", five avatars in total, and "+2", which lists all names

#### Scenario: Access withdrawn

- **WHEN** Michael's connection is closed with `access-withdrawn`
- **THEN** his page shows "Access to this diagram was withdrawn." and does not reconnect

#### Scenario: Offline state of an editor and of a reader

- **WHEN** Franz, who may edit, and Anna, who may only read, lose their connections
- **THEN** Franz's status region shows "Offline" until he changes something, and Anna's shows "Reconnecting…"

### Requirement: Drag positions

A participant who may edit SHALL send the geometry of the shapes a gesture moves or resizes (`drag`, 1 to 100 shapes within the limits of a shape, or none to end); the server SHALL relay it to the others, at most 30 per second per connection plus the end of a relayed drag. A `drag` of a participant who may not edit SHALL be ignored. Drag positions SHALL be neither stored, logged nor audited.

Trace: US-163 AC1, AC2, AC6, AC7, REQ-202, REQ-203, design D1, D2

#### Scenario: Relayed to the others

- **WHEN** Michael sends a `drag` for "SAP ERP" at x = 400, y = 120
- **THEN** Kurt and Anna receive it with Michael's participant ID, and Michael does not

#### Scenario: Limits of a drag message

- **WHEN** Michael sends drags of 100 and of 101 shapes, at x = 100000, x = 100000.01 and x = 12.345, and with width 1, 10000, 0 and 10001
- **THEN** the drags of 100 shapes, at x = 100000 and with width 1 and 10000 are relayed, and the others are ignored and counted as invalid

#### Scenario: Rate limit

- **WHEN** Michael sends 31 drag messages and then an end message within one second, and another end message after it
- **THEN** the first 30 and the first end message are relayed, the 31st and the second end message are dropped, and nothing counts as invalid

#### Scenario: Reader

- **WHEN** Franz, who may only read the diagram, sends 10 valid drag messages
- **THEN** nobody receives them and his connection stays open

#### Scenario: Nothing stored

- **WHEN** Michael drags "SAP ERP" for 10 s and drops it
- **THEN** the operation log, the diagram history and the audit trail hold the change of its position and no drag positions

### Requirement: Offline key

`GET /me/offline-key` SHALL return to a logged-in person holding `entity:write` or `solution:write` the key for their offline changes: 32 bytes derived from the current key-encryption key and the person ID, with its key ID; with the `keyId` of a former key still configured, that one. Others SHALL get 403, a request without a session 401. The response SHALL NOT be cached.

Trace: US-164 AC5, AC6, AC9, US-169 AC8, REQ-203, REQ-188

#### Scenario: Same key after a new login

- **WHEN** Franz gets the offline key, logs out, logs in again and gets it again
- **THEN** both responses hold the same key and key ID, with `Cache-Control: no-store`

#### Scenario: Different persons

- **WHEN** Franz and Kurt get their offline keys
- **THEN** the keys differ

#### Scenario: Only solution:write

- **GIVEN** a role grants Michael `solution:write` and not `entity:write`
- **WHEN** he asks for the offline key
- **THEN** the response holds his key

#### Scenario: Key rotation

- **GIVEN** the key-encryption key was rotated and the former one is still configured
- **WHEN** Franz asks for the offline key with the former key ID, and then with a key ID that is not configured
- **THEN** the first response holds the key derived from the former key-encryption key, and the second is 404

#### Scenario: Format of the key ID

- **WHEN** Franz asks for the offline key with a key ID of 16 hex digits that is configured, of 15 digits, of 17 digits and of 16 characters with one that is not a hex digit
- **THEN** the first response holds the key, and the other three are 400

#### Scenario: Not for others

- **WHEN** Anna, without `entity:write` and `solution:write`, a service account and the local system admin account ask for an offline key
- **THEN** each response is 403

#### Scenario: Without login

- **WHEN** a request without a session asks for an offline key
- **THEN** the response is 401

#### Scenario: Without key-encryption key

- **WHEN** no key-encryption key is configured and Franz asks for the offline key
- **THEN** the response is 503, and his canvas keeps changes made offline in memory only

### Requirement: Diagram in a background tab

A diagram in a tab of the work area that is not in view SHALL leave the session after 60 s and join again when it is shown, with the changes made meanwhile. It SHALL stay in the session while the properties panel shows its canvas or a change is not sent yet. Leaving this way SHALL NOT count as a lost connection.

Trace: US-173 AC3, REQ-197 AC3, REQ-202, ADR-053, design D7

#### Scenario: Return to the diagram

- **GIVEN** Kurt has "Order to Cash" open and changed to another tab
- **WHEN** 60 s pass, Franz moves a shape, and Kurt returns
- **THEN** Franz saw Kurt leave, Kurt sees no notice of a lost connection, the shape is at its new place, and he can edit

#### Scenario: Canvas in the properties panel

- **GIVEN** Kurt selected a shape and changed to another tab, and the properties panel still shows the shape
- **WHEN** he changes its description after 5 minutes
- **THEN** the change is saved
