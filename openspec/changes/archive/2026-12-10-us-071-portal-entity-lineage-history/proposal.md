# Proposal

## Why

S20 change 4, third part ([sprint plan](../../../../docs/sprint-plan.md)). After `us-071-portal-entity-view` and `us-071-portal-entity-documentation` a portal reader (`portal:read` without `entity:read`, e.g. the CIO) sees an entity on SCR-051 with its overview, connections and documentation, but not how it changed or where its data comes from and goes to. The legacy mockup of SCR-051 shows the tabs "Lineage" and "History" next to the others.

The owner decided on 2026-12-10:

- **History:** the tab "History" shows the change history like SCR-026 without actions: versions with time, person and changed fields, the diff of a version with old and new values, the filters by person and period, and "Compare". There is no restore.
- **Lineage:** the tab "Lineage" shows the lineage graph starting at the entity, read-only with pan, zoom and fit. The reader chooses the direction and the depth, and the nodes link to their portal view.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-071](../../../../requirements/user-stories/US-071-answer-arc42-question.md) (portal view SCR-051), [US-098](../../../../requirements/user-stories/US-098-version-history-timeline.md), US-099, US-065 |
| Requirements | REQ-098 (history timeline), REQ-099 (diff view), REQ-062 (data lineage), REQ-160 (visibility on all read channels), REQ-128 (override audit) |
| Use cases | UC-14 (version history), UC-08 (data lineage), UC-06 |
| Sprint | S20, change 4c (after `us-071-portal-entity-documentation`) |
| Owner decisions | 2026-12-10: the tab "History" is like SCR-026 without actions; the tab "Lineage" is a graph with direction and depth and nodes linked to the portal. S9 (`s9-portal-catalogs`): the work API and the portal API stay apart |
| Screens | SCR-051 (tabs "History" and "Lineage" added to the story); SCR-023 and SCR-026 unchanged |
| ADRs | ADR-013 (spec-first), ADR-031 (screens) |

## What Changes

- **Portal API (D1, D2):** four new read-only portal operations, all with `portal:read`, the limits of their work-area counterparts and the current state of the repository only:
  - the history of an entity;
  - the complete state of a version;
  - the diff of two versions (also of a version against its predecessor);
  - the lineage from an entity, with direction and depth only (a `GET` with query parameters).
- **Tab "History" on SCR-051 (D3):** the timeline of SCR-026 with filters, "Load more", the diff of a version, the complete state and "Compare". There is no "Restore" or "Partially restore", and no open issues of solutions. Restore markers are shown as text.
- **Tab "Lineage" on SCR-051 (D4):** the lineage graph from the entity with the direction and depth chosen by the reader. Nodes link to their portal view. There is no "Show details" (SCR-012), "Show lineage from here", type filter or data object choice. The tab exists for elements only, not for connections.
- **Router (D5):** a reader without `entity:read` who opens `/entities/{id}/history` or `/lineage?start={id}` is taken to the matching tab of the portal view; `portalTarget` reads the query of the route for this.

## Capabilities

### New Capabilities

- `portal/portal-entity-lineage-history`: the portal operations for the history, the versions and the lineage of an entity, and the tabs "History" and "Lineage" of SCR-051.

### Modified Capabilities

None. The history, version and lineage operations of the work area are unchanged, and the page of `portal/portal-entity-view` gains tabs specified in the new capability.

## Impact

- **Contract:** four new portal operations and two new audit channels `portal-history` and `portal-lineage` for override reads. No change to the work API.
- **Backend:** `PortalEntities` and a new `PortalLineage` call the existing history, version and lineage services with the reader's principal. Open issues are left out of the portal history. There is no migration.
- **Frontend:**
  - the timeline, diff and compare parts of `EntityHistoryPage.vue` become a component used by SCR-026 and the portal tab, with actions switched off;
  - `LineageView` gets an injectable loader and a portal mode;
  - the tabs on `PortalEntityPage.vue`;
  - `portalTarget`.
- **Docs:** user manual `usage/portal.md` en and de, the audit event catalog, SCREENS.md (SCR-051), notes in US-071, US-098 and US-065, and the sprint plan.
