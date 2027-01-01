---
id: REQ-229
title: Read shared catalogs and entities in the web portal
type: functional
priority: must
status: realized
version: 0.1.2
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-06
    - UC-21
  business_objects:
    - catalog
    - entity
  business_rules: []
  stakeholders:
    - SH-01
    - SH-05
    - SH-07
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-008
    - ADR-019
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-229: Read shared catalogs and entities in the web portal

## Statement

The web portal MUST let every holder of `portal:read` list and query the shared catalogs and read the entities of the current repository state with their values, connections, documentation, change history and lineage, without any action that changes data and without revealing more than the client shows the same person.

## Rationale

Most readers need the content of the repository, not the tools to change it. They hold only `portal:read` and cannot use the operations of the work area.

## Context

Recorded afterwards from the specifications `portal/portal-catalogs`, `portal/portal-entity-view`, `portal/portal-entity-documentation` and `portal/portal-entity-lineage-history` (owner decisions of 2026-11-07, 2026-12-10 and 2026-12-25), which had no requirement of their own. The frame of the portal is REQ-219, its explorer REQ-220, dashboards are REQ-056. Everything applies only while the repository is released for the portal ([REQ-242](REQ-242-release-for-web-portal.md)).

## Type-Specific Fields

### For type=functional

**Trigger**: a reader opens the page "Portal" (SCR-050), a shared catalog or an entity (SCR-051)

**Input**: the catalog with sorting and page; the entity with the chosen tab, connection type, version, or direction and depth of the lineage

**Output / Behavior**:

- Shared catalogs by name, never personal ones, also not the reader's own; the result with the configured columns, default sorting and default join modes, as the catalog query returns it
- The entity with name, type, version, last change, description, values and the number of connections per type and direction; the tabs "Overview", "Connections", "Documentation" (only with documents), "History" and "Lineage" (not for a connection)
- The chosen tab and its state are part of the URL; a link into the work area leads a reader without `entity:read` to the matching page of the portal

**Error cases**: without `portal:read` 403; a personal or unknown catalog, a deleted or unknown entity, document, version or diagram 404, also for holders of `entity:restore`; a page size outside 1 to 200 or a depth outside 1 to 100: 400

## Acceptance Criteria

**AC1** (Shared catalogs only):

- Given: shared catalogs and a personal catalog of Kurt
- When: a portal reader, or Kurt himself, opens the page "Portal"
- Then: the shared catalogs are listed, the personal one is not, and its address answers 404

**AC2** (Same result as the client):

- Given: a shared catalog with configured columns
- When: a portal reader opens, sorts and pages it
- Then: the rows are those the catalog query gives a reader with the same visibility; no action changes the catalog

**AC3** (Restricted values):

- Given: a property the reader may not read
- When: a catalog or an entity shows it
- Then: no value is returned; a value read only through an override role is recorded as `property-override-access` with the channel of the portal (REQ-128)

**AC4** (Entity):

- When: a portal reader double-clicks an entity in a catalog, a table widget, a lineage or the connections of another entity
- Then: its portal view opens in a tab of its own; a single click shows it in the properties panel

**AC5** (Documentation):

- Given: an active solution revises the documentation of an entity
- When: a portal reader opens the documentation
- Then: the chapters of the repository are shown with their diagrams, without editing and without the name of the solution

**AC6** (History):

- Given: an entity has versions and an open issue of a solution
- When: a portal reader opens its history
- Then: versions, differences and the comparison are available; restoring, the open issue and the name of the solution are not

**AC7** (Lineage):

- When: a portal reader opens the lineage of an element
- Then: the direction and the depth can be chosen under the limits of REQ-062; without a lineage model the tab says that lineage is not configured

**AC8** (Way into the client):

- Given: a person also holds `entity:read`
- When: they open the portal view of an entity
- Then: "Open in App" leads to the entity in the work area; other readers are not offered it

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests with a reader holding only `portal:read`; component and story tests of the pages
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-046 (catalog query), REQ-160 (visibility on every read channel), REQ-157 (permissions)
- **Downstream effects**: REQ-219, REQ-220, REQ-227

## Risks of Non-Fulfillment

- Readers need rights of the work area, or see content that is not meant for them (high)

## Trade-offs

- Every read of the client that the portal needs has an operation of its own with `portal:read`

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specifications of the web portal |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
| 0.1.2 | 2027-01-01 | Change us-186-portal-release | Refers to the release for the portal (REQ-242) |
