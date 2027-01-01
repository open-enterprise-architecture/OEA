---
id: REQ-140
title: Plateau-Free Solutions Visible Only in the Current State Node
type: functional
priority: must
status: realized
version: 0.3.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-11
    - UC-13
  business_objects:
    - solution
    - plateau
  stakeholders:
    - SH-03
    - SH-04
    - SH-06
  adrs:
    - ADR-020
supersedes: []
superseded_by: []
---

# REQ-140: Plateau-Free Solutions Visible Only in the Current State Node

## Statement

Solutions in project mode (without a plateau) MUST NOT appear as top-level nodes of the browser. While they are active, they MUST appear in the group "Projects" (owner decision 2026-11-18); once implemented, they MUST NOT be listed any more, and their contents MUST be found under "Current state".

## Rationale

The "Current State" is the aggregated overall state of the architecture — regardless of whether contents arose via plateaus or project solutions. Listing plateau-free solutions separately would suggest a false separation to users: the contents are part of the landscape, no matter through which governance process they arose.

## Type-Specific Fields

**Processing**:

1. Active solution without a plateau: listed under "Projects"
2. Active solution with a target plateau: listed under this plateau
3. Implemented solution of either mode: not listed; its contents are part of the repository, i.e. of "Current state"
4. Archived solution: not listed

## Acceptance Criteria

**AC1** — Active project solution:

- Given: solution C in project mode with the status `in-progress`
- When: the browser is opened
- Then: it is listed under "Projects" and not as a top-level node

**AC2** — Contents in "Current state":

- Given: solution A in project mode with 3 new components is implemented
- When: "Current state" is expanded
- Then: the 3 components are found under "Components", and solution A is not listed any more

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: solutions in both modes and various statuses
- [ ] Pass criterion: AC1–AC3 all green

## Dependencies

- **Prerequisites**: REQ-138; ADR-020; Solution BO (BR-01: both IDs either set or null)

## Implementation

- Realigned by OpenSpec change `us-132-solution-browser` (owner decision 2026-11-18): active project solutions (status neither `implemented` nor `archived`) appear in their own group "Projects" after the plateaus, instead of being invisible until implemented; no solution is a top-level node of its own. A solution that went live (`implemented`) leaves the browser and its entities count under "Current state" (AC1, AC2). The status `in-progress` is listed, so AC3 (not visible) no longer applies.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-11-18 | fullstack-engineer | Implementation note and realignment (change `us-132-solution-browser`) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Realigned with the owner decision of 2026-11-18: active project solutions appear in the group "Projects" |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
