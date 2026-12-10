---
id: REQ-080
title: Spell checking in the WYSIWYG editor
type: functional
priority: could
status: accepted
version: 0.2.0
use_case: UC-09
created: 2026-06-26
last_updated: 2026-12-10
author: requirements-engineer
---

# REQ-080: Spell checking in the WYSIWYG editor

## Description

The WYSIWYG editors of OEA support spell checking. The base function uses the browser-native spellcheck (no implementation effort). Optionally, a LanguageTool server can be configured for extended grammar and style checking.

Scope (owner decision 2026-12-10): the chapter editor (Arc42 chapters) carries both functions in the change `us-082-spell-checking`. Entity descriptions and free-text properties are plain text fields, which the browser already checks (`spellcheck` is on by default for text fields); they get the LanguageTool check as well, in the change `us-082-spell-checking-text-fields`, which reuses the endpoint, the settings and the preferences of this change.

## Acceptance Criteria

**AC1** (Browser-native basis):

- TipTap editor element has `spellcheck="true"` set (and `lang` with the check language)
- The browser marks misspelled words with a red underline
- Right-click → browser correction suggestions (default behavior)

**AC2** (Language of the check):

- Browser spellcheck follows the `lang` attribute of the editor, which is the check language; without an override that is the user's UI language (REQ-079)
- If LanguageTool is active: check language follows the user's UI language selected in REQ-079 (`en` is `en-US`, `de` is `de-DE`, `fr` and `it` are `fr` and `it`); explicitly overridable in the editor with `en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr` or `it`

**AC3** (LanguageTool configurable):

- Admin with `settings:manage` can set `languageToolUrl` and its allowed internal hosts in the system settings (e.g., `http://languagetool:8010`, host `languagetool`), with a connection test; an external `https` server is possible (audited, with the notice that chapter text is sent to it)
- If configured: editor sends text to the LanguageTool API (through the backend, which applies the outbound request controls of REQ-178) and displays errors with colored underlining
- Click on an underlined word → popup with correction suggestions; click on a suggestion → replaces text

**AC4** (Error types with LanguageTool):

- Spelling errors: red underline
- Grammar errors: blue underline
- Style hints: gray underline (can be disabled per user setting)

**AC5** (Fallback when unreachable):

- If LanguageTool is not reachable: no error in the UI; browser-native spellcheck remains active
- Connection error is not displayed prominently (no red banner); optionally: small indicator icon in the toolbar

**AC6** (Offline / air-gapped):

- Self-hosted LanguageTool (LGPL; Compose service `languagetool` under the profile `spellcheck`, image `erikvl87/languagetool`) configurable; consistent with REQ-075
- No external service call if `languageToolUrl` is not set

**AC7** (Can be disabled):

- User can disable spell checking in the editor via a toolbar button (preference is saved)

## Technical Notes

- TipTap natively supports the `spellcheck` attribute on the editor root element
- LanguageTool integration: TipTap custom extension; sends text blocks via `POST /v2/check` to the LanguageTool server; errors are displayed as TipTap decorations
- LanguageTool Docker image: the LanguageTool project publishes no image of its own; the community image `erikvl87/languagetool` (public Dockerfile, non-root, no download at start) is pinned by digest in `compose.yaml`; ports: 8010; no API key for self-hosted
- Language codes follow BCP 47 (`en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr`, `it`); mapping from REQ-079 i18n language key → BCP 47 code
- Performance: send text to LanguageTool only after an idle pause (500 ms since the last change), not on every keystroke

## Implementation

- ADR(s): –
- Implemented by: OpenSpec change `us-082-spell-checking` (S20) for the chapter editor; the plain text fields follow with `us-082-spell-checking-text-fields`
- Tests: `SpellCheckingTests`, `LanguageToolClientTests`, `SpellCheckingMigrationTests`, `OutboundHttpTests`, the feature `spell-checking.feature`, the specs of the plugin `spellCheck.spec.ts`, of the chapter editor and of the section of SCR-038, the stories of SCR-038 and SCR-069
- Verification status: verified for the chapter editor (descriptions and free-text properties outstanding)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-10 | fullstack-engineer | Scope split (chapter editor now, plain text fields in `us-082-spell-checking-text-fields`); the idle pause is "after 500 ms"; language codes `en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr`, `it`; the image is the pinned community image instead of `languagetool/languagetool`; AC2 complemented by the `lang` attribute; external `https` servers allowed as with PlantUML |
