# US-166: Name, Compare and Restore States of a Diagram

**ID**: US-166
**Story Points**: 13
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-166-diagram-checkpoints` (change 6 of S22; owner decisions 2026-12-18 on the scope of a restore, versions, deletion and the comparison)

## Story

As Michael – Solution Architect, I want to name the agreed state of a diagram after a workshop, compare later states with it and return to it, so that the result of a meeting is not lost in continuous co-editing.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (steps 12 and 13)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-204: Named checkpoints of diagrams](../req/REQ-204-diagram-checkpoints.md), [REQ-199: Concurrent editing with automatic merge](../req/REQ-199-co-editing-automatic-merge.md), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Name a state):

- Given: Kurt may edit "CRM migration – target state"
- When: he names the current state "Workshop result 2026-12-18"
- Then: the history shows the checkpoint highlighted with his name and the time

**AC2** (Unique name):

- Given: the diagram has the checkpoint "Workshop result 2026-12-18"
- When: Kurt names another state "workshop RESULT 2026-12-18"
- Then: the name is rejected as already used

**AC3** (Rename, no deletion):

- Given: a checkpoint exists
- When: Kurt renames it
- Then: the history shows the new name, and no action deletes a checkpoint

**AC4** (Compare):

- Given: after the checkpoint, Michael moved "ERP", removed "Legacy CRM", added "Billing" and renamed "CRM System" in the diagram
- When: Anna, who may only read, compares the checkpoint with the current state
- Then: the read-only canvas marks "ERP" as moved, "Legacy CRM" as removed, "Billing" as added and "CRM System" as renamed, and a list names the four differences

**AC5** (Compare a version):

- Given: the history holds an automatic version of Franz
- When: Kurt compares it with the current state
- Then: the differences since the end of Franz's version are marked

**AC6** (Preview):

- Given: since the checkpoint, "CRM System" was renamed in the diagram and its "Status" changed in the catalog, and "Billing" was created in the diagram
- When: Kurt chooses "Restore" on the checkpoint
- Then: a preview lists the layout changes, the rename back, the soft deletion of "Billing", the other diagrams showing "CRM System", and "Status of CRM System – changed outside this diagram, not reset"

**AC7** (Restore):

- Given: the preview of AC6
- When: Kurt confirms it
- Then: every participant sees the diagram in the state of the checkpoint without reloading, "CRM System" has its earlier name, "Billing" is deleted softly, "Status" keeps its value from the catalog, and the history shows the restore as a new version by Kurt with the later versions of Michael and Franz kept

**AC8** (Deleted through the diagram):

- Given: after the checkpoint, Kurt deleted "Legacy CRM" from the repository in the diagram
- When: Kurt restores the checkpoint, holding `entity:restore`
- Then: "Legacy CRM" is restored and shown again; without `entity:restore` the preview names it as skipped

**AC9** (Read-only participant):

- Given: Anna may only read the diagram
- When: she opens the history
- Then: she sees the checkpoints and can compare, but cannot name, rename or restore

## Technical Notes

- Affected components: the history panel (SCR-072), the canvas in a comparison mode (SCR-021), a restore preview dialog, the collaboration session (a restore message), manual
- Scope of a restore (owner decision 2026-12-18, following how whiteboards such as Miro restore a board): the diagram and the changes of entities and connections made through this diagram since the state; changes made elsewhere stay and are named in the preview
- Every state of the history can be compared and restored – a checkpoint or the end of an automatic version (owner decision 2026-12-18)
- Checkpoints are only renamed, never deleted (owner decision 2026-12-18, BR-DG-06)
- Database changes: a table for checkpoints, a table marking restores, the position from which the operation log of a diagram is complete; the operation log of `saveDiagramView` gains the old values (design D7 of the change)

## Definition of Done

- [x] Acceptance criteria met
- [ ] Code review by a second person
- [x] Tests written (unit, integration, story)
- [x] Documentation updated (manual)
