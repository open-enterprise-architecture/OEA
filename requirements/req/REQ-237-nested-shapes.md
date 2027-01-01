---
id: REQ-237
title: Nest shapes and change the hierarchy on the canvas
type: functional
priority: should
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-10
  business_objects:
    - diagram
    - entity
  business_rules:
    - BR-DG-11
    - BR-DG-12
    - BR-DG-13
  stakeholders:
    - SH-08
    - SH-04
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-007
supersedes: []
superseded_by: []
---

# REQ-237: Nest shapes and change the hierarchy on the canvas

## Statement

The system SHOULD let a shape lie in a container shape of the same diagram. Nesting alone MUST NOT change the repository; the parent of an entity MUST change only when the person confirms "New parent?" or creates a new element in a container.

## Rationale

The picture and the hierarchy of the repository are related, but not every picture is meant as a change of the hierarchy.

## Context

Recorded afterwards from the specification `diagram/diagram-nesting` (owner decisions of 2026-11-20 and 2026-11-26). BPMN lanes and data objects have rules of their own (REQ-076, REQ-077, REQ-081).

## Type-Specific Fields

### For type=functional

**Trigger**: a shape is dropped into or out of a container, "Show children"

**Input**: the container; the answer to "New parent?"

**Output / Behavior**: nested shapes, hierarchy lines, new parents with a new version of the entity

**Error cases**: a container that is unknown, later in the drawing order, in a cycle or does not enclose the shape 422; a hierarchy deeper than 10 levels 422; a changed entity 409

## Acceptance Criteria

**AC1** (Limits):

- When: shapes are nested 10 levels deep, exactly up to the edge of the container; then 11 levels, or 0.01 pt beyond it
- Then: the first is accepted, the second rejected

**AC2** (Children):

- When: an entity with children is placed
- Then: the editor asks whether to show its direct children; those the viewpoint does not allow are named, and at most 500 are considered

**AC3** (Child already shown):

- When: the child has a shape elsewhere in the diagram
- Then: it is not placed twice; the composition connection or, without one, a hierarchy line joins both

**AC4** (New parent):

- When: a shape is moved into another container, and the setting asks
- Then: the parent changes only after "Yes", audited; after "No" only the picture changes

**AC5** (New element):

- When: a new element is dropped into a container
- Then: it is created as a child of its entity, whatever the setting

**AC6** (Setting):

- When: the viewpoint asks, does not ask or follows the global setting
- Then: the global one is on by default and changed with `viewpoint:manage`, audited

**AC7** (Container removed):

- When: a container is removed from the diagram
- Then: after a confirmation its nested shapes go with it, all entities stay

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of nesting, lines and parents; component tests of the canvas
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-236 (canvas), REQ-141 (component hierarchy)
- **Downstream effects**: REQ-076 (pools and lanes)

## Risks of Non-Fulfillment

- Moving a shape silently changes the hierarchy (medium)

## Trade-offs

- The question interrupts the work; it can be switched off per viewpoint

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specification `diagram/diagram-nesting` |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
