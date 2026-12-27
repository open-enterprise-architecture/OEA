# Delta: diagram/diagram-connections

## ADDED Requirements

### Requirement: Bend points on the grid

For holders of `entity:write`, a click on the selected line SHALL set a bend point on the nearest grid point, a click on a bend point SHALL remove it, and dragging SHALL move it on the grid, sent once on release. Keyboard and context menu SHALL offer the same. An edge SHALL have at most 50. Reading a diagram and changes of others SHALL NOT snap bend points.

Trace: US-123 AC1–AC3, REQ-123 AC1–AC3, owner decision 2026-12-27

#### Scenario: Set a bend point

- **GIVEN** the line "SAP ERP → CRM Cloud" is not selected
- **WHEN** Anna clicks it, and then clicks it again at (152.4, 82.5)
- **THEN** the first click only selects the line, and the second sets a bend point at (150, 85)

#### Scenario: Double click

- **WHEN** Anna double-clicks the selected line
- **THEN** it has one new bend point

#### Scenario: Move

- **WHEN** Anna drags a bend point from (150, 85) to (198, 121)
- **THEN** it lies at (200, 120), one change is sent, and one "Undo" returns it to (150, 85)

#### Scenario: Cancelled drag

- **GIVEN** a bend point at (12.34, 7), saved before the grid existed
- **WHEN** Anna opens the diagram, drags the point and presses Escape
- **THEN** it lies at (12.34, 7), and nothing is sent

#### Scenario: Off the grid until moved

- **GIVEN** an edge with a bend point at (12.34, 7)
- **WHEN** Anna sets a second bend point on the edge
- **THEN** the first stays at (12.34, 7)

#### Scenario: Remove

- **WHEN** Anna clicks a bend point, or chooses "Remove bend point" in its context menu
- **THEN** the point is gone, and the line runs directly between its neighbours

#### Scenario: Keyboard

- **GIVEN** the bend point at (152, 85) has the focus
- **WHEN** Anna presses the right arrow key, then Delete
- **THEN** it moves to (155, 85), then is removed, the edge stays in the diagram, and its line has the focus

#### Scenario: Placing a comment

- **GIVEN** Anna places a comment, and the line "SAP ERP → CRM Cloud" is selected
- **WHEN** she clicks the line
- **THEN** the comment is placed at the edge, and no bend point is set

#### Scenario: Limit

- **WHEN** Anna sets the 50th bend point of an edge, then a 51st
- **THEN** the 50th is set, and the 51st is refused with a notice

#### Scenario: Changed by another person

- **WHEN** Anna drags a bend point while Michael removes a bend point of the same edge
- **THEN** her drag ends, and the line shows Michael's change

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, clicks a line twice
- **THEN** it is selected, and no bend point is shown or set
