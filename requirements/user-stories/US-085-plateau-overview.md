# US-085: Plateau Overview by Status

**ID**: US-085
**Story Points**: 3
**Status**: done
**Sprint**: S14
**Implementation**: OpenSpec change `us-084-plateaus` – `listPlateaus` and the screen SCR-065 with the baseline highlighted, the planned plateaus with their date and the realized ones collapsed (AC1, AC2)

## Story

As Kurt – Lead Enterprise Architect, I want to see a structured overview of all plateaus grouped by status, so that I can see at a glance which state is currently in production and which target states are planned.

## Reference

**Use Case**: [UC-11](../use-cases/UC-11-define-plateau-and-go-live.md)
**Persona**: Kurt – Lead Enterprise Architect (SH-03)
**Requirements**: [REQ-085](../req/REQ-085-plateau-overview.md)

## Acceptance Criteria

**AC1** (Grouped display):

- When: I open the plateau overview
- Then: I see the baseline highlighted, targets with `validFrom`, and realized plateaus in a collapsible section

**AC2** (Empty target section):

- When: no target plateaus exist
- Then: the target section shows "No target plateau planned yet"

**AC3** (Order):

- When: I open the overview
- Then: planned plateaus are ordered by date and name, realized ones newest first

## Definition of Done

- [ ] AC1–AC3 fulfilled
- [x] Tests present
- [ ] Code review; linter green; entered in trace matrix
