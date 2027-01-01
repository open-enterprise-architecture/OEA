---
id: REQ-197
title: Presence and live pointers of other participants
type: functional
priority: should
status: realized
version: 0.5.1
created: 2026-10-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-24
  business_objects:
    - diagram
    - person
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
    - SH-08
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-047
supersedes: []
superseded_by: []
---

# REQ-197: Presence and live pointers of other participants

## Statement

The system SHOULD show every participant who has the same diagram, document, entity form, catalog or dashboard open to all other participants of that object, with name and a stable colour. In diagrams and documents it SHOULD show the mouse pointer and the selection of every participant; in forms and catalogs the field or row a participant is editing.

## Rationale

In workshops and parallel work, architects need to know who else is working on the same content and where, so that they coordinate instead of working against each other (UC-24 steps 2 and 11).

## Context

Presence is transient: it is neither stored nor recorded in the audit trail. A participant sees only the presence of others on objects they may read themselves.

## Type-Specific Fields

### For type=functional

**Trigger**: A participant opens, moves the pointer in, selects in, focuses a field of or leaves an object

**Input**: pointer position in canvas or document coordinates, selection, focused field or row

**Output / Behavior**: participant list with name and colour; pointers with name label; selection and focus markers in the colour of the participant

**Business rules**: presence disappears at the latest 5 seconds after a participant leaves or loses the connection; presence data is not persisted

## Acceptance Criteria

**AC1** (Pointers in a diagram):

- Given: Kurt and Michael have the same diagram open
- When: Michael moves his mouse pointer
- Then: Kurt sees Michael's pointer with his name in Michael's colour at the same canvas position

**AC2** (Focus in a form):

- Given: Kurt and Franz have the same entity form open
- When: Franz places the cursor in the field Description
- Then: Kurt sees the field marked with Franz's name and colour

**AC3** (Leaving):

- Given: three participants have a diagram open
- When: one closes the diagram or loses the connection
- Then: the others no longer see that participant after at most 5 seconds

**AC4** (Not persisted):

- Given: a collaboration session took place
- When: the audit trail and the database are inspected
- Then: they contain no pointer positions, selections or focus events

**AC5** (Pointer in a document):

- Given: Anna's window is narrower than Michael's, and both have the same chapter open
- When: she points at a paragraph
- Then: Michael sees her pointer at the same paragraph; a person in another chapter is marked in the chapter tree only, and readers are shown without a text cursor

**AC6** (Once per person):

- When: a person has the same object open in several windows, in the client or the portal
- Then: the others see the person once, in one colour; nobody else there: no list is shown

**AC7** (Out of view):

- Given: the object is in a tab in the background
- When: 60 seconds have passed
- Then: the person leaves, and is present again when the object comes into view

**AC8** (Limits):

- Given: 50 connections to an object, or 1,000 to the instance (configurable)
- When: another person opens it
- Then: the view works without presence

**AC9** (Access):

- Given: the object does not exist, is deleted or may not be read
- When: a person joins
- Then: the answer is 404 in every case; a service account gets 403

**AC10** (Diagram):

- Given: a diagram has 50 participants
- When: the 51st opens it
- Then: they are told that it is full, and the others are not affected; an instance holds 500 connections to diagrams and documents

**AC11** (Drag of others):

- When: a participant drags or resizes a shape
- Then: the others see it follow in that person's colour, without animation where reduced motion is requested, and at its saved place after a cancelled or lost drag; the positions in between are not stored

**AC12** (Assistive technology):

- Then: the list of participants and the state of the session are announced, pointers are not; the colours reach a contrast of 3:1, their labels 4.5:1

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: two or more browser sessions of different persons against the same instance (Playwright with several browser contexts)
- [x] Measuring tool: Playwright, backend integration tests
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: ADR-047 (collaboration session); REQ-203 (authorization of sessions)
- **Downstream effects**: REQ-202 (latency of pointer updates)

## Risks of Non-Fulfillment

- Participants overwrite each other's work in workshops because they do not see where the others are working (medium)

## Trade-offs

- Showing pointers in forms and tables would be noisy; there the focused field or row is shown instead

## Implementation

- ADR(s): ADR-047
- Implemented by: OpenSpec change `us-161-collaboration-presence` (US-161) for diagrams; OpenSpec change `us-168-presence-and-concurrent-editing` (US-168) for entities, catalogs, dashboards, the portal and the dialog "Modify entity"; [US-178](../user-stories/US-178-write-document-together.md) for documents: people per chapter, text cursors and selections of the writers, mouse pointers of everybody
- Tests: `CollaborationPresenceTests`, `CollaborationAccessTests`, `CollaborationHandshakeTests`, `collaboration-presence.feature`, `session.spec.ts`; US-168: `PresenceHandshakeTests`, `PresenceSessionTests`, `PresenceSweepTests`, `PresenceLimitTests`, `presence.feature`, `presenceClient.spec.ts`, `usePresence.spec.ts`, `PresenceParticipants.spec.ts`; US-178: `presence.spec.ts`, `pointers.spec.ts`, `EntityDocumentationPage.collab.spec.ts`, `documentation-co-editing.feature`
- Verification status: verified

## Notes

Presence of participants, pointers and selections on diagrams: implemented by US-161. Presence of participants on entities, catalogs, dashboards and the web portal, and the marker of the edited field in the dialog "Modify entity": implemented by US-168.

Owner request and decisions of 2026-10-28 (UC-24): priority *should* after the MVP; presence and live changes in every view; real co-editing with automatic merge; sticky notes and comment threads in diagrams.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-10-28 | requirements-engineer | Initial draft (UC-24) |
| 0.2.0 | 2026-12-26 | fullstack-engineer | US-178: presence and pointers in documents |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `repository` added |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.5.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added |
| 0.5.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
