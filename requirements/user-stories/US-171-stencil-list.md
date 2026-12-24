# US-171: Drag Objects from a Stencil List onto the Diagram

**ID**: US-171
**Story Points**: 8
**Status**: done
**Sprint**: S24
**Implementation**: OpenSpec change `us-171-stencil-list` – the stencil list beside the canvas (search, groups, width, collapse, over the canvas where narrow), the pop-up for the name with up to 8 existing entities, the same-name check (`searchDiagramEntities` with `match=exact`), the question for an entity that is on the diagram, the offline pop-up, placing new and existing entities including containers and lanes

## Story

As Kurt – Lead Enterprise Architect, I want to drag objects from a stencil list onto a diagram and enter the name in a pop-up that finds existing entities, so that I model quickly and reuse what the repository already holds instead of creating duplicates.

## Reference

**Use Case**: [UC-10: Model business processes](../use-cases/UC-10-model-business-processes.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-144: Shape palette panel](../req/REQ-144-shape-palette-panel.md), [REQ-145: Entity lookup after the drop](../req/REQ-145-shape-drag-entity-lookup.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (Stencil list):

- Given: Kurt has a diagram open that he may edit
- When: the work area is shown
- Then: a list with a symbol and the name of every element type the viewpoint allows stands beside the canvas; it can be searched, collapsed and made wider or narrower like the side panels of US-170

**AC2** (Pop-up after the drop):

- Given: the stencil list is open
- When: Kurt drags the stencil "Application" onto the canvas
- Then: a pop-up for the name opens at that place with the cursor in the field, and nothing is created yet

**AC3** (Search while typing):

- Given: the pop-up of the stencil "Application" is open
- When: Kurt types "sap"
- Then: at most 8 applications of the repository whose name contains the text are offered, marked as existing; an entity he may not read is not offered

**AC4** (Use an existing entity):

- Given: "SAP ERP" is offered
- When: Kurt selects it
- Then: the diagram shows "SAP ERP" at the place of the drop, and no entity is created

**AC5** (Create a new entity):

- Given: Kurt typed a name and selected no offered entity
- When: he confirms
- Then: a new entity of this type with this name is created and shown at the place of the drop; when an entity of the type has exactly this name, the pop-up points it out before

**AC6** (Cancel):

- Given: the pop-up is open
- When: Kurt cancels it or presses Escape
- Then: neither a shape nor an entity exists

**AC7** (Already in the diagram):

- Given: "SAP ERP" is already on the diagram
- When: Kurt selects it in the pop-up
- Then: he is told so and the existing shape is selected, or a second one is added if the diagram allows it

**AC8** (Without a mouse):

- Given: Kurt works with the keyboard
- When: he chooses a stencil and presses Enter
- Then: the same pop-up opens, and the shape is placed in the visible part of the canvas

**AC9** (Offline):

- Given: the connection is lost
- When: Kurt drops a stencil
- Then: he can create a new entity; the pop-up says that existing entities cannot be searched

## Technical Notes

- Affected screen: SCR-021; today the types are a row of buttons above the canvas, a drop creates a new entity at once and its name is typed in the shape, and existing entities are added through "Add existing"
- "Add existing" stays for the search across all allowed types
- Name: 1 to 255 characters; both sides of the limit are tested
- The search uses the existing search of "Add existing", restricted to the type
- A name entered as in a shape today stays possible for renaming
- Database changes: none

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-170 (panels that collapse and change their width)
