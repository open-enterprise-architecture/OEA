---
id: REQ-239
title: Delete a catalog
type: functional
priority: should
status: realized
version: 0.3.0
created: 2027-01-01
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-06
  business_objects:
    - catalog
    - tree-node
    - dashboard
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
  concept:
    - concept/20-entities/06-core-entity-types.md
  adrs:
    - ADR-032
    - ADR-033
supersedes: []
superseded_by: []
---

# REQ-239: Delete a catalog

## Statement

The system SHOULD let holders of `catalog:manage` delete a shared catalog and every person delete their own personal catalog. Deleting a catalog MUST NOT change an entity. A catalog that a dashboard shows MUST NOT be deleted unless the person deletes these dashboards with it and may delete each of them. The creator of a personal catalog holding `catalog:manage` SHOULD be able to share it.

## Rationale

Catalogs can be created and changed but not removed, so outdated ones stay in the list, the explorer and the navigation tree.

## Context

Implemented by the OpenSpec change `us-184-delete-catalog`. A deleted catalog leaves the navigation tree ([Catalog](../../business-objects/catalog.md)). Owner decisions of 2027-01-01 ([US-184](../user-stories/US-184-delete-catalog.md)): it cannot be restored, as a dashboard cannot; the deletion is rejected while a widget shows it, or includes these dashboards on request; the personal dashboard of another person keeps the catalog too, and only the number of such dashboards is told.

## Type-Specific Fields

### For type=functional

**Trigger**: "Delete" on the catalog page (SCR-020) or the API

**Input**: the catalog

**Output / Behavior**: the catalog with its columns, joins, filters and views is no longer offered

**Error cases**: missing permission 403; unknown catalog or the personal catalog of another person 404; changed meanwhile 412; shown by a dashboard 409

## Acceptance Criteria

**AC1** (Shared catalog):

- Given: Kurt holds `catalog:manage`
- When: he deletes a shared catalog and confirms
- Then: it is missing in the list, the explorer and the navigation tree, and no entity has changed

**AC2** (Personal catalog):

- Given: Franz holds only `entity:read`
- When: he deletes his own personal catalog, and then tries a shared one
- Then: the first is deleted, the second is rejected with 403

**AC3** (Catalog of another person):

- When: the personal catalog of another person is deleted
- Then: the answer is 404, and nothing changes

**AC4** (Dashboards):

- Given: a widget of a dashboard shows the catalog
- When: Kurt deletes the catalog
- Then: it is rejected with 409, naming the affected dashboards, and nothing changes
- When: he deletes it together with these dashboards and may delete each of them
- Then: the catalog and the dashboards are deleted
- When: he may not delete one of them
- Then: it is rejected with 403, and nothing is deleted
- When: the personal dashboard of another person shows the catalog
- Then: it is rejected with 409, telling only the number of such dashboards
- When: more than 100 dashboards show the catalog
- Then: the first 100 are named, and the catalog cannot be deleted together with them

**AC5** (Audit):

- When: a catalog is deleted
- Then: the deletion is audited with actor, name and scope; a rejected attempt changes nothing

**AC6** (Share a personal catalog):

- Given: Franz owns a personal catalog
- When: he changes its scope to shared
- Then: with `catalog:manage` everybody who reads catalogs sees it; without, it is rejected with 403
- When: a shared catalog is changed to personal
- Then: it is rejected with 422

## Verification Method

- [x] Method: test (automated)
- [ ] Test setup: integration tests of the deletion, the navigation tree and the widget; component tests of the dialog
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-043 (create a catalog), REQ-050 (navigation tree)
- **Downstream effects**: REQ-054 (widget on a catalog)

## Risks of Non-Fulfillment

- Outdated catalogs are mistaken for current ones (medium)

## Trade-offs

- The saved filters and views of others are lost with a shared catalog

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2027-01-01 | requirements-engineer | Initial draft (owner decision 2027-01-01, sprint S34) |
| 0.2.0 | 2027-01-01 | requirements-engineer | Owner decisions: no restoring; AC4 rejects the deletion while a dashboard shows the catalog and allows deleting both |
| 0.3.0 | 2027-01-01 | Change us-184-delete-catalog | Implemented; personal dashboards of others, limit of 100 dashboards, AC6 (sharing a personal catalog) |
