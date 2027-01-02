---
id: REQ-244
title: Edit values in the table of the catalog
type: functional
priority: must
status: realized
version: 1.0.0
created: 2027-01-02
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-06
  business_objects:
    - catalog
    - entity
  business_rules: []
  stakeholders:
    - SH-03
    - SH-07
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-244: Edit values in the table of the catalog

## Statement

The system MUST let persons with `entity:write` change the name, the description and the property values of an entity directly in the table of a catalog, with the keyboard alone.

## Rationale

Maintaining one value for many entities means moving between table and panel for every row.

## Context

The values are changed through the same operation and with the same rules as in the properties panel. One click selects, a double click opens the change history; editing starts with F2 or Enter (owner decision 2027-01-02).

## Type-Specific Fields

### For type=functional

**Trigger**: F2 or Enter on a selected cell

**Input**: new value

**Output / Behavior**: the value is saved when the cell is left; Tab and Shift+Tab edit the next and previous cell that can be changed; Esc restores the old value; Enter saves and selects the cell, and the arrow keys move between the cells

**Error cases**: invalid value, missing mandatory information, missing permission, entity changed meanwhile: nothing is saved, and the reason is shown

## Acceptance Criteria

**AC1** (Change):

- When: a value is changed in the table
- Then: the entity has one new version, audited as from the properties panel

**AC2** (Not editable):

- Given: a column of a joined entity, a locked field of an imported entity, or a property the person may not write
- Then: the cell cannot be edited

**AC3** (Portal):

- When: the catalog is read in the web portal
- Then: no cell can be edited

## Verification Method

Automated tests of the page, including operation with the keyboard alone

## Traceability

- User Stories: [US-190](../user-stories/US-190-edit-rows-in-catalog.md) (all)
- Related: [REQ-066](REQ-066-entity-creation-workflow.md)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2027-01-02 | Change us-141-batch-dry-run | Initial version (owner decisions 2027-01-02) |
| 1.0.0 | 2027-01-02 | Change us-190-edit-rows-in-catalog | Realized; Enter while editing and the arrow keys added |
