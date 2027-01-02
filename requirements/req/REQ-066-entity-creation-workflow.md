---
id: REQ-066
title: Capture an entity in the catalog and in the diagram
type: functional
priority: must
status: realized
version: 1.1.0
created: 2026-06-26
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-05
    - UC-06
    - UC-08
  business_objects:
    - metamodel-configuration
    - entity
    - catalog
  business_rules: []
  stakeholders:
    - SH-03
    - SH-07
  concept:
    - concept/40-extensibility/14-extensibility.md
    - concept/40-extensibility/15-schema-evolution.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-066: Capture an entity in the catalog and in the diagram

## Statement

The system MUST let persons with `entity:write` capture a new entity in a row of the catalog and on the canvas of a diagram, MUST mark the mandatory information of its type, and MUST offer what the row or the shape does not show in the properties panel.

## Rationale

Capturing belongs where the entities are seen. Marked mandatory information leads to a complete entity without a separate dialog, and several entities can be captured one after the other with the keyboard.

## Context

Until version 0.2.0 this requirement described a configurable wizard with pages (`creationSteps`). The owner replaced it on 2027-01-02 by capturing in the row and in the properties panel. Architecture domains, which the wizard assigned in a step of their own, are entities of a metatype connected by a mandatory connection ([REQ-243](REQ-243-mandatory-connections.md)).

The diagram already creates an entity with its name, marks the shape as incomplete and keeps the inputs of the panel until the mandatory values are there (owner decisions 2026-11-20 and 2026-12-17). This stays.

## Type-Specific Fields

### For type=functional

**Trigger**: plus icon of the catalog; an element of the palette is dropped in the diagram

**Input**: name, values, mandatory connections

**Output / Behavior**:

- Catalog: a new row that can only be saved once all mandatory information is there; entity and connections are then written together
- An existing entity without its mandatory connection gets it in the properties panel, written at once
- Diagram: the entity exists with its name and is marked as incomplete until the mandatory information is there

**Error cases**: missing mandatory information, invalid value, missing permission: nothing is saved, and the reason is shown

## Acceptance Criteria

**AC1** (Catalog):

- When: a person fills the new row and its mandatory information
- Then: exactly one entity with its connections exists and stands in the catalog

**AC2** (Incomplete):

- When: one mandatory value or connection is missing in the new row
- Then: nothing is saved, and the missing information is named

**AC3** (Together):

- When: writing a connection of the new entity fails
- Then: neither the entity nor a connection exists

**AC4** (Discard):

- When: the row is discarded
- Then: no entity exists

**AC5** (Diagram):

- When: an entity is created in the diagram without its mandatory connection
- Then: its shape is marked as incomplete, and the panel offers the connection

## Verification Method

Automated tests of the API and of the pages, including operation with the keyboard alone

## Traceability

- User Stories: [US-069](../user-stories/US-069-capture-entity-in-catalog.md) (all), [US-171](../user-stories/US-171-stencil-list.md) (diagram)
- Related: [REQ-243](REQ-243-mandatory-connections.md), [REQ-244](REQ-244-edit-in-catalog-table.md), [REQ-149](REQ-149-property-validation-necessity.md)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2027-01-01 | Lukas Mathis | ADR-054: no Electron client; texts name the client |
| 1.0.0 | 2027-01-02 | Change us-141-batch-dry-run | Capturing in the row and in the properties panel instead of a configurable wizard (owner decisions 2027-01-02) |
| 1.1.0 | 2027-01-02 | Change us-069-capture-entity-in-catalog | Realized; the person saves the complete row, and an existing entity gets its missing connection in the panel |
