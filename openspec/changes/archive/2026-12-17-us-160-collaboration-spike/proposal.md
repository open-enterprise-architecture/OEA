# Proposal

## Why

ADR-047 chose server-ordered operations with client rebase for real-time collaboration and made a spike its gate: the client rebase in Vue Flow and the latency of REQ-202 with 20 simulated participants must be confirmed before further collaboration work (US-160). This is change 1 of the eight changes of S22 (owner decision 2026-12-17).

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) |
| User Stories | [US-160: Validate the collaboration architecture](../../../../requirements/user-stories/US-160-collaboration-spike.md) |
| Requirements | [REQ-199: Concurrent editing with automatic merge](../../../../requirements/req/REQ-199-co-editing-automatic-merge.md), [REQ-202: Latency and scale](../../../../requirements/req/REQ-202-collaboration-latency-scale.md) |
| ADRs | [ADR-047: Architecture of real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md), [ADR-007: Canvas library](../../../../adrs/ADR-007-canvas-library.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Operation model** for diagrams in the frontend (`features/diagram/collab/`): the operations `shape.add`, `shape.move`, `shape.resize`, `shape.delete` and `entity.rename`, applied per attribute in server order with deletions as tombstones (D1, D2). It is kept and used by change 3.
- **Client rebase** (D3): a participant keeps the confirmed state and its pending operations; the displayed state is the confirmed state with the pending operations applied again after every operation from the server.
- **Canvas adapter** (D4): maps the displayed state to Vue Flow nodes and keeps a shape the participant is dragging under the pointer.
- **Relay prototype in the backend test scope** (D5): a WebSocket endpoint that orders operations per diagram and relays them and pointer positions, with a latency test of 20 participants and 150 shapes. Production code gets no endpoint and no new dependency in this change.
- **Result in ADR-047** (D6): the measured p95 values, the convergence runs and the decision whether ADR-047 holds.

## Out of Scope

- The production collaboration session, its authentication, authorization and origin check (REQ-203), presence and pointers in the user interface (change 2 of S22)
- Edges, nesting, lanes, new entities and the shape limit per diagram in operations (change 3)
- Persistence of operations, the operation log, versions per author, continuous saving and undo (change 3)
- Resynchronisation after reconnect and the offline queue, REQ-202 AC4 (change 4)
- Measurement on the reference hardware of REQ-074 and the nightly performance run; the spike measures in CI and locally
- Live changes outside diagrams and text in documents (changes 7 and 8)

## Capabilities

### New Capabilities

- `diagram/collaboration-operations`: the operations of co-edited diagrams, their application in server order, and the client rebase that makes all participants converge

### Modified Capabilities

None.

## Impact

- `frontend/src/features/diagram/collab/` (new), with unit tests and a story whose play function drags in Chromium
- `backend/pom.xml`: `spring-boot-starter-websocket` (Apache-2.0) in the test scope; not distributed, so `THIRD-PARTY-LICENSES.md` does not change (change 2 moves it to the main scope)
- `backend/src/test/java/io/oea/collab/spike/` (new): relay prototype and latency test
- `adrs/ADR-047-real-time-collaboration.md`: validation result
- No change to `api/openapi.yaml`, Flyway, the data model or screens
