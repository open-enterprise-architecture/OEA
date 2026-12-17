# US-160: Validate the Collaboration Architecture Before Building on It

**ID**: US-160
**Story Points**: 5
**Status**: ready
**Sprint**: S22
**Implementation**: OpenSpec change `us-160-collaboration-spike` (change 1 of S22, owner decision 2026-12-17); implemented and validated, the status moves to `done` with change 3 of S22, whose manual page on co-editing covers this story (owner decision 2026-12-17: the spike has no user-visible behavior of its own)

## Story

As Kurt – Lead Enterprise Architect, I want the chosen way of merging concurrent diagram edits to be proven fast and convergent before the team builds real-time collaboration on it, so that a workshop with the whole team in one diagram does not fail on lost changes or lagging pointers.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-199: Concurrent editing with automatic merge](../req/REQ-199-co-editing-automatic-merge.md), [REQ-202: Latency and scale of real-time collaboration](../req/REQ-202-collaboration-latency-scale.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md) (validation)

## Acceptance Criteria

**AC1** (Convergence):

- Given: 20 simulated participants apply randomized concurrent operations to a diagram with 150 shapes (move, resize, rename, add, delete)
- When: the server orders all operations and every participant rebases its own pending operations on the server order
- Then: all participants end with the identical state in every run, and every operation of a participant that was neither overwritten by a later one in server order nor dropped (deleted target, invalid value) is kept

**AC2** (Concurrent rename and move):

- Given: Franz renames the ERP system while Kurt moves it
- When: both operations reach the server
- Then: every participant shows the new name and the new position

**AC3** (Rebase in the canvas):

- Given: Kurt drags a shape on the canvas
- When: operations of others for the same and for other shapes arrive during the drag
- Then: the dragged shape stays under Kurt's pointer, the other shapes update, and after the release all participants show the same state

**AC4** (Latency):

- Given: 20 participants are connected to one diagram with 150 shapes
- When: participants move pointers and shapes
- Then: the measured p95 relay time is recorded against REQ-202 (pointer ≤ 150 ms, change ≤ 500 ms), a p95 above the critical threshold (500 ms, 2 s) stops the collaboration work until ADR-047 is revisited, and a p95 between target and critical threshold goes to the owner before change 2 starts (owner decision 2026-12-17)

## Technical Notes

- Affected components: diagram feature of the frontend (operation model and rebase), backend test scope (relay prototype; `spring-boot-starter-websocket` in the test scope until change 2), ADR-047
- Affected EntityTypes/Relations: none
- API endpoints: none in the contract; the WebSocket protocol of the session follows in change 2 of S22
- Database changes: none

## Definition of Done

- [x] Acceptance criteria met (AC3 for the drag in Chromium by the story run of CI, see ADR-047 "Validation result")
- [ ] Code review by a second person
- [x] Tests written (randomized convergence, canvas rebase, relay latency)
- [x] Result recorded in ADR-047
