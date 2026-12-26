# US-072: Embed Mermaid and PlantUML Diagrams in an Arc42 Answer

**ID**: US-072
**Story Points**: 5
**Status**: done
**Sprint**: S19
**Implementation**: OpenSpec changes `us-071-entity-documentation` (AC1, AC4), `us-078-plantuml-drawio` (AC2, AC3) and `us-071-portal-entity-documentation` (AC5)

## Story

As a Solution Architect, I want to write Mermaid and PlantUML code blocks in an Arc42 answer that are rendered as diagrams immediately, so that I can maintain the context view, building block view, and deployment view as diagram-as-code without opening a separate tool.

## Reference

**Use Case**: [UC-09](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: Michael – Solution Architect (SH-04)
**Requirements**: [REQ-068](../req/REQ-068-arc42-wysiwyg-editor.md), [REQ-178](../req/REQ-178-outbound-request-controls.md), [REQ-180](../req/REQ-180-safe-rendering-user-content.md)

## Acceptance Criteria

Realigned on 2026-12-05 to changes `us-071-entity-documentation` and `us-078-plantuml-drawio` (owner decisions 2026-12-05): the blocks are in the content of a chapter of the documentation of an entity (SCR-069), PlantUML is rendered through a server that an administrator configures in the system settings (SCR-038), and there is no WASM rendering.

**AC1** (Mermaid rendered):

- When: Michael types a ```mermaid block with a C4Context diagram
- Then: The diagram is displayed inline as SVG; no raw code

**AC2** (PlantUML rendered):

- When: Michael types a ```plantuml block with a sequence diagram
- Then: The diagram is rendered as SVG through the configured PlantUML server (the source passes the backend under the outbound request controls, the SVG is sanitized in the client); a source with an `!include` or `!import` directive is rejected

**AC3** (Fallback without PlantUML server):

- When: No PlantUML server is configured, or the server cannot render
- Then: Raw code is displayed + warning icon and the reason ("PlantUML rendering is not configured" without a server); no app crash and no request leaves the instance without a server

**AC4** (Code edit toggle):

- When: Michael clicks a rendered Mermaid diagram → "Edit code"
- Then: The code editor opens; saving re-renders

**AC5** (Web portal reads diagrams):

- When: The CIO opens the Arc42 tab in the web portal
- Then: Mermaid and PlantUML are rendered read-only; no editor

## Implementation Notes

Realized in part by the changes `us-071-entity-documentation` (S19; AC1, AC4: Mermaid) and `us-078-plantuml-drawio` (S19; AC2, AC3: PlantUML, REQ-068, REQ-178); AC5 is realized by the change `us-071-portal-entity-documentation` (S20): the tab "Documentation" of the portal view SCR-051 renders Mermaid, PlantUML, the Draw.io preview and the OEA diagrams embedded in the chapters read-only (`getPortalDiagramView`, pan and zoom only; `getRenderingCapabilities` and `renderPlantuml` accept `portal:read`).

## Definition of Done

- [ ] AC1–AC5 fulfilled
- [ ] Tests: Mermaid rendering, PlantUML rendering, fallback, toggle, web portal
- [ ] SVG sanitized (XSS prevention verified)
- [ ] Code review; linter green; entered in trace matrix
