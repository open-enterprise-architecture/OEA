---
id: REQ-207
title: One main window frame for every view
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
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-020
supersedes: []
superseded_by: []
---

# REQ-207: One main window frame for every view

## Statement

The client SHOULD show every view in one frame with a menu bar at the top, the explorer on the left, the work area in the middle and the properties panel on the right.

## Rationale

Navigation, content and details at a different place in every view cost orientation; architects switch views many times an hour (UC-25).

## Context

Pages for login, setup and a required password or second factor show without panels, because nothing may be read there yet. The portal follows with REQ-219.

## Type-Specific Fields

### For type=functional

**Trigger**: a page of the client is opened

**Input**: the session with its permissions

**Output / Behavior**: the four areas are at the same place; each scrolls on its own

**Error cases**: without `entity:read` neither explorer nor properties panel is shown

## Acceptance Criteria

**AC1** (Same place):

- Given: Kurt is logged in with `entity:read`
- When: he opens a catalog, a diagram and a solution one after the other
- Then: the four areas stay at the same place

**AC2** (Narrow window):

- Given: the window is 1,023 px wide
- When: Kurt opens a side panel
- Then: it lies over the work area, and no content is cut off; at 1,024 px the panels stand beside the work area

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes
- Implementation: OpenSpec change `us-170-main-window` (owner decisions 2026-12-23): frontend specs `frame.spec.ts`, `menu.spec.ts`, `MainWindow.spec.ts`, `AppHeader.spec.ts`, `panelLayout.spec.ts`, `PanelResizer.spec.ts`, `selection.spec.ts`, `EntityName.selection.spec.ts`, `explorerSelection.spec.ts`, `EntityProperties.spec.ts`, `ObjectProperties.spec.ts`, `EntityHistoryPage.spec.ts`, `EntityHistoryView.spec.ts`, `ProposedEntityHistoryPage.spec.ts`, `DiagramCanvasProperties.spec.ts`, `noSelection.spec.ts`, `containerQueries.spec.ts`, `featureBoundaries.spec.ts`; story tests `SCR-010-main-window.stories.ts`, `SCR-026-change-history.stories.ts`, `SCR-055-navigation-sidebar.stories.ts`, `SCR-021-diagram-editor.stories.ts`

## Dependencies

- **Prerequisites**: REQ-138 (explorer)
- **Downstream effects**: US-170; REQ-208 to REQ-217 build on the frame

## Risks of Non-Fulfillment

- Every new view brings its own arrangement, and later changes have to adapt each one (medium)

## Trade-offs

- Two panels take width from wide tables; they can be collapsed (REQ-208)

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
