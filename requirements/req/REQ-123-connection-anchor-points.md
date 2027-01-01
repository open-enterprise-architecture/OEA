---
id: REQ-123
title: Anchor Points on Connections
type: functional
priority: must
status: realized
version: 0.3.1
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

# REQ-123: Anchor Points on Connections

## Statement

The system MUST allow setting, moving, and removing **anchor points** (waypoints) on connection lines. Anchor points control the path of the connection between the source and target entity. Anchor points MUST **always snap to the grid** (independent of the routing mode of the connection). Anchor points are set by clicking on the selected connection line, moved by drag & drop, and removed by clicking on them or via the context menu; all three are also possible with the keyboard. A drag is sent once, on release.

## Rationale

Without anchor points, connections cannot be routed precisely around entities. Snapping to the grid ensures that a visually consistent, aligned diagram results even with mixed routing modes (Curved, Straight).

## Acceptance Criteria

**AC1** (Set anchor point):

- When: the user clicks on a selected connection
- Then: a new anchor point is set on the nearest grid point and is visible as a handle; the first click on a connection that is not selected only selects it, and a click that moves the pointer by more than 3 px sets nothing

**AC2** (Anchor point always on grid):

- When: an anchor point is moved via drag & drop (any routing mode)
- Then: the anchor point snaps to the nearest grid point; sub-grid positioning is not possible; the change is sent once, on release, and is one undo step; Escape ends the drag and leaves the point where it was; an anchor point written off the grid through the API stays there until it is moved

**AC3** (Remove anchor point):

- When: the user clicks an anchor point or selects "Remove bend point" in its context menu (owner decision 2026-12-27: a click replaces the double click)
- Then: the anchor point is removed; the connection adjusts its path automatically

**AC4** (Keyboard):

- When: an anchor point has the focus (Tab from its connection)
- Then: the arrow keys move it to the next grid line (with Shift to the next thick line), Delete, Enter and Space remove it, and the context menu key opens its menu; "Add bend point" in the menu of a connection sets a point without the mouse

The behavior of anchor points in the routing modes (curved: the Bézier curve through the point with handles on both sides; orthogonal: right angles to the point, on a grid intersection) moved to [REQ-122](./REQ-122-connection-routing-modes.md) AC5 with US-122.

**AC5** (Limit):

- Given: a line has 50 bend points
- When: a 51st is set
- Then: it is refused with a notice

**AC6** (Changed by others):

- When: another person changes the line while a point is dragged
- Then: the drag ends, and the line shows the change of the other person

## Dependencies

- **Prerequisites**: REQ-121 (grid), REQ-122 (routing modes)
- **Consequences**: –

## Implementation Notes

- Anchor points are stored per connection as the points of the edge (`points`, at most 50, in pt, at most ±100 000, two decimals); a point set or moved by a gesture lies on the grid of 5 pt, points that are only read (views, changes of others, undo, replay) are not snapped, and the server does not check the grid (OpenSpec change `us-123-bend-points`)
- A click is a press and a release of the main button on the same line or handle, moved by at most 3 px; only a line that was selected when the pointer went down sets a point; a double click counts once
- A drag keeps its place as a draft of the canvas and changes the model once, on release; handles keep their size on the screen and have a target of 24 px
- Curved and orthogonal routing: see REQ-122 (US-122)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-27 | fullstack-engineer | A click on the selected line sets a point and a click on a point removes it (owner decision 2026-12-27), drag sent once on release, keyboard and context menu as AC4, mode behavior moved to REQ-122 AC5, implementation notes replaced (OpenSpec change `us-123-bend-points`) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
