---
id: REQ-220
title: The explorer of the portal reveals nothing hidden
type: compliance
priority: must
status: realized
version: 0.3.0
created: 2026-12-23
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-07
    - UC-21
    - UC-25
  business_objects:
    - catalog
    - dashboard
    - entity
    - tree-node
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-220: The explorer of the portal reveals nothing hidden

## Statement

The answers of the server for the explorer, the menus and the properties panel of the web portal MUST NOT contain an object, name, count or value that the reader may not see.

## Rationale

The portal serves the largest and least trusted group of readers; hiding in the display alone is no protection.

## Context

Folder names and counts can reveal a project as well as an entity can. The explorer lists only entities of shared catalogs, also for entries of the navigation tree (owner decision 2026-12-25, US-175).

## Type-Specific Fields

### For type=compliance

**Basis**: REQ-157 (permission model), REQ-160 (visibility on every read channel)

**Evidence**: authorization tests per operation with a reader holding only `portal:read`

## Acceptance Criteria

**AC1** (Folder without visible content):

- Given: a folder contains only entries Anna may not open
- When: she reads the explorer of the portal
- Then: the answer contains neither the folder nor its entries

**AC2** (Counts):

- Given: two of five dashboards are shared
- When: Anna reads the explorer
- Then: the count is 2

**AC3** (Direct call):

- Given: Anna knows the ID of a solution
- When: she reads it through an operation of the portal
- Then: the answer is the same as for an ID that does not exist

**AC4** (Folder kept by its subfolder):

- When: a folder holds only a subfolder with a shared catalog
- Then: both are shown

**AC5** (Entities of the tree):

- When: the navigation tree holds an entity that no shared catalog lists
- Then: it is left out; an entity of a shared catalog is shown

**AC6** (Nothing visible):

- When: the tree holds nothing the reader may see
- Then: the answer contains no folder name, also not the one of the root

**AC7** (No refused request):

- When: the reader uses the explorer, the menus, the tabs and the properties panel
- Then: the frame calls only operations they may call, so that no request is answered with 403

**AC8** (Diagrams):

- Given: a folder holds a diagram and another one only a deleted diagram
- When: the reader reads the explorer while the repository is released
- Then: the first folder is shown with the diagram, the second one is left out, and no answer names the person who created a diagram

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: integration tests of every operation the portal frame reads
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-160, REQ-219
- **Downstream effects**: US-175, US-187

## Risks of Non-Fulfillment

- Disclosure of projects or values to unauthorized readers (high)

## Trade-offs

- A folder may be missing without an explanation for the reader

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | AC4 to AC7 from the specification `portal/portal-main-window` |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
| 0.3.0 | 2027-01-02 | Change us-187-portal-diagrams | AC8: diagrams in the explorer |
