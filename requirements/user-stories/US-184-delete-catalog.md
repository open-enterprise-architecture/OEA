# US-184: Delete a Catalog

**ID**: US-184
**Story Points**: 3
**Status**: done
**Sprint**: S34

## Story

As Kurt – Lead EA, I want to delete a catalog that nobody needs any more, so that the list, the explorer and the navigation tree show only catalogs that count.

## Reference

**Use Case**: [UC-06: Create, Configure and Use an Architecture Catalog](../use-cases/UC-06-create-and-use-catalog.md) (A9)
**Persona**: [SH-03: Kurt – Lead EA](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-239: Delete a catalog](../req/REQ-239-delete-catalog.md), [REQ-054: Configure and validate CatalogQuery DataSource](../req/REQ-054-catalog-query-datasource.md)

## Acceptance Criteria

**AC1** (Shared catalog):

- Given: Kurt holds `catalog:manage`
- When: he chooses "Delete" on the catalog page and confirms
- Then: the catalog is missing in the list, the explorer and the navigation tree; its entities are unchanged

**AC2** (Personal catalog):

- When: Franz deletes his own personal catalog
- Then: it is deleted without `catalog:manage`

**AC3** (Rejected):

- When: somebody deletes a shared catalog without `catalog:manage`, or the personal catalog of another person
- Then: the answer is 403 in the first and 404 in the second case, and the page offers no such action

**AC4** (Dashboard):

- Given: a widget of a dashboard shows the catalog
- When: Kurt deletes the catalog
- Then: it is rejected, and the page names the affected dashboards; of personal dashboards of others that he does not see, it tells only the number
- When: he chooses to delete these dashboards with the catalog and holds the rights to delete each of them
- Then: the catalog and the dashboards are deleted together
- When: he lacks the right for one of them
- Then: nothing is deleted

**AC5** (Open elsewhere):

- Given: another person has the catalog open
- When: it is deleted
- Then: their page says so instead of showing stale rows

**AC6** (Audit):

- When: a catalog is deleted
- Then: the deletion is audited with actor, name and scope

**AC7** (Share a personal catalog):

- Given: Franz owns a personal catalog and holds `catalog:manage`
- When: he changes its scope to shared
- Then: everybody who reads catalogs sees it; without `catalog:manage` the change is rejected with 403

## Technical Notes

- API endpoints: `deleteCatalog` (new) with `If-Match` and the dashboards to delete with it, `updateCatalog` with `scope`; screen SCR-020
- A shared catalog does not become personal, as a dashboard does not
- Dashboards and diagrams are deleted in the same way already (US-055, US-176)

## Owner Decisions

- 2027-01-01: a deleted catalog is gone for good, as a dashboard is
- 2027-01-01: the deletion is rejected while a widget shows the catalog; the dashboards can be deleted with it by a person who may delete them
- 2027-01-01: the personal dashboard of another person keeps the catalog too; only the number of such dashboards is told
- 2027-01-01: the story includes changing a personal catalog to shared (UC-06 A4)

## Implementation

- Implemented by: OpenSpec change `us-184-delete-catalog`
- Verification status: verified

## Definition of Done

- [x] AC1–AC7 fulfilled
- [x] Tests written (unit, integration, component)
- [x] Manual updated in English and German
- [x] Entered in the traceability matrix

## Dependencies

- Waiting for: US-046, US-054, US-058 (all done)

## Notes

- 2027-01-01: created for S34 (owner decision)
