# Proposal

## Why

Change 2 (`us-071-entity-documentation`) brought the documentation of an entity with Markdown, Mermaid and embedded OEA diagrams. `plantuml` and `drawio` blocks are still shown as code. This is S19 change 3 of 4 ([sprint plan](../../../../docs/sprint-plan.md)). It renders PlantUML through a PlantUML server and embeds the Draw.io editor. Both ship as containers of their own and are switched on by an administrator. The safeguards come with it: outbound request controls (REQ-178), sanitizing (REQ-180) and a separate origin for the editor.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-072](../../../../requirements/user-stories/US-072-arc42-mermaid-plantuml.md) (AC2, AC3), [US-077](../../../../requirements/user-stories/US-077-embed-drawio-diagram.md) |
| Requirements | [REQ-068](../../../../requirements/req/REQ-068-arc42-wysiwyg-editor.md) (PlantUML), [REQ-078](../../../../requirements/req/REQ-078-embed-drawio.md), [REQ-178](../../../../requirements/req/REQ-178-outbound-request-controls.md), [REQ-180](../../../../requirements/req/REQ-180-safe-rendering-user-content.md) |
| Use cases | UC-09, UC-02 (system settings) |
| Screens | SCR-069 "Entity documentation" (PlantUML and Draw.io blocks), SCR-038 "System settings" (the section "Diagram rendering") |
| Sprint / Milestone | S19 / Milestone 4 ([sprint plan](../../../../docs/sprint-plan.md)) |

## What Changes

**Owner decisions:**

- **2026-12-05 (change 2):** PlantUML renders only when it is configured. Draw.io ships with the deployment. Without an explicit configuration, no content leaves the instance (owner decision Q9).
- **2026-12-05 (this change):** PlantUML and Draw.io work alike and are configured alike, "container and admin UI":
  - **Containers.** `compose.yaml` gets the services `plantuml` and `drawio`, each with its official image at a pinned version and bound to loopback by default.
  - **Admin UI.** An administrator with `settings:manage` sets the PlantUML server URL and the Draw.io editor URL in the system settings (SCR-038), section "Diagram rendering". There is no deployment variable for either. Neither is preconfigured.
  - **Test connection.** Both URLs can be tested.
  - **Without configuration.** PlantUML blocks show their code with a warning. Draw.io blocks show only their local preview, and the editor is not offered.

**Settings:**

- The section "Diagram rendering" holds the PlantUML server URL, the allowed internal hosts of the PlantUML server and the Draw.io editor URL.
- Every change is audited with the old and new values.
- "Test connection" for PlantUML runs in the backend under the outbound request controls. For Draw.io it runs in the browser, which is what loads the editor.

**PlantUML:**

- With a configured server, the backend forwards the source of a `plantuml` block to it and returns the SVG.
- The outbound request controls of REQ-178 apply: HTTPS, private addresses only for allowed hosts, no redirects, DNS checked at request time and pinned, a timeout and a size limit.
- Sources with an include or import directive are rejected. The `plantuml` service runs with the security profile `SANDBOX`.
- The client sanitizes the SVG.
- Without a server, or on an error, the code is shown with a warning icon and the reason.

**Draw.io:**

- **Block.** A `drawio` block holds the diagram XML (`<mxGraphModel>`).
- **Preview.** The preview is rendered within the instance, without the Draw.io service, in an isolated viewer frame. An HTML label never runs a script.
- **Editor.** "Open in Draw.io" opens the editor in a modal frame on the configured origin. It needs `entity:write`, a writable document and a configured editor URL. The editor runs without external services. Every message is checked against that origin and the frame. Saving puts the updated XML into the block.
- **"Insert Draw.io diagram"** inserts an empty block and opens the editor.
- **CSP.** The content security policy of the web client allows frames from its own origin, for the viewer, and from the configured Draw.io origin. It follows the stored setting.

**Not in this change:**

- entity mentions in Draw.io labels (REQ-078 AC5, with the entity mentions in S20);
- the portal view (REQ-078 AC7, US-072 AC5, with SCR-051);
- PlantUML rendered in the browser (WASM);
- the other system settings of SCR-038.

## Capabilities

### New Capabilities

- `platform/diagram-rendering-settings`: the PlantUML server URL with its allowed internal hosts, the Draw.io editor URL, the connection tests, the outbound request controls, the section "Diagram rendering" on SCR-038 and the audit.

### Modified Capabilities

- `repository/documentation-rendering`: PlantUML and Draw.io blocks instead of plain code.
- `platform/deployment`: the `plantuml` and `drawio` services in `compose.yaml` and their documentation for the operator.
- `platform/portal-delivery`: the frame sources of the content security policy and the viewer page.

## Impact

- **Contract:**
  - `getDiagramRenderingSettings`, `updateDiagramRenderingSettings` and `testPlantumlServer` under `/admin/diagram-rendering`;
  - `renderPlantuml` and `getRenderingCapabilities` under `/rendering`.
- **Database:** V57 adds `diagram_rendering_settings`, a single row with a version.
- **Backend:**
  - the settings with the audit;
  - an outbound HTTP guard for REQ-178 on Apache HttpClient 5;
  - the PlantUML proxy;
  - the content security policy from the stored Draw.io URL, and the viewer page with its own policy.
- **Frontend:**
  - the PlantUML block;
  - the Draw.io viewer frame (`@maxgraph/core`), the block with the preview, the editor modal and the postMessage bridge;
  - SCR-038 with the section "Diagram rendering" and its route.
- **Deployment:** the `plantuml` and `drawio` services in `compose.yaml`.
- **Documentation:**
  - the manual pages "Entity documentation" and a new administration page "Diagram rendering" (en/de);
  - SCREENS.md and the audit catalog;
  - `THIRD-PARTY-LICENSES.md` with the two images and the new libraries;
  - REQ-068, REQ-078 and REQ-178, US-072 and US-077;
  - the sprint plan.
