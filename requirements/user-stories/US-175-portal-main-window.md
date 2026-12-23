# US-175: The Same Frame in the Web Portal

**ID**: US-175
**Story Points**: 8
**Status**: backlog
**Sprint**: S24

## Story

As Kurt – Lead Enterprise Architect, I want the web portal to have the same frame as the client, so that readers find everything in the same place.

## Reference

**Use Case**: [UC-06: Catalog](../use-cases/UC-06-create-and-use-catalog.md), [UC-07: Dashboard](../use-cases/UC-07-create-and-use-dashboard.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-160: Property Visibility Enforced on Every Read Channel](../req/REQ-160-visibility-on-all-read-channels.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (Same frame):

- Given: a reader with only `portal:read` opens the web portal
- When: a page is shown
- Then: the menu bar, the explorer, the work area and the properties panel are at the same places as in the client

**AC2** (Explorer of the portal):

- Given: the reader opens the explorer
- When: it is loaded
- Then: it contains exactly what the portal shows this reader: shared catalogs, shared and own dashboards and their entities; no solutions and no folder or entry he may not open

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

## Technical Notes

- Owner decision 2026-12-23: the web portal gets the frame as well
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
