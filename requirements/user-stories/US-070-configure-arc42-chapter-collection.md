# US-070: Configure an Arc42 Chapter Collection in the Metamodel

**ID**: US-070
**Story Points**: 5
**Status**: done
**Sprint**: S19

## Story

As a metamodel administrator, I want to create a document collection for Arc42 with chapters and guiding questions and assign it to the EntityType "ApplicationComponent" – so that solution architects immediately see the right documentation chapters when opening a system.

## Reference

**Use Case**: [UC-04](../use-cases/UC-04-configure-metamodel.md), [UC-09](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: Sabine – Business Engineer (SH-07); Kurt – Lead EA (SH-03)
**Requirements**: [REQ-067](../req/REQ-067-arc42-chapter-collection.md)

## Acceptance Criteria

**AC1** (create collection):

- When: Admin creates collection "Arc42 Standard" with 12 chapters and assigns it to `application-component`
- Then: Collection saved with its assignment (change `us-070-document-collections`); ApplicationComponent entities show the Arc42 tab (change `us-071-entity-documentation`)

**AC2** (import built-in):

- When: Admin clicks "Import standard Arc42"
- Then: "Arc42 Architecture" with 12 chapters available as an editable copy, assigned to no type

**AC3** (change question order):

- When: Admin changes the order of the chapters (drag and drop, or Alt+Arrow keys)
- Then: New order displayed correctly in the list and in the tab (the tab with change `us-071-entity-documentation`)

**AC4** (Archive):

- Given: a collection already has documentation
- When: the administrator archives it
- Then: it is no longer offered, its documentation stays readable, and it can be unarchived

## Implementation Notes

Realized in part by the change `us-070-document-collections` (S19): AC1 up to the stored assignment, AC2 and AC3 with the section "Document collections" on SCR-030 (REQ-067, owner decisions 2026-11-29: archiving instead of deleting a collection with documentation, own prompts for the Arc42 template). The tab in the entity details (AC1, AC3) follows with change `us-071-entity-documentation`.

## Definition of Done

- [ ] AC1–AC3 met
- [ ] Tests: creation, import, order
- [ ] Code review; linter green; entered in trace matrix
