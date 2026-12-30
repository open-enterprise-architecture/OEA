# Proposal: US-181 Export of a catalog as CSV

## Why

A catalog answers questions such as "which data flows carry personal data", but its result cannot leave OEA except by copying it by hand. People without access, for example the data protection officer, need it as a file. The CSV export left S18 (US-068 AC3, AC4) and becomes a general function of every catalog. First story of sprint S27.

## Business context

- Use cases: UC-06, UC-08 A3
- User stories: US-181, completes US-068
- Requirements: REQ-227, REQ-064 (AC3, AC4), REQ-160, REQ-186
- Business objects: Catalog, Entity
- ADRs: ADR-013, ADR-019, ADR-025, ADR-032, ADR-033

Owner decisions of 2026-12-30:

- A file has at most 50,000 rows; a longer result is cut and a last line says so.
- Readers of the web portal export shared catalogs too.
- The file has exactly the columns the catalog shows. There is no additional ID column; this replaces the fixed field lists of US-068 AC3 and REQ-064.

## What Changes

- The catalog page (SCR-020) and the catalog page of the portal (SCR-050) get the button "Export as CSV"
- The file has the shown columns, join columns included, with the active view, filters, join modes, sorting and "Show deleted", and the rows of all pages
- Headers and values of enumerations are in the language of the interface
- Values the reader may not read are empty; formulas are neutralized
- Every export is audited and counts against an own rate limit; at most 4 exports are built at the same time
- The portal's catalog page shows headers and values of enumerations in the language of the interface, as `metamodel/labels` already requires and the client does, so that page and file agree

## Capabilities

### New Capabilities

- `catalog/catalog-export`: export of the result of a catalog as CSV, in the client and in the portal

### Modified Capabilities

- `platform/request-limits`: the new rate limit of catalog exports

## Out of scope

- Other formats (Excel, PDF), choosing columns or separators in a dialog, scheduled exports
- Export of dashboards and of several catalogs in one file
- Import of CSV files

## Impact

- Contract: `exportCatalog`, `exportPortalCatalog`; `CatalogColumn` gets what the portal needs to translate a header
- Backend: `app/catalog`, `app/portal`, `api/catalog`, `api/portal`, rate limit, CORS exposed headers; the CSV writing of the conformance export and the file name rule of the viewpoint export move to `app/shared`; no schema change
- Frontend: SCR-020, SCR-050
- Documentation: US-181, US-068, REQ-227, REQ-064, UC-06, UC-08, catalog BO, audit event catalog, SCREENS.md, sprint plan, manual en/de
