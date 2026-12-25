# Tasks

## 1. Contract and backend

- [x] 1.1 `getPortalTree` and `listPortalCatalogEntities` in `api/openapi.yaml` (D1, D2) with `PageParam`, `PageSizeParam`, 401, 403, 404 and 429 as the other portal operations; Redocly lint, conventions, authorization check and its test, generated types
- [x] 1.2 Tree of the portal (D1). Tests with a person holding only `portal:read`: shared catalog, entity of a shared catalog and of none, own and foreign personal catalog, solution, diagram, deleted entity, folder with hidden entries only, nested folder kept by a visible entry below it, nothing visible gives `null`, manual order, display label; the raw answer contains no hidden name, no `sortOrder` and no `version`; a catalog that becomes personal or is deleted takes its folder and its entities along; a person holding `portal:read` and `entity:read` gets the same answer; 403 without `portal:read`, 401. In `app/portal` with a query of its own in `core/navigation`; ArchUnit rules stay green
- [x] 1.3 Entities of a shared catalog (D2). Tests: same IDs as `queryPortalCatalog`, each once with a join, order by name ignoring case then ID, total, no subtype, no deleted entity, connection catalog, personal (own and foreign) and unknown catalog 404, an ID that is no UUID 400, page beyond the end empty, no audit event, 403, 401. Boundaries: `pageSize` 0/1 and 200/201, without `pageSize` 50, `page` -1/0

## 2. Frame

- [x] 2.1 `isPortalSession` in `shared/state/session.ts`, `useFrame` for a portal session, the panel on portal pages, the log with `entity:read` (D3); `tabController`: start page `/portal` for a portal session, a stored address that `portalTarget` redirects replaced by its target without its stored title (D3). Tests: only `portal:read`, only `entity:read`, both, neither; required action; tabs restored for a portal session, a stored address of the work area; last tab closed and `isLastStart`; access lost while a client tab is open; `MainWindow.spec.ts` and `portalRedirect.spec.ts` adapted
- [x] 2.2 `EntityName` in the portal, `historyTarget` of a portal session, lineage node names and edge labels, catalog rows, table widgets, `ContinuumNotices` (D5). Tests: click, double click, Enter, Space, right click and Shift+F10 open no menu, the opened tab has the tab "Overview" and the left page stays in its tab, both kinds of session, lineage node box no control, mention stays a link; the tests listed in D5 adapted

## 3. Explorer and panel of the portal

- [x] 3.1 `PortalBrowser.vue` and `PortalTree.vue`, picked in `SidebarPanels.vue` (D4). Tests: counts, empty category, expanding, 50 and 51 entities ("Load more"), personal dashboard, empty tree, failure and retry, keyboard, a catalog click selects and opens, an entity click selects, live update keeps expansion and focus, an entity hint of another metatype reads nothing, collapsed reads nothing, names as text
- [x] 3.2 `PortalProperties.vue`, picked in `PropertiesPanel.vue` (D6). Tests: entity, catalog, dashboard, restricted value, 404, late answer, live update, no input and no action, a diagram or delta selection reads nothing, collapsed reads nothing
- [x] 3.3 The whole frame of a portal session calls only the operations listed in D7, with a server double that fails on every other one; `featureBoundaries.spec.ts` stays green
- [x] 3.4 Browser test (Chromium and Firefox): select in the explorer, open by double click in a tab, side by side; the build under its content security policy (`test:csp`)

## 4. Stories and documentation

- [x] 4.1 Stories for SCR-050, SCR-051 and SCR-053 with the frame, light and dark; no story becomes the first of its file unless it is the image of the screen
- [x] 4.2 SCREENS.md (SCR-010, SCR-050, SCR-051, SCR-053, SCR-055), manual EN and DE (`portal`, `interface`, `navigation` with the note on folder names and display labels), US-175 and `covers.stories`, REQ-219 (the read-only frame is the frame of a portal session; a person with `entity:read` keeps the client's frame), REQ-220 (entities of shared catalogs only), traceability

## 5. Checks

- [x] 5.1 Backend `verify`, frontend unit, stories, browser tests, type check, build, content security policy
- [x] 5.2 Contract, OpenSpec strict, links, screens, traceability, Markdown lint, licenses, agent configuration, `check_manual.py`, `npm test` and `npm run build` in `manual/`
