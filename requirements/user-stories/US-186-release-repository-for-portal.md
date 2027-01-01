# US-186: Release the Repository for the Web Portal

**ID**: US-186
**Story Points**: 5
**Status**: done
**Sprint**: S29

## Story

As Max – platform administrator, I want to decide whether the web portal shows the repository and the notes of its diagrams, so that readers see the architecture only when it is ready for them.

## Reference

**Use Case**: [UC-06: Create, Configure and Use an Architecture Catalog](../use-cases/UC-06-create-and-use-catalog.md) (A8)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-242: Release of content for the web portal](../req/REQ-242-release-for-web-portal.md), [REQ-229: Read shared catalogs and entities in the web portal](../req/REQ-229-portal-catalogs-and-entities.md)

## Acceptance Criteria

**AC1** (Start values):

- Given: a new instance
- When: Max opens the section "Web portal" of the system settings
- Then: the repository is released and the sticky notes are not

**AC2** (End the release):

- When: he switches the release of the repository off
- Then: the portal shows no catalog, no dashboard and no folder, and an address of a catalog, a dashboard, an entity or a diagram answers "not found", also for people who work in the application

**AC3** (Work area):

- Given: the repository is not released
- When: Kurt opens a catalog in the application with `entity:read`
- Then: he sees it as before

**AC4** (Notes):

- Given: a diagram with a sticky note is embedded in the documentation of an entity
- When: Petra opens the chapter in the portal
- Then: the diagram is drawn without the note; after the release of the notes it is drawn with it; without the release of the repository the release of the notes has no effect

**AC5** (Open pages):

- Given: Petra has the portal open
- When: the release changes
- Then: her page follows without a reload

**AC6** (Permission and conflict):

- When: a person without `settings:manage` reads or changes the setting, or somebody saves an outdated state
- Then: the answer is 403 or 412, and nothing changes

**AC7** (Audit):

- When: the setting changes
- Then: it is audited with old and new values

## Technical Notes

- API endpoints: `getPortalReleaseSettings`, `updatePortalReleaseSettings`; screen SCR-038
- Diagrams embedded in the documentation of an entity are always drawn there and need no release of their own; comments never appear in the portal

## Owner Decisions

- 2027-01-01: the release is given for the repository, a solution or a plateau, not per diagram; notes on the same levels
- 2027-01-01: the repository is released by default, everything else is not
- 2027-01-01: the repository is released by administrators with `settings:manage`

## Implementation

- Implemented by: OpenSpec change `us-186-portal-release`
- Verification status: verified
