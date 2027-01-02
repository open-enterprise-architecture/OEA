---
id: REQ-210
title: Select with one click, open with a double click
type: functional
priority: should
status: realized
version: 0.2.2
created: 2026-12-23
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-25
  business_objects:
    - entity
    - solution
    - catalog
    - diagram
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

# REQ-210: Select with one click, open with a double click

## Statement

The client SHOULD select an entity on a single click without changing the work area, and SHOULD open its change history in the work area on a double click or Enter.

## Rationale

Looking at an entity must not cost the place in a catalog or diagram; opening is a deliberate step.

## Context

Catalogs, diagrams and dashboards open and are selected with one click. Names in dialogs keep the meaning of the dialog. In a catalog whose cells the person can edit, Enter edits the cell ([REQ-244](REQ-244-edit-in-catalog-table.md)); the double click opens the history there too.

## Type-Specific Fields

### For type=functional

**Trigger**: a click, double click, Space or Enter on an entity name

**Input**: the entity, with its solution if it is shown in one

**Output / Behavior**: click or Space: selected; double click or Enter: selected and its history opened

**Error cases**: an entity that is not readable shows as not available

## Acceptance Criteria

**AC1** (Select):

- Given: a catalog is open
- When: Kurt clicks "SAP ERP"
- Then: the properties panel shows "SAP ERP", and page, filter and scroll position of the catalog stay

**AC2** (Open):

- Given: a catalog is open
- When: Kurt double-clicks "SAP ERP"
- Then: its change history opens in the work area, and the properties panel shows its current state

**AC3** (Only navigate):

- Given: "SAP ERP" is selected
- When: Kurt opens another page from the menu
- Then: "SAP ERP" stays selected

**AC4** (Names elsewhere):

- When: a name in a dialog or in the properties panel is clicked
- Then: the selection does not change

**AC5** (Two quick clicks):

- Given: two entities are clicked one after the other
- When: the answer for the first arrives last
- Then: the panel shows the second

**AC6** (End of the selection):

- Then: a logout or the login of another person clears the selection; the end of a session does not

**AC7** (Collapsed panel):

- Given: the properties panel is collapsed
- When: an entity is clicked
- Then: nothing is read until the panel is expanded

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes
- Implementation: OpenSpec change `us-170-main-window` (owner decisions 2026-12-23): frontend specs `frame.spec.ts`, `menu.spec.ts`, `MainWindow.spec.ts`, `AppHeader.spec.ts`, `panelLayout.spec.ts`, `PanelResizer.spec.ts`, `selection.spec.ts`, `EntityName.selection.spec.ts`, `explorerSelection.spec.ts`, `EntityProperties.spec.ts`, `ObjectProperties.spec.ts`, `EntityHistoryPage.spec.ts`, `EntityHistoryView.spec.ts`, `ProposedEntityHistoryPage.spec.ts`, `DiagramCanvasProperties.spec.ts`, `noSelection.spec.ts`, `containerQueries.spec.ts`, `featureBoundaries.spec.ts`; story tests `SCR-010-main-window.stories.ts`, `SCR-026-change-history.stories.ts`, `SCR-055-navigation-sidebar.stories.ts`, `SCR-021-diagram-editor.stories.ts`

## Dependencies

- **Prerequisites**: REQ-207, REQ-098 (history)
- **Downstream effects**: US-170; REQ-211, REQ-212, REQ-213

## Risks of Non-Fulfillment

- Every look at an entity leaves the current view (high)

## Trade-offs

- The history is no longer reached by one click in the explorer

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
| 0.2.2 | 2027-01-02 | Change us-190-edit-rows-in-catalog | Enter edits in a catalog whose cells can be edited (REQ-244) |
