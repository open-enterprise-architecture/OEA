# Tasks: US-181 Export of a catalog as CSV

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: `exportCatalog`, `exportPortalCatalog` with `UuidIdParam`, parameters, the headers `Content-Disposition`, `Cache-Control` and `X-OEA-Truncated` of the 200 answer and the errors of D1 (429 also for the limit of 4 at a time, D4); `x-oea-authorization` and the `includeDeleted` condition as in `queryCatalog`; `CatalogColumn.propertyDefId` on every property column with its new description, and `customLabel` (D3); Redocly lint, conventions, authorization check and its test

## 2. Backend

- [x] 2.1 Shared CSV writer and file name rule in `app/shared`, used by the conformance export, the viewpoint export and the catalog export without a change of the output of the first two (their existing tests stay green unchanged). Unit tests: each formula character, tab, CR; number −5 unchanged; comma, quote, line break; byte count of a multi-byte text; name of 60 and 61 characters, empty name with each fallback
- [x] 2.2 Columns with `propertyDefId` (also redacted and source or target columns) and `customLabel`; labels of headers and values on the server from `MetamodelLabels.bundle` (D3). Tests: configured header, property, name column, each system field, "Source", "Source: <attribute>", enumeration value with and without a label, value of a join column; `de`, `en`, `fr` (property label of `fr`, fixed texts English), `it` accepted, `es` and an empty value rejected with 400
- [x] 2.3 Export of all rows (D4) with the resolution of the query, extracted from `CatalogQueries.read` (the query tests stay green unchanged). Tests: 0 rows; 999, 1,000 and 1,001 rows (block limit), each row once with ties of the sort value, empty sort values ascending and descending, a sort on a column of a rows join and two rows joins; 50,000 rows without and 50,001 with the truncation line and `X-OEA-Truncated`; size limit reached exactly and exceeded by one byte; aggregate join with an empty value between two values and without results; view, filter, sort; deleted rows with and without `includeDeleted`; a change committed by another transaction between two blocks is not in the file
- [x] 2.4 Time limits: a statement above its limit; an export at and above the total limit of 50 s (with an injected clock), and the statement limit of a block cut to the rest of the total; 503, `catalog.query-timeout` with `export` and `limitMillis`, no file, no `catalog.exported`. Exports at the same time: the 4th accepted, the 5th answered with 429 and `Retry-After` without a file or event, a slot free again after an export ended and after one failed
- [x] 2.5 Visibility (D5): restricted column, connection-scoped value in and out of scope, override role with its audit events (one per block with such values, `page` the block, `export: true`, written after the read transaction), no event for a block without such values; no file when an override event cannot be written
- [x] 2.6 Both operations: permissions (`entity:read`, `portal:read`, `entity:restore` checked before the lookup), 403 for `exportCatalog` with `portal:read` only, 404 for foreign personal catalogs and for every personal catalog in the portal, 400 per parameter, `locale`, headers of the answer (file name, `no-store`, `X-OEA-Truncated` only when cut), errors as problem JSON also with `Accept: text/csv`; CORS exposes `Content-Disposition` and `X-OEA-Truncated` for an allowed origin
- [x] 2.7 Audit `catalog.exported` (D6), no event on rejection, no file when the event cannot be written
- [x] 2.8 Rate limit `catalog-export` by the path pattern of D6: 10th export accepted, 11th rejected with `auth.throttled` naming `catalog-export`, shared by both operations, a percent-encoded path counted, `queryCatalog` and other `GET`s of the catalog not counted; setting 1 accepted, 0 rejected at the start
- [x] 2.9 Cucumber feature `catalog-export.feature` (`@US-181`) with the main scenarios of the spec

## 3. Frontend

- [x] 3.1 Translation of columns and values in one shared function for both pages; the portal page uses it. Unit tests as 2.2
- [x] 3.2 API functions and the button "Export as CSV" on both pages (D7), texts in `en.json` and `de.json`. Tests: request with the full state of the page, busy state, file name, cut file, 429, 503, other failure
- [x] 3.3 Stories of SCR-020 and SCR-050 with the button and its messages, with the accessibility test

## 4. Documentation

- [x] 4.1 US-181 and US-068 (`done`; US-068 AC3 and REQ-064 AC3 without the fixed field list, by the owner decision of 2026-12-30), REQ-227, REQ-064, UC-06, UC-08, `business-objects/catalog.md`, `docs/audit-event-catalog.md` (`catalog.exported`; `export` and `limitMillis` of `catalog.query-timeout`; `export` and the block as `page` of `property-override-access`; the limit `catalog-export` of `auth.throttled`), `docs/screens/SCREENS.md`, `docs/sprint-plan.md`, traceability
- [x] 4.2 Manual en/de: catalogs, portal, operations (rate limit)

## 5. Verification

- [x] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, unit, story and browser tests, `openspec validate us-181-catalog-csv-export --strict`
