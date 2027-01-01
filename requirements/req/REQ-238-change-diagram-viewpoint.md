---
id: REQ-238
title: Change the viewpoint of a diagram and resolve conflicts
type: functional
priority: should
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-10
    - UC-12
  business_objects:
    - diagram
    - viewpoint
  business_rules:
    - BR-DG-14
  stakeholders:
    - SH-08
    - SH-03
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-005
supersedes: []
superseded_by: []
---

# REQ-238: Change the viewpoint of a diagram and resolve conflicts

## Statement

The system SHOULD let holders of `entity:write` change the viewpoint of a diagram. It MUST keep all shapes and edges, mark those the new viewpoint does not allow as conflicts, and accept no further change of the diagram except removals until no conflict is left.

## Rationale

A diagram should survive a changed viewpoint without losing content unnoticed.

## Context

Recorded afterwards from the specification `diagram/diagram-viewpoint-change` (owner decisions of 2026-11-19 and 2026-11-26). Conflicts also arise when the viewpoint itself is changed or a package is imported again.

## Type-Specific Fields

### For type=functional

**Trigger**: "Change viewpoint" on the diagram page; a change of the viewpoint

**Input**: the new viewpoint and the version of the diagram

**Output / Behavior**: the diagram with the new viewpoint and the number of conflicts; a list of the conflicts

**Error cases**: missing permission 403; unknown viewpoint 422; missing or stale version 428 or 412; a change while conflicts are left 409

## Acceptance Criteria

**AC1** (Preview):

- When: Anna selects another viewpoint
- Then: the dialog names the number of shapes and edges that become conflicts before she confirms

**AC2** (Kept):

- When: the viewpoint is changed
- Then: every shape and edge stays, the change is audited, and the open canvases of others show the new viewpoint

**AC3** (Conflicts block):

- Given: a diagram has two conflicts
- When: another shape is moved, or a value is changed
- Then: it is rejected; removing the conflicts or allowing their types in the viewpoint resolves them

**AC4** (Exact type):

- When: the viewpoint allows a type but not its subtype
- Then: a shape of the subtype is a conflict

**AC5** (Reader):

- When: a reader opens the diagram
- Then: they see the marks and the list without actions

**AC6** (Same viewpoint):

- When: the diagram already has the chosen viewpoint
- Then: nothing changes, and nothing is audited

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of the change and the conflicts; component tests of the dialog and the list
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-090 (viewpoints), REQ-235 (diagrams)
- **Downstream effects**: REQ-092 (update of a package)

## Risks of Non-Fulfillment

- Shapes vanish or contradict the viewpoint unnoticed (medium)

## Trade-offs

- A conflict blocks the whole diagram, so that it is not forgotten

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specification `diagram/diagram-viewpoint-change` |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
