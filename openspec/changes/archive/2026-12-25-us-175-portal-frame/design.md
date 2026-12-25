# Design

## Context

- `useFrame` shows the frame with `entity:read` only and hides the properties panel and the log while only portal pages are in view. `MainWindow.vue`, `SidePanel.vue`, `panelLayout.ts` and `selection.ts` know no permission of their own; `portalTarget` leads a reader without `entity:read` from the pages of the work area to the portal, but only for navigations of the application router.
- The tabs (`tabController`, stored per person in `sessionStorage`) use the start page `/` and restore stored addresses without the guards: closing the last tab and a restored address of the work area would show a page of the client that reads with `entity:read`.
- The explorer reads `GET /tree` and the browser operations, the properties panel `getEntityDetails`, all with `entity:read`. The tree returns folders whatever they contain, solutions, diagrams, deleted entities, `sortOrder` and `version`.
- The portal has `GET /portal/catalogs` (shared catalogs), `GET /portal/dashboards` (shared and own personal ones), `GET /portal/entities/{id}` (values under the reader's visibility, redacted ones marked; an override read is audited with the channel `portal-entity-details`). A shared catalog lists the active entities of exactly its primary metatype. A personal catalog never shows in the portal, not even the own one.
- In the portal `EntityName` is a link to the portal view (`PORTAL_ENTITY_LINK`): the names in catalog rows (`CatalogTable`), table widgets (`TableWidget`), the connections and source and target of SCR-051, its `ContinuumNotices`, and the node names and edge labels of the lineage. The mentions of the documentation (`EntityMention`) are links of their own. In the portal a lineage node box is no control; its name has `focusable: false` and is a link only because of the portal key.
- The client's explorer does not follow changes of others; the hints of the event stream carry identifiers and, for entities, the metatype.
- The portal view reads any active entity by its ID with `portal:read`; the explorer is a matter of what is listed, not of what can be read.

## Owner decisions (2026-12-25)

- A double click opens the portal view with the overview, not the history.
- The explorer shows lists and folders; a folder without visible content is missing with its name.
- The explorer lists only entities of shared catalogs. An entity placed in the tree shows only when a shared catalog lists it.

## Decisions

### D1: The tree of the portal

`GET /portal/tree` (`getPortalTree`, `portal:read`) answers `root`, a folder with `id`, `name`, `items` and `folders`, or `null` when nothing is visible. An item has `id`, `type` (`catalog` or `entity`), `catalogId` or `entityId`, and `name` (its display label, else the current name of its target).

- Visible: an entry of a shared catalog, and an entry of an active entity whose metatype is the primary metatype of at least one shared catalog. Not visible: personal catalogs, also the own ones, solutions, diagrams, deleted entities, other entities.
- A folder is in the answer only when it or a folder below it holds a visible entry, the root included.
- The order of the array is the manual order. The answer holds no `sortOrder`, no `version` and no count, because a gap or a number would tell that something is missing.
- The rule is applied in SQL and Java of the server before the answer is built (`app/portal/PortalTree`, a query of its own in `core/navigation`); `NavigationTree` and its operation stay unchanged. Reading is not audited, like the tree of the client.
- A type of entry added later is invisible until the portal names it (allow list, not deny list); US-176 adds the dashboards.
- The size is bounded by the limits of the tree (200 entries per folder, 10 levels). The root keeps its name "Repository".

*Alternative:* `GET /tree` for `portal:read` with a filter. Rejected: one operation with two answers by permission makes a leak more likely, and its schema carries `sortOrder` and `version`.

### D2: The entities of a shared catalog

`GET /portal/catalogs/{id}/entities` (`listPortalCatalogEntities`, `portal:read`) answers a page (`PageParam` from 0, `PageSizeParam` 1 to 200, default 50, outside 400) of `id` and `name` with `PageMeta`, ordered by name ignoring case, then ID: the distinct active entities (or connections) of exactly the primary metatype, the entities the rows of `queryPortalCatalog` without filter show in their name column. A personal or unknown catalog answers 404, an ID that is no UUID 400; 401, 403 and 429 as the other portal operations. It returns no value of a property, so it is not audited.

*Alternative:* `queryPortalCatalog` for the explorer. Rejected: it reads and possibly audits all configured columns each time a catalog is expanded.

### D3: Who gets the frame

`framed` is true with `entity:read` or `portal:read`, under the other conditions of today. A *portal session* holds `portal:read` and not `entity:read`; only it gets the explorer and the panel of the portal. The predicate `isPortalSession(me)` lives in `shared/state/session.ts`, because `app/`, `features/portal` and `shared/` (`EntityName`, `historyTarget`) need it and no feature imports `app/`. The properties panel shows on every page with the frame, portal pages included, so it no longer comes and goes with the page in view.

A person with `entity:read` keeps the client's explorer, panel and log on portal pages: the frame belongs to the person, not to the page, and a panel that followed the page would change its content and its editing between two sides shown together. REQ-219 is read as the frame of a portal session; for a person who may edit in the client, the panel stays the client's panel. The log needs `entity:read` and then shows on every page with the frame.

The tabs, the panel widths and the narrow window work unchanged, with two corrections for a portal session in `tabController`: its start page, used when the last tab closes and by `isLastStart`, is `/portal`; a stored or restored address that `portalTarget` redirects is replaced by its target, and its stored title is dropped. The start page of a portal session stays `/portal`.

### D4: The explorer of the portal

`SidebarPanels` picks by the session: `features/portal/components/PortalBrowser.vue` and `PortalTree.vue` instead of the components of the client, with the same two tabs and `sidebarTab`. The browser has the categories "Catalogs" and "Dashboards" with their number, an empty one greyed out; a catalog expands to its entities in pages of 50 with "Load more". An own personal dashboard is marked "Personal". The tree has no actions.

One click on a catalog or dashboard selects and opens it (`/portal/catalogs/{id}`, `/portal/dashboards/{id}`), one click on an entity selects it, a double click or Enter opens it (D5). The keyboard use, the roles and the mark of the selection are those of the client's explorer. The expansion of a catalog has a button of its own beside the name.

The explorer reads again when it is expanded, when the session's access changes (`access_changed`) and on hints with `all`, for catalogs, for dashboards, and for entities whose metatype is the primary metatype of a listed catalog, with the cycle of `useLiveView`; it keeps what is expanded and the focus. An expanded catalog reads the pages it shows again. A change of the tree itself shows on the next read, as the event stream has no hint for it. A collapsed explorer reads nothing. This goes beyond the client's explorer, which does not follow changes, because a catalog that stops being shared would otherwise stay listed.

`app/SidebarPanels.vue` and `app/PropertiesPanel.vue` pick the components of `features/portal` by `isPortalSession`; `features/portal` may import `shared/` and other features (e.g. the keyboard handling of `features/navigation`), never `app/` (`featureBoundaries.spec.ts`).

### D5: Select and open in the portal

`EntityName` gets a mode "portal" from `PORTAL_ENTITY_LINK`: a control like in the client, without context menu. A click or Space selects, a double click or Enter opens `/portal/entities/{id}` (tab "Overview") in a tab, as the client opens the history. This holds for every name that is a portal link today (Context) on every portal page, also for a person with `entity:read`; the panel then shows what that person's panel shows. In the lineage of the portal the node box stays no control and its name becomes the control (`focusable` in the portal), so that no control is nested in another; the edge labels follow the same rule. A name with `focusable: false` elsewhere keeps its behavior. Mentions in documentation stay links, because they stand in running text.

The address opened carries no `from`: the page that was left stays in its own tab. For a portal session `historyTarget` answers the same portal view (overview), so that every other path to a history leads there as well; the guard of `/entities/{id}/history` (tab "History" for a deep link) stays unchanged as a safety net. In the panel a double click on a name opens it and a click selects nothing, as in the client.

Tests that change: `EntityName.spec.ts`, `noSelection.spec.ts` (the portal case), `CatalogTable.spec.ts`, `PortalCatalogPage.spec.ts`, `PortalDashboardPage.spec.ts`, `PortalEntityPage*.spec.ts`, `LineageView.portal.spec.ts`, `MainWindow.spec.ts`, `portalRedirect.spec.ts`, and the stories of SCR-050, SCR-051 and SCR-053.

### D6: The properties panel of the portal

`features/portal/components/PortalProperties.vue` shows an entity by `getPortalEntityDetail` (name, metatype, version, description, values, "Restricted" for a redacted value; an override read is audited as for the portal view), a catalog by its entry of `listPortalCatalogs` (name, primary metatype), a dashboard by its entry of `listPortalDashboards` (name, description, "Personal"), and a button "Open". A selection of another kind (diagram, canvas, a delta of a solution), left from before the access changed, shows "not available" and reads nothing. It holds no input, no action that changes data, no "Show details". It follows changes of others with `useLiveView`, answers 404 with "not available", and reads nothing while collapsed. An answer that arrives after another selection is dropped.

*Alternative:* `EntityProperties.vue` with the portal as a second source. Rejected: it reads metatypes and solutions with `entity:read` and carries the whole editing state.

### D7: Nothing hidden

The frame of a portal session calls only operations a portal reader may call: `getCurrentPrincipal`, `getI18nBundle`, `getEventStream`, `listOwnNotifications`, `markOwnNotificationsRead`, the operations under `/portal`, the presence of entities, catalogs and dashboards, `getRenderingCapabilities` and `renderPlantuml`. A test runs the frame with a server double that fails on every other operation, and the authorization test of each new operation uses a person holding only `portal:read`. Names come from the answers of the server only, never from storage of another person: tabs are stored per person, and logout clears the selection.

## Assumptions

- The entry "Portal" stays in the menu of both kinds of session.
- The names of folders with visible content may show in the portal: the owner chose folders, and architects name them.

## Risks

- A folder name chosen for architects ("Replacement of vendor X") becomes visible to all readers once a shared catalog lies in it; the same holds for the display label of a visible entry. The manual says so where folders are explained.
- One click no longer opens an entity in the portal; the manual, a hint in the panel ("Double click opens") and the button "Open" show the way.
- A catalog of a metatype with 10,000 entities: `OFFSET` paging by name, as the client's explorer does.

## Deviations found during implementation

- `isPortalSession` lives in `shared/state/portalSession.ts` and `session.ts` re-exports it, so the selection can ask it without an import cycle (D3 named `session.ts`). `selection.ts` and `session.ts` still import each other at call time only.
- `EntityName` in the portal keeps the test ID `entity-name`; the former `entity-name-link` is gone, as the name is a control and no link any more (D5).
- The state of the explorer of the portal (lists, entities per catalog, tree, expanded entries) is the module `features/portal/state/portalExplorer.ts` and is reset when another person logs in; the categories are collapsed at first, the root folder of the tree is open at first.
- `tabController` converts the open tabs of the work area when the session becomes a portal session (`redirectTabs`), besides the rewrite of stored addresses on restore (D3).
- Stories: the first story of SCR-050, SCR-051 and SCR-053 now shows the frame (`withPortalFrame` in `test/portalFrame.ts` answers the explorer and the properties panel); the stories of the documentation, history and lineage tabs of SCR-051 keep the plain header.
- Cucumber scenarios were not written for the new scenarios; the tests are MockMvc integration tests (`PortalTreeTests`, with raw answers for a person holding only `portal:read`), as `tasks.md` lists them.
- An entity created while a catalog is expanded moves others to the next page: "Load more" adds none twice, and one that a change overtakes is dropped and offered again (D4). The tree reads the catalogs along with itself, as they decide which hints concern it.
- `scripts/csp-smoke.mjs` clears the stored tabs before it checks the pages of a person with `entity:read`: the portal pages now stay open in tabs, and their diagrams stay in the document.
