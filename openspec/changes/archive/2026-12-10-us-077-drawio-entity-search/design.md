# Design

## Context

- `DrawioEditorModal.vue` (design D6 of `us-078-plantuml-drawio`) opens the editor in a sandboxed frame (`allow-scripts allow-same-origin allow-downloads allow-popups`) on the configured editor origin, which is separate from OEA (ADR-036 §8). The URL is `?embed=1&proto=json&spin=1&ui=min&stealth=1&offline=1&noSaveBtn=1&saveAndExit=1&lang=…`. The JSON bridge (`state/drawio/bridge.ts`) accepts messages only from that origin and that frame window: `init` is answered with `load`, followed by `save` and `exit`. us-078 verified on `jgraph/drawio:32.8.0` that with `stealth=1` and `offline=1` the editor sends no request to another host.
- `compose.yaml` runs `docker.io/jgraph/drawio:32.8.0@sha256:c1f9…`, bound to loopback and published by the operator behind the TLS proxy under a host of its own. Dependabot (`docker-compose` ecosystem) proposes digest bumps.
- ADR-043 point 4 (owner decision 2026-12-05): OEA does not distribute the helper images. The operator pulls and runs them and is responsible for their licenses (Draw.io: Apache-2.0).
- Change 2a (`us-073-entity-mentions`) provides the searches: `searchEntities` for the repository and `searchSolutionMentionTargets` for a solution, with a 150 ms debounce, 10 results, a query of at most 255 characters, and Escape keeping the text.
- Draw.io sources checked on 2026-12-07 (`jgraph/drawio` `js/diagramly/App.js`, `Init.js`, `bootstrap.js`; `jgraph/docker-drawio` `docker-entrypoint.sh`, branch `dev`). The facts below must be confirmed on the pinned image in task 1.1:
  - `App.main` loads plugins only `if (urlParams['plugins'] != '0' && urlParams['offline'] != '1')`.
  - The URL parameter `p` loads entries of the built-in registry `App.pluginRegistry` (ID → relative path such as `'rnd': 'plugins/random.js'`) from the editor's own origin, without `ALLOW_CUSTOM_PLUGINS`.
  - Custom plugins come only from `mxSettings` in the `localStorage` of the editor origin, and only with `ALLOW_CUSTOM_PLUGINS`, which is set in `PreConfig.js`.
  - `Draw.loadPlugin(callback)` is the documented entry point ("the only long-term supported solution for access to the EditorUi instance").
  - The entrypoint regenerates `PreConfig.js` at each start and writes `DRAWIO_CSP_HEADER` into it as a CSP meta tag. If `PreConfig.js` is not writable, it skips its whole runtime configuration.
  - `stealth=1` already switches off the same cloud connectors as `offline=1` (picker, Google, OneDrive, GitHub, GitLab, Trello, Microsoft 365).

## Goals / Non-Goals

**Goals:** US-077 entity autocomplete in shape labels and the REQ-070 Draw.io context, with the shipped container; owner decisions of 2026-12-07.

**Non-Goals:**

- Search with an external Draw.io URL (owner decision).
- Live mentions in labels: a label holds plain text and does not follow renames (synchronization is v2.0 in US-077).
- An OEA-built Draw.io image (owner condition).
- A search field in the modal as a fallback (D8).

## Decisions

### D1 Loading mechanism: a built-in plugin path, masked by a read-only mount

Owner decision 2026-12-07 ("Plugin trotzdem"): the plugin is wanted, and the risks of D9 are accepted, as long as the licensing stays stable.

Options for the official image, unmodified:

| Option | Internals relied on | Side effects | Decision |
|---|---|---|---|
| M1 Mount the plugin read-only over the file of a built-in registry entry and load it with `p=<id>` | the registry entry exists; `Draw.loadPlugin`; label editor (D3) | the masked built-in plugin is no longer available in this container | **chosen** |
| M2 Mount an own `PreConfig.js` with `ALLOW_CUSTOM_PLUGINS = true`, the plugin under a new path, and the plugin list seeded into `localStorage` (`.drawio-config`) | everything of M1, plus the settings key and format of `mxSettings` (reset on a format change) and the entrypoint's skip behavior | the entrypoint skips its whole runtime configuration (CSP, base URL, connectors), so OEA would maintain a copy of the generated file; the user's settings are overwritten | rejected |
| M3 Plugin via `DRAWIO_CONFIG` / `configure` | none supported: `Editor.configure` has no plugin key | not possible | rejected |

**M1 in detail:**

- `compose.yaml` mounts `./deploy/drawio/oea-entity-search.js` read-only at `/usr/local/tomcat/webapps/draw/plugins/random.js`.
- With the setting on (D5), the embed URL adds `p=rnd` and leaves out `offline=1`.
- `rnd` ("random", a demo plugin that is not in `App.publicPlugin` and not retired) is the least used registry entry. Masking it costs nothing visible.
- The entrypoint keeps working unchanged, so the CSP of D2 can be set by its supported variable.
- The image layers stay unchanged: the mount replaces the file only in the running container.

**Verified on 2026-12-10** on `jgraph/drawio:32.8.0@sha256:c1f97fa58e3340b4ef6be808b64cbd112aa1e433fcf8e6c66f32606fbb4efcc0` (task 1.1; all facts hold):

- `App.pluginRegistry` holds `rnd: "plugins/random.js"` (in `app.min.js`); `App.publicPlugin` does not list it; the file is `/usr/local/tomcat/webapps/draw/plugins/random.js`.
- The loading code is `"0" != urlParams.plugins && "1" != urlParams.offline` (plugins are off with `offline=1`), then `App.loadPlugins(urlParams.p.split(";"))` for registry IDs only (`Unknown plugin` otherwise); `ALLOW_CUSTOM_PLUGINS` is `false` by default.
- `Draw.loadPlugin(callback)` exists; the plugin scripts load before the editor says `init` (`embedModePluginsCount`), so in the smoke test `oea-entity-search-ready` arrives **before** `init`. The modal and the connection test accept both orders.
- The label editor is `graph.cellEditor.textarea`, a `contentEditable` div with the class `mxCellEditor`; `editingStarted` and `editingStopped` are graph events.
- The entrypoint writes `DRAWIO_CSP_HEADER` as a `<meta http-equiv="Content-Security-Policy">` at the start of `PreConfig.js`.
- The mount worked (read-only, file served from the container); the smoke test of D7 ran green against this image with the mount and the policy of D2, and failed as intended without the mount and with a plugin that posts to `*`.

### D2 No foreign hosts without `offline=1`

`offline=1` must go, because it switches plugin loading off. What it guaranteed is replaced in three ways:

- **`stealth=1` stays.** It already turns off the cloud connectors that `offline=1` turned off (`Init.js`).
- **A strict CSP for the editor origin.** `compose.yaml` sets `DRAWIO_CSP_HEADER` to `default-src 'self'; script-src 'self' 'unsafe-inline'; connect-src 'self'; img-src 'self' data: blob:; media-src 'self' data:; font-src 'self' data:; style-src 'self' 'unsafe-inline'; frame-src 'self'; worker-src 'self' blob:; object-src 'none'; base-uri 'self'; form-action 'self'`. The entrypoint writes this policy as a meta tag in `PreConfig.js`, before any application script loads. It is the entrypoint's default without the external hosts.
  - The browser then blocks every request of the editor page to another host, including external images in a diagram, which stay empty in the editor. The OEA preview is unaffected.
  - The `postMessage` bridge is not subject to `connect-src`.
  - The manual recommends that the operator's TLS proxy also sends this policy as a header for the Draw.io host; a header policy and a meta policy both apply.
- **The smoke test (D7)** asserts that the editor, with the plugin and a search, sends no request to a host other than its own.

A Compose network without egress would not help: the requests come from the user's browser, not from the container.

### D3 The plugin and `[[` in label editing

`Draw.loadPlugin(function (ui) { … })` in `deploy/drawio/oea-entity-search.js`. It is plain ES5 with an SPDX header `AGPL-3.0-only` and no dependencies.

1. **Start:** the plugin reads `oeaOrigin` from the URL (D4). Without it, it stays inactive. With it, it posts `{"event":"oea-entity-search-ready","protocol":1}` to `window.parent` with target origin `oeaOrigin`.
2. **Detection:**
   - The plugin listens to `input` and `keydown` on the label editor of `ui.editor.graph.cellEditor` while a cell is edited (`mxEvent.EDITING_STARTED` / `EDITING_STOPPED`).
   - The text between the last `[[` before the caret and the caret is the query.
   - The list opens when that text contains no `]` and no line break and has at most 255 characters. Otherwise the list closes.
   - The query is posted 150 ms after the last keystroke as `{"event":"oea-entity-search","seq":n,"q":"…"}`; an empty query is allowed and lists the first 10.
3. **List:**
   - The list is a positioned element under the label editor, built with `textContent` only and never with `innerHTML`.
   - It shows the name and the metatype of at most 10 items, the first preselected.
   - Arrow keys move. Enter, Tab or a click replaces `[[query` with the plain name as text through the editor's `insertText` path, so an HTML label gets the name escaped.
   - Escape closes the list and keeps the text, and the next Escape ends the label editing as usual.
   - No match, a failed search or an answer for an older `seq` closes the list or is ignored.
   - The keys are consumed only while the list is open with items. Otherwise the editor gets them, so `[[x]]` in a label can be typed normally.
4. **End:** when the editing stops, the list closes and pending queries are dropped.

### D4 The bridge: strict origins, queries in, names out

- **Embed URL:** with the setting on, it adds `p=rnd&oeaOrigin=<window.location.origin of OEA>`.
- **Plugin side:**
  - It posts only to `window.parent` with target origin `oeaOrigin`, never `*`.
  - It accepts a message only if `event.source === window.parent`, `event.origin === oeaOrigin`, the data is a JSON string with `action` `oea-entity-results`, and `seq` is a number.
  - It accepts at most 10 items, each with a string `name` (at most 255 characters) and an optional string `metatype` (at most 255 characters). Anything else is ignored.
- **OEA side (`bridge.ts`, `DrawioEditorModal`):** the existing checks stay (editor origin and frame window). New is the event `oea-entity-search`, accepted only while the modal is open and the setting is on, with a numeric `seq` and a string `q` of at most 255 characters; otherwise it is ignored. The OEA window then:
  - runs the search of change 2a (repository, or the solution of the shown document), at most one pending at a time, where a newer `seq` replaces an older one;
  - answers `{"action":"oea-entity-results","seq":n,"items":[{"name","metatype"}]}` with target origin the editor origin;
  - answers a failed search with `items` empty and `"error":true`.
  
  No token, ID, URL or property value crosses the bridge. `oea-entity-search-ready` marks the plugin as present (D5).
- **Who can query:** only the frame of the opened modal, under the session and permissions of the OEA user (`entity:read`). A page that embeds the Draw.io host on its own gets nothing from OEA.

### D5 Setting, external URL, connection test

- **Setting:** `drawioEntitySearch` (boolean, default `false`) in `DiagramRenderingSettings`. It is set with the other settings by `settings:manage` with `If-Match` and audited with old and new values. It is accepted only with a Draw.io editor URL (otherwise 422 naming `drawioEntitySearch`) and stored in migration V64. `RenderingCapabilities` gets `drawioEntitySearch`.
- **SCR-038:** a switch "Entity search in Draw.io labels (shipped container only)".
- **Off, or an external Draw.io URL:** the embed URL is unchanged, with `offline=1` and no `p`. The modal behaves as before and has no search. The manual names this.
- **Connection test:** with the setting on, it loads the test URL with `p=rnd&oeaOrigin=…` and reports success only when `init` and `oea-entity-search-ready` arrive within 10 s. `init` without `ready` reports the new reason `plugin-missing`.
- **Plugin not ready in the editor:** if the modal receives `init` but no `ready` within 10 s, it shows a notice "Entity search in labels is not available – the Draw.io container may have changed". Editing works on.

### D6 Licensing check (owner condition)

- The plugin is OEA's own code under AGPL-3.0 in the OEA repository (`deploy/drawio/`), next to `deploy/postgres/initdb`. It is mounted at runtime by the operator's Compose setup.
- The official image `jgraph/drawio` (Apache-2.0) is still pulled by the operator, pinned by digest, not rebuilt, not changed in its layers and not redistributed by OEA. ADR-043 point 4 applies unchanged, and `THIRD-PARTY-LICENSES.md` keeps listing the image for information.
- Running AGPL code next to Apache-2.0 code in the browser creates no license conflict; Apache-2.0 is compatible with (A)GPLv3. The plugin uses no draw.io source.
- No ADR change is needed.

### D7 Detecting breakage on image updates

1. **CI smoke test** (`.github/workflows/drawio-plugin.yml`, Playwright, Chromium). It runs on pull requests that change `compose.yaml`, which includes Dependabot digest bumps, `deploy/drawio/**` or `frontend/src/features/documentation/state/drawio/**`.
   - It starts the `drawio` service of `compose.yaml`: the same digest, the mount and `DRAWIO_CSP_HEADER`.
   - A test harness page on another origin embeds it with the real `bridge.ts` and a stubbed search.
   - It asserts:
     - `init` and `ready` arrive;
     - in a new shape, typing `[[CR` posts `q=CR` after the debounce;
     - the list shows the stub names, and Enter puts "CRM-System" into the label;
     - Escape keeps `[[CR`;
     - `A[[x]]` typed without results stays as typed;
     - "Save & Exit" returns XML with the name;
     - the CSP meta tag is present;
     - no request leaves the editor origin;
     - a message from a foreign origin gets no answer.
   - The job fails the pull request, so a digest bump that breaks the plugin cannot be merged unnoticed.
2. **Connection test (D5)** in each installation after an operator changes the digest himself.
3. **Manual check:** the manual page "Diagram rendering" lists the check after a digest change: run the connection test, then type `[[` in a label.

### D8 No search field as a fallback

The owner accepted the plugin's risks. A second search in the modal would double the code and the tests for a state that D7 catches before a release. When the plugin is missing, the notice of D5 explains why there is no search. Without the plugin, names are typed by hand as before.

## Security

- **Bridge:** origin and window are checked on both sides. The plugin only sends queries of at most 255 characters and receives only names and metatypes, at most 10. OEA answers only to the frame of the open modal and runs the searches with the user's `entity:read`, which return no property values and are not audited (change 2a).
- **No HTML from data:** the plugin builds its list with `textContent` and inserts the name as text; OEA sets nothing into the frame except JSON messages.
- **No foreign hosts:** a strict CSP on the editor origin plus `stealth=1` replace `offline=1`, and the smoke test asserts that no request leaves the origin. The frame sandbox is unchanged.
- **Setting:** `settings:manage`, `If-Match`, audited. With the setting off, the editor URL is exactly that of us-078.

## Data Model

`drawioEntitySearch` in the diagram rendering settings (migration V64); `docs/data-model.puml` and the business object of the system settings note it.

## Risks / Trade-offs (accepted by the owner, 2026-12-07)

- The plugin relies on Draw.io internals: the registry entry `rnd` and its path, `Draw.loadPlugin`, the cell editor and its events. An image update can break the search; D7 detects this in CI, and D5 shows it in the installation.
- `offline=1` is given up while the setting is on. The CSP of D2 has to keep the editor off foreign hosts, so an operator who drops `DRAWIO_CSP_HEADER` loses that guarantee (documented).
- The built-in demo plugin "random" is masked in the shipped container.
- An operator with an external Draw.io URL gets no search.
