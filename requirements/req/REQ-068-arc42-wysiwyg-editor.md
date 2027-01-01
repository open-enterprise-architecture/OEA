---
id: REQ-068
title: Arc42 WYSIWYG editor with Mermaid and PlantUML rendering
type: functional
priority: should
status: realized
version: 0.6.0
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-09
  business_objects:
    - arc42
  stakeholders:
    - SH-04
  concept: []
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-068: Arc42 WYSIWYG editor with Mermaid and PlantUML rendering

## Statement

**Realization (2026-12-05):** change `us-071-entity-documentation` realizes the editor over the Markdown of a chapter with Mermaid (AC1, AC4 as a toggle between editor and preview, AC5, AC6, AC9, AC10) and embedded OEA diagrams; change `us-078-plantuml-drawio` realizes **PlantUML** (AC2, AC3, AC8): the backend forwards the source to the PlantUML server that an administrator configures in the system settings (container `plantuml` of `compose.yaml`, or an operator-hosted server), under the outbound request controls of REQ-178, and the client sanitizes the SVG. There is **no WASM rendering**; without a configured server the code is shown with a warning icon and "PlantUML rendering is not configured", and no request leaves the instance. The content is that of a chapter of the documentation of an entity (REQ-132); the Arc42 answer entity of the original wording is replaced by it.

The system MUST provide a WYSIWYG editor for the `content` field of an Arc42MetaObject entity that supports Markdown formatting, `mermaid` code blocks and `plantuml` code blocks. Mermaid blocks MUST be rendered client-side as SVG with Mermaid's strict security level and without honoring init directives. PlantUML blocks MUST be rendered as SVG through a PlantUML server that an administrator configures (WASM client rendering is not provided); by default no diagram source leaves the instance, and no server is preconfigured. All rendered output MUST pass the allowlist sanitizer of REQ-180. On a rendering error, the raw code MUST be displayed as a fallback.

## Rationale

Arc42 thrives on diagrams: context boundary, building block view, deployment view are all visual. Without diagram rendering in the editor, Arc42 in OEA would be mere prose. Mermaid and PlantUML are the two dominant diagram-as-code formats in the solution architecture field; both must be supported.

## Context

The editor is not a whiteboard canvas (that is ADR-007 / Vue Flow). It is a **rich-text editor** with code block rendering, comparable to Notion or Confluence. The diagrams are generated from text — no drag & drop.

Security review SEC-18 (2026-10-13) and owner decision Q9: Markdown links, Mermaid `click` callbacks and init directives, and PlantUML SVG output are stored-XSS vectors in the client and the web portal; a public PlantUML server receives confidential diagram sources; `!include` of URLs on a server is an SSRF vector. Content does not leave the instance for rendering unless the operator configures an external service explicitly.

## Type-Specific Fields

### Supported Formats

**Markdown** (CommonMark + GFM):

- Headings H1–H4, lists, tables, links, inline code, bold, italic
- Raw HTML is not rendered; links are only active for the schemes `https`, `http` and `mailto` (no `javascript:`, `data:` or `vbscript:`)

**Mermaid**:

- Trigger: code block with language `mermaid`
- Rendering: client-side via mermaid.js (separate dependency, independent of the canvas library in ADR-007), security level `strict`, init directives (`%%{init: ...}%%`) ignored, `click` callbacks inert
- Supported types: flowchart, sequenceDiagram, classDiagram, C4Context, erDiagram, gantt, among others

**PlantUML**:

- Trigger: code block with language `plantuml`
- Rendering:
  - The backend sends the source to the PlantUML server set by an administrator in the system settings (SCR-038, section "Diagram rendering"; the service `plantuml` of `compose.yaml` runs with the security profile `SANDBOX`); no server is preconfigured; sources with `!include…` or `!import` directives are rejected; outbound calls follow REQ-178
  - Without a server, or on an error: code as fallback display, warning icon and the reason

### Editor Behavior

- **Toggle**: Each code block can be switched between edit mode (code) and preview mode (rendering)
- **Inline preview**: Rendering appears directly below the code block in split view or via tab
- **Zoom**: Rendered SVGs are zoomable (SVG-native zoom)
- **Export**: SVG can be downloaded via right-click → "Save image"

### Storage Format

`content` is stored as a Markdown string (including code blocks). Maximum length: 100,000 characters. No pre-rendering on save.

## Acceptance Criteria

**AC1** (Mermaid rendered):

- Given: content contains:

  ````markdown
  ```mermaid
  graph LR; A-->B; B-->C;
  ```
  ````

- When: Michael opens the Arc42 answer
- Then: An SVG diagram (A→B→C) is visible in the editor; no raw code

**AC2** (PlantUML via operator-configured server):

- Given: `plantumlServerUrl` explicitly configured by the operator; content with PlantUML block
- When: Editor opened
- Then: SVG loaded from that server, sanitized and displayed

**AC3** (PlantUML fallback – no renderer):

- Given: no PlantUML server configured
- When: Editor opened
- Then: Raw code displayed; warning icon; message "PlantUML not available"

**AC4** (Edit toggle):

- When: Michael clicks on a Mermaid diagram → "Edit"
- Then: Code editor opens; changes re-rendered live

**AC5** (Save as Markdown):

- When: Michael saves
- Then: `content` field contains a Markdown string with unchanged code blocks; no SVG in DB

**AC6** (Character limit):

- When: content > 100,000 characters
- Then: Error message; saving prevented

**AC7** (Web portal rendering):

- When: CIO opens Arc42 documentation in the web portal
- Then: Mermaid and PlantUML are rendered (read-only); no editor
- *Realized by change `us-071-portal-entity-documentation`:* the tab "Documentation" of SCR-051 renders Mermaid, PlantUML, the Draw.io preview and embedded OEA diagrams without an editor.

**AC8** (No external rendering by default):

- Given: a fresh installation without `plantumlServerUrl`
- When: content with Mermaid and PlantUML blocks is rendered in the client and the web portal
- Then: no network request with diagram source is sent to any host outside the instance

**AC9** (Mermaid hardening):

- Given: a Mermaid block with `%%{init: {"securityLevel":"loose"}}%%` and `click A href "javascript:alert(1)"`
- When: it is rendered
- Then: the init directive is ignored, the link is inert and no script executes

**AC10** (Markdown links):

- Given: content with `[x](javascript:alert(1))` and raw `<img src=x onerror=alert(1)>`
- When: it is rendered in the editor and the web portal
- Then: no script executes; the link is not clickable and the HTML is shown as text or removed

**AC11** (Limit of a PlantUML source):

- When: a PlantUML source of 100,000 and one of 100,001 characters is rendered
- Then: the first is sent to the server, the second is rejected and shown as code

**AC12** (Embedded diagram):

- When: a diagram of the repository is inserted through the diagram search
- Then: the chapter shows it read-only with its name and a link; when it is deleted, "Diagram not available" is shown

## Dependencies

- **Prerequisites**: REQ-067 (collections); REQ-069 (create Arc42 entity); REQ-180 (safe rendering, CSP)
- **Related**: REQ-178 (outbound request controls for an operator-configured PlantUML server)
- **Configuration**: the PlantUML server URL and its allowed internal hosts as system settings (`diagram_rendering_settings`); empty by default

## Implementation Notes

- Editor library: TipTap or ProseMirror (Vue 3 integration via `@tiptap/vue-3`, ADR-014); custom Mermaid/PlantUML node extension
- mermaid.js is license-compatible (MIT); plantuml-wasm is GPL → license fit of a shipped renderer must be checked (a PlantUML server container in the deployment)
- SVG rendering: always sanitized with an allowlist sanitizer (REQ-180), not a deny list

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-10-13 | requirements-engineer | Security review SEC-18 / owner decision Q9: Mermaid strict mode without init directives, safe Markdown links, local PlantUML rendering by default, external server only if configured by the operator (AC8–AC10) |
| 0.3.0 | 2026-12-05 | change us-071-entity-documentation | Realization split: Mermaid and OEA diagrams with change us-071-entity-documentation, PlantUML and Draw.io with change us-078-plantuml-drawio; the content is the Markdown of a chapter |
| 0.4.0 | 2026-12-05 | change us-078-plantuml-drawio | PlantUML through a configured server, no WASM; the server URL and its allowed hosts are system settings; owner decision 2026-12-05: container and admin UI |
| 0.5.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `repository` added |
| 0.5.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
| 0.6.0 | 2027-01-01 | Lukas Mathis | ADR-054: no Electron client; texts name the client |
