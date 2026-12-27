# US-123: Set and Move Anchor Points on Connections

**ID**: US-123
**Story Points**: 5
**Status**: done
**Sprint**: S25
**Implementation**: OpenSpec change `us-123-bend-points` (owner decision 2026-12-27)

## Story

As Kurt – Lead Enterprise Architect, I want to set anchor points on connection lines that always snap to the grid, so that I can route connections precisely around other elements without losing alignment.

## Reference

**Use Case**: [UC-05](../use-cases/UC-05-describe-architecture-vision.md)
**Persona**: Kurt – Lead Enterprise Architect (SH-03)
**Requirements**: [REQ-123](../req/REQ-123-connection-anchor-points.md)

## Acceptance Criteria

**AC1** (Set anchor point):

- When: click on a selected connection line (the first click on a line only selects it)
- Then: new anchor point on the nearest grid point; visible as a handle

**AC2** (Snapping always active):

- When: an anchor point is moved via drag & drop
- Then: snaps to the grid; sub-grid positioning not possible (applies to all routing modes); the change is sent once, on release

**AC3** (Remove anchor point):

- When: click on an anchor point (owner decision 2026-12-27) or context menu "Remove bend point"
- Then: anchor point removed; connection adjusts its path

**AC4** (Curved + anchor point):

Moved to [US-122](./US-122-connection-routing-modes.md) (AC5): it needs the routing modes.

## Definition of Done

- [x] AC1–AC3 fulfilled (AC4 moved to US-122)
- [x] Tests present
- [x] Code review; linter green; entered in trace matrix
