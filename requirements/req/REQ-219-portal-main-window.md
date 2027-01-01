---
id: REQ-219
title: The web portal uses the frame of the main window, read-only
type: functional
priority: should
status: realized
version: 0.2.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-07
    - UC-25
  business_objects:
    - catalog
    - dashboard
    - entity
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

# REQ-219: The web portal uses the frame of the main window, read-only

## Statement

The web portal SHOULD show the frame of the main window with menu bar, explorer, work area, tabs and properties panel, without any action that changes data.

## Rationale

Persons who use both find everything in the same place, and explanations apply to both.

## Context

Readers with only `portal:read` see shared content. What the frame may contain for them is set by REQ-220. The read-only frame is the frame of a session with `portal:read` without `entity:read`; a person with `entity:read` keeps the frame of the client on the portal pages (US-175).

## Type-Specific Fields

### For type=functional

**Trigger**: a page of the portal is opened

**Input**: the session with `portal:read`

**Output / Behavior**: the frame of REQ-207 with panels as in REQ-208 and tabs as in REQ-213; all values read-only

**Error cases**: without `portal:read` access is refused as today

## Acceptance Criteria

**AC1** (Same frame):

- Given: Anna holds only `portal:read`
- When: she opens a shared catalog
- Then: menu bar, explorer, work area and properties panel are at the same places as in the client

**AC2** (Read-only):

- Given: Anna selected "SAP ERP"
- When: she looks at the panel
- Then: it has no input field and no action that changes data

**AC3** (Tabs in the portal):

- When: two objects are open in tabs, and the last tab is closed
- Then: they can stand side by side and keep their page and sorting; after the last one the page "Portal" opens

**AC4** (Neither permission):

- When: a person holds neither `portal:read` nor `entity:read`
- Then: the pages are shown without explorer and properties panel

**AC5** (Another person on the same device):

- Given: Kurt had a solution open and logged out
- When: a portal reader logs in in the same browser
- Then: neither the tab nor its name is shown

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-207, REQ-208, REQ-211, REQ-213
- **Downstream effects**: US-175

## Risks of Non-Fulfillment

- Two ways to use one product (medium)

## Trade-offs

- The portal grows from a simple reading page to a window with panels; on phones they are closed at first

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | AC3 to AC5 from the specification `portal/portal-main-window` |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
