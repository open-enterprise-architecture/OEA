---
id: REQ-144
title: Collapsible Shape Palette Panel in Diagram Editor
type: functional
priority: must
status: realized
version: 0.4.1
created: 2026-06-29
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-05
    - UC-12
  business_objects:
    - diagram
    - viewpoint
  business_rules: []
  stakeholders:
    - SH-01
    - SH-03
    - SH-04
    - SH-07
  concept: []
  adrs:
    - ADR-007
    - ADR-008
    - ADR-020
supersedes: []
superseded_by: []
---

# REQ-144: Collapsible Shape Palette Panel in Diagram Editor

## Statement

The system MUST offer a shape palette in the diagram editor, positioned as a standalone panel between the explorer and the diagram canvas. The panel MUST be completely showable and hideable via a toggle button (◀ / ▶). The palette MUST display the available metamodel entities as draggable shape templates, filtered by the currently active viewpoint (REQ-090 viewpoint definition). Entity types that are not allowed for the active viewpoint MUST be hidden. The palette is searchable and part of the work area; it collapses and changes its width like the side panels (REQ-208).

## Rationale

Architects model diagrams by dragging and dropping shapes from a palette. Filtering by viewpoint ensures that only semantically allowed elements can be inserted into a diagram — a core principle of ArchiMate viewpoints (cf. concept §8 viewpoint mechanism). The panel is collapsible to save space on small screens.

## Context

The shape palette is the primary input tool for manual diagram creation:

| Panel | Position | Content |
|---|---|---|
| Explorer | far left | navigation in the model tree |
| Shape palette (this REQ) | between explorer and canvas | draggable shape templates, filtered by viewpoint |
| Canvas | center | diagram drawing area |
| Properties | right | properties of the selected element |

## Type-Specific Fields

### For type=functional

**Inputs**:

| Field | Type | Description |
|---|---|---|
| activeViewpoint | Viewpoint | viewpoint of the diagram |
| collapseState | boolean | true = panel collapsed (only toggle button visible) |

**Processing**:

1. When opening the diagram editor: palette shown by default
2. Active viewpoint → only allowed metamodel types are displayed
3. Every diagram has a viewpoint (REQ-235); without a match in the search the list says so
4. Toggle button (◀/▶) switches between expanded and collapsed
5. Collapsed state: panel reduced to a narrow strip with a toggle icon, as the side panels of the main window (REQ-208)
6. Width and collapsed state are kept per device (REQ-208)
7. A text in the search field restricts the list to the types whose name contains it

**Outputs**:

- The palette shows shape tiles per metamodel type (abbreviation badge + type name + mini preview)
- Drag indicator activates as soon as the user grabs a tile
- On drop onto the canvas: trigger the REQ-145 entity lookup dialog

## Acceptance Criteria

**AC1** (Palette shows only allowed types):

- Given: viewpoint "Application Layer View" allows AC, AS, AI, AF, AP
- When: the diagram editor is opened with this viewpoint
- Then: the palette shows only the 5 allowed types; technology types are hidden

**AC2** (No viewpoint = all types):

- When: a diagram is opened
- Then: the palette follows its viewpoint; a diagram without a viewpoint does not exist

**AC3** (Collapse/expand):

- When: the user clicks the toggle button (◀)
- Then: the panel collapses to a narrow strip; the canvas gains the freed space
- When: the user clicks again (▶)
- Then: the panel expands again to its last width

**AC4** (Persistence of the state):

- When: the user collapses the palette and closes the editor
- Then: the next time it is opened, the palette is still collapsed

**AC5** (Limits):

- When: the edge of the palette is dragged
- Then: its width stays between 160 and 360 px, a double click restores 200 px, and the canvas keeps 280 px; with less than 440 px for both, the palette lies over the canvas

**AC6** (Readers):

- Then: a person without `entity:write`, a comparison and an embedded diagram have no palette

## Implementation Notes

- Implemented by US-171 (OpenSpec change `us-171-stencil-list`) as the stencil list beside the canvas in the diagram editor: 160 to 360 px wide (default 200 px), collapsible to a strip of 40 px, lying over the canvas where the space for list and a canvas of at least 280 px is missing; width and state are kept per device; BPMN diagrams group the types, other notations show one list
- A reader, a comparison and an embedded diagram have no list; while the connection is being restored or changes are merged it is disabled; it works while editing offline

## Dependencies

- Blocked by: UC-05 (diagram editor), REQ-040 (viewpoint mechanism)
- Related: REQ-145 (drag & drop + entity lookup), REQ-146 (delete behavior)
- Prerequisite: REQ-208 (side panels)
- Affects: ADR-007 (canvas library), ADR-020 (explorer navigation model)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-29 | Requirements Engineer | Initial draft |
| 0.2.0 | 2026-12-23 | requirements-engineer | Aligned with the owner request of 2026-12-23 (US-171): hidden instead of grayed out, search, width and state per device |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added; AC2 corrected: every diagram has a viewpoint |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
