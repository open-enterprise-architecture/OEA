---
id: REQ-118
title: ABB Coverage Analysis (Gap Ratio)
type: functional
priority: should
status: realized
version: 0.2.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-20
  business_objects:
    - architecture-building-block
    - solution-building-block
    - entity
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-118: ABB Coverage Analysis (Gap Ratio)

## Statement

The system MUST offer an ABB coverage analysis that reports for every ABB with `governanceStatus=approved`: the number of conforming entities ("Conforms To"), the number of entities that are an instance of an implementing SBB, the implementing SBBs, and whether a gap exists (neither of both). The share of approved ABBs with a gap MUST be visible as a percentage "gap rate" with one decimal. The analysis is read-only.

## Rationale

ABBs without conforming instances show where defined standards have not arrived in the landscape — the essential governance statement of the Architecture Continuum. The gap ratio enables trending over time.

## Acceptance Criteria

**AC1** (Gap ratio calculation):

- When: 5 approved ABBs exist, 2 of them without an instance
- Then: the analysis shows gap ratio = 40%; the table shows all 5 ABBs with their instance counts

**AC2** (ABB detail view):

- When: an ABB is opened in the analysis table
- Then: implementing SBBs and conforming entities are visible as clickable links

**AC3** (Empty state):

- When: no ABBs are configured yet
- Then: the system shows "No architecture building blocks yet. Create them in the Enterprise Continuum library first." with a link to the library

**AC4** (Coverage through a product):

- When: no entity conforms to an ABB directly, but one is an instance of an SBB that implements it
- Then: the ABB is covered; an implementing SBB without instances does not cover it, and an ABB is not covered through an ABB that refines it

**AC5** (No approved ABB):

- When: ABBs exist, none of them approved
- Then: no gap rate is shown

**AC6** (Scope):

- When: a plateau that is not realized or an active solution is chosen
- Then: what its solutions retire does not count, planned entities do not count, and governance statuses count as planned there; the scope stays in the URL

**AC7** (Invalid scope):

- When: a realized plateau or a finished solution is requested
- Then: the answer is 422; with a plateau and a solution together it is 400

**AC8** (Filter and order):

- When: the list is filtered to gaps or by name, or sorted with gaps first
- Then: the gap rate still refers to all approved ABBs

**AC9** (Limits):

- When: the detail of an ABB has 200, and then 201 conforming entities
- Then: 200 are listed, and then 200 with "+1 more"

**AC10** (Read restrictions):

- When: the reader may not read the governance status of an ABB, or only through an override role
- Then: the ABB is neither listed nor counted as approved, and nothing is audited

**AC11** (Permission):

- When: a person with only `entity:read` opens the analysis, and one with only `portal:read`
- Then: the first sees it for every scope, the second gets 403

## Dependencies

- **Prerequisites**: REQ-107 (ABBs), REQ-108 (SBBs)
- **Consequences**: REQ-120 (technology diversity analysis uses the same data for the executive summary)

## Implementation Notes

- Gap ratio: SQL aggregation; no caching required in the first version
- Conforming entities: connections "Conforms To" and "Instance Of", including their subtypes; links navigate to the entity detail view
- Analysis: read-only GET endpoint; no write operations

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added; coverage through implementing SBBs and gap rate defined |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
