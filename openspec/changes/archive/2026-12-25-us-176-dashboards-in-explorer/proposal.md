# Proposal

## Why

Change 7 and last change of S24, owner decision of 2026-12-23. Dashboards are the only view that cannot be found in the explorer: catalogs and diagrams have a category in the browser and can be placed in the navigation tree, dashboards have only their list page.

## Traceability

| Artifact | Reference |
|---|---|
| Use Cases | [UC-07: Dashboard in the web portal](../../../../requirements/use-cases/UC-07-create-and-use-dashboard.md), [UC-13: Manage navigation tree](../../../../requirements/use-cases/UC-13-manage-navigation-tree.md), [UC-25: Work in the main window](../../../../requirements/use-cases/UC-25-work-in-main-window.md) |
| User Story | [US-176: Find dashboards in the explorer](../../../../requirements/user-stories/US-176-dashboards-in-explorer.md) |
| Requirements | [REQ-218: Dashboards in the explorer](../../../../requirements/req/REQ-218-explorer-lists-dashboards.md), [REQ-221: Dashboards as entries of the navigation tree](../../../../requirements/req/REQ-221-dashboard-in-navigation-tree.md), [REQ-095: Soft references](../../../../requirements/req/REQ-095-navigation-tree-item-soft-reference.md), [REQ-139: Base structure of the explorer](../../../../requirements/req/REQ-139-solution-base-structure-explorer.md), [REQ-220: The explorer of the portal reveals nothing hidden](../../../../requirements/req/REQ-220-portal-explorer-reveals-nothing.md) |
| ADRs | [ADR-013](../../../../adrs/ADR-013-api-style.md), [ADR-032](../../../../adrs/ADR-032-authorization-model.md) |
| Sprint / Milestone | S24 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Browser:** "Current state" gets the category "Dashboards" with count and pages (D1, D2).
- **Navigation tree:** a dashboard can be placed as an entry; the dashboard page offers "Place in navigation" (D3).
- **Live update:** the explorer follows changes of dashboards (D4).
- **Portal:** the navigation tree of the portal shows placed dashboards the reader may see (D5).
- **Database:** migration V79 allows the item type `dashboard`.
- **Documentation:** SCR-010, SCR-024, SCR-055, SCR-056, manual in English and German, data model, business object tree node, US-176, REQ-218, REQ-221.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `navigation/solution-browser`
- `navigation/navigation-tree`
- `portal/portal-main-window`

## Out of Scope

- Live update of the explorer for catalogs, diagrams, entities and solutions.
- Dashboards of a solution or plateau: a solution keeps the category Components only.
- Cleaning up entries whose dashboard is gone: they stay stored and hidden, as those of catalogs.
