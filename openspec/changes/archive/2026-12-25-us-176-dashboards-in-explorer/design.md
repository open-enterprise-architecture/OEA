# Design

## Context

- `app/navigation/Browser` answers the counts of "Current state" and the pages of its four categories; the browser lists only shared catalogs and the caller's own personal ones (`CatalogStore.countVisible`, `pageVisible`), whatever the caller administers.
- `NavigationTreeStore.VISIBLE_ITEMS` joins each entry with its target and leaves out what the caller does not see. `reference_id` is a soft reference (REQ-095). The check constraint `tree_node_items_item_type_check` (V40) has no `dashboard`.
- Dashboards: shared (`instance`) or `personal`. `DashboardStore.visibleTo(personId, all)` gives holders of `settings:manage` the personal dashboards of all persons in `GET /dashboards`; the portal asks without them. Deleting a dashboard deletes the row.
- The explorer of the client reads once and does not follow changes. `renameInNavigation` carries a rename made in the properties panel into it and skips dashboards today. The hints of the event stream name dashboards (`changes.dashboards`) by the visibility of the receiver.
- The selection knows the kind `dashboard`, and the properties panel shows and edits it (US-170, US-174).
- `GET /portal/tree` names its visible types one by one (D1 of us-175-portal-frame), so that a new type stays invisible until it is added.

## Decisions

### D1: Category of the browser

`BrowserView.currentState` gets `dashboards` (required count), `listBrowserItems` the category `dashboards` and the item kind `dashboard`, with ID and name like a catalog. Order by name ignoring case, then ID, page size 1 to 200, default 50. `dashboards` with the scope `solution` answers 422 naming `category`, with `parentEntityId` 422 naming that. It is the last category, after Diagrams. `DashboardStore` gets a count and a page query of its own, so that the widgets are not counted per row.

### D2: Whose dashboards

The browser and the tree list the shared dashboards and the caller's own personal ones, for every caller, holders of `settings:manage` included (`d.scope = 'instance' OR d.owner_id = ?`, never the `all` of `DashboardStore.visibleTo`). A holder of `settings:manage` finds the personal dashboards of others on the page "Dashboards" (SCR-056) only: the explorer is the place of daily work, and it treats catalogs the same way. A caller that is no person reads the browser with shared dashboards only (`Browser.NO_PERSON`, as for catalogs); the tree stays refused to it (403), as today.

### D3: Entry of the navigation tree

The item type `dashboard` references its target by `referenceId`, like a catalog. The rules of the other types apply unchanged: optional display label, end of the folder, once per folder (`tree_node_items_once_per_folder`), 200 entries per folder, `viewpoint:manage` and `entity:read`, audit with `itemType` and `referenceId` (no name, no display label).

- Placing a dashboard outside D2 or an unknown one is rejected with 422 naming `referenceId` and the same text ("The dashboard does not exist."), checked before the limit of the folder, so that neither the answer nor the audit (a rejection is not audited) tells that a personal dashboard exists.
- The own personal dashboard can be placed, as an own personal catalog can; only its owner sees the entry, also in moves (404 for others, positions count the entries the caller sees).
- The entry answers the scope of the dashboard in `scope`, as for a catalog (`coalesce(c.scope, d.scope)`). The entry of a deleted dashboard is left out; its row stays (soft reference, REQ-095).
- `DashboardPage` offers "Place in navigation" with `viewpoint:manage` and `entity:read`, outside the edit mode too, for a shared or the own personal dashboard; not for a personal one of another person that an administrator reads.
- V79 (the next free version; V78 is the last on `main`) replaces `tree_node_items_item_type_check` with the values of V40 plus `dashboard`, `tree-node` included; `tree_node_items_reference` of V40 already demands `referenceId` and no `entity_id` for every type but `entity`. No data changes.

Every place that switches over the item types gets `dashboard`:

- Backend: the allowed types and the `switch` of `NavigationTree.addItem`; `VISIBLE_ITEMS` of `NavigationTreeStore` (a join on `dashboards`, the name and the scope); `portalItems` and `PortalTree` (D5); `PortalController.item`, which today maps every type that is not `catalog` to `entity`; the generated enums of `NavigationTreeController`.
- Contract: `TreeNodeItem.itemType`, `TreeNodeItemCreate.itemType` and the descriptions of `referenceId`, `entityId` and `scope`; `BrowserItem.kind` and the descriptions that list the kinds (`id`, `childCount`, `version`); `PortalTreeItem` (D5).
- Frontend: the placement union and `itemRoute` of `shared/api/navigation.ts` (today every unknown type routes to `/catalogs/…`); `NavigationFolder.vue` (subject, icon, link); `navigation.alreadyPlaced.dashboard` of `PlaceInNavigation.vue` in English and German; `renameInNavigation` and its call in `app/ObjectProperties.vue`, which skips dashboards today; `itemSelection` of `explorerSelection.ts`, `browserNodes.ts` and `BrowserNodeRow.vue`; `PortalTreeFolder.vue` (D5); the server double of `test/navigation.ts` (a helper for a dashboard entry and its placement rule).
- `sameTarget`, `moves.ts`, the moves of the server and the audit of moves and removals are generic and need no change; their tests get a dashboard entry.

### D4: The explorer follows dashboards

`SolutionBrowser` and `NavigationTree` use `useLiveView` of `shared/live/` (a feature may import `shared/`; `featureBoundaries.spec.ts` forbids only `shared/` importing a feature and a feature importing `app/`). They react to hints with `dashboards` not empty or `all`, to `access_changed` and to `resync`: the browser reads its top level and, when loaded, the pages of the category Dashboards again (as `reloadHierarchy` does for components, never `loadBrowser(…, true)`, which forgets every loaded category); the tree reads itself again. A hint without dashboards reads nothing.

What the stream sends (`ChangeCollector`, `ChangeHub`, unchanged): `dashboard.created`, `dashboard.updated` (rename, description, share, every change of a widget) and `dashboard.deleted` name the dashboard. A shared one, also one that has just become shared, reaches every stream with `entity:read` or `portal:read`, the acting tab included; a personal one reaches its owner, who is the only one to change it, and every holder of `settings:manage`. A shared dashboard does not become personal. So a holder of `settings:manage` reads again for the personal dashboards of others too and shows nothing new, as the reads apply D2.

- **Work in progress:** `busy` holds while a dialog of the explorer is open (folder name, delete, "Move to…", structuring aid), a drag runs (`DRAG_STATE` of the tree, `drag.item` of the browser), a write of the explorer or "Load more" of the category Dashboards runs; one read follows. What is expanded, the focus and the scroll position stay.
- **Not shown:** a collapsed explorer (`panelVisible('explorer')`) and the tab of the explorer that is not shown (it is not mounted) read nothing; expanding the explorer or showing the tab reads once when the data are loaded already, as the explorer of the portal does.
- **Late answers:** a read started before a write of the tree (`showTree`), before another read or before `clearTree`/`clearBrowser` (logout, another person) is dropped when it answers, so that an older answer never replaces a newer one and no answer of one person reaches the explorer of the next. A background read sends its own request; it does not take over a read that was started before the hint.
- **Failure:** a failed background read keeps what is shown; a 429 waits as `RetryLater` says.
- **Own changes:** they arrive the same way; a rename in the properties panel shows at once (`renameInNavigation` with `dashboard`).

Dashboards need it more than the other categories, because sharing and deleting them changes what others see. The other categories and the changes of the tree itself stay as they are (out of scope): entity hints are frequent, the stream has no hint for the tree, and reading the hierarchy again for each of them needs a design of its own.

### D5: Navigation tree of the portal

D1 of us-175-portal-frame names the visible types one by one; this change adds `dashboard` with the rule of `listPortalDashboards`: entries of shared dashboards and of the reader's own personal ones, never the personal ones of others, `settings:manage` ignored. A caller that is no person gets shared ones only. So the answer depends on the reader: `PortalTree.read` and `NavigationTreeStore.portalItems` take the person. Personal catalogs stay invisible, also the own ones, as in the list of the portal.

- `PortalTreeItem.type` gets `dashboard`, and the item carries `dashboardId`; no scope is answered, nor anything else beyond US-175. A folder holding only a visible dashboard is therefore visible with its name; one holding only a hidden or deleted dashboard is not.
- `PortalController.item` maps the three types explicitly.
- `PortalTreeFolder.vue` shows the icon of a dashboard and opens and selects it with one click (`/portal/dashboards/{id}`, selection kind `dashboard`), with the mark of the selection; `PortalProperties.vue` shows it by its entry of `listPortalDashboards` (D6 of us-175-portal-frame), unchanged.
- `PortalTree.vue` also reacts to hints with `dashboards`; `PortalBrowser.vue` does already. The requirement "Explorer of the portal" stays as it is: its rule to follow changes of others now covers the dashboard entries.

## Assumptions

- A dashboard placed by an architect is meant for the readers who may see it anyway; no separate question to the owner.

## Risks

- A client of the API that knows only four item types meets a fifth one. The contract is not published as stable yet.
- The reads after a hint: two requests per open explorer and change of a shared dashboard, also for each change of one of its widgets, bundled by the cycle of `useLiveView` (2 s per started 5 requests).
- The row of a deleted dashboard stays in its folder, hidden from everyone, and counts against the 200 entries of the folder, as a hidden personal catalog does. Dashboards are the first target that is deleted for good; a cleanup of such rows (REQ-095) is out of scope.
- The name of a folder holding only an own personal dashboard shows in that person's portal; other readers do not see the folder.

## Deviations found during implementation

- **No Cucumber scenario for the portal tree.** The repository has no feature file for `GET /portal/tree`; the scenarios of D5 are covered by `PortalTreeTests` (raw answers, also for a holder of `settings:manage` and for a service account). The browser and the navigation tree have Cucumber scenarios (`solution-browser.feature`, `navigation-tree.feature`).
- **The check of a placed dashboard lives in `NavigationTreeStore`** (`existsVisibleDashboard`), next to `VISIBLE_ITEMS`, so that the placement and the read use the same visibility rule; `NavigationTree.addItem` calls it before the folder limit.
- **The generation of `loadTree`, `showTree` and `clearTree`.** To drop an answer that a logout, a write or a newer read overtook (D4), `shared/state/navigation.ts` got a `treeGeneration` and an identity-guarded `pending`; `showTree` and `clearTree` reset `pending` and `loading`. The categories, moves and drags behave as before; the existing specs of them stay green.
- **`BackgroundRead.dropped`.** A background read reports whether its answer was dropped, and the component then calls `touch()` once more, so that the view is not left outdated after a drag or a write overtook the read.
- **`loadCategory` dedupes by `kind:id`.** A "Load more" that a background read of the top level overtook does not add an object twice and does not leave the category in a loading state (pattern of `portalExplorer.ts`).
- **`loadBrowser` and `reloadHierarchy` take part in `viewSequence`.** A read of the top level that a write of the hierarchy overtook is dropped like a logout.
- **No change of `scripts/csp-smoke.mjs`.** The script answers the browser with the default of the fake, so the new required count needs no change there; `npm run build` and `npm run test:csp` pass.
- **An own personal dashboard is marked in the tree.** Its entry has a person icon and the text "Personal dashboard" for screen readers, as a personal catalog has its own mark (D3 answers the scope).
