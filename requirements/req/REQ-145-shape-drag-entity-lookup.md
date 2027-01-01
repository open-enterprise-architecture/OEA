---
id: REQ-145
title: Shape Drag-to-Canvas with Entity Lookup and Inline Creation
type: functional
priority: must
status: realized
version: 0.4.1
created: 2026-06-29
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-05
    - UC-10
  business_objects:
    - diagram
    - architecture-element
  business_rules: []
  stakeholders:
    - SH-01
    - SH-03
    - SH-04
    - SH-07
  concept: []
  adrs:
    - ADR-007
    - ADR-019
supersedes: []
superseded_by: []
---

# REQ-145: Shape Drag-to-Canvas with Entity Lookup and Inline Creation

## Statement

After a shape template from the palette is dropped onto the canvas, the system MUST display an entity lookup dialog. The dialog MUST contain a text input field that shows existing entities of the same type as autocomplete suggestions while typing. If the user selects an existing entity, it MUST be inserted into the diagram as a shape reference (no new creation). If no matching entity is found and the user confirms with "OK", a new entity of the corresponding type MUST be created and simultaneously inserted into the diagram. If "Cancel" is pressed or the drop is undone, NO entity may be created. An entity the person may not read MUST NOT be offered.

## Rationale

In OEA there is a strict separation between the model (entities in the solution) and the representation (shapes in the diagram). Every shape in the diagram is a reference to an entity — not the entity itself. This dialog ensures that the user consciously decides whether to reference an existing entity or create a new one. This prevents accidental duplicates and promotes reuse of existing architecture elements.

## Context

| Scenario | Result |
|---|---|
| User drags AC shape onto canvas, types "Catalog-Service", selects existing entity | Shape is inserted, entity unchanged |
| User drags AC shape onto canvas, types "New-Service", no match, presses OK | New entity "New-Service" [AC] is created + shape inserted |
| User drags AC shape onto canvas, presses Cancel | Shape and drop are undone |
| User drags the same entity a second time into the same diagram | System says that the entity is already in the diagram and selects its shape, or adds a second one if the diagram allows it |
| User types the exact name of an existing entity of this type and does not select it | System points out the existing entity before a new one is created |
| The connection is lost | A new entity can be created; the dialog says that existing entities cannot be searched |

## Type-Specific Fields

### For type=functional

**Inputs (after drop)**:

| Field | Type | Description |
|---|---|---|
| dropPosition | {x, y} | Canvas coordinate of the drop |
| entityType | string | Metamodel type of the dropped shape (e.g. "ApplicationComponent") |
| searchQuery | string | Text entered by the user in the lookup field |

**Processing**:

1. After drop: the entity lookup dialog appears inline on the canvas near the drop position
2. The dialog shows the type badge (e.g. [AC]) and type label as context
3. While typing: `searchDiagramEntities` of the diagram with `q`, `metatypeId` and a page size of 8 — debounce 200 ms; a name that is confirmed is checked with `match=exact` first
4. Autocomplete lists at most 8 hits with type badge and names; existing entities are marked "existing"
5. User selects an existing entity → the canvas adds a shape of it (operation `shape.add`; no creation)
6. User types a new name + confirms → one batch of the operations `entity.create` and `shape.add` of the collaboration session
7. User cancels or presses Escape → no shape, no entity, no operation

**Outputs**:

- Shape appears on the canvas at the drop position
- New entity becomes visible in the explorer tree under the corresponding type folder
- Log: "[INFO] Shape inserted: <Name> (<Type>)  ·  entity: existing|new"

## Acceptance Criteria

**AC1** (Insert existing entity):

- Given: entity "Catalog-Service" [AC] exists in the solution
- When: the user drags an [AC] shape onto the canvas, types "Catalog", sees "Catalog-Service (existing)", selects it
- Then: the shape appears on the canvas; no new object in the model; log shows "existing"

**AC2** (Create new entity):

- When: the user types "New-Reporting-Service", no autocomplete match, presses OK
- Then: a new entity "New-Reporting-Service" [AC] is created; the shape appears on the canvas; explorer tree updated

**AC3** (Autocomplete while typing):

- When: the user types "auth"
- Then: the dropdown shows at most 8 entities with "auth" in the name; response time < 300 ms with 10,000 entities

**AC4** (Cancel = no side effect):

- When: the user presses Cancel or ESC after the drop
- Then: no entity created, no shape in the diagram, drop completely undone

**AC5** (Duplicate warning):

- When: the user selects an entity that is already in the diagram
- Then: the system says so and selects the existing shape, or adds a second one if the diagram allows it

**AC6** (Same name):

- Given: "SAP ERP" exists as an application
- When: the user types "SAP ERP" for a new application and confirms without selecting the existing one
- Then: the system points out the existing entity before a new one is created

**AC7** (Without a mouse):

- When: the user chooses a shape template with the keyboard and presses Enter
- Then: the same dialog opens, and the shape is placed in the visible part of the canvas

**AC8** (Length):

- When: names of 1, 255 and 256 characters and of only blanks are entered
- Then: 1 and 255 can be created, the others not

**AC9** (Check not possible):

- When: the server cannot check the name
- Then: the dialog says so and creates only after "Create anyway"

**AC10** (Container):

- When: an existing entity is dropped into a container
- Then: it is nested, and its parent changes only after "New parent?" (REQ-237)

**AC11** (Deletion pending):

- When: an entity was deleted offline on this device
- Then: it is shown greyed out and cannot be chosen

## Dependencies

- Blocked by: REQ-144 (shape palette), REQ-031 (create entity)
- Related: REQ-047 (filter queries), REQ-146 (delete behavior)
- Affects: ADR-007 (canvas library — drag-and-drop API)

## Implementation Notes

- Implemented by US-171 (OpenSpec change `us-171-stencil-list`): the pop-up is a non-modal dialog on the canvas at the drop position; the search is `searchDiagramEntities` (`q`, `metatypeId`, `match=contains|exact`, page size 8), which returns only entities of the types of the viewpoint that the caller may read
- Entity create and shape insert are one batch of the collaboration session (one undo entry); an entity that is chosen adds only the shape
- Without a connection the pop-up lists the entities known on the page and still creates a new entity (offline editing, US-164)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-29 | Requirements Engineer | Initial draft |
| 0.2.0 | 2026-12-23 | requirements-engineer | Aligned with the owner request of 2026-12-23 (US-171): entity already in the diagram, same name, offline, keyboard, visibility |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
