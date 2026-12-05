---
id: REQ-206
title: Documentation in solutions
type: functional
priority: should
status: accepted
version: 0.1.0
created: 2026-12-05
last_updated: 2026-12-05
author: requirements-engineer
references:
  use_cases:
    - UC-09
    - UC-05
  business_objects:
    - document-collection
    - solution
    - entity
  stakeholders:
    - SH-04
    - SH-03
  concept: []
  adrs:
    - ADR-013
    - ADR-015
    - ADR-019
    - ADR-024
supersedes: []
superseded_by: []
---

# REQ-206: Documentation in solutions

## Statement

The system MUST let holders of `solution:write` document the entities of a solution in project mode inside the solution: the documentation of every entity in the state of the solution (baseline, delta `modified`, delta `new`) is copied from the repository document, or seeded from the templates of the collection, on the first edit; its chapters are edited, nested, moved, deleted, versioned and restored as in the repository with the same limits (REQ-132, REQ-133), and the repository stays unchanged until the go-live. The documentation of a retiring entity, of a solution that is implemented or archived or in plateau mode, and of an archived or unassigned collection MUST be read-only and name the reason. The go-live MUST apply every solution document to the repository document chapter by chapter, with a new repository version that names the solution, and MUST stop with 409 `merge-required` while a documentation conflict exists. The repository page MUST name the active solutions revising a document, and two active solutions revising the same documentation MUST warn each other without blocking.

## Rationale

A solution architect who plans a change needs to document the planned state in the solution, not in the repository that still shows today's architecture. Copying the document gives a stable base for the merge at the go-live: where only the solution changed a chapter it wins, where the repository changed it meanwhile a person decides.

## Context

Owner decisions 2026-12-05 (change `us-071-solution-documentation`, tables V58). The documentation in solutions in plateau mode (a chain of solutions on solutions) follows with change 5 `us-071-plateau-documentation`; until then it is read-only with the reason `plateau-mode`.

## Type-Specific Fields

### Operations

Under `/solutions/{id}` (contract tag "Solution Documentation"): `listSolutionDocuments`, `startSolutionDocument`, `listSolutionEntityDocuments`, `getSolutionDocument`, `discardSolutionDocument`, the chapter operations under `/documents/{documentId}/chapters`, `listDocumentationConflicts` and `resolveDocumentationConflict`. Reads need `entity:read`, writes and the conflicts `solution:write`.

### Documentation conflicts

`changed-in-both`, `deleted-in-repository`, `deleted-in-solution` and `alias-taken`; each blocks the go-live and is resolved in SCR-070 against the current repository version.

## Acceptance Criteria

**AC1** (Copy):

- When: Michael starts the documentation of "CRM" in "Arc42 Architecture" in "CRM Renewal"
- Then: the solution document has the chapters of the repository document, and the repository document is unchanged

**AC2** (Edit):

- When: Michael saves a chapter in the solution
- Then: the solution chapter has a new version; the repository chapter keeps its content

**AC3** (Read-only):

- When: the solution retires the entity, or is completed or in plateau mode
- Then: every write is rejected with 409 and nothing is audited; the read names the reason

**AC4** (Go-live):

- When: the repository chapter is unchanged since the copy and the solution goes live
- Then: the repository chapter has the content of the solution and a version naming the solution

**AC5** (Conflict):

- When: a chapter changed in the solution was changed in the repository after the copy
- Then: the go-live answers 409 `merge-required` naming the chapter, and nothing changes

**AC6** (Resolution):

- When: Michael resolves the conflict against the current repository version
- Then: the conflict is gone and the repository version is recorded; against an older version the answer is 409 and the conflict stays

**AC7** (Notice and warning):

- When: two active solutions have a solution document of the same entity and collection
- Then: the repository page names both, each solution warns of the other, and nothing is blocked

## Dependencies

- **Prerequisites**: REQ-069, REQ-132, REQ-133, REQ-152 (go-live)
- **Downstream effects**: the plateau go-live applies the documents in order (change 5)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-05 | change us-071-solution-documentation | Initial version |
