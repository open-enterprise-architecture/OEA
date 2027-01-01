---
id: REQ-209
title: Grouped menus with permission checks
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
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-209: Grouped menus with permission checks

## Statement

The client SHOULD group the pages in the menus "Repository", "Solutions", "Analysis", "Metamodel" and "Administration" and MUST show an entry only to persons with the permission its page needs.

## Rationale

The header holds up to 16 links in one row and has no room for further pages.

## Context

Notifications, profile and logout stay on the right. Hiding an entry is a help for the reader; the server checks every read and write (REQ-157).

## Type-Specific Fields

### For type=functional

**Trigger**: the menu bar is shown

**Input**: the permissions of the session

**Output / Behavior**: menus with at least one permitted entry, usable by mouse and keyboard

**Error cases**: an empty menu is not shown

## Acceptance Criteria

**AC1** (Permissions):

- Given: Franz holds only `entity:read`
- When: he looks at the menu bar
- Then: it has no menu "Administration", and "Repository" has no entry "Deleted entities"

**AC2** (Keyboard):

- Given: Kurt focuses the menu "Repository"
- When: he opens it with Enter and chooses "Diagrams" with the arrow keys and Enter
- Then: the page "Diagrams" opens

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes
- Implementation: OpenSpec change `us-170-main-window` (owner decisions 2026-12-23): frontend specs `frame.spec.ts`, `menu.spec.ts`, `MainWindow.spec.ts`, `AppHeader.spec.ts`, `panelLayout.spec.ts`, `PanelResizer.spec.ts`, `selection.spec.ts`, `EntityName.selection.spec.ts`, `explorerSelection.spec.ts`, `EntityProperties.spec.ts`, `ObjectProperties.spec.ts`, `EntityHistoryPage.spec.ts`, `EntityHistoryView.spec.ts`, `ProposedEntityHistoryPage.spec.ts`, `DiagramCanvasProperties.spec.ts`, `noSelection.spec.ts`, `containerQueries.spec.ts`, `featureBoundaries.spec.ts`; story tests `SCR-010-main-window.stories.ts`, `SCR-026-change-history.stories.ts`, `SCR-055-navigation-sidebar.stories.ts`, `SCR-021-diagram-editor.stories.ts`

## Dependencies

- **Prerequisites**: REQ-157 (permission model)
- **Downstream effects**: US-170

## Risks of Non-Fulfillment

- Pages are not found in an overfull header (medium)

## Trade-offs

- A page needs one click more than a visible link

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
