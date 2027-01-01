# Proposal

## Why

First change of S25. Shapes can be placed at any fraction of a point, so that aligning them by eye is laborious and spacing stays uneven. A grid that shapes snap to makes diagrams even without effort and is the basis for right-angled connections (US-122) and bend points on the grid (US-123).

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-05: Describe the architecture vision](../../../../requirements/use-cases/UC-05-describe-architecture-vision.md), [UC-10: Model business processes](../../../../requirements/use-cases/UC-10-model-business-processes.md) |
| User Story | [US-121: Canvas grid with guide lines](../../../../requirements/user-stories/US-121-canvas-grid.md) |
| Requirements | [REQ-121](../../../../requirements/req/REQ-121-canvas-grid.md), [REQ-130](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-007](../../../../adrs/ADR-007-canvas-library.md) (Vue Flow) |
| Sprint / Milestone | S25 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Grid:** the canvas of persons who may edit shows thin lines every 5 pt and a thicker one every 25 pt (D1, D2).
- **Snapping:** placing, moving and resizing a shape, by mouse or keyboard, ends on the grid (D3, D4); the library snaps only during the own drag, never on opening.
- **Arrow keys:** move a shape to the next grid line, with Shift by 25 pt, instead of by 1 and 10 pt (D4).
- **Show and hide:** the button "Grid" and the key `G`; the choice is kept on the device, snapping stays active (D2).
- **Existing diagrams:** nothing changes by opening them; a shape snaps when it is moved or resized (D5).

No change of the API contract and no migration.

## Capabilities

### Modified Capabilities

- `diagram/diagram-canvas` (new requirements "Grid of the canvas" and "Shapes snap to the grid")

## Out of Scope

- Bend points on the grid (US-123) and the course of connections (US-122).
- Aligning all shapes of an existing diagram at once (owner decision 2026-12-26).
- Sticky notes and comment markers: they are no shapes of entities and keep free positions (assumption in the design).
- A check of the grid by the server (D6).
