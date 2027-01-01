---
id: REQ-208
title: Side panels collapse and change their width
type: functional
priority: should
status: realized
version: 0.2.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-25
  business_objects: []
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

# REQ-208: Side panels collapse and change their width

## Statement

The client SHOULD let a person collapse and expand the explorer and the properties panel and change their width by mouse and keyboard, and SHOULD keep both on the device.

## Rationale

The space needed differs by task: a wide diagram needs the work area, a long name the explorer (owner request).

## Context

Widths are a matter of the screen, not of the person; they are therefore kept per device and not in the database.

## Type-Specific Fields

### For type=functional

**Trigger**: a collapse button, or a drag of the inner edge, or arrow keys on it

**Input**: the new width or state

**Output / Behavior**: explorer 200 to 480 px, properties 260 to 560 px, work area at least 480 px; a double click on the edge restores 288 and 320 px

**Error cases**: damaged or missing stored values fall back to the default

## Acceptance Criteria

**AC1** (Collapse):

- Given: both panels are expanded
- When: Kurt collapses the explorer
- Then: a narrow strip with the button to expand it remains, and the work area takes the space

**AC2** (Limits):

- Given: the explorer is 288 px wide
- When: Kurt drags its edge to 150 px and then to 600 px
- Then: it is 200 px and then 480 px wide

**AC3** (Kept):

- Given: Kurt changed a width and collapsed a panel
- When: he opens the client again on this device
- Then: both are as he left them

**AC4** (Properties panel and work area):

- Then: the properties panel is 260 to 560 px wide, and the work area is never narrower than 480 px

**AC5** (Keyboard):

- Given: the edge has the focus
- When: an arrow key is pressed
- Then: the width changes by 16 px; a double click restores the default

**AC6** (Narrow window):

- Given: the window is narrower than 1,024 px
- When: a panel is opened
- Then: it lies over the work area, one at a time, and closes by button, Escape or a click beside it; the state for wide windows is kept

**AC7** (Log):

- Then: the log under the work area is 120 to 480 px high (default 200 px), and the work area keeps 240 px

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes
- Implementation: OpenSpec change `us-170-main-window` (owner decisions 2026-12-23): frontend specs `frame.spec.ts`, `menu.spec.ts`, `MainWindow.spec.ts`, `AppHeader.spec.ts`, `panelLayout.spec.ts`, `PanelResizer.spec.ts`, `selection.spec.ts`, `EntityName.selection.spec.ts`, `explorerSelection.spec.ts`, `EntityProperties.spec.ts`, `ObjectProperties.spec.ts`, `EntityHistoryPage.spec.ts`, `EntityHistoryView.spec.ts`, `ProposedEntityHistoryPage.spec.ts`, `DiagramCanvasProperties.spec.ts`, `noSelection.spec.ts`, `containerQueries.spec.ts`, `featureBoundaries.spec.ts`; story tests `SCR-010-main-window.stories.ts`, `SCR-026-change-history.stories.ts`, `SCR-055-navigation-sidebar.stories.ts`, `SCR-021-diagram-editor.stories.ts`

## Dependencies

- **Prerequisites**: REQ-207
- **Downstream effects**: US-170; reused by the stencil list (REQ-144) and the log (REQ-222)

## Risks of Non-Fulfillment

- Panels that do not fit the task are felt as a loss of space (medium)

## Trade-offs

- On another device the panels start with the default

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
