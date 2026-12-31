# diagram/diagram-canvas Specification

## Purpose

Defines the canvas of a diagram: reading its view, searching entities to add, saving its layout with new entities atomically, its shapes and their limits, incomplete entities, the audit of the layout and the canvas editor (SCR-021).

## Requirements

### Requirement: Read the diagram view

A principal with `entity:read` SHALL read the view of a diagram: the diagram with its version, its viewpoint with the effective mappings and default sizes, and its shapes in drawing order with shape ID, entity (ID, name, metatype), position and size in pt. Shapes of a deleted entity SHALL be left out and SHALL show again when the entity is restored. A deleted or unknown diagram SHALL answer 404.

Trace: REQ-236, US-074 AC8, BO Diagram (DiagramLayout, BR-DG-02), owner decisions 2026-11-19

#### Scenario: Saved layout

- **GIVEN** "Order to Cash" shows "SAP ERP" at (100, 50) with 90 × 30 pt
- **WHEN** Franz, holding `entity:read`, reads its view
- **THEN** the view has a shape of "SAP ERP" at (100, 50) with 90 × 30 pt

#### Scenario: Deleted entity

- **GIVEN** "Order to Cash" shows "Legacy CRM", which is deleted
- **WHEN** Franz reads its view
- **THEN** the view has no shape of "Legacy CRM"

#### Scenario: Deleted diagram

- **GIVEN** the diagram "Old Process" is deleted
- **WHEN** Franz reads its view, or Anna saves its layout
- **THEN** the response is 404

#### Scenario: Without permission

- **WHEN** a principal without `entity:read` reads the view
- **THEN** the response is 403

### Requirement: Search entities for a diagram

A principal with `entity:read` SHALL search, page by page and ordered by name, the element entities not deleted whose metatype the viewpoint allows, filtered by a name part or, with `match=exact`, the whole name (at most 255 characters, ignoring case, wildcards literal), optionally by one allowed metatype. A metatype not allowed SHALL answer 422; a deleted or unknown diagram 404.

Trace: REQ-236, US-074 AC1, US-171 AC5, UC-10 step 2, owner decisions 2026-11-19

#### Scenario: Search by name

- **GIVEN** the entities "SAP ERP", "SAP BW" and "Salesforce" of allowed metatypes, and "SAP Process" of a metatype the viewpoint does not allow
- **WHEN** Anna searches the entities of "Order to Cash" for "sap"
- **THEN** the page has "SAP BW" and "SAP ERP" in this order, and not "SAP Process"

#### Scenario: Filter limit

- **WHEN** an API call searches with a name part of 255 characters, and then of 256 characters
- **THEN** the first is answered with 200 and the second with 400

#### Scenario: Whole name

- **GIVEN** the applications "SAP", "SAP ERP" and "My SAP"
- **WHEN** Anna searches for the whole name " sap ", and then for a blank whole name
- **THEN** the first page has only "SAP", and the second is empty

### Requirement: Save the diagram layout

A principal with `entity:write` SHALL save the layout of a diagram with `If-Match` and its version in one request: all shapes in drawing order and the new entities created on the canvas. The save SHALL be atomic: the new entities are created with the checks and audit of an entity write, the shapes replace the stored ones, and the version rises; if anything is invalid, nothing SHALL change. 428 without `If-Match`, 412 when stale.

Trace: REQ-236, US-074 AC8, UC-10, owner decisions 2026-11-19

#### Scenario: Layout saved

- **WHEN** Anna moves "SAP ERP" to (300, 80), resizes it to 120 × 40 pt and saves with the current version
- **THEN** the response is 200 with the next version, and reading the view gives the new position and size

#### Scenario: New entity

- **WHEN** Anna places a new "Application Component" named "CRM Cloud" from the palette and saves
- **THEN** the entity "CRM Cloud" exists in the repository with version 1, audited as `entity.created` like a batch create, and the view has its shape

#### Scenario: Atomic

- **WHEN** Anna saves two new entities, one with a metatype the viewpoint does not allow
- **THEN** the response is 422 naming that new entity, no entity is created and the layout is unchanged

#### Scenario: Mandatory property

- **WHEN** Anna saves a new entity of a metatype with a mandatory property without default value
- **THEN** the entity is created without the value and marked as incomplete, and the save succeeds

#### Scenario: Stale version

- **GIVEN** Kurt saved the diagram after Anna opened it
- **WHEN** Anna saves with her version, and then without `If-Match`
- **THEN** the first request gives 412, the second 428, and nothing changes

#### Scenario: Without entity:write

- **WHEN** Franz, holding only `entity:read`, saves a layout
- **THEN** the response is 403, and nothing changes

### Requirement: Shapes of a diagram

A shape SHALL show an element entity whose metatype the viewpoint allows; one entity MAY have several shapes in a diagram. Position SHALL be within ±100 000 pt, width and height 1–10 000 pt, with at most two decimals. A save SHALL carry at most 2000 shapes and 500 new entities. Removing a shape SHALL leave its entity in the repository.

Trace: REQ-236, business object Diagram BR-DG-01, BR-DG-02, owner decisions 2026-11-19

#### Scenario: Entity twice

- **WHEN** Anna places "SAP ERP" twice in "Order to Cash" and saves
- **THEN** the view has two shapes of "SAP ERP"

#### Scenario: Type not allowed

- **WHEN** an API call saves a new shape of an entity whose metatype the viewpoint does not allow
- **THEN** the response is 422 naming the shape, and nothing changes

#### Scenario: Unknown or deleted entity

- **WHEN** an API call saves a shape of an unknown or deleted entity
- **THEN** the response is 422 naming the shape, and nothing changes

#### Scenario: Shape of another diagram

- **WHEN** an API call saves a shape whose ID belongs to another diagram
- **THEN** the response is 422 naming the shape, and nothing changes

#### Scenario: Removed from the diagram

- **WHEN** Anna removes the shape of "SAP ERP" with "Remove from diagram" and saves
- **THEN** the view has no shape of "SAP ERP", and "SAP ERP" stays in the repository

#### Scenario: Limits

- **WHEN** an API call saves widths and heights of 1 and 10 000, positions of −100 000 and 100 000, 2000 shapes and 500 new entities, then a width of 0.99 or 10 000.01, a position of 100 000.01 or −100 000.01, 2001 shapes or 501 new entities
- **THEN** the first save is accepted, and each of the others is rejected with 400, and nothing changes

### Requirement: Incomplete entities

A new entity created on the canvas SHALL be created even when a mandatory property of its metatype has no value. An entity SHALL count as incomplete while a mandatory property of its current metatype has no value; the view SHALL mark its shapes as incomplete and name the missing properties. Other writes of the entity SHALL keep requiring the mandatory values.

Trace: REQ-236, repository/entity-write (necessity of properties), owner decision 2026-11-20

#### Scenario: Created incomplete

- **GIVEN** "Business Process" has the mandatory property "Process Owner" without a default value
- **WHEN** Anna places a new "Business Process" named "Invoice Approval" and saves
- **THEN** "Invoice Approval" exists without "Process Owner", and its shape is marked "Incomplete: Process Owner"

#### Scenario: Completed

- **GIVEN** "Invoice Approval" is incomplete
- **WHEN** a value of "Process Owner" is written for it
- **THEN** its shape is no longer marked as incomplete

#### Scenario: Other writes stay strict

- **GIVEN** "Invoice Approval" is incomplete
- **WHEN** a batch changes its description without a value of "Process Owner"
- **THEN** the batch item is rejected with `MANDATORY_MISSING`, as for every entity

### Requirement: Audit of the layout

A layout saved through `saveDiagramView` SHALL be audited as `diagram.layout-saved` with the diagram ID, the version, the numbers of added, changed and removed shapes and edges and of created entities and connections; each new entity and connection SHALL be audited as `entity.created`. A rejected save SHALL NOT be audited. Operations of the session SHALL be audited per operation instead.

Trace: REQ-236, ADR-033, business object Diagram, US-074 AC8, US-162, collaboration-editing

#### Scenario: Save audited

- **WHEN** an API call adds two shapes and removes one with `saveDiagramView`
- **THEN** `diagram.layout-saved` is audited with 2 added and 1 removed

#### Scenario: Edges audited

- **WHEN** an API call draws one new connection and removes one edge with `saveDiagramView`
- **THEN** `diagram.layout-saved` is audited with 1 edge added, 1 edge removed and 1 connection created, and the connection is audited as `entity.created`

#### Scenario: Canvas audited per operation

- **WHEN** Anna adds two shapes on the canvas
- **THEN** `diagram.operation-applied` is audited twice, and `diagram.layout-saved` is not audited

### Requirement: Canvas editor

The diagram page SHALL show the canvas (SCR-021) with pan and zoom. Holders of `entity:write` SHALL get the stencil list and "Add existing"; new shapes SHALL get the default size. Every change SHALL be sent as an operation when its gesture ends, without "Save". An editor SHALL keep editing when the connection is lost. Readers SHALL see it read-only.

Trace: REQ-236, US-074 AC1, AC2, US-171 AC1, US-162 AC1, AC10, US-164 AC1, AC2, UC-10 steps 1–2, 9, SCR-021

#### Scenario: Place a new entity

- **GIVEN** the viewpoint stores 120 × 40 pt for "Application Component" and nothing for "Business Process"
- **WHEN** Anna drags both from the stencil list and enters their names in the pop-up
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
- **THEN** the move of "ERP" is merged as a change made offline, and nobody else changed "ERP" meanwhile, so it is saved

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, opens "Order to Cash"
- **THEN** he sees the shapes, can pan and zoom, and has no stencil list, no "Add existing" and cannot move shapes

### Requirement: Delete from repository on the canvas

A shape or edge of a stored entity SHALL offer "Delete from repository", in its context menu and with Ctrl+Delete, to holders of `entity:delete`. It SHALL show the deletion preview – children, connections and active solutions – ask for confirmation, delete the entity as an operation of the session, and remove the shapes and edges of every deleted entity for every participant.

Trace: REQ-236, REQ-146, US-074, US-162, owner decisions 2026-11-19 and 2026-11-20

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

### Requirement: Notes in the diagram view

Reading the view of a diagram SHALL return its notes in drawing order with ID, text, colour, position, size, drawing order, `hiddenInExport`, the linked shapes that are shown, creator and last editor. Saving the layout with `saveDiagramView` SHALL keep the notes and remove the links to the shapes it removes; notes SHALL NOT count toward its 2000 shapes.

Trace: REQ-236, US-165 AC1 to AC3, REQ-200, design D1, D2

#### Scenario: Notes read

- **GIVEN** "CRM migration – target state" has a blue note linked to "ERP"
- **WHEN** Anna, holding `entity:read`, reads its view
- **THEN** the view has the note in blue with the link to the shape of "ERP"

#### Scenario: Layout saved through the API

- **GIVEN** a note is linked to "Legacy CRM"
- **WHEN** an agent saves the layout without the shape of "Legacy CRM"
- **THEN** the note remains without the link

### Requirement: Latency of the entity search

With 10,000 active entities of one allowed metatype, the 95th percentile of the response time of the search for a name part, restricted to that metatype with a page of 8, SHALL stay below 300 ms, verified by an automated measurement in CI.

Trace: REQ-236, REQ-145 AC3, US-171 AC3, design D1

#### Scenario: Search of the pop-up

- **WHEN** 20 searches for "auth" among the applications run on 10,000 applications
- **THEN** the 95th percentile of their response time is below 300 ms

### Requirement: Grid of the canvas

The canvas SHALL show holders of `entity:write` a grid of thin lines every 5 pt and a clearly stronger line every 25 pt, following pan and zoom; lines closer than 4 px SHALL be left out. The button "Grid" and the key `G` SHALL hide and show it, and the choice SHALL be kept on the device. Readers, comparisons, embedded diagrams and the web portal SHALL show no grid.

Trace: REQ-236, US-121 AC1, AC3, REQ-121 AC1, AC3, SCR-021, owner decision 2026-12-26

#### Scenario: Grid visible

- **WHEN** Anna, holding `entity:write`, opens "Order to Cash" for the first time
- **THEN** the grid is shown with 4 thin lines between two stronger ones

#### Scenario: Hide and show

- **WHEN** Anna presses `G` with the focus on the canvas and opens another diagram afterwards
- **THEN** no lines are shown in either diagram, the button "Grid" is not pressed, and pressing `G` again shows them

#### Scenario: Typing the letter

- **WHEN** Anna types "Gateway" as the name of a shape, or presses Ctrl+G on the canvas
- **THEN** the grid stays as it is

#### Scenario: Zoomed out

- **WHEN** Anna zooms to 0.6, then to 0.59
- **THEN** the thin lines are shown at 0.6 and left out at 0.59, while the stronger ones stay

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, opens the diagram and presses `G`
- **THEN** he sees no grid and no button "Grid"

### Requirement: Shapes snap to the grid

Placing or moving a shape SHALL put its top left corner on the grid of 5 pt, and resizing all its edges (of a pool or lane the edge moved), shown or hidden. An arrow key SHALL move the selected shape to the next line, with Shift to the next stronger one. What is nested in a moved shape SHALL keep its place in it. Reading a diagram, a press without movement, undo and changes of others SHALL NOT snap anything.

Trace: REQ-236, US-121 AC2, REQ-121 AC2, owner decision 2026-12-26

#### Scenario: Move by mouse

- **GIVEN** the grid is hidden
- **WHEN** Anna drops "SAP ERP" at (302.4, 82.5), and then at (302.5, 82.4)
- **THEN** it lies at (300, 85), then at (305, 80), and the others see the same place

#### Scenario: Resize

- **GIVEN** "CRM" lies at (12, 13) with 90 × 30 pt
- **WHEN** Anna drags its lower right corner to (118, 61)
- **THEN** it lies at (10, 15) and is 110 × 45 pt

#### Scenario: Resize a lane

- **GIVEN** the pool "Customer" at (0, 0) with the lanes "Sales" of 100 pt height and the empty "Shipping" below it
- **WHEN** Anna drags the lower edge of "Sales" 52 pt down, and then makes "Shipping" 29 pt high
- **THEN** "Sales" is 150 pt high, "Shipping" lies 50 pt lower, and "Shipping" is 30 pt high

#### Scenario: Arrow keys

- **GIVEN** "CRM" lies at (7, 20)
- **WHEN** Anna presses the right arrow key twice, then Shift with the right arrow key
- **THEN** it lies at (10, 20), (15, 20) and (25, 20)

#### Scenario: Place a shape

- **WHEN** Anna drops a stencil with the default size 90 × 30 pt so that its centre is at (100, 51)
- **THEN** the shape lies at (55, 35) and is 90 × 30 pt

#### Scenario: Existing diagram

- **GIVEN** a diagram whose shapes lie off the grid
- **WHEN** Anna opens it, presses a shape and a handle of its size without moving the pointer and leaves the page
- **THEN** no operation is sent and every shape is drawn and kept at its former place

#### Scenario: Container

- **GIVEN** "ERP" at (12, 12) holds "Finance" at (25, 40)
- **WHEN** Anna moves "ERP" to (101, 101)
- **THEN** "ERP" lies at (100, 100) and "Finance" at (113, 128)

#### Scenario: Undo

- **WHEN** Anna moves a shape from (12.34, 7) and chooses "Undo"
- **THEN** it lies at (12.34, 7) again
