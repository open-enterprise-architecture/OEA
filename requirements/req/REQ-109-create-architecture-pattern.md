---
id: REQ-109
title: Create and Manage Architecture Patterns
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
    - architecture-pattern
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-109: Create and Manage Architecture Patterns

## Statement

The system MUST allow creating, editing, and deleting `ArchitecturePattern` entries. Mandatory fields: `name`, `problem` (Markdown). Optional: `solution` (Markdown), `applicability`, `consequences`, `maturityLevel`, `tags`, `relatedPatterns` (multi-select). A pattern without a problem description MUST be rejected with HTTP 422.

## Rationale

Patterns without a problem description are not patterns — they are incomprehensible and not applicable. The mandatory field validation ensures that the library contains only complete, usable patterns.

## Acceptance Criteria

**AC1** (Create pattern):

- When: a pattern is created with `problem` and `solution`
- Then: the system responds with HTTP 201; the pattern is visible in the library

**AC2** (Mandatory field problem):

- When: a pattern is to be saved without the `problem` field
- Then: the system responds with HTTP 422 `PROBLEM_REQUIRED` "Pattern Problem is a mandatory field."

**AC3** (Link relatedPatterns):

- When: `relatedPatterns` are linked to other patterns via multi-select
- Then: the links are saved and displayed in the detail view

**AC4** (Problem only):

- When: a pattern is created with a problem and without solution, applicability and consequences
- Then: it is stored (owner decision 2026-12-11)

**AC5** (Problem on every way):

- When: a pattern without a problem is written by form, diagram, batch, restore or solution, or its problem is removed
- Then: the write is rejected with 422 `PROBLEM_REQUIRED`, and nothing changes

**AC6** (Text limits):

- When: the problem has 3000, the solution 5000, the applicability or the consequences 2000 characters, and then one more each
- Then: the first values are stored, the second ones are rejected with 422 naming the property

**AC7** (Related in both directions):

- When: "CQRS" is related to "Event Sourcing"
- Then: both show each other as related pattern; a deleted pattern is no longer shown; at most 50 related patterns are chosen when creating

## Dependencies

- **Prerequisites**: REQ-111 (scope protection for imported patterns)
- **Consequences**: REQ-110 (reference architecture references patterns), REQ-118 (coverage analysis)

## Implementation Notes

- `problem` and `solution` as LONGTEXT/TEXT fields with Markdown rendering in the UI
- `relatedPatterns` as a many-to-many self-relation; no cycle check necessary
- `tags` as a string array; free-text input with autocomplete from existing tags

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added; only the problem is mandatory (owner decision 2026-12-11) |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
