# Design

## Context

- The portal (S9 `s9-portal-catalogs`, `us-061-portal-dashboards`) has its own operations under `/portal/*` with `portal:read` (owner decision S9: the work API and the portal API stay apart), the controller `io.oea.api.portal.PortalController` and the services `io.oea.app.portal.PortalCatalogs` and `PortalDashboards`, which reuse the work-area services with the reader's principal so that the property visibility (UC-21, REQ-160) applies.
- `portal:read` is held by `portal-reader`, `viewer`, `analyst`, `enterprise-architect` and `solution-architect`. A session with `portal:read` and without `entity:read` is kept in the portal by `portalTarget` in `frontend/src/router/guards.ts`.
- `getPortalEntityDetail` (`GET /portal/entities/{id}`, schema `EntityDetail`) is `x-oea-status: planned` and answers 501. `EntityDetail` (built on `EntityListItem`) is also the answer of the planned `createEntity`, `replaceEntity` and `upsertEntityByExternalId`, so it stays.
- The work area shows an entity in SCR-012 (`EntityDetailsModal.vue`) through `getEntityDetails` (`EntityDetails`: values redacted as in REQ-160, `connectionCounts` per connection metatype and direction) and `listEntityConnections` (one page per connection metatype and direction, `metatypeId` and `direction` required, pages of 1 to 200 with a cursor), both served by `io.oea.app.entitydetails.EntityViews`. `EntityViews.details` lets holders of `entity:restore` read a deleted entity and audits override reads as `property-override-access` with the channel `entity-details`.
- `EntityName.vue` turns "Show details" off when a portal page provides `ENTITY_DETAILS_ENABLED` as `false` (`PortalCatalogPage`, `PortalDashboardPage`). In the portal, entity names in catalog rows, joined entity names and the name column of table widgets are therefore plain text today.
- Owner decisions 2026-12-10: SCR-051 shows what the legacy mockup shows (properties, connections, lineage, history) plus the documentation; entry from portal catalogs, mentions and portal dashboards; embedded OEA diagrams in the documentation are rendered read-only in the portal.

## Goals / Non-Goals

**Goals:** the portal operations for an entity and its connections, the page SCR-051 with the header and the tabs "Overview" and "Connections"; the links from portal catalogs and portal dashboards.

**Non-Goals:**

- the tab "Documentation", mentions as links and embedded diagrams: change `us-071-portal-entity-documentation`, which follows this one and adds its tab to this page;
- the tabs "Lineage" and "History": change 4c `us-071-portal-entity-lineage-history`;
- the mockup's "Export" and "Appears in (n diagrams)": no export in the sprint plan; the list of diagrams belongs to the diagram viewer SCR-052;
- any state other than the current state of the repository; any write operation.

## Decisions

### D0 – Split of change 4

With the owner decision to render embedded OEA diagrams in the portal now, change 4 needs a portal diagram operation and a non-interactive mode of the 2,000-line `DiagramCanvas.vue` on top of the page, the documentation adapter and the mention links. That is more than one implementation pass. Change 4 is therefore cut into `us-071-portal-entity-view` (this change) and 4b `us-071-portal-entity-documentation`, before 4c. The owner's scope is unchanged.

### D1 – Portal operations

Both operations have `x-oea-authorization` `{"access": "permission", "permissions": ["portal:read"]}`, the tag `Portal`, 401, 403 and 429, are read-only and answer the current state of the repository; neither takes a solution or plateau parameter.

| Operation | Path | Parameters | Answer |
|---|---|---|---|
| `getPortalEntityDetail` (planned → implemented) | `GET /portal/entities/{id}` | `EntityDetailsIdParam` | `EntityDetails`; 400, 404 |
| `listPortalEntityConnections` (new) | `GET /portal/entities/{id}/connections` | `EntityDetailsIdParam`, `metatypeId` and `direction` (required), `PageParam`, `PageSizeParam`, `CursorParam` | `EntityConnectionPage`; 400, 404, 422 as `listEntityConnections` |

- **`EntityDetails`, not `EntityDetail`.** The page needs what SCR-012 gets (redacted values, `connectionCounts` to group and page the connections, `source` and `target` of a connection). `EntityDetail` stays for the planned create and replace operations. `EntityDetails` gains the required member `changedAt` (date-time): the time of the current version, from `entity_version_headers` (`entity_id`, `version`). It is the "last change" of the header; the work area gets it too (additive, SCR-012 may ignore it). In the portal `deleted` is always `false` and `deletedAt` `null`.
- **No lifecycle in the header.** An entity of the repository has no lifecycle of its own (`business-objects/entity.md`: "ArchitectureEntities have no standalone lifecycle status"); the mockup's "active" and "v2.5.0" are property values, which the tab "Overview" shows. The header shows name, metatype, version (the entity version) and the last change.
- **Connections as in the work area:** one page per connection metatype and direction, the groups from `connectionCounts`. `EntityConnection` carries no property values, so the connection list has no visibility rule of its own; names of the other ends are not restricted (as in the catalogs).

### D2 – Backend

`io.oea.app.portal.PortalEntities` delegates to `EntityViews` with the reader's principal and fixes the state to the current state of the repository:

- **Deleted entities:** both operations answer 404 for a deleted entity, also for holders of `entity:restore`. `EntityViews` gets a reach parameter for `details` and `connections` (as `Dashboards.Reach`), `PORTAL` admitting no deleted entity; the check comes before any value is read, so no override audit is written for a 404.
- **Visibility:** the values are read with `EntityValueRead` and the reader's `PropertyAccess.Snapshot`, so a value the reader may not read is redacted (`redacted: true`, no value) and connection-scoped values (REQ-127) apply, exactly as in `getEntityDetails` and `queryPortalCatalog`.
- **Audit:** reads are not audited, except a value read through an override role, which is audited as `property-override-access` with the channel `portal-entity-details` (as the portal catalog query audits it).
- `PortalController` implements the operations; the mapping is shared with `EntityDetailsController`, so the answers cannot differ. No migration.

### D3 – Page SCR-051

`frontend/src/features/portal/pages/PortalEntityPage.vue` at `/portal/entities/:id`, providing `ENTITY_DETAILS_ENABLED` as `false` like the other portal pages:

- **Header:** name, metatype (abbreviation as elsewhere), version, last change (`changedAt`, medium date of the locale); for a connection its source and target, each a link to its portal view; "Back" (browser history, or `/portal` when there is none); "Open in App" to SCR-012 only for a person with `entity:read`. No other action.
- **Tab "Overview":** description and the values the reader may read, with labels and values as in SCR-012, read-only; a redacted value is not shown; no "Incomplete" marker.
- **Tab "Connections":** one group per entry of `connectionCounts` (connection type and direction), each loading its first page from `listPortalEntityConnections` and further pages with "Load more" as in SCR-012; the other end links to its portal view.
- **Tabs as an extension point:** the tabs are a list the later changes add to ("Documentation", then "Lineage" and "History").
- **URL:** the selected tab is kept in the query (`tab`).
- **States:** loading, error, and for 404 "This entity does not exist (anymore)." with a link to `/portal`.
- **Entity links:** a new injection key next to `ENTITY_DETAILS_ENABLED` (e.g. `PORTAL_ENTITY_LINK`) makes `EntityName` render a link to `/portal/entities/{id}` instead of the plain name; without the key it behaves as before.

### D4 – Entry points

- **Catalogs:** with `PORTAL_ENTITY_LINK` provided by `PortalCatalogPage.vue`, the name cell and the name of a joined entity in `CatalogTable` link to `/portal/entities/{id}`; the page keeps page and sort in the URL already (S9 D7), so "Back" restores them.
- **Dashboards:** only table widgets carry entity IDs (`CatalogRow.entityId`); KPI, chart and text widgets show no entity. `PortalDashboardPage.vue` provides the key, so the name column of `TableWidget` links to the portal view. A chart grouped by a reference property is not linked.

### D5 – Router

`/portal/entities/:id` is a portal route like `/portal/dashboards/:id`; the operations answer 403 without `portal:read`. A person with `entity:read` and `portal:read` may open it too. Links of the work area are not rewritten.

## Security

- Both operations need `portal:read`; `check_openapi_authorization.py` and its test cover them.
- **Visibility:** values are read with the reader's principal; a value the reader may not read is redacted and never sent; tests prove it with a `role-restricted` and a connection-scoped property, and the presence for a role that may read it.
- **Override audit:** a read through an override role writes one `property-override-access` with the channel `portal-entity-details`; nothing else is audited.
- **Current state only:** no parameter selects a solution or a plateau; a deleted entity answers 404 also for `entity:restore`.
- **Enumeration:** an unknown and a deleted entity answer the same 404.
- **CSP:** the page runs under the portal policy; `test:csp` opens it.

## Risks / Trade-offs

- **Three changes for one screen:** SCR-051 is `implemented` after this change with two tabs; the later changes add theirs. The manual describes what exists at each step.
- **`changedAt` in the work schema:** additive; no client breaks.
