# Proposal

## Why

Change 1 of S18 brought the lineage model and the lineage query, but the lineage can be read only through the API. US-066 and US-067 make n-connections visible on the canvas, and SCR-023 shows the lineage as a graph. On 2026-11-28 the owner also asked for a details view of every entity, opened by a right click on its name, that lists its connections per connection type, its appearances in diagrams and its lineage. No such view exists yet: only the version history. This is S18 change 2 of 2 ([sprint plan](../../../../docs/sprint-plan.md)).

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-065](../../../../requirements/user-stories/US-065-lineage-query.md) (view), [US-066](../../../../requirements/user-stories/US-066-n-connection-indikator.md), [US-067](../../../../requirements/user-stories/US-067-connection-panel.md) |
| Requirements | [REQ-062](../../../../requirements/req/REQ-062-lineage-graph-api.md), [REQ-063](../../../../requirements/req/REQ-063-n-connection-canvas-rendering.md) |
| Use case | UC-08, UC-06, UC-05 |
| ADRs | [ADR-010](../../../../adrs/ADR-010-n-connection-data-lineage.md), [ADR-007](../../../../adrs/ADR-007-canvas-library.md), [ADR-013](../../../../adrs/ADR-013-api-style.md) |
| Screens | SCR-023 "Data lineage", SCR-012 "Entity details", SCR-021 "Diagram editor" |
| Sprint / Milestone | S18 / Milestone 3 ([sprint plan](../../../../docs/sprint-plan.md)) |

## What Changes

**Owner decisions (2026-11-28):**

- **The lineage page SCR-023 is a page of its own** with a menu entry "Data lineage". It is also opened from the details of an entity and from the canvas context menu.
- **The entity details view is a large modal over the current view.** "Show details" opens it by a right click on an entity name, everywhere an entity name appears.
- **The details view shows:**
  - the entity with its values;
  - all connections, grouped per connection metatype;
  - all appearances in diagrams;
  - the lineage.
- **The connection panel creates n-connections.** It offers "Add", which searches the target in the repository and is saved with "Save" of the diagram, and "×", which removes one with `entity:delete`.
- **The portal comes later.** The indicator and the panel in the portal follow with SCR-054.
- **One change** covers the details, the lineage page, the indicator and the panel.

**Decisions and assumptions of this change (open for review, details in the design):**

- **`getEntityDetails`** (`GET /entities/{id}/details`, `entity:read`) returns:
  - the head: name, metatype, version, description, the missing mandatory properties, deleted, and for a connection its source and target;
  - the values, read by the same service as `getDiagramEntityDetails`, with its redaction and its override audit;
  - the counts of the connections per connection metatype and direction, and the number of diagrams that show the entity.

  A deleted entity gives 404, except for `entity:restore`, which sees it marked as deleted.
- **`listEntityConnections`** (`GET /entities/{id}/connections`, `entity:read`) pages the active connections of one metatype and direction, each with the other end and whether it is a connection. **`listEntityDiagramUsages`** (`GET /entities/{id}/diagram-usages`, `entity:read`) lists the diagrams that show the entity. Both page as `listDiagrams` (1–200, default 50, cursor).
- **`searchEntities`** (`GET /views/entities`, `entity:read`) is new: no existing search works without a diagram or a catalog. It finds active element entities by name for the lineage start (`q` at most 255, pages of 1–200).
- **Details in the state of a solution** (owner decision 2026-11-28): opened from a solution's baseline, changes or diff, the modal shows the entity as the solution sees it, marked "Solution: <name>". `getSolutionEntityDetails` (`GET /solutions/{id}/entity-details`, `entity:read`) returns the baseline entry with the solution's own delta applied, also for a proposed entity by its delta; `listEntityConnections` takes `solutionId` and gives the other ends' names and lifecycles in the solution and marks connections that retire with an end. Diagrams, lineage and history stay in the repository state with a notice. **Owner decision (2026-11-28):** no lineage in the state of a solution; the repository lineage is shown with a notice, because solutions change no data flows (design D5).
- **The modal has the tabs** "Overview", "Connections", "Diagrams", "Lineage" (not for a connection) and "History" (a link to SCR-026).
  - A name in the modal opens that entity's details within the modal, with "Back".
  - The modal is read-only. Values are edited where they were edited before.
- **"Show details" on every entity name of the work area.** One shared name component with the context menu (right click, Shift+F10, context menu key) is used in the catalog, the navigation tree, the solution browser, the canvas and its details panel, "Deleted entities", the solution deltas and baseline, the history title, the dashboard table widgets, the entity searches, the modal, the lineage and the connection panel (the list is in design D2). The canvas menu opens for readers too, and its entry "Details" for the side panel becomes "Properties".
- **The lineage page SCR-023** (`/lineage?start=<id>&direction=…&depth=…`):
  - **Controls:** the start search, the direction (`upstream`, `downstream`, `both` or `impact`), the depth from 1 to 100, the metatype filter of at most 50 types and "Data object" for a system start.
  - **Graph:** laid out in layers along the flows from left to right, the start drawn when an edge names it, systems as boxes, tasks as rounded boxes, data flows named by their carried data objects, data associations dashed with the transformation type, origins, sinks and cycles marked in text.
  - **Interaction:** a click selects, a right click offers "Show details" and "Show lineage from here"; "Open in diagram" is not part of this change.
  - **Large results:** `truncated` is shown as a notice, and the graph draws at most 500 nodes, with the rest in a table.
- **The n-connection indicator** (US-066): each edge carries `nConnectionCount` and the counts per connection metatype; the edge shows one focusable circle with `•••` and the count, visible when zooming; a double click, Enter or Space opens the panel without adding a bend point.
- **The connection panel** (US-067):
  - **Content:** the header "Source → Target (type)", a chip per connection metatype with its count (all active; a click keeps only that one, further clicks toggle, as REQ-063 and US-067 AC3, AC4 say), and an entry per n-connection with its ID, type and target (name, metatype and ID). Its properties are shown by "Show details" instead of inline.
  - **"Add":** it offers the connection metatypes whose source list allows the edge's connection metatype, searches the target among the allowed targets, and saves the new connection with the diagram as a connection without an edge whose source is the edge's connection (`sourceEdgeConnectionId`).
  - **"×":** it puts the n-connection into `removedConnections`, which needs `entity:delete`.
  - **Read-only:** without `entity:write` there is no "Add", without `entity:delete` no "×".

**Not in this change:**

- the portal (US-066 AC4, US-067 AC6);
- "Open in diagram" from the lineage;
- editing in the details modal;
- the CSV export (US-068 AC3, AC4).

## Capabilities

### New Capabilities

- `repository/entity-details`: the details of an entity, its connections and diagram usages, the details in the state of a solution, and "Show details".
- `lineage/lineage-view`: the lineage page and tab, and the entity search for its start.
- `diagram/n-connections`: the indicator, the panel, the target search and n-connections in the save.

### Modified Capabilities

- `diagram/diagram-connections`: `removedConnections` also takes n-connections.

## Impact

- **Contract:**
  - `getEntityDetails`, `listEntityConnections` (with an optional `solutionId`), `listEntityDiagramUsages`, `getSolutionEntityDetails` and `searchEntities`;
  - `DiagramEdge.nConnectionCount` and `DiagramEdge.nConnections`;
  - in `saveDiagramView`, `sourceEdgeConnectionId` on new connections without an edge, the matching `removedConnections` and the codes `CONNECTION_SOURCE_INVALID` and `EDGE_NOT_IN_LAYOUT`;
  - `searchDiagramReferenceTargets` with `part=n-connection` and `connectionMetatypeId`;
  - `getAllowedConnections` with an optional `targetMetatypeId`.
- **Database:** no migration; the indexes on the endpoints of connections, on the entity of shapes and on the connection of edges exist.
- **Backend:** the details reads with the value read shared with `getDiagramEntityDetails`, the solution-state read with the target state shared with `SolutionDiff`, the entity search, the edge counts, and the save rules.
- **Frontend:**
  - `EntityDetailsModal`, `EntityName` with its context menu, and its use in the lists of design D2;
  - the lineage page and graph;
  - the indicator and the panel.
- **Documentation:**
  - the manual pages "Data lineage", "Diagrams", "Catalogs" and "Solutions", and a new page "Entity details" (en/de);
  - SCREENS.md (SCR-012 renamed "Entity details", SCR-023 and SCR-021) with the stories of SCR-012 and SCR-023;
  - REQ-062, REQ-063, US-065, US-066, US-067, UC-08 and the sprint plan.
