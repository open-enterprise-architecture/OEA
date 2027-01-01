# Proposal

## Why

Change 4 of S24: the properties panel shows the selected object in every view, but outside a diagram it is read-only. A wrong value noticed in a catalog, a dashboard, the lineage or the change history can only be corrected through a diagram, a solution or an import. The owner decided on 2026-12-23 that the panel can be edited everywhere.

## Traceability

| Artifact | Reference |
|---|---|
| Use Cases | [UC-25: Inspect, compare and correct the architecture in one main window](../../../../requirements/use-cases/UC-25-work-in-main-window.md), [UC-06: Create, Configure and Use an Architecture Catalog](../../../../requirements/use-cases/UC-06-create-and-use-catalog.md) |
| User Story | [US-174: Edit the Selected Entity in the Properties Panel Everywhere](../../../../requirements/user-stories/US-174-edit-in-properties-panel.md) |
| Requirements | [REQ-215: Edit in the properties panel](../../../../requirements/req/REQ-215-edit-in-properties-panel.md), [REQ-216: Unsaved inputs](../../../../requirements/req/REQ-216-unsaved-inputs-protected.md), [REQ-162: Property write protection](../../../../requirements/req/REQ-162-property-write-protection-all-paths.md), [REQ-160: Visibility on all read channels](../../../../requirements/req/REQ-160-visibility-on-all-read-channels.md), [REQ-130: Accessibility](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| Sprint / Milestone | S24 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Contract (D1 to D3):** `patchEntity` is implemented (`If-Match`, only the sent fields); `EntityDetails` and `SolutionEntityDetails` say what the caller may change; new operation `updateCatalog` for name and description, which had no operation so far.
- **Backend (D1 to D3):** the single change runs through the write path of a diagram save (checks, version, history, audit); no database change.
- **Lock order (D10):** entity writes, diagram saves with parents and the plateau go-live take every lock before their first audit event, so that a write from the panel cannot deadlock with them.
- **Panel (D4 to D6):** inputs for an entity of the repository, in a solution and for a proposed entity, saved with "Save"; the merge and the notices of US-168.
- **Unsaved inputs (D7):** another selection, a logout and the closing of the browser tab ask first; the end of a session loses nothing.
- **Diagram, catalog, dashboard (D8):** name and description in the panel.
- **Views (D9):** every open view shows a saved change, now also the lineage.
- **Documentation:** SCR-010, SCR-020, SCR-055, SCR-061, manual in English and German, audit event catalog.

## Capabilities

### New Capabilities

- `platform/properties-editing`

### Modified Capabilities

- `platform/main-window`, `platform/work-area-tabs`, `repository/entity-write`, `repository/entity-details`, `catalog/catalog-definition`

## Out of Scope

- The panel of a diagram canvas: inputs, checks, offline and saving with the diagram stay as they are.
- Parent, logical flag, lifecycle, external ID and the ends of a connection: they have their own operations or follow later.
- Changing a connection inside a solution: a solution captures changes of elements only (US-041).
- Editing in the web portal (US-175) and saving offline outside a diagram (US-169).
- The message log for rejected values (US-172).
