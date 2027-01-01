---
id: REQ-121
title: Canvas Grid with Orientation Lines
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
  stakeholders:
    - SH-03
    - SH-04
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-121: Canvas Grid with Orientation Lines

## Statement

The diagram canvas MUST display a visible grid of **thin lines every 5 pt** with a **thicker orientation line every 25 pt** (4 thin lines between two thicker ones), following pan and zoom; lines closer than 4 px are left out. Shapes that are placed, moved or resized on the canvas MUST end on the grid of 5 pt. The grid MUST be showable and hideable via a toolbar button or the keyboard shortcut `G`; snapping remains active even when the grid is hidden. The grid is shown to persons who may edit the diagram; readers, comparisons, embedded diagrams and the web portal show none.

## Rationale

A grid with visual orientation (thin/thick rhythm) considerably facilitates the precise alignment of entities. Without snapping, irregular spacing arises, which makes diagrams unreadable and leads to artifacts in automatically generated export formats.

## Acceptance Criteria

**AC1** (Grid display):

- When: a person who may edit the diagram opens the canvas
- Then: grid visible with a pattern of 4 thin + 1 thick line (5 pt and 25 pt); the thicker line has a clearly higher visual contrast than the thin ones; lines closer than 4 px are left out (thin lines below a zoom of 0.6, thick lines below 0.12); a reader sees no grid

**AC2** (Shape snapping):

- When: a shape is placed, moved or resized on the canvas, with the mouse or the keyboard
- Then: its top left corner and, for a resize, all its edges (of a pool or lane the edge that is moved) end on the grid of 5 pt; an arrow key moves the shape to the next grid line, with Shift to the next thick line; opening a diagram, a press without a movement, undo and the changes of others snap nothing, so a diagram saved earlier keeps its shapes where they are until one is moved or resized

**AC3** (Show/hide grid):

- When: the user presses `G` (with the focus on the canvas, not while typing) or clicks the toolbar button "Grid"
- Then: grid lines are no longer visible and the choice is kept on the device; snapping remains active

**AC4** (Nested shapes):

- When: a container is moved to the grid
- Then: the shapes in it keep their place within it, also off the grid

## Dependencies

- **Prerequisites**: UC-05 canvas available
- **Consequences**: REQ-122 (orthogonal routing uses grid units), REQ-123 (anchor points snap to the grid)

## Implementation Notes

- Grid unit: 5 pt (20/3 px at 100% zoom, as the canvas works in pt and draws in px; 1 pt = 4/3 px); the thick line every 25 pt; scales with the zoom factor
- Lines as one SVG pattern behind the shapes that follows pan and zoom, with the colours of the theme (design D2 of `us-121-canvas-grid`)
- The library snaps only the own drag of a shape (set between `node-drag-start` and `node-drag-stop`), not permanently with `:snap-to-grid`, because that would also snap every node when it is mounted and every converted point; the drop, the resize and the keyboard are snapped in pt by the canvas (D3, D4)
- The server accepts positions as before: it does not check the grid, so that existing diagrams and offline changes stay valid (D6)
- Sticky notes and comment markers are no shapes of entities and keep free positions; bend points on the grid belong to US-123

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-26 | fullstack-engineer | Grid of 5 pt with a thick line every 25 pt, shown to persons who may edit; shapes snap when placed, moved or resized, existing diagrams only when a shape is moved or resized (owner decisions 2026-12-26, OpenSpec change `us-121-canvas-grid`); implementation notes replaced |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
