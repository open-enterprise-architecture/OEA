---
id: REQ-110
title: Compose Reference Architecture from Building Blocks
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
    - reference-architecture
    - architecture-building-block
    - architecture-pattern
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-110: Compose Reference Architecture from Building Blocks

## Statement

The system MUST allow creating, editing, and deleting `ReferenceArchitecture` entries. Mandatory fields: `name`, `continuumLevel`, `governanceStatus`. Optional: `description`, `targetIndustry` (mandatory if `continuumLevel=industry`), `composedOf` (ABB multi-select), `basedOnPatterns` (pattern multi-select). A reference architecture MUST reference at least one ABB or one pattern; an empty composition MUST produce a governance warning (no block). Reference architectures with `governanceStatus=approved` MUST be selectable as a blueprint option when creating a plateau (UC-11).

## Rationale

Reference architectures without building blocks are empty phrases. Linking with plateau creation activates the reuse benefit of the Enterprise Continuum in the operational planning process.

## Acceptance Criteria

**AC1** (Create reference architecture and make available as blueprint):

- When: a reference architecture is created with 3 ABBs and 1 pattern and `governanceStatus=approved` is set
- Then: the system responds with HTTP 201; the reference architecture is selectable as a blueprint in UC-11 (plateau creation)

**AC2** (Empty composition warning):

- When: a reference architecture without ABBs and without patterns is to be saved
- Then: the system shows a governance warning; saving is not blocked

**AC3** (Mandatory field targetIndustry):

- When: a reference architecture with `continuumLevel=industry` is to be saved without `targetIndustry`
- Then: the system responds with HTTP 422

**AC4** (Composition limits):

- When: a reference architecture is created with 100, and one with 101 ABBs and patterns, or with an SBB in the composition
- Then: the first is stored, the others are rejected naming the list, and nothing of them is stored

**AC5** (Place of the warning):

- When: no active ABB or pattern belongs to the composition
- Then: "Reference architecture without ABBs and patterns is an empty blueprint" is shown in the form, permanently in the details and on the card of the library, not in the portal

**AC6** (Industry on every way):

- When: a reference architecture of the level `industry` without industry is written by form, diagram, batch, restore or solution
- Then: the write is rejected with 422 `INDUSTRY_REQUIRED`

**AC7** (Imported reference architecture):

- When: an imported reference architecture is used
- Then: its composition is locked; own ABBs and patterns can be added, and it can be chosen as blueprint

## Dependencies

- **Prerequisites**: REQ-107 (ABBs), REQ-109 (patterns), REQ-111 (scope protection)
- **Consequences**: UC-11 (plateau creation with blueprint option)

## Implementation Notes

- ABBs and patterns are both connected by "Composed Of"
- Blueprint link to UC-11: reference architectures with `governanceStatus=approved` retrievable via an API endpoint for the plateau dropdown
- Governance warning for an empty composition: UI banner, no API error

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
