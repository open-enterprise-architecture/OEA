# Proposal

## Why

This is change 5 of S22. Workshops and reviews of a diagram produce assumptions, open points and questions for specific persons. Without notes and comments in the diagram, these end up on separate whiteboards and in e-mails, away from the architecture they concern (UC-24 steps 7 to 10, REQ-200, REQ-201). The owner decided the following on 2026-12-18:

- Notifications go to the persons mentioned in a thread and to everyone who wrote in it. They are sent for a new comment, a resolution and a reopening, never for the person's own action.
- There is no moderation: only the author edits or deletes a comment.
- A note gets its switch "Hide in exports" now. The later diagram export evaluates it.

The owner also asked to make the job "Backend unit and integration tests" faster without lowering the quality of the tests. On #439 it took 29.2 of its 30 minutes (US-165).

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) (steps 7 to 10) |
| User Story | [US-165: Discuss a diagram with sticky notes and comment threads](../../../../requirements/user-stories/US-165-diagram-notes-and-threads.md) |
| Requirements | [REQ-200: Sticky notes in diagrams](../../../../requirements/req/REQ-200-sticky-notes-in-diagrams.md), [REQ-201: Comment threads in diagrams](../../../../requirements/req/REQ-201-comment-threads-in-diagrams.md), [REQ-203: Authorization and audit of collaboration sessions](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047: Architecture of real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Sticky notes:** a holder of `entity:write` adds, edits, colours, resizes, links visually to shapes, marks "Hide in exports" and deletes notes on the canvas (D1, D2).
  - Notes are co-edited elements of the diagram. The new operations are `note.add`, `note.set`, `note.remove`, `note.link` and `note.unlink`.
  - The operations are logged, audited, versioned per author and listed in the history. Undo covers them, and they are kept offline and merged like shapes.
  - A note never creates or changes an entity or a connection.
  - Readers see the notes read-only.
- **Comment threads:** a holder of `entity:read` opens a thread on a shape, an edge or a position, replies, mentions persons who may read the diagram, edits or deletes the own comments, and resolves or reopens a thread (D3 to D5).
  - Threads are stored with the diagram but are not part of its content, its versions or its operation log.
  - They are changed through REST operations, and the participants of the session receive every change live.
  - Every comment is audited without its text (REQ-203 AC5).
  - A thread whose shape or edge is removed stays at its last position, marked "Detached".
- **Notifications:** mentioned persons and the authors of a thread are notified with four new kinds. A notification opens the diagram with the thread (D6).
- **Canvas:** notes, thread markers, the thread panel with mention suggestions, and "Show resolved" (D7).
- **Backend test run time:** the unit tests run in parallel JVMs, each with its own database server. The context of a class with a database of its own is closed before its database is dropped, so no test waits 30 seconds on a dropped database. Expensive setups are shared where tests differ only needlessly. No test is removed, and every boundary keeps both sides (D8).
- **Manual:** the diagram page describes notes and comment threads in English and German.

## Capabilities

### New Capabilities

- `diagram/diagram-notes`: sticky notes on a diagram, their operations, limits, audit and history.
- `diagram/comment-threads`: comment threads on a diagram, their comments and mentions, resolving and reopening, detachment, live updates and audit.

### Modified Capabilities

- `identity/notifications`: notifications of comment threads (new requirement).
- `diagram/diagram-canvas`: reading the view returns the notes (new requirement).

## Impact

- **API:**
  - `api/openapi.yaml` gains `listDiagramThreads`, `getDiagramThread`, `createDiagramThread`, `addThreadComment`, `editThreadComment`, `deleteThreadComment`, `setDiagramThreadStatus` and `listMentionablePersons`.
  - It also gains the note operation kinds, `notes` in the diagram view, the session message `thread`, and four notification kinds.
- **Database:** a new migration with `diagram_notes`, `diagram_note_links`, `comment_threads`, `thread_comments` and `thread_comment_mentions`, the new notification kinds in the check of `notifications.kind`, and the target type `note` in the check of `diagram_operations.target_type`.
- **Backend:**
  - Note operations in `OperationParser`, `DiagramOperations` and `DiagramReplay`, and a note store.
  - A thread service with its controller and the broadcast to the session.
  - The detachment when a shape or edge is removed, hooked once into `DiagramOperations`.
  - A query whether a person may read diagrams without a session of that person, for mentions and recipients.
  - Notifications to the recipients that still may read the diagram.
- **Frontend:** a note node, link lines, thread markers, the thread panel, mention suggestions, notification kinds, and i18n in en and de.
- **Tests:** a Surefire configuration with forks, contexts of classes with a database of their own closed after the class, the drop of test databases after that close, and measurements before and after the change.
- **Security:**
  - Note changes require `entity:write`.
  - Thread actions require `entity:read` and a person.
  - Editing and deleting a comment is limited to its author.
  - Mentions are limited to persons who may read the diagram.
  - Note and comment Markdown is rendered without HTML.
  - The audit trail holds no text.
