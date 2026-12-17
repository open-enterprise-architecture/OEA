# US-161: See Who Else Works on a Diagram

**ID**: US-161
**Story Points**: 8
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-161-collaboration-presence` (change 2 of S22, owner decision 2026-12-17)

## Story

As Kurt – Lead Enterprise Architect, I want to see who else has a diagram open, with their name, colour, mouse pointer and selection, so that a workshop team coordinates on the canvas instead of working against each other.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (steps 2 and 11, A1)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-197: Presence and pointers](../req/REQ-197-presence-and-pointers.md) (diagrams), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md) (AC1, AC6, withdrawn read access), [REQ-202: Latency and scale](../req/REQ-202-collaboration-latency-scale.md) (pointer), [REQ-187: HTTP security baseline](../req/REQ-187-http-security-baseline.md), [REQ-165: Session timeouts and client token storage](../req/REQ-165-session-timeouts-token-storage.md) (idle timeout), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Participants):

- Given: Kurt has the diagram "CRM migration – target state" open
- When: Michael and Franz open it
- Then: all three see the list of participants with name and a colour that stays the same for each person

**AC2** (Pointers and selection):

- Given: Kurt and Michael have the same diagram open
- When: Michael moves his mouse pointer over the canvas and selects a shape
- Then: Kurt sees Michael's pointer with his name in his colour at the same canvas position, and the shape outlined in Michael's colour

**AC3** (Leaving):

- Given: three participants have the diagram open
- When: one closes the diagram or loses the connection
- Then: the others no longer see that participant after at most 5 seconds

**AC4** (Read access is enough):

- Given: Anna holds `entity:read` but not `entity:write`
- When: she opens the diagram
- Then: she sees and is seen like every other participant

**AC5** (No access, foreign origin):

- Given: Franz holds no `entity:read`, or a page of another origin opens the session with Kurt's session cookie
- When: the connection is attempted
- Then: it is refused, and no participant or pointer is sent

**AC6** (Withdrawn access):

- Given: Michael is in the session
- When: his last role with `entity:read` is revoked, or his session ends
- Then: within 5 seconds his connection is closed and he disappears for the others

**AC7** (Not persisted):

- Given: a session with pointers and selections took place
- When: the audit trail and the database are inspected
- Then: they contain no pointer positions, selections or presence

## Technical Notes

- Affected components: backend (WebSocket endpoint, presence registry), diagram page and canvas (SCR-021, SCR-067), installation guide (reverse proxy)
- Affected EntityTypes/Relations: none
- API endpoints: `GET /diagrams/{id}/collaboration` (`getDiagramCollaboration`, WebSocket upgrade, tag Collaboration); the controller of the operation performs the upgrade, so the contract-driven authorization applies (design D1 of the change)
- Database changes: none

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, installation guide)
