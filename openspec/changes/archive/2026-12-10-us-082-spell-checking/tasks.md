# Tasks

## 1. Image and deployment (D5)

- [x] 1.1 Choose the LanguageTool image against the criteria of D5 (`docker.io/`, public source, latest LanguageTool release and an update within six months, stated licence, `POST /v2/check` without key on a documented port, no download at start, non-root, `linux/amd64`). Record the image, version, digest, container port and the result per criterion in design D5. If no image meets the criteria, stop task 1.2 and report; do not build an own image. Tasks 2 to 5 do not wait for it.

  Verification: the result is written in D5; the pinned digest, run on an internal network without internet access (`podman network create --internal`), answers `POST /v2/check` with `text=This is a tset.&language=en-US` with a `misspelling` match, and `id -u` in the container is not 0.
- [x] 1.2 `compose.yaml`: the `languagetool` service under the profile `spellcheck` (D5), with comments; `IMAGE_LICENSES` in `scripts/generate_third_party_licenses.py` and the regenerated `THIRD-PARTY-LICENSES.md`.

  Verification: `docker compose config` without profile lists no `languagetool`, with `--profile spellcheck` it does, with the port bound to `127.0.0.1` and the image pinned by digest; `generate_third_party_licenses.py --check` lists the image with `LGPL-2.1-or-later`, not `UNKNOWN`; `check_compose_secrets.py` and `compose_smoke_test.sh` (no profile) pass.

## 2. Contract (D1, D2, D3, D8)

- [x] 2.1 `api/openapi.yaml`: the tag `Spell Checking`; the operations `getSpellCheckingSettings`, `updateSpellCheckingSettings`, `testLanguageToolServer`, `checkSpelling` (tag `Spell Checking`) and `updateMySpellCheckingPreferences` (tag `Identity`) with the responses of D1, D2 and D8; the schemas `SpellCheckingSettings`, `LanguageToolServerTest`, `SpellCheckLanguage`, `SpellCheckRequest`, `SpellCheckResult`, `SpellCheckMatch`, `SpellCheckFailedProblem`, `SpellCheckingPreferences` (the test answers the existing `RenderingTestResult`); the problem types `spell-checking-not-configured` (409) and `spell-checking-failed` (502) in the response descriptions; `RenderingCapabilities.spellChecking` and `Me.spellChecking` (both required). Redocly lint, `check_openapi_conventions.py`, `check_openapi_authorization.py` and both tests; regenerate the frontend types.

  Verification: lint and the four scripts pass; every request string has a `maxLength` or is an enum; `checkSpelling` has `anyOfPermissions` `entity:write`, `solution:write`, the settings operations `permissions` `settings:manage`; `updateSpellCheckingSettings` has `IfMatchRequiredHeader` with 412 and 428; the frontend type check passes with the `Me` fixtures given `spellChecking`.

## 3. Backend

- [x] 3.1 `OutboundHttp.post` with a request content type (D4); `postText` delegates to it.

  Verification: the existing outbound and PlantUML tests pass unchanged; a new test posts a form body with umlauts and an emoji (sent as UTF-8, percent-encoded) and reads JSON, also with `application/json; charset=UTF-8`; another media type and a non-200 answer fail with `invalid-response`; an answer of 2 097 152 bytes is read and one of 2 097 153 fails with `invalid-response`.
- [x] 3.2 Migration V65 (D1, D8), the settings store and service with `RenderingUrlRules` made public and `serverUrl(url, hosts, field, label)` (D1), the audit `settings.spell-checking-changed`, the controller, the connection test.

  Verification: integration tests: default null and empty; store with `If-Match` audits old and new; unchanged write keeps the version and audits nothing; 403 without `settings:manage`; 428 without and 412 with a stale `If-Match`; URL of 2000 characters accepted, 2001 rejected 400; 20 hosts accepted, 21 rejected 400; a host of 253 characters accepted, 254 rejected 400; the database check rejects a second row and a URL of 2001 characters; `http` outside the allowed hosts, user info, query, fragment, duplicate host ignoring case: 422 naming the field; test success and each failure reason with a stub server, never the server's body; the test is not audited; the PlantUML URL tests pass unchanged.
- [x] 3.3 The check (D2): the LanguageTool client, the mapping and the limits; the capability flag (D3); the HttpClient wire and header loggers at `WARN` in `application.yml`.

  Verification: tests against a stub server: the request is form-encoded with `text`, `language`, `level`; issue types map to the three categories; text of 20 000 code units (also one ending in an emoji, counted as 2) and of 1 accepted, 20 001 and empty rejected 400 without a request; each of the 7 languages accepted, `xx-YY` and `de-ch` rejected 400 without a request; 200 matches kept and the 201st dropped; 5 suggestions kept and the 6th dropped; a suggestion of 100 characters kept and one of 101 dropped; a message of 500 characters kept, 501 cut to 500 with "…"; a match outside the text or with length 0 dropped; offsets with umlauts and an emoji; 409 without URL and no request; a 400 and a 500 of the server → 502 `invalid-response`; 502 with each reason, the body never containing the server's answer; 403 with only `entity:read`, 200 with `entity:write` and with `solution:write`; nothing of the text in the log (captured output, also with the root logger at DEBUG); `spellChecking` in the capabilities true and false.
- [x] 3.4 Preferences (D8): columns, `PUT /me/preferences/spell-checking`, `Me.spellChecking`.

  Verification: defaults enabled, style hints on, language null; store and read back through `GET /me`; each listed language and null accepted; `xx-yy` and `de-ch` rejected 400 and nothing changes; a service account and the system admin account 403, and `GET /me` gives them the defaults; `persons.version` unchanged by a store; `updateMyPreferences` unchanged.
- [x] 3.5 Cucumber feature `spell-checking.feature` with the scenarios of the delta spec that the backend owns, against a stub LanguageTool server.

  Verification: the feature passes in `mvn verify`.

## 4. Frontend

- [x] 4.1 The extension `state/spellCheck.ts` (D6): blocks, masking, pause, cache, batches, concurrency, mapping, decorations, failure indicator.

  Verification: unit tests with fake timers: no request after 499 ms, one after 500 ms; unchanged blocks not sent again; the cache holds 500 blocks and the 501st evicts the least recently used one; code blocks and whitespace-only blocks never sent; no request while not editable, in the preview or with the check off; a block of 20 001 characters is split, 20 000 is not; 2 requests at the same time, a third waits, and an older pass aborted; a request still open at 14 999 ms is kept, at 15 000 ms aborted and counted as a failure; matches overlapping a mention, a `{{` reference or inline code dropped; offsets with umlauts and an emoji land on the right characters; 409, 429, 502 and a network error set the indicator and remove no browser check; after a failure no retry at 29 999 ms, one at 30 000 ms; without `spellChecking` no request.
- [x] 4.2 `ChapterEditor.vue`: `spellcheck` and `lang` on the root, the underline styles, the popover (D7), the toolbar button, the menu and the indicator (D8); i18n en/de.

  Verification: component tests: click and `Mod-.` open the popover; a suggestion replaces the text in one step and is undone by one undo; a suggestion is not applied when the text changed meanwhile; "Ignore" drops the underline; Escape returns the focus; the button toggles `aria-pressed` and `spellcheck`; style hints hidden → no `oea-spell-style`; language override sends `de-CH` and sets `lang`; automatic language from the UI language per the mapping; the preferences are saved through `updateMySpellCheckingPreferences`, not for the system admin account; a failed save shows the error toast and keeps the change; a suggestion or message with HTML is shown as text.
- [x] 4.3 SCR-038: the section "Spell checking" with URL, allowed hosts (at most 20), the hint that chapter text is sent to the server, save and test, like the PlantUML section; the SCR-038 story with the new section; SCR-069 story with underlines, the open popover and the indicator; SCREENS.md entries of SCR-038 and SCR-069.

  Verification: component tests of the section (save with `If-Match`, 412 notice, test result per reason, the 20th host can be added and a 21st cannot, disabled without `settings:manage`); the stories pass `test:stories` including a11y; `check_screens.py` passes.

## 5. Documentation

- [x] 5.1 Manual en and de: the spell checking in `usage/entity-documentation.md` and the section "Spell checking" with the Compose profile, the memory need, URL and allowed host in the administration page of the services (`administration/diagram-rendering.md` or a new page, both languages, identical `covers.stories` with US-082); the regenerated API reference with the tag `Spell Checking`; REQ-080 (version, AC status, the realignments of the proposal), US-082 (ACs, status), `docs/data-model.puml`, the business objects `system-settings` and `person`, `docs/audit-event-catalog.md` (`settings.spell-checking-changed`).

  Verification: `check_manual.py`, `validate_links.py`, `generate_traceability.py --check`, markdownlint pass; the VitePress build passes.

## 6. Checks

- [x] 6.1 All local checks of AGENTS.md "Before Pushing" and of the CI job "Requirements completeness"; `openspec validate us-082-spell-checking --strict`; backend `mvn verify`; frontend unit tests, type check, build, `test:stories`, `test:csp`.

  Verification: all pass.
