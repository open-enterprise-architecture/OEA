## MODIFIED Requirements

### Requirement: Canvas editor

The diagram page SHALL show the canvas (SCR-021) with pan and zoom. Holders of `entity:write` SHALL get the palette of the viewpoint and "Add existing"; new shapes SHALL get the default size. Every change SHALL be sent as an operation when its gesture ends, without "Save". A lost connection SHALL make it read-only and, after the reconnect, name the changes not saved. Readers SHALL see it read-only.

Trace: US-074 AC1, AC2, US-162 AC1, AC10, UC-10 steps 1–2, 9, SCR-021

#### Scenario: Place a new entity

- **GIVEN** the viewpoint stores 120 × 40 pt for "Application Component" and nothing for "Business Process"
- **WHEN** Anna drags both from the palette and names them
- **THEN** the shapes are 120 × 40 pt and 90 × 30 pt, and both entities are saved without "Save"

#### Scenario: Add an existing entity

- **WHEN** Anna chooses "Add existing", searches "SAP" and picks "SAP ERP"
- **THEN** a shape of "SAP ERP" appears with the default size of its metatype and is saved

#### Scenario: Gesture

- **WHEN** Anna drags "SAP ERP" across the canvas and drops it at (300, 80)
- **THEN** one operation with the position (300, 80) is sent

#### Scenario: Unsaved changes

- **WHEN** Anna moves a shape and leaves the page right after the drop
- **THEN** the editor does not ask, because the move was sent when the gesture ended

#### Scenario: Conflict on save

- **WHEN** Kurt moved "SAP ERP" while Anna renamed it
- **THEN** no dialog about a diagram changed by someone else appears; both changes are applied

#### Scenario: Rejected new entity

- **WHEN** the server rejects Anna's new entity because its metatype was removed from the viewpoint meanwhile
- **THEN** the shape is taken back and the editor names the reason

#### Scenario: Connection lost

- **GIVEN** Franz moved "ERP" and the connection dropped before the server confirmed it
- **WHEN** the connection returns
- **THEN** the canvas shows the saved state of the diagram and says "1 change was not saved." naming "ERP"

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, opens "Order to Cash"
- **THEN** he sees the shapes, can pan and zoom, and has no palette, no "Add existing" and cannot move shapes

### Requirement: Delete from repository on the canvas

A shape or edge of a stored entity SHALL offer "Delete from repository", in its context menu and with Ctrl+Delete, to holders of `entity:delete`. It SHALL show the deletion preview – children, connections and active solutions – ask for confirmation, delete the entity as an operation of the session, and remove the shapes and edges of every deleted entity for every participant.

Trace: REQ-146, US-074, US-162, owner decisions 2026-11-19 and 2026-11-20

#### Scenario: Deleted from the canvas

- **WHEN** Kurt chooses "Delete from repository" on the shape of "ERP" and confirms the warning "3 children, 4 connections, 1 active solution"
- **THEN** "ERP" and its cascade are deleted, and their shapes and edges disappear from the canvas of every participant

#### Scenario: Without entity:delete

- **WHEN** Anna, without `entity:delete`, opens the menu of a shape
- **THEN** it has no "Delete from repository"

#### Scenario: Changed meanwhile

- **GIVEN** someone changed "ERP" after Kurt opened the confirmation
- **WHEN** Kurt confirms
- **THEN** the dialog says that "ERP" was changed, offers to read the preview again, and nothing is deleted

#### Scenario: Restored later

- **GIVEN** "ERP" was deleted from the canvas of "Order to Cash"
- **WHEN** "ERP" is restored and Anna opens "Order to Cash"
- **THEN** its shapes and edges show again

### Requirement: Audit of the layout

A layout saved through `saveDiagramView` SHALL be audited as `diagram.layout-saved` with the diagram ID, the version, the numbers of added, changed and removed shapes and edges and of created entities and connections; each new entity and connection SHALL be audited as `entity.created`. A rejected save SHALL NOT be audited. Operations of the session SHALL be audited per operation instead.

Trace: ADR-033, business object Diagram, US-074 AC8, US-162, collaboration-editing

#### Scenario: Save audited

- **WHEN** an API call adds two shapes and removes one with `saveDiagramView`
- **THEN** `diagram.layout-saved` is audited with 2 added and 1 removed

#### Scenario: Edges audited

- **WHEN** an API call draws one new connection and removes one edge with `saveDiagramView`
- **THEN** `diagram.layout-saved` is audited with 1 edge added, 1 edge removed and 1 connection created, and the connection is audited as `entity.created`

#### Scenario: Canvas audited per operation

- **WHEN** Anna adds two shapes on the canvas
- **THEN** `diagram.operation-applied` is audited twice, and `diagram.layout-saved` is not audited
