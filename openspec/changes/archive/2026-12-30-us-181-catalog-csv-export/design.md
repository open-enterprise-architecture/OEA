# Design: US-181 Export of a catalog as CSV

## Context

`CatalogQueries.read` resolves columns, view, joins, filters and sort, applies the visibility and reads one page; the portal calls it with the channel `PORTAL`. `ContinuumAnalysisExport` writes CSV with byte order mark, comma, CRLF and neutralized formulas. The client translates headers and enumeration values itself (`CatalogPage.vue`); the server knows the labels (`MetamodelLabels`).

Owner decisions are listed in the proposal. OEA is in operation nowhere: no older clients are served.

## Decisions

### D1: Operations

| Operation | Path | Permission |
|---|---|---|
| `exportCatalog` | `GET /catalogs/{id}/export` | `entity:read`; with `includeDeleted=true` also `entity:restore` |
| `exportPortalCatalog` | `GET /portal/catalogs/{id}/export` | `portal:read` |

`exportCatalog` takes `sort`, `joinMode`, `filter`, `filterMode`, `view` and `includeDeleted` of `queryCatalog` with the same rules and errors, and `locale` (`de`, `en`, `fr`, `it`; default `en`). As in `queryCatalog`, `entity:restore` for `includeDeleted=true` is checked before the catalog is looked up (`@ConditionsEnforcedByHandler`), so an unknown catalog answers 403 as well. `exportPortalCatalog` takes `sort` and `locale`; the scope check (404 for a personal catalog) is that of `PortalCatalogs.query`. There is no `page`, `pageSize` or `cursor`. Both use the shared `UuidIdParam`. Answer: 200 `text/csv` as attachment, `Cache-Control: no-store`. Errors as for the query, always `application/problem+json` whatever the `Accept` header: 400, 401, 403, 404, 429, 503.

File name: `<catalog>-<yyyy-mm-dd>.csv` (UTC) with the name of the catalog in lower-case ASCII by the rule of the viewpoint file (US-079 D1, today `api/metamodel/ViewpointFiles`; at most 60 characters), `catalog` when nothing is left. The rule moves with the CSV writer to `app/shared`, with the fallback as a parameter (the viewpoint keeps its ID).

### D2: Content

- UTF-8 with byte order mark, comma, CRLF, RFC 4180 quoting, as the conformance export; the writer moves out of `ContinuumAnalysisExport` (`csv`, `line`, `cell`) into a class of `app/shared` both use, whose output stays byte for byte. It writes UTF-8 bytes directly and counts them, for the size limit of D4.
- One header row. Primary columns in their order, then per join its columns, headed `<join name>: <column>`, because the table shows the join name above them.
- One row per row of the table. A join in mode `rows` has one value per cell; in mode `aggregate` the values of all results in their order (target name, then ID, as `CatalogQueryStore.aggregate` returns them), separated by a semicolon and a space. A result without a value keeps its place as an empty text, as the list item of `CatalogTable.vue` does, so that the columns of a join stay aligned; a cell whose results are all empty is empty, and so is a cell without results.
- Values are written as the table shows them: enumeration values by their label, everything else in the text form of the query (`CatalogQueryStore` `TEXT_FORM` and `SystemField`: dates `yyyy-mm-dd`, `createdAt` and `updatedAt` `yyyy-mm-ddThh:mm:ssZ`, booleans `true` and `false`, references the entity ID); a value the reader may not read is empty, as in the table.
- A cell starting with `=`, `+`, `-`, `@`, tab or CR gets a leading `'`; this holds for headers too, because a label is free text. A value of a column with filter type `number` is a number and stays as it is, so that `-5` remains a number. An aggregate cell is a text.
- With "Show deleted", deleted rows need their mark in the file: a last column "Deleted" ("Gelöscht" in German) with the time of deletion in the form of `createdAt` (UTC), empty for active rows. It exists only when `includeDeleted` is set. Assumption, reviewed in the pull request: this is compatible with the owner decision "exactly the shown columns", which excluded attributes the table does not show (the ID); the table shows the deletion mark and time in the row (`CatalogTable.vue`), and without the column a deleted row could not be told from an active one. Writing the mark into the first cell instead would change the name value.
- Markers of the table (open issues, prohibited product, TRM deviation) and the row actions are not columns and are not exported.

### D3: Labels

The server translates by the rules of `CatalogPage.vue` (`translatedColumns`, `translatedValues`): a configured header is written as it is; otherwise a property by its label in `locale` (also as attribute of "Source: <attribute>"), the name column, a system field, "Source", "Target" and "Source: <attribute>" by fixed texts that equal those of `en.json` and `de.json` (`catalog.nameColumn`, `catalog.columns.field.*`, `catalog.columns.endpoint.*`; `fr` and `it` English, as the conformance export); an enumeration value by its label, else the stored value. Join names are written as stored.

The labels come from `MetamodelLabels.bundle(locale)` (`app/metamodel`), the bundle the clients read: `property-def.{id}.label` for a property and `property-def.{id}.value.{stored value}` for an enumeration value (design D9 of us-172-message-log), so that page and file agree. `app/catalog` already depends on `app/metamodel` (`PropertyAccess`, `OverrideAccessAudit`) and `app/metamodel` not on `app/catalog`, so the layer and cycle rules of `architecture/` hold. Property labels of `fr` and `it` come from the bundle of that locale; only the fixed texts are English.

The portal page shows raw headers and values today (`PortalCatalogPage.vue` passes the result to `CatalogTable` untranslated), against "Enumeration values in every view" of `metamodel/labels`. The rules move from `CatalogPage.vue` to a function both pages use. The portal cannot read property definitions; therefore `CatalogColumn.propertyDefId` is present on every property column (also a redacted one and one of the source or target; today only on `enum` columns, `CatalogColumns.resolve`), and the new `CatalogColumn.customLabel` (boolean, default `false`) says that the header was configured (`displayLabel`). With both, neither page needs the definitions: a header is `label(property-def.{id}.label)`, a value `enumLabel(propertyDefId, value)`. Translating on the server in the query result instead would lose the update of open pages when a label changes (`metamodel/labels`, "Changed label").

Other readers of `propertyDefId` on a catalog column: `TableWidget.vue` of dashboards passes it to `enumLabel`, which looks up `property-def.{id}.value.{value}`; the bundle holds such keys only for enumeration values, so a text or number value stays as it is. The description of `CatalogColumn.propertyDefId` in the contract changes with it.

### D4: Reading all rows

- The export resolves the request with the same code as the query: the resolution part of `CatalogQueries.read` (catalog through `Catalogs.get`, access snapshot, columns, view, joins, sort, filters; the 400 rules of these parameters) becomes a method both use, which returns the store columns, the rows joins, the aggregate joins, the filter and the store sort. The checks of `page`, `pageSize` and `cursor`, the fingerprint and the count are the query's only. A second implementation of visibility or filters is not allowed.
- One read-only transaction with `REPEATABLE READ` (a `TransactionTemplate` of its own, as `MetamodelFileImporter`), so that all rows come from one state. Rows are read with `CatalogQueryStore.page(..., 0, 1000, after)` in blocks of 1,000, `after` being the `keys()` of the last row of the block before, passed on directly and not as an encoded cursor (a cursor of long sort values is dropped by `CatalogCursors.MAX_LENGTH`). The keys end with `e.id` and, per rows join, `lower(j.name)` and `j.id`, and the connection pairs are `DISTINCT`, so the order is total: ties, empty sort values (`NULLS LAST` in both directions, handled by the keyset predicate) and rows joins give each row exactly once. Aggregate joins are read per block for the distinct entity IDs of the block (`aggregate`, `= ANY`); with `includeDeleted` the store adds `deleted_at` as for the query.
- At most 50,000 rows. Blocks are read until a block has fewer than 1,000 rows or 50,000 rows are written; then one more row (`limit` 1) decides whether the result is cut. No count is read. When cut, the last line is "Truncated after 50000 rows" in the language. The number is a constant, not a setting (owner decision).
- Memory: the file is built in memory as UTF-8 bytes and its header and rows are limited to 50 MB; a row that would exceed it is not written, and the file is cut like one with too many rows, with the number of rows written in the last line (which may go beyond the limit by its own length). Long descriptions could otherwise fill the memory of the server.
- Time: before each block the statement limit is set to the limit of the query (`oea.catalog.query-timeout`, at most `oea.database.statement-timeout`), but never beyond the rest of a total of 50 seconds, and the total is checked before each block; `SET LOCAL` holds until the transaction ends, so the whole export ends within about 50 seconds. 50 rather than 60 seconds, so that the answer comes before the 60 seconds after which common reverse proxies end a request without a byte of answer. A statement above its limit and an export above the total answer 503 `query-timeout` and are audited as `catalog.query-timeout` after the transaction has ended, with the detail `export: true` and `limitMillis` the limit that was exceeded. No partial file is sent.
- At most 4 exports are built at the same time per backend instance (a constant): each holds a database connection of the pool (10 by default) for up to 50 seconds and up to 50 MB of memory. A further export is answered with 429 `too-many-requests` and `Retry-After: 5`, before the catalog is read; it writes neither `catalog.exported` nor `auth.throttled`, as no principal exceeded a limit.
- The metric `oea.catalog.query` is not used, because exports would distort the latency targets of REQ-071.

### D5: Visibility and override

The visibility is that of the query, connection-scoped values per row included. A holder of an override role gets the values the table shows, audited as `property-override-access` with the channel of the query (`catalog` or `portal`), `page` being the number of the block (from 0) and the additional detail `export: true`; one event per block with values read through the override, so that an event stays as small as that of a few pages. The events are collected while the blocks are read and written after the read transaction has ended, each in its own transaction, before `catalog.exported`: an export then never needs a second connection of the pool while it holds its first, and with an event that cannot be written no file is sent. This differs from the conformance export, which reads nothing through an override: here the file shows what the table shows.

### D6: Audit and limit

`catalog.exported` (`access`, `info`, `success`; target the catalog; details `channel` (`catalog` or `portal`), `locale`, `rows` (the rows written), `truncated`, `filters` the number of filters, `includeDeleted`, `view` the ID of the view or absent). The details hold no filter values, which can be personal data. It is written in its own transaction after the file is built and before it is sent, as `continuum.analysis-exported`, `metamodel.exported` and `viewpoint.exported`; if it cannot be written, the answer is 500 and no file is sent. Rejected requests write none.

Exports of both operations count against one own limit of 10 per principal and minute (`oea.web.rate-limit.catalog-export-per-minute`, at least 1), limit name `catalog-export`, in addition to the request limit. `RateLimitFilter` compares exact paths today; the export paths contain the catalog ID, so a `GET` counts when its normalized path (`RequestPaths.normalized`, decoded) matches the precompiled pattern `^/api/v1/(portal/)?catalogs/[^/]+/export$`. A request with an ID that is not a UUID counts as well and is then rejected with 400, as a rejected conformance export counts.

### D7: Screens

"Export as CSV" is a button in the header of the catalog page for every reader, also without the right to configure, and in the header of the portal page. It exports the state of the URL (view, filters, join modes, sort, "Show deleted"), in the language of the interface. While the file is built the button is busy and cannot be pressed again. A message with `role="status"` names the file, or says why there is none: too many exports, took too long, or failed. When the file was cut, the message says so; the answer carries the header `X-OEA-Truncated: true` (absent otherwise), because the client does not read the file.

The client and the portal call the API on their own origin (`/api/v1`), where every response header is readable. For the origins of `oea.security.cors.allowed-origins` the CORS configuration exposes `Content-Disposition` and `X-OEA-Truncated` (`Access-Control-Expose-Headers`); neither is a CORS-safelisted header, and the file name of the existing exports falls back to a fixed name there today. The contract conventions (`check_openapi_conventions.py`) have no rule on response headers; the header is declared on the 200 answer of both operations.

An empty result can be exported (header row only).

## Risks

- The file leaves the access control of OEA (REQ-227, trade-off). Restricted values are never part of it, and the audit trail names who exported.
- Several exports at the same time take up to 50 MB each and one connection each; the rate limit bounds one principal and the limit of 4 at a time the instance (D4).
- A non-default sort reads and sorts the matching rows again for each block (up to 50 statements); the measured pages of REQ-071 (below 100 ms at 10,000 entities) leave room within 50 seconds, but a catalog with many rows joins can reach the time limit and is then answered with 503.
- The truncation line is a row for a CSV reader, as in the conformance export; the client learns of the cut from `X-OEA-Truncated`.

## Deviations and decisions during implementation

- **Size limit:** 50 MB is `50 * 1024 * 1024` bytes (MB as 2^20, as the request limits of `oea.web.request-size`).
- **`locale` without a default:** `ExportLocaleParam` has no `default`, so that the generated client does not send `en` for an empty value and an empty `locale=` is answered with 400 as specified; the server uses English when the parameter is absent. `invalidFields` of `CatalogQueryProblem` lists `locale`.
- **Limits injectable for tests:** `CatalogExports` has a package-private constructor with the row limit, the size limit, the total time and the number of exports at the same time; the tests of the constants 50,000 / 50,001 and 4 / 5 use the real values once, the other boundaries use small injected values and an injected clock.
- **Fifth export:** a `CatalogExportBusyException` answered by `ApiExceptionHandler` (429 `too-many-requests`, `Retry-After: 5`), before anything is read.
- **Override events:** `OverrideAccessAudit.append` has an overload with additional details (`export: true`); `CatalogQueries.findOverride` and `appendOverride` serve both the query and the export.
- **Translation of values:** the shared client function (`translateResult.ts`) reads the label of an enumeration value from `property-def.{id}.value.{value}` (`enumLabel`) by `propertyDefId`, as the server does, and no longer from `enum-value.{id}.label` by the property definitions loaded for the page (the portal cannot read them). The filter bar keeps its own `valueLabel`. The test fixtures of the catalog carry the new keys, `propertyDefId` and `customLabel`.
- **Changed existing test:** `CatalogFilterTests.onlyTheEnumColumnNamesItsPropertyDefinition` became `everyPropertyColumnNamesItsPropertyDefinition`, as D3 changes the behavior it asserted (every property column names its definition; `name`, `createdAt` and `entityVersion` do not).
- **Audit failure:** an exception while writing `catalog.exported` or an override event is not converted into a problem body by the exception handler; the caller gets the generic 500 and no file (tested through the thrown exception of the servlet test).
