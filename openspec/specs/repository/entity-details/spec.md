# repository/entity-details Specification

## Purpose

Defines the details of one entity, read in a large modal over the current view: its values, its connections per connection type, its appearances in diagrams and its lineage, and how "Show details" opens it from the entity names of the work area.

## Requirements

### Requirement: Details of an entity

`getEntityDetails` (`entity:read`) SHALL return name, metatype, version, description, the values redacted and audited as by `getDiagramEntityDetails`, the missing mandatory properties, for a connection its source and target, the number of connections per connection metatype and direction, and the number of diagrams showing it. A deleted entity SHALL give 404 except for `entity:restore`, which sees it marked deleted.

Trace: REQ-230, owner decision 2026-11-28, UC-06, REQ-160

#### Scenario: Details of a system

- **GIVEN** "SAP ERP" has three outgoing "Data Flow" connections, one incoming "Composition", and shapes in two diagrams
- **WHEN** Lukas reads its details
- **THEN** the counts are "Data Flow" outgoing 3, "Composition" incoming 1, and 2 diagrams

#### Scenario: Restricted value

- **GIVEN** Lukas may not read "Cost center"
- **WHEN** he reads the details
- **THEN** "Cost center" is marked restricted without a value

#### Scenario: Read through the override

- **GIVEN** Lukas can read "Cost center" only through an override role
- **WHEN** he reads the details of "SAP ERP"
- **THEN** he gets the value, and one `property-override-access` event with the channel `entity-details` names the property and the entity

#### Scenario: Deleted entity

- **WHEN** a reader without `entity:restore` reads a deleted entity, and then a holder of `entity:restore`
- **THEN** the first gets 404, the second the details marked as deleted

#### Scenario: Without entity:read

- **WHEN** a person without `entity:read` reads the details
- **THEN** the request is rejected with 403

#### Scenario: Unknown entity

- **WHEN** Lukas reads the details of an ID that no entity has
- **THEN** the request is rejected with 404

### Requirement: Connections of an entity

`listEntityConnections` (`entity:read`) SHALL page the active connections of one connection metatype and direction of an entity, ordered by the other end's name ignoring case then ID, each with ID, name, version, the other end's ID, name and metatype, and whether it is a connection; pages of 1–200 (default 50) with a cursor. A metatype that is unknown or no connection metatype SHALL give 422 naming `metatypeId`.

Trace: REQ-230, owner decision 2026-11-28, US-067

#### Scenario: Outgoing data flows

- **WHEN** Lukas lists the outgoing "Data Flow" connections of "SAP ERP"
- **THEN** he gets three entries with Billing, CRM and DWH as other ends, in this order

#### Scenario: Connection of a connection

- **WHEN** Lukas lists the outgoing "Carries Data" connections of the data flow "SAP ERP → DWH"
- **THEN** the entry names "Customer Master" as other end

#### Scenario: Not a connection metatype

- **WHEN** Lukas lists the connections of "SAP ERP" with the metatype "Application Component"
- **THEN** the request is rejected with 422 naming `metatypeId`

#### Scenario: Page limits

- **WHEN** the page size is 1, 200, 0 or 201
- **THEN** 1 and 200 are accepted, 0 and 201 are rejected with 400

### Requirement: Diagram appearances of an entity

`listEntityDiagramUsages` (`entity:read`) SHALL page the diagrams that are not deleted and show the entity as a shape or, for a connection, as an edge whose endpoints are not deleted, ordered by name then ID, with name, viewpoint, notation, the number of shapes or edges and the last change; pages as for connections.

Trace: REQ-230, owner decision 2026-11-28

#### Scenario: Two diagrams

- **GIVEN** "SAP ERP" is shown twice in "Landscape" and once in "Order process"
- **WHEN** Lukas lists its diagram appearances
- **THEN** both diagrams are listed, "Landscape" with 2 shapes

#### Scenario: Deleted diagram

- **WHEN** "Order process" is deleted
- **THEN** it is no longer listed

### Requirement: Details in the state of a solution

`getSolutionEntityDetails` (`entity:read`) SHALL return an entity, or a proposed one by its delta, as the solution sees it: its baseline entry with the solution's own delta applied, its lifecycle, values redacted as in the deltas, and the counts. Exactly one of `entityId` and `deltaId` SHALL be given, else 422; an unknown solution, delta or entity not in its content SHALL give 404.

Trace: REQ-230, owner decision 2026-11-28, US-041, US-155, REQ-039

#### Scenario: Modified entity

- **GIVEN** "CRM Replacement" modifies "Release" of "ERP-Core" from `v4` to `v5`
- **WHEN** Michael opens the details of "ERP-Core" in "CRM Replacement", and then in the repository
- **THEN** the first shows `v5` and the lifecycle `modified`, the second `v4`

#### Scenario: Proposed entity

- **GIVEN** "CRM Replacement" proposes "CRM Cloud" by a delta `new`
- **WHEN** Michael opens its details from the changes
- **THEN** the modal shows its proposed values, the lifecycle `proposed`, no connections, and no tabs "Diagrams", "Lineage" and "History"

#### Scenario: Basis predecessor

- **GIVEN** "Analytics Platform" targets a plateau with the basis `predecessor`, whose solution renames "ERP-Core" to "ERP-Core 2"
- **WHEN** Michael opens the details of "ERP-Core" in "Analytics Platform"
- **THEN** the name is "ERP-Core 2"

#### Scenario: Neither or both keys

- **WHEN** a request names neither `entityId` nor `deltaId`, or both
- **THEN** it is rejected with 422 naming `entityId`

#### Scenario: Without entity:read

- **WHEN** a person without `entity:read` reads the details in a solution
- **THEN** the request is rejected with 403

### Requirement: Connections in the state of a solution

`listEntityConnections` with `solutionId` SHALL return the repository connections with each other end's name and lifecycle in the solution's content, a connection with an end retiring there marked `retiring`, ordered by the other end's name in the solution. An unknown solution SHALL give 404.

Trace: REQ-230, owner decision 2026-11-28, solution/solution-go-live

#### Scenario: Retiring end

- **GIVEN** "CRM Replacement" retires "CRM-Legacy", the target of the data flow "ERP-Core → CRM-Legacy"
- **WHEN** Michael lists the outgoing data flows of "ERP-Core" in "CRM Replacement"
- **THEN** the flow is listed, marked `retiring`, with "CRM-Legacy" as `retiring` end

#### Scenario: Renamed end

- **GIVEN** "CRM Replacement" renames "DWH" to "Data Platform"
- **WHEN** Michael lists the outgoing data flows of "ERP-Core" in "CRM Replacement"
- **THEN** the other end is named "Data Platform"

### Requirement: Modal in the state of a solution

"Show details" in a solution's baseline, changes and diff SHALL open the modal in the solution's state, marked "Solution: <name>" and "State of the solution", with names inside opened in the same context and "Show repository state" for an existing entity. "Diagrams", "Lineage" and "History" SHALL show the repository with a notice saying so.

Trace: REQ-230, owner decision 2026-11-28

#### Scenario: Labelled modal

- **WHEN** Michael right-clicks "ERP-Core" in the baseline of "CRM Replacement" and chooses "Show details"
- **THEN** the modal shows "Solution: CRM Replacement" and "State of the solution"

#### Scenario: Lineage notice

- **WHEN** Michael opens the tab "Lineage" there
- **THEN** it shows the repository lineage with the notice "Lineage of the repository; the changes of this solution are not applied"

#### Scenario: Back to the repository

- **WHEN** Michael chooses "Show repository state"
- **THEN** the modal shows the repository details of "ERP-Core" without the solution badge

### Requirement: Entity details modal

"Show details" SHALL open a large modal over the current view, titled by the entity, with the tabs "Overview", "Connections" (grouped by connection metatype and direction, with "Load more"), "Diagrams" (each opening the diagram), "Lineage" (not for a connection), "Documentation" and "History". A name in the modal SHALL open its details with "Back". The modal SHALL be read-only, keep the focus and close with Escape.

Trace: REQ-230, owner decisions 2026-11-28 and 2026-11-29

#### Scenario: Navigate within the modal

- **WHEN** Lukas opens the details of "SAP ERP", clicks "DWH" in "Connections" and then "Back"
- **THEN** the modal shows "DWH", then "SAP ERP" again, and the view behind it is unchanged

#### Scenario: Close

- **WHEN** Lukas presses Escape
- **THEN** the modal closes, and the focus returns to the name that opened it

#### Scenario: Open a diagram

- **WHEN** Lukas clicks "Landscape" in "Diagrams"
- **THEN** the modal closes and the diagram opens

### Requirement: Show details on every entity name

A right click on an entity name, or Shift+F10 or the context menu key on a focused one, SHALL offer "Show details" in the catalog, the navigation tree, the solution browser, the canvas (shapes and edges, also for readers) and its details panel, "Deleted entities", solution deltas and baseline, the history, lineage nodes, dashboard table widgets, the entity searches and the connection panel. The portal SHALL not offer it.

Trace: REQ-230, owner decision 2026-11-28

#### Scenario: Catalog

- **WHEN** Lukas right-clicks "SAP ERP" in a catalog and chooses "Show details"
- **THEN** the details modal of "SAP ERP" opens over the catalog

#### Scenario: Canvas edge

- **WHEN** a reader with `entity:read` only right-clicks the edge "SAP ERP → DWH" and chooses "Show details"
- **THEN** the details of the data flow open

#### Scenario: Keyboard

- **WHEN** Lukas focuses a name in the navigation tree and presses Shift+F10
- **THEN** the context menu with "Show details" opens

#### Scenario: Portal

- **WHEN** a portal user right-clicks a name in a portal catalog
- **THEN** no "Show details" is offered

### Requirement: Documentation tab

The tab "Documentation" SHALL list the documents of the entity and its offered collections with progress, and "Open" leading to SCR-069. `entity:write` SHALL get "Start", the only write of the modal. In the state of a solution, "Open" SHALL open the solution's documentation, without "Start". The tab SHALL be hidden for a connection, a deleted entity and without a document or offered collection.

Trace: REQ-230, US-071 AC1 AC4, REQ-206, owner decisions 2026-11-29 and 2026-12-05

#### Scenario: Documentation tab

- **WHEN** Michael opens the details of "CRM", which has a document in "Arc42 Architecture" with 3 of 12 chapters written
- **THEN** the tab "Documentation" lists "Arc42 Architecture" with "3 / 12 written", and "Open" closes the modal and opens SCR-069

#### Scenario: Start from the tab

- **WHEN** Michael, holding `entity:write`, clicks "Start" on the offered collection "Security Review"
- **THEN** the document is started and SCR-069 opens, while a reader sees the offered collection without "Start"

#### Scenario: Hidden tab

- **WHEN** Michael opens the details of a connection, of a deleted entity, or of an entity without a document and without an offered collection
- **THEN** the modal shows no tab "Documentation"

#### Scenario: In the state of a solution

- **WHEN** Michael opens the details of "CRM" from "CRM Renewal", or of the proposed entity "Salesforce"
- **THEN** the tab lists the documents in the state of the solution, and "Open" opens SCR-069 marked "Solution: CRM Renewal"

### Requirement: Entity names by ID

`resolveEntityNames` SHALL answer, for 1 to 200 entity and delta IDs, the current name of each resolvable one: active entities with repository names, deltas only once gone live; with `solutionId` the names in the solution's state, including its proposed entities. Unresolvable IDs SHALL be left out, duplicates answered once. It SHALL need `entity:read`, return no property values and not be audited.

Trace: REQ-230, US-073 AC3 AC6, REQ-070 AC4 AC5, REQ-206, owner decisions 2026-12-07

#### Scenario: Resolve names

- **WHEN** Michael resolves the IDs of "CRM-System", of a deleted entity and of an unknown ID
- **THEN** the answer holds only "CRM-System" with its ID

#### Scenario: Renamed entity

- **WHEN** "CRM-System" was renamed to "Salesforce CRM" and its ID is resolved
- **THEN** the answer holds "Salesforce CRM"

#### Scenario: State of a solution

- **GIVEN** the solution "CRM Renewal" renames "CRM-System" to "CRM Cloud" and proposes "Customer Portal"
- **WHEN** Michael resolves the ID of "CRM-System" and the delta of "Customer Portal" with the solution
- **THEN** the answer holds "CRM Cloud" and "Customer Portal"

#### Scenario: Delta without solution

- **WHEN** the delta of "Customer Portal" is resolved without a solution, before and after the go-live of "CRM Renewal"
- **THEN** it is left out before, and answered with "Customer Portal" and its new entity ID after

#### Scenario: Count boundaries

- **WHEN** 1 ID, 200 IDs (entity and delta IDs together), 0 IDs and 201 IDs are resolved
- **THEN** the first two answer 200 and the last two answer 400

#### Scenario: Value boundaries

- **WHEN** the IDs 1 and 2147483647 are resolved, and in other requests 0, 2147483648 and a malformed delta ID
- **THEN** the first request answers 200 and the others 400

#### Scenario: Without permission

- **WHEN** a caller without `entity:read` resolves an ID
- **THEN** the answer is 403 and no name is returned

### Requirement: The details name what the caller may change

The details of an entity SHALL say whether the caller may change name and description, and per active mapped property whether they may read and change it. In a solution the marks SHALL follow `solution:write`, the state of the solution and of the entity, and the answer SHALL name the delta this solution holds for it. In the web portal everything SHALL be marked as not changeable. Every write SHALL check again.

Trace: REQ-230, US-174 AC2, AC3, REQ-160, design D2

#### Scenario: Writer

- **WHEN** Kurt with `entity:write` reads "SAP ERP"
- **THEN** name and description are marked as changeable, and a property without a write role for him as not changeable

#### Scenario: Reader

- **WHEN** Franz with only `entity:read` reads "SAP ERP"
- **THEN** nothing is marked as changeable

#### Scenario: Imported entity

- **WHEN** Kurt reads an entity imported by a content package
- **THEN** only the properties of the organization are marked as changeable

#### Scenario: Unreadable property

- **WHEN** Kurt reads an entity with a property he may not read
- **THEN** the property is marked as not readable, whether or not it has a value

#### Scenario: Entity in a completed solution

- **WHEN** Michael with `solution:write` reads "SAP ERP" in an implemented solution
- **THEN** nothing is marked as changeable, and the solution is marked as completed
