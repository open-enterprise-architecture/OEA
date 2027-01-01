# Proposal: US-184 Delete a catalog

## Why

Catalogs can be created and changed but not removed, so outdated ones stay in the list, the explorer and the navigation tree and are mistaken for current ones. A personal catalog that proved useful cannot be shared either. Second story of sprint S34.

## Business context

- Use cases: UC-06 A9, A4
- User stories: US-184
- Requirements: REQ-239, REQ-043, REQ-054
- Business objects: Catalog, Dashboard
- ADRs: ADR-032, ADR-033, ADR-052

Owner decisions of 2027-01-01:

- A deleted catalog is gone for good, as a dashboard is
- The deletion is rejected while a dashboard shows the catalog and names these dashboards; they can be deleted with it by a person who may delete them
- The personal dashboard of another person keeps the catalog too; only the number of such dashboards is told
- Changing a personal catalog to shared is included

## What Changes

- The catalog page (SCR-020) offers "Delete" with a confirmation; when dashboards show the catalog, the dialog names them and offers to delete them with it
- The catalog page offers "Share with everyone" for a personal catalog to holders of `catalog:manage`
- A page that shows the catalog elsewhere says that it does not exist any more

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `catalog/catalog-definition`: deletion of a catalog, dashboards that keep it, change of the scope

## Out of scope

- Restoring a deleted catalog
- Making a shared catalog personal
- Deleting several catalogs at once

## Impact

- Contract: `deleteCatalog` (new), `CatalogUpdate.scope` (required), `CatalogInUseProblem`
- Backend: `app/catalog`, `app/dashboard`, their stores; right to delete and an index in the initial schema
- Frontend: SCR-020, properties panel
- Documentation: US-184, REQ-239, REQ-043, UC-06, Catalog, data model, audit event catalog, SCREENS.md, manual en/de
