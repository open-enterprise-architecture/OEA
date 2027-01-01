---
id: REQ-221
title: Dashboards as entries of the navigation tree
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-07
    - UC-13
  business_objects:
    - tree-node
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

# REQ-221: Dashboards as entries of the navigation tree

## Statement

The system SHOULD let persons with `viewpoint:manage` place a dashboard they may see in a folder of the navigation tree.

## Rationale

The navigation tree is the curated way into the repository; catalogs, diagrams, entities and solutions can be placed, dashboards cannot.

## Context

The rules of REQ-095 to REQ-097 apply: a soft reference, an optional display label, several folders, once per folder.

## Type-Specific Fields

### For type=functional

**Trigger**: "Place in navigation" is chosen for a dashboard

**Input**: folder, optional label

**Output / Behavior**: the folder lists the dashboard as its last entry; choosing it opens the dashboard

**Error cases**: unknown dashboard or second entry in the folder: rejected; missing permission: rejected, and the action is not offered

## Acceptance Criteria

**AC1** (Place):

- Given: Kurt holds `viewpoint:manage`
- When: he places the shared dashboard "IT costs" in "Finance"
- Then: "Finance" lists it as its last entry

**AC2** (Personal dashboard of another person):

- Given: Michael placed his personal dashboard
- When: Kurt reads the tree
- Then: the entry is left out

**AC3** (Deleted):

- Given: a placed dashboard is deleted
- When: the tree is read
- Then: the entry is left out

**AC4** (Own personal dashboard):

- When: Michael places his own personal dashboard
- Then: his tree lists it, the tree of others does not

**AC5** (Not visible or unknown):

- When: a person places the personal dashboard of another person, also with `settings:manage`, or an unknown one
- Then: both are rejected alike with 422, so that the dashboard is not revealed

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-095, REQ-097, REQ-056
- **Downstream effects**: US-176

## Risks of Non-Fulfillment

- Dashboards need a second way of navigation (low)

## Trade-offs

- A further item type in the data model

## Notes

Owner decision of 2026-12-23.

## Implementation Notes

- Implemented by the OpenSpec change `us-176-dashboards-in-explorer`: `dashboard` is an item type of the navigation tree and of the portal tree, placed from the dashboard page with "Place in navigation"

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-25 | Fullstack Engineer | Implementation note (us-176-dashboards-in-explorer) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | AC4 and AC5 from the specification `navigation/navigation-tree` |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
