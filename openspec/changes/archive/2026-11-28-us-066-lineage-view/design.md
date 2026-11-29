# Design

## Context

Change 1 of S18 brought `queryLineage`, the lineage model and the depth rule of n-connections. Entities are read today through catalogs, the diagram details panel (`getDiagramEntityDetails`) and the history; there is no read of one entity outside a diagram, and no general entity search: `searchDiagramEntities` and `searchDiagramReferenceTargets` need a diagram, `queryCatalog` a catalog. The diagram save creates connections without an edge (change 19) and removes connections (`removedConnections`), both limited to assignment connections and "Realized By" (change 20). Edges carry their connection, source and target shapes.

The database already has the indexes the new reads need (V19 `entity_connections_source` and `entity_connections_target`, `diagram_shapes_entity`, `diagram_edges_connection`).

## Goals / Non-Goals

**Goals:**

- the entity details with its reads, the modal and "Show details" on the entity names of the work area;
- the lineage page, its start search and the "Lineage" tab;
- the n-connection indicator, the panel and n-connections in the save;
- the details in the state of a solution (D5).

**Non-Goals:**

- the portal (SCR-054): no "Show details", indicator or panel in the portal pages;
- editing in the modal;
- "Open in diagram" from a lineage;
- the CSV export;
- a lineage in the state of a solution (owner decision 2026-11-28, D5);
- the properties of an n-connection expanded inline in the panel (REQ-063 "properties collapsed/expanded"): "Show details" on the entry shows them in the modal.

## Decisions

### D1 – Reads of an entity

**`getEntityDetails`** (`GET /entities/{id}/details`) needs `entity:read`; service accounts may use it, as the catalog reads.

- **Head:** ID, name, description, metatype (ID, name, abbreviation), version, `missingMandatory`, `deleted` and `deletedAt`; for a connection its source and target with ID, name and metatype.
- **Values:** the value read of `getDiagramEntityDetails` is extracted into one application service (`EntityValueRead`) used by both endpoints: values through `PropertyAccess.Snapshot` (`readableFor`, redacted with `restricted: true`), and one `property-override-access` event per read when a value is read through an override role. The channel is `diagram` for the diagram details as before and `entity-details`, with the target type `entity` and the entity ID, for the new read.
- **Counts:**
  - `connectionCounts`: one grouped query over the active connections with the entity as source (`outgoing`) or target (`incoming`), per connection metatype and direction, with the metatype name;
  - `diagramCount`: the number of diagrams that are not deleted and show the entity by a shape, or a connection by an edge, whose endpoints are not deleted (the hidden shapes and edges of the view do not count).
- **A deleted entity** gives 404, except for holders of `entity:restore`, who get it with `deleted` true. The two lists below follow the same rule.
- **404** for an unknown ID; the path ID is an integer ≥ 1 (400 otherwise).

**`listEntityConnections`** (`GET /entities/{id}/connections?metatypeId&direction&page&pageSize&cursor`, `entity:read`).

- `metatypeId` and `direction` (`outgoing` or `incoming`) are required (400 when missing or not in the enum); an unknown metatype or one that is no connection metatype gives 422 naming `metatypeId`.
- Items: the connection's ID, name, metatype and version, and the other end's ID, name, metatype and whether it is a connection; active connections only, ordered by the other end's name ignoring case, then the connection ID.
- Paging as in `listDiagrams`: `page`, `pageSize` 1–200 (default 50) and `CursorParam`; a cursor of another query is 400 naming `cursor`.

**`listEntityDiagramUsages`** (`GET /entities/{id}/diagram-usages?page&pageSize&cursor`, `entity:read`). The diagrams counted by `diagramCount`, each with ID, name, viewpoint name, notation, the number of shapes (or edges, for a connection) and `updatedAt`, ordered by name ignoring case, then ID; paging as above.

**No migration.** The indexes listed in the context serve the grouped counts, the lists and the edge counts; the implementation confirms the plans with `EXPLAIN` in a test database and adds V55 only if a plan scans `entity_connections` or `diagram_shapes` sequentially at 10 000 connections.

### D2 – Modal and "Show details"

**`EntityDetailsModal`** is a large `UModal` (`fullscreen` below 1024 px) with a navigation stack: a name inside opens that entity in the modal, "Back" returns, Escape closes. The modal has a title (the entity name, `aria-labelledby`), traps the focus and returns it to the name that opened it. Its `UTabs`:

- **"Overview":** name, metatype, version, description and the values read-only. `PropertyInput` has no read mode: the text display of `EntityDetailsPanel` (`display()`, "Restricted", "No value") is extracted into a shared `PropertyValueText` and used by both. "Incomplete:" names the missing mandatory properties; a deleted entity shows "Deleted" with the time.
- **"Connections":** one group per connection metatype and direction from `connectionCounts` ("Data Flow – outgoing (3)"), each loaded on expand through `listEntityConnections` with "Load more".
- **"Diagrams":** the usages with "Load more"; a click closes the modal and opens the diagram (the leave guard of a canvas with unsaved changes applies).
- **"Lineage":** the graph of D3 with direction `both` and the default depth, and "Open on lineage page". The tab is not shown for a connection, which `queryLineage` refuses as start.
- **"History":** a link to SCR-026.

**`EntityName`** renders a name as a focusable element inside a `UContextMenu` (Nuxt UI 4, Reka UI) with "Show details" and the entries the caller adds ("Show lineage" for an element). It opens on a right click and on the keyboard: Shift+F10 and the context menu key fire `contextmenu` on the focused element; the menu has `role="menu"`, arrow keys and Escape from Reka. A global `useEntityDetails()` opens the one modal instance mounted in `App.vue`. A prop `details: false` (or an injected flag) turns the menu off, so that the components shared with the portal (`CatalogTable`, the dashboard widgets) show plain names there.

**Where `EntityName` is used** (the lists that show an entity name with its ID today):

| Place | Component |
|---|---|
| Catalog rows (name cell) and join results (the target's name) | `CatalogTable.vue` in `CatalogPage` |
| Navigation tree entity items | `NavigationFolder.vue` |
| Solution browser and landscape entries | `browser/BrowserEntityRow.vue` (also in its existing "…" menu) |
| Canvas shapes and edges | the existing canvas menu of `DiagramCanvas.vue` (no `UContextMenu` inside Vue Flow) |
| Details panel title, conflicts list | `EntityDetailsPanel.vue`, `ConflictsPanel.vue` |
| Deleted entities | `DeletedEntitiesPage.vue` (the page needs `entity:restore`) |
| Solution changes, baseline and diff (in the state of the solution, D5) | `solutions/SolutionDeltas.vue`, `solutions/SolutionBaseline.vue`, `SolutionDiffPage.vue` |
| Change history title | `EntityHistoryPage.vue` |
| Dashboard table widgets | `dashboard/TableWidget.vue` in `DashboardPage` |
| Entity searches | `AddExistingDialog.vue`, `AssignmentDialog.vue`, the lineage start search, the "Add" search of the panel |
| New lists of this change | the modal, the lineage nodes and table, the connection panel entries |

Inside a solution the proposed entities open by their delta (D5). Portal pages are not touched.

**The canvas menu** (`DiagramCanvas.vue`) opens today only for `editable` or `canDelete`. It opens for every reader now; the entry "Details", which opens the side panel, is renamed "Properties" so that it is not confused with "Show details". The menu gets "Show details" for shapes and edges and "Show lineage" for shapes of element entities. On a focused shape or edge, Shift+F10 and the context menu key open it at the element's position.

### D3 – Lineage page and graph

**The route** is `/lineage`; the query parameters `start`, `direction`, `depth`, `metatypes` and `dataObject` are kept in sync with the controls (`router.replace`). The sidebar entry "Data lineage" is shown for `entity:read`.

**The start search** is a new `searchEntities` (`GET /views/entities?q&metatypeId&page&pageSize`, `entity:read`), because no existing search works without a diagram or a catalog: the active element entities (no connections, which `queryLineage` refuses), by name ignoring case with `%` and `_` literal, ordered by name, then ID, with the page schema of `searchDiagramEntities` (`DiagramEntityPage`) and `EntitySearchStore`. `q` is at most 255 characters and `pageSize` 1–200 (400 otherwise), `page` ≥ 0; an unknown metatype or a connection metatype as `metatypeId` gives 422 naming `metatypeId`. The "Data object" control of a system start uses it with the data-object metatype of the lineage model.

**Controls and limits:** the direction (`upstream`, `downstream`, `both`, `impact`); the depth 1–100 (default 50), refused in the form at 0 and 101; the metatype filter of at most 50 types, refused at 51; the search input at most 255 characters.

**The graph** is a read-only Vue Flow canvas (ADR-007) with a deterministic layered layout in TypeScript and no new library:

- the start is drawn as a node marked "Start" whenever an edge names it (a system start, or a data object start with data associations);
- columns by a longest-path layering along the edge direction, so that flows run left to right for every direction; the edges inside a cycle are left out of the layering;
- rows ordered by name ignoring case, then ID;
- systems as boxes, tasks (nodes with the role reader or writer) as rounded boxes;
- edges straight; a data flow is labelled by its carried data objects (the first two names and "+N", "+N or more" when `carriedByTruncated`); data associations are dashed, an output association with the transformation type or "Restricted".

**Marks:** origin, sink and impact as text badges; the cycle edges are the edges inside a strongly connected component of more than one node, computed in the client (the result has only `cycleDetected`), drawn dashed in the error colour with the label "Cycle", and a notice "Cycle detected".

**Large results.** At most 500 nodes are drawn; with 501 or more nodes, the first 500 in the order of the result are drawn, the edges among them too, and the others are listed in a table below the graph with the same context menu. `truncated` gives a notice. Keyboard focus moves over the nodes in reading order (column, then row); Enter selects, Shift+F10 opens the context menu.

**Answers:** an empty result says "No lineage for this entity"; 422 `LINEAGE_MODEL_INCOMPLETE` says "The lineage model is incomplete", with a link to the section "Lineage model" of SCR-030 for holders of `metamodel:write`; 404 says that the start no longer exists.

### D4 – n-connections in the view and the save

**The counts.** Each `DiagramEdge` gets `nConnectionCount` and `nConnections` (per connection metatype: ID, name and count), computed in the view read with one grouped query over the active connections whose source is an edge's connection. The panel takes its chips from `nConnections`, so that it needs no `getEntityDetails` (and no override audit) to open.

**The indicator** is its own focusable button on the edge (`aria-label` "N further connections"), offset from the edge label, at a constant screen size. A double click on it, or Enter or Space when it is focused, opens the panel; its `dblclick` stops propagation, so that it adds no bend point (a double click on the line still does).

**The panel** (`NConnectionPanel.vue`, a side panel of the canvas):

- the header "Source → Target (type)";
- chips from `nConnections`, all active at first: a click on a chip while all are active keeps only that one active (US-067 AC3); otherwise a click toggles the chip (AC4); turning off the last active chip makes all active again (REQ-063);
- the entries of the active chips through `listEntityConnections` (`outgoing`, per metatype) with "Load more": "Carries Data #103 → Customer Master (Data Object, ID 42)", each name with `EntityName`; "No connections of this type" when the active chips have no entry;
- "Add" for `entity:write`: the types come from `getAllowedConnections` with `sourceMetatypeId` the edge's connection metatype and, new, without `targetMetatypeId`: then it lists the connection metatypes whose non-empty source list allows that metatype (subtypes count). The target is searched with `part=n-connection`. The new entry is shown as unsaved and counted in "Unsaved changes";
- "×" for `entity:delete`: the entry goes into `removedConnections` with its version, shown struck through until saved;
- "Add" is disabled on the edge of a connection that is not saved yet (it has no ID).

**`searchDiagramReferenceTargets`** gets `part=n-connection` with `connectionMetatypeId`, which is required with this part and refused with every other (422 naming `connectionMetatypeId`). It searches the active entities of the allowed target metatypes and their subtypes, or every active element entity when the target list is empty. An unknown metatype, one that is no connection metatype, or one whose source list is empty or names no connection metatype gives 422 naming `connectionMetatypeId`. The viewpoint of the diagram is not checked.

**`saveDiagramView`.** A new connection without an edge (`DiagramNewConnection`) may name `sourceEdgeConnectionId` instead of `sourceShapeId`; `hasEndpoints()` counts it. Checks, collected with the other structural 422 of the request:

1. exactly one of `sourceShapeId` and `sourceEdgeConnectionId`, else 422 `CONNECTION_SOURCE_INVALID` naming `newConnections[i]`;
2. `sourceEdgeConnectionId` is the connection of an edge of the request (with a `connectionId`) or of a shown edge of the stored layout, else 422 `EDGE_NOT_IN_LAYOUT` naming `newConnections[i].sourceEdgeConnectionId`;
3. the target is an existing entity (`targetEntityId`); `targetNewEntityKey` is 422 `ASSIGNMENT_TARGET_INVALID`, as for "Realized By";
4. the metatype is not limited to assignments and "Realized By" (no `METATYPE_NOT_ALLOWED`), and the viewpoint does not have to allow it or the target;
5. the entity write checks the endpoints and the depth rule, mapped to `newConnections[i]` as today: `SOURCE_NOT_ALLOWED`, `TARGET_NOT_ALLOWED`, `CONNECTION_DEPTH_EXCEEDED`; a scoping connection type needs `visibility-scope:assign` (403) as for every new connection.

`removedConnections` additionally accepts a connection of any metatype whose source is the connection of an edge of the request or of a shown edge of the stored layout. The existing checks stay in their order: `DUPLICATE_ENTITY`, `CONNECTION_NOT_FOUND`, then `NOT_AN_ASSIGNMENT` and `SOURCE_NOT_ON_DIAGRAM` only for a connection that is no such n-connection, then `REMOVED_CONNECTION_SHOWN`. `entity:delete` is checked first (403 before 412, 428 and every 422), the version with 409 `entity-version-conflict`. The limits stay: at most 500 `newConnections` and 500 `removedConnections` (400 above).

### D5 – Details in the state of a solution

Owner decision 2026-11-28: "Show details" opened inside a solution (its baseline SCR-061, its changes, its diff SCR-062) shows the entity in the state of the solution.

**What exists.** Solutions change elements only: a delta is `new`, `modified` or `retiring`, and a connection metatype is refused (solution-deltas). `getSolutionLandscapeEntity` reads one entry of the baseline: the catalog, or for the basis `predecessor` the plateau content with the overlays of the layers (`PlateauContentStore.entity` and `overlay`), but without the solution's own delta. `SolutionDiff` computes the target state of an entity with a delta. The solution reads need `entity:read` and write no override audit.

**`getSolutionEntityDetails`** (`GET /solutions/{id}/entity-details?entityId|deltaId`, `entity:read`, as the other solution reads):

- exactly one of `entityId` (an entity of the content) and `deltaId` (a proposed entity: a delta `new` of this solution or of a layer), else 422 naming `entityId`;
- the state is the baseline entry (as `getSolutionLandscapeEntity`) with the solution's own delta applied: the target state of `SolutionDiff` for a `modified` delta, the delta's values for a `new` one. The per-entity part of `SolutionDiff` is extracted for this, so that both give the same values;
- the head carries `lifecycle` (`active`, `modified`, `retiring`, `proposed`), `changedBy` (the solution of a layer that last changed it) and the solution's ID and name;
- values are redacted as in the deltas and the diff (a `connection-scoped` value of a proposed entity only through an override role). An existing entity's value read through an override role writes one `property-override-access` event with the channel `solution-entity-details`, as the new repository details do;
- `connectionCounts` and `diagramCount` as in D1, for a proposed entity 0;
- a connection (reached from the "Connections" tab) gets its repository values, because solutions do not change connections, with `lifecycle` `retiring` when an endpoint retires in the content;
- 404 for an unknown solution, an unknown delta, a delta of a solution that is no layer, and an entity that is not in the content (unknown, deleted, or retired by a completed solution).

**Connections in a solution.** `listEntityConnections` gets an optional `solutionId` (unknown: 404). With it, the other end carries its name and `lifecycle` in the content of the solution (a renamed end has its new name), and a connection with an end that retires in the content is marked `retiring`, because the go-live deletes it with its endpoint. The connections themselves are the repository's, since a solution creates none; the order is by the other end's name in the solution.

**Diagrams and lineage (decision).** Diagrams are not part of a solution, so the "Diagrams" tab lists the repository diagrams with the notice "Diagrams show the repository". The "Lineage" tab and "History" show the repository too, with the notice "Lineage of the repository; the changes of this solution are not applied". All three tabs are hidden for a proposed entity.

**Owner decision (2026-11-28).** A lineage in the state of the solution is not built in this change. Solutions change no data flows and no carries-data connections, so it would differ from the repository lineage only by entities retiring in the solution and its layers and by renamed names. Building it would mean running `queryLineage` over the plateau content with the overlays of every layer, a second traversal for a small difference.

**The modal in a solution** has the badge "Solution: <name>" next to the title and the subtitle "State of the solution". A name inside opens its details in the same solution context. "Show repository state" switches to D1 for an entity that exists. `useEntityDetails().open(entity, { solutionId })` carries the context. It is used from `SolutionBaseline` (also the proposed entries of the layers, by `deltaId`), `SolutionDeltas` (now also the `new` deltas, by `deltaId`) and the entries of `SolutionDiffPage`.

### D6 – Security

| Operation | Permission | Audit | Limits |
|---|---|---|---|
| `getSolutionEntityDetails`, `listEntityConnections` with `solutionId` | `entity:read`, as the other solution reads | `property-override-access` (channel `solution-entity-details`) for override reads of existing entities | exactly one of `entityId` ≥ 1 and `deltaId` |
| `getEntityDetails` | `entity:read`; deleted only with `entity:restore` | `property-override-access` (channel `entity-details`) for override reads only | path ID ≥ 1 |
| `listEntityConnections`, `listEntityDiagramUsages` | `entity:read`; deleted only with `entity:restore` | none | `pageSize` 1–200, cursor ≤ 2000 characters |
| `searchEntities`, `part=n-connection` | `entity:read` | none | `q` ≤ 255, `pageSize` 1–200 |
| lineage page | `entity:read` | as `queryLineage` (channel `lineage`) | depth 1–100, ≤ 50 metatypes |
| add n-connection | `entity:write` (+ `visibility-scope:assign` for a scoping type) | `entity.created` | ≤ 500 per save |
| remove n-connection | `entity:delete` | `entity.deleted` | ≤ 500 per save |

All new reads count against the per-principal rate limit (600 per minute) and are added to the authorization rules of the contract (`x-oea-authorization`), so that `check_openapi_authorization.py` covers them. The names and values returned follow property visibility; the entity name, metatype and endpoints are not restricted, as in the catalog.

## Risks / Trade-offs

- **"Everywhere"** touches many components. The shared `EntityName` keeps the change mechanical, and a play step in each list story asserts the menu.
- **A custom layered layout** is simpler than a layout library, but does not minimize crossings. It can be replaced later.
- **The grouped edge counts** add one query to every view read; it uses the source index and runs once per view.

## Migration Plan

No migration (see D1).

## Open Questions

- none
