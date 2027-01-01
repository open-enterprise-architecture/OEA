---
id: REQ-217
title: Change a proposed entity of a solution
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-11
    - UC-25
  business_objects:
    - solution
    - entity
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-032
    - ADR-052
supersedes: []
superseded_by: []
---

# REQ-217: Change a proposed entity of a solution

## Statement

The system SHOULD let persons with `solution:write` change name, description and values of an entity that is only proposed in a solution, until the solution is completed. It MUST keep who proposed it.

## Rationale

A proposed entity cannot be changed after it was captured; a typing error requires removing and capturing it again.

## Context

The checks of the capture apply (REQ-040). Its history keeps exactly one entry, which names who proposed it and who changed it last (REQ-212). The edit replaces the whole content; a value the person may not read stays as it is, and an edit that changes nothing writes nothing. Two persons who edit it at the same time are merged as in US-168 (US-177 AC6).

## Type-Specific Fields

### For type=functional

**Trigger**: a proposed entity is changed

**Input**: the changed fields and the version read

**Output / Behavior**: the proposal has the new values; the change is audited with old and new value

**Error cases**: solution completed or proposal gone live: rejected; violated rule or missing mandatory value: rejected with the field; stale version: rejected as for other changes of a solution

## Acceptance Criteria

**AC1** (Change):

- Given: "CRM Clowd" is proposed in "CRM Migration"
- When: Michael changes its name to "CRM Cloud"
- Then: the solution shows the new name, and the repository has no such entity

**AC2** (Origin kept):

- Given: Kurt proposed the entity and Michael changed it
- When: Anna opens its history
- Then: the entry names Kurt as proposer and Michael as last editor

**AC3** (Completed solution):

- Given: the solution is completed
- When: Michael tries to change the entity
- Then: the change is rejected, and nothing is stored

**AC4** (Unchanged):

- When: a proposed entity is saved without a difference
- Then: nothing changes and nothing is audited; its type cannot be changed

**AC5** (Hidden value):

- Given: the proposal holds a value the editor may not read
- When: another field is saved
- Then: the hidden value stays

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-040 (capture deltas), REQ-212
- **Downstream effects**: US-177; REQ-215

## Risks of Non-Fulfillment

- Solutions keep errors until the go-live or lose the origin of a proposal (medium)

## Trade-offs

- The contract has to return the proposer as well as the last editor

## Notes

Gap found on 2026-12-23 while specifying US-170: the contract accepts changes only for modifications of existing entities.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `solution` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
