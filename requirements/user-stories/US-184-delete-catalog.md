# US-184: Delete a Catalog

**ID**: US-184
**Story Points**: 3
**Status**: backlog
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

- Given: a widget shows the catalog
- When: the dashboard is opened after the deletion
- Then: the widget names the missing catalog, the other widgets show their data

**AC5** (Open elsewhere):

- Given: another person has the catalog open
- When: it is deleted
- Then: their page says so instead of showing stale rows

**AC6** (Audit):

- When: a catalog is deleted
- Then: the deletion is audited with actor, name and scope

## Technical Notes

- API endpoints: `deleteCatalog` is missing in the contract and is added first
- Dashboards and diagrams are deleted in the same way already (US-055, US-176)

## Open Questions

To be answered by the owner before the story starts:

- [ ] Can a deleted catalog be restored, as a diagram can, or is it gone for good, as a dashboard is?
- [ ] Is the deletion rejected or only preceded by a warning when a widget of a dashboard shows the catalog?
- [ ] Does the story include changing the scope from personal to shared, which is not implemented either (UC-06 A4)?

## Definition of Done

- [ ] AC1–AC6 fulfilled
- [ ] Tests written (unit, integration, component)
- [ ] Manual updated in English and German
- [ ] Entered in the traceability matrix

## Dependencies

- Waiting for: US-046, US-054, US-058 (all done)

## Notes

- 2027-01-01: created for S34 (owner decision)
