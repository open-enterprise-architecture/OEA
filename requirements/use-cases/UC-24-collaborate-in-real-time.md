---
id: UC-24
title: Collaborate on the architecture in real time
status: implemented
priority: should
target_release: v1.x
complexity: xl
version: 0.4.1
created: 2026-10-28
last_updated: 2027-01-01
primary_actor: SH-03
secondary_actors:
  - SH-04
  - SH-01
  - SH-08
references:
  business_objects:
    - diagram
    - diagram-note
    - comment-thread
    - entity
    - person
  concept:
    - concept/70-platform/21-api-architecture.md
  related_use_cases:
    - UC-05
    - UC-06
    - UC-09
    - UC-10
    - UC-14
---

# UC-24: Collaborate on the architecture in real time

## Goal in Context

Architecture is shaped in workshops, reviews and parallel work of several architects on the same landscape. Today each person edits alone and saves; others see the result only after reloading, and remarks are collected outside the tool. This use case lets a team work on the same content at the same time: everyone sees who else is there, follows changes as they happen and leaves notes and questions directly in the diagram ([§21.10](../../concept/70-platform/21-api-architecture.md), owner request of 2026-10-28).

## Persona and Story

**Primary Actor**: [Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Other Stakeholders**: [Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md), [Franz – Domain Architect](../../business-analysis/stakeholders/SH-01-franz-junior-domain-architect.md), [Anna – Business Analyst](../../business-analysis/stakeholders/SH-08-anna-business-analyst.md)

**Story**: As a lead enterprise architect, I want to work on a diagram together with my colleagues at the same time, see their pointers and changes live and leave notes and questions in the diagram, so that a workshop produces the agreed architecture directly in the repository instead of in a separate whiteboard that someone has to transfer afterwards.

## Trigger

- External occasion: architecture workshop, review of a solution architecture, parallel modeling of a domain
- Timing: ad hoc, several times a week
- Predecessor use case: a diagram exists or is created (UC-05, UC-10)

## Preconditions

- [ ] All participants are logged in (UC-01)
- [ ] Every participant may read the diagram; editing participants may change it
- [ ] The diagram exists

## Postconditions

### On Success

- The diagram, its entities and connections contain the changes of all participants, none is lost
- Every accepted operation is recorded in the audit trail with its author; the operations are grouped into versions of exactly one author each
- Sticky notes are part of the diagram; comment threads are stored with the diagram and can be resolved later

### On Failure

- Changes a participant made while disconnected are merged on reconnect or, if that is not possible, kept as a local copy and reported to the participant
- No change of another participant is overwritten

## Basic Flow

1. **Kurt**: opens the diagram "CRM migration – target state" and shares its link with Michael and Franz
2. **System**: shows Kurt as present; when Michael and Franz open the diagram, their names, colours and mouse pointers appear for everyone
3. **Michael**: moves the CRM system and adds an interface to the ERP system
4. **System**: shows the change to Kurt and Franz within a second, with Michael's colour marking the changed shapes briefly
5. **Franz**: renames the ERP system at the same time as Kurt moves it
6. **System**: merges both changes – the ERP system has the new name and the new position – and shows the result to everyone
7. **Kurt**: places a sticky note "Assumption: event bus available in 2027" next to the interface
8. **Michael**: opens a comment thread on the interface: "@Kurt who owns this interface?"
9. **System**: shows the note and the thread to everyone and notifies Kurt of the mention
10. **Kurt**: answers in the thread and resolves it; leaves the diagram
11. **System**: removes Kurt's pointer for the others and closes his open version; the diagram keeps all changes as versions per author
12. **Michael**: names the current state "Workshop result 2026-10-28" as a checkpoint
13. **System**: shows the checkpoint highlighted in the change history of the diagram

## Alternative Flows

**A1 – Following without editing**: At step 2, a participant has only read permission (e.g. Anna as business analyst):

1. Anna sees pointers, changes, notes and threads live and may comment, because read access to the diagram is enough for comment threads
2. She cannot move, add or change shapes

- Rejoins at step 3

**A2 – Collaboration outside diagrams**: Instead of a diagram, the participants open the same entity form, catalog, document or dashboard:

1. The system shows who else has it open; in documents also pointers and selections, in forms and catalogs the field or row someone is editing
2. A saved change of another participant updates the open view without reloading
3. In documents, concurrent edits are merged as in step 6: the text is saved continuously, and readers follow what was saved (US-178)

- Ends here

**A3 – Undo**: A participant undoes a change; only their own changes are undone, changes of others stay. An own change that somebody else changed since is not undone, and the system names the person.

**A4 – Compare and restore a state** (REQ-204): A participant compares a checkpoint or a version with the current state. With edit permission they restore it after a preview: changes made elsewhere stay, and everyone sees the restored state at once.

**A5 – Changes made offline** (REQ-199): Where somebody else changed the same element meanwhile, the online state stays, and the own change is listed under "Changes not applied" to apply or discard.

## Exception Flows

**E1 – Connection lost**:

- Condition: a participant loses the network connection while editing
- Expected reaction: their pointer disappears for the others after a few seconds; they keep editing locally with a visible "offline" indicator
- Resumption: on reconnect, their changes are merged; changes that cannot be merged (e.g. the entity was deleted meanwhile) are reported and kept as a copy; in documents the text stays on the device also after a reload or a new login, is merged when the application is opened again with a connection even if the chapter is not opened, and a text that cannot be applied (chapter deleted, document read-only, name changed, over 100,000 characters, not mergeable) is listed with its reason, where it is copied, discarded or resolved line by line (US-179)

**E2 – Permission withdrawn during the session**:

- Condition: a participant loses read or write permission while the diagram is open
- Expected reaction: the system ends their editing or their session for this diagram immediately and discards changes they make afterwards
- Resumption: after the permission is granted again

**E3 – Hidden properties**:

- Condition: a shared diagram shows an entity with a property one participant may not read
- Expected reaction: that participant never receives the property value, neither in the diagram nor in the live changes of others

## Data Flow

| Step | Data | Direction | Remark |
|---|---|---|---|
| 2 | presence: participant, colour, pointer, selection | Participant ↔ System ↔ Participants | not persisted |
| 3–6 | edit operations on the diagram | Participant → System → Participants | merged, filtered per participant |
| 4, 6 | operations and versions of diagram, entities, connections | System → DB | every operation in the audit trail and the operation log; versions per author, closed after 2 minutes idle or 15 minutes at most |
| 12 | checkpoint | Participant → System → DB | named state of the whole diagram |
| 7–10 | notes, comments, mentions | Participant → System → Participants | persisted and audited |

## Involved Business Objects

| Business Object | Operation | Note |
|---|---|---|
| [diagram](../../business-objects/diagram.md) | read, update | layout merged from all participants |
| [diagram-note](../../business-objects/diagram-note.md) | create, update, delete | part of the diagram |
| [comment-thread](../../business-objects/comment-thread.md) | create, update | discussion with replies and resolved state |
| [entity](../../business-objects/entity.md) | read, update | changed through the diagram |
| [person](../../business-objects/person.md) | read | participants, mentions |

## Acceptance Criteria

- [ ] Every participant sees the names and pointers of all others in an open diagram; a pointer movement appears for the others within the time of REQ-202
- [ ] A change of one participant appears for all others without reloading, in diagrams, forms, catalogs, documents and dashboards (REQ-198)
- [ ] Two participants change the same shape at the same time (one renames, one moves); both changes are kept (REQ-199)
- [ ] Sticky notes can be created, edited, coloured and deleted and are part of the diagram (REQ-200)
- [ ] Comment threads can be anchored to a shape, an edge or a position, answered, resolved and reopened; mentioned persons are notified (REQ-201)
- [ ] A participant without read permission on a property never receives its value (E3, REQ-203)
- [ ] After a lost connection, local changes are merged on reconnect (E1)
- [ ] The audit trail contains every accepted operation, note and comment with its author; pointer movements are not recorded
- [ ] Every version of a co-edited diagram has exactly one author and closes after 2 minutes without a change of that author, after 15 minutes at the latest, or when the author leaves (REQ-199)
- [ ] A participant with edit permission can name a checkpoint, and restoring it sets the whole diagram to that state for everyone (REQ-204)

## Out of Scope

- Voice, video or chat outside comment threads
- Comments on objects other than diagrams (entities, documents) – possible extension of the comment thread anchor
- Following another participant's viewport ("follow mode") – can follow later
- Collaboration across OEA instances

## Concept References

- [§21.10 Real-time collaboration](../../concept/70-platform/21-api-architecture.md)
- [§21.5 Event stream](../../concept/70-platform/21-api-architecture.md)
- [§21.8 Security and authorization](../../concept/70-platform/21-api-architecture.md)
- [§12.3 View definition](../../concept/30-dynamics/12-domain-views.md)

## Implementation Notes

- Co-editing uses server-ordered operations on the OEA model, a text CRDT only for documents – [ADR-047](../../adrs/ADR-047-real-time-collaboration.md) (accepted); the first task of the implementing change is a spike for client rebase and latency
- The canvas (Vue Flow, ADR-007) and the client app (Electron, ADR-009) move from explicit saving to continuous saving (UC-10 step 9)
- Expected load: up to 20 simultaneous participants per diagram, up to 200 concurrent sessions per instance (REQ-202)

## Realizing Components

- Requirements: REQ-197, REQ-198, REQ-199, REQ-200, REQ-201, REQ-202, REQ-203, REQ-204
- User Stories: [US-160](../user-stories/US-160-collaboration-spike.md) (spike, `done`); [US-161](../user-stories/US-161-diagram-presence.md) (presence on diagrams, implemented); [US-162](../user-stories/US-162-diagram-co-editing.md) (co-editing: server side and history; the canvas follows); further stories follow with the changes of S22
- ADRs: ADR-047 (accepted)
- Test Cases: –
- Implementation: OpenSpec change `us-160-collaboration-spike` (operation model, client rebase, relay prototype and latency test); `us-161-collaboration-presence` (session, presence registry, participants, pointers and selections); `us-167-live-views` (event stream, live catalogs, dashboards, entity details and web portal); `us-168-presence-and-concurrent-editing` (presence in catalogs, dashboards, entities and the portal, concurrent editing of a delta, live solutions)

## Open Questions

- [x] Granularity of versions from continuous editing – one author per version, closed after 2 minutes idle or 15 minutes at most, plus named checkpoints (owner decision of 2026-10-28, ADR-047)
- [x] Separate permission to comment – no; read access to the diagram is enough (owner decision of 2026-10-28, BR-CT-01)

## Notes

Owner decisions of 2026-10-28: priority *should* after the MVP; presence and live changes in every view; real co-editing with automatic merge; both sticky notes and comment threads in diagrams.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-10-28 | requirements-engineer | Initial draft (owner request of 2026-10-28) |
| 0.2.0 | 2026-10-28 | requirements-engineer | Owner decisions: ADR-047 accepted, commenting with read access, version granularity and checkpoints (REQ-204) |
| 0.3.0 | 2026-12-26 | fullstack-engineer | E1: text of documents kept on the device (US-179) |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added; A4 and A5 added |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `implemented` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
