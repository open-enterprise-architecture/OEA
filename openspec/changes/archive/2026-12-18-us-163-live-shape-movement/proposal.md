# Proposal

## Why

Change 3b of S22 (owner decision 2026-12-18). Co-editing (US-162) shows a moved or resized shape to the others only when the drag ends, and then the shape jumps. A remote move can make a shape jump under the pointer of a participant who drags it at the same time. Shapes and connections that others add or remove make the canvas read the view again. The owner decided that a smooth display of the changes of others matters, and planned this change right after US-162 (US-163).

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) |
| User Story | [US-163: See the changes of others move smoothly](../../../../requirements/user-stories/US-163-live-shape-movement.md) |
| Requirements | [REQ-199: Concurrent editing with automatic merge](../../../../requirements/req/REQ-199-co-editing-automatic-merge.md), [REQ-202: Latency and scale](../../../../requirements/req/REQ-202-collaboration-latency-scale.md), [REQ-203: Authorization and audit of collaboration sessions](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047: Architecture of real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Transient drag positions:** while a participant who may edit drags or resizes a shape, the client sends the message `drag` with the current geometry, at most every 50 ms and again every second while the gesture stands still. The server checks it and relays it to the others like a pointer. It is neither stored, logged, versioned nor audited (D1, D2).
- **Display of a remote drag:** the others show the dragged shape at the relayed geometry, outlined in the colour of the person, and animate between two positions. The shown geometry is not part of their own state. The end of the drag follows the operation of US-162. A cancelled drag, a drag without a message for 2 s or a participant who leaves show the shape at its confirmed geometry again (D3).
- **Own drag keeps its shape:** a shape the participant drags or resizes ignores remote geometry, relayed or applied, until the drop. The drop is sent as before, and the last operation in server order wins (D4).
- **Remote structural changes without reload:** shapes, edges and hierarchy lines that others add or remove, entities and connections they create, parents they change and deletions from the repository are merged into the canvas. The display data of new elements comes from a background read of the view that keeps the own unconfirmed changes, the selection, the open panel, the inputs and the visible part of the diagram. "Delete from repository" on the canvas becomes an operation of the session, as the main spec already asks, so the others see it (D5).
- **Reduced motion:** with `prefers-reduced-motion`, remote geometry is shown without animation (D3).
- **Latency:** the latency test measures the relay of drag positions with the pointer target (D6).
- **Manual:** the diagram page describes the live display of the changes of others.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `diagram/collaboration-session`: the session relays transient drag positions (new requirement).
- `diagram/collaboration-editing`: the canvas shows remote drags, keeps its own drag and merges remote structural changes without reading the view again (new requirements).

## Impact

- **API:** `api/openapi.yaml` gains `CollaborationDragMessage` (client) and `CollaborationDragRelay` (server) in the messages of `getDiagramCollaboration`. No new endpoint.
- **Backend:** the collaboration handler validates, rate-limits and relays `drag`. There is no database change.
- **Frontend:** the session client and the canvas of SCR-021 send and show drag positions and merge remote structural operations; the deletion from the repository on the canvas goes through the session.
- **Security:** only a participant with `entity:write` and a person account may send `drag`. The message has geometry limits, a rate limit and a bounded end message, and nothing is stored. The deletion from the repository keeps its `entity:delete` check, now in the session.
