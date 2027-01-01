---
id: REQ-204
title: Named checkpoints of diagrams
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-10-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-24
    - UC-14
    - UC-15
  business_objects:
    - diagram
  business_rules:
    - BR-DG-06
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/70-platform/21-api-architecture.md
    - concept/30-dynamics/11-temporal-model.md
  adrs:
    - ADR-047
supersedes: []
superseded_by: []
---

# REQ-204: Named checkpoints of diagrams

## Statement

The system SHOULD let a participant who may edit a diagram name its current state as a checkpoint; checkpoints SHOULD be highlighted in the change history of the diagram and SHOULD be comparable with other states and restorable as a whole.

## Rationale

Continuous co-editing removes the explicit save in the canvas (UC-10 step 9). A named checkpoint gives teams back the ability to record an agreed state – for example the result of a workshop – and to return to it (UC-24; owner decision of 2026-10-28, ADR-047).

## Context

A checkpoint is a `DiagramCheckpoint` of the [Diagram](../../business-objects/diagram.md) and refers to a position in the diagram's operation log, not to one author's version. Versions themselves are formed automatically per author and time window (REQ-199); checkpoints are the only states a person names deliberately.

Owner decisions of 2026-12-18 (change us-166-diagram-checkpoints): every state of the history can be compared and restored, a named checkpoint or the end of an automatic version, and checkpoints are highlighted. A restore resets the diagram and the entity and connection changes made through this diagram since that state, as a whiteboard restores its own board; changes made elsewhere stay and are named. Entities and connections created through the diagram since that state are deleted softly, and those deleted through it are restored. A preview lists every change, the other diagrams concerned and what is skipped, before the restore. Checkpoints are only renamed, never deleted. The comparison is marked on the read-only canvas, with a list of the differences.

## Type-Specific Fields

### For type=functional

**Trigger**: A participant names the current state, renames a checkpoint, compares it or restores it

**Input**: name (1–200 characters, unique within the diagram, case-insensitive)

**Output / Behavior**: the checkpoint in the change history of the diagram, highlighted; on restore, the whole diagram is set to the state of the checkpoint as a new version of the restoring person, which all participants see live

**Business rules**: BR-DG-06; creating, renaming and restoring a checkpoint is recorded in the audit trail; restoring requires edit permission on the diagram

## Acceptance Criteria

**AC1** (Name a state):

- Given: Kurt may edit the diagram "CRM migration – target state"
- When: he names the current state "Workshop result 2026-10-28"
- Then: the change history shows the checkpoint highlighted with his name and the time

**AC2** (Restore):

- Given: after the checkpoint, Michael and Franz moved and renamed shapes
- When: Kurt restores the checkpoint
- Then: the diagram shows the state of the checkpoint for all participants, and the history shows the restore as a new version by Kurt; the later versions of Michael and Franz remain in the history

**AC3** (Compare):

- Given: a diagram has the checkpoint "Workshop result 2026-10-28" and later changes
- When: a participant compares the checkpoint with the current state
- Then: added, removed, moved and renamed shapes are marked

**AC4** (Read-only participant):

- Given: Anna may only read the diagram
- When: she opens the change history
- Then: she sees the checkpoints and can compare them, but cannot name or restore one

**AC5** (Names):

- When: names of 1, 200 and 201 characters, blank or taken in any case are given
- Then: 1 and 200 are accepted, the others rejected; a diagram has at most 1,000 checkpoints, and none can be deleted

**AC6** (Preview):

- When: Kurt chooses "Restore"
- Then: a preview lists layout, values, deletions and restorations, other diagrams concerned and what is skipped with the reason; it changes nothing

**AC7** (Changed elsewhere):

- When: a value was changed outside the diagram since the checkpoint
- Then: it stays, and the preview names it; what the diagram created since and somebody else uses stays too

**AC8** (Outdated preview):

- Given: the diagram or a value of the preview changed meanwhile
- When: Kurt confirms
- Then: nothing changes, and he sees the new preview

**AC9** (Limits):

- Then: a comparison with 20,000 differences and a restore with 5,000 operations are accepted, one more is rejected

**AC10** (No undo):

- Then: a restore cannot be undone; an earlier state can be restored instead

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: two or more browser sessions of different persons against the same instance (Playwright with several browser contexts)
- [x] Measuring tool: Playwright, backend integration tests
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: BO diagram; REQ-199 (operation log and versions); ADR-047
- **Downstream effects**: UC-14 (history view shows checkpoints), UC-15 (restore of diagrams)

## Risks of Non-Fulfillment

- Without an explicit save, teams cannot mark an agreed state and fall back to exports or screenshots (medium)

## Trade-offs

- Restoring is only offered for the whole diagram, not for the changes of one author, because selectively reverting one author would conflict with later changes of others (ADR-047)

## Implementation

- ADR(s): ADR-047
- Implemented by: –
- Tests: –
- Verification status: not-verified

## Notes

Owner decision of 2026-10-28: version granularity with automatic versions per author (2 minutes idle, 15 minutes at most) and named checkpoints.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-10-28 | requirements-engineer | Initial draft (owner decision on version granularity) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
