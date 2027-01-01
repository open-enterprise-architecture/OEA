# Design: US-184 Delete a catalog

## Context

A catalog is one row with its configuration as JSON. Table widgets name it in their configuration, entries of the navigation tree by a soft reference; neither has a foreign key. `app/dashboard` depends on `app/catalog`. Lists, explorer, tree and portal read existing catalogs only, and a widget on a missing catalog shows an error of its own.

## Decisions

### D1: Operation and order of the checks

`DELETE /catalogs/{id}` removes the row (owner decision: gone for good). Order: 400, 428, 404, 403, 412, then the dashboards (D2).

| Case | Answer |
|---|---|
| Unknown catalog, personal catalog of another person | 404 for everybody, so that it stays hidden |
| Shared catalog without `catalog:manage` | 403 |
| Stale version | 412 |

The other writes of a catalog answer 403 for an unknown ID without `catalog:manage`; REQ-239 asks for 404 here, and both forms hide the same.

Entries of the navigation tree are left: every read joins them with the existing catalogs, as for deleted dashboards, and the ID is never used again.

### D2: Dashboards that show the catalog

Every dashboard with a table widget on the catalog keeps it: 409 `catalog-in-use` with `shownBy`.

| Field | Content |
|---|---|
| `dashboards` | the first 100 the caller sees, by name, with owner, scope and `canDelete` |
| `dashboardCount` | the number of all the caller sees |
| `otherPersonalDashboards` | the number of personal dashboards of others the caller does not see, without name or owner |

The caller repeats the request with `deleteDashboard` for each of them. IDs are sent instead of a flag, so that only dashboards the person has seen in the dialog are deleted. All have to be named, otherwise 409 with the current list. A named dashboard the caller sees but may not delete gives 403. A named one that does not show the catalog (any more) or is unknown is ignored and stays. The versions of the dashboards are not sent: the person decides about the whole dashboard, and its content does not matter for that.

`settings:manage` reads personal dashboards of others, so they are named to its holder with `canDelete: false`.

### D3: Concurrent writes

A change of a widget locks its dashboard and then keeps the catalog (`FOR KEY SHARE`) until the widget is stored. The deletion locks in the same order, first the named dashboards by ID, then the catalog, and reads the dashboards again afterwards. So no widget can appear on a catalog that is being deleted, and there is no deadlock. An index on the catalog ID of table widgets serves the search.

`app/catalog` defines the interface `CatalogDashboards`, `app/dashboard` implements it; the direction of the dependency stays.

### D4: Personal to shared

`updateCatalog` takes `scope`, required as in `updateDashboard`. Only the creator holding `catalog:manage` makes a personal catalog shared (403 without). Shared to personal gives 422 `scope`, as for dashboards: others may use the catalog. Names are unique across both scopes, so no new conflict arises. The properties panel sends the scope it read.

### D5: Audit and live update

`catalog.deleted` with `name`, `scope` and the number of `dashboards`; `dashboard.deleted` for each of them with `cause: catalog-deleted`. `catalog.updated` lists `scope` among the changed fields. The change hints follow from these events: an open catalog page reads again and shows "Catalog not found".

### D6: Page

"Delete" and "Share with everyone" are in the header of the catalog page, next to the configuration, under the same rule. Both ask first. The dialog of the deletion stays open on 409, lists the dashboards with their owner, and offers "Delete catalog and N dashboards" only if that can succeed: all are listed, each may be deleted, and no personal dashboard of others remains. Otherwise it says what stands in the way. After the deletion the overview opens.

## Assumptions

- An export that runs while the catalog is deleted finishes with the data it reads in its transaction.

## Risks

- One personal dashboard of somebody else keeps a shared catalog, and the person who wants to delete it does not learn whose it is: accepted by the owner.
