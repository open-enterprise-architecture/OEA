---
title: Portal
covers:
  screens: [SCR-050, SCR-051, SCR-053]
  stories: [US-060, US-061, US-071, US-072, US-127, US-128]
---

# Portal

The portal shows the shared catalogs and the dashboards of the repository read-only. It is meant for people who read the architecture but do not work on it, for example with the role `portal-reader`. Everybody with the permission `portal:read` can open it; the roles `viewer`, `analyst` and `enterprise-architect` have it too.

## Open the portal

- With only `portal:read` (for example the role `portal-reader`), you land on the portal after login. The header shows *Portal* as its only entry; the start page and the catalogs lead to the portal as well.
- With `entity:read`, the header shows *Portal* next to *Catalogs*.

The page *Portal* has two sections. *Shared catalogs* lists the **shared catalogs** by name, each with its entity type; personal catalogs never appear in the portal, not even your own. *Dashboards* lists the **dashboards** (see [Dashboards in the portal](#dashboards)). If one list cannot be loaded, the page shows the error in its section and the other section stays usable.

## Read a catalog

Choose a catalog in the list. It opens with the columns, the default sort and the default join mode its owner configured.

- **Sort:** choose a column header. The first click sorts ascending, the second descending, the third returns to the default order.
- **Page:** the table shows 50 rows per page; the page numbers below the table move between pages.
- **Back:** *Back to the portal* returns to the list.

Sort and page are part of the address, so you can bookmark a sorted page or send it to someone. The portal offers no action that changes the catalog: no columns, joins, filters, views or navigation tree. If a catalog is no longer shared or does not exist, the page says *Catalog not found*.

The portal applies the [property visibility](../administration/property-visibility) like every catalog: a column on a property you may not see stays empty, and a column on a connection-based property shows the value only in the rows of entities connected to your element. With an [override role](../administration/property-visibility#override-roles) you see all values, and the query is recorded in the audit log.

## Entity view {#entity-view}

In a shared catalog, the name of an entity and the name of a joined entity link to its **entity view**; so do the entity names in the table widgets of a dashboard. *Back* returns to where you came from, for example to the catalog page with its sort, or to the portal when you opened the address directly. The address is `/portal/entities/{id}`.

The header shows the name, the entity type, the version and the date of the last change. For a connection it also shows its source and target as links. The view has the tabs *Overview* and *Connections*, and *Documentation* when the entity has documentation. The selected tab is part of the address:

- **Overview:** the description and the values you may read. A value you may not read is not shown at all; there is no *Incomplete* marker.
- **Connections:** one group per connection type and direction, for example *Data Flow – outgoing (3)*. Each group shows the first 50 connections; **Load more** adds the next ones. The name at the other end links to its own entity view.
- **Documentation:** the documentation of the entity, see [Documentation in the portal](#documentation).

The view shows the current state of the repository only and offers no action that changes data. With `entity:read` the header also offers **Open in App**, which opens the entity details of the work area. An entity that was deleted or never existed shows *This entity does not exist (anymore).* with a link back to the portal; this holds also for people who may restore deleted entities. The tabs for lineage and history follow in later releases.

The visibility rules are the same as for catalogs: a value on a property you may not see is not shown, and a connection-based property shows its value only for entities connected to your element. With an [override role](../administration/property-visibility#override-roles) you see all values, and the read is recorded in the audit log.

## Documentation in the portal {#documentation}

The tab *Documentation* appears when the entity has at least one document, for example its Arc42 documentation; a connection never has one. You read the documentation as the people who write it see it in the work area (see [Entity documentation](./entity-documentation)), but without any action: nothing can be edited, moved, deleted or restored, no document can be started, and there is no list of versions.

- **Documents:** with several documents of the entity, a button per document switches between them. Each shows its chapters as a tree on the left and the selected chapter on the right.
- **Chapter:** the text is rendered with its headings, lists and tables. Mermaid and PlantUML diagrams and the preview of a Draw.io diagram are drawn as in the work area, without an editor and without *Open in Draw.io*. If the administrator has not configured a PlantUML server, a PlantUML block shows its source with the notice that rendering is not configured.
- **OEA diagrams:** a diagram of the repository that a chapter embeds is drawn read-only in a frame. You can pan and zoom it and fit it to the frame; a click selects nothing and opens no details. A diagram that was deleted, does not exist or is not visible to you shows *Diagram not available*. The portal has no page of its own for a diagram yet, so the block has no *Open diagram* link.
- **References and mentions:** a reference to another chapter selects that chapter. The mention of an entity shows its current name as a link to the [entity view](#entity-view) of that entity in the portal; a mention of a deleted entity shows *[deleted]* without a link.
- **Address:** the tab, the document and the chapter are part of the address (`?tab=documentation&document=…&chapter=…`), so you can bookmark a chapter or send it to someone. If you hold only `portal:read` and open the address of a documentation page of the work area (`/entities/{id}/documentation/{collectionId}`), you are taken to this tab with that document.

The portal shows the current state of the repository only. Documentation that a solution is still revising is not shown, and the portal does not name the solutions that revise a document. The [property visibility](../administration/property-visibility) applies to the values on the shapes of an embedded diagram: a value you may not read is not drawn.

## Dashboards

The section *Dashboards* lists, ordered by name, the **shared dashboards** and your **own personal dashboards**, each with its number of widgets; personal ones carry the badge *Personal*. A personal dashboard of another person never appears, not even for administrators; they read it in the work area (see [Dashboards](./dashboards)). Without any dashboard the section says *No dashboards yet.*

Choose a dashboard to open its read-only view:

- The widgets sit where their owner placed them in the 12-column grid. There is no *Edit*, *Add widget* or *Delete*, and no drag handle or resize handle; the portal changes nothing.
- The widgets show the same data as in the work area, computed with your permissions and the [property visibility](../administration/property-visibility): a KPI over a property you may not read for every entity says so instead of showing a value, and a widget that cannot be computed (for example because its catalog is gone) shows its message while the others render normally.
- A table widget pages through *Page x of y*. The entity names in its name column link to the [entity view](#entity-view).
- The page shows the time of the data (*Data as of …*). **Refresh** reads the data again; the page does not update on its own.
- *Back to the portal* returns to the list. If the dashboard does not exist or is not visible to you, the page says *Dashboard not found*.

If you hold only `portal:read` and open the address of a dashboard of the work area (`/dashboards` or `/dashboards/{id}`), you are taken to the portal, or to the same dashboard in the portal.

## Through the API

- `GET /portal/catalogs` lists the shared catalogs, ordered by name.
- `GET /portal/catalogs/{id}/query` returns one page of a shared catalog with `page`, `pageSize` (at most 200) and `sort` (`{column}:{asc|desc}`), the same result as `GET /catalogs/{id}/query` without filters, join mode overrides or views.
- The next page can be read with `cursor` (the `nextCursor` of the previous page) and `page` + 1, and a query above the time limit answers 503 `query-timeout`, as in the catalog query (see [Catalogs](./catalogs#browse)). A cursor of the catalog query is not valid in the portal. Columns on properties you may not see are empty, as in the catalog query.

Both need `portal:read`. A personal catalog answers 404, an invalid parameter 400 with the parameter in `invalidFields`.

The dashboards of the portal need `portal:read` only:

- `GET /portal/dashboards` lists the shared dashboards and your own personal ones, ordered by name, each with `canEdit: false`.
- `GET /portal/dashboards/{id}` returns the configuration (widgets, titles, settings and grid positions), `GET /portal/dashboards/{id}/data` the data of all widgets, and `GET /portal/dashboards/{id}/widgets/{widgetId}/data?page=` another page of a table widget (from 0; a negative page answers 400). The answers have the shape of the work-area reads (see [Dashboards](./dashboards#api)), the configuration always with `canEdit: false` and without an `ETag`. A table widget that exceeds the time limit of its catalog query answers 503 `query-timeout`.
- Another person's personal dashboard and an unknown dashboard or widget answer 404, also for administrators. Service accounts answer 403.

The entity view reads these operations, all with `portal:read` only:

- `GET /portal/entities/{id}` returns the entity of the current state: name, type, version, `changedAt` (the time of the current version), description, the values you may read (others are marked `redacted` without a value) and the number of connections per connection type and direction. An unknown or deleted entity answers 404, also for holders of `entity:restore`; an ID below 1 answers 400.
- `GET /portal/entities/{id}/connections` returns one page of the connections of one connection type (`metatypeId`) and direction (`direction`: `outgoing` or `incoming`), both required, with `page`, `pageSize` (1 to 200, default 50) and `cursor`, as `GET /entities/{id}/connections` does. A type that is no connection type answers 422, a missing parameter or an invalid page 400.
- `GET /portal/entities/{id}/documentation` lists the documents of the entity (`locale` is one of `de`, `en`, `fr`, `it`, else 400); `offered` is always empty. `GET /portal/entities/{id}/documentation/{collectionId}` returns the document with its chapters as a flat list, `availableTemplates` and `revisedIn` always empty, and `GET /portal/entities/{id}/documentation/{collectionId}/chapters/{chapterId}` returns a chapter with its Markdown. None of the answers has an `ETag`; an unknown or deleted entity, an unknown document and a chapter of another document answer 404.
- `POST /portal/entity-names` resolves the names of mentioned entities in the repository (1 to 200 entity and delta IDs together, an entity ID from 1 to 2147483647, else 400), as `POST /views/entities/names` without `solutionId`. Only active entities and deltas that have gone live are answered.
- `GET /portal/diagrams/{id}` returns the view of a diagram of the repository, as `GET /views/diagrams/{id}` with your property visibility (the shape's `collection` is `false` for a value you may not read) and without an `ETag`; an unknown or deleted diagram answers 404, an ID that is no UUID 400.
- `GET /rendering/capabilities` and `POST /rendering/plantuml` accept `portal:read` as well as `entity:read`; their limits (a PlantUML source of 1 to 100,000 characters) and outbound controls are the same.
