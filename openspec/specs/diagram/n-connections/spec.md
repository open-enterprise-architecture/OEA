# diagram/n-connections Specification

## Purpose

Defines how the canvas shows that a connection carries further connections (n-connections, ADR-010), how the connection panel lists and filters them, and how n-connections are added and removed with the save of the diagram.

## Requirements

### Requirement: n-connection indicator

Each edge SHALL carry `nConnectionCount` and the count per connection metatype of the active connections starting at its connection. An edge with a count above zero SHALL show one focusable circle with `•••` and the count, visible at every zoom; a double click, Enter or Space on it SHALL open the connection panel and add no bend point.

Trace: US-066 AC1–AC3, REQ-063 AC1, AC2, AC6, ADR-010

#### Scenario: Indicator shown

- **GIVEN** the data flow "ERP → DWH" carries two data objects and has one "Security Control"
- **WHEN** Lukas opens the diagram
- **THEN** its edge shows one indicator with 3, and the edge carries "Carries Data" 2 and "Security Control" 1

#### Scenario: No indicator

- **WHEN** a data flow has no n-connection
- **THEN** its edge shows no indicator and its count is 0

#### Scenario: Deleted n-connection

- **WHEN** one "Carries Data" is deleted
- **THEN** the count is 2 after a reload

#### Scenario: Open by double click

- **WHEN** Lukas double-clicks the indicator of "ERP → DWH"
- **THEN** the connection panel opens, and the edge has no new bend point

### Requirement: Connection panel

The panel SHALL show "Source → Target (type)", one chip per connection metatype with its count, all active at first; a click on a chip while all are active SHALL keep only it, otherwise toggle it, and turning off the last SHALL activate all. Each entry SHALL show ID, type and target name, metatype and ID. Without `entity:write` no "Add", without `entity:delete` no "×".

Trace: US-067 AC1–AC5, REQ-063 AC3, AC4

#### Scenario: Chips

- **WHEN** Lukas opens the panel of "ERP → DWH"
- **THEN** the header reads "ERP → DWH (Data Flow)", the chips are "Carries Data (2)" and "Security Control (1)", both active, and three entries are listed

#### Scenario: Keep one chip

- **WHEN** Lukas clicks "Security Control" while both chips are active
- **THEN** only the "Security Control" entry is listed

#### Scenario: Several chips

- **WHEN** Lukas then clicks "Carries Data"
- **THEN** all three entries are listed

#### Scenario: Entry

- **THEN** an entry reads "Carries Data #103 → Customer Master (Data Object, ID 42)", and a right click on it offers "Show details"

#### Scenario: Reader

- **WHEN** a reader with `entity:read` only opens the panel
- **THEN** there is no "Add" and no "×"

### Requirement: Add and remove n-connections

"Add" SHALL offer the connection metatypes whose source list allows the edge's connection metatype and search the active targets they allow; the save SHALL create the connection from `sourceEdgeConnectionId`, the connection of an edge of the request or the stored layout, to an existing entity. "×" SHALL put it into `removedConnections` (`entity:delete`, 403 before every 422). Endpoint and depth checks SHALL apply.

Trace: US-067, REQ-063, ADR-010, owner decisions 2026-11-28

#### Scenario: Add carries data

- **WHEN** Lukas adds "Carries Data" to "Order Item" in the panel of "ERP → DWH" and saves
- **THEN** the connection exists with the data flow as source, the view has no edge for it, and the indicator shows 4

#### Scenario: Type not allowed

- **WHEN** an API call adds a connection whose metatype does not allow the data flow as source
- **THEN** the save is rejected with 422 `SOURCE_NOT_ALLOWED` naming `newConnections[0]`, and nothing changes

#### Scenario: Edge not in the diagram

- **WHEN** an API call names as `sourceEdgeConnectionId` a connection that no edge of the request or the stored layout shows, or names it together with `sourceShapeId`
- **THEN** the save is rejected with 422 `EDGE_NOT_IN_LAYOUT`, or `CONNECTION_SOURCE_INVALID`, and nothing changes

#### Scenario: Depth exceeded

- **WHEN** an API call adds an n-connection to an edge whose connection itself starts at a connection
- **THEN** the save is rejected with 422 `CONNECTION_DEPTH_EXCEEDED`, and nothing changes

#### Scenario: Remove

- **WHEN** Lukas removes "Carries Data #103" and saves
- **THEN** the connection is deleted, restorable, and the indicator shows one less

#### Scenario: Without entity:delete

- **WHEN** an API call by a holder of `entity:write` without `entity:delete` removes an n-connection and also carries an invalid new connection
- **THEN** it is rejected with 403, not 422, and nothing changes

#### Scenario: Stale n-connection

- **GIVEN** Kurt changed "Carries Data #103" after Lukas read it
- **WHEN** Lukas removes it and saves
- **THEN** the save is rejected with 409 `entity-version-conflict`, and nothing changes

#### Scenario: Limits

- **WHEN** a save adds 500 new connections and removes 500, and another adds or removes 501
- **THEN** the first is accepted, the second is rejected with 400

### Requirement: Targets of an n-connection

`searchDiagramReferenceTargets` with `part=n-connection` and `connectionMetatypeId` (`entity:read`) SHALL page the active entities of the type's allowed targets and their subtypes, or all active elements for an empty target list. A type that is unknown, no connection type or not allowed to start at a connection, or a `connectionMetatypeId` with another part, SHALL give 422 naming `connectionMetatypeId`.

Trace: US-067, REQ-063, ADR-010

#### Scenario: Allowed targets

- **GIVEN** "Carries Data" allows "Data Object" as target, and "Order Item" is of a subtype of it
- **WHEN** Lukas searches the targets of "Carries Data" with "Ord"
- **THEN** he gets "Order" and "Order Item", and no system

#### Scenario: Type not starting at a connection

- **WHEN** Lukas searches the targets of "Composition"
- **THEN** the response is 422 naming `connectionMetatypeId`

#### Scenario: Search limits

- **WHEN** `q` has 255 characters, and another 256
- **THEN** the first is accepted, the second is rejected with 400
