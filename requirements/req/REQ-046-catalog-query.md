---
id: REQ-046
title: Execute a catalog query (live data)
type: functional
priority: must
status: realized
version: 0.8.1
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-06
  business_objects:
    - catalog
    - metamodel-configuration
  business_rules: []
  stakeholders:
    - SH-01
    - SH-02
    - SH-03
    - SH-04
    - SH-05
    - SH-06
    - SH-07
  concept:
    - concept/20-entities/06-core-entity-types.md
  adrs:
    - ADR-013
    - ADR-019
    - ADR-032
    - ADR-044
supersedes: []
superseded_by: []
---

# REQ-046: Execute a catalog query (live data)

## Statement

On demand, the system MUST execute a live query against the architecture repository for a [Catalog](../../business-objects/catalog.md) and return the entities of the `primaryEntityType` as a paginated list. For each entity, the values of the configured `columns` (attributes) as well as the results of all `joinDefinitions` MUST be included. Depending on the active `joinMode`, join results MUST be presented either as row expansion (`rows`) or as an aggregated entry (`aggregate`). Active filters (SavedFilter or ad hoc filter) MUST be applicable to the primary entity and to join results.

## Rationale

The catalog is a stored query configuration; the actual value arises only when the system delivers live data. The results must always reflect the current state of the repository, not a cached snapshot. Supporting both join modes (`rows` / `aggregate`) directly in the query endpoint is necessary so that the frontend can do without its own aggregation logic.

## Context

The query logic is a **read-only** operation on the entity repository. The catalog endpoint is a query endpoint, not a mutation endpoint. The repository contains entities from the aggregated current state (all `implemented` solutions in project mode) or from the current plateau (in plateau mode). Join traversal uses the stored connection instances in the repository.

## Type-Specific Fields

### For type=functional

**Inputs (query parameters)**:

| Parameter | Type | Optional | Description |
|---|---|---|---|
| page | integer | optional | Page (0-based), default: 0 |
| pageSize | integer | optional | Entries per page, default: 50, max: 200 |
| sort | string | optional | Exactly one `{column}:{asc\|desc}` pair; the column is a key of the returned `columns`; default: `name` ascending. Rows without a value in the sort column come last |
| joinMode | object | optional | `{ joinDefinitionId: "rows" \| "aggregate", ... }` – overrides catalog/JoinDefinition defaults for this call |
| filter, filterMode | string[], enum | optional | At most 20 filters `{key}:{operator}[:{value}]`, combined with `and` (default) or `or` (REQ-047) |
| view | UUID | optional | Shows the columns of a saved view (REQ-048) |
| cursor | string | optional | Continues after the previous page, together with `page` |
| includeDeleted | boolean | optional | Also returns deleted entities; needs `entity:restore` |

**Processing**:

1. Load all entities of the `primaryEntityType` from the repository
2. Apply the filters, combined by `filterMode`
3. For each filtered entity: resolve the configured `columns` attributes; return unknown or missing attribute values as `null`. As long as a catalog has no configured columns (REQ-044), the columns are `name` and, if the primary entity type maps a property named `Status` with visibility `public`, that property
4. For each JoinDefinition: traverse the connection graph; structure results according to the active joinMode:
   - `rows`: each combination (primary entity × join result) is delivered as its own row; the primary entity with attributes repeats
   - `aggregate`: primary entity once; join results as an array in the field `joinResults[joinId]`; in `rows` mode the array holds at most one result
5. Apply the sort (after filtering, before pagination); ties are ordered by name
6. Apply pagination; the response contains the `columns` (key, label, sortable), the `rows`, the page metadata `page` (`page`, `pageSize`, `totalElements`, `totalPages`) and the applied `sort` (`null` for the default order)

**Outputs**:

```json
{
  "columns": [
    { "key": "name", "label": "Name", "sortable": true },
    { "key": "status", "label": "Status", "sortable": true }
  ],
  "page": { "page": 0, "pageSize": 50, "totalElements": 42, "totalPages": 1 },
  "sort": null,
  "rows": [
    {
      "entityId": 17,
      "values": { "name": "CRM-System", "status": "active" },
      "joinResults": {
        "<joinId>": [
          { "entityId": 31, "values": { "name": "REST-API", "protocol": "REST" } },
          { "entityId": 32, "values": { "name": "SFTP-Export", "protocol": "SFTP" } }
        ]
      }
    }
  ]
}
```

In `rows` mode for the same catalog:

```json
{
  "rows": [
    { "entityId": 17, "values": { "name": "CRM-System", "status": "active" }, "joinResults": { "<joinId>": [{ "entityId": 31, "values": { "name": "REST-API", "protocol": "REST" } }] } },
    { "entityId": 17, "values": { "name": "CRM-System", "status": "active" }, "joinResults": { "<joinId>": [{ "entityId": 32, "values": { "name": "SFTP-Export", "protocol": "SFTP" } }] } }
  ]
}
```

## Acceptance Criteria

**AC1** (Happy path, aggregate mode):

- Given: catalog "Application Inventory", primaryEntityType=ApplicationComponent, 2 columns (name, status), 1 join (DataFlow→Interface, aggregate); the repository contains CRM-System (status=active) with 2 interfaces
- When: `GET /api/v1/catalogs/{id}/query`
- Then: the response contains 1 row for CRM-System; `joinResults[<joinId>]` is an array with 2 entries

**AC2** (rows mode):

- Given: as AC1
- When: `GET /api/v1/catalogs/{id}/query?joinMode[join-id]=rows`
- Then: the response contains 2 rows (one per interface); `values.name` = "CRM-System" in both rows

**AC3** (Filter):

- Given: the repository contains 5 ApplicationComponents, 2 of them with status=active
- When: `GET /api/v1/catalogs/{id}/query?filter=status:eq:active`
- Then: `page.totalElements=2`; only the 2 active entities in `rows`

**AC4** (Entity without join results):

- Given: ERP-Core (ApplicationComponent) has no DataFlow connections
- When: query in aggregate mode
- Then: ERP-Core appears in the response with `joinResults[<joinId>] = []`; is NOT excluded from the result set (LEFT JOIN semantics)

**AC5** (Sorting and pagination):

- Given: 60 ApplicationComponents
- When: `GET /api/v1/catalogs/{id}/query?page=1&pageSize=20&sort=name:asc`
- Then: `page.totalElements=60`; `rows` contains entries 21–40 alphabetically by name

**AC6** (Empty repository):

- Given: primaryEntityType has no entities in the repository
- When: query
- Then: HTTP 200 with `page.totalElements=0`, `rows=[]`; no error

**AC7** (Missing values and enumerations):

- Given: some entities have no value in the sort column
- When: the catalog is sorted, in either direction
- Then: entities without a value come last; values of an enumeration follow its order, not the alphabet

**AC8** (Columns the reader may not read):

- Given: a column shows a property the reader may not read
- When: the reader queries, sorts or filters the catalog
- Then: the column is empty and cannot be sorted or filtered (400); the total does not change

**AC9** (Values depending on a connection):

- When: a property is `connection-scoped`, and the account of the reader is linked to an element
- Then: only the rows connected to this element show the value; sort and filter treat the others as empty (REQ-127)

**AC10** (Deleted entities):

- Given: "Legacy CRM" is deleted
- When: a holder of `entity:restore` switches on "Show deleted"
- Then: the row is shown with its deletion time and can be restored; without the permission the request gives 403; the switch is not saved in a view

**AC11** (Paging through a cursor):

- When: every page is loaded through the cursor of the previous one
- Then: every row appears exactly once, also with equal or missing sort values; a cursor of another query or a changed one gives 400

**AC12** (Open issues):

- When: an entity has an open issue of a solution
- Then: its row is marked, and the mark leads to its history with the open issues

**AC13** (Time limit):

- When: a query takes longer than the configured limit (10 seconds by default)
- Then: it is cancelled, answered with 503 `query-timeout` and recorded as `catalog.query-timeout`

## Dependencies

- Blocked by: REQ-043 (the catalog must exist), REQ-044 (columns configured), REQ-039 (repository data basis in project mode)
- Enables: REQ-049 (join mode switch uses this endpoint with joinMode override)

## Implementation Notes

- Endpoint: `GET /api/v1/catalogs/{id}/query` (`queryCatalog` in `api/openapi.yaml`); paging and sort follow the contract conventions `PageParam`, `PageSizeParam`, `SortParam` and `PageMeta` (change us-049-show-catalog-data, design D1)
- Implemented in change us-049-show-catalog-data without joins and filters (AC5, AC6); AC1, AC2 and AC4 with change us-048-catalog-joins; AC3 with change us-051-catalog-filters (#190)
- Invalid paging or sort parameters are answered with 400 (`validation-failed`, `invalidFields`); another person's personal catalog with 404 (ADR-032); soft-deleted entities are not returned (ADR-019); only properties with visibility `public` appear until REQ-160
- Configured columns (change us-047-configure-columns, commit bd6ef07, #180): the query returns the visible configured columns with their labels and the configured default sort; a column that is not sortable cannot be sorted by (400); enum properties sort by the order of the enum (issue #65)
- Joins (change us-048-catalog-joins, commit 6c54edb, #183): `joinResults` keyed by join ID, the result lists the available `joins` with name, mode and columns; in `rows` mode paging counts rows, a join column `{joinId}.{key}` is sortable, and several rows joins give their cross product; an unknown join in `joinMode` answers 400 `joinMode`
- Connection catalogs (change us-080-connection-catalogs, commit 1db957d, #187, REQ-065): with a connection metatype as primary, the rows are its connections; columns `source.{key}` and `target.{key}` show attributes of the source and target and are sortable; the default columns are `source.name`, `name` and `target.name`
- LEFT JOIN semantics: entities without join hits are returned anyway (not filtered)
- Filters (change us-051-catalog-filters, commit 2e320f3 (#190), REQ-047): `filter={key}:{operator}[:{value}]` per filter on a column key of the result, at most 20, combined by `filterMode=and|or`; for `in`/`notIn` the value is comma-separated. Filters apply before sorting and paging, `totalElements` counts only the passing entries, a filter on a join column restricts the entries and the join results; an invalid filter answers 400 `filter`
- Paging through a cursor (change s9-catalog-query-performance, commit a0db945 (#207), #66, REQ-071): a page with a following page carries `nextCursor`; `cursor` with `page` returns the next page after the last row instead of skipping rows, with the same rows and total as `page` alone. A cursor of another query, a changed cursor or one without its `page` answers 400 `cursor`; the cursor key is random per backend start
- Time limit (change s9-catalog-query-performance, commit a0db945 (#207), REQ-186): a query above `oea.catalog.query-timeout` (10 s by default) is cancelled, answered with 503 `query-timeout` and audited as `catalog.query-timeout`
- Performance: the latency targets of REQ-071 are measured in CI (`CatalogQueryLatencyIT`)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | Requirements Engineer | Initial draft; rows/aggregate modes, LEFT JOIN semantics, pagination |
| 0.2.0 | 2026-10-22 | Change us-049-show-catalog-data | Paging and sort aligned with the contract conventions (`page`, `pageSize` ≤ 200, `sort`, `PageMeta`; design D1); response with `columns`, `rows`, `sort`; default columns |
| 0.3.0 | 2026-11-05 | Change us-047-configure-columns | Configured columns, default sort, sortability and enum order |
| 0.4.0 | 2026-11-05 | Change us-048-catalog-joins | `joinResults` by join ID as lists of results with entity ID; rows mode paging and sorting; implementation note |
| 0.5.0 | 2026-11-05 | Change us-080-connection-catalogs | Implementation note on connection catalogs |
| 0.6.0 | 2026-11-05 | Change us-051-catalog-filters | AC3 with the parameter `filter`; implementation note on filters |
| 0.7.0 | 2026-11-07 | Change s9-catalog-query-performance | Implementation notes on the cursor, the time limit and the latency measurement |
| 0.8.0 | 2026-12-31 | Comparison with the specifications | Parameters as implemented (`filter`, `filterMode`, `view`, `cursor`, `includeDeleted` instead of `savedFilterIds`); AC7 to AC13 from the specification `catalog/catalog-query` |
| 0.8.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
