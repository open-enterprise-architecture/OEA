---
id: US-077
title: Embed a Draw.io Diagram in Arc42 Documentation
use_case: UC-09
requirement: REQ-078
priority: should
status: in-progress
story_points: 8
created: 2026-06-26
---

# US-077: Embed a Draw.io Diagram in Arc42 Documentation

**As** a Solution Architect (Michael, SH-04)  
**I want** to embed a Draw.io diagram in an Arc42 documentation answer and edit it directly in the tool,  
**so that** I can maintain detailed component diagrams and deployment topologies directly in the architecture documentation without a screenshot workaround.

## Acceptance Criteria

- [ ] The Arc42 WYSIWYG editor offers the code block type `drawio` (via `/` slash command or toolbar dropdown)
- [ ] An empty `drawio` block shows a placeholder with an "Open in Draw.io" button
- [ ] Clicking "Open in Draw.io" opens the draw.io editor modal (embed.diagrams.net or self-hosted)
- [ ] After saving in the draw.io editor, the XML is stored in the block and rendered as SVG
- [ ] The SVG preview in read view is correct and visible without XML text
- [x] Typing `[[` in a shape label in the draw.io editor (container shipped with OEA, setting "Entity search in Draw.io labels" on) opens entity autocomplete; selection inserts the entity name as plain text
- [ ] Draw.io XML is sanitized before rendering (no script tags, no javascript: URIs) — AC6 REQ-078
- [ ] Web portal: SVG visible read-only; no editor button
- [ ] Configurable `drawioEditorUrl` (env/MetamodelConfiguration) for air-gapped deployments

## Implementation Notes

Realigned on 2026-12-05 to change `us-078-plantuml-drawio` (owner decisions 2026-12-05): the block is in the content of a chapter of the documentation of an entity (SCR-069); the editor URL is a system setting of an administrator (SCR-038, section "Diagram rendering"), and the `drawio` service of `compose.yaml` is the editor shipped with the deployment. The preview is drawn within the instance by `@maxgraph/core` in a sandboxed frame (stencil shapes of the draw.io libraries are drawn as rectangles). "Open in Draw.io" and "Insert Draw.io diagram" need `entity:write`, a writable document and a configured editor URL; without the URL the block shows only its preview. The entity autocomplete in labels was realized on 2026-12-10 by change `us-077-drawio-entity-search`: a plugin of OEA (`deploy/drawio/oea-entity-search.js`) in the shipped container, switched on by the setting "Entity search in Draw.io labels" (SCR-038, off by default); with an external Draw.io URL there is no search. The web portal (SCR-051) follows with a later change.

## Technical Notes

- draw.io embed API: `postMessage` protocol; TipTap CodeBlock with language `drawio`
- Viewer: `draw.io-viewer-static.min.js` (shipped locally)
- Sanitizing: DOMParser → whitelist traversal before rendering and before saving

## Out of Scope

- ~~Automatic synchronization of shape labels with OEA entity names on rename~~ – realized by [US-180](US-180-drawio-label-names.md) (S23, owner decisions 2026-12-26)
- Import of existing `.drawio` files as file upload (separate feature)
