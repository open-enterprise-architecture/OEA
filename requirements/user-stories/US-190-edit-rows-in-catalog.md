# US-190: Edit Entities in the Table of the Catalog

**ID**: US-190
**Story Points**: 5
**Status**: accepted
**Sprint**: S30

## Story

As Kurt – lead enterprise architect, I want to change values directly in the table of a catalog, so that I can maintain many entities without moving between the table and the properties panel.

## Reference

**Use Case**: [UC-06: Create, Configure and Use an Architecture Catalog](../use-cases/UC-06-create-and-use-catalog.md) (A11)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-244: Edit values in the table of the catalog](../req/REQ-244-edit-in-catalog-table.md)

## Acceptance Criteria

**AC1** (Edit a cell):

- Given: Kurt holds `entity:write`, and a cell is selected
- When: he presses F2 or Enter, changes the value and leaves the cell
- Then: the value is saved as a new version, and the properties panel shows it

**AC2** (Keyboard):

- When: he presses Tab, Shift+Tab or Esc while editing
- Then: the next or previous cell he can change is edited, or the old value returns

**AC3** (Mouse):

- When: he clicks or double-clicks a row
- Then: it is selected, or its change history opens in a new tab, as before

**AC4** (Cells that cannot be changed):

- Given: a column of a joined entity, a locked field of an imported entity, or a property he may not write
- Then: the cell cannot be edited and says why

**AC5** (Invalid value or missing mandatory information):

- When: the value is not valid, or a mandatory value or connection of the entity is missing
- Then: nothing is saved, and the cell or the panel says what is missing

**AC6** (Changed meanwhile):

- When: somebody else changed the entity meanwhile
- Then: the same rules apply as in the properties panel

## Owner Decisions

- 2027-01-02: existing rows can be edited in the table too, as an own change after [US-069](US-069-capture-entity-in-catalog.md)

## Dependencies

- Waits for: [US-069](US-069-capture-entity-in-catalog.md)
