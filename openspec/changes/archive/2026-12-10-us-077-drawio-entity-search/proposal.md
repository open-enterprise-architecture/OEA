# Proposal

## Why

S20 change 2b ([sprint plan](../../../../docs/sprint-plan.md), owner decisions 2026-12-07), split off from `us-073-entity-mentions`. A Draw.io diagram in a chapter names entities of the repository in its shape labels; the author types those names by hand and gets them wrong. US-077 and REQ-070 ask for the entity search while a label is edited, by typing `[[`.

## Traceability

| Artifact | Reference |
|---|---|
| User story | [US-077](../../../../requirements/user-stories/US-077-embed-drawio-diagram.md) (entity autocomplete in shape labels) |
| Requirements | [REQ-070](../../../../requirements/req/REQ-070-entity-mention-autocomplete.md) (Draw.io context), [REQ-078](../../../../requirements/req/REQ-078-embed-drawio.md), [REQ-180](../../../../requirements/req/REQ-180-safe-rendering-user-content.md) AC3 |
| Use case | [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md) |
| Sprint | S20, change 2b (after 2a `us-073-entity-mentions`, whose searches it reuses) |
| Owner decisions | 2026-12-07: a plugin in the shipped Draw.io container offers the search in the label through the `postMessage` bridge; with an external Draw.io URL there is no search; licensing must stay stable (own AGPL plugin, official image unmodified and not redistributed, no own image). Answer "Plugin trotzdem" (2026-12-07): the plugin is wanted even though it relies on Draw.io internals and gives up `offline=1` |
| Screens | SCR-069 (Draw.io editor modal), SCR-038 (system settings, section "Diagram rendering") |

## What Changes

- **Plugin (D1, D3):** `deploy/drawio/oea-entity-search.js`, OEA code under AGPL-3.0, mounted read-only into the official pinned `jgraph/drawio` container by `compose.yaml` and loaded by the editor's own plugin mechanism. Typing `[[` in a label being edited opens a list under the label; a selection replaces `[[query` with the plain entity name.
- **Bridge (D4):** the plugin sends only search queries to the OEA window, and the OEA window answers only with names and metatypes. Both sides check the origin and the window strictly. The OEA window runs the searches of change 2a, in a solution document the solution search.
- **Setting (D5):** "Entity search in Draw.io labels" in the diagram rendering settings (SCR-038), off by default. It is meant only for the shipped container. With the setting on, the embed URL loads the plugin and leaves out `offline=1`. With it off, or with an external Draw.io URL, nothing changes and there is no search (documented). The connection test also checks the plugin.
- **No foreign hosts without `offline=1` (D2):** a strict CSP for the editor origin (`DRAWIO_CSP_HEADER` in `compose.yaml`), together with `stealth=1`.
- **Breakage detection (D7):** a Playwright smoke test against the pinned image in CI, run on every change of the digest, the plugin or the bridge. It is backed by the connection test and a documented manual check.
- **Accepted risks** (owner decision): the plugin uses Draw.io internals and may break on image updates.
- **US-077 and REQ-070:** the Draw.io parts are realigned to this way.

## Capabilities

### New Capabilities

none

### Modified Capabilities

- `repository/documentation-rendering`: new requirement "Entity search in Draw.io labels".
- `platform/diagram-rendering-settings`: new requirement "Draw.io entity search setting".
- `platform/deployment`: new requirement "Draw.io entity search plugin".

## Impact

- Contract: `drawioEntitySearch` in `DiagramRenderingSettings` and `RenderingCapabilities`, `plugin-missing` in `RenderingFailureReason`.
- Backend: the setting (migration V64, audit with the other diagram rendering settings).
- Deployment: `compose.yaml` (`drawio` volume and `DRAWIO_CSP_HEADER`), `deploy/drawio/oea-entity-search.js`.
- Frontend: `bridge.ts`, `DrawioEditorModal.vue`, the Draw.io connection test, SCR-038, i18n.
- CI: a workflow with the Playwright smoke test against the pinned image.
- Manual (en/de): *Documenting entities* and the administration page "Diagram rendering".
- Licensing: no change; ADR-043 point 4 stays as it is (D6).
