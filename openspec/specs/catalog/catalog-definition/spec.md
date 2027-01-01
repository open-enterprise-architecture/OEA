# catalog/catalog-definition Specification

## Purpose

Defines catalogs as named, reusable configuration objects for table views of the repository: who can create them, how they are validated, who can see them, and how they are shared and deleted.

## Requirements

### Requirement: Create a catalog

The system SHALL create a catalog from a name, an optional description, a primary metatype of the instance metamodel, a scope (`instance` or `personal`) and a default join mode (`aggregate` or `rows`, default `aggregate`). The new catalog SHALL have empty lists of columns, join definitions, saved filters and saved views and record the creating person.

Trace: US-046 AC1, REQ-043 AC1

#### Scenario: Catalog created

- **WHEN** a person holding `catalog:manage` creates a catalog with name "Application Inventory", primary metatype `Application Component`, scope `instance` and default join mode `aggregate`
- **THEN** the response is 201 with the catalog's ID, name, primary metatype, scope, default join mode, the creating person and empty lists of columns, join definitions, saved filters and saved views
- **AND** the catalog appears in the catalog overview

#### Scenario: Default join mode omitted

- **WHEN** a catalog is created without a default join mode
- **THEN** the catalog is created with default join mode `aggregate`

### Requirement: Catalog names are unique

A catalog name SHALL be unique within the instance across both scopes, compared case-insensitively after removing leading and trailing whitespace; the name SHALL be stored trimmed. A name collision SHALL be rejected with 422 and the message "A catalog with this name already exists", and nothing SHALL be stored.

Trace: US-046 AC2, REQ-043 AC2

#### Scenario: Same name again

- **WHEN** a catalog "Application Inventory" exists and another catalog named " application inventory " is created
- **THEN** the response is 422 with the message "A catalog with this name already exists"
- **AND** no catalog is stored

#### Scenario: Collision in the creation form

- **WHEN** a person submits the creation form with the name of an existing catalog
- **THEN** the form shows the inline message "A catalog with this name already exists" at the name field and stays open

### Requirement: Catalog input is validated

The system SHALL reject a catalog with 422 when the name is missing or blank or longer than 255 characters, the description is longer than 1000 characters, the scope or the default join mode is not one of the allowed values, or the primary metatype is missing or not defined in the instance metamodel.

Trace: REQ-043 AC3

#### Scenario: Unknown primary metatype

- **WHEN** a catalog is created with a primary metatype ID that does not exist in the instance metamodel
- **THEN** the response is 422 naming the primary metatype as the invalid field
- **AND** no catalog is stored

#### Scenario: Name too long

- **WHEN** a catalog is created with a name of 256 characters
- **THEN** the response is 422 naming the name as the invalid field

### Requirement: Creation permission depends on the scope

Creating a catalog with scope `instance` SHALL require `catalog:manage`; creating a catalog with scope `personal` SHALL require `entity:read`. The creation form SHALL offer the scope `instance` only to principals holding `catalog:manage` and SHALL hide "New catalog" from principals without `entity:read`.

Trace: US-046 AC3, US-046 AC4, REQ-043 AC5, ADR-032 §3

#### Scenario: Viewer creates a shared catalog

- **WHEN** a person holding only the role `viewer` creates a catalog with scope `instance`
- **THEN** the response is 403 and no catalog is stored

#### Scenario: Viewer creates a personal catalog

- **WHEN** a person holding only the role `viewer` creates a catalog with scope `personal`
- **THEN** the response is 201

#### Scenario: Viewer opens the creation form

- **WHEN** a person holding only the role `viewer` opens the creation form from the catalog overview
- **THEN** the scope `personal` is selected and the scope `instance` cannot be selected

#### Scenario: Principal without read permission

- **WHEN** a principal without `entity:read` opens the catalog overview
- **THEN** "New catalog" is not shown

### Requirement: Personal catalogs are visible only to their creator

The catalog overview SHALL list all catalogs with scope `instance` and the caller's own catalogs with scope `personal`, ordered by name; reading the overview or a single catalog SHALL require `entity:read`. Reading another person's personal catalog SHALL be answered with 404, identical to a catalog that does not exist.

Trace: US-046 AC3, REQ-043 AC4

#### Scenario: Personal catalog of another person

- **WHEN** Sabine has created a catalog with scope `personal` and Franz reads the catalog overview
- **THEN** Sabine's catalog is not listed for Franz
- **AND** Franz receives 404 when reading that catalog by its ID

#### Scenario: Own personal catalog

- **WHEN** Sabine reads the catalog overview after creating a personal catalog
- **THEN** her personal catalog is listed together with all instance catalogs, ordered by name

### Requirement: Catalog creation is audited

Every created catalog SHALL write the audit event `catalog.created` with the creating person as actor, the catalog as target and the name, primary metatype and scope as details; a rejected creation SHALL NOT write it.

Trace: US-046 AC1, ADR-033 §8

#### Scenario: Created catalog audited

- **WHEN** a catalog is created
- **THEN** the audit trail contains one `catalog.created` event with the catalog's ID as target and its name, primary metatype and scope as details

#### Scenario: Rejected creation not audited

- **WHEN** a catalog creation is rejected because of a name collision
- **THEN** no `catalog.created` event is written

### Requirement: Change name and description of a catalog

`updateCatalog` SHALL replace name and description of a catalog with the checks of its creation and the rights of its columns: an instance catalog needs `catalog:manage`, a personal one its creator. `If-Match` SHALL be required (428, 412). The write SHALL be audited as `catalog.updated`; a write without a difference SHALL keep the version and write no event.

Trace: US-174 AC7, REQ-043, REQ-215, design D3

#### Scenario: Renamed

- **WHEN** Kurt with `catalog:manage` renames the catalog "Applications" to "Application Inventory"
- **THEN** the catalog has the new name and a new version, and its columns, joins, filters and views stay

#### Scenario: Name taken

- **WHEN** the new name is that of another catalog in another case
- **THEN** the answer is 422 naming `name`, and nothing changes

#### Scenario: Not permitted

- **WHEN** a person without `catalog:manage` renames an instance catalog
- **THEN** the answer is 403 and nothing changes

#### Scenario: Length of the description

- **WHEN** descriptions of 1,000 and of 1,001 characters are sent
- **THEN** the first is stored and the second is rejected with 422 naming `description`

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
