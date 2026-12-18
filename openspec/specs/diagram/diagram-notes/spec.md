# diagram/diagram-notes Specification

## Purpose

Sticky notes of diagrams (UC-24, US-165, REQ-200): notes as co-edited elements of the collaboration session, their visual links to shapes, their limits, operation log, versions, undo and offline merge, and the notes on the canvas.

## Requirements

### Requirement: Sticky notes as co-edited elements

A person with `entity:write` SHALL add, move, resize, edit, colour, mark "Hide in exports" and remove sticky notes with the operations `note.add`, `note.set` and `note.remove` of the session, checked, applied, merged per attribute and broadcast like shape operations. A note SHALL NOT create, change or delete an entity or a connection.

Trace: US-165 AC1, AC2, REQ-200 AC1 to AC3, BR-DN-01, BR-DN-02, design D1

#### Scenario: Note placed

- **GIVEN** Kurt and Michael have "CRM migration – target state" open
- **WHEN** Kurt adds a yellow note "Assumption: event bus available in 2027" at (400, 120)
- **THEN** Michael sees the note without reloading, reading the view returns it with Kurt as creator, and the repository has no new or changed entity or connection

#### Scenario: Colour and text merged

- **WHEN** Kurt colours the note blue while Michael changes its text
- **THEN** both see the blue note with Michael's text

#### Scenario: Hidden in exports

- **WHEN** Kurt marks the note "Hide in exports"
- **THEN** reading the view returns the note with `hiddenInExport` true, and the note stays visible on the canvas

#### Scenario: Reader

- **WHEN** Anna, holding `entity:read` but not `entity:write`, sends `note.add`
- **THEN** it is rejected with `forbidden`, and she keeps seeing the notes of the others

#### Scenario: Removed note

- **WHEN** Kurt removes the note and the server then receives Michael's change of its text
- **THEN** the change is rejected with `deleted`, and Michael sees "The note was removed by Kurt"

### Requirement: Visual links of notes

A person with `entity:write` SHALL link a note to shown shapes of the same diagram with `note.link` and remove a link with `note.unlink`; a link SHALL be a line without semantics. Removing a shape SHALL remove its links, and undoing the removal SHALL restore them. Linking a shape twice SHALL change nothing; linking a shape of another diagram, an unknown or a hidden one SHALL be rejected with `invalid`.

Trace: US-165 AC1, REQ-200 AC2, BR-DN-01, design D1

#### Scenario: Linked to a shape

- **WHEN** Kurt links the note to the shape of the interface "CRM → ERP"
- **THEN** every participant sees a dashed line from the note to the shape, and the interface and its connection are unchanged

#### Scenario: Shape removed

- **GIVEN** the note is linked to "Legacy CRM"
- **WHEN** Michael removes "Legacy CRM" from the diagram
- **THEN** the note stays without the link

#### Scenario: Shape removal undone

- **GIVEN** the note is linked to "Legacy CRM"
- **WHEN** Michael removes "Legacy CRM" and presses Ctrl+Z
- **THEN** the shape and the link are back for every participant

#### Scenario: Shape of a deleted entity

- **GIVEN** the note is linked to "Legacy CRM"
- **WHEN** "Legacy CRM" is deleted from the repository, and later restored
- **THEN** the view returns the note without the link while the entity is deleted, and with the link after the restore

#### Scenario: Shape of another diagram

- **WHEN** Kurt links the note to a shape ID of another diagram
- **THEN** the operation is rejected with `invalid`, and the note has no link

### Requirement: Limits of notes

A note SHALL have a text of 1 to 4000 characters, one of the colours yellow, blue, green, pink and grey, the position and size limits of shapes, a drawing order of 0 to 100,000 and at most 20 links; a diagram SHALL hold at most 500 notes. An operation beyond a limit SHALL be rejected with `invalid`, or `limit` for a count, and change nothing.

Trace: REQ-200, BR-DN-01, design D1

#### Scenario: Text length

- **WHEN** Kurt sets the text of a note to 4000 characters, and then to 4001 characters
- **THEN** the first is applied, and the second is rejected with `invalid`

#### Scenario: Empty text

- **WHEN** Kurt adds a note whose text is empty or only white space
- **THEN** it is rejected with `invalid`

#### Scenario: Position and size

- **WHEN** Kurt moves a note to x 100,000 and then to x 100,000.01, and sets its width to 1 and then to 0.99
- **THEN** x 100,000 and width 1 are applied, and x 100,000.01 and width 0.99 are rejected with `invalid`

#### Scenario: Drawing order

- **WHEN** Kurt sets the drawing order of a note to 100,000, and then to 100,001
- **THEN** the first is applied, and the second is rejected with `invalid`

#### Scenario: Colour

- **WHEN** Kurt colours a note `grey`, and then `orange`
- **THEN** the first is applied, and the second is rejected with `invalid`

#### Scenario: Links

- **GIVEN** a note has 19 links
- **WHEN** Kurt links it to two more shapes one after the other
- **THEN** the 20th link is applied, and the 21st is rejected with `limit`

#### Scenario: Count

- **GIVEN** the diagram has 499 notes
- **WHEN** Kurt adds two notes one after the other
- **THEN** the 500th is applied, and the 501st is rejected with `limit`

### Requirement: Log, versions, undo and offline of notes

Note operations SHALL be stored in the operation log, audited as `diagram.operation-applied` without text, closed into the layout versions of the author, raise the version of the diagram, be listed in the history, be undoable like shape operations, and be kept offline and merged per note on reconnect.

Trace: US-165 AC1, REQ-200 AC1, BR-DN-02, REQ-199 AC4, design D1, D2

#### Scenario: Author in the history

- **WHEN** Kurt adds a note and later colours it blue
- **THEN** the history of the diagram lists both changes with Kurt as author, and the audit trail holds `diagram.operation-applied` for each without the text of the note

#### Scenario: Undo

- **WHEN** Kurt adds a note and presses Ctrl+Z
- **THEN** the note is gone for every participant

#### Scenario: Undo after a change of another person

- **WHEN** Kurt colours a note blue, Michael then colours it green, and Kurt presses Ctrl+Z
- **THEN** the undo is refused naming Michael, and the note stays green

#### Scenario: Version of the diagram

- **GIVEN** an agent read the view with version 7
- **WHEN** Kurt adds a note and the agent then saves the layout with `If-Match` 7
- **THEN** the save is answered with 412

#### Scenario: Offline

- **GIVEN** Kurt is offline
- **WHEN** he edits the text of a note, Michael meanwhile changes its colour online, and Kurt reconnects
- **THEN** Kurt's change is listed in "Changes not applied", naming Michael, and the note shows Michael's colour

### Requirement: Notes on the canvas

The canvas SHALL show the notes in their colour with their Markdown rendered without HTML (emphasis, lists, links of http, https and mailto). A holder of `entity:write` SHALL add a note with "Add note", edit it with a double click or Enter, change colour, "Hide in exports" and links through its context menu, and remove it like a shape. Notes SHALL be reachable with Tab and named for assistive technology.

Trace: US-165 AC1, AC2, REQ-200 AC3, REQ-130, design D7

#### Scenario: Script in a note

- **WHEN** Kurt sets the text of a note to `<img src=x onerror=alert(1)> [x](javascript:alert(1))`
- **THEN** the canvas shows the text literally without an image, and the link is not active

#### Scenario: Read-only for readers

- **WHEN** Anna, a reader, opens the diagram
- **THEN** she sees the notes, but "Add note", editing, moving and the context menu actions of a note are not offered

#### Scenario: Keyboard

- **WHEN** Kurt reaches a note with Tab and presses Enter
- **THEN** its text is in an editable field, and Escape leaves it unchanged
