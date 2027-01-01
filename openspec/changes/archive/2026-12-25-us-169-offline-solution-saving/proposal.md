# Proposal

## Why

Change 7c of S22, owner decisions of 2026-12-23 and 2026-12-25. A diagram can be edited without a connection (US-164). In a solution, saving without a connection fails today with "backend unreachable" and the input is lost with the page.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) (A2, E1) |
| User Story | [US-169: Save changes of a solution while offline](../../../../requirements/user-stories/US-169-save-solution-changes-offline.md) |
| Requirements | [REQ-199](../../../../requirements/req/REQ-199-co-editing-automatic-merge.md) (AC4), [REQ-203](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-040](../../../../requirements/req/REQ-040-capture-entity-deltas.md), [REQ-130](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047](../../../../adrs/ADR-047-real-time-collaboration.md), [ADR-052](../../../../adrs/ADR-052-optimistic-locking-shared-resources.md), [ADR-032](../../../../adrs/ADR-032-authorization-model.md) |
| Sprint / Milestone | S22 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Saving:** the dialogs "New entity", "Modify entity" and "Edit proposed entity", the properties panel in the state of a solution, "Retire" and "Remove" keep their change on the device when the server cannot be reached (D1, D2, D3).
- **Merge:** on reconnect the client merges per attribute; the value saved online wins (D4).
- **Changes not applied:** a list on the solution page with "Apply", "Edit" and "Discard" (D5).
- **Display:** kept changes in the list "Changes" and in the baseline, a status in the main window (D6).
- **Device store:** the encryption, the store and the logout question of US-164 move to `shared/offline` and serve both; solutions get a database of their own beside that of diagrams (D2, D7).
- **Contract:** `getOfflineKey` also with `solution:write` (D8). No other change of the API, no migration.

## Capabilities

### New Capabilities

- `solution/solution-offline`

### Modified Capabilities

- `diagram/collaboration-session` (requirement "Offline key")

## Out of Scope

- Direct changes of the repository in the properties panel or elsewhere (owner decision 2026-12-25).
- Go-live, resolving conflicts and open issues, documents and plateaus of a solution without a connection.
- Starting the application without a connection (no service worker); data the window has not read before.
- The go-live of a plateau: it stays as it is, and kept changes of its solutions end in "Changes not applied" (D6).
