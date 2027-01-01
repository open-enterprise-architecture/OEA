# Proposal

## Why

Change 7b of S22 (owner decisions 2026-12-23): diagrams show who is there and merge concurrent edits; in all other views a person neither sees who else is there nor learns that somebody edits the same delta. A concurrent save of a delta is refused with 412 and the input has to be entered again (UC-24 A2, REQ-197 AC2, REQ-198 AC3).

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) |
| User Stories | [US-168: See who else is here and edit a delta together](../../../../requirements/user-stories/US-168-presence-and-concurrent-editing.md) |
| Requirements | [REQ-197: Presence and pointers](../../../../requirements/req/REQ-197-presence-and-pointers.md), [REQ-198: Live display of changes](../../../../requirements/req/REQ-198-live-changes-everywhere.md), [REQ-202: Latency and scale](../../../../requirements/req/REQ-202-collaboration-latency-scale.md), [REQ-203: Authorization and audit](../../../../requirements/req/REQ-203-collaboration-security.md) |
| ADRs | [ADR-047: Real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md), [ADR-032: Authorization](../../../../adrs/ADR-032-authorization-model.md), [ADR-052: Optimistic locking](../../../../adrs/ADR-052-optimistic-locking-shared-resources.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Presence (D1 to D4):** a WebSocket connection per open object (`joinEntityPresence`, `joinCatalogPresence`, `joinDashboardPresence`, `joinSolutionEntityPresence`) for entities, catalogs, dashboards and an entity in the state of a solution, in the client and the web portal; participants with name and colour, and the field a person edits in the delta dialog.
- **Solutions in the event stream (D5):** the hints name solutions; the solution page and the entity details in the state of a solution follow them.
- **Merge in the dialog "Modify entity" (D6, D7):** changes of other attributes are taken over, a changed attribute the person also edits shows a notice with name and value, and the own value wins on saving. The contract gets `getSolutionDelta`, the code `DELTA_EXISTS` with the existing `deltaId` for a duplicate capture, and `lastEditedBy` of a delta and of each of its changes.
- **Audit (D9):** a save of a delta records exactly the attributes it changed, with old and new value and restricted values encrypted.
- **Manual:** presence and concurrent editing in en and de; the installation guide names the second WebSocket path.

## Out of Scope

- Saving the delta dialog offline (US-169, change 7c); documents (change 8).
- A row marker in catalogs: no row is edited in place.
- Presence in the dialog "New entity": the proposed entity does not exist for others before it is saved.
- Merging concurrent arrangements of a dashboard: saving keeps its version check (ADR-052); presence shows who else is there.
- The pages of plateaus and the overview of solutions: they stay as today.

## Capabilities

### New Capabilities

- `platform/presence`: who has an object open and which field they edit, authorization, limits and end of a presence connection

### Modified Capabilities

- `platform/event-stream`: hints for solutions
- `platform/live-views`: solution page and entity details in the state of a solution
- `solution/solution-deltas`: concurrent editing of a delta, reading one delta, the duplicate answer
- `platform/optimistic-locking`: the dialog "Modify entity" merges instead of showing the conflict notice

## Impact

- `api/openapi.yaml`: the four presence handshakes (tag `Presence`) with their message schemas, `ChangesEvent.solutions`, `getSolutionDelta`, `DELTA_EXISTS` with `deltaId`, `SolutionDelta.lastEditedBy`, `SolutionDeltaChange.lastEditedBy`
- `backend/`: `app/presence/`, `api/presence/`, a shared handshake helper in `api/`, `app/live/`, `app/solution/`
- `frontend/`: `shared/presence/`, catalog, dashboard, entity, portal and solution pages, `SolutionModifyDialog`
- `manual/` (en, de), `docs/screens/SCREENS.md`
- Flyway V76: `entity_delta_property_values.edited_by`; `docs/data-model.puml`, `business-objects/solution.md`
