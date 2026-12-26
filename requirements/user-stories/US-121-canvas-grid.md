# US-121: Canvas Grid with Guide Lines

**ID**: US-121
**Story Points**: 3
**Status**: done
**Sprint**: S25
**Implementation**: OpenSpec change `us-121-canvas-grid` (owner decisions 2026-12-26)

## Story

As Kurt – Lead Enterprise Architect, I want to see a grid with 4 thin and 1 thick guide line on the diagram canvas that snaps shapes when I place, move or resize them, so that my diagrams are precisely aligned and visually consistent.

## Reference

**Use Case**: [UC-05](../use-cases/UC-05-describe-architecture-vision.md)
**Persona**: Kurt – Lead Enterprise Architect (SH-03)
**Requirements**: [REQ-121](../req/REQ-121-canvas-grid.md)

## Acceptance Criteria

**AC1** (Grid visible):

- When: a person who may edit the diagram opens the canvas
- Then: grid with pattern 4 thin + 1 thick line (every 5 pt and every 25 pt) visible; thick line clearly distinguishable; readers see no grid

**AC2** (Snapping):

- When: a shape is placed, moved or resized on the canvas
- Then: its position and size end on the grid of 5 pt; free positioning is not possible; shapes of a diagram saved before stay where they are until they are moved or resized

**AC3** (Show/hide):

- When: `G` pressed or toolbar button clicked
- Then: grid lines hidden; snapping remains active

## Definition of Done

- [x] AC1–AC3 fulfilled
- [x] Tests present
- [x] Code review; linter green; entered in trace matrix
