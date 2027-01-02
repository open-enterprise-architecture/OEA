---
title: Web portal
covers:
  screens: [SCR-038]
  stories: [US-186]
---

# Web portal

You decide whether the [portal](../usage/portal) shows the repository. You need the permission `settings:manage`.

1. Open **System settings** (route `/admin/settings`).
2. In the section **Web portal**, set the two switches.
3. Choose **Save**.

| Switch | At the start | Effect |
|---|---|---|
| **Release the repository for the web portal** | on | The portal shows the shared catalogs, the dashboards, the navigation tree, the entities and the diagrams of the repository |
| **Release the sticky notes of the diagrams** | off | The portal shows the [sticky notes](../usage/diagrams#notes) of the diagrams too. Without the release of the repository this switch has no effect and is disabled; it keeps its value |

## Without the release

- The portal shows no catalog, no diagram, no dashboard and no folder to anybody, and the address of a catalog, a dashboard, an entity or a diagram in the portal says that it was not found. This also holds for people who can work in the application.
- The application itself does not change: whoever holds `entity:read` sees everything there as before.

A change takes effect at once. Pages of the portal that are open follow without a reload.

Comments in diagrams and documents never appear in the portal. The [visibility of properties](./property-visibility) applies in the portal regardless of the release.

Every change is recorded in the [audit log](./audit-log) as `settings.portal-release-changed` with the old and the new values.

## Through the API

`GET /admin/settings/portal-release` returns `repositoryReleased` and `notesReleased` with the version in the `ETag`; `PUT` changes both and needs the version in `If-Match`.
