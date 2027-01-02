# US-069: Capture an Entity in the Catalog

**ID**: US-069
**Story Points**: 8
**Status**: done
**Sprint**: S30

## Story

As Kurt – lead enterprise architect, I want to add an entity directly in the table of a catalog and complete it in the properties panel, so that I capture several entities quickly and none is saved without its mandatory information.

## Reference

**Use Case**: [UC-06: Create, Configure and Use an Architecture Catalog](../use-cases/UC-06-create-and-use-catalog.md) (A10)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-066: Capture an entity in the catalog and in the diagram](../req/REQ-066-entity-creation-workflow.md)

## Acceptance Criteria

**AC1** (New row):

- Given: Kurt holds `entity:write` and has a catalog open
- When: he clicks the plus icon at the top of the catalog
- Then: a new row opens with the focus in the name; the properties panel shows the same new entity

**AC2** (Keyboard):

- When: he presses Tab or Shift+Tab
- Then: the focus moves to the next or previous column he can fill; columns he cannot fill are passed over

**AC3** (Mandatory information):

- Given: the type has mandatory properties or mandatory connections
- Then: they are marked in the row and in the properties panel; those without a column are filled in the panel

**AC4** (Saved only when complete):

- When: a mandatory value or a mandatory connection is missing
- Then: nothing is saved, and the row says what is missing; once everything is there, Enter or "Save" saves entity and connections together

**AC5** (Discard):

- When: he discards the row with Esc, or leaves the page and confirms
- Then: no entity exists

**AC6** (Name exists):

- When: an entity of the type has the same name, ignoring case
- Then: the row names it before saving, as the pop-up of the diagram does

**AC7** (Diagram):

- When: an entity is created in the diagram and a mandatory connection is missing
- Then: the shape is marked as incomplete like for a mandatory property, and the connection is added in the properties panel

**AC8** (Permission):

- When: a person without `entity:write`, or a reader in the web portal, opens the catalog
- Then: there is no plus icon, and the API answers 403

## Owner Decisions

- 2027-01-02: a plus icon at the top of the catalog creates the entity; Tab moves through the columns; mandatory fields that are not in the catalog are filled in the properties panel; mandatory fields are marked. This replaces the multi-page wizard
- 2027-01-02: the diagram works the same way; mandatory fields are filled in the properties panel
- 2027-01-02: architecture domains are entities of a metatype; if the connection to one is mandatory, it must be created before the entity is saved ([US-189](US-189-mandatory-connections.md))

## Dependencies

- Waits for: [US-189](US-189-mandatory-connections.md)
