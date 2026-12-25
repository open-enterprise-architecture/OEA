# US-176: Find Dashboards in the Explorer

**ID**: US-176
**Story Points**: 5
**Status**: done
**Sprint**: S24
**Implementation**: OpenSpec change `us-176-dashboards-in-explorer` – the browser category `dashboards` with the required count `currentState.dashboards` (`GET /views/browser`, `GET /views/browser/items`), the item type `dashboard` of the navigation tree (migration V79, soft reference by `referenceId`), `dashboardId` in the portal tree, "Place in navigation" on the dashboard page, the live update of browser and tree (hint with a dashboard, deferred during drag, dialog and write) and the entries of SCR-055

## Story

As Kurt – Lead Enterprise Architect, I want to find dashboards in the explorer next to catalogs and diagrams, so that I open every view from the same place.

## Reference

**Use Case**: [UC-07: Create, Configure and Use a Dashboard in the Web Portal](../use-cases/UC-07-create-and-use-dashboard.md), [UC-13: Manage Navigation Tree](../use-cases/UC-13-manage-navigation-tree.md), [UC-25: Inspect, compare and correct the architecture in one main window](../use-cases/UC-25-work-in-main-window.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-218: Dashboards in the explorer](../req/REQ-218-explorer-lists-dashboards.md), [REQ-221: Dashboards as entries of the navigation tree](../req/REQ-221-dashboard-in-navigation-tree.md), [REQ-139: Every Solution Has an Auto-Generated Base Structure in the Explorer](../req/REQ-139-solution-base-structure-explorer.md), [REQ-095: Navigation tree items as soft references](../req/REQ-095-navigation-tree-item-soft-reference.md)

## Acceptance Criteria

**AC1** (Category in the browser):

- Given: Kurt sees 3 dashboards
- When: he opens "Current state" in the tab "Browser"
- Then: the category "Dashboards" shows the count 3 and lists them by name in pages with "Load more"; without dashboards it is greyed out, not hidden

**AC2** (Only what the reader sees):

- Given: there are shared dashboards, a personal one of Kurt and a personal one of Michael
- When: Kurt opens the category
- Then: it counts and lists the shared ones and his own; neither the count nor the list reveals the one of Michael

**AC3** (Open and select):

- Given: a dashboard is listed in the explorer
- When: Kurt clicks it once
- Then: it opens in the work area, and the properties panel shows its details, as for catalogs and diagrams

**AC4** (Place in the navigation tree):

- Given: Kurt holds `viewpoint:manage`
- When: he chooses "Place in navigation" on the page of a shared dashboard and picks a folder
- Then: the folder lists the dashboard as its last entry; a second entry of it in the same folder is rejected, and a person without the permission is not offered the action

**AC5** (Deleted dashboard):

- Given: a dashboard is placed in a folder
- When: it is deleted
- Then: its entry is left out of the navigation tree, as for a catalog or diagram, and the category no longer counts it; another person's personal dashboard is left out of the tree as well

## Technical Notes

- Owner decision 2026-12-23: dashboards appear in the explorer
- The browser and the navigation tree know no dashboards today: the contract gets the category and the item type (spec-first, ADR-013), with the authorization of the dashboards (`entity:read`; personal ones only for their owner, as for catalogs)
- Live updates of the explorer include dashboards (US-167)
- Affected screens: SCR-010, SCR-055, SCR-056
- Database changes: `tree_node_items.item_type` accepts `dashboard`; update `docs/data-model.puml` and the business object of the navigation tree

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-170
- Blocks: none
