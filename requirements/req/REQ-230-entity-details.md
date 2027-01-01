---
id: REQ-230
title: Show the details of an entity from every view
type: functional
priority: must
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-06
    - UC-25
  business_objects:
    - entity
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-019
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-230: Show the details of an entity from every view

## Statement

The client MUST offer "Show details" on every entity name of the work area. It MUST open the details of the entity over the current view: values, connections, the diagrams that show it, lineage, documentation and history, in the state of the repository or, inside a solution, in the state of this solution.

## Rationale

An entity appears in catalogs, trees, diagrams, dashboards and solutions. Its context must be reachable from each of them without leaving the work in progress.

## Context

Recorded afterwards from the specification `repository/entity-details` (owner decisions of 2026-11-28 and 2026-11-29), which had no requirement of its own. The panel beside the work area is REQ-211, editing in it REQ-215, the view of the web portal REQ-229.

## Type-Specific Fields

### For type=functional

**Trigger**: a right click on an entity name, or Shift+F10 or the context menu key on a focused name, and "Show details"

**Input**: the entity, or an entity only proposed in a solution; optionally the solution

**Output / Behavior**: a dialog (SCR-012) with the tabs "Overview", "Connections" (per connection type and direction, with "Load more"), "Diagrams", "Lineage" (not for a connection), "Documentation" (only with a document or an offered collection) and "History"; a name in it opens its details with "Back"; Escape closes it and returns the focus

**Error cases**: without `entity:read` 403; an unknown entity 404; a deleted entity 404, except for holders of `entity:restore`, who see it marked as deleted; a page size outside 1 to 200: 400

## Acceptance Criteria

**AC1** (From every view):

- When: a person right-clicks an entity in a catalog, a tree, a diagram (also a line), a search, a dashboard table, the lineage, a solution or the history and chooses "Show details"
- Then: the details open over the view, which stays as it is

**AC2** (Restricted values):

- When: the person may not read a value
- Then: it is shown as "Restricted"; a value read only through an override role is recorded as `property-override-access`

**AC3** (Diagrams):

- Given: "SAP ERP" is shown twice in one diagram and once in another, and a third diagram with it is deleted
- When: its tab "Diagrams" is opened
- Then: the two diagrams are listed with the number of shapes, the deleted one is not

**AC4** (State of a solution):

- Given: a solution changes "Release" of "ERP-Core"
- When: Michael opens the details inside this solution, and then chooses "Show repository state"
- Then: the first shows the planned value marked "State of the solution", the second the value of the repository

**AC5** (Connections in a solution):

- When: a solution retires the other end of a connection
- Then: the connection is listed as retiring; renamed ends show their planned name

**AC6** (Repository content in a solution):

- When: the tabs "Diagrams", "Lineage" or "History" are opened inside a solution
- Then: they show the repository and say that the changes of the solution are not applied

**AC7** (Proposed entity):

- When: an entity is only proposed in a solution
- Then: its details show the proposed values without connections, diagrams, lineage and history

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of the operations; component and story tests of the pages
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-160 (visibility on every read channel), REQ-159 (object-level authorization)
- **Downstream effects**: REQ-069, REQ-211, REQ-229

## Risks of Non-Fulfillment

- Persons lose their place in the work area to look up an entity (medium)

## Trade-offs

- Inside a solution some tabs still show the repository; the notice makes this visible

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specification `repository/entity-details` |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
