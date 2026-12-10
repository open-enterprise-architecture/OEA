# Design

## Context

- **SCR-051 so far:** `us-071-portal-entity-view` and `us-071-portal-entity-documentation` built SCR-051 at `/portal/entities/:id` with the tabs "Overview", "Connections" and "Documentation".
  - `PortalEntities` reads the current state for `portal:read`. A deleted or unknown entity answers 404 to everyone, checked through `EntityViews.visible(…, Reach.PORTAL)` before any value is read, so that a 404 audits nothing.
  - `portalTarget(path, me)` in `router/guards.ts` sends readers without `entity:read` from work-area paths to the portal. It sees the path only, not the query.
  - `PORTAL_ENTITY_LINK` makes `EntityName` a link to `/portal/entities/{id}` without a context menu, so "Show details", "Show lineage" and the extra entries of callers disappear.
- **History in the work area:** `getEntityHistory`, `getEntityVersion` and `compareEntityVersions` (`entity:read`) call `EntityHistory.read`, `EntityVersions.state` and `EntityVersions.compare` with the reader's principal.
  - They apply the restricted fields and the history visibility (`HistoryAccess`).
  - They read the history of a deleted entity too: `EntityHistoryStore.entity` finds every row, deleted or not.
  - `EntityVersions` audits override reads with the channel `history`, a literal in `auditOverride`. `EntityHistory.read` reads no value and audits nothing.
  - `openIssues` (US-153 AC5), which name the solutions that block the entity, is not part of `EntityHistory.Page`: `EntityHistoryController` adds it from `EntityBlocks.open`.
  - The path parameter is `EntityIdParam` without a minimum, so ID 0 answers 404 in the work area.
  - `EntityHistoryPage.vue` (SCR-026, 505 lines) holds the back link (query `from`, a path), the title, the session check, the timeline, filters, paging, diff, state, compare, restore and partial restore, and calls `features/entity/api/history.ts`. Person names are plain text; `currentVersion` is used only for the restore actions. The filters are not kept in the URL.
- **Lineage in the work area:** `queryLineage` (`POST /views/lineage/query`, `entity:read`) calls `Lineages.query` with the reader's principal.
  - It answers 404 for an unknown or deleted start, then 422 naming `startEntityId` for a connection, then 422 `LINEAGE_MODEL_INCOMPLETE` naming `lineageModel`.
  - It audits override reads of the transformation type with the literal channel `lineage`.
  - It is a `POST` only because the metatype filter can be long.
  - `LineagePage.vue` (SCR-023) holds the start search, direction, depth, metatype filter and data object choice, and keeps them in the URL (`start`, `direction`, `depth`, `metatypes`, `dataObject`).
  - `LineageView.vue`, used by SCR-023 and the tab "Lineage" of the details modal, calls `queryLineage` from `features/lineage/api/lineage.ts`, shows the notices (with a "Configure" link for `metamodel:write`) and draws `LineageGraph.vue` and the table of the nodes beyond 500. Nodes are buttons that are selected by a click or Enter; the names in nodes, edge labels and the table are `EntityName`s whose menus offer "Show details" and "Show lineage from here".
- **Rate limit:** there is no lineage-specific limit. Every request of a principal counts against the per-principal request limit (`oea.web.rate-limit.requests-per-minute`, default 600) and is answered 429 above it.
- **Owner decisions 2026-12-10:**
  - The tab "History" is like SCR-026 without actions.
  - The tab "Lineage" is a graph with direction and depth, and its nodes link to the portal view.

## Goals / Non-Goals

**Goals:** the tabs "History" and "Lineage" of SCR-051 and their portal operations.

**Non-Goals:**

- restore, partial restore and restore preview in the portal;
- the open issues of solutions in the portal;
- the type filter, the data object choice and "Show lineage from here" in the portal;
- a standalone portal lineage page;
- any change to the work-area operations, SCR-023 or SCR-026 beyond the extraction of shared components (D3, D4).

## Decisions

### D1 – Portal operations

Every operation has:

- the tag `Portal` and the responses 400, 401, 403, 404 and 429;
- `{"access": "permission", "permissions": ["portal:read"]}`;
- the path parameter `EntityDetailsIdParam` (minimum 1, as the other portal entity operations), so an ID below 1 answers 400;
- read-only behavior on the current state of the repository; a deleted or unknown entity answers 404, also for holders of `entity:restore`.

| Operation | Path | Parameters | Answer |
|---|---|---|---|
| `getPortalEntityHistory` | `GET /portal/entities/{id}/history` | as `getEntityHistory`: `from`, `to`, `actorId` (minimum 1), `PageParam`, `PageSizeParam` (1–200), `CursorParam` | `EntityHistoryResponse` with `openIssues` always empty |
| `getPortalEntityVersion` | `GET /portal/entities/{id}/versions/{version}` | `version` minimum 1 | `EntityVersionState` |
| `comparePortalEntityVersions` | `GET /portal/entities/{id}/diff` | `from`, `to` required, as `compareEntityVersions` | `EntityVersionDiff` |
| `queryPortalLineage` | `GET /portal/entities/{id}/lineage` | `direction` (`LineageDirection`, default `both`), `maxDepth` (1–100, default 50) | `LineageResult`; also 422 |

Alternatives considered:

- **A permission check that also admits `portal:read` on the work operations,** as for rendering in 4b. Rejected: these operations return repository data, and the S9 rule keeps the work API and the portal API apart for repository reads.
- **The portal lineage as a `POST` with a body `PortalLineageQuery`.** Rejected: the work-area query is a `POST` only for its long metatype filter, which the portal does not have; two scalar query parameters fit a `GET` like every other portal entity read, and no request schema with `additionalProperties` is needed.
- **The portal lineage takes `startEntityId`.** Rejected: the entity is part of the path, consistent with the other portal entity operations. For a connection the 422 therefore names `id`, not `startEntityId`.

`openIssues` stays a required field and is answered empty, so the schema is shared. The solution names of open issues are not shown to portal readers, as `revisedIn` in 4b. `currentVersion` is kept because the shared schema requires it; it is the version the header of SCR-051 already shows.

### D2 – Backend

- **Active check first:** for the history, a version and a diff, `PortalEntities` calls `EntityViews.visible(principal, id, Reach.PORTAL)` before the history service, so a deleted entity answers 404 and no override read is audited. The lineage relies on `Lineages.query`, which answers 404 for an unknown or deleted start before anything is read.
- **History:** `PortalEntities` then calls `EntityHistory.read` with the reader's principal. The portal never calls `EntityBlocks`, so `openIssues` is answered as an empty list. The mapping of `EntityHistory.Page` (without the open issues) is shared with `EntityHistoryController`, e.g. in `io.oea.api` as `EntityViewMapper`.
- **Versions:** `EntityVersions.state` and `compare` take the audit channel as a parameter. The work controller passes `history`, the portal passes `portal-history`. The mappings are shared.
- **Lineage:** a new `io.oea.app.portal.PortalLineage` builds a `Lineages.Query` from the entity ID, the direction and the depth, without metatypes and data object, and calls `Lineages.query` with the reader's principal and the channel `portal-lineage`. The channel becomes a parameter of `Lineages.query`, so the work path passes `lineage`. A 422 `START_IS_CONNECTION` is answered naming `id` instead of `startEntityId`; the other errors map as in `LineageController`.
- **Controller:** `PortalController` implements the four operations. There is no migration.
- **Audit catalog:** the channels `portal-history` (target the entity, `page` 0) and `portal-lineage` (target the start entity, `page` 0) are added to `property-override-access`.

### D3 – Tab "History"

- **Shared component:** the timeline, filters, paging, diff, state and compare of `EntityHistoryPage.vue` move into a new `features/entity/components/EntityHistoryView.vue`. It takes the entity ID, a `HistoryReader` (an object with `history`, `version` and `compare` functions), an `actions` flag and the filter and expanded-version state as a `v-model`.
  - The back link (query `from` of SCR-026), the title and the session check stay in `EntityHistoryPage.vue`; the component reads no route.
  - SCR-026 passes the work-area reader, `actions: true` and its restore dialogs, and stays unchanged in behavior, its URL included.
  - The portal passes a reader over the portal operations and `actions: false`. Then "Restore this version", "Partially restore" and the open issues notice are not rendered.
- **Restore markers:** "Restored from vN" with its reason and "Partially restored from vN" with its fields are shown in both.
- **Person names:** plain text, as on SCR-026.
- **URL state:** the portal page keeps the tab, the filters and the expanded version in the URL (`tab=history`, `from` and `to` as dates `YYYY-MM-DD`, `actor`, `version`) and restores them from it. An invalid value (not a date, not a positive integer) is ignored. Switching to another tab removes these parameters, as the tab "Documentation" removes `document` and `chapter`.
- **Visibility:** the tab "History" exists for every entity, also for a connection.

### D4 – Tab "Lineage"

- **Injectable loader:** `LineageView.vue` gets an optional loader `(start, direction, depth) => Promise<Outcome<LineageResult>>` and a `portal` flag; without them it calls `queryLineage` as before.
  - The menus with "Show details" and "Show lineage from here" disappear through `PORTAL_ENTITY_LINK`, which `PortalEntityPage.vue` already provides.
  - With the flag set, a node is no button and has no selection: the name in it is the link to `/portal/entities/{id}`, reached by Tab and opened by a click or Enter, so no interactive element is nested in another. The edge labels and the names in the table beyond 500 nodes link to the portal view of the connection or entity. The "Configure" link of the incomplete-model notice is not shown.
  - The type filter and the data object choice live in `LineagePage.vue`, which the portal does not use.
  - SCR-023 and the details modal pass nothing and are unchanged.
- **Controls:** the tab offers the direction (`downstream`, `upstream`, `both`, `impact`, default `both`) and the depth (1–100, default 50; 0 and 101 are refused in the field and not sent) as on SCR-023. Both are kept in the URL (`tab=lineage`, `direction`, `depth`) and removed on a switch to another tab.
- **Empty and error states:**
  - no node: "No lineage for this entity";
  - 422 `LINEAGE_MODEL_INCOMPLETE`: "The data lineage is not configured";
  - 429: the existing rate-limit message.
- **Visibility:** the tab exists for an element, not for a connection. Whether the lineage model fits is known only from the query, so the tab is shown even for an element that has no data flows.

### D5 – Router

`portalTarget` takes the query of the route as well (the guard passes `to.path` and `to.query`, the session watch the current route's). It additionally sends a reader without `entity:read` (and with `portal:read`):

- from `/entities/{id}/history` (ID 1 or more) to `/portal/entities/{id}?tab=history`; the query of SCR-026, in particular its back link `from`, is not carried over, because `from` is a date filter in the portal;
- from `/lineage?start={id}` (ID 1 or more) to `/portal/entities/{id}?tab=lineage`, with `direction` and `depth` when given; `metatypes` and `dataObject` are dropped.

A `/lineage` without a valid `start` keeps the existing behavior. A reader with `entity:read` stays in the work area.

## Risks / Trade-offs

- **Shared history component:** the extraction from `EntityHistoryPage.vue` could change SCR-026. Mitigation: the existing SCR-026 tests and story pass unchanged.
- **Override-read audit:** a channel parameter on `EntityVersions` and `Lineages` touches two audited paths. Mitigation: the existing tests assert the channels `history` and `lineage` unchanged.
- **Lineage load:** an expensive query can be started by every portal reader. It is bounded like `queryLineage` by the depth and the limits of 5000 nodes and 10000 edges, and counts against the general per-principal request limit; there is no lineage-specific rate limit, as in the work area.

## Assumptions

- **No open issues in the portal (A1):** the portal history leaves out the open issues, because they name active solutions, which portal readers do not see (as `revisedIn` in 4b).
- **Names of persons (A2):** the portal history shows the names of the persons who changed an entity. The owner chose "like SCR-026 without actions", and SCR-026 shows the persons.
- **Past states (A3):** a version state and a diff show the values of that version, including the names of entities referenced then that are deleted now, as on SCR-026. Only the entity whose history is read must be active.
