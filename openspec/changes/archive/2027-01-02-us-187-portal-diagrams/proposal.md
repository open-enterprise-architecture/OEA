# US-187 View diagrams in the web portal

## Why

Readers of the portal find catalogs, dashboards and entities, but a diagram only where a document embeds it, and there without a selection. Five older criteria wait for the same page: the n-connections (US-066 AC4, US-067 AC6), the responsible person (US-076), the process and its data objects (UC-10 AC7, REQ-077 AC9, REQ-081 AC8).

## What Changes

- New page SCR-052 `/portal/diagrams/{id}`: the diagram read-only with pan, zoom and "Fit", selection, n-connections, avatars and the released notes.
- Diagrams are listed on the home page of the portal, in the explorer and in the navigation tree.
- A block with a diagram in the documentation links to that page.
- **Correction:** released notes are drawn in embedded diagrams. Since US-186 the server answered them, but the page did not draw them.

Not included: diagrams of solutions and plateaus (US-188), comments, a search over the diagrams.

## Capabilities

### New Capabilities

- `portal/portal-diagrams`: list of the diagrams, the page SCR-052, selection and n-connections

### Modified Capabilities

- `portal/portal-entity-documentation`: the block links to the page and draws released notes
- `portal/portal-main-window`: tree, explorer and properties panel show diagrams

## Impact

- Contract: new `listPortalDiagrams`; `PortalTreeItem` with the type `diagram`
- Backend: `app/portal`, `core/navigation`; no change of the schema
- Frontend: `features/portal`, the canvas and its panel of the n-connections, routes
- Documentation: requirements, stories, screens, sprint plan, manual
