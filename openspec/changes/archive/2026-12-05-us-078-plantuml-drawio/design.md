# Design

## Context

Change 2 brought the shared Markdown renderer (`frontend/src/markdown/markdown.ts`). It mounts components into placeholders for `mermaid` and `oea-diagram` blocks and shows every other block as code. The editor is Nuxt UI's TipTap editor with Markdown content.

Starting points in the code and the deployment:

- **CSP.** `SecurityConfiguration` sends the fixed policy `backend/src/main/resources/portal/content-security-policy.txt` on every response outside `/api` through a `ContentSecurityPolicyHeaderWriter`, and `X-Frame-Options: DENY` on every response. The policy has no `frame-src`, so `default-src 'self'` applies, and it has `frame-ancestors 'none'`. `frontend/scripts/csp-smoke.mjs` reads the same file.
- **Portal files.** `PortalConfiguration` serves the built client from `oea.portal.directory`: `/assets/**` immutable, every other file `no-cache`.
- **Outbound HTTP.** No outbound HTTP to configured URLs exists yet, so there is no SSRF guard. The backend jar holds no HTTP client library; only the JDK `HttpClient` is available. `LoopbackAddresses` and `TrustedProxies` classify addresses only for incoming requests.
- **Settings.** `/admin/settings` (SCR-038) is `planned`; `settings:manage` exists and is held by `system-admin`. The policy settings (`settings.password-policy-changed`) are audited with category `security`, severity `high`.
- **Compose.** `compose.yaml` runs `postgres`, `migrate` and `backend`. Images are referenced as `docker.io/…@sha256:…`. Dependabot's `docker-compose` ecosystem already watches `/`. `scripts/generate_third_party_licenses.py` lists every `docker.io/` image of `compose.yaml` and fails on an image without an entry in `IMAGE_LICENSES`.
- **Electron.** There is no Electron client yet.

Affected ADRs:

- ADR-013 (spec-first);
- ADR-015 (Flyway);
- ADR-024 (audit);
- ADR-035 (Electron security baseline; frame and CSP rules apply when the client is built);
- ADR-036 (deployment, TLS reverse proxy);
- ADR-043 (licences, see D6).

## Goals / Non-Goals

**Goals:**

- the settings of both URLs in the admin UI, with the connection tests and the audit;
- the PlantUML rendering through the backend under REQ-178;
- the Draw.io preview within the instance and the editor on its own origin;
- the `plantuml` and `drawio` services in `compose.yaml`;
- the content security policy from the stored setting.

**Non-Goals:**

- entity mentions in Draw.io labels (S20);
- the portal view;
- WASM rendering of PlantUML;
- the other system settings;
- a Helm chart.

## Decisions

### D1 – Settings (V57)

`diagram_rendering_settings` is a single row:

| Column | Content |
|---|---|
| `id` | `SMALLINT` PK, check `= 1` |
| `plantuml_server_url` | `TEXT`, null or 1–2000 characters |
| `allowed_hosts` | `TEXT[]` not null, default empty, at most 20 entries |
| `drawio_editor_url` | `TEXT`, null or 1–2000 characters |
| `version` | `BIGINT` |
| `updated_at`, `updated_by` | |

V57 inserts the row with version 1 and neither URL. `oea_app` gets SELECT and UPDATE. An empty string in the API is stored as null.

### D2 – API

**Settings** need `settings:manage` (403 otherwise):

- `GET /admin/diagram-rendering` (`getDiagramRenderingSettings`) returns `{ plantumlServerUrl, allowedHosts, drawioEditorUrl }` and the version as `ETag`.
- `PUT /admin/diagram-rendering` (`updateDiagramRenderingSettings`) takes the same three fields with `IfMatchRequiredHeader`: 428 without the header, 412 `stale-version` when stale.
  - A write that changes nothing keeps the version and audits nothing.
  - Otherwise the write audits `settings.diagram-rendering-changed` (D8).
- `POST /admin/diagram-rendering/plantuml-test` (`testPlantumlServer`) takes `{ plantumlServerUrl, allowedHosts }`, so an unsaved value can be tested. The URL is validated as on the save (422). It renders a fixed diagram under D3 and answers 200 with `{ ok, reason? }`. `reason` is one of `address-not-allowed`, `unreachable`, `timeout`, `invalid-response` or `not-https`; `not-https` covers the TLS failures (handshake, certificate). The answer never contains the server's response. The test is not audited.

There is no endpoint for the Draw.io test: the browser loads the editor, so the browser tests it (D9).

**Rendering** needs `entity:read`:

- `GET /rendering/capabilities` (`getRenderingCapabilities`) returns `{ plantuml: boolean, drawioEditorUrl: string | null }` from the stored setting.
- `POST /rendering/plantuml` (`renderPlantuml`) takes `{ source }` and answers 200 with `image/svg+xml` (`type: string`). Its errors are:
  - 409 `urn:oea:problem:rendering-not-configured` when no server is configured;
  - 422 `validation-failed` naming `source` for a forbidden directive;
  - 502 `urn:oea:problem:rendering-failed` with the member `reason` (one of the reasons of the test), as the new schema `RenderingFailedProblem` (`allOf` `Problem`).

  Rendering is not audited. It counts against the per-principal rate limit and declares 429, like every authenticated operation.

The problem types follow the contract's convention of one type per cause (as `query-timeout`), so no `conflict` with a reason. 502 is new in the contract; it is declared inline on `renderPlantuml` only, with `application/problem+json`.

**Limits:**

| Rule | Answer |
|---|---|
| `plantumlServerUrl`, `drawioEditorUrl`: 0–2000 characters, empty means not configured | 400 by the contract (`maxLength: 2000`) |
| `plantumlServerUrl` not an absolute `https` URL, or `http` with a host outside `allowedHosts` | 422 naming `plantumlServerUrl` |
| `plantumlServerUrl` with user info, a query or a fragment | 422 naming `plantumlServerUrl` |
| `drawioEditorUrl` not an origin (scheme, host, optional port; no path other than `/`, no query, fragment or user info), or neither `https` nor `http` with a loopback host (`localhost`, `127.0.0.0/8`, `::1`) | 422 naming `drawioEditorUrl` |
| `allowedHosts` at most 20 entries, each 1–253 characters | 400 by the contract |
| an `allowedHosts` entry that is not a hostname or IP literal (scheme, port or path given), or a duplicate ignoring case | 422 naming `allowedHosts` |
| `source` 1–100 000 characters | 400 by the contract |

A forbidden directive is a line that, after leading whitespace, starts with `!include` (which covers `!includeurl`, `!includesub` and `!includedef`) or `!import`, ignoring case. The client shows the reason.

Every request string has a `maxLength`, so `check_openapi_conventions.py` needs no allowlist entry; the binary 200 response is not a request body and is not checked.

### D3 – Outbound guard

The new component `OutboundHttp` lives in `infrastructure`, so later webhooks and the LanguageTool server can reuse it.

**The client.** It uses Apache HttpClient 5 (`org.apache.httpcomponents.client5:httpclient5`, Apache 2.0, version managed by Spring Boot), a new dependency. The JDK `HttpClient` was checked and rejected for pinning:

- it has no resolver hook, so pinning means rewriting the URL to the IP;
- `Host` is a restricted header and needs the JVM-wide property `jdk.httpclient.allowRestrictedHeaders`;
- SNI and hostname verification would follow the IP. Setting SNI through `SSLParameters` per client and relying on the JDK trust manager to verify against the SNI name depends on JDK internals.

HttpClient 5 has a `DnsResolver` on its connection manager. The connection is made to the addresses the resolver returns, while SNI and hostname verification use the host of the request. That is the pinning this guard needs.

1. **Resolve.** The guard's `DnsResolver` resolves the host once with `InetAddress.getAllByName`. An IP literal is taken as is.
2. **Check the addresses.** Every address must be public unless the host (the name as configured, ignoring case) is in `allowedHosts`. If one address is blocked, the request is refused with `address-not-allowed` and nothing is sent. Blocked are:
   - loopback, link-local (169.254/16, fe80::/10), site-local and private (10/8, 172.16/12, 192.168/16, fc00::/7);
   - any-local, multicast, CGNAT (100.64/10) and IPv4-mapped IPv6 forms of these;
   - the metadata addresses 169.254.169.254 and fd00:ec2::254.
3. **Pin the address.** The resolver returns only the checked addresses, and the client connects to them. A second DNS answer cannot redirect the request (DNS rebinding). Connections are not reused: each request builds its own client with a connection manager of one connection (`PoolingHttpClientConnectionManagerBuilder`; HttpClient 5.6 has no builder for `BasicHttpClientConnectionManager`) and closes it afterwards, so a connection opened under an earlier `allowedHosts` is never reused.
4. **Limit the request.**
   - redirects are disabled, so a 3xx counts as `invalid-response`;
   - no proxy from the environment is used;
   - 5 s connect timeout, 10 s overall (a `Timeout` on the response and a deadline on the whole exchange);
   - the response must be 200 with `image/svg+xml` and is read up to 2 MB (2 097 152 bytes); more gives `invalid-response`.

The PlantUML request is `POST {url}/svg` with the source as `text/plain; charset=UTF-8`. That is the PlantUML server protocol for POST, which keeps the source out of URLs and proxy logs.

The response body is never logged. Only the status and the reason are logged at WARN.

### D4 – PlantUML block

The renderer mounts a `PlantumlBlock` for `plantuml` fences:

- It reads `getRenderingCapabilities` once per document load (shared with the Draw.io block).
- Without PlantUML, it shows the code with a warning icon and "PlantUML rendering is not configured", and sends no request.
- With PlantUML, it posts the source, sanitizes the SVG with the SVG profile of the Mermaid path (no `foreignObject`, `script` or event attributes, no external references in `href` and `xlink:href` except `#fragment`), and shows it.
- An error shows the code with the reason.
- In the editor preview, the request is debounced by 800 ms and the previous request is aborted.

### D5 – Draw.io preview

The preview must work without the Draw.io service (REQ-078 AC8). It must also be safe against HTML labels (AC9): `html=1` labels need a renderer that puts their HTML into the DOM.

**Decision: an isolated viewer frame with `@maxgraph/core`.**

**The renderer.** Two candidates were checked:

| | `@maxgraph/core` | draw.io static viewer |
|---|---|---|
| npm | yes (0.25.x, active) | no official package; vendored file |
| Licence | Apache 2.0 | Apache 2.0 |
| Size | tree-shakable ESM; the unpacked package of about 7 MB holds sources and maps, the viewer bundle is expected well under 1 MB minified | `viewer-static.min.js` of several MB |
| `mxGraphModel` XML | `ModelXmlSerializer` imports it | yes |
| `html=1` labels | yes, HTML labels in `foreignObject` | yes |
| CSP | no `eval` | loads stencils and fonts from its servers by default; parts use `eval` |
| Updates | Dependabot (npm) | by hand |

`@maxgraph/core` is chosen. The trade-off: stencil shapes of draw.io libraries (`shape=mxgraph.aws4.…`) are not built into maxGraph and fall back to a rectangle with the label. The editor shows them correctly; the preview is a preview. The CSP smoke test confirms that no `eval` is needed.

**The page.** The viewer is its own build: `vite.viewer.config.ts` builds `viewer.js` as one classic script (format `iife`, no code splitting, no `type="module"`) into `.viewer-build/`, from where the main build copies it to `dist/drawio-viewer/viewer.js` and lists its packages (`npm run build` runs the viewer build first); `public/drawio-viewer/index.html` loads it with `<script src="viewer.js">` without `crossorigin`. `npm run build` runs both builds. A module script was rejected: from an opaque origin it is a CORS request with `Origin: null`, and the portal files send no CORS headers. A classic script is a no-cors request and loads. In the dev server and Storybook, the same page is served from the viewer build.

**The policy of the page.** The backend sends for `/drawio-viewer/**`:

`default-src 'none'; script-src {origin}; style-src {origin} 'unsafe-inline'; img-src {origin} data:; base-uri 'none'; form-action 'none'; frame-ancestors {origin}`

with `X-Frame-Options: SAMEORIGIN` instead of `DENY`. `{origin}` is the external origin of the request, computed as for the origin check (`X-Forwarded-*` from a trusted proxy, ADR-036 §8). An absolute origin is used instead of `'self'`, because the page runs with an opaque origin, and browsers do not agree on what `'self'` matches there. A forged `Host` header changes only the policy of the forger's own response. Inline event handlers in labels are blocked by `script-src` as a second line of defence, and `img-src` keeps label images from reaching other hosts.

**The sandbox.** The page runs in `<iframe sandbox="allow-scripts" src="/drawio-viewer/index.html">`, without `allow-same-origin`. Its origin is opaque, so a script in a label cannot reach the application, its cookies or its API.

**Messages.**

- The application posts `{ xml }` to the frame with the target origin `*`, since the frame's origin is opaque; the frame was created by the application with a fixed `src`.
- The frame accepts a message only when `event.source` is `window.parent` and `event.origin` equals the origin of its own `location.href`.
- The frame answers with `{ height }`, a number only. The application accepts only messages whose `source` is that frame's `contentWindow`, and clamps the height to 40–2000 px.

**Fallback.** Before posting, the XML is parsed with `DOMParser`. Invalid XML, or a root other than `mxGraphModel`, shows the code with an error mark. An empty block shows "Add Draw.io diagram".

The sanitized-SVG variant was rejected. It would mean storing an exported SVG next to the XML (REQ-078 keeps only the XML), and preview HTML labels would still need `foreignObject` with HTML.

### D6 – Containers and the Draw.io editor

**Services.** `compose.yaml` gets two services, both with `restart: unless-stopped`, no volumes and no secret:

- `plantuml`: `docker.io/plantuml/plantuml-server:jetty-v<version>@sha256:<digest>`, with `PLANTUML_SECURITY_PROFILE: SANDBOX` (no file access, no URL includes) and the port `${OEA_PLANTUML_BIND:-127.0.0.1}:${OEA_PLANTUML_PORT:-8082}:8080`. The backend reaches it as `http://plantuml:8080` on the Compose network; the administrator enters that URL and allows the host `plantuml`. The published loopback port serves diagnostics only.
- `drawio`: `docker.io/jgraph/drawio:<version>@sha256:<digest>`, with the port `${OEA_DRAWIO_BIND:-127.0.0.1}:${OEA_DRAWIO_PORT:-8081}:8080`. The operator publishes it behind the TLS proxy under a host of its own (its own origin), and the administrator enters that origin.

The backend gets no new variable. Both images are digest-pinned; Dependabot's existing `docker-compose` ecosystem on `/` updates them, so `.github/dependabot.yml` stays unchanged.

**Licences (ADR-043).** The images are pulled from their registries by the operator and run as separate processes that OEA talks to over HTTP. OEA does not redistribute or link them. That is the position of the `postgres` image, which the generator already lists as runtime environment (ADR-043 point 4). So:

- `IMAGE_LICENSES` gets `drawio` (Apache-2.0) and `plantuml-server` (GPL-3.0; PlantUML under its own licences). Without them, `generate_third_party_licenses.py --check` fails on the new `docker.io/` references.
- The heading of the section becomes "Runtime Environment (Container Images)" with a sentence that the services of `compose.yaml` are pulled and run as separate processes.
- Point 2 (allowed licences) applies to linked and bundled components only, so GPL-3.0 of the PlantUML server is acceptable as a separate process.

The frontend adds `@maxgraph/core` (Apache 2.0) and the backend `httpclient5` (Apache 2.0); both are allowed by point 2.

**Embed URL.** The editor opens at `{drawioEditorUrl}/?embed=1&proto=json&spin=1&ui=min&stealth=1&offline=1&noSaveBtn=1&saveAndExit=1&lang={ui locale}`. Checked against the draw.io embed documentation:

- `embed=1`, `proto=json` and `spin=1` as documented;
- `noSaveBtn=1` replaces "Save" with "Save and Exit", and `saveAndExit=1` keeps that button; "Exit" stays;
- `stealth=1` disables the features that need an external service, and `offline=1` disables plugins and remote libraries;
- `configure=1` is not used, so the editor does not wait for a `configure` action.

The implementation checks the parameters once by hand against the pinned image and notes the result in the pull request (task 3.3); the automated tests use a stub editor page.

Checked by hand on 2026-12-05 against `jgraph/drawio:32.8.0` (task 3.3) in a sandboxed frame of another origin: the editor sends `{"event":"init"}` first and answers `load` with the model; with `ui=min` the entries "Save & Exit" and "Exit" are in the menu of the editor (the German UI: "Speichern & Beenden", "Beenden"); "Save & Exit" sends `{"event":"save","exit":true,"xml":…}` with an `mxfile` that holds an uncompressed `mxGraphModel` in its `diagram` (no separate `exit` event follows, so `save` with `exit` closes the modal); with `stealth=1` and `offline=1` the page made no request to a host other than the editor's own. The PlantUML server `jetty-v1.2026.10` answers `POST /svg` with a `text/plain` body with `Content-Type: image/svg+xml`.

**Modal frame.** The modal holds `<iframe sandbox="allow-scripts allow-same-origin allow-downloads allow-popups" referrerpolicy="no-referrer">`. `allow-same-origin` is safe here, because the frame has its own origin.

**Bridge.** The bridge accepts a message only when `event.origin` equals the origin of `drawioEditorUrl` and `event.source` is the frame's `contentWindow`. It posts only with that origin as the target. The JSON protocol:

1. `{event: 'init'}` → the bridge posts `{action: 'load', xml, autosave: 0}`, with an empty `<mxGraphModel/>` for a new block;
2. `{event: 'save', xml, exit: true}` → the XML is checked with `DOMParser`: the root must be `mxGraphModel`, or `mxfile` whose first `diagram` holds an uncompressed `mxGraphModel`, which is taken;
3. the `mxGraphModel` is written into the block, and the modal closes;
4. `{event: 'exit'}` → the modal closes without a change.

The `save` event carries the XML, so no `export` action is needed. A compressed `diagram` is refused with a message. Messages are parsed as JSON in a try block, and unknown events are ignored.

**Content limit.** XML that would push the chapter content over 100 000 characters is refused in the editor with the limit message, and the modal stays open.

**Who sees the editor.** "Open in Draw.io" and "Insert Draw.io diagram" are offered only with `drawioEditorUrl`, `entity:write` and a writable document.

### D7 – Content security policy

**Template.** `content-security-policy.txt` stays the base policy without `frame-src`. The new bean `PortalContentSecurityPolicy` builds the policy of a response outside `/api` as the base policy plus:

- `; frame-src 'self' {origin}` when `drawioEditorUrl` is set, with the origin normalized (no trailing slash, default port omitted);
- `; frame-src 'self'` otherwise.

`SecurityConfiguration` replaces the static `ContentSecurityPolicyHeaderWriter` of the portal by a `HeaderWriter` that asks the bean, and writes the viewer policy (D5) for `/drawio-viewer/**`. `frameOptions().deny()` is replaced by two matcher-scoped `XFrameOptionsHeaderWriter`s: `DENY` everywhere except `SAMEORIGIN` for the viewer. `PORTAL_CONTENT_SECURITY_POLICY` stays as the base policy for the tests.

**Freshness.** The bean caches the policy together with the settings version:

- a committed settings update replaces the cached value (transactional event after commit);
- before use, the cached version is compared with the stored version at most every 30 s, which covers a second backend instance.

An HTML response therefore costs no database read in the common case.

**Running pages.** A page keeps the policy it was loaded with. The client reads `getRenderingCapabilities` once per document load, so the offered editor always matches the `frame-src` of the page. After a save that changes `drawioEditorUrl`, SCR-038 reloads the page, so the new policy applies and the test (D9) can frame the new origin. Other open pages follow on their next load.

**Smoke test.** `csp-smoke.mjs` reads the base policy and appends `frame-src` the way the backend does. It covers SCR-069 with a `drawio` preview in the viewer frame under the viewer policy, and the policy with and without a Draw.io origin.

**No startup validation.** There is no deployment variable, so `startup-safety` is unchanged; the origin is validated on save (D2).

### D8 – Audit

`settings.diagram-rendering-changed` (category `security`, severity `high`, outcome `success`, as `settings.password-policy-changed`) records the old and new `plantumlServerUrl`, `allowedHosts` and `drawioEditorUrl`, each only when it changed. The URLs are not secret, because user info is rejected. The target is `diagram-rendering` with ID 1. A rejected write and the tests are not audited.

### D9 – SCR-038

The route is `/admin/settings`. The page "System settings" holds only the section "Diagram rendering" in this change:

- **PlantUML:** the field "PlantUML server URL" with the hint that the source of PlantUML blocks is sent to that server; the list "Allowed internal hosts", with add and remove, at most 20; "Test connection" with the result as text.
- **Draw.io:** the field "Draw.io editor URL" with the hint that the browser loads the editor from it; "Test connection".
- "Save", the 412 dialog, and a link to the manual page.

**Draw.io test.** It loads `{drawioEditorUrl}/?embed=1&proto=json&stealth=1&offline=1` in a hidden frame with the sandbox of D6 and waits for the `init` message, checked by origin and source as in the bridge:

- `init` within 10 s → ok;
- no message within 10 s → `timeout`;
- a message from that origin that is not JSON with `event: 'init'` → `invalid-response`;
- `unreachable` and `not-https` cannot be told apart in a browser and are not produced by this test; a wrong scheme is refused by the save.

The frame is allowed only by the page's `frame-src`, so the test runs against the saved URL. While the field holds an unsaved change, the Draw.io test is disabled with the hint "Save first".

The admin menu lists the page for holders of `settings:manage`. The page is in en and de. The legacy SVG mockup of SCR-038 is replaced by a story (ADR-031).

## Data Model

`docs/data-model.puml` gets `diagram_rendering_settings` with the columns of D1.

## Owner Decisions Folded In

- 2026-12-05: licensing of the helper service images (`postgres`, `plantuml-server`, `drawio`) is done on the customer side and is the operator's responsibility. OEA does not distribute them, `compose.yaml` only references them, and `THIRD-PARTY-LICENSES.md` lists them for information only. ADR-043 point 4 is clarified (task 4.4).

- 2026-12-05:
  - PlantUML and Draw.io ship as containers of their own (official images, pinned) and are configured alike, by an administrator in the system settings, with a connection test each;
  - nothing is preconfigured; without configuration PlantUML shows the code with a warning and Draw.io only the preview;
  - no deployment variable for either.
- Q9 (2026-10-13): nothing leaves the instance without explicit configuration.

## Risks / Trade-offs

- **The PlantUML server profile.** The shipped `plantuml` service runs with `SANDBOX`. An external server configured by the administrator may not. OEA rejects include directives, but cannot enforce the profile. The manual says so.
- **The images are moving targets.** They are pinned by digest, and Dependabot updates them.
- **Bundle of the viewer.** The viewer is loaded only inside its frame, and only when a chapter has a `drawio` block. Stencil shapes fall back to rectangles in the preview.
- **The viewer policy depends on the request origin.** It is correct only when the proxy headers are, which the origin check already requires (ADR-036 §8).
- **Load on the PlantUML server.** Rendering is bounded by the per-principal rate limit and the debounce, not by a concurrency limit of its own.
- **Electron.** When the client is built, it needs a `frame-src` for the Draw.io origin and an opaque viewer frame under ADR-035.

## Migration Plan

V57 is additive. A deployment without the new services keeps working: PlantUML blocks show their code, and Draw.io blocks their preview.

## Open Questions

- none
