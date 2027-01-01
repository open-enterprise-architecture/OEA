# Proposal

## Why

Change 8 of S22 is the last part of UC-24: several persons write the same documentation at the same time. Today a chapter has one text field and "Save"; a second person who saves gets "412 – reload" and must merge by hand.

The change is cut into two pull requests: **8a** (this change) brings the shared text, continuous saving, versions per person and presence. **8b** (US-179) keeps text written without a connection encrypted on the device, beyond a reload and a new login.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) (A2), [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md) |
| User Story | [US-178: Write a document together](../../../../requirements/user-stories/US-178-write-document-together.md) |
| Requirements | [REQ-199](../../../../requirements/req/REQ-199-co-editing-automatic-merge.md), [REQ-197](../../../../requirements/req/REQ-197-presence-and-pointers.md), [REQ-202](../../../../requirements/req/REQ-202-collaboration-latency-scale.md), [REQ-203](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-130](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047](../../../../adrs/ADR-047-real-time-collaboration.md) (follow-up decision: the text CRDT is Yjs), [ADR-052](../../../../adrs/ADR-052-optimistic-locking-shared-resources.md), [ADR-032](../../../../adrs/ADR-032-authorization-model.md), [ADR-051](../../../../adrs/ADR-051-backend-module-cut.md) |
| Sprint / Milestone | S22 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Session:** a WebSocket session per open document, repository or solution, with presence, the shared text of its chapters and its structure (D1, D2).
- **Shared text:** Yjs in the browser, bound to the existing editor; the server orders, checks and stores the updates without reading them (D3, D4).
- **Saving:** the clients hand in the Markdown continuously; the button "Save" disappears (D5). It stays for installations whose operator switched the collaboration off (D11).
- **Versions:** one open version per person and chapter, closed by the windows of SCR-038 (D6). **BREAKING** for readers of the version list: the number of an open version grows until it is closed, so the numbers have gaps.
- **Writes from elsewhere:** a restore, an API write, the resolution of a documentation conflict and the repository chapters written by a go-live are merged into the shared text, once (D7).
- **Go-live and read-only:** a go-live takes the saved text; the sessions of documents that become read-only end, and unsaved own text is offered for copying (D7).
- **Presence:** text cursor, selection, mouse pointer, chapter tree markers (D8).
- **ADR-047:** the choice of Yjs and its reasons are recorded under "Follow-up Decisions".

## Capabilities

### New Capabilities

- `repository/documentation-co-editing`

### Modified Capabilities

- `repository/entity-documentation` (versions, audit, page)
- `platform/work-area-tabs` (a chapter is no longer an unsaved input that only "Save" keeps; tabs in the background leave the session of a document)
- `diagram/collaboration-session` (the limit of 500 connections of the instance counts diagrams and documents together)
- `platform/optimistic-locking` (a structure change of a document in its session is repeated once after a 412 instead of asking for a reload)

## Out of Scope

- Text written offline that survives a reload or a new login (US-179, change 8b).
- Comments in documents (UC-24 "Out of Scope"), named checkpoints of documents.
- The merge window SCR-070, and live typing in the web portal: both show the saved text as today.
- Co-editing of other long texts (descriptions of entities, notes in diagrams).
