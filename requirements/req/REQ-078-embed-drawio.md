---
id: REQ-078
title: Embed Draw.io diagrams in the WYSIWYG editor
type: functional
priority: should
status: realized
version: 0.7.0
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-09
  business_objects:
    - arc42
    - entity
  business_rules:
    - arc42:BR-08
    - arc42:BR-09
  stakeholders:
    - SH-04
    - SH-08
  concept:
    - concept/40-extensibility/14-extensibility.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-078: Embed Draw.io diagrams in the WYSIWYG editor

## Statement

**Realization (2026-12-05):** change `us-078-plantuml-drawio` realizes the block, the preview (AC1, AC6, AC8, AC9) and the editor (AC2, AC3, AC4, AC10) for the documentation of an entity (REQ-132). The preview is **not** an SVG of the Draw.io viewer library: `@maxgraph/core` draws the model within the instance, without the Draw.io service, in a viewer page that runs in a sandboxed frame without `allow-same-origin` under a policy of its own (HTML labels never run a script). Stencil shapes of the draw.io libraries are drawn as rectangles in the preview. The editor URL is a system setting (SCR-038, section "Diagram rendering") instead of a field of `MetamodelConfiguration`; the service `drawio` of `compose.yaml` ships the official image, published behind the TLS proxy under a host of its own. **AC8** holds for the preview without any configuration; the editor needs the URL an administrator sets, and nothing is preconfigured. **AC5** (entity mentions in labels) is realized by the change `us-077-drawio-entity-search` (S20): a plugin of OEA in the shipped container, switched on by a setting; without the setting, or with an external Draw.io URL, there is no search. With the plugin on, `offline=1` (which switches plugins off) is replaced by a strict CSP of the container and `stealth=1`, so that **AC8** still holds. The change `us-180-drawio-label-names` (S23) stores the mention of the chosen entity with the shape (`oeaMentions`), so that the preview and the editor show the current name (REQ-070 AC11 to AC14); the preview also shows the label of a shape that holds custom data (`object`, `UserObject`). **AC7** (portal) moves to the change with SCR-051.

The system MUST enable embedding Draw.io diagrams as a code block (`drawio`) in the WYSIWYG editor (Arc42, UC-09). The code block contains Draw.io XML (`<mxGraphModel>`); the system MUST render this XML as an SVG preview. Clicking the preview MUST open a modal with the draw.io editor; after saving in the editor, the XML in the code block is updated. When editing shape labels in the draw.io editor, the system MUST offer entity mention autocomplete via `[[` (plain text name as the result, REQ-070 BR-08). The draw.io viewer and editor MUST be served from within the instance (shipped locally) by default, isolated on a separate origin, and an external draw.io service MUST only be used if the operator configures it explicitly.

## Rationale

Arc42 documentation often contains structured diagrams that cannot be modeled well in either Mermaid or PlantUML: detailed component diagrams, deployment topologies, free-form sketches. Draw.io is the most widely used free diagramming tool (market leader in this niche, VS Code extension + Confluence app). Embedding it as a plugin enables solution architects (SH-04) and business analysts (SH-08) to embed existing Draw.io diagrams directly into the architecture documentation, without screenshot workarounds.

## Context

Draw.io (aka diagrams.net) is open source (Apache 2.0) and provides an embed API (`diagrams.net/js/viewer-static.min.js` for read-only rendering and `embed.diagrams.net` for editor embedding via the postMessage protocol). Both approaches work locally (no external server needed if the JS library is shipped along).

The XML format (`mxGraphModel`) is stable; OEA stores it raw in the `content` field of the WYSIWYG editor as a `drawio` code block — identical to the handling of `mermaid` and `plantuml` code blocks.

Security review SEC-18 (2026-10-13) and owner decision Q9: draw.io labels with `html=1` carry HTML in the `value` attribute, so a deny-list sanitizer is insufficient; an editor iframe with both `allow-scripts` and `allow-same-origin` on the application origin can remove its own sandbox; a postMessage bridge without origin check accepts messages from any window; `embed.diagrams.net` sends diagram content outside the instance. Version 0.2.0 addresses these points.

## Type-Specific Fields

### Code Block Format

In the `content` field of the Arc42MetaObject, a Draw.io diagram is stored as follows:

````markdown
```drawio
<mxGraphModel dx="1422" dy="762" grid="1" ...>
  <root>
    <mxCell id="0"/>
    <mxCell id="1" parent="0"/>
    <mxCell id="2" value="CRM-System" style="rounded=1;..." vertex="1" parent="1">
      <mxGeometry x="80" y="80" width="160" height="60" as="geometry"/>
    </mxCell>
    <mxCell id="3" value="SAP ERP" style="rounded=1;..." vertex="1" parent="1">
      <mxGeometry x="360" y="80" width="160" height="60" as="geometry"/>
    </mxCell>
    <mxCell id="4" value="sends data" style="edgeStyle=..." edge="1" source="2" target="3" parent="1">
      <mxGeometry relative="1" as="geometry"/>
    </mxCell>
  </root>
</mxGraphModel>
```
````

### Rendering Behavior

| State | Display |
|---|---|
| Read view | SVG rendering of the XML via draw.io viewer library; no interactive editor |
| Edit view | Preview SVG with "Open in Draw.io" button at the top right |
| Editor modal open | `iframe` with the locally shipped draw.io editor on a separate origin, connected via `postMessage` |
| After editor save | Modal closes; XML in the code block is replaced by the updated XML |
| No XML (empty block) | Placeholder "Add Draw.io diagram" with "Open" button |

### Entity Mention in the draw.io Editor

When the user edits a shape label in the draw.io editor and types `[[`:

- OEA integration (via draw.io embed API postMessage) intercepts the keyboard event
- Autocomplete dropdown appears above the draw.io modal
- Selection inserts the entity name as plain text into the shape label
- No ID link in the XML (BR-08 / BR-09)

The integration requires a small JavaScript bridge between the draw.io iframe and the TipTap editor.

### Security

- The `<mxGraphModel>` XML MUST be parsed without external entities or DTDs (REQ-184) and sanitized before rendering (BR-09)
- Sanitizing is allowlist-based (REQ-180): only known draw.io elements and attributes are kept; HTML inside `value` attributes (labels with `html=1`) is sanitized with the same allowlist as other user content
- The SVG generated by the viewer library MUST also be sanitized with an allowlist SVG profile (SVG can contain inline scripts and event handlers)
- The draw.io editor runs on a separate origin from the application (or in an iframe with `sandbox="allow-scripts"` only, never combined with `allow-same-origin` on the application origin) and under a Content Security Policy (REQ-180)
- The postMessage bridge MUST accept only messages whose `event.origin` equals the configured draw.io origin and whose payload matches the expected message schema
- `drawioEditorUrl` is set by an administrator in the system settings and nothing is preconfigured; the service `drawio` of `compose.yaml` is the locally shipped editor, and no external service is contacted unless an administrator configures it

## Acceptance Criteria

**AC1** (Rendering from read view):

- Given: Arc42 answer with `drawio` code block
- When: User opens the answer
- Then: Draw.io diagram rendered as SVG (not as XML text); correct shapes and connections visible

**AC2** (Open editor modal):

- Given: User is in edit mode of the Arc42 answer
- When: Click on "Open in Draw.io"
- Then: Modal opens with the full draw.io editor; existing XML is loaded; user can add, move and label shapes

**AC3** (Apply changes):

- When: User saves in the draw.io editor (Ctrl+S or Save button)
- Then: Modal closes; updated XML appears in the `drawio` code block; SVG preview is updated immediately

**AC4** (New empty diagram):

- When: User inserts an empty `drawio` code block and clicks "Open"
- Then: draw.io editor opens with an empty canvas; after saving, XML is in the block

**AC5** (Entity mention in shape label):

- When: User edits a shape label in the draw.io editor and types `[[CRM`
- Then: a list of entities opens under the label (shipped container, setting "Entity search in Draw.io labels" on); after selection `CRM-System` is inserted as text into the shape label and its mention is stored with the shape, so that the name follows renames of the entity in the preview and in the editor (REQ-070 AC11 to AC13)

**AC6** (Security — no XSS):

- Given: Draw.io XML with `<mxCell value="<script>alert(1)</script>"/>`
- When: Rendering
- Then: Script tag is removed or escaped; no JavaScript executed

**AC7** (Web portal read-only):

- When: User opens Arc42 documentation in the web portal
- Then: Draw.io diagram visible as SVG; no editor button; no postMessage bridge active

**AC8** (Offline-capable):

- Given: OEA instance without internet access and default configuration
- When: User opens an answer with a `drawio` block and opens the editor
- Then: SVG rendering and the draw.io editor work without any request to a host outside the instance (with the entity search on, the content security policy of the shipped container, `DRAWIO_CSP_HEADER`, keeps the editor page on its own origin instead of `offline=1`)

**AC9** (HTML labels):

- Given: Draw.io XML with a cell `style="html=1"` and `value="<svg onload=alert(1)>"` or `value="<img src=x onerror=alert(1)>"`
- When: the preview is rendered in the editor, the client and the web portal
- Then: no script executes

**AC10** (postMessage origin):

- Given: the draw.io editor modal is open
- When: a message in the draw.io protocol format is posted to the application window from an origin other than the configured draw.io origin
- Then: the message is ignored and the code block is unchanged

**AC11** (Settings):

- Given: a principal with `settings:manage`
- When: the address of the editor is saved
- Then: it is accepted as a pure origin with `https`, or `http` on the own machine; anything else gives 422; the change is audited with old and new value

**AC12** (Entity search):

- Given: the setting "Entity search in Draw.io labels" (off by default)
- When: it is switched on without an address of the editor
- Then: this is rejected with 422; with an address the connection test also checks the extension of OEA and reports `plugin-missing`

## Verification Method

- [x] Method: test (Playwright E2E for AC1–AC5, AC7–AC10, XSS payload corpus for AC6/AC9) + manual security review
- [x] Pass criterion: SVG visible (no `<xml>` text); editor opens; XML correct after saving; no script execution

## Dependencies

- **Prerequisites**: REQ-068 (WYSIWYG editor exists); REQ-070 (`[[` trigger for entity mentions); REQ-180 (safe rendering, CSP); REQ-184 (safe XML parsing)
- **New library**: `draw.io-viewer-static.min.js` (Apache 2.0; shipped locally); draw.io editor shipped locally or as a self-hosted draw.io instance in the deployment
- **Configuration**: `drawioEditorUrl` as a system setting (`diagram_rendering_settings`) → empty by default; an administrator enters the origin of the `drawio` service, or of an external service such as `embed.diagrams.net` explicitly
- **Influences**: REQ-075 (platform independence): local draw.io instance as a Docker container

## Trade-offs

- draw.io online (`embed.diagrams.net`) would be easier to set up, but sends diagram content outside the instance and requires an internet connection — not used by default (owner decision Q9)
- Local draw.io (shipped or self-hosted via the `jgraph/drawio` Docker image) is fully offline, but adds a dependency to the deployment
- Solution: `drawioEditorUrl` is configurable in the system settings; the shipped service is the local editor; an administrator may opt in to an external service explicitly

## Implementation Notes

- TipTap CodeBlock extension with language attribute `drawio`; language-specific rendering (other code blocks: syntax highlighting; `drawio`: SVG preview)
- draw.io embed protocol: `postMessage({action: 'load', xml: '...'})` → editor loads; react to `{event: 'save', xml: '...'}` → write XML into the TipTap document
- XML sanitizing: DOMParser → traversal → whitelist-based filtering; no `innerHTML` assignment without sanitizing

## Implementation

- ADR(s): –
- Implemented by: –
- Tests: –
- Verification status: not-verified

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-10-13 | requirements-engineer | Security review SEC-18 / owner decision Q9: local draw.io by default, separate origin, postMessage origin validation, allowlist sanitizer incl. HTML labels (AC8–AC10) |
| 0.3.0 | 2026-12-05 | change us-078-plantuml-drawio | Preview with maxGraph in an isolated frame, the editor URL as a system setting instead of `MetamodelConfiguration`, AC8 for the preview without configuration, AC5 and AC7 moved to later changes; owner decision 2026-12-05: container and admin UI |
| 0.4.0 | 2026-12-10 | change us-077-drawio-entity-search | AC5 realized by a plugin in the shipped container; AC8 held by a strict CSP when the plugin is on |
| 0.5.0 | 2026-12-26 | change us-180-drawio-label-names | AC5: the mention of the chosen entity is stored with the shape and the name follows renames; the preview shows the label of a shape with custom data |
| 0.6.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.6.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
| 0.7.0 | 2027-01-01 | Lukas Mathis | ADR-054: no Electron client; texts name the client |
