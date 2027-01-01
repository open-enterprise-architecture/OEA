---
id: REQ-107
title: Create ABBs and Manage Refinement Hierarchy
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
    - architecture-building-block
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-107: Create ABBs and Manage Refinement Hierarchy

## Statement

The system MUST allow creating, editing, and deleting `ArchitectureBuildingBlock` entries (ABBs) with `scope=organization`. Mandatory fields: `name` (not unique: the same name may exist on several levels or twice, owner decision 2026-12-10), `continuumLevel`, `maturityLevel`, `governanceStatus`. Optional: `specifications` (Markdown), `industry` (mandatory if `continuumLevel=industry`), `refines` (any number of existing ABBs, owner decision 2026-12-11). When saving, the system MUST detect cycles in the refinement graph and reject them with HTTP 422.

## Rationale

ABBs are the central specification building blocks of the Enterprise Continuum. Without CRUD operations and a refinement hierarchy, no organization-specific continuum library can be built. Cycle detection is necessary to prevent inconsistent refinement chains that would corrupt later graph traversals.

## Acceptance Criteria

**AC1** (Create ABB):

- When: an ABB is created with `continuumLevel=organization` and `maturityLevel=established`
- Then: the system responds with HTTP 201; the ABB is visible in the library

**AC2** (Cycle detection):

- When: ABB "B" is set to `refines=A` and ABB "A" is subsequently to be set to `refines=B`
- Then: the system responds with HTTP 422 "Cycle detected: A → B → A" and rejects saving

**AC3** (Mandatory field industry):

- When: an ABB with `continuumLevel=industry` is to be saved without the `industry` field
- Then: the system responds with HTTP 422

**AC4** (Multiple refinement):

- Given: "MFA Identity Provider" refines "Identity Provider"
- When: it is also connected to "Authentication Service" by "Refines"
- Then: both refinements exist; a cycle through any of them is rejected

**AC5** (Cycle on every way):

- When: a refinement that closes a cycle is written by form, diagram, batch or restore, or an ABB refines itself
- Then: it is rejected with 422 `REFINEMENT_CYCLE` naming at most 20 building blocks of the shortest cycle, and nothing is stored

**AC6** (Restore of a deleted ABB):

- When: one of its former refinements would now close a cycle
- Then: the ABB is restored, and this refinement stays deleted and is named with its reason

**AC7** (Library):

- When: the library is opened with `entity:read`
- Then: it shows one column per continuum level and "No level", 50 cards each with "Load more", with filters by kind and by a name part of at most 100 characters that stay in the URL

**AC8** (Limits when creating):

- When: a building block is created with a name of 255 or 256 characters, or 50 or 51 refined ABBs
- Then: 255 and 50 are accepted, 256 and 51 are rejected, and the building block and its connections are stored together or not at all

**AC9** (Restricted level):

- When: the reader may not read the continuum level of a building block
- Then: the card is listed under "No level" and marked as restricted

**AC10** (Continuum model):

- When: a part of the continuum model that the function needs is unset
- Then: the page says "The continuum model is incomplete" and names the missing part; to holders of `metamodel:write` it offers the link to the metamodel configuration

## Dependencies

- **Prerequisites**: REQ-111 (scope protection for imported building blocks)
- **Consequences**: REQ-110 (reference architecture composes ABBs), REQ-118 (ABB coverage analysis)

## Implementation Notes

- Cycle detection: DFS or Kahn's algorithm on the ABB refinement graph before every save
- The cycle is checked when saving, not in the selection
- Which metatype, property or value plays which part (ABB, SBB, level, industry, …) is the setting "Continuum model" of the metamodel configuration (26 parts, `metamodel:write`, audited); a package fills only unset parts

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added; unique name and single refinement corrected (owner decisions 2026-12-10 and 2026-12-11) |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
