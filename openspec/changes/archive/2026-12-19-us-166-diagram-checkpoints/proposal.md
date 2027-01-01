# Proposal

## Why

This is change 6 of S22. Continuous co-editing removed the explicit save in the canvas. Teams need a way to record an agreed state of a diagram, such as the result of a workshop, compare later states with it and return to it (UC-24 steps 12 and 13, REQ-204).

The owner decided the following on 2026-12-18:

- Every state of the history can be compared and restored: a named checkpoint or the end of an automatic version. Checkpoints are highlighted.
- A restore resets the diagram and the changes of entities and connections made through this diagram since that state, as a whiteboard such as Miro restores its own board. Changes made elsewhere stay and are named.
- Entities and connections created through the diagram since that state are deleted softly, and those deleted through it are restored.
- A preview lists every change, the other diagrams concerned and what is skipped, before the restore.
- Checkpoints are only renamed, never deleted.
- The comparison is marked on the read-only canvas, with a list of the differences.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) (steps 12 and 13) |
| User Story | [US-166: Name, compare and restore states of a diagram](../../../../requirements/user-stories/US-166-diagram-checkpoints.md) |
| Requirements | [REQ-204: Named checkpoints of diagrams](../../../../requirements/req/REQ-204-diagram-checkpoints.md), [REQ-199: Concurrent editing with automatic merge](../../../../requirements/req/REQ-199-co-editing-automatic-merge.md), [REQ-203: Authorization and audit of collaboration sessions](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047: Architecture of real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md), [ADR-052: Optimistic locking on shared mutable resources](../../../../adrs/ADR-052-optimistic-locking-shared-resources.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Checkpoints:** a holder of `entity:write` names the current state of a diagram, with a name of 1 to 200 characters that is unique within the diagram regardless of case, and can rename it later with `If-Match` (ADR-052). Checkpoints are listed highlighted in the history and are never deleted (D1).
- **States:** a state is a position in the operation log, either a checkpoint or the end of a version. The state of the diagram at a position is reconstructed from the current state and the old values of the later operations (D2). The operation log is completed so that every row carries its old values, also for `saveDiagramView`; states before this change are not reconstructable (D7).
- **Comparison:** a reader compares a state with the current state. The server returns the differences; the canvas shows them read-only and marked, with a list of the differences (D3).
- **Restore with preview:** a holder of `entity:write` restores a state after a preview. The preview lists the following:
  - the layout changes;
  - the entity and connection changes made through this diagram that are reset;
  - the entities and connections that are deleted softly or restored;
  - the other diagrams that show changed entities;
  - what is skipped, with its reason: changed or deleted outside the diagram since, used elsewhere, a missing permission, read-only, blocked by open issues, or not allowed by the current viewpoint.

  The restore needs `If-Match` with the diagram version of the preview and is applied in one transaction as operations of the restoring person, with new versions, an audit entry and a live update to all participants. It cannot be undone (D4, D5).
- **Manual:** the history and checkpoints, in English and German.

## Capabilities

### New Capabilities

- `diagram/diagram-checkpoints`: naming and renaming checkpoints, reconstructing, comparing and restoring states, the preview, and the checkpoints and comparison in the history and on the canvas.

### Modified Capabilities

None.

## Impact

- **API:** `api/openapi.yaml` gains the following:
  - `listDiagramCheckpoints`, `createDiagramCheckpoint` and `renameDiagramCheckpoint`;
  - `compareDiagramState`, `previewDiagramRestore` and `restoreDiagramState`;
  - the session message `restored`;
  - the mark of a restore on `DiagramHistoryVersion`.
- **Database:** the new tables `diagram_checkpoints` and `diagram_restores`, the column `diagrams.reconstructable_from_seq`, and the close reason `restore` of `diagram_versions`.
- **Backend:**
  - the completed operation log of `saveDiagramView` and of repository deletions;
  - the state reconstruction from the operation log;
  - the comparison;
  - the planning of a restore, with its preview and application through the operation path, the undo barrier and the replay rule for offline changes;
  - the audit events.
- **Frontend:**
  - checkpoints in the history panel (SCR-072);
  - the comparison mode of the canvas (SCR-021) with the difference list;
  - the restore preview dialog;
  - the handling of `restored`.
- **Security:**
  - Naming, renaming and restoring need `entity:write` and a person. A soft deletion needs `entity:delete`, and a restore of a deleted entity needs `entity:restore`; without them the item is skipped and named. Property writes keep the property permissions.
  - Comparing needs `entity:read`, and the property values are filtered per reader.
  - Creating, renaming and restoring are audited, and every entity write of a restore with its own event.
  - Limits: 1000 checkpoints per diagram, names of 200 characters, 20,000 differences per comparison and 5,000 operations per restore.
