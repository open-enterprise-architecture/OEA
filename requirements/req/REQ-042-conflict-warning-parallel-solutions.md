---
id: REQ-042
title: Conflict warning for parallel EntityDeltas
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-05
  business_objects:
    - solution
  business_rules:
    - solution:BR-05
  stakeholders:
    - SH-04
    - SH-03
  concept:
    - concept/30-dynamics/11-temporal-model.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-042: Conflict warning for parallel EntityDeltas

## Statement

When capturing or updating an EntityDelta, the system SHOULD check whether another active solution (status ∉ {`implemented`, `archived`}) already contains an EntityDelta for the same entity; if so, a non-blocking warning with the name and owner of the conflicting solution SHOULD be displayed.

## Rationale

In organizations, several change initiatives typically run in parallel. When two solutions modify or retire the same entity, a substantive conflict arises that must be resolved in the review or go-live process. Without early visibility of these conflicts, they only become visible at the go-live attempt – at a point where resolution is expensive. The warning is deliberately non-blocking: Michael should know, but it is up to him and Kurt to resolve the conflict.

## Context

Basis is solution.md BR-05: "Entities of a solution are visible to other solutions (basis for collision detection in parallel changes to the same entity)."

An "active" conflict exists when another solution – regardless of its concrete status (draft, proposed, approved, in-progress) – has a delta for the same entityId. `implemented` and `archived` solutions are excluded: `implemented` is the realized state (no conflict anymore), `archived` is abandoned.

## Type-Specific Fields

### For type=functional

**Inputs**:

- Solution ID (current solution)
- entityId (of the delta just captured/updated)

**Processing**:

- Query: is there at least one other solution with status ∉ {`implemented`, `archived`} and a delta for the same entityId?
- If so: generate a warning with name and owner (person name, person ID) of the conflicting solution(s)
- If several conflicts: list all
- No blocking: the delta is saved in any case

**Outputs**:

- Warning: "Attention: This entity is also being changed in solution '{Name}' (owner: {Person}). The conflict must be resolved in the review process."
- Display the warning persistently on the solution and on the affected delta (not only once as a toast)

**Error Cases**:

- Realigned 2026-11-13: the conflicts are part of the read of a delta and have no failure mode of their own; the write is committed with its read, and a conflict never rejects it

## Acceptance Criteria

**AC1**:

- Given: solution A (draft, owner: Maria) contains a delta for entity `CRM-Legacy`
- When: Michael creates a delta for `CRM-Legacy` in another solution B
- Then: a warning appears "This entity is also being changed in solution 'Solution A' (owner: Maria)"; the delta in solution B is saved anyway

**AC2**:

- Given: solution A (implemented) contains a delta for entity `CRM-Legacy`
- When: Michael creates a delta for `CRM-Legacy` in solution B
- Then: **no** warning (implemented is not an active conflict)

**AC3**:

- Given: solution A (archived) contains a delta for entity `CRM-Legacy`
- When: Michael creates a delta for `CRM-Legacy` in solution B
- Then: **no** warning (archived is not an active conflict)

**AC4**:

- Given: two other solutions (A and B) each have a delta for `CRM-Legacy`
- When: Michael creates a delta for `CRM-Legacy` in solution C
- Then: two warnings appear (one per conflicting solution)

**AC5**:

- Given: a warning was displayed for `CRM-Legacy` in solution B
- When: Michael reloads solution B or opens the delta list
- Then: the warning is still visible (no one-time toast, persistent display on the delta), because it is computed on each read

**AC6**:

- Given: solution A is set to `implemented` (go-live)
- When: Michael opens solution B with the delta for `CRM-Legacy`
- Then: the warning disappears (conflict resolved by go-live of A)
- Note: the status transitions arrive in S12–S14; until then the tests set the status of solution A directly

**AC7** (Only changed and retired entities):

- Then: a delta "new" carries no conflict; the conflicts are ordered by the name of the solution and name its status and the type of its delta

**AC8** (Number):

- Given: two deltas of a solution have a conflict
- When: the solution is opened
- Then: its header names the number 2, over all pages

**AC9** (Baseline):

- Given: "Show parallel changes in the baseline" is on for the entity type
- When: an entity is changed in two other active solutions
- Then: its entry reads "Changed in 2 other solutions" with their names

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: conflict with draft/proposed/approved/in-progress solution; no conflict with implemented/archived; multiple conflicts; warning persisted; warning disappears after go-live
- [x] Measurement tool: backend test suite + E2E test
- [x] Pass criterion: AC1–AC6 green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-038 (solutions exist); REQ-040 (EntityDeltas exist that can be compared)
- **Conflicts**: none

## Risks of Non-Fulfillment

- Risk 1: Conflicts between parallel solutions are only discovered at go-live, where resolution is considerably more expensive (rollback risk, governance problem), severe

## Implementation Notes

- Conflict check: after every delta write (server-side); no client-only check
- `SELECT s.id, s.name, p.name as owner FROM entity_deltas ed JOIN solutions s ON ed.solution_id = s.id JOIN persons p ON s.owner_id = p.id WHERE ed.entity_id = :entityId AND s.id != :currentSolutionId AND s.status NOT IN ('implemented', 'archived')`
- Realigned 2026-11-13: computed on the fly on every read of a delta, never stored; one query per page with the index `entity_deltas (entity_id)`
- Each conflict carries `solutionId`, `solutionName`, `status`, `ownerId`, `ownerName` and the `deltaType` of the other delta; the delta list carries `conflicted`, the number of conflicting deltas over all pages
- The baseline marks parallel changes for metatypes whose setting `showParallelChanges` is on (default off; owner decision 2026-11-13)

## Implementation

- ADR(s): –
- Implemented by: OpenSpec change `us-044-conflict-warning`, commit 1e8ebe4 (#253)
- Tests: –
- Verification status: not-verified

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft from UC-05 |
| 0.2.0 | 2026-11-13 | Change us-044-conflict-warning | Implemented: conflicts of deltas `modified` and `retiring` with other active solutions, computed on each read, on the delta, the diff and the baseline (per metatype setting, default off); Error Cases, AC5, AC6 and the Implementation Notes realigned (owner decisions 2026-11-13) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `solution` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
