# US-186 Release the repository for the web portal

## Why

The web portal shows every shared catalog, dashboard and entity as soon as it exists, and the sticky notes of embedded diagrams with it. Nobody can decide that the architecture is not ready for readers yet, and remarks of the team reach them (REQ-242).

## What Changes

- New setting "Web portal" in the system settings with two switches: release of the repository (on by default) and of the sticky notes of its diagrams (off by default).
- Without the release of the repository the portal is empty and its objects do not exist, for every reader. The work area is unchanged.
- **Changed behaviour:** sticky notes disappear from embedded diagrams in the portal until they are released.
- Open pages, live updates and presence follow the release.
- New audit event `settings.portal-release-changed`.

Not included: the view of diagrams in the portal (US-187), the release of solutions and plateaus (US-188, sprint S31b).

## Capabilities

### New Capabilities

- `portal/portal-release`: release of the repository and of its notes for the web portal, and the section on SCR-038

### Modified Capabilities

- `portal/portal-entity-documentation`: embedded diagrams show notes only when they are released

## Impact

- Contract: `getPortalReleaseSettings`, `updatePortalReleaseSettings`
- Backend: `app/portal`, `core/portal`, `app/live`, `app/presence`; three columns of `system_settings`
- Frontend: SCR-038, home page of the portal
- Documentation: REQ-242, US-186 to US-188, sprint plan, audit events, screens, manual
