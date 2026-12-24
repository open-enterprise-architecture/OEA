---
id: REQ-225
title: Response time of the main window
type: non-functional
priority: should
status: proposed
version: 0.2.0
created: 2026-12-23
last_updated: 2026-12-24
author: requirements-engineer
references:
  use_cases:
    - UC-25
  business_objects:
    - entity
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-020
    - ADR-053
supersedes: []
superseded_by: []
---

# REQ-225: Response time of the main window

## Statement

The main window SHOULD react to selecting, switching tabs and moving a panel edge within defined time budgets.

## Rationale

Selection by one click replaces opening a page; it is only accepted if it feels immediate.

## Context

Measured in the client from the action to the finished display, server in the same region.

## Type-Specific Fields

### For type=non-functional

**Category**: performance, usability

**Measurable Target Values**:

| Metric | Target value | Threshold (warning) | Threshold (critical) | Scope |
|---|---|---|---|---|
| Select an entity until its properties show (p95) | ≤ 500 ms | 800 ms | 1.5 s | 10,000 entities, entity with 50 properties, 50 concurrent sessions |
| Switch to a tab already open (p95) | ≤ 200 ms | 400 ms | 1 s | 10 open tabs, catalog page of 50 rows |
| Frame time while an edge is moved (p95) | ≤ 33 ms | 50 ms | 100 ms | diagram with 150 shapes in the work area |

## Acceptance Criteria

**AC1** (Selection):

- Given: a repository with 10,000 entities
- When: Kurt clicks an entity in a catalog
- Then: its properties show within 500 ms (p95)

**AC2** (Tabs):

- Given: 10 tabs are open
- When: Kurt switches between two
- Then: the tab shows within 200 ms (p95)

**AC3** (Panel edge):

- Given: a diagram with 150 shapes is in the work area
- When: Kurt moves the edge of a side panel or the border between two areas
- Then: each frame takes at most 33 ms (p95)

## Verification Method

- [ ] Method: measurement (performance test)
- [ ] Test setup: Playwright trace against an instance with generated data
- [ ] Pass criterion: all acceptance criteria green
- [ ] Integrated in CI: no wall-clock measurement on shared runners; CI checks that switching tabs sends no request before the page shows and mounts nothing again, the measurement script runs against a real instance (change `us-173-work-area-tabs`, design D9)

## Dependencies

- **Prerequisites**: REQ-207, REQ-211, REQ-213
- **Downstream effects**: US-170, US-173

## Risks of Non-Fulfillment

- The panel lags behind the clicks, and persons open pages again (medium)

## Trade-offs

- Open tabs are kept in memory

## Notes

Target values proposed by the requirements engineer on 2026-12-23 and confirmed as binding by the repository owner on 2026-12-24. The measurement is part of US-173, when tabs exist; US-170 is built without it.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-24 | requirements-engineer | Target values confirmed by the repository owner; AC3 for the frame time, verification in CI |
