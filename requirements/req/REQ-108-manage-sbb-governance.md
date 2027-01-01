---
id: REQ-108
title: Manage SBB Governance Status
type: functional
priority: must
status: realized
version: 0.2.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-17
  business_objects:
    - solution-building-block
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-108: Manage SBB Governance Status

## Statement

The system MUST allow creating, editing, and deleting `SolutionBuildingBlock` entries (SBBs) with `scope=organization`. Mandatory fields: `name`, `governanceStatus` (`[approved, acceptable, deprecated, prohibited]`). Optional: `vendor`, `version`, `description`, `evaluationNotes`, `implements` (multi-select of existing ABBs). When `governanceStatus=prohibited` is set, the system MUST mark all entities connected to this SBB by "Instance Of" in the UI with the note "Product in use is prohibited – migration required".

## Rationale

SBBs with governance status are the mechanism for technology standards enforcement. Without a prohibited warning on entities, the standard remains ineffective, because architects have no direct visibility into the affected landscape elements.

## Acceptance Criteria

**AC1** (Create SBB):

- When: an SBB is created with `governanceStatus=approved` and `implements=[ABB-UUID]`
- Then: the system responds with HTTP 201

**AC2** (Prohibited warning on entities):

- When: an SBB is set to `governanceStatus=prohibited`
- Then: all entities connected to it by "Instance Of" show the note "Product in use is prohibited – migration required" in the UI

**AC3** (ABB reference warning):

- When: an SBB is created without `implements` ABBs
- Then: the system shows a governance warning "SBB without ABB reference is only a product catalog entry" without blocking saving

**AC4** (Place of the prohibited note):

- When: an entity uses a prohibited product
- Then: the note names the products (at most 20 and their number) in the entity details of the client and the portal and marks the row in catalogs; diagram shapes carry no note, and no change of the entity is blocked

**AC5** (End of the prohibited note):

- When: the status of the product changes, or the product or the connection is deleted
- Then: the note is no longer shown

**AC6** (Note under read restrictions):

- When: the reader may not read the governance status of the product, or only through an override role
- Then: no note is shown for this product, and nothing is audited

**AC7** (Place of the ABB warning):

- When: an SBB implements no active ABB
- Then: the warning is shown in the form, permanently in the details and on the card of the library, until an ABB is assigned

**AC8** (Limit of implemented ABBs):

- When: an SBB is created with 50, and one with 51 implemented ABBs
- Then: the first is stored, the second is rejected

## Dependencies

- **Prerequisites**: REQ-107 (ABBs must exist for the `implements` reference), REQ-111 (scope protection)
- **Consequences**: REQ-116 (TRM-SBB governance assignment), REQ-119 (standards drift analysis)

## Implementation Notes

- The note is derived when the entity is read; no job runs and nothing is stored at the entity
- Warning on entities: UI badge, no API block at the entity level itself
- `implements` and "Instance Of" are connections of the continuum model

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added; "Instance Of" is a connection, the note is derived when reading |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
