---
id: REQ-213
title: Opened objects stay in tabs of the work area
type: functional
priority: should
status: realized
version: 0.3.1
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
    - ADR-053
supersedes: []
superseded_by: []
---

# REQ-213: Opened objects stay in tabs of the work area

## Statement

The client SHOULD open an object in a tab of the work area inside the same browser tab and SHOULD keep the state of every open tab.

## Rationale

Architects move between a catalog, a diagram and several entities; each change of page loses filter, position and inputs today.

## Context

Every page gets its own tab, lists and administration pages included; opening one replaces nothing (owner decision of 2026-12-24). An object already open is activated and not opened twice. The number of open tabs is not limited, and no tab closes by itself (owner decision of 2026-12-24). The address names the active tab, so links and "Back" work.

## Type-Specific Fields

### For type=functional

**Trigger**: an object is opened, a tab is chosen or closed, the page is reloaded

**Input**: the object

**Output / Behavior**: a tab per object with filter, scroll position, section and inputs; after a reload the tabs are open again

**Error cases**: an object no longer readable shows as not available in its tab; closing a tab with unsaved inputs follows REQ-216

## Acceptance Criteria

**AC1** (New tab):

- Given: a catalog is open
- When: Kurt double-clicks "SAP ERP"
- Then: the history of "SAP ERP" opens in a new tab, and the catalog stays open in its tab

**AC2** (Open once):

- Given: "SAP ERP" is open in a tab
- When: Kurt opens it again
- Then: its tab becomes active

**AC3** (State kept):

- Given: Kurt filtered a catalog and changed to another tab
- When: he returns
- Then: filter and scroll position are as before

**AC4** (Reload):

- Given: three tabs are open
- When: Kurt reloads the page
- Then: the three tabs are open and the same one is active

**AC5** (Close):

- Then: a tab closes by its button, the middle mouse button, the Delete key or its menu, which offers "Close others" too; the tab used last becomes active, and after the last one the start page shows

**AC6** (In the background):

- Then: a tab out of view reacts to no key and reads nothing; when it is shown it shows its state at once and reads again

**AC7** (Another person):

- Then: a logout or the login of another person forgets the tabs; after the end of a session the same person finds them again

**AC8** (Object gone):

- Given: an object of a tab was deleted
- When: the page is reloaded
- Then: its tab says that it is not available, and the others work

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-207, REQ-210
- **Downstream effects**: US-173; REQ-214

## Risks of Non-Fulfillment

- Work continues in several browser tabs with several explorers (medium)

## Trade-offs

- Open tabs cost memory in the browser without a limit; tabs in the background hold no connections (ADR-053)

## Notes

Owner decision of 2026-12-23: everything stays in the same browser tab. Owner decisions of 2026-12-24: a tab for every page, no limit, nothing closes by itself. Architecture: [ADR-053](../../adrs/ADR-053-work-area-tabs.md).

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-24 | requirements-engineer | Tab for every page, no limit (owner decisions of 2026-12-24), ADR-053 |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
