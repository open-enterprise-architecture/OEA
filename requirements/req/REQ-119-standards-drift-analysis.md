---
id: REQ-119
title: Standards Drift Analysis (Prohibited and Deviation Report)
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
    - trm-category
    - entity
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-119: Standards Drift Analysis (Prohibited and Deviation Report)

## Statement

The system MUST offer a standards drift analysis that reports all entities that are an instance of an SBB with `governanceStatus=prohibited` or `deprecated`. In addition, the analysis MUST show entities that deviate from the TRM standard (REQ-116) and entities that are classified in a TRM category without using a product. Every row in the result list MUST contain a direct link to the entity detail view. The analysis is read-only.

## Rationale

Standards drift silently renders defined governance ineffective. Automatic detection is the prerequisite for targeted migration planning and early detection of compliance risks.

## Acceptance Criteria

**AC1** (Prohibited entities):

- When: 3 entities are an instance of a prohibited SBB
- Then: all 3 are in the drift list; `prohibited` is highlighted in red

**AC2** (Deviation report):

- When: an entity uses an SBB that is neither the preferred standard nor an accepted alternative of its TRM category
- Then: the entity appears in the deviation list

**AC3** (Direct link):

- When: an entry in the drift list is clicked
- Then: the entity detail view opens

**AC4** (Four filters):

- When: the section is opened
- Then: it shows the numbers of entities with prohibited products, with deprecated products, with a TRM deviation and classified without product, each as a filter

**AC5** (Entity of several kinds):

- When: an entity uses a prohibited product and deviates from the standard
- Then: it is listed once with its products (prohibited first) and categories, at most 20 each with their number, and counts in both numbers

**AC6** (Scope):

- When: a plateau or a solution is chosen as in REQ-118
- Then: retired connections do not count, and a status planned there does

**AC7** (Read restrictions):

- When: the reader may not read the status of a product, or only through an override role
- Then: the product counts neither as prohibited nor as deprecated, and nothing is audited

**AC8** (No drift):

- When: no entity falls under any of the four kinds
- Then: "No standards drift in this scope." is shown

## Dependencies

- **Prerequisites**: REQ-108 (SBB with governanceStatus), REQ-116 (preferredStandard per TRM category)
- **Consequences**: REQ-120 (prohibited entities feed into the executive summary)

## Implementation Notes

- Deviation report (realized by change `us-120-technology-diversity`): an entity deviates when it is classified in a TRM category that has a recognized standard and is an instance of an SBB that is neither the preferred standard nor an accepted alternative of it; "classified without product" is its own filter; both are listed with the TRM categories concerned
- Color coding: `prohibited` = red, `deprecated` = orange; controlled via CSS classes

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-16 | fullstack-engineer | AC2 realized by `us-120-technology-diversity`: TRM deviation and classified-without-product filters |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
