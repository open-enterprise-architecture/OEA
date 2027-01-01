---
id: REQ-122
title: Connection Routing Modes (Curved, Straight, Orthogonal)
type: functional
priority: must
status: realized
version: 0.4.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-05
  business_objects:
    - viewpoint
    - entity
  stakeholders:
    - SH-03
    - SH-04
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-122: Connection Routing Modes (Curved, Straight, Orthogonal)

## Statement

The system MUST offer three routing modes for every connection on the canvas, selectable individually per connection:

| Mode | Path | Grid relation |
|---|---|---|
| **Curved** | smooth curve through the bend points; no handles | does **not** follow the grid |
| **Straight** | Direct line from the source through the bend points to the target | does not necessarily follow the grid |
| **Right-angled** (orthogonal) | Exclusively 90° angles; the simple way, other shapes in the way are not avoided | follows the **grid** |

The routing mode MUST be changeable via the context menu of the connection (right-click) or a toolbar when a connection is selected. The default routing mode for new connections MUST be configurable in the viewpoint ("Course of new connections": Right-angled, Straight or Curved). Where two lines cross, the upper one makes a small arc over the lower one.

## Rationale

Different diagram types require different connection routing: ArchiMate diagrams prefer orthogonal connections; informal sketches benefit from Bézier curves; simple relationship diagrams get by with straight lines. Without these three modes, users must fall back on external diagramming tools.

## Acceptance Criteria

**AC1** (Curved mode):

- When: routing mode = Curved
- Then: the connection is rendered as a smooth curve through its bend points (owner decision 2026-12-27: automatically soft, no curve handles); the line follows no grid

**AC2** (Orthogonal mode):

- When: routing mode = Orthogonal
- Then: the connection makes exclusively 90° bends; all segments run horizontally or vertically; bend points lie on grid points (REQ-121); the line takes the simple way and does not avoid other shapes (owner decision 2026-12-27)

**AC3** (Mode switch):

- When: the user changes the routing mode of an existing connection
- Then: the connection is re-rendered immediately; existing anchor points (REQ-123) are retained and applied to the new routing (rounded to the grid if applicable when switching to Orthogonal)

**AC4** (Viewpoint default):

- When: a new connection is dragged onto the canvas
- Then: the routing mode corresponds to the default configured in the viewpoint; a viewpoint always has one, Orthogonal unless another is chosen

**AC5** (Anchor points in the modes, taken over from REQ-123 AC4):

- When: connection mode = Curved and an anchor point is set
- Then: the curve runs through the anchor point
- When: connection mode = Orthogonal and an anchor point is set
- Then: segments run at right angles to the anchor point; the anchor point lies on a grid intersection

**AC6** (Crossings, owner decision 2026-12-27):

- When: two lines cross
- Then: the upper line (the one with the greater ID, the same for everybody) makes a small arc over the lower one; two curved lines make none; a hierarchy line makes none

**AC7** (Two persons):

- When: one person changes the course while another moves a bend point of the same line
- Then: both changes are kept

**AC8** (Invalid course):

- When: a line is saved through the API with an unknown course or without one
- Then: it is rejected, and nothing changes

## Dependencies

- **Prerequisites**: REQ-121 (grid for orthogonal mode), REQ-123 (anchor points)
- **Consequences**: –

## Implementation Notes

- Own geometry in `frontend/src/features/diagram/state/routing.ts` (pure functions in pt); the course is stored per edge as `routing` (`straight`, `curved`, `orthogonal`), the default per viewpoint as `defaultRouting`
- Right-angled: the corners between the bend points are computed, never stored; switching to Orthogonal moves the bend points to the nearest grid point
- Curved: centripetal Catmull-Rom through the points, drawn as cubic Béziers

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-27 | fullstack-engineer | AC5 takes over the behavior of anchor points in the modes from REQ-123 AC4 (OpenSpec change `us-123-bend-points`); the viewpoint default stays AC4 |
| 0.3.0 | 2026-12-27 | fullstack-engineer | Owner decisions of OpenSpec change `us-122-connection-routing`: curves automatically soft without handles, right-angled lines take the simple way, AC6 arcs at crossings, a viewpoint always has a default course |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
