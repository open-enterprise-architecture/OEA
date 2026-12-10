# Tasks

## 1. Check and deployment

- [x] 1.1 Confirm the facts of the design context on the pinned `jgraph/drawio:32.8.0` image: the registry entry `rnd` → `plugins/random.js`, the container path `/usr/local/tomcat/webapps/draw/plugins/random.js`, plugin loading with `p` and without `offline=1`, `Draw.loadPlugin`, the cell editor events, and `DRAWIO_CSP_HEADER` written as a meta tag. Record the result in the design. If a fact does not hold, stop and adjust the design before 1.2.

  Verification: the result is written in design D1/D2 with the image digest.
- [x] 1.2 `compose.yaml`: the read-only mount of `./deploy/drawio/oea-entity-search.js` and `DRAWIO_CSP_HEADER` (D1, D2), with comments.

  Verification: `docker compose config` shows the mount (`:ro`) and the policy; the digest is unchanged.

## 2. Contract and backend (D5)

- [x] 2.1 `api/openapi.yaml`: `drawioEntitySearch` in `DiagramRenderingSettings` and `RenderingCapabilities`, `plugin-missing` in `RenderingFailureReason`; Redocly lint, `python3 scripts/check_openapi_authorization.py`, `python3 scripts/test_check_openapi_authorization.py`.

  Verification: lint and both scripts pass; no operation added.
- [x] 2.2 Migration V64 and the setting in the settings service and audit; `docs/data-model.puml` and the system settings business object.

  Verification: integration tests: default false; switching on with a Draw.io URL stores and audits old and new value; switching on without a URL gives 422 naming `drawioEntitySearch`; clearing the URL while on gives 422 as well; without `settings:manage` 403; stale `If-Match` 412; capabilities carry the value.

## 3. Plugin (D3, D4)

- [x] 3.1 `deploy/drawio/oea-entity-search.js` (ES5, SPDX `AGPL-3.0-only`): readiness, `[[` detection in label editing, debounce, list with `textContent`, insertion as text, keys, strict origin and window checks.

  Verification: unit tests run with jsdom against the plugin's pure functions (query detection, message validation): `[[` alone gives an empty query; `[[CR` gives `CR`; a query with `]` or a line break gives none; 255 characters accepted, 256 none; a results message from another origin, another window, with a non-numeric `seq`, more than 10 items or a non-string name is ignored; the post target is `oeaOrigin`, never `*`; without `oeaOrigin` the plugin stays inactive.

## 4. Frontend (D4, D5)

- [x] 4.1 `bridge.ts` and `DrawioEditorModal.vue`: the embed URL with `p=rnd&oeaOrigin=…` and without `offline=1` only when the setting is on; handling `oea-entity-search-ready` and `oea-entity-search` with the searches of change 2a (solution search in a solution document); answers to the editor origin only; the notice when the plugin is not ready within 10 s after `init`; i18n (en/de).

  Verification: component tests (fake timers): setting off → URL as in us-078 (with `offline=1`, without `p`) and a search message is ignored; setting on → URL with `p=rnd` and `oeaOrigin`, without `offline=1`; a search from the frame with `q` of 255 characters is run and answered with `seq` and at most 10 names to the editor origin, 256 characters ignored; a search from another origin or window is ignored; a newer `seq` drops an older pending one; a failed search answers `error`; in a solution document the solution search is used; `ready` missing 10 s after `init` shows the notice, at 9.9 s not; the existing bridge tests pass.
- [x] 4.2 Connection test with the plugin check (`plugin-missing`) and the switch in SCR-038 (D5).

  Verification: component tests: success with `init` and `ready`; `plugin-missing` with `init` only; `timeout` without `init`; the switch is disabled without a Draw.io URL; the SCR-038 story shows the switch; `python3 scripts/check_screens.py` passes.

## 5. Smoke test (D7)

- [x] 5.1 `.github/workflows/drawio-plugin.yml` and the Playwright test with a harness page on another origin, the real `bridge.ts` and a stubbed search, against the `drawio` service of `compose.yaml`; triggered by changes to `compose.yaml`, `deploy/drawio/**` and `frontend/src/features/documentation/state/drawio/**`.

  Verification: the job passes on the current digest. It fails on purpose when the mount is removed, and when the plugin posts to `*` (checked once by hand and noted in the pull request). The assertions of D7 are all present, including the check that no request leaves the editor origin.

## 6. Wrap-up

- [x] 6.1 Manual (en/de): *Documenting entities* – `[[` in Draw.io labels, plain text that does not follow renames, no search with an external Draw.io URL, the notice when the plugin is missing; administration page "Diagram rendering" – the setting, the shipped container only, the mount, the CSP (also as a proxy header), the accepted risk on image updates and the check after a digest change; VitePress build.
- [x] 6.2 Doc sync: US-077 AC "Typing `[[` in a shape label" realigned (shipped container, setting) and US-077 done when all criteria hold; REQ-070 Draw.io context realigned; SCREENS.md SCR-038 and SCR-069; `THIRD-PARTY-LICENSES.md` unchanged (the image stays listed for information).
- [x] 6.3 `python3 scripts/generate_traceability.py`, `python3 scripts/validate_links.py`, `python3 scripts/check_screens.py`, markdownlint on the changed Markdown, `openspec validate us-077-drawio-entity-search --strict`, `openspec validate --specs --strict`.
