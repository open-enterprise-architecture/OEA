---
id: REQ-234
title: Go-live of a solution and its open issues
type: functional
priority: must
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-05
    - UC-11
  business_objects:
    - solution
    - entity
  business_rules:
    - BR-03
  stakeholders:
    - SH-04
  concept:
    - concept/30-dynamics/11-temporal-model.md
  adrs:
    - ADR-019
    - ADR-033
supersedes: []
superseded_by: []
---

# REQ-234: Go-live of a solution and its open issues

## Statement

The system MUST let holders of `solution:write` take a solution without a plateau live: its deltas become the current state of the catalog in one transaction, and the solution becomes `implemented`. A value changed in the catalog since its capture MUST be resolved first. A violation of the metamodel MUST NOT stop the go-live, but MUST remain as an open issue that blocks its entity until it is resolved.

## Rationale

Without the go-live a planned change never reaches the repository. Conflicts must not overwrite the work of others silently, and a metamodel changed meanwhile must not stop a finished initiative.

## Context

Recorded afterwards from the specification `solution/solution-go-live` (owner decisions of 2026-11-16), which referred to the user stories US-152 and US-153 only. The go-live of a plateau with its solutions is REQ-088.

## Type-Specific Fields

### For type=functional

**Trigger**: "Go live" on the page "Solution" (SCR-061), "Resolve" of an open issue (SCR-064)

**Input**: the confirmation; per conflict the current, the planned or an own value; per open issue a value or its removal

**Output / Behavior**: preview with the numbers of new, changed and retired entities and connections, the conflicts and violations; new versions of the entities; the open issues of the solution

**Error cases**: unresolved conflict 409 `merge-required`; deleted entity 409 `entity-deleted`; completed solution 409; solution of a plateau 409 `plateau-solution`; blocked entity 409 `entity-blocked`; rejected value 422 naming the issue

## Acceptance Criteria

**AC1** (Go-live):

- Given: a solution with a new, a changed and a retired entity
- When: Michael confirms its go-live
- Then: all three are in the catalog, the retired one softly deleted, the solution is `implemented`, and on an error nothing changes

**AC2** (Conflict):

- Given: a field the solution changes was changed in the catalog since the capture
- When: the go-live is sent
- Then: it is rejected with the conflict, and nothing changes; after Michael chose the current, the planned or an own value it goes ahead. Changes of other fields are no conflict

**AC3** (Deleted entity):

- Given: an entity the solution changes or retires was deleted
- When: the go-live is sent
- Then: it is rejected until the delta is removed or the entity is restored

**AC4** (Open issue):

- Given: a new entity lacks a value that became mandatory
- When: the solution goes live
- Then: the entity exists, the missing value is an open issue, and every other write of the entity is rejected naming it

**AC5** (Resolve):

- When: a holder of `solution:write` or `entity:write` enters a valid value, or removes the invalid value of an optional property
- Then: the entity has a new version, and the issue is resolved with person and time; an invalid value or the removal of a mandatory one is rejected and changes nothing

**AC6** (Resolved by itself):

- When: the metamodel or the value changes so that the violation no longer holds
- Then: the issue counts as resolved automatically

**AC7** (Value no longer in the metamodel):

- Given: the solution holds a value of a property or enumeration entry that was deleted (US-154)
- When: it goes live
- Then: the value is discarded or kept as an open issue; the latter is not resolved automatically

**AC8** (Documentation):

- When: the solution goes live
- Then: its documents are applied to the repository documents; a chapter changed on both sides stops the go-live until it is resolved (REQ-206)

**AC9** (Audit):

- Then: `solution.went-live` names the counts, and every created, changed and deleted entity and every resolution of an issue has its own event

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of preview, go-live, conflicts and open issues; component tests of SCR-061, SCR-063 and SCR-064
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-040 (deltas), REQ-039 (baseline)
- **Downstream effects**: REQ-088 (go-live of a plateau), REQ-206 (documentation)

## Risks of Non-Fulfillment

- Planned and current state diverge, and changes are entered twice (high)

## Trade-offs

- An open issue blocks its entity for everybody, so that an invalid state is not built upon

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specification `solution/solution-go-live` |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
