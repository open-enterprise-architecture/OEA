---
id: REQ-226
title: Response time of the log
type: non-functional
priority: should
status: realized
version: 0.2.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-26
  business_objects:
    - entity
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/40-extensibility/15-schema-evolution.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-226: Response time of the log

## Statement

The query of the log SHOULD answer within a defined time for the whole repository.

## Rationale

The log is open while working and is read again on changes; it must not slow down other reads.

## Context

Measured at the server for the first page of 50 rows including the count.

## Type-Specific Fields

### For type=non-functional

**Category**: performance, scalability

**Measurable Target Values**:

| Metric | Target value | Threshold (warning) | Threshold (critical) | Scope |
|---|---|---|---|---|
| First page with count (p95) | ≤ 500 ms | 1 s | 2 s | 10,000 entities, 1,000 open problems, 50 concurrent sessions |
| Solved problem disappears from an open log (p95) | ≤ 2 s | 3 s | 5 s | 200 concurrent sessions, as REQ-202 |

## Acceptance Criteria

**AC1** (Query):

- Given: 10,000 entities with 1,000 open problems
- When: Kurt opens the log
- Then: the first page with the count is answered within 500 ms (p95)

**AC2** (Live):

- Given: the log is open
- When: another person solves a problem
- Then: the row disappears within 2 s (p95)

## Measured Values

Measured by integration tests in `backend/src/test/java/io/oea/performance` (change us-172-message-log, 2026-12-25), with a warm-up round before the measurement, on the developer machine with Testcontainers PostgreSQL:

| Metric | Setup | p50 | p95 | Max | Target |
|---|---|---|---|---|---|
| First page with count (`DataProblemLatencyIT`) | 10,000 entities, 1,000 problems, 50 sessions, 1,000 reads, a write between the rounds | 65 ms | 87 ms | 100 ms | ≤ 500 ms (met) |
| Solved problem leaves an open log (`DataProblemLiveLatencyIT`) | 200 streams in 20 sessions, a read 0 to 300 ms after each hint, 20 solved problems, 4,000 answers, no stale answer | 698 ms | 832 ms | 865 ms | ≤ 2 s (met) |
| 10,000 problems, first page (no target) | as above with 10,000 problems | 98 ms | 132 ms | 137 ms | none |

## Verification Method

- [ ] Method: measurement (performance test)
- [ ] Test setup: integration test with generated data on the reference hardware of REQ-074
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-222, REQ-202
- **Downstream effects**: US-172

## Risks of Non-Fulfillment

- The log is not used or burdens the server (medium)

## Trade-offs

- Possibly a derived table instead of a query over all values; decided when the change is specified

## Notes

Target values confirmed as binding by the repository owner on 2026-12-25.

Target values proposed by the requirements engineer on 2026-12-23; the repository owner confirms them when the implementing change is specified.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-25 | fullstack-engineer | Target values confirmed by the repository owner; measured values recorded |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
