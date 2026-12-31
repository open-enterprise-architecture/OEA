# US-101: Fully Restore an Entity to an Earlier State

**ID**: US-101
**Story Points**: 5
**Status**: done
**Sprint**: S13
**Implementation**: OpenSpec change `us-101-entity-restore`, commit 9c05f64 (#284) – `previewEntityRestore` and `restoreEntity` (`entity:write`, `entity:restore`, `If-Match` required): name, description, logical flag and restorable properties set to the target version, write-protected, unmapped and no longer valid values kept and listed, empty mandatory values warned and marked; "Restore this version" on SCR-026 opens the modal SCR-027 with the diff (AC1–AC3)

## Story

As Kurt – Lead Enterprise Architect, I want to reset an entity to any earlier state and see a confirmation dialog with a diff while doing so, so that I can reliably and traceably undo erroneous changes.

## Reference

**Use Case**: [UC-15](../use-cases/UC-15-restore-entity-state.md)
**Persona**: Kurt – Lead Enterprise Architect (SH-03)
**Requirements**: [REQ-101](../req/REQ-101-entity-full-restore.md)

## Acceptance Criteria

**AC1** (Restore to earlier state):

- When: I restore an entity to version v3
- Then: `name`, `description`, and `properties` are set to v3 values; `id` is unchanged

**AC2** (Confirmation dialog with diff):

- When: I initiate the restore
- Then: the dialog shows which fields differ between the current state and the target version

**AC3** (Cancel without change):

- When: I cancel the dialog
- Then: the entity remains unchanged

**AC4** (Not restorable):

- When: a value cannot be restored, because I may not write it, the property is no longer mapped or the value is no longer valid
- Then: it keeps its current value and is listed with the reason

**AC5** (Changed meanwhile):

- When: somebody changed the entity while the dialog is open
- Then: nothing is restored, and the dialog shows the new differences

## Definition of Done

- [ ] AC1–AC5 fulfilled
- [ ] Tests present
- [ ] Code review; linter green; entered in trace matrix
