---
id: REQ-212
title: History shows versions and the state side by side
type: functional
priority: should
status: realized
version: 0.2.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-14
    - UC-25
  business_objects:
    - entity
    - entity-version
    - solution
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-022
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-212: History shows versions and the state side by side

## Statement

The change history SHOULD show the versions of an entity on the right and its complete state at the selected version on the left. An entity only proposed in a solution SHOULD show exactly one entry.

## Rationale

A version is understood by the state it led to; today the state has to be opened for each version.

## Context

Version 1 of every entity is an entry "Created" with its time, person and state, so an entity that was never edited shows one entry and not an empty-state text; the comparison needs two versions (owner decision of 2026-12-24, US-177). The diff of a version, comparison, filters and restore stay (REQ-098 to REQ-104). The proposal of an entity is its only historical entry; earlier edits of it are not versions.

## Type-Specific Fields

### For type=functional

**Trigger**: the history is opened or a version is selected

**Input**: entity or proposed entity, version

**Output / Behavior**: at first the newest version; its state on the left, marked as current or earlier version; below 768 px both stand one below the other

**Error cases**: an unknown version selects the newest; an unknown entity shows as not available

## Acceptance Criteria

**AC1** (Earlier version):

- Given: "SAP ERP" has 6 versions
- When: Kurt selects version 3
- Then: the left shows the state of version 3 marked as an earlier version, and the properties panel still shows the current state

**AC2** (Proposed entity):

- Given: "CRM Cloud" is only proposed in "CRM Migration"
- When: Kurt opens its history
- Then: it shows one entry with time and person and the proposed state

**AC3** (Restricted):

- Given: Franz may not read "Cost"
- When: he selects a version
- Then: "Cost" shows as "Restricted" in the state

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes
- Implementation: OpenSpec change `us-170-main-window` (owner decisions 2026-12-23): frontend specs `frame.spec.ts`, `menu.spec.ts`, `MainWindow.spec.ts`, `AppHeader.spec.ts`, `panelLayout.spec.ts`, `PanelResizer.spec.ts`, `selection.spec.ts`, `EntityName.selection.spec.ts`, `explorerSelection.spec.ts`, `EntityProperties.spec.ts`, `ObjectProperties.spec.ts`, `EntityHistoryPage.spec.ts`, `EntityHistoryView.spec.ts`, `ProposedEntityHistoryPage.spec.ts`, `DiagramCanvasProperties.spec.ts`, `noSelection.spec.ts`, `containerQueries.spec.ts`, `featureBoundaries.spec.ts`; story tests `SCR-010-main-window.stories.ts`, `SCR-026-change-history.stories.ts`, `SCR-055-navigation-sidebar.stories.ts`, `SCR-021-diagram-editor.stories.ts`

## Dependencies

- **Prerequisites**: REQ-098, REQ-099, REQ-100
- **Downstream effects**: US-170

## Risks of Non-Fulfillment

- States are compared from memory (medium)

## Trade-offs

- Each selected version is read once

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
