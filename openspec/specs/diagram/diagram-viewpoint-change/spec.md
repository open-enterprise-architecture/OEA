# diagram/diagram-viewpoint-change Specification

## Purpose

Changing the viewpoint of an existing diagram, and the conflicts that arise when shown shapes or edges are no longer allowed by the diagram's viewpoint, whether after a viewpoint change, a viewpoint edit or a package re-import; a diagram with conflicts can only be saved once they are removed.

## Requirements

### Requirement: Change the viewpoint of a diagram

A principal with `entity:write` SHALL change the viewpoint of a diagram to another existing viewpoint with `changeDiagramViewpoint`; the change SHALL be saved at once with `If-Match` (428, 412), SHALL raise the version, SHALL keep all shapes, edges and hierarchy lines as they are, SHALL make every participant of its session read the view again, and SHALL be audited as `diagram.viewpoint-changed`.

Trace: REQ-238, US-074, UC-10, US-162, owner decisions 2026-11-19

#### Scenario: Viewpoint changed

- **WHEN** Anna changes "Order to Cash" from "Application Landscape" to "Integration View" with its current version
- **THEN** the response is 200 with the new viewpoint, the next version and the number of conflicts, every shape and edge is kept, `diagram.viewpoint-changed` is audited with the old and new viewpoint and the number of conflicts, and Kurt's open canvas shows the new viewpoint

#### Scenario: Same viewpoint

- **WHEN** Anna changes "Order to Cash" to the viewpoint it already has
- **THEN** nothing changes, the version stays, and nothing is audited

#### Scenario: Viewpoint change rejected

- **WHEN** Anna sends an unknown viewpoint ID, a stale version or none, or Franz without `entity:write` changes the viewpoint, or the diagram is deleted
- **THEN** the response is 422 naming `viewpointId`, 412, 428, 403 or 404, and nothing changes

#### Scenario: Unsaved changes on the canvas

- **GIVEN** an operation of Anna waits for the confirmation of the server
- **WHEN** she wants to choose "Change viewpoint"
- **THEN** the action is offered only once the operation is confirmed or rejected

### Requirement: Conflicts of a diagram

A shown shape or edge whose entity's metatype is not among the allowed types of the diagram's viewpoint (exact metatype, as in the save) SHALL be a conflict, however it arose (a viewpoint change or edit, a package re-import). The view SHALL mark each conflict with `conflict` and carry `conflictCount`. Shapes and edges of deleted entities SHALL NOT be conflicts while hidden.

Trace: REQ-238, US-074, owner decisions 2026-11-19 and 2026-11-26

#### Scenario: Conflict after a viewpoint change

- **GIVEN** "Order to Cash" shows "Customer DB" of "Data Object", which "Integration View" does not allow
- **WHEN** Anna changes the viewpoint to "Integration View" and the canvas reloads
- **THEN** the shape of "Customer DB" is marked as a conflict, and the view carries `conflictCount` 1

#### Scenario: Conflict after a viewpoint edit

- **WHEN** Kurt removes "Data Object" from "Application Landscape"
- **THEN** the shapes of "Data Object" in its diagrams are conflicts

#### Scenario: Conflict resolved by the viewpoint

- **GIVEN** the shape of "Customer DB" is a conflict
- **WHEN** Kurt allows "Data Object" in "Integration View"
- **THEN** the shape is no conflict anymore

#### Scenario: Edge conflict

- **GIVEN** "Order to Cash" shows an edge of "Data Flow"
- **WHEN** Anna changes its viewpoint to one that allows the shown element types but not "Data Flow"
- **THEN** the edge is marked as a conflict, and its shapes are not

#### Scenario: Subtype of an allowed type

- **GIVEN** "Integration View" allows "Application Component" but not its subtype "SaaS Application"
- **WHEN** Anna changes "Order to Cash", which shows a "SaaS Application", to "Integration View"
- **THEN** the shape of the "SaaS Application" is a conflict

### Requirement: Saving only without conflicts

`saveDiagramView` SHALL answer 409 `diagram-conflicts`, after the 422 of the layout and before the 403 of the visibility, naming every conflict of the saved layout, and change nothing. In the session, a diagram with conflicts SHALL accept only removals of shapes and edges and reject other operations with `diagram-conflicts`. The editor SHALL list the conflicts with "Remove from diagram".

Trace: REQ-238, US-074, US-162, owner decisions 2026-11-19, design D3

#### Scenario: Save blocked

- **GIVEN** "Order to Cash" has 2 conflicts
- **WHEN** Anna moves another shape, and an API call saves the layout without any change
- **THEN** the move is rejected with `diagram-conflicts`, the save answers 409 `diagram-conflicts` naming the 2 shapes, and nothing changes

#### Scenario: Layout error first

- **GIVEN** "Order to Cash" has a conflict
- **WHEN** an API call saves it with a new shape of an unknown entity
- **THEN** the response is 422 naming the new shape, not 409

#### Scenario: Conflicts removed

- **GIVEN** "Order to Cash" has 2 conflicts
- **WHEN** Anna chooses "Remove all conflicts" and then moves another shape
- **THEN** both are applied, and the diagram has no conflict

#### Scenario: One conflict left

- **GIVEN** "Order to Cash" has 2 conflicts
- **WHEN** Anna removes one of them, and then moves another shape
- **THEN** the removal is applied, and the move is rejected with `diagram-conflicts` while the other conflict is left

#### Scenario: Conflict of an entity update

- **GIVEN** "Order to Cash" has a conflict
- **WHEN** Anna changes the description of a shown entity in the details panel
- **THEN** the operation is rejected with `diagram-conflicts`, and the entity is unchanged

#### Scenario: Container with a conflict

- **GIVEN** a container shape is a conflict and holds 2 nested shapes of allowed types
- **WHEN** Anna removes the container with "Remove from diagram"
- **THEN** the container and its nested shapes are gone, and the removal is applied

#### Scenario: Read-only reader

- **WHEN** Franz, a reader, opens a diagram with conflicts
- **THEN** he sees the marks and the list of conflicts without actions

### Requirement: Viewpoint change in the editor

The diagram page SHALL offer holders of `entity:write` "Change viewpoint" with the viewpoints to choose from and, before the change, the number of shapes and edges that will become conflicts; after the change the canvas SHALL reload with the new viewpoint, its palette and its default sizes for new shapes.

Trace: REQ-238, US-074, UC-10

#### Scenario: Preview of conflicts

- **WHEN** Anna chooses "Change viewpoint" and selects "Integration View"
- **THEN** the dialog names the 1 shape that will become a conflict before she confirms

#### Scenario: No conflicts

- **WHEN** Anna selects a viewpoint that allows every shown type
- **THEN** the dialog says that no conflicts arise
