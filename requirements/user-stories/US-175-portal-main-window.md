# US-175: The Same Frame in the Web Portal

**ID**: US-175
**Story Points**: 8
**Status**: done
**Sprint**: S24
**Implementation**: OpenSpec change `us-175-portal-frame` – `getPortalTree` (`GET /portal/tree`) and `listPortalCatalogEntities` (`GET /portal/catalogs/{id}/entities`), the frame for a session with `portal:read` only (`isPortalSession`), the explorer of the portal (`PortalBrowser`, `PortalTree`), the read-only properties panel (`PortalProperties`), names of entities as controls (click selects, double click opens the portal view), the tabs of a portal session

## Story

As Kurt – Lead Enterprise Architect, I want the web portal to have the same frame as the client, so that readers find everything in the same place.

## Reference

**Use Case**: [UC-25: Inspect, compare and correct the architecture in one main window](../use-cases/UC-25-work-in-main-window.md), [UC-07: Create, Configure and Use a Dashboard in the Web Portal](../use-cases/UC-07-create-and-use-dashboard.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-219: The web portal uses the frame of the main window, read-only](../req/REQ-219-portal-main-window.md), [REQ-220: The explorer of the portal reveals nothing hidden](../req/REQ-220-portal-explorer-reveals-nothing.md), [REQ-160: Property Visibility Enforced on Every Read Channel](../req/REQ-160-visibility-on-all-read-channels.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (Same frame):

- Given: a reader with only `portal:read` opens the web portal
- When: a page is shown
- Then: the menu bar, the explorer, the work area and the properties panel are at the same places as in the client

**AC2** (Explorer of the portal):

- Given: the reader opens the explorer
- When: it is loaded
- Then: it contains exactly what the portal shows this reader: shared catalogs with their entities, shared and own dashboards, and the folders that hold them; no solutions, no folder without such content and no entry he may not open

**AC3** (Read-only):

- Given: the reader selects an entity
- When: the panel shows it
- Then: all values are read-only, a value he may not read is shown as "Restricted", and no action changes data

**AC4** (Panels and tabs):

- Given: the reader collapses a panel, changes its width or opens several objects
- When: he continues to work
- Then: it behaves as in the client (US-170, US-173)

**AC5** (Nothing revealed):

- Given: an entity or a name is not visible to the reader
- When: the explorer, the panel or a menu is loaded
- Then: the answers of the server contain neither the object nor its name

**AC6** (Open and select):

- When: Petra clicks an entity in a catalog of the portal, and then double-clicks it
- Then: the click shows it in the panel and leaves page and sorting of the catalog; the double click opens its portal view in a tab of its own

**AC7** (Follow changes):

- When: someone deletes the selected object or changes a dashboard
- Then: the panel says that the object is not available, and the explorer shows the current state without a reload

## Technical Notes

- Owner decision 2026-12-23: the web portal gets the frame as well
- Owner decisions 2026-12-25: a click selects, a double click opens the portal view with its overview; the explorer has lists and folders; it lists only entities of shared catalogs, also for entries of the navigation tree
- The explorer reads with `entity:read` today; the portal needs reads of its own for `portal:read`, so the change adds operations to the contract with their authorization tests
- The portal keeps running under its content security policy
- Affected screens: SCR-050, SCR-051, SCR-053
- Database changes: none

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-170, US-173
- Blocks: none
