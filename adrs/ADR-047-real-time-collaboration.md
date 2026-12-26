# ADR-047: Architecture of Real-Time Collaboration

**Status**: accepted
**Date**: 2026-10-28
**Deciders**: [Lukas Mathis – Repository Owner](../MAINTAINERS.md)
**Consulted**: Solution Architect, Security Engineer
**Informed**: all contributors

## Context and Problem

The repository owner asked on 2026-10-28 for collaborative work: participants see each other's mouse pointers, follow changes live everywhere, edit the same diagram at the same time with automatic merge, and leave sticky notes and comment threads in diagrams ([UC-24](../requirements/use-cases/UC-24-collaborate-in-real-time.md), REQ-197 to REQ-204, [§21.10](../concept/70-platform/21-api-architecture.md); priority *should*, after the MVP).

The current architecture does not support this:

- The backend is a Spring Boot application with a REST API and an event stream planned as Server-Sent Events (concept §21.5, issue #26: WebSocket "optional from v2.0").
- The canvas (Vue Flow, ADR-007) in the client app (Electron, ADR-009) and the web portal saves explicitly (UC-10 step 9); concurrent edits would overwrite each other (REQ-032 mentions optimistic locking).
- Property-level authorization (§21.8, REQ-126) must hold for every participant, so the server has to see and filter every change – a purely peer-to-peer replication between clients is not possible.

Three questions need a decision: how concurrent edits are merged, where the merge runs, and how presence and edits travel between clients.

## Decision Drivers

- **No lost changes** without locks (owner decision: real co-editing, REQ-199)
- **Authorization per participant and per property** on every operation (REQ-203); the server must understand the content it relays
- **One backend runtime**: a single Maven module and deployment unit (ADR-027); every additional service increases the operator's effort (SH-06)
- **Persistence as regular versions** of entities, connections and diagrams with audit trail (§11, §21.8), not as an opaque document only the collaboration layer understands
- **Text and structure**: diagrams are structured (shapes with attributes); documents (arc42, UC-09) need character-level merging of text
- **Offline work** in the client app with merge on reconnect (UC-24 E1)
- **Latency and scale** of REQ-202 (≤ 150 ms pointers, ≤ 500 ms changes, 20 participants per diagram)

## Considered Options

### Option 1: CRDT library (Yjs) in a separate collaboration service

A Node.js service (for example with Hocuspocus) holds the Yjs documents of open diagrams and documents, relays updates over WebSocket and asks the backend for permissions; the backend stores snapshots and derives repository changes.

- **Pro**: mature, widely used CRDT including text; offline merge built in; client bindings exist
- **Pro**: fast to a working prototype
- **Con**: second runtime and deployment unit next to the backend (contradicts the single-module setup of ADR-027; more operator effort)
- **Con**: Yjs documents are opaque binary structures; filtering hidden properties per participant and turning updates into audited repository versions needs a translation layer in both directions
- **Con**: authorization is split between two services

### Option 2: CRDT library inside the backend (Automerge through its Java binding)

The backend holds Automerge documents per open diagram or document and relays changes over WebSocket from the same Spring Boot application.

- **Pro**: one runtime; merge, authorization and persistence in one place
- **Pro**: CRDT including text; offline merge on the client with the JavaScript implementation
- **Con**: the Java binding is a native library (Rust through JNI) with a smaller user base; maturity and container compatibility have to be verified
- **Con**: same filtering problem as option 1: a replicated document contains everything, so hidden properties must be kept out of the shared document and delivered separately

### Option 3: Server-ordered operations on the OEA model, text CRDT only for documents

The backend defines collaboration operations on its own model (add/move/resize/delete shape, set attribute, add note, …). Clients send operations over WebSocket; the server orders them, checks permissions per operation and attribute, applies them (per-attribute last-writer-wins by server order, deletions as tombstones), persists them as versions per author and time window, and sends each participant the operations filtered to what they may read. Clients apply their own operations optimistically and rebase them on the server order. Only free text in documents uses a text CRDT (Yjs or Automerge for the text fields), relayed by the backend.

- **Pro**: one runtime; the server understands every operation, so authorization per property and audit come naturally (REQ-203)
- **Pro**: persistence stays in the repository model (entities, connections, diagram layout) instead of opaque documents
- **Pro**: diagram attributes are atomic values (position, name, colour) – per-attribute ordering by the server keeps all non-conflicting changes and resolves conflicting ones deterministically, which is what REQ-199 asks for diagrams
- **Con**: own protocol and client logic (optimistic apply and rebase) to build and test, including randomized convergence tests (REQ-202)
- **Con**: offline editing needs a queue of operations replayed on reconnect; long offline phases produce more "applied with notice" cases than a full CRDT
- **Con**: two mechanisms (operations for structure, CRDT for text)

### Option 4: Live display with locks per element

Changes are shown live, but an element being edited is locked for others.

- **Pro**: simplest; no merge logic
- **Con**: contradicts the owner decision for real co-editing (2026-10-28); waiting for locks disturbs workshops
- **Con**: locks of disconnected participants need timeouts

### Transport (all options)

WebSocket for the collaboration session (bidirectional, low latency, one connection per open object or multiplexed), authenticated with the regular session cookie and checked for origin at the handshake (REQ-187); SSE stays the event stream for committed changes to other views (REQ-198) and for integrations (§21.5).

## Decision

Chosen: **Option 3 – server-ordered operations on the OEA model, text CRDT only for documents**, with WebSocket for the collaboration session and SSE for the event stream (accepted by the repository owner on 2026-10-28).

**Rationale**: it is the only option in which the server understands every change, which REQ-203 (authorization per property, audit per author) and the persistence as regular repository versions require; it keeps one backend runtime (ADR-027). Diagrams consist of atomic attributes, for which server ordering per attribute delivers the automatic merge of REQ-199 without a general-purpose CRDT. Text in documents is the one place where character-level merging is needed; there a CRDT library is used for the text fields only.

**Validation**: the first task of the implementing change is a spike that confirms the client rebase in Vue Flow and the latency of REQ-202 with 20 simulated participants. If the spike fails, this ADR is revisited before further collaboration work.

### Version Granularity

Continuous editing is recorded on two levels, plus named checkpoints (owner decision of 2026-10-28):

1. **Operation log (traceability)**: every operation the server accepts is recorded with author, time, element, attribute and old and new value – in the audit trail (§21.8) and in the diagram's operation log, which keeps the server order for resynchronisation and point-in-time restore. A gesture is one operation: a drag records the final position, a renamed field is taken over when the participant leaves it. Pointer movements, selections and presence are not recorded.
2. **Versions (usability)**: a version groups the operations of **one author on one object** – the diagram, or an entity or connection changed through it. A version closes after **2 minutes** without a further operation of that author on that object, after **15 minutes** at the latest, or when the author leaves the diagram or loses the connection. Both durations are defaults the administrator can change. Every version therefore has exactly one author. Entity forms keep explicit saving (one version per save).
3. **Named checkpoints**: a participant who may edit the diagram can name the current state (for example "Workshop result 2026-10-28"). A checkpoint refers to a position in the operation log, appears highlighted in the history and can be compared and restored (UC-14, UC-15).

Restoring sets the whole diagram to the state at a version boundary or checkpoint; it is not limited to one author's changes, because selectively reverting one author would conflict with later changes of others. Undo works on single operations and only on one's own (UC-24 A3), independent of versions. The operation log follows the lifecycle of the diagram; its entries in the audit trail follow the audit retention (ADR-033).

### Permission to Comment

Commenting needs no separate permission: everyone who may read a diagram may open, answer and resolve comment threads (owner decision of 2026-10-28, BR-CT-01). Sticky notes are diagram content and need edit permission (BR-DN-02).

### Validation Result

The spike of US-160 (OpenSpec change `us-160-collaboration-spike`, 2026-12-17) ran the validation named above. Result: **the relay stays far below target locally and in CI; the convergence runs and the drag tests pass; ADR-047 holds.**

**Latency of the relay prototype** (20 participants, one diagram with 150 shapes; each participant sends 20 pointer positions per second and one `shape.move` per second for 10 s; measured from the time stamp of the sender to the receipt at every other participant, one JVM, loopback; test `io.oea.collab.spike.CollaborationRelayLatencyIT`, 76,000 pointer and 3,800 change deliveries per run, none lost):

| Kind | Run | p50 | p95 | p99 | Target (p95) | Warning | Critical |
|---|---|---|---|---|---|---|---|
| Pointer | local run 1 (2026-12-17, test alone) | 0.69 ms | 1.23 ms | 2.00 ms | 150 ms | 300 ms | 500 ms |
| Change | local run 1 (2026-12-17, test alone) | 1.09 ms | 7.66 ms | 9.10 ms | 500 ms | 1 s | 2 s |
| Pointer | local run 2 (2026-12-17, in `./mvnw verify`) | 0.64 ms | 1.09 ms | 1.35 ms | 150 ms | 300 ms | 500 ms |
| Change | local run 2 (2026-12-17, in `./mvnw verify`) | 0.95 ms | 4.70 ms | 8.63 ms | 500 ms | 1 s | 2 s |
| Pointer | local run 3 (2026-12-17, in `./mvnw verify` from a clean target) | 0.63 ms | 1.17 ms | 2.16 ms | 150 ms | 300 ms | 500 ms |
| Change | local run 3 (2026-12-17, in `./mvnw verify` from a clean target) | 0.97 ms | 7.34 ms | 8.69 ms | 500 ms | 1 s | 2 s |
| Pointer | CI (2026-12-17, job "Backend Cucumber" of PR #435) | 0.18 ms | 0.48 ms | 1.39 ms | 150 ms | 300 ms | 500 ms |
| Change | CI (2026-12-17, job "Backend Cucumber" of PR #435) | 0.35 ms | 1.07 ms | 1.96 ms | 500 ms | 1 s | 2 s |

All six local p95 values are far below the target values of REQ-202 (pointer at most 1.23 ms against 150 ms, change at most 7.66 ms against 500 ms); no local p95 lies above the target, or between target and warning or critical threshold. The runs differ only in the load of the machine. The CI run is also far below target (pointer 0.48 ms, change 1.07 ms), so nothing goes to the owner under the gate of the change.

**What the numbers do not show**: the measurement covers the ordering and relay in the server on loopback. It contains no network, no TLS, no reverse proxy, no authorization, no persistence and no browser rendering, and the machine is a development machine, not the reference hardware of REQ-074. REQ-202 measures end to end; that measurement stays with the planned nightly run. The numbers therefore show that the relay design is not a bottleneck at this scale, not that REQ-202 is met in production. Change 3 adds persistence of the operations to the path, and its latency has to be measured again.

**Convergence** (REQ-202 AC5, US-160 AC1): `convergence.spec.ts` runs 200 seeded runs of 20 simulated participants and 150 shapes, each with 500 random operations of all five kinds (invalid values, duplicate IDs, unknown and deleted targets included) and random delivery delays. All 200 runs end with identical displayed states at all participants, equal to the server state and to an independent last-writer fold of the accepted operations; every operation sequence is gap-free in `serverSeq`. Concurrent rename and move end with both values (US-160 AC2).

**Client rebase in Vue Flow** (US-160 AC3): the adapter (`vueFlowAdapter.ts`) keeps the dragged shape at the position Vue Flow last reported and updates all others; its mapping is covered by unit tests. The drag with real pointer events runs as a story play function in Chromium (`CollabCanvas.stories.ts`: 20 remote moves during a drag, and a remote delete of the dragged shape). Chromium does not start in the development environment of the spike, so the result is taken from the CI run of `npm run test:stories` of PR #435: both stories (`DragWhileOthersMove`, `RemoteDeleteDuringDrag`) passed.

**Latency with persistence (US-162, change `us-162-diagram-co-editing`, 2026-12-17).** `CollaborationEditingLatencyIT` replaces the relay prototype of the spike (its test-scope package was removed): 20 participants on one diagram of 150 shapes, each sending one `shape.set` and 20 pointers per second for 10 s through the real session with persistence (operation log, versions) and audit, authorization per operation and the check of the complete candidate layout. The latency of a change runs from the send of the operation to its `applied` message at each other participant; one JVM, loopback, database in a container.

| Kind | Run | p50 | p95 | p99 | Target (p95) |
|---|---|---|---|---|---|
| Pointer | local run (2026-12-17, `./mvnw verify`, test alone) | 0.44 ms | 0.82 ms | 8.20 ms | 150 ms |
| Change | local run (2026-12-17, `./mvnw verify`, test alone) | 22.07 ms | 50.57 ms | 55.49 ms | 500 ms |

All 3,800 change deliveries to the other participants arrived, the 200 operations were acknowledged without a rejection, and the log is gap-free (`operation_seq` = 150 + 200). With persistence the change latency is about 50 times that of the relay, and p95 stays at a tenth of the target. The server relays at most 30 pointers per second per participant (US-161), so 11,400 of 76,000 possible pointer deliveries are measured. The numbers show no network, no TLS and no reverse proxy, and the machine is a development machine, not the reference hardware of REQ-074.

**Frame limit and batch size (D1, D2 of the change).** The frame limit rises from 4,096 to 262,144 bytes (262,144 accepted, 262,145 closes with 1009) and a batch has at most 500 operations (500 accepted, 501 `invalid`); values larger than a frame go through the upload endpoint and `valueRef`. The rate limit is 20 messages and 500 operations per connection and second.

**Latency with drag positions (US-163, change `us-163-live-shape-movement`, 2026-12-18).** `CollaborationEditingLatencyIT` adds 20 `drag` messages per second per participant to the load of US-162 (20 participants, 150 shapes, one `shape.set` and 20 pointers per second, 10 s, persistence and audit). The clock of the test now moves by one second every second, because the rate windows of the connections follow it; with the earlier frozen clock the pointer limit of 30 per second cut the measured pointers to 11,400 of 76,000. Every pointer and every drag message is now delivered (20 per second stay below the relay limit of 30). The latency of a drag message runs from its send to its receipt at each other participant.

| Kind | Run | Deliveries | p50 | p95 | p99 | Target (p95) |
|---|---|---|---|---|---|---|
| Drag | local run (2026-12-18, `./mvnw verify`, test alone) | 76,000 of 76,000 | 0.39 ms | 1.31 ms | 17.03 ms | 150 ms |
| Pointer | local run (2026-12-18, `./mvnw verify`, test alone) | 76,000 of 76,000 | 0.37 ms | 1.23 ms | 15.14 ms | 150 ms |
| Change | local run (2026-12-18, `./mvnw verify`, test alone) | 3,800 of 3,800 | 17.64 ms | 74.26 ms | 155.40 ms | 500 ms |

The 200 operations were acknowledged without a rejection. The added load of 400 drag messages per second (7,600 deliveries per second) leaves the targets of pointers and changes intact. The same limits of the measurement hold: loopback, no TLS, no reverse proxy, a development machine.

**Latency of live views (US-167, change `us-167-live-views`, 2026-12-23).** `LiveLatencyIT` opens 200 event streams (20 sessions with 10 streams each) on a running backend and commits 10 changes per second for 10 s through the audit writer, each in its own transaction. The latency of a change runs from before its commit to the arrival of its hint at each stream, including the batching window of 500 ms (design D3 of the change); one JVM, loopback, database in a container. The 100 hints reached all 200 streams (20,000 of 20,000, none lost); p50 317 ms, p95 537 ms, maximum 585 ms against the target of 1 s (REQ-202 AC3: 2 s for the view, of which the read through the REST API is not part of this measurement). The measurement shows the batching of the hub and the delivery to the streams, not the read again of the views and not network, TLS or proxy.

**Latency of document co-editing (US-178, change `us-178-document-co-editing`, 2026-12-26).** `DocumentationEditingLatencyIT` runs 20 participants in one chapter of an entity document, each sending one update of 100 bytes and 20 pointers per second for 10 s through the real session with persistence of every update; the clock of the test moves by one second every second, as the rate windows of the connections follow it. The latency of an update runs from its send to its relay at each other participant, that of a pointer to its receipt; one JVM, loopback, database in a container. All 3,800 update deliveries and all 76,000 pointer deliveries arrived, the 200 acknowledged updates are stored gap-free (numbers 1 to 201 with the seed), no update was rejected.

| Kind | Run | p50 | p95 | p99 | Target (p95) |
|---|---|---|---|---|---|
| Pointer | local run 1 (2026-12-26, test alone) | 0.36 ms | 0.64 ms | 0.93 ms | 150 ms |
| Update | local run 1 (2026-12-26, test alone) | 2.53 ms | 3.31 ms | 3.87 ms | 500 ms |
| Pointer | local run 2 (2026-12-26, in `./mvnw verify`) | 0.96 ms | 1.43 ms | 1.65 ms | 150 ms |
| Update | local run 2 (2026-12-26, in `./mvnw verify`) | 6.74 ms | 7.54 ms | 7.96 ms | 500 ms |

Both values are far below the target values of REQ-202 (500 ms for a change, 150 ms for a pointer). Like the earlier measurements, this one shows the ordering, the storage and the relay in the server, not network, TLS, a proxy or the rendering of the editor.

**Verdict**: the server-ordered operations with per-attribute last writer, tombstones and client rebase converge in randomized runs, and the relay stays far below the critical thresholds and below the target values locally. ADR-047 holds on this evidence: the drag tests of the CI run pass and the CI latency is far below the target values, so the further changes of S22 can start.

## Consequences

### Positive Consequences

- Authorization, property filtering and audit stay in the backend, consistent with the REST API
- Versions of entities, connections and diagrams remain readable and restorable with the existing history (UC-14, UC-15)
- No additional service for operators

### Negative Consequences / Trade-offs

- An own collaboration protocol (operations, ordering, rebase, resynchronisation) has to be designed, documented and tested
- Long offline phases produce more conflicts that are applied with a notice than a full CRDT would
- WebSocket connections must pass the operator's reverse proxy (timeouts, upgrade headers); the installation guide has to cover it
- Explicit saving in the canvas is replaced by continuous saving (UC-10)
- The operation log and the per-operation audit events grow with every accepted operation; coalescing gestures keeps the volume bounded
- Point-in-time states between version boundaries are reconstructible from the operation log but not offered for restore in the user interface

### Follow-up Decisions

- Choice of the text CRDT library for documents (Yjs or Automerge) when documents are implemented
- Horizontal scaling: routing all participants of one object to the same backend node, or a shared broker (only if one node does not reach REQ-202)
- Revision of concept issue #26 (done in concept v0.20.0: WebSocket in v1.x)

## References

**Concept Chapters**:

- [§21.10 Real-time collaboration](../concept/70-platform/21-api-architecture.md)
- [§21.5 Event stream](../concept/70-platform/21-api-architecture.md)
- [§21.8 Security and authorization](../concept/70-platform/21-api-architecture.md)
- [§23 Open issues, #26 event transport](../concept/90-backlog/23-open-issues.md)

**Related ADRs**:

- [ADR-007](./ADR-007-canvas-library.md) (Vue Flow canvas), [ADR-009](./ADR-009-client-app-framework.md) (client app, offline), [ADR-027](./ADR-027-project-setup-monorepo.md) (single backend module), [ADR-032](./ADR-032-authorization-model.md) (authorization)

**Use Cases / Requirements**:

- [UC-24: Collaborate on the architecture in real time](../requirements/use-cases/UC-24-collaborate-in-real-time.md)
- REQ-197 to REQ-204

## Notes

Owner decisions of 2026-10-28: priority *should* after the MVP; presence and live changes in every view; real co-editing with automatic merge; sticky notes and comment threads in diagrams. Later the same day the owner accepted option 3, commenting with read access and the version granularity above (2 minutes without change, 15 minutes at most, named checkpoints).

**Follow-up of 2026-12-25 (change `us-178-document-co-editing`, US-178):** the text of a documentation chapter is written together with **Yjs** (`yjs`, MIT; the editor binding `@tiptap/extension-collaboration` with `@tiptap/y-tiptap`, also MIT, is added with the integration into the editor). The decision is a consequence of the CRDT of this ADR for a second kind of content, with these results: the server stores the Yjs updates as opaque bytes per chapter and epoch (V80) and never reads them; what reaches the chapter is the Markdown a writer sends of its *confirmed copy* (the document of exactly the server updates it has seen), saved as the open version of that person; writes from elsewhere (API, restore, conflict resolution, go-live) are merged into the shared text by one asked writer with a word-level three-way merge, so no write overwrites text. Considered and not chosen: operational transformation on Markdown (a second algorithm next to the diagram operations, and the editor's schema would have to be transformed), saving only on "Save" (loses the live merge REQ-199 asks for), and a hosted Yjs provider (a new component to operate). The server session needs one WebSocket per open document (`oea.documentation.v1`), counted in the 500 connections of the instance together with the diagram sessions. The measurement of the latency with 20 participants for 10 s (`DocumentationEditingLatencyIT`) is recorded in "Validation Result".
