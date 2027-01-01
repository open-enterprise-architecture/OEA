---
id: REQ-211
title: Properties panel shows the last selection
type: functional
priority: should
status: realized
version: 0.1.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-25
  business_objects:
    - entity
    - diagram
    - catalog
    - dashboard
    - solution
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-020
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-211: Properties panel shows the last selection

## Statement

The properties panel SHOULD show the current state of what was clicked last: an entity, a diagram, a catalog or a dashboard. It MUST NOT show a value the reader may not read.

## Rationale

The current state stays in view while the work area shows a list, a diagram or the history.

## Context

An entity of a solution shows its state in the solution. The panel is labelled "Current state" or with the solution, so it is not confused with an earlier version in the work area.

## Type-Specific Fields

### For type=functional

**Trigger**: the selection changes, or the shown object is changed by others

**Input**: the selected object

**Output / Behavior**: name, type, description, values; a restricted value as "Restricted"; changes of others appear without a reload

**Error cases**: a deleted or unreadable object shows as not available; without a selection the panel says so

## Acceptance Criteria

**AC1** (Last click counts):

- Given: "SAP ERP" is selected
- When: Kurt clicks the diagram "Order to Cash"
- Then: the panel shows the diagram

**AC2** (Two quick clicks):

- Given: the answer for the first entity arrives last
- When: Kurt clicked "SAP ERP" and then "CRM Cloud"
- Then: the panel shows "CRM Cloud"

**AC3** (Restricted):

- Given: Franz may not read "Cost"
- When: he selects "SAP ERP"
- Then: "Cost" shows as "Restricted", without its value

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes
- Implementation: OpenSpec change `us-170-main-window` (owner decisions 2026-12-23): frontend specs `frame.spec.ts`, `menu.spec.ts`, `MainWindow.spec.ts`, `AppHeader.spec.ts`, `panelLayout.spec.ts`, `PanelResizer.spec.ts`, `selection.spec.ts`, `EntityName.selection.spec.ts`, `explorerSelection.spec.ts`, `EntityProperties.spec.ts`, `ObjectProperties.spec.ts`, `EntityHistoryPage.spec.ts`, `EntityHistoryView.spec.ts`, `ProposedEntityHistoryPage.spec.ts`, `DiagramCanvasProperties.spec.ts`, `noSelection.spec.ts`, `containerQueries.spec.ts`, `featureBoundaries.spec.ts`; story tests `SCR-010-main-window.stories.ts`, `SCR-026-change-history.stories.ts`, `SCR-055-navigation-sidebar.stories.ts`, `SCR-021-diagram-editor.stories.ts`

## Dependencies

- **Prerequisites**: REQ-210, REQ-160 (visibility on every channel), REQ-198 (live changes)
- **Downstream effects**: US-170; REQ-215 (editing in the panel)

## Risks of Non-Fulfillment

- Values are read in modals that cover the work (medium)

## Trade-offs

- Each selection reads the entity; a collapsed panel reads nothing

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
