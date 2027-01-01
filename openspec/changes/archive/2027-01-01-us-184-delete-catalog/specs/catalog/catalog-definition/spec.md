# catalog/catalog-definition Specification Delta

## ADDED Requirements

### Requirement: Delete a catalog

`deleteCatalog` SHALL remove a catalog with its columns, joins, filters and views for good; entities SHALL stay. A shared catalog SHALL need `catalog:manage` (403); a personal one SHALL be deleted by its creator only, and everybody else SHALL get 404. `If-Match` SHALL be required (428, 412). The deletion SHALL be audited as `catalog.deleted` with name and scope.

Trace: US-184 AC1, AC2, AC3, AC6, REQ-239 AC1, AC2, AC3, AC5

#### Scenario: Shared catalog

- **WHEN** Kurt with `catalog:manage` deletes "Application Inventory"
- **THEN** it is missing in the list, the explorer, the navigation tree and the portal, its ID answers 404, no entity has changed, and one `catalog.deleted` is written

#### Scenario: Own personal catalog

- **WHEN** Franz, holding only `viewer`, deletes his personal catalog and then a shared one
- **THEN** the first is deleted, the second is rejected with 403

#### Scenario: Personal catalog of another person

- **WHEN** Kurt deletes the personal catalog of Franz by its ID
- **THEN** the answer is 404, like for an unknown ID, and the catalog stays

#### Scenario: Stale version

- **WHEN** Kurt deletes a catalog that was changed since he read it
- **THEN** the answer is 412, and the catalog stays

### Requirement: A dashboard keeps its catalog

While a widget of a dashboard shows the catalog, the deletion SHALL be rejected with 409 `catalog-in-use`, naming the dashboards the caller sees (the first 100) and only the number of the personal dashboards of others. A request that names all of them SHALL delete them with the catalog; it SHALL be rejected with 403 if the caller may not delete one of them, and nothing SHALL be deleted.

Trace: US-184 AC4, REQ-239 AC4, owner decisions 2027-01-01

#### Scenario: Dashboards named

- **GIVEN** the shared dashboard "IT Investment Planning" has a table widget on "Application Inventory"
- **WHEN** Kurt deletes the catalog
- **THEN** the answer is 409 with this dashboard and that he may delete it, and nothing is deleted

#### Scenario: Deleted together

- **WHEN** Kurt, holding `dashboard:manage`, deletes the catalog and names this dashboard
- **THEN** both are gone, `catalog.deleted` and `dashboard.deleted` are written, and a named dashboard without the catalog stays

#### Scenario: Missing right

- **WHEN** a person with `catalog:manage` but without `dashboard:manage` deletes the catalog and names the shared dashboard
- **THEN** the answer is 403, and catalog and dashboard stay

#### Scenario: Personal dashboard of another person

- **GIVEN** the personal dashboard "My analysis" of Michael shows the catalog
- **WHEN** Kurt deletes the catalog
- **THEN** the answer is 409 with the number 1 of personal dashboards of others, without name or owner, and the catalog stays

#### Scenario: Number of dashboards

- **WHEN** 100 and 101 shared dashboards show a catalog, and Kurt names all that the answer lists
- **THEN** the catalog with 100 dashboards is deleted with them, the one with 101 is rejected with 409

#### Scenario: Widget added meanwhile

- **WHEN** a widget on the catalog is being saved while Kurt deletes the catalog
- **THEN** the deletion waits for it and is rejected with 409

### Requirement: Share a personal catalog

`updateCatalog` SHALL change the scope of a personal catalog to `instance` for its creator holding `catalog:manage`, and reject it with 403 without. A shared catalog SHALL NOT become personal (422 naming `scope`). The change SHALL be audited in `catalog.updated`.

Trace: US-184 AC7, REQ-239 AC6, UC-06 A4

#### Scenario: Shared

- **WHEN** Franz, creator of "My applications" and holding `catalog:manage`, shares it
- **THEN** everybody who reads catalogs sees it

#### Scenario: Without the permission

- **WHEN** Franz without `catalog:manage` shares it
- **THEN** the answer is 403, and the catalog stays personal

#### Scenario: Shared to personal

- **WHEN** Kurt changes a shared catalog to `personal`
- **THEN** the answer is 422 naming `scope`

### Requirement: Deleting and sharing on the catalog page

The catalog page SHALL offer "Delete" to those who may change the catalog and "Share with everyone" for a personal one to holders of `catalog:manage`; both SHALL ask first. When dashboards show the catalog, the dialog SHALL name them and offer to delete them with it only if this can succeed. A page that shows the deleted catalog SHALL say that it does not exist.

Trace: US-184 AC1, AC3, AC4, AC5, AC7, REQ-239

#### Scenario: Dashboards in the dialog

- **WHEN** Kurt confirms the deletion of a catalog that one shared dashboard shows
- **THEN** the dialog names the dashboard and offers "Delete catalog and 1 dashboard"; after choosing it the overview opens

#### Scenario: Not possible

- **WHEN** a personal dashboard of somebody else shows the catalog, or the person may not delete one of the dashboards
- **THEN** the dialog says so and does not offer to delete the dashboards

#### Scenario: Reader

- **WHEN** Franz, holding only `viewer`, opens a shared catalog
- **THEN** the page shows neither "Delete" nor "Share with everyone"

#### Scenario: Open elsewhere

- **GIVEN** Michael has the catalog open
- **WHEN** Kurt deletes it
- **THEN** Michael's page shows "Catalog not found" instead of the rows
