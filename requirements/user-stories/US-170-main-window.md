# US-170: Work in One Main Window with Side Panels

**ID**: US-170
**Story Points**: 13
**Status**: backlog
**Sprint**: S24

## Story

As Kurt – Lead Enterprise Architect, I want a menu at the top, the explorer on the left, the work area in the middle and the properties of the selected entity on the right in every view, so that I find everything in the same place and keep my context.

## Reference

**Use Case**: [UC-13: Manage the navigation tree](../use-cases/UC-13-manage-navigation-tree.md), [UC-06: Catalog](../use-cases/UC-06-create-and-use-catalog.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (Same frame everywhere):

- Given: Kurt is logged in to the client
- When: he opens a catalog, a dashboard, a diagram, a solution or an administration page
- Then: the menu bar, the explorer, the work area and the properties panel are at the same place

**AC2** (Properties of the selected entity):

- Given: the properties panel is open
- When: Kurt selects an entity in the explorer, a catalog, a diagram or a solution
- Then: the panel shows its properties, and the work area stays as it is; without a selection it says that nothing is selected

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

## Technical Notes

- Affected screens: SCR-010 (main window, `legacy-mockup` until now), SCR-011, SCR-055, every page of the client
- The header links of today become the menu bar; every entry keeps its permission check
- The large entity details (SCR-012) stay for documentation, diagrams, history and connections; the panel links to them
- The details panel of the canvas (SCR-021) becomes the properties panel of the main window; its inputs, checks and offline behavior stay
- Widths are kept per device, not in the database
- The read-only web portal keeps its pages; whether it gets the frame is decided when the change is cut
- Database changes: none

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-168 (presence in the headers of the same views)
- Blocks: US-171, US-172
