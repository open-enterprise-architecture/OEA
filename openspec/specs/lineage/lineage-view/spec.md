# lineage/lineage-view Specification

## Purpose

Defines the lineage page SCR-023 and the lineage tab of the entity details: how a lineage is chosen, drawn and explored, and the entity search for its start.

## Requirements

### Requirement: Lineage page

The menu entry "Data lineage" SHALL open SCR-023 for holders of `entity:read`, with a start search, the direction (`upstream`, `downstream`, `both`, `impact`), the depth 1–100 (default 50), a filter of at most 50 metatypes and, for a system start, a data object. The choice SHALL be kept in the URL. The details modal and "Show lineage" in the canvas menu SHALL open it for an element.

Trace: US-065, REQ-062, owner decisions 2026-11-28

#### Scenario: Open from the menu

- **WHEN** Lukas opens "Data lineage", searches "Customer Master" and chooses downstream
- **THEN** the graph of its downstream lineage is shown, and the URL names the start and the direction

#### Scenario: Open from the canvas

- **WHEN** Lukas right-clicks the data object "Order" in a diagram and chooses "Show lineage"
- **THEN** SCR-023 opens with "Order" as start

#### Scenario: No lineage for a connection

- **WHEN** Lukas right-clicks an edge, or opens the details of a connection
- **THEN** neither "Show lineage" nor the tab "Lineage" is offered

#### Scenario: Depth limits

- **WHEN** Lukas enters the depth 1, 100, 0 or 101
- **THEN** 1 and 100 are queried, and 0 and 101 are refused with a message

#### Scenario: Filter limit

- **WHEN** Lukas chooses 50 metatypes, and then a 51st
- **THEN** the 50 are queried, and the 51st is refused with a message

#### Scenario: Lineage model incomplete

- **GIVEN** the data-flow part of the lineage model is unset
- **WHEN** Lukas opens the lineage of "Customer Master"
- **THEN** the page says "The lineage model is incomplete" instead of a graph

### Requirement: Entity search for the lineage start

`searchEntities` (`entity:read`) SHALL page the active element entities, without connections, whose name contains `q` ignoring case with `%` and `_` literal, optionally of one metatype, ordered by name then ID. `q` over 255 characters and a `pageSize` outside 1–200 SHALL give 400; an unknown or connection metatype 422 naming `metatypeId`.

Trace: US-065, owner decisions 2026-11-28

#### Scenario: Find a data object

- **WHEN** Lukas searches "cust"
- **THEN** he gets "Customer Master" and no data flow

#### Scenario: Search limits

- **WHEN** `q` has 255 characters and `pageSize` is 1 or 200, and other searches use 256 characters, 0 or 201
- **THEN** the first are accepted, the others are rejected with 400

#### Scenario: Without entity:read

- **WHEN** a person without `entity:read` searches
- **THEN** the request is rejected with 403

### Requirement: Lineage graph

The graph SHALL lay out nodes in layers along the flows from left to right, the start drawn when an edge names it; systems as boxes, tasks as rounded boxes, data flows as arrows named by their carried data objects, data associations dashed with the transformation type; origins, sinks, `impact` and cycles SHALL be marked by text, not colour alone. It SHALL draw at most 500 nodes and list the rest in a table.

Trace: US-065 AC1–AC3, REQ-062 AC1–AC3, REQ-081 AC6

#### Scenario: Chain

- **GIVEN** SAP ERP → DWH → BI Tool carry "Customer Master"
- **WHEN** its lineage is shown downstream, and then upstream
- **THEN** both times SAP ERP, DWH and BI Tool lie left to right, SAP ERP marked "Origin" and BI Tool "Sink", each arrow named "Customer Master"

#### Scenario: Cycle

- **WHEN** the result has `cycleDetected`
- **THEN** a notice "Cycle detected" is shown, and the edges of the cycle are marked "Cycle"

#### Scenario: Node cap

- **WHEN** a result has 500 nodes, and another 501
- **THEN** the first draws 500 nodes and no table, the second draws 500 nodes and lists one in a table with a notice

#### Scenario: Truncated

- **WHEN** the result is truncated
- **THEN** a notice says that the lineage is incomplete

#### Scenario: Empty

- **WHEN** no flow carries the start
- **THEN** the page says "No lineage for this entity"

### Requirement: Explore the lineage

A node or edge SHALL be selectable by click and keyboard; a right click or Shift+F10 SHALL offer "Show details" and, for a node, "Show lineage from here". The graph SHALL zoom and pan, with "Fit view".

Trace: US-065, owner decisions 2026-11-28

#### Scenario: Lineage from here

- **WHEN** Lukas chooses "Show lineage from here" on DWH
- **THEN** the page shows the lineage with DWH as start, and the URL changes

#### Scenario: Restricted transformation type

- **GIVEN** the reader may not read "Transformation type"
- **WHEN** the graph shows an output association
- **THEN** its label reads "Restricted"
