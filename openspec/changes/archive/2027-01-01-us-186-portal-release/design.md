# Design: US-186 Release the repository for the web portal

## Context

The portal has its own operations (`/portal/…`), served by six services in `app/portal`. Holders of `entity:read` may use them too. Live events and presence treat `portal:read` as a right to read entities, shared catalogs and dashboards.

Owner decisions 2027-01-01: the release is given for the repository, a solution or a plateau, not per diagram; notes on the same levels; the repository is released by default, everything else is not; the repository is released with `settings:manage`. Solutions and plateaus follow after S31.

## Decisions

### D1: Setting

`GET` and `PUT /admin/settings/portal-release` with `repositoryReleased` and `notesReleased`, both required, version in the `ETag`, as the other settings of SCR-038. Three columns of `system_settings`; without a settings row the defaults apply. The store lies in `core/portal`, because `app/live` needs it without depending on `app/portal`; `app/presence` owns no table (ADR-051) and asks `app/portal`.

Alternative: one value with three states (nothing, without notes, with notes). Rejected: the stored choice for the notes would be lost while the repository is not released.

### D2: The portal asks the release first

Every operation of every portal service asks before it reads anything. Lists are empty, a single object answers 404 like an unknown one, so an address does not reveal that something exists. This holds for holders of `entity:read` too: the portal shows everybody the same.

A test finds the services and their operations by reflection, so an operation added later cannot be forgotten.

### D3: Notes

`getPortalDiagramView` answers an empty list of notes unless repository and notes are released. The notes are dropped in the server, not hidden in the page. Comments are not part of the answer and stay so.

### D4: Open pages

A change of the setting is announced as `access_changed`; the pages, the explorer and the panel of the portal read again on it, the home page from now on too. Hints about changes and presence go to a holder of `portal:read` alone only while the repository is released.

### D5: Audit

`settings.portal-release-changed`, category `security`, severity `high` like the other settings that widen access; old and new values. A write that changes nothing keeps the version and audits nothing.

## Risks

- Readers lose sight of notes in embedded diagrams with this change. Intended; OEA is not in operation anywhere.
- One more read of the settings row per portal request: a read by primary key of a table with one row.
