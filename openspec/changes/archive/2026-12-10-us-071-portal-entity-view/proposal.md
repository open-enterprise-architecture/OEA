# Proposal

## Why

S20 change 4 ([sprint plan](../../../../docs/sprint-plan.md)). Portal readers (`portal:read` without `entity:read`, e.g. the CIO) can open shared catalogs (SCR-050) and dashboards, but not an entity: the operation `getPortalEntityDetail` (SCR-051) is still `x-oea-status: planned`.

The owner decided on 2026-12-10 that SCR-051 shows the whole content of the legacy mockup – properties, connections, lineage and history – plus the documentation, that portal readers reach it from the portal catalogs, from entity mentions in the documentation and from the dashboards of the portal, and that embedded OEA diagrams in the documentation are rendered read-only in the portal. The view is cut into three changes, in this order:

1. this change `us-071-portal-entity-view`: the page SCR-051 with the header and the tabs "Overview" and "Connections", and the links from portal catalogs and portal dashboards;
2. `us-071-portal-entity-documentation`: the tab "Documentation" with Mermaid, PlantUML, Draw.io and embedded OEA diagrams rendered read-only, mentions as links (US-071 AC5, US-072 AC5);
3. `us-071-portal-entity-lineage-history` (4c): the tabs "Lineage" and "History".

The documentation was split off at the check of the cut: with the embedded OEA diagrams (a portal diagram operation and a non-interactive canvas) the whole view no longer fits one implementation pass.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-071](../../../../requirements/user-stories/US-071-answer-arc42-question.md) AC5 and [US-072](../../../../requirements/user-stories/US-072-arc42-mermaid-plantuml.md) AC5 are completed by `us-071-portal-entity-documentation`; this change provides the page they need |
| Requirements | REQ-160 (visibility on all read channels), REQ-127 (connection-scoped visibility); UC-21 visibility |
| Use cases | UC-06, [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md) |
| Sprint | S20, change 4 (then 4b `us-071-portal-entity-documentation`, then 4c) |
| Owner decisions | 2026-12-10: SCR-051 as in the mockup (properties, connections, lineage, history) plus the documentation; entry from portal catalogs, mentions and portal dashboards; embedded OEA diagrams rendered read-only in the portal in change 4. S9 (`s9-portal-catalogs`): the work API and the portal API stay apart |
| Screens | SCR-051 (new story, status `implemented`), SCR-050 and SCR-053 (links) |
| ADRs | ADR-013 (spec-first), ADR-031 (screens) |

## What Changes

- **Portal API (D1, D2):** `getPortalEntityDetail` is implemented with the schema `EntityDetails` of the work area (which gains `changedAt`, the time of the current version), and `listPortalEntityConnections` gives the connections per connection type and direction, as in the work area. Both need `portal:read`, show the current state of the repository only (a deleted entity is 404 for everyone), and redact the values the reader may not read as the portal catalogs do.
- **SCR-051 (D3):** a page `/portal/entities/:id` with the header (name, metatype, version, last change; an entity has no lifecycle of its own), the tabs "Overview" (description and the values the reader may read) and "Connections" (navigable to other portal entity views); no edit button, no actions.
- **Entry points (D4):** entity names and joined entity names in portal catalogs and entity names in the table widgets of portal dashboards (the only widgets that show entities) link to SCR-051.
- **Router (D5):** a reader without `entity:read` stays in the portal; a person with `entity:read` who opens `/portal/entities/:id` sees the same page.

## Capabilities

### New Capabilities

- `portal/portal-entity-view`: the portal operations for one entity and its connections, and the page SCR-051.

### Modified Capabilities

- `portal/portal-catalogs`: entity names link to SCR-051.
- `portal/portal-dashboards`: entity names in table widgets link to SCR-051.

## Impact

- **Contract:** `getPortalEntityDetail` loses `x-oea-status: planned`; the new `listPortalEntityConnections`; `EntityDetails` gains `changedAt`. No other change to the work API.
- **Backend:** a portal facade `PortalEntities` over `EntityViews` with the visibility of the reader, a reach parameter in `EntityViews` that admits no deleted entity in the portal, the override audit channel `portal-entity-details`; no migration.
- **Frontend:** `PortalEntityPage.vue`, an injection key for portal entity links in `EntityName`, links in the portal catalog and dashboard pages, router.
- **Docs:** user manual `usage/portal.md` en/de, SCREENS.md (SCR-051 from `legacy-mockup` to `implemented`).
