---
id: REQ-114
title: Atomic Package Import with Conflict Handling
type: functional
priority: should
status: realized
version: 0.2.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-18
  business_objects:
    - architecture-building-block
    - solution-building-block
    - architecture-pattern
    - reference-architecture
    - trm-category
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-114: Atomic Package Import with Conflict Handling

## Statement

The package import MUST be executed as an atomic transaction: either all valid building blocks are imported or none (rollback on error). If the package contains building blocks with an ID that already exists in the system, the system MUST display these conflicts as a list and let the user choose between "Skip" (default) and "Update". "Update" MUST only be permitted for active, not blocked building blocks imported from the same package with the same type — not for own building blocks. A cycle in the ABB refinement graph within the package MUST abort the import completely.

## Rationale

A partial import creates inconsistent references between building blocks. Conflict handling protects organization-specific customizations from unintended overwriting by package updates.

## Acceptance Criteria

**AC1** (Abort on cycle):

- When: the imported package contains a cycle in the ABB refinement graph
- Then: the import aborts; no building block is imported; the error message names the cycle, also when it closes only with an own refinement

**AC2** (Conflict list):

- When: the package contains 3 building blocks with already existing IDs
- Then: the system shows the conflict list; the default is "Skip" for all conflicts

**AC3** (Rollback on DB error):

- When: a database error occurs after 20 of 50 building blocks have been imported
- Then: a complete rollback is executed; 0 building blocks are imported

**AC4** (Update keeps own additions):

- When: a newer version is imported with "Update"
- Then: only the package content is replaced; organization-own values, own connections and the evaluation criteria of a TRM category stay, and an unchanged building block gets no new version but the new origin version

**AC5** (Reasons without update):

- When: a conflict is an own, a deleted or a blocked building block, or one of another package or type
- Then: "Update" is disabled with the reason, and its connections in the package are skipped where it is not the same building block

**AC6** (No longer in the package):

- When: an imported building block is missing in the newer version
- Then: it stays unchanged with its origin version, and preview and log list it

**AC7** (Audit):

- When: a package is imported or rejected
- Then: the audit trail holds the import with package, version, person and numbers under one batch ID, or the rejection with its reason

## Dependencies

- **Prerequisites**: REQ-112 (built-in packages), REQ-113 (file upload), REQ-111 (scope protection)
- **Consequences**: none

## Implementation Notes

- Transaction: database level (BEGIN/COMMIT/ROLLBACK); no two-phase commit necessary with a single DB
- Cycle detection: topological sort of the ABB graph in the package before the transaction begins
- "Update" for foreign `scope=organization` building blocks: blocked in the backend by a guard, not only in the UI

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-16 | fullstack-engineer | Realized by change us-112-continuum-content-import: the import runs completely or not at all; a conflicting element is skipped unless the user chooses Update, which is possible for an element of the same package and replaces only the package content. |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
