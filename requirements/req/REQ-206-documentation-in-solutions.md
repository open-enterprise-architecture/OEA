---
id: REQ-206
title: Documentation in solutions
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-12-05
last_updated: 2027-01-01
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

The system MUST let holders of `solution:write` document the entities of a solution, in project mode and in plateau mode, inside the solution: the documentation of every entity in the state of the solution (baseline, delta `modified`, delta `new`) is copied from the repository document, or seeded from the templates of the collection, on the first edit; its chapters are edited, nested, moved, deleted, versioned and restored as in the repository with the same limits (REQ-132, REQ-133), and the repository stays unchanged until the go-live. The documentation of a retiring entity (also one a predecessor-plateau solution retires), of a subject no longer in the baseline, of a solution that is implemented or archived, and of an archived or unassigned collection MUST be read-only and name the reason. The go-live MUST apply every solution document to the repository document chapter by chapter, with a new repository version that names the solution, and MUST stop with 409 `merge-required` while a documentation conflict exists. The repository page MUST name the active solutions revising a document, and two active solutions revising the same documentation MUST warn each other without blocking. In plateau mode the first edit MUST copy the document of an active solution of the nearest predecessor plateau (the author chooses one where several qualify), else the repository document; an entity a predecessor-plateau solution proposes MUST be documentable and its document bound to the entity at that go-live; a document whose subject leaves the baseline MUST be kept read-only and be discardable and assignable to another entity; the plateau go-live MUST apply the documents in order against the state at their turn and stop with 409 `merge-required`, naming the solution and the origin of each conflict, while one exists.

## Rationale

A solution architect who plans a change needs to document the planned state in the solution, not in the repository that still shows today's architecture. Copying the document gives a stable base for the merge at the go-live: where only the solution changed a chapter it wins, where the repository changed it meanwhile a person decides.

## Context

Owner decisions 2026-12-05 (change `us-071-solution-documentation`) and 2026-12-05 and 2026-12-06 (change `us-071-plateau-documentation`): an entity a predecessor-plateau solution proposes is documentable; a conflict between two solutions of one plateau is resolved in the merge window, solution against solution; a plateau solution copies from the predecessor state, the author chooses between several predecessor versions, and a notice names the chapters the source changed after the copy; chapters copied from a source that never goes live are taken over at the go-live; removing a predecessor's delta `new` keeps the documents of later solutions as orphaned documents, which can be reassigned.

## Type-Specific Fields

### Operations

Under `/solutions/{id}` (contract tag "Solution Documentation"): `listSolutionDocuments`, `startSolutionDocument`, `listSolutionEntityDocuments`, `getSolutionDocument`, `discardSolutionDocument`, the chapter operations under `/documents/{documentId}/chapters`, `listDocumentationConflicts`, `resolveDocumentationConflict` and `reassignSolutionDocument`. Reads need `entity:read`, writes and the conflicts `solution:write`.

### Documentation conflicts

`changed-in-both`, `deleted-in-repository`, `deleted-in-solution` and `alias-taken`; each blocks the go-live and is resolved in SCR-070 against the current repository version, in a plateau solution against the state at its turn (the repository with the earlier solutions of the plateau applied), named by a state token.

## Acceptance Criteria

**AC1** (Copy):

- When: Michael starts the documentation of "CRM" in "Arc42 Architecture" in "CRM Renewal"
- Then: the solution document has the chapters of the repository document, and the repository document is unchanged

**AC2** (Edit):

- When: Michael saves a chapter in the solution
- Then: the solution chapter has a new version; the repository chapter keeps its content

**AC3** (Read-only):

- When: the solution retires the entity, or is completed, or the subject is no longer in the baseline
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

**AC8** (Plateau mode, US-159):

- When: Michael starts the documentation of "CRM" in "Analytics Platform" of "Target 2028", and "CRM Replacement" and "ERP Extension" of "Target 2027" both have a document
- Then: he chooses one of the two, and the copy is that document; with one candidate it is copied without a choice, with none the repository document

**AC9** (Plateau go-live, US-159):

- When: two solutions of a plateau changed the same chapter and Kurt takes the plateau live
- Then: the go-live answers 409 `merge-required` naming the later solution, the chapter and the earlier solution as origin, and nothing changes; after the resolution in SCR-070 the go-live applies the merged text

**AC10** (Orphaned document, US-159):

- When: a predecessor removes the delta `new` of a documented proposal
- Then: the later document is kept read-only as "No longer in the baseline", can be discarded or assigned to another entity, and is not applied at the go-live

**AC11** (One copy):

- Given: the documentation of an entity in a collection was already started in the solution
- When: it is started again
- Then: this is rejected with 409

**AC12** (Limits):

- Then: a chapter title of 200, a text of 100,000 characters, 500 chapters and 5 levels are accepted; one more of each is rejected

**AC13** (Discard):

- When: the changes of a document are discarded after a confirmation
- Then: the copy is deleted with its versions, the repository is unchanged, and this is audited

**AC14** (Removed proposal):

- When: a delta "new" is removed
- Then: its documents in this solution are discarded, those in other solutions stay as orphaned

**AC15** (References):

- When: a chapter that others refer to is copied, or goes live
- Then: each reference points to the matching chapter of its copy; references alone cause no conflict

**AC16** (Reassignment):

- When: an orphaned document is assigned to an entity that already has one in this collection
- Then: it is rejected with 409

## Dependencies

- **Prerequisites**: REQ-069, REQ-132, REQ-133, REQ-152 (go-live)
- **Downstream effects**: none; the plateau go-live applies the documents in order (change `us-071-plateau-documentation`)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-05 | change us-071-solution-documentation | Initial version |
| 0.2.0 | 2026-12-06 | change us-071-plateau-documentation | The plateau mode: sources, proposed entities, orphaned documents, the plateau go-live and the state token (AC8–AC10) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `solution` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
