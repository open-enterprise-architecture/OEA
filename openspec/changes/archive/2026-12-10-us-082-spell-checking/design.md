# Design

## Context

- **Chapter editor.** The only WYSIWYG editor of OEA is the chapter editor (`frontend/src/features/documentation/components/ChapterEditor.vue`), Nuxt UI's TipTap editor with Markdown content and the `[[` mention and `{{` reference extensions of changes 1 and 2a (`state/entityMention.ts`, `state/chapterReference.ts`, `state/editor.ts`). Entity descriptions and free-text properties are plain text fields; the browser checks them already, because `spellcheck` defaults to on for `textarea` and text inputs. REQ-080 names "all WYSIWYG editors", and that is the chapter editor.
- **PlantUML as the model.** Change `us-078-plantuml-drawio` brought the single-row `diagram_rendering_settings` (V57), `GET/PUT /admin/diagram-rendering` with `If-Match`, the connection test, the audit `settings.diagram-rendering-changed` (category `security`, severity `high`), `GET /rendering/capabilities` (`entity:read`) and the outbound guard `io.oea.infrastructure.outbound.OutboundHttp` (Apache HttpClient 5, DNS pinning, blocked addresses, no redirects, 5 s connect and 10 s overall timeout, 2 MB answer). `OutboundHttp.postText` posts only `text/plain` and reports every non-200 answer as `invalid-response` without its status. The URL rules are `RenderingUrlRules` (package-private in `io.oea.app.rendering`, `plantumlUrl` names the field `plantumlServerUrl`); the test answer is `RenderingTestResult` with `RenderingFailureReason`.
- **Preferences.** `PUT /me/preferences` (`updateMyPreferences`, authenticated, 403 for service accounts and the system admin account, which has no person) stores `uiLanguage` in `persons.ui_language`; `GET /me` returns it. It replaces the whole body (`required: [uiLanguage]`).
- **Request limits.** Every authenticated request counts against 600 requests per minute per principal.
- **Compose.** `compose.yaml` runs `postgres`, `migrate`, `backend`, `plantuml` and `drawio`; images are digest-pinned and Dependabot's `docker-compose` ecosystem updates them. `scripts/generate_third_party_licenses.py` needs an `IMAGE_LICENSES` entry for every `docker.io/` image.

## Owner decisions 2026-12-10

- A maintained community image that meets the criteria of D5 is acceptable for the optional `languagetool` service.
- The LanguageTool check also covers entity descriptions and free-text properties, in change 3b `us-082-spell-checking-text-fields`.
- An administrator may enter an external `https` LanguageTool server, as with PlantUML: audited, with the notice in SCR-038 that chapter text is sent to the server.

## Goals / Non-Goals

**Goals:**

- the browser check in the chapter editor, on by default;
- the optional LanguageTool check through the backend, with settings, test, audit and the outbound guard;
- underlines by category, the suggestion popover, the preferences per person;
- the optional `languagetool` service in `compose.yaml`.

**Non-Goals:**

- LanguageTool's n-gram data, personal dictionaries, or "add to dictionary" (the browser's own dictionary covers the browser check);
- a check in the portal or in read-only views;
- the LanguageTool check of entity descriptions and free-text properties: owner decision 2026-12-10 wants it, and it follows as change 3b `us-082-spell-checking-text-fields` (an underline overlay for plain text fields, reusing the endpoint, the settings and the preferences of this change);
- a public LanguageTool service with an API key (REQ-080 AC6 asks for self-hosted; an `https` URL of another host is possible, but no key is sent).

## Decisions

### D1 – Settings (V65)

`spell_checking_settings` is a single row like `diagram_rendering_settings`:

| Column | Content |
|---|---|
| `id` | `SMALLINT` PK, check `= 1` |
| `language_tool_url` | `TEXT`, null or 1–2000 characters |
| `allowed_hosts` | `TEXT[]` not null, default empty, at most 20 entries |
| `version` | `BIGINT` |
| `updated_at`, `updated_by` | |

V65 inserts the row with version 1 and no URL. `oea_app` gets SELECT and UPDATE. An empty string in the API is stored as null.

**API** (`x-oea-authorization` `{"access": "permission", "permissions": ["settings:manage"]}`, new tag `Spell Checking` with the description "The spell checking of the chapter editor through an optional LanguageTool server and its settings (US-082, REQ-080)"; one tag for the settings and the check, as `Rendering` holds both for PlantUML; the planned tag `System Settings` stays for `/admin/settings`):

- `GET /admin/spell-checking` (`getSpellCheckingSettings`) returns `SpellCheckingSettings` `{ languageToolUrl, allowedHosts }` and the version as `ETag` (`VersionETag`).
- `PUT /admin/spell-checking` (`updateSpellCheckingSettings`) takes `SpellCheckingSettings` with `IfMatchRequiredHeader`: 428 without, 412 when stale; responses 200, 400, 401, 403, 412, 422, 428, 429 as `updateDiagramRenderingSettings`. A write that changes nothing keeps the version and audits nothing. `SpellCheckingSettings`: `languageToolUrl` `[string, null]` with `maxLength: 2000`; `allowedHosts` array, `maxItems: 20`, items `minLength: 1`, `maxLength: 253`.
- `POST /admin/spell-checking/test` (`testLanguageToolServer`) takes `LanguageToolServerTest` `{ languageToolUrl (minLength 1, maxLength 2000), allowedHosts }` like `PlantumlServerTest` and answers 200 with the existing `RenderingTestResult` (`plugin-missing` is never reported here); further responses 400, 401, 403, 422 (the URL rules), 429. It checks the fixed text "This is a test." in `en-US` and expects a valid answer (D2). It is not audited.

**URL rules** are those of `plantumlServerUrl` (422 naming `languageToolUrl` or `allowedHosts`). `RenderingUrlRules` becomes public (it stays in `io.oea.app.rendering`, or moves to `io.oea.app.shared`), and `plantumlUrl(url, hosts)` becomes `serverUrl(url, hosts, field, label)`; the PlantUML calls pass `plantumlServerUrl` and "PlantUML server URL", so their field, messages and tests stay unchanged. `hosts` and `blankToNull` are reused as they are. Separate allowed hosts are kept on purpose: an allowed host is a permission to reach an internal address, and it belongs to the service it was granted for.

**Audit** `settings.spell-checking-changed`, category `security`, severity `high`, target `spell-checking` `1`, details `old` and `new` with the changed fields only.

### D2 – Check endpoint

`POST /documentation/spell-check` (`checkSpelling`, tag `Spell Checking`), `x-oea-authorization: {"access": "permission", "anyOfPermissions": ["entity:write", "solution:write"]}`: whoever can write a chapter, of an entity or of a solution. Reading needs no check. Responses 200, 400, 401, 403, 409, 429, 502.

Request `SpellCheckRequest` (both required):

| Field | Rule |
|---|---|
| `text` | string, `minLength: 1`, `maxLength: 20000`; the limit counts UTF-16 code units, as bean validation (`@Size`) and JavaScript's `length` do, so the batching of the editor (D6) and the backend agree |
| `language` | `SpellCheckLanguage`, a string enum `en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr`, `it` (the list of D8; exempt from the `maxLength` rule as an enum) |

The language is an enum instead of a pattern on purpose: `OutboundHttp` reports a non-200 answer without its status, and LanguageTool answers 400 for several causes, so a language the server rejects cannot be told apart reliably. With the enum, an unknown code is a 400 of the contract and nothing is sent; all seven codes are languages of LanguageTool.

Answer 200 `SpellCheckResult`: `{ matches: SpellCheckMatch[] }`, at most 200 items. `SpellCheckMatch`:

| Field | Content |
|---|---|
| `offset`, `length` | integers, UTF-16 code units in `text`; `length` ≥ 1 |
| `category` | `spelling`, `grammar` or `style` |
| `message` | at most 500 characters, cut with "…" |
| `suggestions` | at most 5 strings of at most 100 characters; longer ones are dropped |

Errors:

- 400 by the contract for the limits and for a language outside the enum, nothing sent;
- 409 `urn:oea:problem:spell-checking-not-configured` without URL, nothing sent;
- 502 `urn:oea:problem:spell-checking-failed` with `reason` (new schema `SpellCheckFailedProblem`, `allOf` `Problem`, `reason` a `RenderingFailureReason`), also for any non-200 answer of the server (`invalid-response`).

The check is not audited and counts against the per-principal limit (429). The text and the answer are never logged; failures log only the reason at WARN, like `DiagramRendering`. So that a DEBUG level set by an operator does not log the text either, `application.yml` sets the loggers `org.apache.hc.client5.http.wire` and `org.apache.hc.client5.http.headers` to `WARN`; this covers the PlantUML source as well.

**The LanguageTool request.** `POST {url}/v2/check`, `application/x-www-form-urlencoded; charset=UTF-8`, with `text`, `language` and `level=default`. The answer must be `application/json`. The mapping:

- `matches[].offset` and `length` are Java `char` positions, which are UTF-16 code units like JavaScript string indexes. A match with `length` < 1 or `offset + length` > text length is dropped.
- `rule.issueType` `misspelling` → `spelling`; `style`, `locale-violation`, `typographical`, `register` and `whitespace` → `style`; every other → `grammar`.
- `message` → `message`; `replacements[].value` → `suggestions`.
- Unparsable JSON or a missing `matches` array is `invalid-response`.

The first 200 matches by offset are kept.

### D3 – Capability flag

`RenderingCapabilities` gets `spellChecking` (required boolean): true exactly when `language_tool_url` is set. The editor already reads the capabilities once per document load, so no new request is needed. The name of the schema stays, although spell checking is not rendering; renaming it would break the contract for no gain.

### D4 – Outbound guard

`OutboundHttp` gets a general `post(URI uri, ContentType requestType, byte[] body, Collection<String> allowedHosts, String expectedType)`; `postText` becomes a call of it (the body as UTF-8 bytes with `text/plain; charset=UTF-8`). The checks, the pinning, the timeouts, the 2 MB limit and the handling of a non-200 answer (`invalid-response`) stay as they are; the request entity becomes a `ByteArrayEntity`. The LanguageTool client builds the form body with `URLEncoder.encode(value, UTF_8)` and posts it with `application/x-www-form-urlencoded; charset=UTF-8`, expecting `application/json` (the media type is compared without parameters, so `application/json; charset=UTF-8` is accepted). The PlantUML tests must keep passing unchanged.

### D5 – Compose service

`compose.yaml` gets:

- `languagetool`: a digest-pinned LanguageTool image, `profiles: [spellcheck]`, `restart: unless-stopped`, no volumes or secrets, the port `${OEA_LANGUAGETOOL_BIND:-127.0.0.1}:${OEA_LANGUAGETOOL_PORT:-8083}:<container port>` (diagnostics only, like `plantuml`; 8083 is free next to 8080–8082), and a memory hint in the comment (LanguageTool needs about 1–2 GB; the heap is set through the image's documented variable if it has one).

The administrator enters `http://languagetool:<container port>` and allows `languagetool`, as with PlantUML. The container port is the one the chosen image documents (8010 in REQ-080 and in the most widely used community image); the manual and the comment name it.

**The image.** LanguageTool itself is LGPL-2.1-or-later. It is run as a separate process and not redistributed or linked, so ADR-043 point 4 applies as for `plantuml-server` (GPL-3.0). REQ-080 names `languagetool/languagetool`; as far as known, the LanguageTool project publishes no image of its own, so a community image is expected (assumption, see Risks; whether that is acceptable is an open question to the owner, since the PlantUML and Draw.io services use official images). Criteria for the image (task 1.1):

- published on Docker Hub under `docker.io/` (Dependabot's `docker-compose` ecosystem updates it, and `generate_third_party_licenses.py` lists only `docker.io/` images);
- its source (Dockerfile, build) is public, so the packaging can be reviewed;
- it carries the latest LanguageTool release, and the image was updated within the last six months (the criterion is the image following upstream, not the upstream release cadence, which OEA does not control);
- the licence of the packaging is stated;
- it answers `POST /v2/check` without an API key on a documented container port;
- it starts and checks without network access: it downloads nothing at start (no n-gram or model download unless configured), so it works air-gapped (REQ-075);
- it runs as a non-root user;
- it is published for `linux/amd64`, ideally also `linux/arm64`.

**Chosen image (task 1.1, 2026-12-10):** `docker.io/erikvl87/languagetool:6.8-dockerupdate-1@sha256:4010609d184061db012accb65526349cddc7c15166c150b8b6bf69e465ffd731` (the tag `latest` of the same digest; LanguageTool 6.8, container port 8010, heap through `Java_Xms` and `Java_Xmx`, which `compose.yaml` sets to 512m and 1536m by default). Result per criterion:

| Criterion | Result |
|---|---|
| `docker.io/` | yes, `erikvl87/languagetool` (about 6.5 million pulls) |
| Public source | yes, github.com/Erikvl87/docker-languagetool (Dockerfile, `start.sh`, `config.properties`; build from the upstream tag `v6.8`) |
| Latest release, updated within six months | LanguageTool 6.8 is the latest upstream tag; the image was rebuilt on 2026-11-25 |
| Licence of the packaging | LGPL-2.1 (`LICENSE.txt` of the repository) |
| `POST /v2/check` without key on a documented port | yes, port 8010 (`EXPOSE 8010`); a `This is a tset.` check in `en-US` answered a `misspelling` match at offset 10, length 4 |
| No download at start | yes: the language identification model is fetched at build time into the image; the start script only runs `java`; the check above worked on a `podman network create --internal` network without internet |
| Non-root | yes, user `languagetool` (`id -u` is 100) |
| `linux/amd64` | yes, and `linux/arm64` |

If no image meets the criteria, task 1.2 stops and the owner decides; the other tasks do not depend on the image, since the backend talks to any LanguageTool server the administrator configures. Building an own image is not an option of this change, because OEA would then redistribute LanguageTool.

The profile keeps the default start of `compose.yaml` small; the manual says how to start it. `IMAGE_LICENSES` gets the image under its name (the last path segment without tag), for example `"languagetool": ("LanguageTool server (service \`languagetool\`, spell checking)", "LGPL-2.1-or-later (LanguageTool); packaging under its own licence; operating system packages under their own licenses")`.

### D6 – Browser check and the TipTap extension

**Browser check.** The editor gets `spellcheck="true"` and `lang="<check language>"` on its editable root through the `attributes` prop of the extension's ProseMirror plugin (a function of the current preferences), so a change applies without re-creating the editor; `UEditor`'s `editorProps` are read only at creation. Off (D8) sets `spellcheck="false"`.

**The extension** `languageToolCheck` (`frontend/src/features/documentation/state/spellCheck.ts`), a ProseMirror plugin with a decoration set. It sends checks only while the editor is editable, not in the preview and not on a read-only document (Non-Goals), with `spellChecking` true and the check on:

1. **Blocks.** The text blocks of the document (paragraph, heading, list item paragraph, table cell paragraph, blockquote paragraph), without `codeBlock` (Mermaid, PlantUML, Draw.io and plain code). Each block's text is taken with `textBetween`, an inline atom node (`entityMention`, `chapterReference`) contributing its shown name and a hard break `\n`; a position map from text offset to document position is kept. An empty or whitespace-only block is not sent.
2. **Masking.** The ranges of `entityMention` and `chapterReference` nodes, of `[[…]]`/`{{…}}` text not yet turned into a node, of inline code marks and of link marks whose text is their URL are recorded. A match that overlaps a masked range is dropped.
3. **Pause.** 500 ms after the last change of the document, the changed blocks are checked. A cache keyed by language and block text (at most 500 entries, least recently used) avoids checking unchanged blocks again. The first check after opening covers all blocks.
4. **Batches.** Blocks are joined with `\n\n` into requests of at most 20 000 characters; a block longer than 20 000 characters is cut into pieces at the last whitespace before the limit. At most 2 requests run at the same time; a newer pass aborts the older one.
5. **Answer.** The matches are mapped back to blocks and positions. Decorations carry the class `oea-spell-spelling`, `oea-spell-grammar` or `oea-spell-style` and are mapped through later transactions; a block whose text changed drops its decorations until its next check.
6. **Failure.** 409, 429, 502, a network error or a timeout of 15 s (the backend gives up after 10 s, so 15 s covers its answer) sets the toolbar indicator (an icon with the tooltip "Extended spell checking is unavailable") and clears no browser check. The next pass tries again, at most once per 30 s after a failure.

**Underlines.** Wavy underlines in CSS: spelling `--ui-error`, grammar `--ui-info`, style `--ui-text-dimmed`. Colour is not the only signal: the popover names the category.

### D7 – Suggestions

A click on a decoration, or `Mod-.` with the caret in one, opens a popover (Nuxt UI `UPopover`) at the match with:

- the category and the message as text (never HTML);
- up to 5 suggestions as buttons; a click replaces the match range in one transaction, only if the text of the range is still the text that was checked;
- "Ignore", which drops this match until the block changes.

Escape closes the popover and returns the focus to the editor. The popover is keyboard-reachable through `Mod-.`; the toolbar button has an `aria-pressed` state.

### D8 – Preferences

Three columns in `persons` (V65); like `ui_language`, a change does not raise `persons.version`, and the table grant of `oea_app` (V3) covers them:

| Column | Default |
|---|---|
| `spell_check_enabled` | `BOOLEAN NOT NULL DEFAULT true` |
| `spell_check_style_hints` | `BOOLEAN NOT NULL DEFAULT true` |
| `spell_check_language` | `TEXT NULL`, check against the list below |

`PUT /me/preferences/spell-checking` (`updateMySpellCheckingPreferences`, tag `Identity`, `{"access": "authenticated"}`, 403 for service accounts and the system admin account like `updateMyPreferences`; under `/me/`, so no `If-Match`, like `updateMyPreferences`) takes `SpellCheckingPreferences` `{ enabled, styleHints, language }`, all required, `language` null or a `SpellCheckLanguage` (`oneOf` the enum and `null`, so 400 otherwise). It answers 204 (400, 401, 403, 429) and is not audited, like the UI language. `Me` gets `spellChecking: SpellCheckingPreferences` (required; for principals without a person the defaults). The frontend saves only for `Me.principal.principalType` `person`, so the system admin account keeps its changes for the session without an error toast.

A separate operation keeps `updateMyPreferences` unchanged; merging both into one body would make every language switch send the spell checking fields.

**Language.** Without an override, the check language follows the UI language of the person: the chosen `uiLanguage`, or without one the browser language reduced to `de`, `en`, `fr` or `it` (any other → `en`); then `en` → `en-US`, `de` → `de-DE`, `fr` → `fr`, `it` → `it`. For `fr` and `it` the static texts are English (spec `platform/ui-language`), but the person writes in that language, so the check uses it. The toolbar menu offers "Automatic (<language>)" and the list above.

**Toolbar.** A button with the icon `i-lucide-spell-check` switches the check off and on; a menu next to it holds the language and "Show style hints". Changes apply at once and are saved in the background; a failed save shows the generic error toast and keeps the change for the session.

## Security

- **Authorization:** settings and test `settings:manage`; check `entity:write` or `solution:write`, checked from the contract before anything is sent; preferences only the own person (the operation takes no person ID).
- **SSRF:** the outbound guard of REQ-178 for every request to the server, including the test of an unsaved URL. The URL is validated on save and on test; the outbound guard checks it again at request time (scheme, resolution, blocked addresses), so a DNS change after the save does not open an internal address.
- **Data leaving the instance:** chapter text goes only to the configured server, after an explicit configuration by an administrator, audited (`settings.spell-checking-changed`, `security`, `high`). Without a URL nothing is sent (REQ-075). The section in SCR-038 says that chapter text is sent to the server; the manual recommends the self-hosted service.
- **Logging:** neither the text nor the answer is logged; failures log the reason only; the HttpClient wire and header loggers are capped at `WARN` (D2).
- **Input limits:** text 1–20 000 UTF-16 code units, language an enum of 7 codes, URL 1–2000, allowed hosts at most 20 of 1–253, answer 2 MB, at most 200 matches, 5 suggestions of at most 100 characters, message at most 500 characters; the request body limit of 1 MB is not reached (20 000 code units are at most 60 KB of UTF-8); the per-principal limit applies.
- **Output:** messages and suggestions are shown as text and inserted as text; no HTML from the server reaches the DOM.
- **CSP:** unchanged, since the browser talks only to the backend.

## Data Model

- `spell_checking_settings` (new, single row) and the business object `system-settings` (spell checking section).
- `persons.spell_check_enabled`, `spell_check_style_hints`, `spell_check_language` and the business object of the person (preferences).
- `docs/data-model.puml` gets both.

## Risks / Trade-offs

- **Image maintenance:** no LanguageTool image is published by the LanguageTool project itself as far as known; a community image is a supply-chain dependency. Digest pinning, Dependabot, the public source and the other criteria of D5 limit this; the profile keeps it off by default, and the backend never depends on it (any LanguageTool server can be configured).
- **Scope of REQ-080:** REQ-080 names "all WYSIWYG editors (Arc42 chapters, entity descriptions, free-text properties)". This change covers the chapter editor; the owner decided on 2026-12-10 that descriptions and free-text properties get the LanguageTool check as well, in change 3b `us-082-spell-checking-text-fields`. Until then they keep the browser check.
- **Memory:** LanguageTool needs 1–2 GB; hence the profile and the hint.
- **Offsets:** a wrong mapping of offsets would underline the wrong words; tests with umlauts, emoji (surrogate pairs) and masked mentions cover it.
- **Load:** a long document causes one or a few requests at opening, then only changed blocks; the cache and the batching keep it well within 600 requests per minute.
