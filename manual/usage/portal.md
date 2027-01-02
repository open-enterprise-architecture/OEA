---
title: Portal
covers:
  screens: [SCR-050, SCR-051, SCR-052, SCR-053]
  stories: [US-060, US-061, US-065, US-071, US-072, US-098, US-127, US-128, US-167, US-168, US-175, US-176, US-181, US-187]
---

# Portal

The portal shows the shared catalogs, the diagrams and the dashboards of the repository read-only. It is meant for people who read the architecture but do not work on it, for example with the role `portal-reader`. Everybody with the permission `portal:read` can open it; the roles `viewer`, `analyst` and `enterprise-architect` have it too.

## Open the portal

- With only `portal:read` (for example the role `portal-reader`), you land on the portal after login. The menu bar shows *Portal* as its only entry; the start page and the catalogs lead to the portal as well.
- With `entity:read`, the menu *Repository* shows *Portal* next to *Catalogs*.

If the portal is empty, the repository may not be [released for the portal](../administration/web-portal); ask an administrator.

The page *Portal* has three sections. *Shared catalogs* lists the **shared catalogs** by name, each with its entity type; personal catalogs never appear in the portal, not even your own. *Diagrams* lists the **diagrams** (see [Diagrams in the portal](#diagrams)). *Dashboards* lists the **dashboards** (see [Dashboards in the portal](#dashboards)). If one list cannot be loaded, the page shows the error in its section and the other sections stay usable.

## The frame of the portal {#frame}

The portal stands in the same frame as the rest of the application (see [the main window](./interface#the-main-window)): the menu bar on top, the explorer on the left, the pages in the [tabs](./interface#tabs) of the work area and the properties panel on the right.

- **Explorer:** with only `portal:read` it shows the portal's own explorer. The tab *Browser* lists the categories *Catalogs*, *Diagrams* and *Dashboards* with their numbers; a catalog expands to its entities, and both diagrams and entities load 50 at a time with **Load more**; and your own personal dashboards carry the badge *Personal*. The tab *Navigation tree* shows the folders of the [navigation tree](./navigation) with the catalogs, diagrams, entities and dashboards you may see: shared dashboards and your own personal ones, never the personal dashboard of another person. A click on a diagram or a dashboard opens it and selects it. The tree follows the changes of others without collapsing the folders you have open. A category without objects is greyed out. The explorer offers no action that changes data.
- **Select and open:** a click on an entity selects it, and the properties panel shows it; the page in the work area stays. A double click, or Enter on the focused name, opens its [entity view](#entity-view) with the tab *Overview* in a new tab beside the page. A catalog, a diagram and a dashboard open with one click and are selected. The same holds for every entity name in the portal: in a catalog, a dashboard, a connection list and the lineage. A right click opens no menu in the portal.
- **Properties panel:** it shows the selected entity with its type, description and the values you may read, or the selected catalog, diagram or dashboard, read-only. It has no input and no action beyond *Open*. A value you may not read is marked, as in the entity view. A selected change of a solution is not available in the portal.
- **Not shown:** the message log needs `entity:read` and does not appear. With `entity:read` you keep the explorer and the panels of the application on the portal pages too.

What the explorer lists is decided by the server for your permissions: the entities of shared catalogs only, never those of a personal catalog or a solution. An entity that only a diagram shows is found in the diagram. A folder shows only if you may see something in it or below it, with the folder name and the display labels of its entries; a folder name is therefore visible to every reader of the portal who may see an entry in that folder, so do not put confidential wording in a folder name.

## Read a catalog

Choose a catalog in the list. It opens with the columns, the default sort and the default join mode its owner configured.

- **Sort:** choose a column header. The first click sorts ascending, the second descending, the third returns to the default order.
- **Page:** the table shows 50 rows per page; the page numbers below the table move between pages.
- **Export:** *Export as CSV* downloads the catalog with all its rows in the sort shown, at most 50,000; the file follows the rules of the [export in the client](./catalogs#export), and the headers and values of enumerations are in the language of the interface.
- **Back:** *Back to the portal* returns to the list.

Sort and page are part of the address, so you can bookmark a sorted page or send it to someone. The portal offers no action that changes the catalog: no columns, joins, filters, views or navigation tree. If a catalog is no longer shared or does not exist, the page says *Catalog not found*.

The portal applies the [property visibility](../administration/property-visibility) like every catalog: a column on a property you may not see stays empty, and a column on a connection-based property shows the value only in the rows of entities connected to your element. With an [override role](../administration/property-visibility#override-roles) you see all values, and the query is recorded in the audit log.

## Live updates {#live}

The pages of the portal follow the changes of other people without a reload, like the corresponding pages in the application: an open catalog reads its current page again and tints new and changed rows for 3 seconds, an open diagram redraws when an entity or connection in it changes, an open dashboard updates its figures, and an open entity view updates its fields, its connections and its documents, so the tab *Documentation* appears when someone starts a document for the entity. If the connection for live updates is lost for more than 10 seconds, the page shows *Live updates are interrupted*. See [Catalogs](./catalogs#live), [Dashboards](./dashboards#live) and [Entity details](./entity-details#live).

The pages of an entity, a shared catalog and a shared dashboard also show the avatars of the other people who have the same object open, those in the application and those in the portal. The portal shows names; a person in the portal sees the same names as a person in the application.

## Entity view {#entity-view}

In a shared catalog, the name of an entity and the name of a joined entity open its **entity view** with a double click, or Enter, and select it with a click (see [the frame of the portal](#frame)); so do the entity names in the table widgets of a dashboard. *Back* returns to where you came from, for example to the catalog page with its sort, or to the portal when you opened the address directly. The address is `/portal/entities/{id}`.

The header shows the name, the entity type, the version and the date of the last change, and for an imported entity the badge *Imported – package name* (see [imported building blocks](./continuum#imported)). For a connection it also shows its source and target as names that select and open like the others. The view has the tabs *Overview* and *Connections*, *Documentation* when the entity has documentation, *History*, and *Lineage* for an element. The selected tab is part of the address:

- **Overview:** the description and the values you may read. A value you may not read is not shown at all; there is no *Incomplete* marker. An entity that uses a prohibited product shows *Product in use is prohibited – migration required* with links to the entity views of these products; see [governance notices](./continuum#governance).
- **Connections:** one group per connection type and direction, for example *Data Flow – outgoing (3)*. Each group shows the first 50 connections; **Load more** adds the next ones. The name at the other end selects with a click and opens its own entity view with a double click.
- **Documentation:** the documentation of the entity, see [Documentation in the portal](#documentation).
- **History:** how the entity changed, see [History in the portal](#history).
- **Lineage:** where the data of an element comes from and goes to, see [Lineage in the portal](#lineage).

The view shows the current state of the repository only and offers no action that changes data. With `entity:read` the header also offers **Open in App**, which opens the entity details of the work area. An entity that was deleted or never existed shows *This entity does not exist (anymore).* with a link back to the portal; this holds also for people who may restore deleted entities.

The visibility rules are the same as for catalogs: a value on a property you may not see is not shown, and a connection-based property shows its value only for entities connected to your element. With an [override role](../administration/property-visibility#override-roles) you see all values, and the read is recorded in the audit log.

## Documentation in the portal {#documentation}

The tab *Documentation* appears when the entity has at least one document, for example its Arc42 documentation; a connection never has one. You read the documentation as the people who write it see it in the work area (see [Entity documentation](./entity-documentation)), but without any action: nothing can be edited, moved, deleted or restored, no document can be started, and there is no list of versions.

- **Documents:** with several documents of the entity, a button per document switches between them. Each shows its chapters as a tree on the left and the selected chapter on the right.
- **Chapter:** the text is rendered with its headings, lists and tables. Mermaid and PlantUML diagrams and the preview of a Draw.io diagram are drawn as in the work area, without an editor and without *Open in Draw.io*; entity names chosen in the labels of a Draw.io diagram show the current names. If the administrator has not configured a PlantUML server, a PlantUML block shows its source with the notice that rendering is not configured.
- **OEA diagrams:** a diagram of the repository that a chapter embeds is drawn read-only in a frame. You can pan and zoom it and fit it to the frame; a click selects nothing and opens no details. A diagram that was deleted, does not exist or is not visible to you shows *Diagram not available*. [Sticky notes](./diagrams#notes) appear when an administrator has [released them](../administration/web-portal). **Open diagram** opens the [page of the diagram](#diagrams) in the portal.
- **References and mentions:** a reference to another chapter selects that chapter. The mention of an entity shows its current name as a link to the [entity view](#entity-view) of that entity in the portal; a mention of a deleted entity shows *[deleted]* without a link.
- **Address:** the tab, the document and the chapter are part of the address (`?tab=documentation&document=…&chapter=…`), so you can bookmark a chapter or send it to someone. If you hold only `portal:read` and open the address of a documentation page of the work area (`/entities/{id}/documentation/{collectionId}`), you are taken to this tab with that document.

The portal shows the current state of the repository only. Documentation that a solution is still revising is not shown, and the portal does not name the solutions that revise a document. The [property visibility](../administration/property-visibility) applies to the values on the shapes of a diagram: a value you may not read is not drawn.

## History in the portal {#history}

The tab *History* exists for every entity, a connection included. It shows the change history as the work area does (see [Change history](./change-history)), but read-only: the versions with time, person and the fields they changed, newest first, 50 per page with **Load more**.

- **Filters:** *Person* and the days *From* and *To* narrow the list. A start after the end is refused in the field and not sent.
- **Details:** *Show changes* of a version expands its changes with the old and the new value; *Show complete state vN* lists all values at that version.
- **Compare:** *Compare* lets you tick two versions and shows the net difference between them.
- **Restored versions:** a version that restored an earlier one shows *Restored from vN* with its reason, or *Partially restored from vN (fields)*, as text.
- **No restore:** there is no *Restore this version* and no *Partially restore*, and the notice about open issues of solutions is not shown. The portal names no solution.
- **Persons:** the list names the persons who changed the entity.

A field you may not read is listed as *Restricted* without value, or left out when the roles of your account hide it, as in the work area. A value read through an [override role](../administration/property-visibility#override-roles) is recorded in the audit log. The tab, the filters and the expanded version are part of the address (`?tab=history&actor=…&from=YYYY-MM-DD&to=YYYY-MM-DD&version=…`); a value that is not valid is ignored. With only `portal:read`, the address of the history page of the work area (`/entities/{id}/history`) takes you to this tab, without its period filter.

## Lineage in the portal {#lineage}

The tab *Lineage* exists for an element, not for a connection. It draws the data lineage starting at the entity as a graph (see [Data lineage](./data-lineage)): the systems and tasks reached over the data flows, the flows named by the data objects they carry, with origins, sinks and cycles marked.

- **Direction:** *Downstream*, *Upstream*, *Both* (the default) or *Impact*.
- **Depth:** a whole number from 1 to 100 (default 50); another value is refused in the field and not sent.
- **Graph:** you can pan, zoom and fit the graph to the frame with *Fit view*. A node is no button: its name selects the entity with a click and opens its entity view with a double click, and so does the name on a flow. If the lineage has more than 500 nodes, the rest is listed in a table below.
- **Notices:** *No lineage for this entity* when no data flow starts or ends there, *The data lineage is not configured* while an administrator has not set the lineage model, and a notice when the lineage is cut at 5,000 nodes or 10,000 edges or contains a cycle.
- **Not offered:** there is no start search, no type filter, no data object choice, no *Show details* and no *Show lineage from here*.

The direction and the depth are part of the address (`?tab=lineage&direction=…&depth=…`). With only `portal:read`, the lineage page of the work area with a start (`/lineage?start={id}`) takes you to this tab with its direction and depth. The "Transformation type" of a data output association follows the property visibility; a value read through an override role is recorded in the audit log.

## Diagrams

The section *Diagrams* lists the diagrams of the repository by name, each with its description and viewpoint, 50 at a time with **Load more**. Without any diagram it says *No diagrams yet.*

Choose a diagram to open its read-only view:

- **Look around:** drag the empty canvas to pan, and use the buttons to zoom and to fit the diagram to the page. Nothing can be moved, changed or removed.
- **Select:** a click on a shape or a connection shows it in the properties panel, for example the *Transformation type* of a data output association. A click on the empty canvas shows the diagram itself.
- **Open:** a double click, or Enter on the focused shape or connection, opens its [entity view](#entity-view) in a new tab.
- **People and roles:** lanes and tasks show their organizational unit, roles and responsible person as in the application; the full name appears as a tooltip.
- **More connections:** a circle with a number on a connection says that it has further connections of its own. A double click on the circle, or Enter, lists them beside the diagram; choose the types with the buttons above the list.
- **Notes:** sticky notes appear only when an administrator has [released them](../administration/web-portal). Comments never appear in the portal.

If the diagram does not exist, was deleted or the repository is not released, the page says *Diagram not found*.

If you hold only `portal:read` and open the address of a diagram of the work area (`/diagrams` or `/diagrams/{id}`), you are taken to the portal, or to the same diagram in the portal.

## Dashboards

The section *Dashboards* lists, ordered by name, the **shared dashboards** and your **own personal dashboards**, each with its number of widgets; personal ones carry the badge *Personal*. A personal dashboard of another person never appears, not even for administrators; they read it in the work area (see [Dashboards](./dashboards)). Without any dashboard the section says *No dashboards yet.*

Choose a dashboard to open its read-only view:

- The widgets sit where their owner placed them in the 12-column grid. There is no *Edit*, *Add widget* or *Delete*, and no drag handle or resize handle; the portal changes nothing.
- The widgets show the same data as in the work area, computed with your permissions and the [property visibility](../administration/property-visibility): a KPI over a property you may not read for every entity says so instead of showing a value, and a widget that cannot be computed (for example because its catalog is gone) shows its message while the others render normally.
- A table widget pages through *Page x of y*. The entity names in its name column select with a click and open the [entity view](#entity-view) with a double click.
- The page shows the time of the data (*Data as of …*). **Refresh** reads the data again; the page does not update on its own.
- *Back to the portal* returns to the list. If the dashboard does not exist or is not visible to you, the page says *Dashboard not found*.

If you hold only `portal:read` and open the address of a dashboard of the work area (`/dashboards` or `/dashboards/{id}`), you are taken to the portal, or to the same dashboard in the portal.

## Through the API

- `GET /portal/catalogs` lists the shared catalogs, ordered by name.
- `GET /portal/catalogs/{id}/query` returns one page of a shared catalog with `page`, `pageSize` (at most 200) and `sort` (`{column}:{asc|desc}`), the same result as `GET /catalogs/{id}/query` without filters, join mode overrides or views.
- The next page can be read with `cursor` (the `nextCursor` of the previous page) and `page` + 1, and a query above the time limit answers 503 `query-timeout`, as in the catalog query (see [Catalogs](./catalogs#browse)). A cursor of the catalog query is not valid in the portal. Columns on properties you may not see are empty, as in the catalog query.

Both need `portal:read`. A personal catalog answers 404, an invalid parameter 400 with the parameter in `invalidFields`.

- `GET /portal/tree` returns the navigation tree as the portal shows it: `root` is the root folder with its `folders` and the `items` of each folder (`type` `catalog`, `entity`, `diagram` or `dashboard`, with `catalogId`, `entityId`, `diagramId` or `dashboardId` and the `name`, the display label if there is one), or `null` when you may see nothing. Only catalogs that are shared, entities listed by a shared catalog, diagrams that are not deleted, and shared dashboards and the caller's own personal ones appear (the personal dashboard of another person never does, also for an administrator); a folder without visible content is left out. The answer has no `sortOrder`, no `version` and no counts.
- `GET /portal/catalogs/{id}/entities` returns one page of the entities of a shared catalog (`id` and `name`, ordered by name ignoring case, then by ID) with `page` (from 0) and `pageSize` (1 to 200, default 50). A personal or unknown catalog answers 404, an ID that is no UUID or an invalid page 400.

Both need `portal:read` and record no audit event.

The dashboards of the portal need `portal:read` only:

- `GET /portal/dashboards` lists the shared dashboards and your own personal ones, ordered by name, each with `canEdit: false`.
- `GET /portal/dashboards/{id}` returns the configuration (widgets, titles, settings and grid positions), `GET /portal/dashboards/{id}/data` the data of all widgets, and `GET /portal/dashboards/{id}/widgets/{widgetId}/data?page=` another page of a table widget (from 0; a negative page answers 400). The answers have the shape of the work-area reads (see [Dashboards](./dashboards#api)), the configuration always with `canEdit: false` and without an `ETag`. A table widget that exceeds the time limit of its catalog query answers 503 `query-timeout`.
- Another person's personal dashboard and an unknown dashboard or widget answer 404, also for administrators. Service accounts answer 403.

The entity view reads these operations, all with `portal:read` only:

- `GET /portal/entities/{id}` returns the entity of the current state: name, type, version, `changedAt` (the time of the current version), description, the values you may read (others are marked `redacted` without a value) and the number of connections per connection type and direction. An unknown or deleted entity answers 404, also for holders of `entity:restore`; an ID below 1 answers 400.
- `GET /portal/entities/{id}/connections` returns one page of the connections of one connection type (`metatypeId`) and direction (`direction`: `outgoing` or `incoming`), both required, with `page`, `pageSize` (1 to 200, default 50) and `cursor`, as `GET /entities/{id}/connections` does. A type that is no connection type answers 422, a missing parameter or an invalid page 400.
- `GET /portal/entities/{id}/documentation` lists the documents of the entity (`locale` is one of `de`, `en`, `fr`, `it`, else 400); `offered` is always empty. `GET /portal/entities/{id}/documentation/{collectionId}` returns the document with its chapters as a flat list, `availableTemplates` and `revisedIn` always empty, and `GET /portal/entities/{id}/documentation/{collectionId}/chapters/{chapterId}` returns a chapter with its Markdown. None of the answers has an `ETag`; an unknown or deleted entity, an unknown document and a chapter of another document answer 404.
- `POST /portal/entity-names` resolves the names of mentioned entities in the repository (1 to 200 entity and delta IDs together, an entity ID from 1 to 2147483647, else 400), as `POST /views/entities/names` without `solutionId`. Only active entities and deltas that have gone live are answered.
- `GET /portal/diagrams` lists the diagrams by name with `id`, `name`, `description` and `viewpointName`, in pages (`page` from 0, `pageSize` 1 to 200, default 50; another value answers 400).
- `GET /portal/diagrams/{id}` returns the view of a diagram of the repository, as `GET /views/diagrams/{id}` with your property visibility (the shape's `collection` is `false` for a value you may not read) and without an `ETag`; an unknown or deleted diagram answers 404, an ID that is no UUID 400.
- `GET /rendering/capabilities` and `POST /rendering/plantuml` accept `portal:read` as well as `entity:read`; their limits (a PlantUML source of 1 to 100,000 characters) and outbound controls are the same.
- `GET /portal/entities/{id}/history` returns the versions as `GET /entities/{id}/history` does, with the same filters (`from`, `to`, `actorId`), paging (`pageSize` 1 to 200) and cursor, and with `openIssues` always empty. `GET /portal/entities/{id}/versions/{version}` returns the complete state of a version and `GET /portal/entities/{id}/diff?from=&to=` the net difference of two versions (`from` from 1 and before `to`, else 400 naming `from`; a version that does not exist answers 404). A value that you can read only through an override role is recorded as `property-override-access` with the channel `portal-history`.
- `GET /portal/entities/{id}/lineage` returns the lineage from an element with `direction` (`upstream`, `downstream`, `both` by default or `impact`) and `maxDepth` (1 to 100, default 50), at most 5,000 nodes and 10,000 edges. A connection answers 422 naming `id`, an incomplete lineage model 422 naming `lineageModel`, a direction or depth that is not valid 400. A value read through an override role is recorded with the channel `portal-lineage`.
- All of these answer 404 for an unknown or deleted entity, also for holders of `entity:restore`, 400 for an entity ID below 1 and 403 without `portal:read`; `entity:read` alone does not open them.
