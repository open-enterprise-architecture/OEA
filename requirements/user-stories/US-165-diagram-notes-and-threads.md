# US-165: Discuss a Diagram with Sticky Notes and Comment Threads

**ID**: US-165
**Story Points**: 21
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-165-diagram-notes-and-threads` (change 5 of S22; owner decisions 2026-12-18 on notifications, moderation and the export switch)

## Story

As Michael – Solution Architect, I want to put sticky notes on a diagram and discuss its elements in comment threads where I can mention colleagues, so that assumptions, open questions and their answers stay next to the architecture they concern instead of on separate whiteboards and in e-mails.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (steps 7 to 10)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-200: Sticky notes in diagrams](../req/REQ-200-sticky-notes-in-diagrams.md), [REQ-201: Comment threads in diagrams](../req/REQ-201-comment-threads-in-diagrams.md), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Sticky note):

- Given: Kurt may edit "CRM migration – target state"
- When: he places a yellow note "Assumption: event bus available in 2027", links it to the interface "CRM → ERP" and later colours it blue
- Then: all participants see the note and its link live, the diagram history shows Kurt as author of both changes, and no entity or connection was created or changed

**AC2** (Note for readers):

- Given: Anna may only read the diagram
- When: she opens it
- Then: she sees the notes but cannot add, move, edit or delete them

**AC3** (Hidden in export):

- Given: Kurt marks a note "Hide in exports"
- When: the diagram is read again
- Then: the note keeps the mark, which a later diagram export honours

**AC4** (Thread with a mention):

- Given: Michael may read the diagram
- When: he opens a thread on the interface "CRM → ERP" with "@Kurt who owns this interface?"
- Then: all participants see the thread at the interface live, and Kurt receives a notification that links to the thread

**AC5** (Participants notified):

- Given: Michael and Kurt wrote in a thread
- When: Anna replies and then resolves it
- Then: Michael and Kurt are notified of the reply and of the resolution, and Anna is not

**AC6** (Resolve and reopen):

- Given: a thread is open
- When: Kurt resolves it, and Michael replies afterwards
- Then: the thread is resolved after Kurt's action and open again after Michael's reply; resolved threads are hidden until "Show resolved" is chosen

**AC7** (Detached):

- Given: a thread is anchored to the shape "Legacy CRM"
- When: the shape is removed from the diagram
- Then: the thread stays at its last position marked "Detached"

**AC8** (Mention without access):

- Given: Franz may not read the diagram
- When: Michael mentions Franz
- Then: the comment is rejected naming Franz, and Franz receives no notification

**AC9** (Own comments only):

- Given: Kurt wrote a comment
- When: Michael tries to edit or delete it
- Then: the change is rejected; Kurt can edit his comment, and when he deletes it, "Comment deleted" stays in its place

## Technical Notes

- Affected components: diagram canvas (SCR-021) with notes and thread markers, a thread panel, the collaboration session (note operations, thread messages), four new notification kinds, manual
- Notes are co-edited elements of the diagram (operation log, versions per author, audit); threads are stored with the diagram but are not part of its content or versions
- Notifications (owner decision 2026-12-18): mentioned persons and everyone who wrote in the thread, for a new comment, a resolution and a reopening, never for the own action
- Moderation (owner decision 2026-12-18): none; only the author edits or deletes a comment
- Export (owner decision 2026-12-18): the switch "Hide in exports" is stored now and evaluated by the later export change
- Database changes: tables for notes, note links, threads, comments and mentions
- In the same change: the backend unit tests are made faster without lower test quality (owner decision 2026-12-18)

## Definition of Done

- [x] Acceptance criteria met
- [ ] Code review by a second person
- [x] Tests written (unit, integration, story)
- [x] Documentation updated (manual)
