# US-170: Work in One Main Window with Side Panels

**ID**: US-170
**Story Points**: 13
**Status**: done
**Sprint**: S24
**Implementation**: OpenSpec change `us-170-main-window` (owner decisions 2026-12-23)

## Story

As Kurt – Lead Enterprise Architect, I want a menu at the top, the explorer on the left, the work area in the middle and the properties of the selected entity on the right in every view, so that I find everything in the same place and keep my context.

## Reference

**Use Case**: [UC-25: Inspect, compare and correct the architecture in one main window](../use-cases/UC-25-work-in-main-window.md), [UC-13: Manage Navigation Tree](../use-cases/UC-13-manage-navigation-tree.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-207: One main window frame for every view](../req/REQ-207-main-window-frame.md), [REQ-208: Side panels collapse and change their width](../req/REQ-208-side-panels-collapse-resize.md), [REQ-209: Grouped menus with permission checks](../req/REQ-209-grouped-menu-bar.md), [REQ-210: Select with one click, open with a double click](../req/REQ-210-select-and-open-entity.md), [REQ-211: Properties panel shows the last selection](../req/REQ-211-properties-of-last-selection.md), [REQ-212: History shows versions and the state side by side](../req/REQ-212-history-versions-and-state.md), [REQ-225: Response time of the main window](../req/REQ-225-main-window-response-time.md), [REQ-138: Browser Panel Shows Solutions as the Primary Navigation Level](../req/REQ-138-explorer-solution-navigation.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (Same frame everywhere):

- Given: Kurt is logged in to the client
- When: he opens a catalog, a dashboard, a diagram, a solution or an administration page
- Then: the menu bar, the explorer, the work area and the properties panel are at the same place

**AC2** (Properties of the last selection):

- Given: the properties panel is open
- When: Kurt clicks an entity, a diagram, a catalog or a dashboard in the explorer or an entity in the work area
- Then: the panel shows the details of what he clicked last, and the work area stays as it is; when he only navigates, the panel keeps the last entity, diagram or table; without a selection it says that nothing is selected

**AC3** (Collapse and expand):

- Given: the explorer or the properties panel is expanded
- When: Kurt collapses it with its button or the keyboard
- Then: only a narrow strip with the button to expand it remains, and the work area takes the space

**AC4** (Change the width with the mouse):

- Given: a side panel is expanded
- When: Kurt drags its inner edge
- Then: the panel becomes wider or narrower within a minimum and a maximum width, and the work area never becomes narrower than its own minimum; the same is possible with the arrow keys on the edge, and a double click restores the default width

**AC5** (Kept):

- Given: Kurt changed the width or collapsed a panel
- When: he opens another page or starts the client again on this device
- Then: the panels are as he left them

**AC6** (Narrow window):

- Given: the window is too narrow for all areas
- When: Kurt opens a side panel
- Then: it lies over the work area and can be closed; nothing is cut off

**AC7** (Select and open):

- Given: an entity is listed in the explorer
- When: Kurt clicks it once, and then double-clicks it or presses Enter
- Then: the click only selects it, the double click or Enter opens its change history in the work area, while the panel shows its current state; catalogs, dashboards and diagrams open with one click as today

**AC8** (Grouped menus):

- Given: Kurt is logged in
- When: he looks at the menu bar
- Then: the entries of today are in a few menus that open with a click or the keyboard; an entry without permission and an empty menu are not shown; notifications, profile and logout stay on the right

**AC9** (History in the work area):

- Given: "SAP ERP" has several versions
- When: Kurt opens it with a double click and chooses a version
- Then: the versions stand on the right of the work area and the complete state at the chosen point in time on the left, at first of the newest version; an entity only proposed in a solution has exactly one entry, which is shown

## Technical Notes

- Owner decisions 2026-12-23: one click selects and a double click opens the change history (AC7), with the versions on the right and the state on the left (AC9); grouped menus (AC8); the panel follows the last click (AC2)
- Not part of this story: tabs in the work area (US-173, [ADR-053](../../adrs/ADR-053-work-area-tabs.md)), editing outside a diagram (US-174), the frame in the web portal (US-175)

- Affected screens: SCR-010 (main window, `legacy-mockup` until now), SCR-011, SCR-055, every page of the client
- The header links of today become the menu bar; every entry keeps its permission check
- The large entity details (SCR-012) stay for documentation, diagrams, history and connections; the panel links to them
- The details panel of the canvas (SCR-021) becomes the properties panel of the main window; its inputs, checks and offline behavior stay
- Widths are kept per device, not in the database
- Database changes: none

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-168 (presence in the headers of the same views)
- Blocks: US-171, US-172, US-173, US-174, US-175, US-176, US-177
