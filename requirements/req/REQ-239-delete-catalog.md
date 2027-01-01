---
id: REQ-239
title: Delete a catalog
type: functional
priority: should
status: proposed
version: 0.1.0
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

The system SHOULD let holders of `catalog:manage` delete a shared catalog and every person delete their own personal catalog. Deleting a catalog MUST NOT change an entity, and a dashboard that shows the catalog MUST stay usable.

## Rationale

Catalogs can be created and changed but not removed, so outdated ones stay in the list, the explorer and the navigation tree.

## Context

Not implemented; the contract has no operation for it. Already decided elsewhere: a deleted catalog leaves the navigation tree ([Catalog](../../business-objects/catalog.md)), and a widget that shows it gives an error of its own while the rest of the dashboard works ([REQ-054](REQ-054-catalog-query-datasource.md) BR-03, AC5). Whether a deleted catalog can be restored is an open question of [US-184](../user-stories/US-184-delete-catalog.md).

## Type-Specific Fields

### For type=functional

**Trigger**: "Delete" on the catalog page (SCR-020) or the API

**Input**: the catalog

**Output / Behavior**: the catalog with its columns, joins, filters and views is no longer offered

**Error cases**: missing permission 403; unknown catalog or the personal catalog of another person 404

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

**AC4** (Widget):

- Given: a widget of a dashboard shows the catalog
- When: the dashboard is opened after the deletion
- Then: the widget names the missing catalog, and all other widgets show their data

**AC5** (Audit):

- When: a catalog is deleted
- Then: the deletion is audited with actor, name and scope; a rejected attempt changes nothing

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: integration tests of the deletion, the navigation tree and the widget; component tests of the dialog
- [ ] Pass criterion: all acceptance criteria green
- [ ] Integrated in CI: planned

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
