---
id: REQ-236
title: Edit entities and connections on the diagram canvas
type: functional
priority: must
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-10
    - UC-24
  business_objects:
    - diagram
    - entity
  business_rules:
    - BR-DG-01
    - BR-DG-02
    - BR-DG-08
    - BR-DG-09
    - BR-DG-10
  stakeholders:
    - SH-08
    - SH-04
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-007
    - ADR-047
supersedes: []
superseded_by: []
---

# REQ-236: Edit entities and connections on the diagram canvas

## Statement

The system MUST show a diagram as a canvas on which holders of `entity:write` place, move, resize and connect new and existing entities the viewpoint allows and change their values in the properties panel. Every change MUST be saved when its gesture ends, with the checks of every entity write. Readers MUST see the canvas read-only.

## Rationale

Drawing and maintaining the repository are one step, so that a diagram never contradicts the repository.

## Context

Recorded afterwards from the specifications `diagram/diagram-canvas`, `diagram-connections` and `diagram-entity-details`. The stencil list is REQ-144 and REQ-145, the course of lines REQ-122 and REQ-123, removing and deleting REQ-146, working together REQ-199. The API can still save a layout as a whole (`saveDiagramView`).

## Type-Specific Fields

### For type=functional

**Trigger**: a gesture on the canvas (SCR-021), an input in the properties panel, or a save through the API

**Input**: shapes, edges, names, descriptions and values

**Output / Behavior**: the shapes with symbol and size of the viewpoint, edges, marks of incomplete entities; new versions of the entities

**Error cases**: missing permission 403; a type the viewpoint or the metamodel does not allow, a missing mandatory value 422; a stale version in a save through the API 409 or 412; an entity with open issues 409

## Acceptance Criteria

**AC1** (One change per gesture):

- When: Anna drags "SAP ERP" and drops it
- Then: one change is saved without "Save", and the others see it

**AC2** (Removed shape):

- When: a shape is removed from the diagram
- Then: its edges go with it, the entity and its connections stay in the repository; an entity may have several shapes

**AC3** (Deleted entity):

- When: an entity shown in the diagram is deleted and later restored
- Then: its shapes and edges are hidden meanwhile and then shown again

**AC4** (Incomplete):

- When: a new entity lacks a mandatory value
- Then: it is created and marked "Incomplete" with the missing properties; every later change of it needs all mandatory values, which the panel sends together once they are filled

**AC5** (Draw a connection):

- When: Anna drags from one shape to another
- Then: only the connection types are offered that the viewpoint and the metamodel allow; without any, the editor says so

**AC6** (Existing connections):

- When: a shape is placed whose entity is connected to a shown one
- Then: the editor offers "N connections available" and shows them only on request

**AC7** (Add a connected element):

- When: Anna chooses "Add connected element"
- Then: the new shape stands at the default length of the connection type, 90 pt without one

**AC8** (Details):

- When: a shape or edge is selected
- Then: the panel shows name, description, type and values; what the person may not read is redacted, what they may not write is read-only

**AC9** (Limits):

- Then: at most 2,000 shapes, 4,000 edges and 500 new entities, connections or changed entities per save through the API; positions within ±100,000 pt, sizes 1 to 10,000 pt, two decimals; anything beyond is rejected and changes nothing

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of view, save and operations; component tests of the canvas and the panel; a latency test of the entity search with 10,000 entities
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-235 (diagrams), REQ-091 (symbols and sizes)
- **Downstream effects**: REQ-076, REQ-081 (BPMN), REQ-199 (co-editing)

## Risks of Non-Fulfillment

- Diagram and repository contradict each other (high)

## Trade-offs

- Continuous saving has no "discard all"; undo and named states (REQ-204) take its place

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specifications `diagram/diagram-canvas`, `diagram-connections` and `diagram-entity-details` |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
