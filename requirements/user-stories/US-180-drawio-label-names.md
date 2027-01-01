# US-180: Names in Draw.io Labels Follow Renames

**ID**: US-180
**Story Points**: 8
**Status**: done
**Sprint**: S23
**Implementation**: OpenSpec change `us-180-drawio-label-names` (owner decisions 2026-12-26)

## Story

As Michael – Solution Architect, I want the names of entities in my Draw.io diagrams to follow renames, so that a diagram and the text beside it name a system the same way.

## Reference

**Use Case**: [UC-09: Document an Entity in a Structured Way](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-070: Entity mention via `[[`](../req/REQ-070-entity-mention-autocomplete.md) (AC11 to AC14), [REQ-078: Embed Draw.io diagrams](../req/REQ-078-embed-drawio.md), [REQ-180: Safe rendering of user-supplied content](../req/REQ-180-safe-rendering-user-content.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (Renamed entity):

- Given: Michael chose "CRM-System" with `[[` in a shape label
- When: the entity is renamed to "Salesforce CRM"
- Then: the preview of the diagram shows "Salesforce CRM", and the document has no new version

**AC2** (Text around the name):

- Given: the label reads "CRM-System (Test)"
- When: the entity is renamed
- Then: only the name changes, "(Test)" stays

**AC3** (Deleted entity):

- Given: the entity of a label is deleted
- When: Michael views the diagram
- Then: the last stored name is shown red and struck through; after a restore it is shown normally; the Draw.io editor shows the stored name without a mark and keeps the link

**AC4** (Editor):

- Given: the entity was renamed
- When: Michael opens the diagram in Draw.io
- Then: the label shows the current name; saving stores it, cancelling changes nothing

**AC5** (Edited by hand):

- Given: a label holds a chosen name
- When: Michael changes the name itself and saves
- Then: his text stays and does not follow renames any more

**AC6** (Solution and portal):

- Given: a diagram in a document of a solution
- When: it is viewed, or the solution goes live
- Then: it shows the names of the state of the solution, a proposed entity stays linked after the go-live, and the web portal shows the current names

## Technical Notes

- Owner decisions 2026-12-26: current name on viewing; deleted entity with its last name, marked; reference lost when the name is edited; no click on shapes
- Names typed or chosen before this change stay text until the entity is chosen again
- API endpoints: none new
- Database changes: none

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual)

## Dependencies

- Waiting for: US-073, US-077
- Blocks: –
