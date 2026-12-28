# Delta: diagram/diagram-connections

## ADDED Requirements

### Requirement: Course of a connection

Each edge SHALL have a course: right-angled, straight or curved. A holder of `entity:write` SHALL change it per edge in the context menu and toolbar, keeping the bend points. A right-angled line SHALL have only horizontal and vertical segments, a curve SHALL run smoothly through its bend points. A new edge SHALL take the default course of the viewpoint. A write without a course SHALL be rejected.

Trace: US-122 AC1–AC5, REQ-122 AC1–AC5, owner decisions 2026-12-27

#### Scenario: New connection

- **GIVEN** the viewpoint has the default course "Right-angled"
- **WHEN** Anna draws a connection from "SAP ERP" to "CRM Cloud"
- **THEN** its line is right-angled, and the view returns `routing` `orthogonal`

#### Scenario: Change the course

- **GIVEN** a straight edge with a bend point at (152.4, 82.5)
- **WHEN** Anna chooses "Right-angled" and then "Undo"
- **THEN** the line first runs at right angles through (150, 85), then is straight through (152.4, 82.5) again

#### Scenario: Removal undone

- **WHEN** Anna removes a curved edge with a bend point from the diagram and chooses "Undo"
- **THEN** the edge is back for everybody, curved and with its bend point

#### Scenario: Right-angled without bend points

- **WHEN** a right-angled edge joins two shapes, and a third shape lies between them
- **THEN** the line takes the simple way across the third shape

#### Scenario: Curved

- **WHEN** Anna chooses "Curved" for an edge with two bend points
- **THEN** the line is a smooth curve through both, without further handles

#### Scenario: Changed by two persons

- **WHEN** Anna changes the course while Michael moves a bend point of the same edge
- **THEN** both see the new course and the new place of the point, and each message names only what its sender changed

#### Scenario: Invalid course

- **WHEN** an API call saves an edge with `routing` "zigzag" or without `routing`, or sends `edge.add` without it, or `edge.set` with neither `points` nor `routing`
- **THEN** it is rejected, and nothing changes

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, opens the menu of a line
- **THEN** no course is offered

### Requirement: Lines that cross

Where two lines cross, the upper line SHALL make a small arc over the lower one, for everybody who sees the diagram. If the upper line is curved, the lower one SHALL make it; two curved lines SHALL cross without an arc. No arc SHALL be drawn at an end, a corner or a bend point, or where lines only touch. Hierarchy lines SHALL take no part. Arcs SHALL NOT be stored.

Trace: REQ-122 AC6, owner decision 2026-12-27

#### Scenario: Crossing

- **WHEN** Anna draws a line that crosses another one in the middle of a segment, and Michael opens the diagram
- **THEN** both see one arc at the crossing, on the same line, also after a reload

#### Scenario: Near a corner

- **WHEN** a line crosses the segment of another line 6 pt from its corner, and a third line 5.99 pt from it
- **THEN** the first crossing shows an arc, the second none

#### Scenario: Common end

- **WHEN** two lines start at the same shape and do not cross elsewhere
- **THEN** no arc is shown

#### Scenario: Shape moved

- **WHEN** Anna moves a shape so that two lines no longer cross
- **THEN** the arc is gone
