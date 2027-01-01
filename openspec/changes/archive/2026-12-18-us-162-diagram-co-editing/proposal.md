# Proposal

## Why

Change 3 of S22 (owner decisions 2026-12-17): after the spike (US-160) and the collaboration session with presence (US-161), several participants edit the same diagram at the same time (US-162, UC-24 steps 3 to 6). Every change becomes an operation that the server orders, checks, applies and saves at once; the others see it live. Explicit saving in the canvas ends. The owner decided on 2026-12-17 to convert the layout and every repository change made in the canvas in this one change.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) |
| User Stories | [US-162: Edit a diagram together](../../../../requirements/user-stories/US-162-diagram-co-editing.md), [US-160: Collaboration spike](../../../../requirements/user-stories/US-160-collaboration-spike.md) (manual coverage, `done`) |
| Requirements | [REQ-199: Concurrent editing with automatic merge](../../../../requirements/req/REQ-199-co-editing-automatic-merge.md), [REQ-203: Authorization and audit of collaboration sessions](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-202: Latency and scale](../../../../requirements/req/REQ-202-collaboration-latency-scale.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047: Architecture of real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md), [ADR-032: Authorization model](../../../../adrs/ADR-032-authorization-model.md), [ADR-033: Audit trail hardening](../../../../adrs/ADR-033-audit-trail-hardening.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Protocol:** the collaboration session of US-161 carries operations: the client sends `op`, the server answers the sender with `ack` or `reject` and sends every participant `applied` in server order, filtered by the property values the participant may read (D1, D2, D8).
- **Operations:** the layout (shapes, edges, bend points, nesting, lanes, hierarchy lines, BPMN attributes) and every repository change the canvas makes (new entities and connections, name, description and values, parents, assignments, "Realized By", n-connections, deletion from the repository) are operations; the operations of one gesture form a batch, all or none; each is checked with the rules and in the order of answers of `saveDiagramView` against the current server state by one rule service shared with the save, and applied in its own transaction (D2 to D4). While the diagram has conflicts of its viewpoint, only removals are accepted, as the save accepts only a layout without conflicts.
- **Merge:** per attribute, the last operation in server order wins; removals are tombstones; the version check of interactive entity edits gives way to this rule inside the session (D5).
- **Operation log and versions:** every accepted operation is stored in the operation log of the diagram and audited; versions group the operations of one author on one object (the layout, or an entity or connection changed through the diagram) and close after 2 minutes idle, 15 minutes at most, or when the author leaves (both in the system settings); the entity history stays append-only with one entity version per change, grouped by the diagram history (D6, D7).
- **Undo:** Ctrl+Z, Cmd+Z and "Undo" in the toolbar undo the last own gesture unless another participant changed the same attribute since; an own creation is undone as a soft delete unless another participant changed or referenced it; a deletion from the repository is not undone (D9).
- **Mandatory values:** the server keeps the strict rule; the details panel of an incomplete entity keeps its inputs pending and sends them in one batch once every mandatory value is filled (D3, D11).
- **Large values:** a value too large for a frame is uploaded with `POST /diagrams/{id}/collaboration/values` and the operation carries a single-use token (D13).
- **Entity history:** the change history of an entity (SCR-026, and the portal history of SCR-051) groups the entity versions of one version per author into one expandable entry; restore stays on single versions (D7).
- **Write access:** the sweep of US-161 also checks `entity:write`; a participant who loses it becomes a reader within 5 s (D10).
- **Frontend:** the canvas applies its operations optimistically and rebases them on the server order; "Save", "Unsaved changes" and the conflict dialogs go; a lost connection shows the saved state and names the changes not saved (D11).
- **History:** a new diagram history (SCR-072) shows the versions per author with their operations (D7).
- **Manual:** the diagram page describes co-editing and undo and covers the spike US-160.

## Out of Scope

- Offline editing with a queue and merge on reconnect (change 4): in this change, unsaved operations of a lost connection are reported, not replayed.
- Sticky notes and comment threads (change 5), checkpoints and the restore of diagram versions (change 6), live changes outside diagrams (change 7), documents (change 8).
- Redo.
- Horizontal scaling (ADR-047 follow-up).

## Capabilities

### New Capabilities

- `diagram/collaboration-editing`: operations of a co-edited diagram, their checks and application in server order, the operation log, versions per author, undo of own operations, the diagram history and the end of write access

### Modified Capabilities

- `diagram/diagram-canvas`: the canvas saves continuously; "Save" and the unsaved-changes dialogs go
- `diagram/diagram-canvas`: the audit `diagram.layout-saved` stays with `saveDiagramView`; the canvas is audited per operation
- `diagram/diagram-entity-details`: changes in the details panel are operations; the version check applies outside the session only; the changes of one batch on one entity are one entity write
- `diagram/collaboration-session`: the frame limit
- `diagram/collaboration-operations`: the operation kinds of the spike give way to those of `diagram/collaboration-editing`
- `diagram/diagram-viewpoint-change`: the viewpoint change resyncs open sessions; conflicts in the session
- `diagram/bpmn-pools-and-lanes`: the audit of collapsing
- `repository/entity-history`: diagram session groups in the API and on the page "Change history"
- `portal/portal-entity-lineage-history`: diagram session groups in the portal

## Impact

- Contract: the session messages of `getDiagramCollaboration` (frame limit 262,144 bytes), `getDiagramView` (`operationSeq`), `GET /diagrams/{id}/history`, `GET /diagrams/{id}/history/{versionId}` and `POST /diagrams/{id}/collaboration/values` (new), `sessionGroup` in `getEntityHistory` and `getPortalEntityHistory`, the two version windows in the system settings
- Database: `diagram_operations`, `diagram_versions`, the operation counter of `diagrams`, two columns in `system_settings`; the entity history tables are unchanged
- Data model: `docs/data-model.puml`, `business-objects/diagram.md`
