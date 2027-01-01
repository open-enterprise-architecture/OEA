# Proposal

## Why

S20 change 4, second part ([sprint plan](../../../../docs/sprint-plan.md)). After `us-071-portal-entity-view` a portal reader (`portal:read` without `entity:read`, e.g. the CIO) sees an entity on SCR-051 with its properties and connections, but not its documentation. US-071 AC5 asks for the documentation readable without an edit button in the web portal, US-072 AC5 for Mermaid and PlantUML rendered read-only there.

The owner decided on 2026-12-10 that SCR-051 shows the documentation, that entity mentions lead to the portal view, and that embedded OEA diagrams in the chapters are rendered read-only in the portal in change 4, not deferred to the diagram viewer SCR-052. Change 4 was split at the check of the cut: `us-071-portal-entity-view` (page, overview, connections, links from catalogs and dashboards), this change (the tab "Documentation"), then 4c `us-071-portal-entity-lineage-history`.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-071](../../../../requirements/user-stories/US-071-answer-arc42-question.md) AC5, [US-072](../../../../requirements/user-stories/US-072-arc42-mermaid-plantuml.md) AC5 |
| Requirements | REQ-069 (edit Arc42 documentation) AC7, REQ-068 (diagram rendering) AC7, REQ-070 (entity mentions), REQ-160 (visibility on all read channels), REQ-178 (outbound requests); UC-21 visibility |
| Use cases | [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md), UC-06 |
| Sprint | S20, change 4b (after `us-071-portal-entity-view`, before 4c `us-071-portal-entity-lineage-history`) |
| Owner decisions | 2026-12-10: SCR-051 shows the documentation; entry from mentions; embedded OEA diagrams rendered read-only in the portal in change 4. S9 (`s9-portal-catalogs`): the work API and the portal API stay apart |
| Screens | SCR-051 (tab "Documentation" added to the story), SCR-052 stays planned |
| ADRs | ADR-013 (spec-first), ADR-031 (screens) |

## What Changes

- **Portal API (D1, D2):** new read-only portal operations for the documents of an entity, a document with its chapters, a chapter, the names of mentioned entities (`POST /portal/entity-names`) and the planned `getPortalDiagramView` (`GET /portal/diagrams/{id}`) for embedded OEA diagrams. All need `portal:read` and show the current state of the repository only. `getRenderingCapabilities` and `renderPlantuml` accept `portal:read` besides `entity:read` instead of being duplicated.
- **Tab "Documentation" on SCR-051 (D3):** the documents of the entity read-only, the chapter tree and the selected chapter with Mermaid, PlantUML, the Draw.io preview and embedded OEA diagrams rendered, chapter references, and mentions as links to the portal view; tab, document and chapter in the URL.
- **Embedded OEA diagrams (D4):** `OeaDiagramBlock` reads the diagram through the portal and draws it with a non-interactive mode of `DiagramCanvas` (pan and zoom only; no selection, details panel, context menu or editing). No standalone portal diagram page (SCR-052).
- **Router (D5):** a reader without `entity:read` who opens a work-area documentation link (SCR-069) is taken to the portal view.

## Capabilities

### New Capabilities

- `portal/portal-entity-documentation`: the portal operations for the documentation of an entity and for embedded diagrams, and the tab "Documentation" of SCR-051.

### Modified Capabilities

None (the page of `portal/portal-entity-view` gains a tab, specified in the new capability).

## Impact

- **Contract:** five new portal operations, `getPortalDiagramView` implemented, `getRenderingCapabilities` and `renderPlantuml` also admit `portal:read`. No other change to the work API.
- **Backend:** `PortalEntities` gains the documentation and name reads, `PortalDiagrams` the diagram view; mappings shared with the work controllers; no migration.
- **Frontend:** a `portal` documentation adapter, injectable mention resolver and diagram loader, mention links through `PORTAL_ENTITY_LINK`, the non-interactive mode of `DiagramCanvas`, the tab on `PortalEntityPage.vue`, `portalTarget`.
- **Docs:** user manual `usage/portal.md` en/de, US-071, US-072, REQ-068 AC7 and REQ-069 AC7 notes, SCREENS.md (SCR-051 description).
