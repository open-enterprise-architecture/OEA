---
title: Catalogs
covers:
  screens: [SCR-020, SCR-028]
  stories: [US-046, US-047, US-048, US-049, US-050, US-051, US-052, US-053, US-069, US-080, US-167, US-168, US-181, US-184, US-190]
---

# Catalogs

A catalog is a reusable table view of the repository. It shows the entities of one entity type as rows. You need the permission `entity:read` (for example the role `viewer`) to see catalogs and create personal ones; shared catalogs need `catalog:manage` (role `enterprise-architect`).

The explorer arranges catalogs in folders; *Place in navigation* on a catalog adds it there (see [Navigation tree](./navigation)).

## Create a catalog

1. Choose *Catalogs* in the menu *Repository*, then *New catalog*.
2. Fill in the dialog *New catalog*:

   | Field | Meaning |
   |---|---|
   | Name | required; unique within the instance, regardless of upper and lower case |
   | Description | optional, up to 1000 characters |
   | Primary entity type | required; its entities become the rows of the table |
   | Visibility | *Shared*: visible to all users of the instance (needs the permission to manage catalogs); *Personal*: visible only to you |
   | Default join mode | *Aggregate*: one row per entity, linked entities in one cell; *Rows*: one row per linked entity. Applies to joins added later |

<Screenshot name="catalog-create" alt="Dialog New catalog with name, description, entity type and visibility" />

3. Choose *Create catalog*. The new catalog opens.

If the name is already taken, the dialog says so; choose another name. Without the permission to manage catalogs, *Shared* is not selectable.

## Browse a catalog {#browse}

The list *Catalogs* shows every catalog you may see, marked *Shared* or *Personal*. Open one to see its table:

<Screenshot name="catalogs" alt="List of catalogs" />

<Screenshot name="catalog-table" alt="Table of a catalog with application components" />

*History* in a row opens the [change history](./change-history) of the entity. It is a link: with Ctrl, Shift or Alt held, or with the middle mouse button, your browser opens it the way it opens any link, for example in a new tab.

A warning sign next to *History* marks an entity with [open issues](./solutions#open-issues) of a solution. It cannot be changed until they are resolved; its change history names them.

A prohibition sign next to *History* marks an entity that uses a prohibited product: *Product in use is prohibited – migration required*. The marker shows only where you may read the governance status of the product without an override role; see [governance notices](./continuum#governance).

- Names of entity types, column headers and values of enum properties appear in your language where your organization has translated them (see [Your profile](./login#your-profile)).
- As long as no columns are configured (see [Configure columns](#configure-columns)), the table shows the columns *Name* and – if the entity type has the property *Status* – *Status*.
- Values of an enum property, such as *Status*, are sorted in the order of the values, not alphabetically; entries without a value come last.
- Click a column header to sort: ascending, descending, and back to the default order.
- The table shows 50 entries per page; use the pagination below the table to move between pages. Next to it, a line such as *Page 2 of 5 · 237 entries* says where you are and how many entries pass the filters.
- Sort and page are part of the address of the page. Back navigation, a reload or a shared link restore the same view; invalid values in the address are ignored and the first page is shown in the default order.
- If the entity type has no entities yet, the table shows *No entries found*.
- A column on a property whose values you may not see shows a lock in its header and empty cells; you cannot sort or filter by it (see [Property visibility](../administration/property-visibility)). With an [override role](../administration/property-visibility#override-roles) you see all values, and the query is recorded in the audit log.
- A column on a connection-based property shows the value only in the rows of entities connected to your element and an empty cell in the others. Sorting puts the empty cells last, and a filter on a value finds only rows where you see it.
- A query that takes longer than the time limit of your installation (10 seconds by default) is cancelled, and the table shows *The query took too long*. Narrow the filters or switch joins to compact mode and try again.
- Another person's personal catalog cannot be opened; it behaves like a catalog that does not exist (*Catalog not found*).

Through the API, `GET /catalogs/{id}/query` returns the same rows with the parameters `page` (from 0), `pageSize` (1–200, default 50) and `sort` (`{field}:{asc|desc}`).

- A page with a following page carries `nextCursor`. Send it as `cursor` together with `page` + 1 to read the next page faster; the rows and the total are the same as with `page` alone.
- A cursor is valid only for the same query (columns or view, sort, join modes, filters, page size) and until the catalog changes or the backend restarts. Otherwise the query answers 400 with `cursor` in `invalidFields`; repeat it without the cursor.
- A column whose property you may not read has `readable: false` and `null` values; a sort or filter on it answers 400. A connection-based column is `readable: true` when your account is linked to an element, with `null` in the rows outside your scope.
- A query above the time limit answers 503 with the problem type `urn:oea:problem:query-timeout` (*Query took too long*).

### Show details {#show-details}

Right-click the name of an entity in a row, or focus it and press Shift+F10, and choose *Show details* to read its values, connections, diagrams, lineage and history in a window without leaving the catalog (see [Entity details](./entity-details)). The names of joined entities offer it too. A connection catalog's rows are connections, which have no lineage. The [portal](./portal) shows plain names.

## Add an entity {#add-entity}

With `entity:write` you create entities directly in the table.

<Screenshot name="catalog-new-row" alt="Catalog with a new row at the top and the same new entity in the properties panel" />

1. Choose the plus icon at the top of the catalog. A new row opens with the focus in the name, and the properties panel shows the same new entity.
2. Fill the row. Tab and Shift+Tab move between the columns; a column you cannot fill here, such as *External ID*, shows a dash and is passed over.
3. Fill in the panel what has no column. Mandatory fields and mandatory connections carry an asterisk. For a mandatory connection, search for the entity at the other end, for example the domain of an application.
4. Press Enter in the row to save and continue with the next empty row, or choose *Save* to save and close the row.

- **Nothing is saved while something is missing.** The row lists it under *Still missing*; choose an entry to jump to its field. The entity and its connections are saved together or not at all.
- **The name exists already:** the row names the entities of the type with the same name. Use another name, or choose *Create anyway*.
- **Discard:** Esc in the row or *Discard* removes it. Closing the tab, leaving or logging out with a filled row asks first.
- If a filter or the page hides the new entity, a notice says that it was saved.
- A new entity gets the entity type of the catalog. A [connection catalog](#connection-catalogs) has no plus icon; draw connections in a [diagram](./diagrams).

Through the API, `POST /entities` creates one entity with its `properties` and up to 20 `connections` (`connectionMetatypeId`, `direction`, `entityId`). It answers 201 with the ID, or 422 with `errors` and writes nothing. For many entities, or for entities with an external ID, use [the batch](./entities-batch).

## Edit in the table {#edit-cells}

With `entity:write` you change the name, the description and the values of existing entities directly in the table.

<Screenshot name="catalog-edit-cell" alt="Catalog with the name of an entity open for editing in the table" />

1. Click a cell, or move to it from a name with the arrow keys.
2. Press F2 or Enter. The cell becomes an input, and the properties panel shows the entity.
3. Change the value and press Enter, or Tab to go on with the next cell. Clicking elsewhere saves too.

| Key | Effect |
|---|---|
| F2 or Enter on a cell | edits it |
| Enter while editing | saves; in a selection list it opens the list |
| Shift+Enter | new line in a text |
| Tab, Shift+Tab | saves and edits the next or previous cell you can change, also in the next row |
| Esc | restores the old value |
| Arrow keys on a cell | move to the next cell |

Every changed value is a new version of the entity, as in the [properties panel](./interface#edit-in-panel). A double click still opens the change history.

- **A cell does not open:** it says why. A value of a [joined](#joins) entity is changed at that entity, the system sets fields such as *External ID*, and a package locks the name and the description of an imported entity.
- **A value is not accepted:** nothing is saved, and the cell stays open with the reason. This also happens when the entity lacks another mandatory value or a mandatory connection; add it in the properties panel. Until the cell is saved or you press Esc, you cannot sort, filter or change the page.
- **Somebody else changed the same value:** the cell shows the other value with *Take over* and *Keep mine*. Your next save stores yours.
- While a cell is open, the rows stay in their place. A changed row moves to its place in the sort order, or out of the filter, when you close the cell.

## Changes of others appear live {#live}

An open catalog follows the changes of other people without a reload. When someone creates, changes or deletes an entity the catalog lists or joins, the table reads the current page again within about 2 seconds. New and changed rows are tinted for 3 seconds, and a removed row disappears; a status message such as *Updated: one change* is announced to screen readers, at most every 10 seconds. Your filters, sort, page, scroll position and focus stay. If someone changes the columns or the name of the catalog, the page shows them too, and if the catalog is deleted or you may no longer read it, it says *Catalog not found*.

The page does not read while a dialog or the [entity details](./entity-details) are open or a save runs; it reads once when that ends. A tab in the background reads when you return to it. If the connection for live updates is lost for more than 10 seconds, the page shows *Live updates are interrupted*; you can keep working, and the table updates again when the connection returns. Reading again follows your permissions and the [property visibility](../administration/property-visibility), like every other read. Your administrator can find the live connection in the [installation guide](../setup/installation#live-updates).

Who else has the catalog open shows as avatars with initials in the header, next to the status of the live updates; hover or focus an avatar for the name. Up to five avatars are shown, then *+N* opens the full list. The list is empty, and takes no space, while you are alone. A person who has the catalog open in two tabs appears once. You see the names of everyone who may read the catalog; your own personal catalog is open to you only.

## Show deleted rows {#show-deleted}

With the permission `entity:restore` (role `enterprise-architect`) the switch *Show deleted* above the table adds the deleted entities of the catalog's entity type as rows. A deleted row is greyed and marked *Deleted* with the time of the deletion; it has the action *Restore* instead of *History*. Choose *Restore*, confirm, and the row becomes an active one; a notice names what else came back and what stayed deleted (see [Deleted entities](./deleted-entities#restore-an-entity)). If the entity was restored or changed meanwhile, the page says so and refreshes the rows.

- The columns, their visibility, the filters, the sorting and the paging work as for the other rows, and the entries counted include the deleted rows.
- The switch is part of the address of the page (`deleted=1`), like sort and page; without the permission the value is ignored. It is not stored in a [view](#views): opening a view shows only active rows.
- Joins show only active connections and active linked entities, so a deleted row has no join results; in the mode *Rows* it keeps one row without results, and a filter on a column of a join does not find it.
- In a [connection catalog](#connection-catalogs) a deleted connection shows the source and the target it had, also when they are deleted. Such a connection cannot be restored before its endpoints; the page says so.
- Portals, dashboards and every catalog without the switch show active rows only.

Through the API, `GET /catalogs/{id}/query?includeDeleted=true` returns the deleted rows as well; it needs `entity:restore` and answers 403 without it. A deleted row carries `deleted: true`, `deletedAt` and its `version`, which is the `If-Match` of `POST /entities/{id}/undelete`; active rows carry none of the three. A cursor of a query with another `includeDeleted` is rejected with 400 naming `cursor`.

## Export as CSV {#export}

The button *Export as CSV* above the table downloads what the page shows as a CSV file, for people without access to OEA. You need `entity:read`, like for the catalog itself.

- **What is in the file:** the shown columns in their order, without a column for the ID, and the rows of **all** pages, with the saved view, filters, join modes and sorting of the page. Without a matching row the file holds the header row only. With *Show deleted* switched on, the file holds the deleted rows too, without a mark, because it has the shown columns only; this needs `entity:restore`.
- **Joins:** a column of a join is headed *Join name: column*. In the mode *Aggregate* the linked values stand in one cell, separated by a semicolon and a space; in the mode *Rows* every linked entity has a row, as on the page.
- **Language:** headers and values of enumerations are written in the language of the interface, as the page shows them (French and Italian fall back to English for the fixed headers *Name*, *Description* and the like); a header you configured for the column is written as you configured it.
- **Format:** UTF-8 with a byte order mark, comma-separated, one line break per row (CRLF); cells with a comma, a quote or a line break are quoted. A text that starts with `=`, `+`, `-`, `@`, a tab or a carriage return gets a leading apostrophe, so that a spreadsheet does not run it as a formula; a column of numbers stays unchanged. The file is named after the catalog and the date, for example `application-inventory-2026-12-30.csv`.
- **Restricted values:** the file follows the [property visibility](../administration/property-visibility) like the page: a column on a property you may not read is in the file with its header and empty cells. With an [override role](../administration/property-visibility#override-roles) the file holds the values, and the export is recorded in the audit log like a query.
- **Limits:** a file holds at most 50,000 rows and 50 MB. A longer result is cut; the last line says *Truncated after N rows*, and a message names the cut. An export that takes longer than 50 seconds in total is cancelled with a message; narrow the filters or switch the joins to *Aggregate*. Four exports can run at the same time on one instance, a fifth is rejected with the message *Too many exports*, and one person may export 10 times per minute (an [operator can change this](../administration/operations#rate-limits)).
- **Audit:** every export is recorded as `catalog.exported` with the catalog, the number of rows and the language, without the values. If the event cannot be written, no file is sent.

Through the API, `GET /catalogs/{id}/export` takes the parameters of the query (`sort`, `filter`, `filterMode`, `joinMode`, `view`, `includeDeleted`) and `locale` (`de`, `en`, `fr` or `it`; English without it), and no paging. The header `X-OEA-Truncated: true` marks a cut file.

## Filters {#filters}

Filters narrow the table to the entries you need, for example the active applications only. Every reader of a catalog can set filters; they change only your view, not the catalog.

1. Choose *Add filter* above the table.
2. Choose the *Column*: every column of the table, including the columns of the joins (shown as *Join · Column*) and, in a [connection catalog](#connection-catalogs), the columns of the source and the target.
3. Choose the *Operator*. Only the operators that fit the values of the column are offered:

   | Values of the column | Operators |
   |---|---|
   | Text (name, description, text properties) | *equals*, *not equals*, *contains*, *starts with*, *is one of*, *is none of*, *is empty*, *is not empty* |
   | Enum values, such as *Status* | *equals*, *not equals*, *is one of*, *is none of*, *is empty*, *is not empty* |
   | Yes or no | *equals*, *not equals*, *is empty*, *is not empty* |
   | Numbers and dates (also *Created*, *Updated* and *Version*) | *equals*, *not equals*, *greater than*, *less than*, *at least*, *at most*, *is empty*, *is not empty* |

4. Enter or choose the *Value* and choose *Apply*. For *is one of* and *is none of*, choose several enum values, or separate several text values with commas.

Each filter appears as a chip above the table, for example *Status equals active*; the *×* of a chip removes it. The total below the table counts only the entries that pass, and the table starts again at the first page.

- Text comparisons ignore upper and lower case. *not equals* and *is none of* also keep entries without a value.
- Dates compare by day; *Created* and *Updated* use the day in UTC.
- **Join columns:** a filter on a column of a join keeps only the entries with at least one matching linked entity, and the join shows only the matching ones. A join without a filter stays complete.
- **AND or OR:** from two filters on, choose *All filters (AND)* or *Any filter (OR)*. With OR, an entry passes if any filter holds.
- A table has at most 20 filters.
- **The address:** filters are part of the address of the page, like sort and page. Back navigation, a reload or a shared link show the same filtered view. A filter the catalog cannot apply, for example on a column that was removed, is dropped, and the table shows all entries.

### Saved filters

A catalog keeps named filters for quick selection, for example *Active systems only*:

- **Save:** with the filters set, choose *Save filter*, enter a name and, optionally, a description, and choose *Save*. The name must be unique in the catalog, regardless of upper and lower case. A catalog has at most 50 saved filters.
- **Use:** *Saved filters* next to the chips lists them for every reader of the catalog. Choosing one replaces the filters of the table with its conditions and its AND or OR.
- **Not available:** a saved filter on a column the catalog no longer shows is marked *not available* and cannot be chosen. Removing a join also removes the conditions of saved filters on its columns, and a saved filter left without conditions.

Saving filters follows the rules for configuring a catalog. A shared catalog needs the permission to manage catalogs (`catalog:manage`); in your own personal catalog you save them yourself. Without that right, *Save filter* is not offered; create a personal catalog to keep your own filters. Saved filters are recorded in the audit trail.

Through the API, `GET /catalogs/{id}/query` takes one `filter={key}:{operator}[:{value}]` per filter, for example `filter=status:eq:active`, `filter=source.name:contains:CRM` or `filter={joinId}.protocol:in:REST,SOAP`, and `filterMode=or`. The key is the column key of the result, the operator one of `eq`, `neq`, `contains`, `startsWith`, `in`, `notIn`, `isNull`, `isNotNull`, `gt`, `lt`, `gte` and `lte`; an invalid filter answers 400. `POST /catalogs/{id}/filters` saves a filter with `name`, `description`, `logicalOperator` and `expressions` (`attributePath`, `operator`, `value`), and `DELETE /catalogs/{id}/filters/{filterId}` removes it. The columns, joins, saved filters and saved views of a catalog have one `version` together (also the `ETag` of `GET /catalogs/{id}`), and every change of them needs it as `If-Match` (see [the version round trip](../api/#versions)); saving a view in one tab therefore invalidates the version of a second tab. If someone else changed the catalog meanwhile, the dialog or the bar says "Changed by someone else meanwhile" and offers *Reload*; what you entered stays until you reload.

## Views {#views}

A view shows a catalog the way it is needed for a task, for example *Compact view* with only the name and the status of the active applications. It keeps the columns and their order, the filters with *All filters (AND)* or *Any filter (OR)*, the mode of each join and the sort.

- **Choose a view:** *Views* next to the filters lists the views of the catalog for every reader. Choosing one shows its columns and sets its filters, join modes and sort. *All columns* leaves the view and keeps the filters.
- **Change the view:** you can still filter, sort and switch joins. The table keeps the columns of the view, and *(changed)* next to the selection shows that the table differs from the saved view.
- **The default view:** a catalog can mark one view as default. When you open the catalog, it shows the default view, unless the address already holds a view, sort, page, join mode or filter. A shared link therefore always shows what it was shared with.
- **The address:** the view is part of the address, like the filters and the sort.

### Save and manage views

Views follow the rules for configuring a catalog: a shared catalog needs the permission to manage catalogs (`catalog:manage`); in your own personal catalog you save them yourself. Without that right, *Save view* and the dialog *Views* are not offered.

1. Set up the table: filters, sort and join modes.
2. Choose *Save view*. Enter a name and, optionally, a description.
3. Under *Columns of the view*, choose the columns and their order with the arrow buttons. To include columns that the current view hides, choose *All columns* first.
4. Choose *Show this view when the catalog opens* to make it the default, and then *Save*.

The name must be unique in the catalog, regardless of upper and lower case. A catalog has at most 20 views. Filters and a sort on columns you leave out are not saved.

In the dialog *Views*, *Make default* makes another view the default; the previous default loses the mark. The trash button removes a view; if it was the default, the catalog then has none.

A view that names a column, a join or a sort column the catalog no longer has shows as *not available* and cannot be chosen. Removing a join also removes its join modes, filters and sort from the views. Every change of a view is recorded in the audit trail.

Through the API, `POST /catalogs/{id}/views` saves a view with `name`, `description`, `columnOrder` (column keys), `filters` and `filterMode` (as for saved filters), `joinModeOverrides`, `sort` and `isDefault`. `PUT` and `DELETE /catalogs/{id}/views/{viewId}` replace and remove it. `GET /catalogs/{id}/query?view={viewId}` shows the columns of the view; its filters, modes and sort are passed as the usual parameters.

## Configure columns {#configure-columns}

You decide which attributes a catalog shows, in which order and under which header. A shared catalog needs the permission to manage catalogs (`catalog:manage`, role `enterprise-architect`); your own personal catalog you configure yourself.

1. Open the catalog and choose *Configure columns*.
2. The dialog lists every attribute of the entity type: the fields *Name*, *Description*, *External ID*, *Created*, *Updated* and *Version*, and every property assigned to the entity type, also the inherited ones.
3. Per row:
   - *Visible* shows or hides the column. A hidden column stays in the list, so you can show it again later.
   - *Header* replaces the name of the attribute in the table, for example *Operational Status* for *Status*.
   - *Sortable* decides whether readers may sort by the column.
4. Change the order by dragging a row, or with the arrow buttons of a row.
5. Under *Default sort*, choose the column and direction the table is sorted by when nobody chose a sort, or *Name ascending (no default)* to sort by name.
6. Choose *Save*. At least one column must be visible.

A property that is no longer assigned to the entity type shows as *Not available* and is removed when you save. Every change is recorded in the audit trail.

Through the API, `PUT /catalogs/{id}/columns` replaces the list. Each column names a field (`"field": "name"`, `description`, `externalId`, `createdAt`, `updatedAt`, `entityVersion`) or a property (`"propertyDefId": "…"`), with `displayLabel`, `visible`, `sortable` and at most one `defaultSortDirection` (`asc` or `desc`). An empty list restores the default columns.

## Share or delete a catalog {#share-or-delete}

In the header of a catalog you may configure, you find two more actions.

**Share with everyone** turns your personal catalog into a shared one. You need the permission `catalog:manage`. A shared catalog cannot become personal again.

**Delete** removes the catalog with its columns, joins, filters and views, after a confirmation. This cannot be undone. The entities stay. A shared catalog needs `catalog:manage`; your own personal catalog you delete yourself.

A catalog that a [dashboard](./dashboards) shows is not deleted at first. The dialog names the dashboards:

- If you may delete all of them, *Delete catalog and … dashboards* deletes them together with the catalog.
- If you may not delete one of them, remove the catalog from that dashboard first, or ask somebody who may.
- Personal dashboards of other people keep the catalog too. You see only how many there are, not whose they are.

Somebody who has the catalog open sees *Catalog not found* after the deletion.

Through the API, `DELETE /catalogs/{id}` needs the header `If-Match` with the `version` of the catalog. While a dashboard shows it, the answer is 409 `catalog-in-use` with the dashboards in `shownBy`; repeat the request with `deleteDashboard={id}` for each of them, at most 100. `PUT /catalogs/{id}` with `name`, `description` and `"scope": "instance"` shares a personal catalog.

## Joins {#joins}

A join shows related entities next to each entry of the catalog, for example all interfaces of an application. It follows a connection type of the metamodel, such as *Data Flow*. Joins are configured like columns: a shared catalog needs the permission to manage catalogs, your own personal catalog you configure yourself.

1. Open the catalog and choose *Joins*. The dialog lists the joins of the catalog.
2. Choose *Add join* and go through the four steps:
   1. *Connection type*: only connection types that connect the entity type of the catalog are offered.
   2. *Direction*: *Outgoing* follows connections that start at the entry, *Incoming* those that end at it, *Both directions* both; an entity reached in both directions is listed once.
   3. *Target type*: only entity types the connection type allows at its other end.
   4. *Name*, *Default mode* and the columns of the target type, chosen like in [Configure columns](#configure-columns). The name becomes the header above the columns of the join.
3. Choose *Save*. The table shows the join as a group of columns.

*Edit* changes a join, *Remove* removes it. A join whose connection type or target type no longer exists or no longer connects the entity types shows as *Not available* and is left out of the table. A catalog has at most 10 joins. Every change is recorded in the audit trail.

### Compact or rows

Every join has the switch *Compact / Rows* in its header:

- *Compact* shows one row per entry; a cell lists all linked entities, one per line. An entry without linked entities keeps its row with an empty cell.
- *Rows* shows one row per linked entity; the entry repeats. In this mode you can also sort by a column of the join, and the page counts rows.

The switch changes only your view, not the catalog. It is part of the address of the page, like sort and page. With several joins in *Rows*, each combination of their linked entities gets a row of its own. The *Default mode* of a join, or else the default join mode of the catalog, applies when you open the catalog.

Through the API, `POST /catalogs/{id}/joins` adds a join with `name`, `connectionMetatypeId`, `joinDirection` (`outbound`, `inbound`, `both`), `targetMetatypeId`, `targetColumns` (like the columns, without default sort) and `defaultJoinMode` (`rows`, `aggregate` or `null`). `PUT` and `DELETE /catalogs/{id}/joins/{joinId}` change and remove it. The query returns the results of every join in `joinResults` under the ID of the join; `joinMode[{joinId}]=rows` switches a join for one query, and `sort={joinId}.{key}:asc` sorts by a join column in rows mode.

## Connection catalogs {#connection-catalogs}

A catalog can also list connections, for example all data flows between applications. Choose a connection type as *Primary entity type* when you create the catalog; the dialog lists the entity types under *Elements* and the connection types under *Connections*.

- Each connection becomes a row. As long as no columns are configured, the table shows *Source*, *Name* and *Target*: the entity the connection starts at, the connection itself and the entity it ends at.
- *Configure columns* also lists the attributes of the source and the target, for example *Source: Vendor*. Offered are the fields and the properties of the entity types the connection type allows at that end, with their subtypes; a connection type without such a restriction offers every property. An entity at that end without the property shows an empty cell.
- These columns sort like any other column. If the source or target has been deleted, its cells stay empty.
- A join starts at the connection itself, for example from a data flow to the data objects it carries. If no connection type starts or ends at the connection type of the catalog, the dialog *Joins* says so.

Through the API, a column of the source or target carries `"endpoint": "source"` or `"target"`, and its key in the query is `source.{key}` or `target.{key}`, for example `sort=source.name:asc`.
