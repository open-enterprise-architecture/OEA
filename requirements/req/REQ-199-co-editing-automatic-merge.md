---
id: REQ-199
title: Concurrent editing of diagrams and documents with automatic merge
type: functional
priority: should
status: realized
version: 0.10.0
created: 2026-10-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-24
  business_objects:
    - diagram
    - diagram-note
    - entity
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
    - ADR-007
    - ADR-054
supersedes: []
superseded_by: []
---

# REQ-199: Concurrent editing of diagrams and documents with automatic merge

## Statement

The system SHOULD let several participants edit the same diagram or document at the same time without locks and SHOULD merge their changes automatically, so that all participants end with the same state and no participant's change is lost without notice.

## Rationale

Workshops and parallel modeling are only fluent if nobody has to wait for a lock or resolve "someone else changed this" dialogs (UC-24 steps 5 and 6; owner decision of 2026-10-28: real co-editing).

## Context

Applies to the layout and diagram-only elements of diagrams, to the entities and connections changed through a diagram, and to documents (arc42, UC-09). The merge happens on the server, which also persists the result as versions per author (§21.10). Explicit saving in the canvas (UC-10 step 9) is replaced by continuous saving.

## Type-Specific Fields

### For type=functional

**Trigger**: Two or more participants change the same diagram or document within overlapping time

**Input**: edit operations (add, move, resize, rename, delete shapes and edges; edit text)

**Output / Behavior**: a merged state that is identical for all participants; changes of different attributes of the same element are all kept; concurrent changes of the same attribute end with one deterministic value that every participant sees

**Business rules**: deleting an element that another participant is changing deletes it and informs the other participant; undo affects only the participant's own changes; changes made while offline are merged on reconnect, and changes that cannot be applied are reported and kept as a copy; a version groups the operations of one author on one object and closes after 2 minutes without a further operation of that author, after 15 minutes at the latest, or when the author leaves or disconnects (defaults, configurable by the administrator; ADR-047); every accepted operation is recorded with author, attribute and old and new value

## Acceptance Criteria

**AC1** (Different attributes):

- Given: Franz and Kurt have the same diagram open
- When: Franz renames the ERP system while Kurt moves it
- Then: the ERP system has Franz's name and Kurt's position for both

**AC2** (Same attribute):

- Given: two participants change the name of the same shape at the same moment
- When: both changes reach the server
- Then: both participants see the same final name, and the other name is in the version history

**AC3** (Delete while editing):

- Given: Michael moves a shape that Kurt deletes at the same time
- When: both changes are merged
- Then: the shape is deleted for both, and Michael sees a notice that Kurt deleted it

**AC4** (Offline merge):

- Given: Franz edits a diagram while his connection is lost for 2 minutes and Kurt keeps editing
- When: Franz's connection returns
- Then: the changes of both are merged, and nothing of either is lost

**AC5** (Undo):

- Given: Kurt and Michael edited the same diagram
- When: Kurt undoes his last change
- Then: only Kurt's change is undone; Michael's changes remain

**AC6** (Versions per author):

- Given: three participants edited a diagram for 30 minutes
- When: the change history of the diagram is opened (UC-14)
- Then: it shows versions attributed to exactly one author each, not one version per operation

**AC7** (Version window):

- Given: Kurt moves three shapes within one minute, pauses for 3 minutes and then renames a shape
- When: the change history of the diagram is opened
- Then: it shows two versions by Kurt – the first with the three moves, the second with the rename – and the audit trail shows all four operations

**AC8** (Same paragraph of a document):

- When: two persons type in the same paragraph at the same time
- Then: both see the same text with every character of both, and it is saved at the latest 1 s after a pause and every 2 s while someone writes

**AC9** (Author disconnects):

- When: the last words of a person reached the server, and the person disconnects before they were saved
- Then: they are saved by another participant or when the chapter is opened next

**AC10** (Changed elsewhere):

- When: a chapter is restored or changed through the API while others write
- Then: the change is merged into the open text once, and what they typed is kept

**AC11** (Length of a chapter):

- When: the shared text reaches 100,000, and then 100,001 characters
- Then: the first is saved; the second is not saved and cannot grow, and the page says so

**AC12** (Text written offline):

- When: a person wrote in a document without a connection
- Then: the text is kept encrypted on the device (at most 200 chapters per person) and merged on the next connection with a login of this person, no word twice; what cannot be applied is listed with its reason to resolve, copy or discard (US-179)

**AC13** (Checked like a save):

- When: an operation breaks a rule or exceeds a limit
- Then: it is rejected with the reason and changes nothing; a batch of at most 500 operations is applied completely or not at all

**AC14** (Limits of the undo):

- When: a person undoes a change that somebody else changed since, or a deletion from the repository
- Then: it is refused, naming the person; at most the last 100 own steps can be undone, and what the step created is deleted softly

**AC15** (Offline in a diagram):

- Given: a change made offline concerns an element another person changed meanwhile
- When: the connection returns
- Then: the online value stays, and the own change is listed under "Changes not applied" with "Apply" and "Discard"

**AC16** (Kept on the device):

- Then: at most 5,000 changes per diagram are kept, encrypted with a key of the person that is never stored; a logout deletes them after a confirmation with their number

**AC17** (Incomplete entity):

- When: mandatory values of an entity are missing
- Then: inputs in the panel are kept as "Not saved yet" and sent together once all are filled

**AC18** (History):

- When: a reader opens the history of a diagram
- Then: it lists the versions with author, time and changes; values they may not read are restricted

**AC19** (Windows of a version):

- Then: the idle time is set to 1 to 60 minutes and the maximum to 5 to 240, not below the idle time; other values are rejected

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: two or more browser sessions of different persons against the same instance (Playwright with several browser contexts)
- [x] Measuring tool: Playwright, backend integration tests
- [x] Pass criterion: all acceptance criteria green; randomized concurrent operation tests converge to identical states in 100 % of runs
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: ADR-047; REQ-203
- **Downstream effects**: UC-10 (continuous saving instead of explicit saving), UC-14 (version granularity), REQ-072 (canvas performance with live updates)

## Risks of Non-Fulfillment

- Lost changes in workshops destroy trust in the tool; teams fall back to whiteboards (high)

## Trade-offs

- CRDT/OT increases implementation effort and the size of the stored state compared with locking; owner decision for real co-editing

## Implementation

- ADR(s): ADR-047, ADR-007, ADR-054
- Implemented by: [US-160](../user-stories/US-160-collaboration-spike.md) (spike: operation model and client rebase, replaced by the diff of the canvas); [US-162](../user-stories/US-162-diagram-co-editing.md) (server side: operations of the session, merge per attribute, tombstones, undo; canvas: the client of the session); [US-178](../user-stories/US-178-write-document-together.md) (documents); [US-179](../user-stories/US-179-write-document-offline.md) (text of documents kept on the device)
- Tests: `CollaborationEditingTests`, `CollaborationRepositoryTests`, `CollaborationUndoTests`, `collaboration-editing.feature` (AC1 to AC13 of US-162), `frontend/src/features/diagram/collab/` (`diffOperations.spec.ts`, `undo.spec.ts`, `session`), `DiagramCanvasEditing.spec.ts`; US-163: `CollaborationDragTests`, `CollaborationDragMessageTests`, `collaboration-drag.feature`, `DiagramCanvasLive.spec.ts`, `DeleteFromRepository.spec.ts`; US-178: `frontend/src/features/documentation/collab/` (seeded runs of 2 to 5 participants, equal text for all, no lost word), `coEditing.browser.test.ts`, `DocumentSessionTests`, `documentation-co-editing.feature`; US-179: `frontend/src/features/documentation/offline/` (keeper, runner, page keeping; seeded runs with snapshots at random moments), `KeptTextsPage.spec.ts`, `offlineWriting.browser.test.ts`, `DocumentHandshakeTests`, `DocumentJoinTests`
- Verification status: verified for diagrams (AC1 to AC3 and AC5 to AC7 on the server and in the canvas of SCR-021; AC4 by US-164: edits made offline merge on reconnect, the online change wins and the offline change stays in the list "Changes not applied"); solution deltas by US-169: changes saved offline in the dialogs and the properties panel merge on reconnect per attribute, what was saved online wins and an attribute both changed goes to the list "Changes not applied" (AC4); documents by US-178 (AC1 to AC5 for text: Yjs per chapter, versions per author, text written during an interruption merges while the page stays open; text kept on the device beyond a reload is US-179: the chapter is encrypted on the device, resumed when it is opened, merged by a background connection when it is not, and a text that cannot be applied is listed with its reason and resolved line by line, AC4 for documents)

## Notes

Spike of 2026-12-17 (US-160, change `us-160-collaboration-spike`): the application per attribute in server order with tombstones (AC1, AC3 for diagrams) and the client rebase converge in 200 seeded runs of 20 participants and 150 shapes; the spike covers shapes of existing entities, not edges, nesting or documents. Result in ADR-047 "Validation result".

Owner request and decisions of 2026-10-28 (UC-24): priority *should* after the MVP; presence and live changes in every view; real co-editing with automatic merge; sticky notes and comment threads in diagrams.

Change 2 of S22 (US-162, 2026-12-17): the server applies the operations of the session per attribute in server order with tombstones (AC1 to AC3), merges concurrent renames and moves, rejects `undo-superseded` (AC5) and keeps the versions per author (AC6); the canvas of the page still saves the layout as a whole, so AC1 to AC3 are verified for the API and the session, not yet for the browser.

US-163 (2026-12-18): the canvas merges `line.add`, `entity.parent` and `entity.delete` of others directly and brings new shapes, edges and connections of others through a background read of the view instead of a reload; an own drag keeps its shape until the drop (AC3 to AC5 of US-163).

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-10-28 | requirements-engineer | Initial draft (UC-24) |
| 0.2.0 | 2026-10-28 | requirements-engineer | Version granularity set: one author per version, 2 minutes idle, 15 minutes at most (owner decision, ADR-047) |
| 0.3.0 | 2026-12-17 | fullstack-engineer | Spike US-160: operation model and rebase validated for shapes (Notes) |
| 0.4.0 | 2026-12-17 | fullstack-engineer | US-162: implementation of the server side (Notes) |
| 0.5.0 | 2026-12-18 | fullstack-engineer | US-163: structural changes of others without a reload (Notes) |
| 0.6.0 | 2026-12-26 | fullstack-engineer | US-178: documents |
| 0.7.0 | 2026-12-26 | fullstack-engineer | US-179: text of documents kept on the device and merged on return |
| 0.8.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `repository` added |
| 0.9.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added |
| 0.9.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
| 0.10.0 | 2027-01-01 | Lukas Mathis | ADR-054: no Electron client; reference corrected |
