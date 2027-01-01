# Proposal

## Why

Change 6 of S24, owner decision of 2026-12-23. Readers of the web portal work without the frame the client has: no explorer, no tabs, no properties. Persons who use both must look for the same things in different places. The portal gets the frame, read-only, and its explorer shows only what the reader may see.

## Traceability

| Artifact | Reference |
|---|---|
| Use Cases | [UC-25: Work in the main window](../../../../requirements/use-cases/UC-25-work-in-main-window.md) (A4), [UC-07: Dashboard in the web portal](../../../../requirements/use-cases/UC-07-create-and-use-dashboard.md) |
| User Story | [US-175: The same frame in the web portal](../../../../requirements/user-stories/US-175-portal-main-window.md) |
| Requirements | [REQ-219: Frame of the portal](../../../../requirements/req/REQ-219-portal-main-window.md), [REQ-220: The explorer of the portal reveals nothing hidden](../../../../requirements/req/REQ-220-portal-explorer-reveals-nothing.md), [REQ-160: Visibility on all read channels](../../../../requirements/req/REQ-160-visibility-on-all-read-channels.md), [REQ-130: Accessibility](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-032](../../../../adrs/ADR-032-authorization-model.md), [ADR-053](../../../../adrs/ADR-053-work-area-tabs.md) |
| Sprint / Milestone | S24 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Contract and backend:** two reads for `portal:read`: the navigation tree reduced to what the portal shows (D1), and the entities of a shared catalog by name (D2).
- **Frame:** a session with `portal:read` and without `entity:read` gets the menu bar, explorer, work area with tabs and properties panel (D3). **Changed behavior:** the properties panel shows on portal pages also for a person with `entity:read`.
- **Explorer of the portal:** the tab "Browser" with the categories Catalogs (each opens to its entities) and Dashboards, and the tab "Navigation tree" with the folders (D4).
- **Select and open:** in the portal a click on an entity name selects it, a double click or Enter opens its portal view with the overview in a tab (D5). **Changed behavior:** until now one click opened the portal view.
- **Properties panel of the portal:** read-only through portal operations only (D6).
- **Documentation:** SCR-010, SCR-050, SCR-051, SCR-053, SCR-055, manual in English and German, US-175, REQ-219, REQ-220.

## Capabilities

### New Capabilities

- `portal/portal-main-window`

### Modified Capabilities

- `platform/main-window`
- `navigation/solution-browser`
- `platform/message-log`
- `portal/portal-catalogs`
- `portal/portal-dashboards`
- `portal/portal-entity-view`
- `portal/portal-entity-lineage-history`

## Out of Scope

- Diagrams as pages of the portal (SCR-052) and therefore in its explorer.
- Dashboards as entries of the navigation tree (US-176, REQ-221).
- The message log for readers without `entity:read`; it stays with `entity:read`.
- Database changes: none.
