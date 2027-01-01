---
id: REQ-111
title: Write Protection for Imported and Built-in Continuum Building Blocks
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
    - solution-building-block
    - architecture-pattern
    - reference-architecture
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-111: Write Protection for Imported and Built-in Continuum Building Blocks

## Statement

The package content of imported continuum building blocks (ABB, SBB, pattern, reference architecture, TRM category) and connections – name, description, parent, values of package properties and existence – MUST be locked on every write path; attempts MUST be rejected with HTTP 422 `IMPORTED_READ_ONLY`. Values of organization-own properties (ADR-049), the documentation and own connections MUST stay writable. The UI MUST offer only the actions that are allowed. Imported building blocks MUST be recognizable by a badge "Imported – [sourcePackage]".

## Rationale

Imported building blocks are the immutable foundation of the continuum library. Changes would corrupt package updates and break traceability to the originating frameworks.

## Acceptance Criteria

**AC1** (API write protection):

- When: the name, the description or a package value of an imported ABB is changed, or the ABB is deleted, restored, moved or retired
- Then: the system responds with HTTP 422 `IMPORTED_READ_ONLY`; nothing changes, also when an own parent of the ABB is deleted

**AC2** (UI write protection and badge):

- When: a building block with `scope=imported` is displayed in the UI
- Then: rename, parent change and delete are not offered, and editing is limited to organization-own properties; a badge "Imported – TOGAF 10 TRM" is visible

**AC3** (SBB assignments editable):

- When: a TRM category with `scope=imported` is opened
- Then: SBB assignments (`preferredStandard`, `acceptedAlternatives`, `deprecatedOptions`) are editable; name and parent category are locked

**AC4** (Organization-own property):

- Given: the organization mapped its own property "Owner" to the ABB type
- When: "Owner" of an imported ABB is changed in the details, in a diagram, in a batch or in a solution
- Then: it is stored; together with a locked value in one change, neither is stored

**AC5** (Package property made mandatory):

- When: the organization makes a package property mandatory by an override
- Then: the value of an imported building block stays locked

**AC6** (Restore of a version):

- When: an earlier version of an imported building block is restored
- Then: only organization-own values are restored; the locked fields are listed as not restored with the reason "Imported – read-only"

**AC7** (Own connections):

- When: an own ABB refines, or an own SBB implements an imported ABB
- Then: the connection is own and can be deleted; deleting the own building block leaves the imported one unchanged

## Dependencies

- **Prerequisites**: REQ-112 (import mechanism produces scope=imported)
- **Consequences**: REQ-107, REQ-108, REQ-109, REQ-110 (all building block CRUDs must check scope)

## Implementation Notes

- The origin (package ID, version, name) is stored with the entity and the connection; only the content import sets it
- UI: `sourcePackage` from the API response determines the visible actions (no client-side security alone)
- Badge content: `sourcePackage` field from the building block record

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added; lock limited to the package content (ADR-049, owner decisions 2026-12-10 and 2026-12-11) |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
