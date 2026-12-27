# diagram/diagram-checkpoints Specification

## Purpose

Named states of diagrams (UC-24, US-166, REQ-204): naming and renaming checkpoints, the complete operation log, comparing a checkpoint or version with the current state on the canvas, and restoring a state with a preview, through the operation path, live and audited.

## Requirements

### Requirement: Name and rename checkpoints

A person with `entity:write` SHALL name the current state of a diagram as a checkpoint and rename it with `If-Match`, with a trimmed name of 1 to 200 characters unique within the diagram ignoring case; a diagram SHALL hold at most 1000 checkpoints. A checkpoint SHALL refer to the current position of the operation log, SHALL NOT be deleted, and creating and renaming it SHALL be audited.

Trace: US-166 AC1 to AC3, AC9, REQ-204 AC1, AC4, BR-DG-06, ADR-052, owner decision 2026-12-18, design D1

#### Scenario: Named

- **GIVEN** Kurt may edit "CRM migration – target state"
- **WHEN** he names the current state "Workshop result 2026-12-18"
- **THEN** the checkpoints list it with Kurt, the time and the current position of the operation log, and the audit trail holds `diagram.checkpoint-created`

#### Scenario: Name taken

- **WHEN** Kurt names another state "workshop RESULT 2026-12-18"
- **THEN** the response is 409 `name-taken` and no checkpoint is added

#### Scenario: Name length

- **WHEN** Kurt names states with 1 and 200 characters, and with 0, 201 characters or only white space
- **THEN** the first two are created, and the others are answered with 400

#### Scenario: Renamed

- **WHEN** Kurt renames the checkpoint to "Agreed target" with the version he read
- **THEN** it keeps its position, its version is raised, the history shows "Agreed target", and the audit trail holds `diagram.checkpoint-renamed` with the old and new name

#### Scenario: Rename without or with a stale version

- **WHEN** Kurt renames a checkpoint without `If-Match`, and then with a version Michael's rename made stale
- **THEN** the answers are 428 and 412, and the name stays

#### Scenario: Count

- **GIVEN** the diagram has 999 checkpoints
- **WHEN** Kurt names two more states
- **THEN** the 1000th is created, and the 1001st is answered with 422 `limit-reached`

#### Scenario: Without permission

- **WHEN** Anna, holding `entity:read` but not `entity:write`, the local system admin account or a service account names or renames a checkpoint
- **THEN** the response is 403 and nothing changes

#### Scenario: Unknown checkpoint

- **WHEN** Kurt renames a checkpoint of another diagram, or one of a deleted diagram
- **THEN** the response is 404

### Requirement: Checkpoints in the history

A reader SHALL see the checkpoints of a diagram in its history, highlighted with name, person and time between the versions at their position, and SHALL choose "Compare" on a checkpoint or a version; a holder of `entity:write` SHALL also choose "Restore…", "Rename" and "Name current state". The versions of a restore SHALL be marked as such.

Trace: US-166 AC1, AC5, AC7, AC9, REQ-204 AC1, AC4, owner decision 2026-12-18, design D1, D5, D6

#### Scenario: Highlighted

- **WHEN** Franz opens "History" of a diagram with one checkpoint between versions of Michael and Kurt
- **THEN** the checkpoint is shown highlighted between the two versions with its name, Kurt and the time

#### Scenario: Reader actions

- **WHEN** Anna, a reader, opens the history
- **THEN** each checkpoint and version offers "Compare", and none offers "Restore…", "Rename" or "Name current state"

#### Scenario: Restore marked

- **WHEN** Franz opens the history after Kurt restored "Workshop result 2026-12-18"
- **THEN** the newest version by Kurt reads "Restore to Workshop result 2026-12-18"

### Requirement: Compare a state with the current state

A person with `entity:read` SHALL compare the state at a checkpoint or at the end of a version with the current state, receiving the shapes, edges, hierarchy lines and notes added, removed, moved, resized or changed, and the entities and connections whose name or readable properties differ, each with old and new value and whether this diagram caused it. Unreadable values SHALL be restricted.

Trace: US-166 AC4, AC5, REQ-204 AC3, REQ-203, owner decision 2026-12-18, design D2, D3

#### Scenario: Differences

- **GIVEN** after the checkpoint, Michael moved "ERP", removed "Legacy CRM", added "Billing" and renamed "CRM System" in the diagram
- **WHEN** Anna compares the checkpoint with the current state
- **THEN** the comparison lists "ERP" moved, "Legacy CRM" removed, "Billing" added and "CRM System" renamed with old and new name, each caused through the diagram

#### Scenario: Changed elsewhere

- **GIVEN** after the checkpoint, "Status" of "CRM System" was changed in the catalog
- **WHEN** Anna compares the checkpoint with the current state
- **THEN** the comparison lists "Status" with old and new value, not caused through the diagram

#### Scenario: Version

- **WHEN** Kurt compares the end of a version of Franz with the current state
- **THEN** the differences are those of the operations after the last operation of that version

#### Scenario: Restricted value

- **WHEN** Anna compares a state in which "Budget" of "ERP" differs, and she may not read "Budget"
- **THEN** the difference of "Budget" is listed as restricted without values

#### Scenario: Size boundary

- **WHEN** Anna compares a state with 20,000 differences, and another with 20,001
- **THEN** the first is answered with the 20,000 differences, and the second with 422 `comparison-too-large`

#### Scenario: Unknown or ambiguous state

- **WHEN** Anna compares a checkpoint or version of another diagram, or names both a checkpoint and a version, or neither
- **THEN** the responses are 404 for the first and 400 for the others

#### Scenario: Without permission

- **WHEN** a principal without `entity:read` compares a state
- **THEN** the response is 403

### Requirement: Comparison on the canvas

The canvas SHALL show a comparison read-only, with the current state and the removed elements as faded outlines, marking added, removed, moved, resized and changed elements with an icon and a text label, never by colour alone, and a list of the differences that selects and centres an element when chosen; "Close comparison" SHALL return to editing.

Trace: US-166 AC4, REQ-204 AC3, REQ-130, owner decision 2026-12-18, design D6

#### Scenario: Marked

- **WHEN** Anna opens the comparison of AC4
- **THEN** "Billing" is marked "Added", "Legacy CRM" is a faded outline marked "Removed", "ERP" is marked "Moved" with its earlier outline, "CRM System" is marked "Renamed", and the list holds the four entries

#### Scenario: Read-only

- **WHEN** Kurt, an editor, opens a comparison
- **THEN** the palette and every editing action are not offered until he chooses "Close comparison"

#### Scenario: Not by colour alone

- **WHEN** the comparison is shown
- **THEN** every mark carries its icon and text label and is named for assistive technology

#### Scenario: Diagram changed meanwhile

- **WHEN** Michael moves a shape while Anna views a comparison
- **THEN** the comparison ends, and Anna sees "The diagram changed – compare again."

### Requirement: Scope of a restore

A restore SHALL set the layout of a diagram – shapes, edges, hierarchy lines, notes and their links – to the chosen state, and SHALL reset the changes of entities and connections made through this diagram since then. Attributes changed elsewhere since SHALL stay; entities and connections created through the diagram since SHALL be deleted softly, and those deleted through it SHALL be restored.

Trace: US-166 AC6 to AC8, REQ-204 AC2, owner decision 2026-12-18, design D4

#### Scenario: Layout and entity reset

- **GIVEN** after the checkpoint, "CRM System" was renamed in the diagram, and its "Status" changed in the catalog
- **WHEN** Kurt restores the checkpoint
- **THEN** the layout is that of the checkpoint, "CRM System" has its earlier name, and "Status" keeps the value from the catalog

#### Scenario: Attribute changed in the diagram and elsewhere

- **GIVEN** after the checkpoint, "Owner" of "ERP" was changed in the diagram and later in the catalog
- **WHEN** Kurt restores the checkpoint
- **THEN** "Owner" keeps the value from the catalog, and the preview named it as changed outside this diagram

#### Scenario: Removed shapes come back

- **GIVEN** after the checkpoint, Michael removed a container with a nested shape, its edges and a note link
- **WHEN** Kurt restores the checkpoint
- **THEN** the container, the nested shape, the edges and the note link are shown again with their earlier IDs and geometry, and the threads on them are no longer detached

#### Scenario: Created since

- **GIVEN** "Billing" and a connection to it were created in the diagram after the checkpoint
- **WHEN** Kurt, holding `entity:delete`, restores the checkpoint
- **THEN** both are deleted softly with the reason `diagram-restore`, and their shape and edge leave the diagram

#### Scenario: Created since and used elsewhere

- **GIVEN** "Billing" was created in the diagram after the checkpoint and is shown in another diagram
- **WHEN** Kurt restores the checkpoint
- **THEN** "Billing" stays in the repository, its shape leaves this diagram, and the preview named it as used elsewhere

#### Scenario: Deleted since

- **GIVEN** "Legacy CRM" was deleted from the repository through the diagram after the checkpoint
- **WHEN** Kurt, holding `entity:restore`, restores the checkpoint
- **THEN** "Legacy CRM" is restored with the cascade of that deletion and its shape is shown again

#### Scenario: Deleted elsewhere

- **GIVEN** "Legacy CRM" was deleted in the catalog after the checkpoint
- **WHEN** Kurt restores the checkpoint
- **THEN** "Legacy CRM" stays deleted, its shape stays hidden, and the preview named it as deleted outside this diagram

#### Scenario: Missing permission

- **WHEN** Anna, holding `entity:write` but not `entity:delete` or `entity:restore`, restores a state for which an entity would be deleted and another restored
- **THEN** both are skipped with their reasons and named in the preview, and the rest is restored

#### Scenario: Not writable now

- **WHEN** Kurt restores a state in which a property he may not write, an imported entity, an entity with open issues and a shape whose type the current viewpoint does not allow differ
- **THEN** each is skipped with its reason `forbidden-property`, `read-only`, `blocked` or `not-in-viewpoint`, and the rest is restored

### Requirement: Restore preview

Before a restore, a person with `entity:write` SHALL receive a preview listing the layout changes by kind, each entity and connection attribute reset with old and new value, the soft deletions and restorations, the other readable diagrams showing an entity concerned, and every skipped item with its reason. It SHALL change nothing and carry the diagram version and a digest of the plan.

Trace: US-166 AC6, ADR-052, owner decision 2026-12-18, design D5

#### Scenario: Listed

- **WHEN** Kurt chooses "Restore…" on the checkpoint of AC6
- **THEN** the dialog lists the layout changes, "CRM System: name CRM Platform → CRM System", "Billing: deleted", the diagram "Sales landscape" that shows "CRM System", and "Status of CRM System – changed outside this diagram, not reset"

#### Scenario: Stale diagram version

- **GIVEN** Kurt has the preview open, and Michael then moves a shape
- **WHEN** Kurt confirms the restore with the diagram version of his preview
- **THEN** the response is 412, nothing changes, and the dialog shows the new preview with "The diagram changed – check the preview again."

#### Scenario: Plan changed meanwhile

- **GIVEN** Kurt has the preview open, and Franz then changes "Owner" of "ERP" in the catalog, which the preview resets
- **WHEN** Kurt confirms the restore
- **THEN** the response is 409 `restore-preview-outdated`, nothing changes, and the dialog shows the new preview with the same notice

#### Scenario: Without a version

- **WHEN** Kurt confirms a restore without `If-Match`
- **THEN** the response is 428 and nothing changes

### Requirement: Apply a restore

A person with `entity:write` SHALL restore a state in one transaction as operations of that person through the checks of the operation path, logged, as new versions of the person, audited as `diagram.state-restored` and sent to every participant, keeping the earlier versions. A restore of more than 5,000 operations SHALL be refused with 422; a restore SHALL NOT be undone.

Trace: US-166 AC7, AC8, REQ-204 AC2, REQ-199, REQ-203, design D4, D5

#### Scenario: Live for all

- **GIVEN** Michael and Franz have the diagram open
- **WHEN** Kurt restores the checkpoint
- **THEN** Michael and Franz see the state of the checkpoint without reloading, and the history shows the restore as a new version by Kurt above the versions of Michael and Franz

#### Scenario: Audited

- **WHEN** Kurt restores the checkpoint
- **THEN** the audit trail holds `diagram.state-restored` with the diagram, the checkpoint, the position, the number of operations and the skipped items, and the events of each entity write and layout operation

#### Scenario: Size boundary

- **WHEN** Kurt restores a state that needs 5,000 operations, and another that needs 5,001
- **THEN** the first is restored, and the second is answered with 422 `restore-too-large` and changes nothing

#### Scenario: Refused by the operation path

- **WHEN** an operation of a restore is refused by a check the planner did not foresee
- **THEN** the response is 422 `restore-failed` naming the target, nothing changes, and no participant receives `restored`

#### Scenario: Without permission

- **WHEN** Anna, a reader, the local system admin account or a service account requests a preview or a restore
- **THEN** the response is 403

#### Scenario: Undo

- **WHEN** Kurt restores a checkpoint and presses Ctrl+Z, or sends the undo of a restore operation or of an own operation from before the restore
- **THEN** nothing is undone, the server answers `not-undoable`, and Kurt sees "This change cannot be undone."

#### Scenario: Offline participant

- **GIVEN** Michael moved "ERP" offline, and Kurt then restored a checkpoint in which "ERP" stands elsewhere
- **WHEN** Michael reconnects
- **THEN** Kurt's position of "ERP" stays, and Michael's move is listed in "Changes not applied"

### Requirement: Complete operation log

Every operation through a diagram SHALL be logged with the old value of every attribute it writes, the full old state of a removed element and of everything its removal takes along, and the time of a repository deletion, also for `saveDiagramView`. The state at every position of a diagram SHALL be readable.

Trace: US-166 AC4, AC5, REQ-199, REQ-204 AC2, AC3, design D2, D7, owner decision 2026-12-27

#### Scenario: Reconstructed at every position

- **GIVEN** a recorded sequence of 30 operations of the session and of `saveDiagramView`: shapes, nested shapes, edges, hierarchy lines, notes, note links, entity renames, parent changes, creations and deletions
- **WHEN** the state is reconstructed at each of its positions
- **THEN** it equals the view read at that position

#### Scenario: Removal through a save

- **WHEN** an agent removes a container with a nested shape, an edge and a hierarchy line through `saveDiagramView`, and Anna compares the state before it
- **THEN** the comparison lists the four elements as removed with their earlier geometry

#### Scenario: Every state offered

- **GIVEN** a diagram whose first version Franz created and that has a checkpoint after it
- **WHEN** Anna opens the history and compares the first version
- **THEN** every version and the checkpoint offer "Compare", and the comparison lists the differences since the end of Franz's version
