# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (design D1–D6):
  - `getEntityDetails`, `listEntityConnections` and `listEntityDiagramUsages` under `/entities/{id}/…` (`entity:read`, `PageParam`, `PageSizeParam`, `CursorParam`), with the 404 rule for deleted entities;
  - `getSolutionEntityDetails` (`GET /solutions/{id}/entity-details`, `entity:read`, exactly one of `entityId` and `deltaId`) and the optional `solutionId` of `listEntityConnections` (design D5);
  - `searchEntities` (`GET /views/entities`, `entity:read`, `q` `maxLength: 255`, the page schema `DiagramEntityPage`);
  - `DiagramEdge.nConnectionCount` and `DiagramEdge.nConnections`;
  - `DiagramNewConnection.sourceEdgeConnectionId`, the extended `removedConnections`, and the codes `CONNECTION_SOURCE_INVALID` and `EDGE_NOT_IN_LAYOUT` in the description of `saveDiagramView`;
  - `part=n-connection` with `connectionMetatypeId` in `searchDiagramReferenceTargets`;
  - `targetMetatypeId` optional in `getAllowedConnections`;
  - `x-oea-authorization` on every new operation.

  Verification: Redocly lint, `check_openapi_authorization.py` and `test_check_openapi_authorization.py` (summary line with the new operations).

## 2. Backend

- [x] 2.1 Extract the value read of `DiagramViews.details` into `EntityValueRead` (values, redaction, missing mandatory, override audit with a channel parameter) and use it from `getDiagramEntityDetails` unchanged.

  Verification: the existing `getDiagramEntityDetails` tests pass unchanged, including the override audit with the channel `diagram`.
- [x] 2.2 `getEntityDetails` (D1).

  Verification:
  - the counts per metatype and direction, and the diagram count (an entity twice in one diagram counts one diagram; a deleted diagram and an edge with a deleted endpoint do not count);
  - a connection with its source and target;
  - a restricted value, and an override read audited once with the channel `entity-details`;
  - a deleted entity gives 404 without `entity:restore` and is returned marked with it;
  - 403 without `entity:read`, 404 for an unknown ID, 400 for the ID 0.
- [x] 2.3 `listEntityConnections` and `listEntityDiagramUsages`.

  Verification:
  - outgoing, incoming, and a connection of a connection (`otherIsConnection` true);
  - the order by name ignoring case, then ID;
  - page sizes 1 and 200 are accepted, 0 and 201 give 400 (parameterized);
  - the cursor over two pages, and a cursor of another query gives 400 naming `cursor`;
  - a missing `metatypeId` or `direction` gives 400, an element metatype 422 naming `metatypeId`;
  - a deleted connection or diagram is left out;
  - an entity shown twice in one diagram gives a count of 2;
  - the deleted-entity rule as in 2.2.
- [x] 2.4 `searchEntities` (D3) on `EntitySearchStore` with all element metatypes.

  Verification: connections are not found; `%` and `_` match literally; `q` of 255 accepted and 256 gives 400; page sizes 1 and 200 accepted, 0 and 201 give 400; a connection metatype gives 422 naming `metatypeId`; 403 without `entity:read`.
- [x] 2.5 `nConnectionCount` and `nConnections` in the view (D4), one grouped query per view read.

  Verification: the counts 0 and 3 split per metatype, a deleted n-connection does not count, an edge of a connection without n-connections has 0.
- [x] 2.6 The save with `sourceEdgeConnectionId` and the removal of n-connections (D4).

  Verification:
  - "Carries Data" from an edge's data flow is accepted without an edge, also when the viewpoint does not allow "Carries Data";
  - an edge of the stored layout that the request does not repeat is accepted as source;
  - a type not allowed gives 422 `SOURCE_NOT_ALLOWED`, a target not allowed `TARGET_NOT_ALLOWED`, an edge connection at a connection `CONNECTION_DEPTH_EXCEEDED`, each naming `newConnections[i]`;
  - a connection shown by no edge gives 422 `EDGE_NOT_IN_LAYOUT`, both or none of `sourceShapeId` and `sourceEdgeConnectionId` give `CONNECTION_SOURCE_INVALID`, `targetNewEntityKey` gives `ASSIGNMENT_TARGET_INVALID`;
  - the removal of an n-connection is accepted and audited as `entity.deleted`, one of a connection of no edge still gives `NOT_AN_ASSIGNMENT` or `SOURCE_NOT_ON_DIAGRAM`;
  - the removal needs `entity:delete`, and the 403 comes before a 422;
  - 409 `entity-version-conflict` for a stale version;
  - 500 new and 500 removed connections are accepted, 501 of each give 400;
  - the existing assignment and "Realized By" tests pass unchanged.
- [x] 2.7 `part=n-connection` in `searchDiagramReferenceTargets`, and `getAllowedConnections` without `targetMetatypeId`.

  Verification: the allowed targets with subtypes; an empty target list gives all active elements; an element metatype, a type with an empty source list or one naming no connection metatype gives 422 naming `connectionMetatypeId`; `connectionMetatypeId` with `part=role` gives 422; `q` of 255 accepted, 256 gives 400; `getAllowedConnections` without a target lists "Carries Data" for "Data Flow" and no type with an empty source list, and with a target answers as before.
- [x] 2.8 `getSolutionEntityDetails` and `listEntityConnections` with `solutionId` (D5), with the per-entity target state extracted from `SolutionDiff` and the baseline entry of `SolutionLandscape`.

  Verification:
  - an entity without a delta equals `getSolutionLandscapeEntity`, one with a `modified` delta equals the target of `getSolutionDiff`, a `new` delta by `deltaId` gives `proposed` with its values and zero counts;
  - the basis `predecessor` applies the names and values of the layers;
  - a `connection-scoped` value of a proposed entity is redacted without an override role; an override read of an existing entity is audited once with the channel `solution-entity-details`;
  - a connection gets its repository values, `retiring` when an endpoint retires;
  - neither or both of `entityId` and `deltaId` give 422 naming `entityId`; `entityId` 1 is accepted and 0 gives 400; an unknown solution or delta, a delta of a solution that is no layer, and a deleted entity give 404; 403 without `entity:read`;
  - the connections with `solutionId`: a retiring end marks the connection `retiring`, a renamed end has its new name and sorts by it, an unknown solution gives 404; page sizes 1 and 200 accepted, 0 and 201 give 400.
- [x] 2.9 Cucumber `entity-details.feature`, `entity-search.feature` and `n-connections.feature`, on instances of their own, for the scenarios of the delta specs that the API covers.

## 3. Frontend

- [x] 3.1 `EntityDetailsModal` (D2) with its navigation stack and tabs, `useEntityDetails` mounted once in `App.vue`, the shared `PropertyValueText` extracted from `EntityDetailsPanel`, and `EntityName` on `UContextMenu` with the `details` switch.

  Verification:
  - unit specs: Back, Escape with the focus returned, Shift+F10 and the context menu key, no "Lineage" tab for a connection, "Load more" in a connection group, a diagram link closing the modal;
  - stories `SCR-012-entity-details.stories.ts` (`EntityDetails`, `EntityDetailsConnection`, `EntityDetailsDeleted`), with a real-pointer right click.
- [x] 3.2 Use `EntityName` in the lists of design D2: `CatalogTable` (name cell and join results; off in `PortalCatalogPage`), `NavigationFolder`, `BrowserEntityRow` (also in its "…" menu), `EntityDetailsPanel` title, `ConflictsPanel`, `DeletedEntitiesPage`, `SolutionDeltas`, `SolutionBaseline` and `SolutionDiffPage` (in the solution context of 3.2a), `EntityHistoryPage` title, `TableWidget` (off in `PortalDashboardPage`), `AddExistingDialog` and `AssignmentDialog`.

  Verification: a play step per list story (catalog, navigation tree, solution browser, deleted entities, solution deltas, dashboard table widget, history) that opens "Show details"; unit specs that the portal pages render no menu.
- [x] 3.2a The solution context (D5): `useEntityDetails().open(…, { solutionId })`, the badge "Solution: <name>" and "State of the solution", the inner navigation in the same context, "Show repository state", the repository notices on "Diagrams", "Lineage" and "History", the tabs hidden for a proposed entity, and the use in `SolutionBaseline` (proposed entries by `deltaId`), `SolutionDeltas` (all delta types) and `SolutionDiffPage`.

  Verification: unit specs for the badge, the context kept on inner navigation, the switch to the repository, the notices and the hidden tabs; a story `EntityDetailsSolution` in `SCR-012-entity-details.stories.ts` and a play step in the SCR-061 story that opens the details of a `new` delta.
- [x] 3.3 The canvas menu (D2): opens for readers, "Properties" instead of "Details", "Show details" for shapes and edges, "Show lineage" for element shapes, Shift+F10 and the context menu key on a focused shape or edge.

  Verification: unit specs for a reader (only "Properties", "Show details", "Show lineage"), for an edge (no "Show lineage") and for the keyboard; the existing canvas specs pass with the renamed entry.
- [x] 3.4 The lineage page SCR-023 (D3): route `/lineage` with the query sync, the sidebar entry for `entity:read`, the start search on `searchEntities`, the controls, the layered layout, the start node, the marks, the 500-node cap with the table, "Show lineage from here", the answers 404 and `LINEAGE_MODEL_INCOMPLETE`, and the "Lineage" tab of the modal.

  Verification:
  - unit specs of the layout (left to right for downstream and upstream, deterministic rows, cycle edges by strongly connected components left out of the layering), the label "+N" and "+N or more", the depth input (1 and 100 accepted, 0 and 101 refused), the filter (50 accepted, 51 refused), the search input (255 characters accepted, a 256th not taken) and the cap (500 nodes without a table, 501 with one row in the table);
  - stories `SCR-023-data-lineage.stories.ts` (`Lineage`, `LineageCycle`, `LineageTruncated`, `LineageEmpty`, `LineageModelIncomplete`), with keyboard focus over the nodes.
- [x] 3.5 The indicator and `NConnectionPanel` (D4): chips with the keep-one and toggle rules, entries with "Load more", "Add" with the types of `getAllowedConnections` and the search `part=n-connection`, "×", the unsaved marks, "Add" disabled on an unsaved connection, and the read-only modes.

  Verification:
  - unit specs: the chip rules (keep one, toggle, last off activates all), the empty filter, the save payload with `sourceEdgeConnectionId` and `removedConnections`, no bend point from a double click on the indicator, Enter and Space on it, no "Add" without `entity:write` and no "×" without `entity:delete`;
  - a story `NConnections` in `SCR-021-diagram-editor.stories.ts` with a real-pointer double click.

## 4. Documentation

- [x] 4.1 The manual pages in en (`manual/usage/`) and de (`manual/de/usage/`):
  - "Data lineage" (the page);
  - "Diagrams" (the indicator, the panel and the renamed "Properties");
  - "Catalogs" (Show details);
  - "Solutions" (the details in the state of a solution);
  - a new page "Entity details", added to the sidebar of both locales.
- [x] 4.2 The documents to update:
  - SCREENS.md: SCR-012 renamed "Entity details" (modal), SCR-023 and SCR-021 with their texts and status `implemented`; delete the legacy `data-lineage-*.svg` (the `main-window-*.svg` stay for the other entry);
  - REQ-062, REQ-063 (the properties shown by "Show details"), US-065, US-066 (AC4 open), US-067 (AC6 open) and UC-08;
  - the sprint plan.

  Then run `generate_traceability.py`.

## 5. Checks

- [x] 5.1 All local checks:
  - the backend verify;
  - in the frontend: unit tests, `vue-tsc --build` and story tests;
  - `openspec validate us-066-lineage-view --strict` and `openspec validate --specs --strict`;
  - the links, screens, manual and traceability scripts, and `sync_agent_config.py --check`;
  - markdownlint (current markdownlint-cli2 with `--config .markdownlint.json`) on every changed Markdown file;
  - Redocly and both OpenAPI authorization checks.
