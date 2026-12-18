# US-163: See the Changes of Others Move Smoothly

**ID**: US-163
**Story Points**: 8
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-163-live-shape-movement` (change 3b of S22, owner decision 2026-12-18: a smooth display of the changes of others matters; planned right after US-162)

## Story

As Kurt – Lead Enterprise Architect, I want to see a shape move and resize while a colleague drags it, and the shapes and connections others add or remove appear without the diagram being read again, so that the canvas in a workshop follows the others smoothly and my own work is not disturbed.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (steps 3 to 5)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-199: Concurrent editing with automatic merge](../req/REQ-199-co-editing-automatic-merge.md), [REQ-202: Latency and scale](../req/REQ-202-collaboration-latency-scale.md), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Moving live):

- Given: Kurt and Michael have the same diagram open
- When: Michael drags the shape "SAP ERP" across the canvas
- Then: Kurt sees the shape follow Michael's drag, outlined in Michael's colour, and at its final position when Michael drops it

**AC2** (Resizing live):

- Given: Kurt and Michael have the same diagram open
- When: Michael resizes the pool "Customer"
- Then: Kurt sees the size change while Michael drags the handle

**AC3** (Cancelled or lost drag):

- Given: Kurt sees Michael drag "SAP ERP"
- When: Michael cancels the drag with Escape, or his connection is lost during the drag
- Then: Kurt sees the shape back at its saved position, after a lost connection within 2 seconds

**AC4** (Own drag keeps its shape):

- Given: Kurt drags "SAP ERP"
- When: Michael drops the same shape at another position during Kurt's drag
- Then: the shape stays under Kurt's pointer until he drops it, and then Kurt's position is saved for everyone

**AC5** (Added and removed without reload):

- Given: Kurt has typed into the details panel of a selected shape and zoomed into a part of the diagram
- When: Michael adds a shape, draws a connection and removes another shape
- Then: Kurt sees the new shape and connection appear and the removed shape disappear, while his selection, his input, the open panel and the visible part of the diagram stay

**AC6** (Nothing stored):

- Given: Michael dragged shapes for a while
- When: the operation log, the diagram history and the audit trail are read
- Then: they contain only the final position of each drag, not the positions in between

**AC7** (Reader):

- Given: Franz has only read access to the diagram
- When: he sends positions of a drag
- Then: nobody sees them

**AC8** (Reduced motion):

- Given: Kurt's system asks for reduced motion
- When: Michael drags a shape
- Then: Kurt sees the shape jump between the received positions without animation

## Technical Notes

- Affected components: collaboration session (a new transient message `drag`), diagram canvas (SCR-021; "Delete from repository" sent through the session), manual
- Not stored and not audited: the positions of a drag are relayed like pointers; the final position stays an operation of US-162
- API endpoints: messages of the collaboration session of `getDiagramCollaboration`
- Database changes: none
- Security: only a participant who may edit sends positions; geometry limits and a rate limit per connection as for pointers

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story, latency)
- [ ] Documentation updated (manual)
