---
id: UC-10
title: Model Business Processes According to BPMN 2.0
version: 0.3.0
status: draft
priority: must
created: 2026-06-26
author: requirements-engineer
primary_actor: SH-08
references:
  secondary_actors:
    - SH-04
    - SH-07
  stakeholders:
    - SH-08
    - SH-04
    - SH-07
  concept:
    - concept/20-entities/09-process-architecture.md
    - concept/20-entities/06-core-entity-types.md
  business_objects:
    - process
    - entity
    - metamodel-configuration
    - viewpoint
  requirements:
    - REQ-076
    - REQ-077
---

# UC-10: Model Business Processes According to BPMN 2.0

## Diagram

```plantuml
@startuml UC-10-BPMN
left to right direction
skinparam actorStyle awesome

actor "Anna\n(Business Analyst)" as Anna
actor "Michael\n(Solution Architect)" as Michael
actor "Sabine\n(Business Engineer)" as Sabine

rectangle "OEA – Model Business Processes (BPMN 2.0)" {
  usecase "Create Process Diagram\n(BPMN Viewpoint)" as UC_Create
  usecase "Configure Pool &\nLanes" as UC_Pool
  usecase "Place Tasks\n& Assign Persons" as UC_Tasks
  usecase "Connect SequenceFlow &\nGateways" as UC_Flow
  usecase "Link Task to\nApplication" as UC_App
  usecase "Save Process\n(Repository)" as UC_Save
}

Anna --> UC_Create
Anna --> UC_Pool
Anna --> UC_Tasks
Anna --> UC_Flow
Michael --> UC_App
Sabine --> UC_Create

UC_Create ..> UC_Pool : <<include>>
UC_Pool ..> UC_Tasks : <<include>>
UC_Tasks ..> UC_Flow : <<include>>
UC_Tasks ..> UC_App : <<extend>>
UC_Create ..> UC_Save : <<include>>
@enduml
```

## Goal

The business analyst persona can model business processes directly in the OEA tool in BPMN 2.0. In doing so, she assigns roles and organizational units to lanes and concrete persons to tasks — without needing a separate process tool. Process models are part of the shared EA repository and can thus be linked with applications, capabilities and architecture domains.

## Actors

- **Primary**: SH-08 (Anna – Business Analyst)
- **Secondary**: SH-04 (Michael – Solution Architect; links tasks with applications), SH-07 (Sabine – Business Engineer; configures BPMN types in the metamodel)

## Preconditions

1. OEA instance is running; Anna is logged in and holds `entity:write`
2. The viewpoint "Process Model (BPMN 2.0)" is in the metamodel: it comes with the starter package `oea-starter-bpmn`, which a metamodel administrator imports (also next to the TOGAF package) and can adapt by subtypes
3. OrganizationalUnit and role entities exist in the repository (may also be empty)

## Postconditions

- Process diagram is persistently stored in the repository
- All process elements (pool, lane, task, event, gateway) are created as ArchitectureEntities with correct EntityTypeIds
- Assignment connections ("Belongs To" from a lane or pool to an organizational unit, "Performs Role" to a role, "Responsible" from a task to a person) are anchored in the repository
- Process model is viewable read-only in the web portal (SH-03/04)

## Basic Flow

1. Anna opens an existing diagram or creates a new diagram and selects the viewpoint "Process Model (BPMN 2.0)"
2. The canvas palette shows BPMN-specific elements: pool, lane, task variants, events, gateways — according to the metamodel configuration
3. Anna drags a **pool** onto the canvas and enters its name in the pop-up, where an existing entity can be chosen instead; "Set participant" in its context menu assigns the organizational unit ("Belongs To")
4. Anna inserts one or more **lanes** into the pool; for each lane she can:
   - Assign an **organizational unit** ("Belongs To"; a lane has one at most)
   - Assign one or more **roles** ("Performs Role")
   - (change `us-075-lane-assignments`: the entries "Assign organizational unit" and "Assign role" of the context menu, the badge and the chips on the lane; a pool has "Set participant"; a lane or pool of an organizational unit or role assigns the shapes in it instead of nesting them)
5. Anna places **tasks** (UserTask, ServiceTask, BusinessRuleTask etc.) within the lanes; a task dropped into a lane is nested in the lane and becomes a child of the lane's entity (the entity hierarchy replaces the connection `bpmn-contained-in`; change `us-074-bpmn-process-diagrams`)
6. For UserTasks, Anna opens the detail panel and assigns a **person** from the repository ("Responsible") and, for every task, a required role ("Performs Role"), each with "Add" in the detail panel; the user task shows the person as an avatar. The detail panel of every shape shows the name, description and property values of its entity; Anna changes them there and saves them with the diagram (change `us-074-diagram-entity-details`; the assignment of persons, roles and organizational units comes with `us-075-lane-assignments`)
7. Anna connects elements with **SequenceFlow** connections (generic connections between shapes, with bend points, are drawn by handle drag from change `us-074-diagram-connections`; existing connections are shown only on request, and "Add connected element" places a new element at the default length of the connection type; change `us-074-diagram-nesting` nests shapes in containers, so that the pools and lanes of BPMN can follow); gateways (exclusive, parallel, inclusive) are inserted via the palette; the BPMN symbols, the grouped palette and the flow lines come with change `us-074-bpmn-process-diagrams`, which marks a sequence flow across pools or a message flow within one pool with a warning without blocking the save; change `us-074-bpmn-pools-and-lanes` stacks the lanes of a pool automatically (also side by side in a vertical pool), offers icons to insert a lane next to a lane and collapses sub-processes per diagram
8. Anna optionally draws a connection from a task to an application, if the viewpoint allows both: it links the process step with the supporting system in the EA repository
9. System saves every change when its gesture ends; there is no "Save" (US-162). A save of the whole layout through the API is atomic

Data (change `us-083-bpmn-data-objects`): between steps 6 and 7 Anna places **data objects** and **data stores** in the process – a viewpoint decides which entity type is drawn as one, so an existing TOGAF "Data Object" is placed with "Add existing" – and connects them to tasks: a drag from a data object to a task draws a data input association, from a task to a data object a data output association, whose details panel records what the task does with the data ("Transformation type", "Affected attributes", "Condition"). A data store names the element that realizes it with "Realized by…". Data objects do not nest in lanes and are not assigned by them. The lineage through processes follows with the lineage API and view.

## Alternative Flows

**A1 — OrganizationalUnit does not exist**:

- Step 3/4: Assignment dropdown shows an empty list
- Anna selects "Create new" with the typed name and the type; the organizational unit is created with the assignment, without a shape
- Flow continues as in the basic flow

**A2 — Person does not exist in the repository**:

- Step 6: Person not found in autocomplete
- Anna can leave the field empty (assignment optional) and add it later

**A3 — Viewpoint with standard BPMN types only**:

- Steps 1–9 run without company-specific subtypes; all tasks appear as `bpmn-task` or standard subtype

**A4 — Change the viewpoint** (REQ-238): Anna chooses another viewpoint; the dialog names the shapes that become conflicts, and she removes them before she changes anything else.

**A5 — Reuse an existing entity** (REQ-145, REQ-237): Anna chooses the entity in the pop-up or with "Add existing"; the editor offers its children and its connections to shown entities.

## Exception Flows

**E1 — Rule of BPMN violated**: a sequence flow to a non-BPMN element or a data association in the wrong direction is not offered; a flow that crosses a pool boundary is marked with a warning and saved.

**E2 — Mandatory value missing**: the new element is saved and marked "Incomplete"; Anna fills the value in the properties panel.

**E3 — Somebody else changes the same element**: see [UC-24](./UC-24-collaborate-in-real-time.md).

## Acceptance Criteria

**AC1** (pool/lane structure):

- Given: Anna has opened the viewpoint "Process Model (BPMN 2.0)"
- When: She creates a pool and inserts lanes
- Then: Pool appears as a container on the canvas; lanes as swim lanes within the pool; tasks can be placed in lanes

**AC2** (OrgUnit assignment):

- When: Anna connects a lane with an OrgUnit
- Then: `bpmn-lane-belongs-to-org-unit` connection stored in the repository; lane shows OrgUnit name as label or badge

**AC3** (role assignment):

- When: Anna connects a lane with a role
- Then: `bpmn-lane-performs-role` connection stored; several roles per lane possible

**AC4** (person assignment):

- When: Anna assigns a person to a UserTask
- Then: `bpmn-task-assigned-to` connection stored; task shows person avatar or initials as indicator

**AC5** (process elements in catalog):

- Given: Process diagram is saved
- When: Anna opens a catalog for `bpmn-user-task`
- Then: All UserTask entities from all diagrams appear; join column shows assigned person and lane

**AC6** (metamodel configurability):

- Given: Admin has configured a subtype `approval-task extends bpmn-user-task`
- When: Anna opens the process diagram
- Then: `approval-task` appears in the palette; can be placed and assigned like any other task

**AC7** (web portal readability):

- When: User with role "Viewer" (web portal) opens the process diagram
- Then: BPMN canvas visible read-only; OrgUnit and person assignments as tooltips

**AC8** (BPMN Descriptive conformance):

- When: Anna models a process using any element of the BPMN 2.0.2 Descriptive conformance sub-class (e.g. call activity, timer start event, text annotation, group, nested lanes)
- Then: The element is available in the palette, can be placed and saved, and is restored unchanged after reload (REQ-076)

## Out of Scope

- BPMN 2.0 XML export/import (separate, priority: medium — SH-08 concern)
- Simulation / process execution
- DMN integration (decision tables)

## Concept Reference

- §9 Process Architecture: BPMN as adapter module, process as ArchitectureEntity
- §6 Core Entity Types: OrganizationalUnit as configurable EntityType

## Realignment

- 2026-11-19, OpenSpec change `us-074-diagrams` (owner decisions 2026-11-19): step 1 creates a diagram as an object – a name (1–200 characters, unique ignoring case), an optional description and a viewpoint that is fixed afterwards – with `entity:write` (persons and service accounts); reading needs `entity:read`. Diagrams are found on the page "Diagrams" (SCR-067), in the category "Diagrams" of the browser and in the navigation tree. Deleting a diagram marks it as deleted and keeps it restorable with `entity:restore`; the entities stay. The canvas with the palette, the layout and saving ("Save" when working alone, immediately when collaborating) follow with `us-074-diagram-canvas`; the plateau of a diagram is not part of this change.
- 2026-11-20, OpenSpec change `us-074-diagram-canvas` (owner decisions 2026-11-19 and 2026-11-20): steps 1, 2 and 9 get the canvas (SCR-021). With `entity:write` the analyst places new entities from the palette of the viewpoint – a name and a type only, with the default size of the type in the viewpoint (90 × 30 pt without a stored size) – and existing entities with "Add existing", moves, resizes and removes shapes ("Remove from diagram" leaves the entity; the same entity may appear several times) and saves with "Save"; leaving with unsaved changes asks first, and a diagram changed by someone else is reloaded. A new entity whose type has a mandatory property without default value is created and marked as incomplete until the value is written; every other write still requires it. A reader sees the canvas read-only. The details panel, connections, "Delete from repository", the change of the viewpoint and the BPMN shapes follow with later changes.
- 2026-11-26, OpenSpec change `us-074-diagram-viewpoint-change` (owner decisions 2026-11-19 and 2026-11-26): step 1 allows changing the viewpoint of an existing diagram ("Change viewpoint", saved at once, with a preview of the shapes and edges that become conflicts); shapes and edges whose type the viewpoint does not allow stay as conflicts – also after a change of the viewpoint itself – and further changes can be saved only after every conflict is removed from the diagram or its type is allowed in the viewpoint.
- 2027-01-02, OpenSpec change `us-187-portal-diagrams`: AC7 is realized with the page of a diagram in the web portal (SCR-052); the full name of a person, role or unit shows as tooltip.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added; continuous saving, message flows between pools and the pop-up realigned, A4, A5 and exception flows added |
| 0.3.0 | 2027-01-02 | Change us-187-portal-diagrams | AC7 realized: diagrams in the web portal |
