# Design

## Context

ADR-047 (option 3) lets clients send operations on the OEA model over WebSocket. The server orders them, checks them, applies them per attribute and relays them; clients apply their own operations at once and rebase them on the server order. The ADR makes a spike the first task: confirm the client rebase in Vue Flow and the latency of REQ-202 with 20 simulated participants, and revisit the ADR if that fails.

Today the canvas (`DiagramCanvas.vue`, `state/canvasModel.ts`) edits a local copy and saves explicitly with `If-Match`. There is no WebSocket in the backend, and the event stream `getEventStream` is planned only.

## Goals / Non-Goals

Goals:

- An operation model and a client rebase that later changes build on, with randomized convergence tests (REQ-202 AC5).
- Evidence that the rebase works in Vue Flow while a participant drags (US-160 AC3).
- A latency measurement of the relay with 20 participants and 150 shapes (REQ-202 AC1, AC2).

Non-goals: authorization, persistence, the production endpoint, user interface, reconnect (changes 2 to 4).

## Decisions

### D1 – Operations

An operation has a `clientId` (participant connection), a `clientSeq` (counting per client from 1) and one of these kinds:

| Kind | Target | Attribute written |
|---|---|---|
| `shape.add` | new shape ID (client-generated UUID, as today) | the whole shape: ID of an existing entity, x, y, width, height |
| `shape.move` | shape ID | `position` (x and y together) |
| `shape.resize` | shape ID | `size` (width and height together) |
| `shape.delete` | shape ID | tombstone |
| `entity.rename` | entity ID | `name` |

Position and size are one attribute each, so a move never mixes the x of one participant with the y of another. Values use the units and limits of `DiagramShape` in `api/openapi.yaml` (pt, at most two decimals, x and y within −100000 to 100000, width and height within 1 to 10000); a name follows the entity write (not blank, at most 255 characters, as `DiagramNewEntity.name` and the spec `repository/entity-write`). The TypeScript model takes the limits from `CANVAS_LIMITS` in `api/diagramView.ts` (`entityName` included) instead of repeating the numbers. A gesture is one operation (ADR-047): a drag sends the final position, a rename the text when the field is left. Pointer positions are not operations; they are relayed and never ordered or stored.

Edges, parents, nesting, lanes, new entities and the other shape fields follow in change 3 with the same rules, as does the limit of 2000 shapes per diagram; the spike limits itself to the five kinds above on shapes of existing entities, which cover US-160 and UC-24 steps 3 to 6. A move of a container that today moves its nested shapes along (`moveTree` in `canvasModel.ts`) is therefore not part of the spike; change 3 decides how such a gesture maps to operations.

### D2 – Application in server order

The server checks each operation against the state at its turn. An operation it accepts gets the next `serverSeq` of the diagram (gap-free, from 1) and is sent to all participants; a dropped operation gets no `serverSeq`, changes nothing and is reported to its sender only, with its `clientSeq` and a reason. The state is applied operation by operation in `serverSeq` order:

- **Per-attribute last writer wins:** an operation sets its attribute; the operation with the higher `serverSeq` wins. Different attributes of the same shape or entity never overwrite each other (REQ-199 AC1).
- **Tombstones:** `shape.delete` marks the shape deleted. Later `shape.move`, `shape.resize` and `shape.delete` of the shape are dropped with the reason `deleted` (REQ-199 AC3). A `shape.add` with the ID of a known shape, deleted or not, is dropped with `duplicate`. Deleting a shape leaves its entity (spec `diagram/diagram-canvas`), so `entity.rename` stays possible.
- **Unknown targets:** an operation on a shape the diagram never had, or a rename of an entity that no shape of the diagram, deleted or not, shows, is dropped with `unknown`.
- **Invalid values:** a value outside the limits of D1 or with more than two decimals, or a blank or over-long name, is dropped with `invalid`.
- **Deterministic:** the application is a pure function of the previous state and the operation, the same in the TypeScript model and in the Java prototype.

### D3 – Client rebase

A participant holds:

- the **confirmed state** at the highest `serverSeq` it has applied;
- the **pending** list of its own operations not yet confirmed, in `clientSeq` order.

The displayed state is the confirmed state with the pending operations applied in order. On an `applied` operation from the server:

1. apply it to the confirmed state;
2. if it is the participant's own (same `clientId`), remove the pending operation with its `clientSeq`;
3. recompute the displayed state from the confirmed state and the remaining pending operations.

On a `dropped` message the pending operation with that `clientSeq` is removed, the displayed state is recomputed and the drop is reported to the participant. Pending operations whose target the confirmed state has deleted are removed and reported at once; the later `dropped` of the server for them finds nothing pending and is ignored. Operations arrive at every client in `serverSeq` order; a gap means a lost message and is out of scope of the spike (change 4 resynchronizes).

Convergence follows: once all pending lists are empty, every participant holds the state obtained by applying all operations in `serverSeq` order (D2).

The module is pure TypeScript in `frontend/src/features/diagram/collab/` (`operations.ts`, `apply.ts`, `rebase.ts`) without Vue dependencies.

### D4 – Canvas adapter for Vue Flow

`collab/vueFlowAdapter.ts` maps the displayed state to Vue Flow nodes using the existing conversions of `canvasModel.ts` (`ptToPx`, and `pxToPt` with `limitPosition` for the release, as `dragStop` in `DiagramCanvas.vue` does). `fromView` is not used: it converts a `DiagramShape` of the REST view, not the collaboration state. `DiagramCanvas.vue` passes `nodes` as a computed list, so a recomputation during a drag sets the dragged node back to the computed position; this is the risk the spike has to rule out. While the participant drags a shape (`node-drag-start` to `node-drag-stop`), the adapter therefore emits for that node the last position Vue Flow reported for it and updates all other nodes; at the release it sends `shape.move` (D1) and the node follows the displayed state from then on. A remote `shape.delete` of the dragged shape ends the drag and removes the node.

The adapter is not wired into `DiagramCanvas.vue` yet; change 3 replaces the explicit save with it. The existing canvas tests emit `node-drag-stop` without a real drag, which cannot show whether Vue Flow keeps the node under the pointer. The spike therefore proves the drag in a real browser: a story of the adapter with Vue Flow (`collab/CollabCanvas.stories.ts`, not a screen of `docs/screens/SCREENS.md`) whose play function drags a node with real pointer events in Chromium (`npm run test:stories`) while remote operations arrive (D7). The mapping logic is covered by unit tests in jsdom.

### D5 – Relay prototype in the test scope

`backend/src/test/java/io/oea/collab/spike/` holds:

- a Spring WebSocket handler (`spring-boot-starter-websocket`) registered by a `@TestConfiguration` that only the latency test imports, in a minimal context of its own (embedded server and WebSocket, without the OEA application, its security filter chain and the database); a `@TestConfiguration` is excluded from component scanning, so no other test context of `io.oea` registers the handler;
- per diagram a sequencer that assigns `serverSeq` under a lock, applies D2 to an in-memory state of 150 shapes, and broadcasts the operation, or the drop to the sender only;
- the pointer relay to all other connections of the diagram, unordered.

Messages are JSON text frames: `{"type":"op", ...}`, `{"type":"pointer","x":..,"y":..}`, and from the server `{"type":"applied","serverSeq":..,"op":..}`, `{"type":"dropped","clientSeq":..,"reason":..}`, `{"type":"pointer","clientId":..,"x":..,"y":..}`. This is the spike protocol; change 2 specifies the production protocol and may change it.

The dependency is added to `pom.xml` in the **test scope**. Decision of the check of the cut: the main scope would put `spring-websocket` and `spring-messaging` into the distributed artifact and `THIRD-PARTY-LICENSES.md` before the gate has passed, with no production use, and would need its own proof that the security filter chain stays unchanged. If the gate fails, the dependency would ship unused. Change 2 moves it to the main scope together with the production endpoint, its authentication and origin check (REQ-203 AC6, REQ-187) and the license update. In the test scope the license plugin excludes it (`excludedScopes`), so `THIRD-PARTY-LICENSES.md` does not change; `tomcat-embed-websocket` is already distributed.

### D6 – Measurement and gate

The latency test (`io.oea.collab.spike.CollaborationRelayLatencyIT`, an `*IT` run by failsafe as the latency tests of `io.oea.performance` are, in CI in the job "Backend Cucumber") connects 20 clients (`StandardWebSocketClient`) to one diagram with 150 shapes:

- **Pointer:** each client sends 20 pointer positions per second for 10 s; the latency of each relayed pointer is measured from the send time stamped in the message to the receipt at each other client (same JVM clock).
- **Change:** each client sends one `shape.move` per second for 10 s on random shapes; measured from send to `applied` at each other client.

The test reports p50, p95 and p99 per kind and asserts the critical thresholds of REQ-202 (pointer p95 < 500 ms, change p95 < 2 s), so that CI fails only on a clear failure. The measured values of a CI run and a local run are entered in ADR-047 under "Validation result", together with the convergence runs (D7).

**Gate:** if a critical threshold is exceeded, convergence fails, or the drag test of D4 cannot hold the dragged shape, the result goes to the owner and the further changes of S22 wait until ADR-047 is revisited. A p95 between the target and the critical threshold (pointer 150 to 500 ms, change 500 ms to 2 s) also goes to the owner, who decides before change 2 starts whether S22 continues (owner decision 2026-12-17). Only a p95 at or below the target lets change 2 start without the owner.

### D7 – Tests

- **Apply (unit, `it.each`):** each kind and each drop reason; both sides of each limit, for x and y and for width and height (position −100000 and 100000 accepted, −100000.01 and 100000.01 dropped with `invalid`; width and height 1 and 10000 accepted, 0.99 and 10000.01 dropped); 12.34 accepted, 12.345 dropped; a name of 1 and of 255 characters accepted, a blank name and one of 256 characters dropped.
- **Rebase (unit):** own operation confirmed; own operation dropped by the server; remote operation on another attribute keeps the pending value displayed; remote operation on the same attribute is overridden in the display by the pending one until the own operation is ordered after it; remote delete drops pending operations and reports them; concurrent rename and move (US-160 AC2).
- **Convergence (unit, randomized, seeded):** 20 simulated clients, 150 shapes, 500 random operations per run of all five kinds, invalid values and stale targets included, with random delivery delays, a simulated sequencer; 200 runs with fixed seeds; every run ends with identical displayed states equal to the server state, and every operation that was not overwritten or dropped is visible (US-160 AC1). The seed of a failing run is printed.
- **Canvas adapter (unit, jsdom):** displayed state to nodes in px; the dragged node keeps the last reported position while the others follow; the release creates one `shape.move` within the limits.
- **Canvas drag (browser, story play function in Chromium):** Vue Flow with the adapter; a real pointer drag of a node, during which 20 remote moves of the dragged shape and of others arrive; the dragged node stays under the pointer, the others move; after the release and the confirmation, the node shows the server value; a remote delete during a second drag removes the node and ends the drag (US-160 AC3).
- **Relay (Java):** the latency test of D6; a sequencer test that 20 concurrent senders produce gap-free `serverSeq` values and the same final state as a sequential application of the same order.

## Assumptions

- Latency is measured in one JVM on loopback; it covers the server ordering and relay but not the network. REQ-202 measures end to end on reference hardware, which stays with the planned nightly run.
- The Java prototype and the TypeScript model implement D2 separately; change 3 moves D2 into production code in `core` and keeps the TypeScript model as the client side.
- The relay prototype has no authentication, authorization or origin check (REQ-203); it exists only in the test scope and in its own test context. Change 2 specifies them for the production endpoint.
- The gate is passed when the p95 values stay below the critical thresholds of REQ-202; values between the target and the critical threshold are recorded in ADR-047 and do not stop S22 (to be confirmed by the owner, see the report of the check of the cut).

## Risks / Trade-offs

- **Throwaway code:** the Java relay is test code and will be replaced in change 2. The operation model, D2 and the rebase are kept.
- **Same-attribute flicker:** a participant briefly sees its own value, then the winner of the server order. This is the expected behavior of D2 and is measured, not hidden.
- **CI variance:** thresholds are asserted at the critical level only; the target values are compared in the ADR.

## Migration Plan

None. No database, contract or production behavior changes.

## Open Questions

None.
