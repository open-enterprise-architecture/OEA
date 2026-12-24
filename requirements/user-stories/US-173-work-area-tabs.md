# US-173: Keep Several Objects Open in Tabs, Also Side by Side

**ID**: US-173
**Story Points**: 13
**Status**: done
**Sprint**: S24
**Implementation**: OpenSpec change `us-173-work-area-tabs` ([ADR-053](../../adrs/ADR-053-work-area-tabs.md), owner decisions 2026-12-23 and 2026-12-24)

## Story

As Kurt – Lead Enterprise Architect, I want what I open to appear in a new tab of the work area, and to place tabs next to each other, so that I compare and switch without leaving the one browser tab.

## Reference

**Use Case**: [UC-25: Inspect, compare and correct the architecture in one main window](../use-cases/UC-25-work-in-main-window.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-213: Opened objects stay in tabs of the work area](../req/REQ-213-work-area-tabs.md), [REQ-214: Tabs side by side in the work area](../req/REQ-214-work-area-side-by-side.md), [REQ-216: Unsaved inputs are never lost silently](../req/REQ-216-unsaved-inputs-protected.md), [REQ-225: Response time of the main window](../req/REQ-225-main-window-response-time.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (Open in a tab):

- Given: Kurt has a catalog open
- When: he opens an entity with a double click
- Then: its change history opens in a new tab of the work area in the same browser tab, the catalog stays open in its tab, and the properties panel shows the current state of the entity

**AC2** (Already open):

- Given: "SAP ERP" is open in a tab
- When: Kurt opens it again
- Then: its tab becomes active, no second one appears

**AC3** (Switch):

- Given: several tabs are open
- When: Kurt switches between them with the mouse or the keyboard
- Then: each shows the state he left it in: filter, scroll position, section and inputs not saved yet

**AC4** (Side by side):

- Given: two tabs are open
- When: Kurt drags one to the side of the work area, or chooses "Move to the side" in its menu
- Then: both are visible next to each other, the border between them can be moved, and one of them is the active one

**AC5** (Close):

- Given: a tab holds inputs that are not saved
- When: Kurt closes it
- Then: he is asked first; a tab without such inputs closes at once

**AC6** (Address and reload):

- Given: several tabs are open
- When: Kurt reloads the page, uses "Back" or opens a link to an object
- Then: the address names the active tab, "Back" returns to the one before, and after a reload the tabs of this browser tab are open again

**AC7** (Panel):

- Given: two tabs are side by side
- When: Kurt clicks an entity in one of them
- Then: the properties panel shows that entity

**AC8** (Narrow window):

- Given: the window is too narrow for two areas
- When: tabs are side by side
- Then: they are shown as tabs of one area, and nothing is lost

## Technical Notes

- Owner decision 2026-12-23: everything stays in the same browser tab, and the person places the tabs next to each other by hand
- Owner decisions 2026-12-24: every page gets its own tab (lists and administration pages included), there is no limit of open tabs and none closes by itself, and the target times of REQ-225 are binding
- Architecture: [ADR-053](../../adrs/ADR-053-work-area-tabs.md) – pages stay mounted with a router and a route each, the address names the active tab, tabs in the background hold no connections
- Affected screen: SCR-010
- Database changes: none

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-170
- Blocks: none
