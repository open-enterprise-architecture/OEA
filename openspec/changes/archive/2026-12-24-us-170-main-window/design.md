# Design

## Context

`App.vue` renders `AppHeader` (16 `RouterLink`s, permission checks inline), `AppSidebar` (fixed 18 rem, sticky, a slideover below 1,024 px) and the `RouterView`; the page scrolls as a whole and every page sets its own maximum width. Entity names are the shared component `EntityName` with a context menu; in the explorer the name is a link to the change history (`browserItemRoute`). The details of an entity show in the global modal `EntityDetailsModal` (SCR-012) opened through `shared/state/entityDetails`. The canvas renders `EntityDetailsPanel` or `NConnectionPanel` beside itself; both take their inputs from the state of `DiagramCanvas` and report changes, pending inputs and completeness back to it. The portal uses the same `App.vue`.

In existing specs "sidebar" names the panel that becomes the explorer; requirements that only use the word are not changed.

## Goals / Non-Goals

**Goals:** AC1 to AC8 of US-170 without a change of the server; a double click or Enter on an entity opens its change history (owner decision 2026-12-23).

**Non-Goals:** tabs (US-173), editing outside the canvas (US-174), the portal (US-175), dashboards as entries of the explorer.

## Decisions

### D1 – Frame

`app/MainWindow.vue` takes the height of the window: the menu bar on top, below it three areas side by side – explorer, work area, properties. Each area scrolls on its own, so the panels never move with the page. The areas are landmarks (`nav` with the name "Explorer", the `main` of the page, `aside` with the name "Properties").

The frame with panels shows for a session with `entity:read` that has no required action, on every route except `/login`, `/setup`, `/me/password` and `/me/second-factor`. On `/portal…` the explorer stays as today and the properties panel does not show (US-175). Without `entity:read` there are the menu bar and the page only, as today; without a session the menu bar shows "Log in" as today.

Pages with data over the full width (catalog, dashboard, diagram, lineage, continuum) lose their maximum width; forms and lists keep a readable one. The breakpoints of the pages (`lg:` and others, about 60 uses in 38 files) refer to the window and would be wrong beside two panels: inside the work area they become container queries of the work area (`@container` on the work area; built into the installed Tailwind 4.3). The container sizes differ from the window breakpoints (`@lg` is 32 rem, `lg` 64 rem), so each replaced breakpoint is chosen by the width the layout needs in the work area, not renamed one to one. Dialogs, modals and slideovers are placed relative to the window and keep window breakpoints.

`container-type` makes the work area the containing block of `position: fixed` descendants. The three overlays placed at window coordinates inside a page move to `<Teleport to="body">`: the context menu of the canvas (`DiagramCanvas.vue`, `class="fixed z-50"`) and the suggestion lists and the fixed element of `ChapterEditor.vue`. Overlays of Nuxt UI teleport to the body already.

`min-h-screen` stays on the pages outside the frame (`LoginPage`, `SetupPage`, `ChangePasswordPage`); `StartPage` shows in the frame and uses the height of the work area.

Pages that read their object once when they are mounted (dashboard, solution, its comparison and documentation conflicts, both histories) carry `meta.remount` in the route; `MainWindow` keys them by the path, so that opening one object after the other from the explorer or the panel shows the new one. A change of the query, such as `version`, keeps the page.

Alternative: `UDashboardGroup` and `UDashboardPanel` of Nuxt UI 4.13. They can store in `localStorage` and size in px, but the resize handle has no keyboard operation and no `aria-valuenow` (AC4), and each panel keeps its own limits without a minimum of the area between them. Rejected.

### D2 – Side panels

`shared/layout/panelLayout.ts` holds the state, `PanelResizer.vue` the edge.

| | Default | Minimum | Maximum |
|---|---|---|---|
| Explorer | 288 px | 200 px | 480 px |
| Properties | 320 px | 260 px | 560 px |
| Work area | – | 480 px | – |
| Strip of a collapsed panel | 40 px | – | – |

The chosen width is stored; the shown width is computed from it: when the work area would become narrower than 480 px, first the properties panel shrinks down to its minimum, then the explorer. With both minima and the work area this needs 940 px, so from a window width of 1,024 px all areas fit, also with both panels at their maximum (shown then as 284 and 260 px). A wider window shows the chosen widths again. A drag ends where the work area reaches its minimum and never changes the other panel.

The edge is a focusable `role="separator"` with `aria-orientation`, `aria-valuenow`, `aria-valuemin`, `aria-valuemax` and `aria-controls`: arrow keys change the width by 16 px and stop at the limits, Home and End set the limits, a double click restores the default. It uses pointer capture, so a drag over the canvas or a frame of a page does not get lost. It lies half over each neighbour and takes no width of its own, so that the work area gets exactly the width computed above.

Each panel has a button to collapse it; the strip keeps the button to expand it, with `aria-expanded` and `aria-controls`; the focus moves to the button that replaces the pressed one. The content of a collapsed panel stays mounted but hidden and inert (D7 needs it). The properties of D5 read nothing while collapsed; the panels of the canvas read on a selection as today (D7).

The window breakpoint is the media query of Tailwind's `lg` (`min-width: 64rem`, 1,024 px at the default font size), the same as `AppSidebar` and the fullscreen switch of `EntityDetailsModal` (`max-width: 1023px`) today. Below it the panels lie over the work area as slideovers (panels of `SidePanel.vue`, which stay mounted, not `USlideover`) with one button each in the menu bar; there they are closed at first, do not change the stored state and cannot be resized, and the work area takes the full width without a minimum. At most one is open. The content stays mounted while closed, so the host of D7 exists. A click that selects in the explorer keeps its slideover open; opening an entry closes it, as a link does today. This also covers a zoom of 400 % (WCAG 1.4.10).

Stored per device in `localStorage` under `oea.layout.v1`: width and collapsed state per panel, nothing about persons or content. Unknown, damaged or out-of-range values fall back to the default or the limit; without storage the layout works for the page.

### D3 – Menus

`app/menu.ts` defines the entries as data: label, route, permission rule, group, test ID. `AppHeader` renders one `UDropdownMenu` per group with at least one permitted entry:

| Menu | Entry | Shown with (rule of `AppHeader.vue` today) |
|---|---|---|
| Repository | Catalogs, Dashboards, Diagrams | `entity:read` |
| Repository | Deleted entities | `entity:restore` |
| Repository | Web portal | `portal:read` |
| Solutions | Solutions | `entity:read` |
| Solutions | Plateaus | `plateau:write`, `plateau:go-live` or `solution:write` |
| Analysis | Lineage, Enterprise Continuum | `entity:read` |
| Metamodel | Metamodel | `entity:read` or `metamodel:write` |
| Metamodel | Property visibility, Override roles | `visibility:configure` |
| Administration | Authorization roles, Approval requests | `role:assign` |
| Administration | Service accounts | `service-account:manage` |
| Administration | System settings | `settings:manage` |

These are the 16 links of today, moved unchanged and covered by a table test over every permission. Entries are links, so a middle click or the browser menu opens them in a new browser tab; the entry of the current page has `aria-current="page"`. The link "OEA" to the start page stays on the left; the bell, the profile and "Log out" stay on the right; the `header-*` test IDs stay on the entries. Below 1,024 px one button "Menu" holds all groups with their names as headings, and the buttons of the explorer (test ID `header-navigation`, as today) and of the properties stand beside it. The menus hide links only; the server and the pages check the permissions as today.

### D4 – Selection

`shared/state/selection.ts` holds the last selection: an entity (ID or delta ID, name, connection, optional solution), a diagram, a catalog or a dashboard. It lives in memory, is cleared on logout and on a change of the person, and is not part of the address.

- Where the name itself is the control (`EntityName` with `focusable`, the default), a click or Space selects the entity and a double click or Enter opens it (D6); Space does not scroll. Each click selects; selecting the shown subject again reads nothing. A double click opens once; a right click opens the context menu and does not select.
- Where the slot or the surrounding element is the control (`focusable` false), `EntityName` handles no click or key; the control decides:
  - explorer rows (`BrowserEntityRow`, `NavigationFolder`): a button replaces the link and selects on a click or Space, opens on a double click or Enter;
  - nodes of the lineage graph (`LineageGraph`, `role="button"`): a click, Enter or Space choose the node as today and also select the entity, a double click opens it;
  - names keep their meaning in the dialogs "Add existing" and assignments (pick), in the conflicts of a viewpoint change (`ConflictsPanel`, jump), in `EntityLink` of the conformance analysis (opens the details, as `continuum/abb-coverage` requires), and in the details modal (next entity with "Back").
- Names inside the properties panel (D5 and the panels of the canvas) do not select on a click, which would replace what the panel shows; a double click or Enter opens. These components provide this themselves through an injection key of `shared/components/EntityName.vue`, because the panels of the canvas are teleported (D7) and `provide` follows the component tree.
- The portal (`ENTITY_DETAILS_ENABLED` false, `PORTAL_ENTITY_LINK`) and documentation mentions keep their behavior.
- In the explorer a click on a catalog or diagram opens and selects it; a solution entry opens its page. A delta in the solution browser is an entity of the solution: it selects in the state of its solution (a proposed entity by its delta) and opens like an entity of a solution (D6); its solution opens from the solution node. A click in the lists of catalogs, dashboards and diagrams opens and selects. Dashboards are no entries of the explorer (item kinds of the contract: entity, catalog, delta, diagram; tree item types: catalog, entity, solution, diagram).
- Menus, links, "Back" and addresses change the page and leave the selection as it is (owner decision 2026-12-23).
- The selected name is marked in the explorer and the work area (`aria-current="true"` and a background, not colour of the text alone).
- Drag and drop in the explorer, the context menus and the actions of a row stay; a drag does not select.
- An entity of a solution keeps the solution, so the panel shows its state in the solution (as "Show details" today).
- Opening also selects, so the panel shows the current state of the entity whose history is open.
- On `/portal…` the explorer behaves the same; the selection shows once the person returns to a page of the client.

### D5 – Properties panel

`features/entity/components/EntityProperties.vue` shows the entity read-only: name, metatype, version, lifecycle in a solution, description, values, missing mandatory properties, "Restricted" for a value the reader may not read. It reads through `fetchEntityDetails` and `fetchSolutionEntityDetails` (`getEntityDetails`, `getSolutionEntityDetails`), so visibility and audit are those of the modal; a deleted entity shows as the modal shows it (404 for most readers, "Deleted" for holders of `entity:restore`). "History" opens its history page (D6), also for a proposed entity, and "Show details" the modal. For a diagram, catalog or dashboard the panel shows name, description, scope or viewpoint, owner or creator and the last change, as far as the read of its page returns them, with a link "Open"; an object that may not be read shows as not available.

- `app/PropertiesPanel.vue` chooses the component by the kind of the selection; `shared/` knows no feature.
- A new selection replaces the old content at once; the answer of an earlier read is dropped.
- A collapsed or closed panel reads nothing; expanding it reads the current selection.
- The panel follows changes of others by the rules of `useLiveView` (US-167, US-168); a deleted or no longer readable object shows a message. A hint that comes while the panel is collapsed is read when it expands. The stream names no diagrams, so a selected diagram is read again only with `all`, `metamodel_updated`, `access_changed` or after a lost stream; the page of the diagram shows its changes live.
- Showing an entity in the panel is not having it open: the panel joins no presence.
- Without a selection it says "Nothing selected" and how to select.

### D6 – History in the work area

Owner decisions 2026-12-23: a double click or Enter on an entity opens its change history (SCR-026) in the work area; one click only selects. Opening also selects, so the properties panel shows the current state of the entity whose history is open; US-174 makes it editable there, and with US-173 the history opens in a new tab of the work area. The history page shows the versions on the right and the effective state at the chosen version on the left. There is no page of its own for an entity: the panel shows the current state, the history page the states over time, and the details modal (SCR-012) stays as it is, reached by "Show details" and from the panel. "Open in App" of the portal stays as today (it opens the modal).

**Targets of "open".**

| Selected | Opens | Panel shows |
|---|---|---|
| Entity of the repository, also deleted, also a connection | `/entities/:id/history` | the current state |
| Entity in the state of a solution with an entity ID (baseline, delta `modified` or `retiring`) | `/entities/:id/history`, the repository history (assumption, to be reviewed in the pull request) | the state in the solution |
| Proposed entity (delta `new` without entity ID) | `/solutions/:solutionId/deltas/:deltaId/history` (new) | the state in the solution |

The explorer already links entities to their history (`browserItemRoute`); only the gesture changes. Opening passes the current page as `from`, with at most one nested `from`, because histories opened one after the other would make the address grow without end; the back link reads "Back" instead of "Back to the catalog" when `from` is not a catalog. Routes and guards stay; `portalTarget` already leads readers with only `portal:read` from `/entities/:id/history` to the tab "History" of the portal page. The new address of a proposed entity shows readers without `entity:read` that access is missing, as the solution pages do. A delta that gained an entity ID by the go-live replaces its address with `/entities/:id/history`.

**Layout of SCR-026.** Right: the timeline of today, unchanged in content – time, person, changed fields, "Restricted", filters by person and period, groups of a diagram session, restore markers, open issues, "Load more", "Compare", "Restore this version" and "Partially restore". Left: the complete state of the selected version (`getEntityVersion`, rendered by `VersionState`), headed "Version N of <time> by <person>"; a version other than the current one is marked "Earlier version", the current one "Current version". At first the newest listed version is selected; the query `version` keeps the choice for a reload (a version the loaded timeline does not hold, or an invalid value, selects the newest). A click on a single version selects it and expands its diff against its predecessor under the entry as today (`compareEntityVersions`, `VersionDiff`), so the field-by-field diff stays reachable. A click on a group entry expands it and selects its newest version. "Show complete state vN" goes on this page, because the left column shows it. After a restore the new version is selected. In the compare mode the left column shows the comparison of the two chosen versions; leaving the mode shows the state of the selected version again. A filter that no longer lists the selected version selects the newest listed one; a filter that lists none leaves the left column with "No version in this filter".

The properties panel is labelled "Current state" (in a solution "State in <solution>"), the left column of the history by its version, so the two are not confused; a selected earlier version never changes the panel.

Below a width of the work area of 768 px (`@3xl`, 48 rem) the two columns stack: the timeline first, the state below it; from 768 px they stand side by side. In the document the timeline comes first; the columns are ordered by CSS, and the state region has a name with the version, so it is announced on a change.

**One implementation.** `EntityHistoryView` keeps all logic of the timeline and gets a layout prop: `split` for the page, `timeline` (today's layout with "Show complete state", default) for the tab "History" of the portal (SCR-051). The portal keeps its layout and calls only what it calls today: no state is read before a reader asks for it. The details modal has no timeline of its own (its tab "History" links to the page) and stays. The two-column frame is a small component shared with the page of a proposed entity.

**Proposed entity.** The page `/solutions/:solutionId/deltas/:deltaId/history` reads `getSolutionDelta` and the solution (for its name) and shows exactly one entry and its state, marked "Proposed in <solution>". The entry shows the current content of the delta, never earlier edits as versions: "Proposed on <createdAt>", and the person from `lastEditedBy`. That field names the last editor or, without any edit, the person who captured it; `updatedAt` is set by every edit and stays null without one (`DeltaStore.touch`, `GoLiveStore.touch`). So the entry reads "Proposed on <createdAt> by <lastEditedBy>" when `updatedAt` is null, and "Proposed on <createdAt>, last changed on <updatedAt> by <lastEditedBy>" otherwise; the creator of an edited delta is not named, because the contract does not return it. The state lists name, metatype, description and the values of the delta, "Restricted" for a redacted value. There is no restore, no comparison, no filter and no "Load more". No contract or backend change is needed.

Alternative: a page of its own with the content of the modal at `/entities/:id`. Dropped by the owner decision. Alternative: a double click opens the modal. Rejected: it covers the work area and could not become a tab in US-173.

### D7 – Panels of the canvas

`EntityDetailsPanel` and `NConnectionPanel` keep their place in the component tree of `DiagramCanvas` and their `v-if` conditions, and are shown in the properties panel through `<Teleport>` to a host element that the frame provides by injection. Props, events, offline behavior and the messages of rejected operations stay untouched. Only the canvas of the diagram page uses the host (a prop set by `DiagramPage`); the canvases embedded in documentation (`OeaDiagramBlock`, interactive and possibly several on one page) and the stories and unit tests keep the panels beside the canvas. The read-only canvas (`interactive` false) has no panels.

Verified in the code: the panels hold no inputs of their own. Changes go to the canvas at once (`edits`, `newEntity` of the shape, `incomplete` per owner from `completeness`), so inputs not sent yet survive a change of the shown subject. The panel is kept mounted because its read also refreshes the canvas (`loaded` updates name, description and missing mandatory values of the shapes) and reports completeness. The key handlers of the canvas sit on `canvas-surface`, not around the panels, and the document listeners (undo, closing the menu) do not depend on where the panel is in the DOM, so teleporting changes no key handling.

- A click on a shape or edge, also on the one already selected, and the selection of a shape by focus select "the subject of this canvas" in D4 and show its panel. The canvas publishes this on every click, not only when `selectedId` changes. A click elsewhere, e.g. in the explorer, only hides the panel of the canvas; the canvas keeps its own selection.
- A click on the free canvas selects the diagram.
- When the page of the diagram is left, the selection becomes the entity of the shape, read from the repository; a shape without a stored entity becomes the diagram.
- A collapsed panel stays collapsed when a shape is selected; "Details" in the context menu of the canvas, the n-connections, a jump to a conflict and a rejected input of the shown subject expand it, because the person needs the field.
- While this canvas holds the selection, the selection follows its subject: a new entity gets its ID, a rename its new name, and a shape or edge that is removed, also by someone else, leaves the diagram selected.
- The close buttons of both panels do not show inside the frame ("Details" leads from the n-connections back to the connection), and Escape on the canvas no longer closes the panel there (it closes the menu as before); Escape in the panel returns the focus to the canvas.
- The teleport target exists while the diagram page is mounted, also collapsed and below 1,024 px (D2); a change of the target moves the panel without mounting it again.
- In the host the panels take the width of the properties panel; beside the canvas they keep `lg:w-80`.
- The canvas fills the height of the work area with at least 32 rem.

The thread panel, the history and the comparison stay in the work area: they belong to the diagram, not to the selection.

### D8 – Module boundaries

`shared/layout` and `shared/state/selection.ts` import nothing from `features/` or `app/`. `app/` puts features together and is imported by none. A feature hands its content to the frame through the injected host (D7) or the selection (D4), never through an import of `app/`. A test over the imports checks these rules (owner instruction 2026-12-23: module boundaries hold); `shared/` imports nothing from `features/` or `app/` today.

## Data Model

None.

## Risks / Trade-offs

- [A click on an entity in the explorer no longer opens its history; people used to it click without effect] → the click shows the entity in the panel at once, a double click or Enter opens the history as before, and the manual describes the change.
- [The history of an entity of a solution shows the repository, not the solution] → the same as the tab "History" of the modal today; the panel shows the state of the solution beside it.
- [The history page gets a second column, and a selection loads one state more than today] → one read of `getEntityVersion` per selected version, cached as today because versions are immutable; the portal keeps its layout and its reads.
- [Every selection reads the entity] → one read per selection as for the modal, none while the panel is collapsed; reads of restricted values are audited as today.
- [Container queries touch many pages, and `container-type` captures fixed overlays] → the stories of all screens run at the same sizes and their images show every difference in the pull request; the three fixed overlays are teleported to the body and tested at their place.
- [Size: 13 points in one change] → frame, menus and panels (tasks 1), selection, opening and properties (2), the history page (3) and canvas (4) are separate sections. The history page replaces the dropped page of an entity at a similar size; a split into frame, menus and selection first and the canvas second is possible but would leave the canvas panel beside the canvas in between; the owner confirmed the cut of S24 with US-170 as one change.
