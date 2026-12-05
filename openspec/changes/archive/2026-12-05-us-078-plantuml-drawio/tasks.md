# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: the five operations of D2 with `x-oea-authorization`. The settings operations use `settings:manage` and the rendering operations `entity:read`. `IfMatchRequiredHeader` is on the PUT, and the GET returns the `ETag`. Every authenticated operation declares 429. The schemas carry their limits:
  - `plantumlServerUrl` and `drawioEditorUrl` 0–2000;
  - `allowedHosts` ≤ 20, each 1–253;
  - `source` 1–100 000.

  The test reason enum is `address-not-allowed`, `unreachable`, `timeout`, `invalid-response`, `not-https`. The problem types are `urn:oea:problem:rendering-not-configured` (409) and `urn:oea:problem:rendering-failed` (502, schema `RenderingFailedProblem` with `reason`). `renderPlantuml` answers 200 with `image/svg+xml`. The `planned` operations of `/admin/settings` stay unchanged.

  Verification: Redocly, `check_openapi_authorization.py` and its test, and `check_openapi_conventions.py` with its test, without a new allowlist entry.

## 2. Database and backend

- [x] 2.1 V57 (D1).

  Verification is the migration test: the single row with both URLs null and no hosts; a URL of 2000 characters accepted and 2001 rejected, for each URL column; 20 hosts accepted and 21 rejected.
- [x] 2.2 `OutboundHttp` (D3) on Apache HttpClient 5 with the guard's `DnsResolver`; then `./mvnw license:add-third-party` and the licence generator.

  Verification uses unit and integration tests, with a local HTTP(S) server and a stubbed resolver:
  - each blocked range is refused, parameterized with 127.0.0.1, ::1, 0.0.0.0, 169.254.169.254, fd00:ec2::254, 10.0.0.5, 172.15.255.255 (public) against 172.16.0.1 and 172.31.255.255 (blocked) against 172.32.0.1 (public), 192.168.1.1, 100.63.255.255 (public) against 100.64.0.1 and 100.127.255.255 (blocked) against 100.128.0.1 (public), fc00::1, fe80::1 and ::ffff:10.0.0.5;
  - a public address is accepted;
  - an allowed host that resolves to a private address is accepted, matched ignoring case;
  - a host that resolves to one public and one private address is refused;
  - the connection goes to the checked address although the resolver answers differently on a second call, and TLS verifies the certificate against the host name (a certificate for another name gives `not-https`);
  - a redirect is not followed and gives `invalid-response`;
  - a connect timeout and a response slower than 10 s give `timeout` (with shortened timeouts in the test);
  - a body of 2 097 152 bytes accepted, 2 097 153 bytes rejected;
  - a status other than 200 or a content type other than `image/svg+xml` gives `invalid-response`.
- [x] 2.3 The settings, the PlantUML test and the rendering endpoints (D2), with the audit of D8.

  Verification:
  - **Settings:** read and write of all three fields; an unchanged write keeps the version and audits nothing; 428 and 412.
  - **PlantUML URL rules:** `https` accepted; `http://plantuml:8080` rejected with 422 unless `plantuml` is allowed; user info, a query and a fragment rejected.
  - **Draw.io URL rules:** `https://drawio.example.org`, `https://drawio.example.org:8443`, `https://drawio.example.org/` (stored without the slash), `http://localhost:8081`, `http://127.0.0.1:8081` and `http://[::1]:8081` accepted; `http://drawio.example.org`, `https://drawio.example.org/edit`, `https://drawio.example.org/?a=1`, `https://drawio.example.org#x`, `https://user@drawio.example.org` and `ftp://drawio.example.org` rejected with 422.
  - **Limits:** 2000 accepted, 2001 rejected (400), for both URLs; 20 hosts accepted, 21 rejected (400); a host of 253 characters accepted, 254 rejected (400); an empty host rejected (400); `https://plantuml` and `plantuml:8080` as hosts rejected (422); an empty URL means not configured.
  - **Permissions:** 403 without `settings:manage` for the settings and the test; 403 without `entity:read` for rendering and capabilities; 401 without a session.
  - **Rendering:**
    - with a stub PlantUML server, the source is sent to `/svg` as `text/plain` and the SVG is returned;
    - without a server, 409 `rendering-not-configured`;
    - each forbidden directive gives 422 and sends nothing, parameterized over `!include`, `!includeurl`, `!includesub`, `!includedef` and `!import`, case variants and leading whitespace; a line `note !include x`, where the directive does not start the line, is accepted;
    - a source of 100 000 characters accepted, 100 001 rejected (400), and an empty source rejected (400);
    - a server error gives 502 `rendering-failed` with the reason;
    - the test never returns the body.
  - **Capabilities:** both values follow the stored setting.
  - **Audit:** the event with the old and new values of the changed fields only, and no audit for a rejected write or a test.
- [x] 2.4 The content security policy from the setting (D7) and the viewer page (D5).

  Verification:
  - with `https://drawio.example.org` stored, `index.html` has `frame-src 'self' https://drawio.example.org`; without, `frame-src 'self'`;
  - after a save, the next response has the new policy without a restart; a change written by another instance is picked up after the refresh interval (with a shortened interval in the test);
  - `/drawio-viewer/index.html` behind a trusted proxy with `X-Forwarded-Proto: https` and `X-Forwarded-Host: oea.example.org` has the viewer policy with `https://oea.example.org` and `X-Frame-Options: SAMEORIGIN`;
  - `index.html` and `/assets/` keep `frame-ancestors 'none'` and `X-Frame-Options: DENY`; API responses keep their policy.
- [x] 2.5 Cucumber `diagram-rendering.feature`, on an instance of its own: the settings, the PlantUML test and the rendering through a stub server, and the refusal of a metadata address (REQ-178 AC1, AC4).

## 3. Frontend

- [x] 3.1 `PlantumlBlock` (D4) in the shared renderer and the editor preview.

  Verification is unit specs for:
  - not configured: the code with the warning, and no request;
  - rendered and sanitized: a `script`, a `foreignObject`, an `onload` and an external `href` in the SVG are removed;
  - an error with its reason;
  - the debounce: a change after 799 ms sends nothing, at 800 ms one request, and the previous request is aborted.
- [x] 3.2 The Draw.io viewer build (`vite.viewer.config.ts`, classic script) with `@maxgraph/core`, the viewer page and `DrawioBlock` (D5). Then run `npm run build` and the licence generator.

  Verification:
  - unit specs: invalid XML and a root other than `mxGraphModel` show the code with an error mark; an empty block shows "Add Draw.io diagram"; a message from a window other than the frame is ignored; a height of 39 is clamped to 40, 2001 to 2000, and a non-number is ignored;
  - a story test checks that the preview renders two shapes and an edge, and that the payloads of REQ-180 AC2 and REQ-078 AC6 and AC9 run no script, by asserting that no `alert` or `window` side effect occurs;
  - the CSP smoke test: the viewer frame renders under the viewer policy without a violation.
- [x] 3.3 The Draw.io editor modal and bridge (D6), with "Open in Draw.io" and "Insert Draw.io diagram".

  Verification is unit specs with a fake frame:
  - `init` → `load` with the block's XML, or an empty `<mxGraphModel/>` for a new block;
  - `save` → the block is updated and the modal closes; `mxfile` with an uncompressed `diagram` is unwrapped, a compressed one is refused;
  - `exit` closes without a change;
  - a message of a foreign origin, or of the right origin from another window, is ignored, and so is a message that is not JSON;
  - XML with a root other than `mxGraphModel` or `mxfile` is refused;
  - content of exactly 100 000 characters is accepted, 100 001 keeps the modal open with the limit message;
  - neither action is offered without `drawioEditorUrl`, without `entity:write` or for a read-only document.

  A story with a stub editor page covers the round trip. Once, by hand, the embed parameters and the JSON protocol are checked against the pinned `jgraph/drawio` image; the result goes into the pull request.
- [x] 3.4 SCR-038 with the section "Diagram rendering" (D9), its route, the admin menu entry and the story `SCR-038-system-settings.stories.ts`, which replaces the legacy SVG mockup. It is in en and de.

  Verification is unit specs for:
  - save with the payload, and the 412 dialog;
  - a page reload after a save that changed the Draw.io URL, and none otherwise;
  - adding the 20th host, with adding a 21st disabled;
  - the PlantUML "Test connection" with success and each reason;
  - the Draw.io test: `init` at 9.9 s → success, nothing by 10 s → `timeout`, a non-`init` message from the origin → `invalid-response`, a message from another origin ignored; disabled while the field holds an unsaved change;
  - the menu entry only with `settings:manage`.

## 4. Deployment and documentation

- [x] 4.1 `compose.yaml`: the `plantuml` and `drawio` services (D6), digest-pinned under `docker.io/`, with `PLANTUML_SECURITY_PROFILE: SANDBOX`, the bind and port variables, and `.env.example`. `IMAGE_LICENSES` in `scripts/generate_third_party_licenses.py` gets `drawio` and `plantuml-server`, and the section heading changes as in D6. `.github/dependabot.yml` stays as it is (the `docker-compose` ecosystem covers both).

  Verification: `docker compose config` is valid with an otherwise complete `.env`; the deployment checks (no literal secret, no default for a secret) pass; `generate_third_party_licenses.py --check` passes.
- [x] 4.2 The manual (en/de):
  - "Entity documentation" with PlantUML and Draw.io, and what readers see without configuration;
  - the new administration page "Diagram rendering": both services, Draw.io behind the TLS proxy under a host of its own, `http://plantuml:8080` with the allowed host `plantuml`, both settings and tests, and the risk of an external PlantUML server without `SANDBOX`;
  - the installation page links to it.
- [x] 4.3 The documents to update:
  - SCREENS.md (SCR-038 `implemented`, SCR-069 with the blocks);
  - the audit catalog (`settings.diagram-rendering-changed`);
  - `docs/data-model.puml`;
  - `THIRD-PARTY-LICENSES.md`, regenerated;
  - REQ-068 (PlantUML through a configured server, no WASM), REQ-078 (the preview with maxGraph in an isolated frame, the editor URL in the system settings instead of `MetamodelConfiguration`, AC8 for the preview only without configuration, AC5 and AC7 moved) and REQ-178 (the PlantUML server implemented);
  - US-072 and US-077;
  - the sprint plan (the status of change 3 and the owner decisions of this change).

  Then run `generate_traceability.py`.
- [x] 4.4 ADR-043 point 4 clarified (owner decisions 2026-12-05): OEA does not distribute the helper service images (`postgres`, `plantuml-server` under GPL-3.0, `drawio` under Apache-2.0). `compose.yaml` only references them; the operator pulls and runs them and is responsible for complying with their licences. OEA lists them in `THIRD-PARTY-LICENSES.md` for information only (name, image, main licence), not as distributed components, and point 2 does not apply to them. The change history of the ADR names the decision. The manual (setup page and "Diagram rendering", en/de) states the operator's responsibility.

## 5. Checks

- [x] 5.1 All local checks:
  - the full backend verify;
  - in the frontend: unit tests, `vue-tsc --build` run as in CI without `components.d.ts` and `auto-imports.d.ts`, the story tests, `npm run build` and `npm run test:csp`;
  - `openspec validate us-078-plantuml-drawio --strict` and `openspec validate --specs --strict`;
  - the links, screens, manual and traceability scripts;
  - the licence check;
  - markdownlint on every changed Markdown file;
  - Redocly and the contract checks;
  - `python3 scripts/sync_agent_config.py --check`.
