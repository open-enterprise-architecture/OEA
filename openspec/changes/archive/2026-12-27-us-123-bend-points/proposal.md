# Proposal

## Why

Second change of S25. Connections can have bend points since `us-074-diagram-connections`, but they lie at any fraction of a point, are set by a double click that is hard to find, cannot be reached with the keyboard, and dragging one sends every intermediate place to the server, each with its own undo step. After US-121 the shapes lie on the grid, so that a line bent by eye never runs quite parallel to them.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-05: Describe the architecture vision](../../../../requirements/use-cases/UC-05-describe-architecture-vision.md) |
| User Story | [US-123: Set and move anchor points on connections](../../../../requirements/user-stories/US-123-connection-anchor-points.md) |
| Requirements | [REQ-123](../../../../requirements/req/REQ-123-connection-anchor-points.md), [REQ-121](../../../../requirements/req/REQ-121-canvas-grid.md), [REQ-130](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-007](../../../../adrs/ADR-007-canvas-library.md) (Vue Flow) |
| Sprint / Milestone | S25 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Set:** a click on the selected line sets a bend point on the nearest grid point; the first click on a line only selects it (D2).
- **Remove:** a click on a bend point removes it, as does "Remove bend point" in its context menu (D2, D4).
- **Move:** dragging a bend point moves it from grid point to grid point; the change is sent once, on release, and is one undo step (D3).
- **Keyboard:** bend points are reached with Tab, moved with the arrow keys and removed with Delete; "Add bend point" in the context menu of the line sets one without a mouse (D4).
- **Existing diagrams:** a bend point off the grid stays where it is until it is moved (D1).
- **Fix:** the name of a connection and the number of its n-connections are drawn in the text colour; so far they had the colour of a border and could hardly be read (D5).
- **Fix:** the context menu opened from the keyboard on a line lies at the line; so far it opened at the corner of the canvas (D4).

No change of the API contract and no migration.

## Capabilities

### Modified Capabilities

- `diagram/diagram-connections` (new requirement "Bend points on the grid")

## Out of Scope

- Curved and right-angled lines, with the behaviour of bend points in them (US-123 AC4, second part of REQ-123 AC4): they come with the routing modes in US-122.
- Bend points that follow when a shape or container is moved.
- A check of the grid by the server (as D6 of `us-121-canvas-grid`).
